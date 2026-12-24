package org.quelea.windows.video;

import com.sun.jna.Callback;
import com.sun.jna.Pointer;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.freedesktop.gstreamer.Bus;
import org.freedesktop.gstreamer.Bin;
import org.freedesktop.gstreamer.Caps;
import org.freedesktop.gstreamer.ElementFactory;
import org.freedesktop.gstreamer.Format;
import org.freedesktop.gstreamer.elements.PlayBin;
import org.freedesktop.gstreamer.elements.PlayFlags;
import org.freedesktop.gstreamer.elements.URIDecodeBin;
import org.freedesktop.gstreamer.glib.Natives;
import org.freedesktop.gstreamer.event.SeekFlags;
import org.freedesktop.gstreamer.event.SeekType;
import org.quelea.services.utils.GStreamerInitState;
import org.quelea.services.utils.LoggerUtils;

import java.net.URI;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Plays a video into a JavaFX image or GPU-backed video views.
 * <p>
 * All methods must be called on the FX thread, and none of them waits for
 * GStreamer: every GStreamer call (state changes, seeks and position queries)
 * runs on a thread of its own for each pipeline. A pipeline's state change can
 * block for a long time, or for ever: on macOS, stopping or starting an audio
 * output can deadlock inside CoreAudio (osxaudiosink changes the AudioUnit on
 * CoreAudio's IO thread while another thread holds the AudioUnit's lock and
 * waits for the IO thread). On the FX thread, which is also the macOS main
 * thread, that froze the whole application.
 * <p>
 * Audio outputs are only started and stopped as often as needed: a looping
 * video with sound loops with segment seeks, which don't flush the pipeline,
 * instead of a flushing seek back to the start (which pauses and restarts the
 * audio output) at the end of every pass. A video without sound has no audio
 * output to protect, and loops with a flushing seek at EOS: without a flush,
 * some decoders (macOS VideoToolbox) keep the previous pass's timestamps and
 * the sink stalls. After a video with sound has been paused, its
 * audio output is given time to settle (see {@link #AUDIO_SETTLE_MILLIS})
 * before it's started again, stopped or seeked; a playing video with sound is
 * paused before it's seeked or stopped.
 * <p>
 * Each pipeline only goes from NULL to playing and back to NULL once:
 * {@link #stop()} and a change of URI release the current pipeline, and the
 * next {@link #play()} or {@link #pause()} creates a new one. Reusing one
 * PlayBin for another file (stop, new URI, play) while frames and state
 * changes were still in flight aborted the JVM in
 * {@code gst_play_sink_do_reconfigure} in stress tests.
 */
public class VidDisplay {

    private static final Logger LOGGER = LoggerUtils.getLogger();
    private static final AtomicInteger ID_COUNTER = new AtomicInteger();
    /** Number of displays that haven't been disposed (each may hold a native pipeline). */
    private static final AtomicInteger ACTIVE_PIPELINES = new AtomicInteger();
    /** Numbers PlayBins in the order they're created. */
    private static final AtomicLong PIPELINE_SEQUENCE = new AtomicLong();
    /** Numbers of the PlayBins that have been created and not yet shut down and disposed. */
    private static final Set<Long> NATIVE_PIPELINES = ConcurrentHashMap.newKeySet();
    private static final long POSITION_INTERVAL_MILLIS = 100;
    /** How long to wait for a state change, e.g. for a paused pipeline to preroll. */
    private static final long STATE_TIMEOUT_SECONDS = 5;
    /**
     * How long a paused audio output is left alone before it is stopped,
     * restarted or flushed. osxaudiosink finishes pausing on CoreAudio's IO
     * thread, in the next IO cycle (a few milliseconds); starting or stopping
     * the output before then can deadlock CoreAudio, and with it every audio
     * output of the process.
     */
    private static final long AUDIO_SETTLE_MILLIS = 100;
    private static final Image BLANK_IMG;

    static {
        BLANK_IMG = new WritableImage(1, 1);
        ((WritableImage) BLANK_IMG).getPixelWriter().setColor(0, 0, Color.BLACK);
    }

    private final int id;
    private final boolean withAudio;
    private final Function<Consumer<Throwable>, GpuVideoOutput> gpuFactory;
    private final boolean available;
    private final ReadOnlyObjectWrapper<Image> image;
    /** The current pipeline, or null if none has been needed since the last stop. */
    private Player player;
    private int playerCount;
    private boolean loop;
    private URI uri;
    private Double volume;
    private Consumer<Double> posChanged;
    private Runnable onFinished;
    private Runnable onFrame;
    private boolean disposed;
    private GpuVideoOutput gpuOutput;
    private boolean gpuUnavailable;
    /** The next native surface type to try for the current URI. */
    private int gpuRouteIndex;
    private boolean forceSoftwareDecoder;
    private final BooleanProperty gpuActive = new SimpleBooleanProperty(false);
    private final BooleanProperty preserveRatio = new SimpleBooleanProperty(true);
    private boolean requestedPlaying;
    private final AtomicInteger gpuPipelines = new AtomicInteger();

    /**
     * Create a display that plays video and sound.
     */
    public VidDisplay() {
        this(true);
    }

    /**
     * @param withAudio false to decode video only - no audio decoder or audio
     * device is set up at all. Use this for anything that shouldn't be heard,
     * such as theme backgrounds and previews.
     */
    public VidDisplay(boolean withAudio) {
        this(withAudio, GpuVideoOutput::new);
    }

    VidDisplay(boolean withAudio, Function<Consumer<Throwable>, GpuVideoOutput> gpuFactory) {
        id = ID_COUNTER.getAndIncrement();
        this.withAudio = withAudio;
        this.gpuFactory = gpuFactory;
        posChanged = d -> {
        };
        onFinished = () -> {
        };
        available = GStreamerInitState.INIT_SUCCESS;
        if (available) {
            image = new ReadOnlyObjectWrapper<>(new WritableImage(1, 1));
            ACTIVE_PIPELINES.incrementAndGet();
        } else {
            image = new ReadOnlyObjectWrapper<>(BLANK_IMG);
        }
    }

    /**
     * Get the number of video displays that can currently hold a native
     * GStreamer pipeline, i.e. that have been created and not yet disposed.
     * Useful for diagnostics and tests: every display that is no longer needed
     * should be disposed, otherwise its pipeline keeps decoding in the
     * background.
     *
     * @return the number of live displays.
     */
    public static int getActivePipelineCount() {
        return ACTIVE_PIPELINES.get();
    }

    /**
     * Mark the current point in time, so that the native pipelines created
     * from now on can be counted with {@link #getNativePipelineCount(long)},
     * ignoring older ones that are still being shut down.
     *
     * @return the mark.
     */
    public static long nativePipelineMark() {
        return PIPELINE_SEQUENCE.get();
    }

    /**
     * Get the number of native GStreamer pipelines created since a mark that
     * still exist. Releasing a pipeline happens on its own thread, after
     * {@link #stop()} or {@link #dispose()} has returned, so pipelines can
     * still be counted here after their display has been disposed. A pipeline
     * holds its file open (Windows won't let it be deleted) until it's no
     * longer counted.
     *
     * @param mark a mark from {@link #nativePipelineMark()}.
     * @return the number of those pipelines that haven't been shut down.
     */
    public static int getNativePipelineCount(long mark) {
        int count = 0;
        for (long pipeline : NATIVE_PIPELINES) {
            if (pipeline >= mark) {
                count++;
            }
        }
        return count;
    }

    public ReadOnlyObjectProperty<? extends Image> imageProperty() {
        return image.getReadOnlyProperty();
    }

    /**
     * Create a video view. Multiple views share one player.
     * Falls back to an ImageView when GPU rendering is unavailable.
     */
    public Node createVideoView() {
        ImageView fallback = new ImageView();
        fallback.preserveRatioProperty().bind(preserveRatio);
        fallback.imageProperty().bind(imageProperty());
        StackPane box = new StackPane(fallback);
        // The video is display-only and must be allowed to shrink with its
        // canvas; otherwise it can overlap and intercept the media controls.
        box.setMinSize(0, 0);
        box.setMouseTransparent(true);
        fallback.fitWidthProperty().bind(box.widthProperty());
        fallback.fitHeightProperty().bind(box.heightProperty());
        if (available && !gpuUnavailable && (gpuOutput != null || player == null)) {
            try {
                if (gpuOutput == null) {
                    gpuOutput = gpuFactory.apply(this::gpuFailed);
                    gpuOutput.setPreserveRatio(preserveRatio.get());
                }
                Node gpuView = gpuOutput.createView();
                gpuView.visibleProperty().bind(gpuActive);
                fallback.visibleProperty().bind(gpuActive.not());
                box.getChildren().add(gpuView);
                gpuActive.set(player == null ? canUseGpu() : player.gpu);
            } catch (RuntimeException | LinkageError ex) {
                gpuFailed(ex);
            }
        }
        return box;
    }

    /** Fit the video to each view, or stretch it to fill the view when false. */
    public void setPreserveRatio(boolean preserve) {
        preserveRatio.set(preserve);
        if (gpuOutput != null) gpuOutput.setPreserveRatio(preserve);
    }

    void gpuFailed(Throwable ex) {
        if (gpuUnavailable || disposed) return;
        LOGGER.log(Level.WARNING, "GPU video output failed; switching to the image sink", ex);
        gpuUnavailable = true;
        restartWithAvailableSink();
        retireGpuIfUnused();
    }

    private void gpuDecodeFailed(String reason) {
        if (disposed || player == null || !player.gpu) return;
        LOGGER.log(Level.INFO, "GPU video route {0} unavailable for this stream: {1}", new Object[]{player.route, reason});
        gpuRouteIndex++;
        restartWithAvailableSink();
    }

    private void restartWithAvailableSink() {
        gpuActive.set(canUseGpu());
        Player previous = player;
        if (previous != null && (previous.gpu || forceSoftwareDecoder && !previous.softwareOnly)) {
            long position = previous.duration > 0
                    ? Math.max(0, (long) (previous.position * previous.duration)) : 0;
            boolean wasPlaying = requestedPlaying;
            boolean wasStarted = previous.started;
            releasePlayer();
            if (wasStarted) {
                if (wasPlaying) play(); else pause();
                if (position > 0 && player != null) player.restorePosition(position);
            }
        }
    }

    private boolean canUseGpu() {
        return gpuOutput != null && !gpuUnavailable && gpuRouteIndex < gpuOutput.routes().size();
    }

    boolean isGpuActive() {
        return gpuActive.get();
    }

    boolean gpuHasRendered() {
        return gpuOutput != null && gpuOutput.hasRendered();
    }

    private void retireGpuIfUnused() {
        if ((gpuUnavailable || disposed) && gpuPipelines.get() == 0 && gpuOutput != null) {
            GpuVideoOutput output = gpuOutput;
            gpuOutput = null;
            output.close();
        }
    }

    public void play() {
        requestedPlaying = true;
        Player p = player();
        if (p != null) {
            p.play();
        }
    }

    public void pause() {
        requestedPlaying = false;
        Player p = player();
        if (p != null) {
            p.pause();
        }
    }

    /**
     * Stop playback and release the current pipeline. Playing again starts
     * from the beginning, with a new pipeline.
     */
    public void stop() {
        requestedPlaying = false;
        releasePlayer();
    }

    /**
     * Stop playback and release the native GStreamer pipeline. The display
     * can't be used again after this has been called.
     */
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        releasePlayer();
        gpuActive.set(false);
        retireGpuIfUnused();
        if (available) {
            ACTIVE_PIPELINES.decrementAndGet();
        }
        uri = null;
    }

    public void setURI(URI uri) {
        if (!Objects.equals(this.uri, uri)) {
            this.uri = uri;
            // Never point an existing PlayBin at another file.
            releasePlayer();
            gpuRouteIndex = 0;
            forceSoftwareDecoder = false;
            gpuActive.set(canUseGpu());
        }
    }

    public void setVolume(double volume) {
        this.volume = volume;
        if (player != null) {
            player.setVolume(volume);
        }
    }

    public URI getUri() {
        return uri;
    }

    public boolean isLoop() {
        return loop;
    }

    public int getId() {
        return id;
    }

    public void setLoop(boolean loop) {
        if (this.loop != loop) {
            this.loop = loop;
            if (player != null) {
                player.setLoop(loop);
            }
        }
    }

    /**
     * @param callback called on the FX thread with the relative position
     * (0-1) while playing.
     */
    public void setOnPosChanged(Consumer<Double> callback) {
        this.posChanged = callback;
    }

    /**
     * @param onFinished called on the FX thread when a video that doesn't loop
     * reaches its end.
     */
    public void setOnFinished(Runnable onFinished) {
        this.onFinished = onFinished;
    }

    /**
     * @return the last known duration in nanoseconds, or a value <= 0 if not
     * (yet) known. Doesn't ask GStreamer, so it never blocks.
     */
    long getDuration() {
        return player == null ? -1 : player.duration;
    }

    /**
     * Ask GStreamer for the duration without blocking the FX thread.
     *
     * @param onResult called on the FX thread with the duration in
     * nanoseconds, or a value <= 0 if it isn't known.
     */
    void queryDuration(LongConsumer onResult) {
        if (player == null || !player.started) {
            Platform.runLater(() -> onResult.accept(-1));
        } else {
            player.queryDuration(onResult);
        }
    }

    /**
     * @param onFrame called on the FX thread each time a new frame has been
     * written to the image.
     */
    void setOnFrame(Runnable onFrame) {
        this.onFrame = onFrame;
    }

    /**
     * @param seekPos the position to seek to, relative to the duration (0-1).
     */
    public void seek(double seekPos) {
        if (player != null) {
            player.seek(seekPos);
        }
    }

    /**
     * Handle the end of a loop pass now, as if GStreamer had just reported it,
     * after any calls made before. Only for tests: it puts the end of a pass
     * after a pause, an order that otherwise depends on timing.
     */
    void simulateSegmentDone() {
        if (player != null) {
            player.run(player::segmentDone);
        }
    }

    /** The current pipeline, created if needed; null if there can't be one. */
    private Player player() {
        while (player == null && available && !disposed) {
            try {
                player = new Player(uri);
            } catch (RuntimeException | LinkageError ex) {
                if (!canUseGpu()) throw ex;
                LOGGER.log(Level.INFO, "Could not initialize " + gpuOutput.routes().get(gpuRouteIndex), ex);
                gpuRouteIndex++;
                gpuActive.set(canUseGpu());
            }
        }
        return player;
    }

    private void releasePlayer() {
        if (player != null) {
            Player p = player;
            player = null;
            p.release();
            image.set(new WritableImage(1, 1));
        }
    }

    // These signals lend their arguments for the duration of the callback.
    // gst1-java's typed callbacks can promote a cached borrowed wrapper to
    // an owner without acquiring a reference or installing a GObject toggle.
    private interface SelectFactory extends Callback {
        int invoke(Pointer source, Pointer pad, Pointer caps, Pointer factory, Pointer data);
    }

    private interface UnknownType extends Callback {
        void invoke(Pointer source, Pointer pad, Pointer caps, Pointer data);
    }

    /**
     * One PlayBin, its video sink and the thread that talks to it. Methods are
     * called on the FX thread unless their comment says otherwise.
     */
    private final class Player {

        private final long sequence = PIPELINE_SEQUENCE.getAndIncrement();
        private final PlayBin playBin;
        private final FXImageSink sink;
        private final boolean gpu;
        private final boolean softwareOnly;
        private final GpuVideoOutput output;
        private final GpuVideoRoute route;
        private final ScheduledThreadPoolExecutor thread;
        /** True once the pipeline has been asked to leave the NULL state. */
        private boolean started;
        private ScheduledFuture<?> positionPoll;
        private final AtomicBoolean positionPending = new AtomicBoolean();
        private final AtomicReference<Double> pendingSeek = new AtomicReference<>();
        // Only used on the pipeline thread:
        private boolean looping = loop;
        private boolean segmentMode;
        private boolean playing;
        private boolean everPlayed;
        /** True if an audio output was paused and may not have settled yet. */
        private boolean settling;
        /** When the audio output paused last will have settled (System.nanoTime()). */
        private long settledAt;
        private volatile double position;
        private volatile boolean released;
        private volatile long duration = -1;
        private PauseTransition videoTimeout;
        private boolean receivedImage;
        /** Set during discovery, before PlayBin completes preroll. */
        private volatile String missingVideoType;
        private volatile boolean triedHardwareDecoder;

        Player(URI uri) {
            String name = "playbin " + id + "." + (++playerCount);
            gpu = canUseGpu();
            softwareOnly = !gpu && forceSoftwareDecoder;
            output = gpu ? gpuOutput : null;
            route = gpu ? output.routes().get(gpuRouteIndex) : null;
            sink = gpu ? null : new FXImageSink();
            if (sink != null) {
                sink.setOnFrame(() -> {
                    receivedImage = true;
                    if (player == this && onFrame != null) onFrame.run();
                });
            }
            playBin = new PlayBin(name);
            NATIVE_PIPELINES.add(sequence);
            if (gpu) gpuPipelines.incrementAndGet();
            try {
                if (!softwareOnly) {
                    playBin.connect((Bin.ELEMENT_ADDED) (bin, element) -> {
                        if (element instanceof URIDecodeBin decodeBin) configureDecoders(decodeBin);
                    });
                    // A playable audio track makes preroll succeed even when decodebin
                    // could not expose the video. Wait for discovery so an unsupported
                    // alternative track doesn't interrupt a usable video stream.
                    playBin.getBus().connect((Bus.ASYNC_DONE) source -> run(() -> {
                        if (source.equals(playBin) && missingVideoType != null && (int) playBin.get("n-video") == 0) {
                            decoderFailed("No decoder accepted " + missingVideoType);
                        }
                    }));
                }
                playBin.setVideoSink(gpu ? output.createSink(route, ex -> {
                    LOGGER.log(Level.FINE, "GPU video rendering failed", ex);
                    gpuDecodeFailed(ex.toString());
                }) : sink.getSinkElement());
                if (gpu) {
                    Set<PlayFlags> flags = EnumSet.copyOf(playBin.getFlags());
                    flags.add(PlayFlags.NATIVE_VIDEO);
                    flags.remove(PlayFlags.DEINTERLACE);
                    flags.remove(PlayFlags.SOFT_COLORBALANCE);
                    playBin.setFlags(flags);
                } else if (softwareOnly) {
                    Set<PlayFlags> flags = EnumSet.copyOf(playBin.getFlags());
                    flags.add(PlayFlags.FORCE_SW_DECODERS);
                    playBin.setFlags(flags);
                }
                if (!withAudio) {
                    Set<PlayFlags> flags = EnumSet.noneOf(PlayFlags.class);
                    flags.addAll(playBin.getFlags());
                    flags.remove(PlayFlags.AUDIO);
                    flags.remove(PlayFlags.TEXT);
                    playBin.setFlags(flags);
                } else if (volume != null) {
                    playBin.setVolume(volume);
                }
                if (uri != null) {
                    playBin.setURI(VideoUri.forGStreamer(uri));
                }
                // Bus messages arrive on gst1-java's single dispatch thread, shared
                // by all pipelines; don't block that with a seek either.
                playBin.getBus().connect((Bus.EOS) source -> run(this::endOfStream));
                playBin.getBus().connect((Bus.SEGMENT_DONE) (source, format, position) -> run(this::segmentDone));
                playBin.getBus().connect((Bus.ERROR) (source, code, message) -> {
                    LOGGER.log(Level.WARNING, "Video error in {0}: {1}", new Object[]{name, message});
                    decoderFailed(message);
                });
                thread = new ScheduledThreadPoolExecutor(1, r -> {
                    Thread t = new Thread(r, "Video " + name);
                    t.setDaemon(true);
                    return t;
                });
                thread.setRemoveOnCancelPolicy(true);
            } catch (RuntimeException | Error ex) {
                // Never started, so it can be disposed of straight away.
                if (sink != null) sink.dispose();
                disposeNative();
                throw ex;
            }
            if (sink != null) image.bind(sink.imageProperty());
        }

        private void configureDecoders(URIDecodeBin decodeBin) {
            UnknownType unknown = (source, pad, ptr, data) -> {
                if (ptr == null) return;
                Caps caps = Natives.objectFor(ptr, Caps.class, false, false);
                if (caps.size() == 0) return;
                String type = caps.getStructure(0).getName();
                if (type.startsWith("video/") || type.startsWith("image/")) missingVideoType = type;
            };
            decodeBin.connect("unknown-type", UnknownType.class, unknown, unknown);
            SelectFactory select = (source, pad, caps, ptr, data) ->
                    selectDecoder(Natives.objectFor(ptr, ElementFactory.class, false, false), caps).intValue();
            decodeBin.connect("autoplug-select", SelectFactory.class, select, select);
        }

        private URIDecodeBin.AutoplugSelectResult selectDecoder(ElementFactory factory, Pointer caps) {
            if ((gpu && !output.allows(route, factory)) || GpuVideoRoute.exceedsD3d12DecoderSize(factory, caps)) {
                return URIDecodeBin.AutoplugSelectResult.SKIP;
            }
            if (!gpu && GpuVideoRoute.isVideoDecoder(factory) && factory.getKlass().contains("Hardware")) {
                triedHardwareDecoder = true;
            }
            return URIDecodeBin.AutoplugSelectResult.TRY;
        }

        private void decoderFailed(String message) {
            if (!gpu && !triedHardwareDecoder) return;
            Platform.runLater(() -> {
                if (player != this) return;
                if (gpu) {
                    gpuDecodeFailed(message);
                } else {
                    LOGGER.log(Level.INFO, "Retrying video with a software decoder: {0}", message);
                    forceSoftwareDecoder = true;
                    restartWithAvailableSink();
                }
            });
        }

        void play() {
            started = true;
            run(this::startPlaying);
            checkVideoOutput();
            if (positionPoll == null) {
                try {
                    positionPoll = thread.scheduleWithFixedDelay(this::pollPosition,
                            POSITION_INTERVAL_MILLIS, POSITION_INTERVAL_MILLIS, TimeUnit.MILLISECONDS);
                } catch (RejectedExecutionException alreadyReleased) {
                    // Nothing to poll.
                }
            }
        }

        void pause() {
            started = true;
            run(this::pausePlayback);
            checkVideoOutput();
        }

        private void checkVideoOutput() {
            if (softwareOnly || videoTimeout != null) return;
            videoTimeout = new PauseTransition(Duration.seconds(10));
            videoTimeout.setOnFinished(event -> {
                if (player != this) return;
                if (gpu && output.hasVisibleView() && !output.hasRendered()) {
                    gpuDecodeFailed("GPU video output did not render a frame");
                } else if (!gpu && triedHardwareDecoder && !receivedImage) {
                    decoderFailed("Hardware decoder did not deliver a frame to the image sink");
                }
            });
            videoTimeout.play();
        }

        void setVolume(double volume) {
            if (withAudio) {
                run(() -> playBin.setVolume(volume));
            }
        }

        void setLoop(boolean enabled) {
            run(() -> {
                looping = enabled;
                if (!enabled && segmentMode) {
                    // A non-flushing seek may already have queued another pass.
                    // Drop it and play from the current position to a real EOS.
                    long pos = playBin.queryPosition(Format.TIME);
                    flushingSeek(pos >= 0 ? pos : Math.max(0, (long) (position * duration)));
                }
            });
        }

        void seek(double seekPos) {
            if (!started) {
                return;
            }
            // Seeks can come quickly while a slider is dragged: only the
            // latest one that hasn't been done yet is done.
            if (pendingSeek.getAndSet(seekPos) == null) {
                run(() -> {
                    Double pos = pendingSeek.getAndSet(null);
                    long dur = playBin.queryDuration(Format.TIME);
                    if (pos != null && dur > 0) {
                        duration = dur;
                        flushingSeek((long) (pos * dur));
                    }
                });
            }
        }

        void restorePosition(long position) {
            run(() -> {
                playBin.getState(STATE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                flushingSeek(position);
            });
        }

        void queryDuration(LongConsumer onResult) {
            run(() -> {
                long dur = playBin.queryDuration(Format.TIME);
                if (dur > 0) {
                    duration = dur;
                }
                Platform.runLater(() -> onResult.accept(dur));
            });
        }

        /** Called on the pipeline thread. */
        private void startPlaying() {
            if (!everPlayed && looping && withAudio) {
                // Start in segment mode, so the end of each pass is a
                // SEGMENT_DONE message instead of EOS. Seek while paused, so
                // no audio output is running yet.
                playBin.pause();
                playBin.getState(STATE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                long position = Math.max(0, playBin.queryPosition(Format.TIME));
                segmentSeek(EnumSet.of(SeekFlags.FLUSH, SeekFlags.SEGMENT), position);
            }
            // Paused just now (pause and play clicked quickly): don't start
            // the audio output again before it has finished pausing.
            awaitAudioSettled();
            everPlayed = true;
            playBin.play();
            playing = true;
        }

        /** Called on the pipeline thread, at the end of a video that isn't in segment mode. */
        private void endOfStream() {
            if (looping) {
                // Video without sound loops this way every pass. With sound,
                // looping was turned on while playing: go back to the start,
                // and loop in segment mode from now on.
                flushingSeek(0);
            } else {
                finished();
            }
        }

        /** Called on the pipeline thread, at the end of a pass in segment mode. */
        private void segmentDone() {
            if (!segmentMode) {
                // The bus can deliver an old segment message after a flushing
                // seek switched to ordinary playback. Only EOS ends that pass.
                return;
            }
            if (!looping) {
                // The source rejected the seek out of segment mode.
                finished();
            } else if (playing) {
                // Not flushing: playback carries on seamlessly from the start,
                // without pausing or restarting the audio output.
                segmentSeek(EnumSet.of(SeekFlags.SEGMENT), 0);
            } else {
                // The pass ended while playing, but the pipeline has been
                // paused since: a non-flushing seek in the paused state can
                // block for ever (the sinks hold on to the streaming threads
                // while they wait to preroll), and with it everything queued
                // for this pipeline, including its shutdown. Go back to the
                // start with a flushing seek, and stay paused.
                flushingSeek(0);
            }
        }

        private void finished() {
            Platform.runLater(() -> {
                if (player == this) {
                    onFinished.run();
                }
            });
        }

        /**
         * A flushing seek; one in segment mode if looping. Called on the
         * pipeline thread. Flushing pauses a running audio output, and the
         * data that follows restarts it straight away, so a video with sound
         * is paused and given time to settle first.
         */
        private void flushingSeek(long position) {
            boolean resume = playing;
            if (withAudio && playing) {
                pausePlayback();
            }
            awaitAudioSettled();
            Set<SeekFlags> flags = looping && withAudio ? EnumSet.of(SeekFlags.FLUSH, SeekFlags.SEGMENT) : EnumSet.of(SeekFlags.FLUSH);
            segmentSeek(flags, position);
            if (resume && withAudio) {
                playBin.getState(STATE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                playBin.play();
                playing = true;
            }
        }

        /** Seek to a position, playing on to the end. Called on the pipeline thread. */
        private void segmentSeek(Set<SeekFlags> flags, long position) {
            if (playBin.seek(1.0, Format.TIME, flags, SeekType.SET, position, SeekType.NONE, -1)) {
                segmentMode = flags.contains(SeekFlags.SEGMENT);
            }
        }

        /**
         * Pause, and note when a running audio output will have settled.
         * Doesn't wait for the pause to complete: the audio sink pauses its
         * output while the state is changed, and waiting for the video to
         * preroll again can take seconds (e.g. at the end of the video).
         * Called on the pipeline thread.
         */
        private void pausePlayback() {
            playBin.pause();
            if (playing && withAudio) {
                settling = true;
                settledAt = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(AUDIO_SETTLE_MILLIS);
            }
            playing = false;
        }

        /**
         * Wait until the audio output paused last has settled, if it was
         * paused less than {@link #AUDIO_SETTLE_MILLIS} ago. Called on the
         * pipeline thread.
         */
        private void awaitAudioSettled() {
            if (!settling) {
                return;
            }
            settling = false;
            long wait = settledAt - System.nanoTime();
            if (wait > 0) {
                try {
                    TimeUnit.NANOSECONDS.sleep(wait);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        /** Called on the pipeline thread. */
        private void pollPosition() {
            if (released) {
                return;
            }
            long dur = playBin.queryDuration(Format.TIME);
            long pos = playBin.queryPosition(Format.TIME);
            if (dur > 0) {
                duration = dur;
                position = (double) pos / dur;
                // At most one update waits for the FX thread at a time.
                if (positionPending.compareAndSet(false, true)) {
                    Platform.runLater(() -> {
                        positionPending.set(false);
                        if (player == this) {
                            posChanged.accept(position);
                        }
                    });
                }
            }
        }

        /** Run a task on the pipeline thread, unless the pipeline has been released. */
        private void run(Runnable task) {
            try {
                thread.execute(() -> {
                    if (!released) {
                        task.run();
                    }
                });
            } catch (RejectedExecutionException alreadyReleased) {
                // The pipeline is gone; nothing to do.
            }
        }

        /**
         * Stop showing frames and shut the pipeline down on its own thread.
         * Image sinks retain a final frame safely, and GPU frames are released
         * on the pipeline thread after any renderer has finished using them.
         */
        void release() {
            released = true;
            if (videoTimeout != null) videoTimeout.stop();
            if (positionPoll != null) {
                positionPoll.cancel(false);
            }
            image.unbind();
            if (sink != null) sink.dispose();
            long retiredGeneration = gpu ? output.invalidate() : 0;
            try {
                thread.execute(() -> {
                    try {
                        if (gpu) output.clear(retiredGeneration);
                        if (withAudio && playing) {
                            // Going straight from playing to NULL stops the
                            // audio output right after pausing it.
                            pausePlayback();
                        }
                        // Also if it was paused just before.
                        awaitAudioSettled();
                        playBin.stop();
                    } finally {
                        disposeNative();
                    }
                });
            } catch (RejectedExecutionException ex) {
                LOGGER.log(Level.WARNING, "Couldn't release video pipeline", ex);
            }
            thread.shutdown();
        }

        /** Dispose of the PlayBin, which must be in the NULL state, and count it out. */
        private void disposeNative() {
            try {
                playBin.dispose();
            } finally {
                NATIVE_PIPELINES.remove(sequence);
                if (gpu) {
                    gpuPipelines.decrementAndGet();
                    Platform.runLater(VidDisplay.this::retireGpuIfUnused);
                }
            }
        }
    }

}
