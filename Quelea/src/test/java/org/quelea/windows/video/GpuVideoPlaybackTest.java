package org.quelea.windows.video;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.geometry.Bounds;
import javafx.geometry.BoundingBox;
import com.sun.javafx.scene.SceneHelper;
import javafx.scene.control.Button;
import javafx.scene.image.Image;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.Background;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import com.sun.jna.Pointer;
import org.freedesktop.gstreamer.elements.PlayBin;
import org.freedesktop.gstreamer.elements.PlayFlags;
import org.freedesktop.gstreamer.glib.Natives;
import org.freedesktop.gstreamer.message.MessageType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quelea.testutil.VideoTestSupport;
import org.quelea.data.ThemeDTO;
import org.quelea.data.VideoBackground;
import org.quelea.data.displayable.SongDisplayable;
import org.quelea.data.displayable.VideoDisplayable;
import org.quelea.windows.lyrics.LyricDrawer;
import org.quelea.windows.main.DisplayCanvas;
import org.quelea.windows.main.DisplayStage;
import org.quelea.windows.main.LivePanel;
import org.quelea.windows.main.MainPanel;
import org.quelea.windows.main.MainWindow;
import org.quelea.windows.main.QueleaApp;
import org.quelea.windows.multimedia.MultimediaControls;
import org.quelea.windows.multimedia.MultimediaDrawer;
import org.quelea.windows.multimedia.MultimediaPanel;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.reflect.Constructor;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises the same VidDisplay and view API used by video items. */
public class GpuVideoPlaybackTest {
    private static Boolean gpuH264Available;
    private interface GstErrors extends com.sun.jna.Library {
        int gst_stream_error_quark();
        void gst_element_message_full(Pointer element, int type, int domain, int code, Pointer text, Pointer debug,
                                      String file, String function, int line);
    }
    @Test
    public void unsupportedCodecFallsBackAndNextVideoCanUseGpu(@TempDir Path directory) throws Exception {
        VideoTestSupport.assumeVideoAvailable();
        assumeGpuH264Decoder();
        assumeTrue(org.freedesktop.gstreamer.Registry.get().lookupFeature("theoraenc") != null
                && org.freedesktop.gstreamer.Registry.get().lookupFeature("vorbisenc") != null
                && org.freedesktop.gstreamer.Registry.get().lookupFeature("oggmux") != null);
        Path video = directory.resolve("software-only.ogv");
        generateVideo(video, "blue", "theoraenc ! queue ! mux. "
                + "audiotestsrc wave=silence num-buffers=150 samplesperbuffer=1600 "
                + "! audio/x-raw,rate=48000 ! vorbisenc ! queue ! mux. oggmux name=mux");
        long mark = VidDisplay.nativePipelineMark();
        int outputs = GpuVideoOutput.activeOutputs();
        VidDisplay display = VideoTestSupport.onFx(() -> new VidDisplay(true));
        Stage[] secondStage = new Stage[1];
        Stage stage = VideoTestSupport.onFx(() -> {
            Stage window = new Stage();
            window.setScene(new Scene(new StackPane(display.createVideoView()), 320, 180));
            window.show();
            display.setURI(video.toUri());
            display.play();
            return window;
        });
        try {
            assertTrue(VideoTestSupport.waitFor(() -> !display.isGpuActive()
                    && display.imageProperty().get().getWidth() > 1 && showsBlue(stage), 8000),
                    "A playable audio track must not mask an unsupported video track");
            VideoTestSupport.onFx(() -> {
                secondStage[0] = new Stage();
                secondStage[0].setScene(new Scene(new StackPane(display.createVideoView()), 320, 180));
                secondStage[0].show();
                display.setURI(VideoTestSupport.TEST_VIDEO.toURI());
                display.play();
            });
            assertTrue(VideoTestSupport.waitFor(() -> display.isGpuActive()
                    && display.gpuHasRendered() && showsBlue(stage) && showsBlue(secondStage[0]), 20000),
                    "A later compatible video should retry GPU decoding");
        } finally {
            VideoTestSupport.onFx(() -> {
                display.dispose();
                stage.close();
                if (secondStage[0] != null) secondStage[0].close();
            });
            assertTrue(VideoTestSupport.waitForNativePipelines(mark, 20000));
            assertTrue(VideoTestSupport.waitFor(() -> GpuVideoOutput.activeOutputs() == outputs, 10000));
        }
    }
    private static void generateVideo(Path video, String pattern, String encoderAndMuxer) throws Exception {
        String location = video.toAbsolutePath().toString().replace('\\', '/').replace("\"", "\\\"");
        var generator = (org.freedesktop.gstreamer.Pipeline) org.freedesktop.gstreamer.Gst.parseLaunch(
                "videotestsrc pattern=" + pattern + " num-buffers=150 ! video/x-raw,format=I420,width=320,height=180,framerate=30/1 "
                        + "! " + encoderAndMuxer + " ! filesink location=\"" + location + "\"");
        CompletableFuture<Void> generated = new CompletableFuture<>();
        generator.getBus().connect((org.freedesktop.gstreamer.Bus.EOS) source -> generated.complete(null));
        generator.getBus().connect((org.freedesktop.gstreamer.Bus.ERROR) (source, code, message) ->
                generated.completeExceptionally(new IllegalStateException(message)));
        try {
            generator.play();
            generated.get(30, TimeUnit.SECONDS);
        } finally {
            generator.stop();
            generator.dispose();
        }
    }

    @Test
    public void gpuPreservesColorAndOrientation(@TempDir Path directory) throws Exception {
        VideoTestSupport.assumeVideoAvailable();
        assumeGpuH264Decoder();
        assumeTrue(org.freedesktop.gstreamer.Registry.get().lookupFeature("x264enc") != null
                && org.freedesktop.gstreamer.Registry.get().lookupFeature("mp4mux") != null);
        Path video = directory.resolve("bars.mp4");
        generateVideo(video, "smpte", "x264enc tune=zerolatency ! mp4mux");
        long mark = VidDisplay.nativePipelineMark();
        int outputs = GpuVideoOutput.activeOutputs();
        VidDisplay display = VideoTestSupport.onFx(() -> new VidDisplay(false));
        Stage stage = VideoTestSupport.onFx(() -> {
            Stage window = new Stage();
            window.setScene(new Scene(new StackPane(display.createVideoView()), 320, 180));
            window.show();
            display.setURI(video.toUri());
            display.pause();
            return window;
        });
        try {
            assertTrue(VideoTestSupport.waitFor(() -> display.isGpuActive() && display.gpuHasRendered(), 15000));
            Image frame = VideoTestSupport.onFx(() -> stage.getScene().snapshot(null));
            var pixels = frame.getPixelReader();
            Color red = pixels.getColor(250, 30);
            Color blue = pixels.getColor(295, 30);
            Color black = pixels.getColor(200, 160);
            assertTrue(red.getRed() > 0.65 && red.getGreen() < 0.2 && red.getBlue() < 0.2,
                    () -> "Upper red bar was " + red);
            assertTrue(blue.getBlue() > 0.65 && blue.getRed() < 0.2 && blue.getGreen() < 0.2,
                    () -> "Upper blue bar was " + blue);
            assertTrue(black.getBrightness() < 0.2, () -> "Lower black bar was " + black);
        } finally {
            VideoTestSupport.onFx(() -> {
                display.dispose();
                stage.close();
            });
            assertTrue(VideoTestSupport.waitForNativePipelines(mark, 20000));
            assertTrue(VideoTestSupport.waitFor(() -> GpuVideoOutput.activeOutputs() == outputs, 10000));
        }
    }

    @Test
    public void videoPanelResizesAndCanReturnToTheSameVideo() throws Exception {
        VideoTestSupport.assumeVideoAvailable();
        assumeGpuH264Decoder();
        long mark = VidDisplay.nativePipelineMark();
        int outputs = GpuVideoOutput.activeOutputs();
        MultimediaPanel[] panel = new MultimediaPanel[1];
        VidDisplay[] display = new VidDisplay[1];
        Button[] buttons = new Button[2];
        MainWindow[] previousWindow = new MainWindow[1];
        Stage stage = VideoTestSupport.onFx(() -> {
            previousWindow[0] = QueleaApp.get().getMainWindow();
            TestWindow appWindow = withoutConstructor(TestWindow.class);
            TestMainPanel mainPanel = withoutConstructor(TestMainPanel.class);
            mainPanel.live = withoutConstructor(TestLivePanel.class);
            appWindow.panel = mainPanel;
            QueleaApp.get().setMainWindow(appWindow);
            panel[0] = new MultimediaPanel();
            panel[0].setLive();
            var controlsField = MultimediaPanel.class.getDeclaredField("controlPanel");
            controlsField.setAccessible(true);
            MultimediaControls controls = (MultimediaControls) controlsField.get(panel[0]);
            var playField = MultimediaControls.class.getDeclaredField("playButton");
            var stopField = MultimediaControls.class.getDeclaredField("stopButton");
            playField.setAccessible(true);
            stopField.setAccessible(true);
            buttons[0] = (Button) playField.get(controls);
            buttons[1] = (Button) stopField.get(controls);
            var drawerField = MultimediaPanel.class.getDeclaredField("drawer");
            drawerField.setAccessible(true);
            MultimediaDrawer drawer = (MultimediaDrawer) drawerField.get(panel[0]);
            var displayField = MultimediaDrawer.class.getDeclaredField("vidDisplay");
            displayField.setAccessible(true);
            display[0] = (VidDisplay) displayField.get(drawer);
            Stage window = new Stage();
            window.setScene(new Scene(panel[0], 650, 600));
            window.show();
            panel[0].showDisplayable(new VideoDisplayable(VideoTestSupport.TEST_VIDEO.getAbsolutePath()), 0);
            display[0].setVolume(0);
            return window;
        });
        try {
            click(buttons[0]);
            assertTrue(VideoTestSupport.waitFor(() -> display[0].isGpuActive() && showsBlue(stage), 20000),
                    "Clicking play should start the video");
            VideoTestSupport.onFx(() -> {
                stage.setWidth(400);
                stage.setHeight(420);
            });
            assertTrue(VideoTestSupport.waitFor(() -> {
                DisplayCanvas canvas = panel[0].getCanvases().iterator().next();
                Node view = canvas.getChildren().stream().filter(n -> n instanceof StackPane
                        && n.getClass() == StackPane.class).findFirst().orElse(null);
                if (!(view instanceof Region)) return false;
                Region region = (Region) view;
                Region gpuView = (Region) ((StackPane) region).getChildren().get(1);
                return Math.abs(gpuView.getWidth() - canvas.getWidth()) < 2
                        && Math.abs(gpuView.getHeight() - canvas.getHeight()) < 2
                        && Math.abs(region.getWidth() - canvas.getWidth()) < 2
                        && Math.abs(region.getHeight() - canvas.getHeight()) < 2
                        && canvas.getWidth() <= 400 && canvas.getHeight() <= 420;
            }, 10000), "Video view must shrink with the preview canvas");
            click(buttons[1]);
            assertTrue(VideoTestSupport.waitFor(() -> !buttons[0].isDisabled()
                    && !display[0].gpuHasRendered(), 10000), "Stop should release the active video");
            VideoTestSupport.onFx(() -> {
                panel[0].stopCurrent();
                panel[0].removeCurrentDisplayable();
                panel[0].showDisplayable(new VideoDisplayable(VideoTestSupport.TEST_VIDEO.getAbsolutePath()), 0);
            });
            click(buttons[0]);
            assertTrue(VideoTestSupport.waitFor(() -> display[0].isGpuActive() && showsBlue(stage), 20000),
                    "Clicking play after returning to a stopped video should display frames");
            VideoTestSupport.onFx(() -> {
                display[0].gpuFailed(new IllegalStateException("simulated GPU failure"));
                stage.setWidth(650);
                stage.setHeight(600);
            });
            assertTrue(VideoTestSupport.waitFor(() -> !display[0].isGpuActive()
                    && display[0].imageProperty().get().getWidth() > 1 && showsBlue(stage), 20000),
                    "Fallback should continue playing after resizing");
        } finally {
            VideoTestSupport.onFx(() -> {
                display[0].dispose();
                stage.close();
                QueleaApp.get().setMainWindow(previousWindow[0]);
            });
            assertTrue(VideoTestSupport.waitForNativePipelines(mark, 20000));
            assertTrue(VideoTestSupport.waitFor(() -> GpuVideoOutput.activeOutputs() == outputs, 10000));
        }
    }

    private static void click(Button button) throws Exception {
        VideoTestSupport.onFx(() -> {
            Bounds bounds = button.localToScene(button.getBoundsInLocal());
            double x = (bounds.getMinX() + bounds.getMaxX()) / 2;
            double y = (bounds.getMinY() + bounds.getMaxY()) / 2;
            Scene scene = button.getScene();
            // Let JavaFX pick the actual node at the button's location. This
            // detects an overlapping video view without moving the real mouse.
            SceneHelper.processMouseEvent(scene, new MouseEvent(MouseEvent.MOUSE_PRESSED,
                    x, y, x, y, MouseButton.PRIMARY, 1, false, false, false, false,
                    true, false, false, true, false, true, null));
            SceneHelper.processMouseEvent(scene, new MouseEvent(MouseEvent.MOUSE_RELEASED,
                    x, y, x, y, MouseButton.PRIMARY, 1, false, false, false, false,
                    false, false, false, true, false, true, null));
        });
    }

    private static <T> T withoutConstructor(Class<T> type) throws Exception {
        Class<?> reflectionFactory = Class.forName("sun.reflect.ReflectionFactory");
        Object factory = reflectionFactory.getMethod("getReflectionFactory").invoke(null);
        Constructor<?> constructor = (Constructor<?>) reflectionFactory
                .getMethod("newConstructorForSerialization", Class.class, Constructor.class)
                .invoke(factory, type, Object.class.getDeclaredConstructor());
        return type.cast(constructor.newInstance());
    }

    private static final class TestWindow extends MainWindow {
        private TestMainPanel panel;
        private TestWindow() { super(false, false); }
        @Override public MainPanel getMainPanel() { return panel; }
    }

    private static final class TestMainPanel extends MainPanel {
        private TestLivePanel live;
        @Override public LivePanel getLivePanel() { return live; }
    }

    private static final class TestLivePanel extends LivePanel {
        @Override public boolean getBlacked() { return false; }
        @Override public boolean getLogoed() { return false; }
    }
    @Test
    public void multipleViewsAndFallback() throws Exception {
        VideoTestSupport.assumeVideoAvailable();
        assumeGpuH264Decoder();
        int gpuOutputs = GpuVideoOutput.activeOutputs();
        long mark = VidDisplay.nativePipelineMark();
        VidDisplay display = VideoTestSupport.onFx(() -> new VidDisplay(false));
        AtomicReference<Double> position = new AtomicReference<>(0.0);
        Stage[] stages = VideoTestSupport.onFx(() -> {
            Node first = display.createVideoView();
            Node second = display.createVideoView();
            Stage a = new Stage();
            Stage b = new Stage();
            a.setScene(new Scene(new StackPane(first), 320, 180));
            b.setScene(new Scene(new StackPane(second), 320, 180));
            a.show();
            b.show();
            display.setURI(VideoTestSupport.TEST_VIDEO.toURI());
            display.setOnPosChanged(position::set);
            display.play();
            return new Stage[]{a, b};
        });
        try {
            assertTrue(VideoTestSupport.waitFor(display::isGpuActive, 5000), "GPU setup failed");
            assertTrue(VideoTestSupport.waitFor(() -> showsBlue(stages[0]) && showsBlue(stages[1]), 20000),
                    "Both views should show the video");
            VideoTestSupport.onFx(display::stop);
            VideoTestSupport.onFx(display::play);
            assertTrue(VideoTestSupport.waitFor(() -> display.isGpuActive() && display.gpuHasRendered()
                    && showsBlue(stages[0]) && showsBlue(stages[1]), 20000),
                    "GPU playback should restart after stopping");
            assertTrue(VideoTestSupport.waitFor(() -> position.get() > 0.15, 10000));
            double beforeFailure = position.get();
            VideoTestSupport.onFx(() -> {
                display.gpuFailed(new IllegalStateException("simulated failure"));
                position.set(-1.0);
            });
            assertTrue(VideoTestSupport.waitFor(() -> !display.isGpuActive()
                    && display.imageProperty().get().getWidth() > 1, 20000),
                    "Fallback should resume with decoded frames");
            assertTrue(VideoTestSupport.waitFor(() -> showsBlue(stages[0]) && showsBlue(stages[1]), 10000),
                    "Both views should show fallback frames");
            assertTrue(VideoTestSupport.waitFor(() -> position.get() >= beforeFailure, 10000),
                    "Fallback should restore the previous playback position");
            VideoTestSupport.onFx(display::stop);
            VideoTestSupport.onFx(display::play);
            assertTrue(VideoTestSupport.waitFor(() -> display.imageProperty().get().getWidth() > 1, 10000),
                    "Playback should restart after stopping");
        } finally {
            VideoTestSupport.onFx(() -> {
                display.dispose();
                for (Stage stage : stages) stage.close();
            });
            assertTrue(VideoTestSupport.waitForNativePipelines(mark, TimeUnit.SECONDS.toMillis(20)));
            assertTrue(VideoTestSupport.waitFor(() -> GpuVideoOutput.activeOutputs() == gpuOutputs, 10000),
                    "GPU contexts should be released");
        }
    }

    @Test
    public void unavailableGpuUsesImageSink() throws Exception {
        VideoTestSupport.assumeVideoAvailable();
        long mark = VidDisplay.nativePipelineMark();
        VidDisplay display = VideoTestSupport.onFx(() -> new VidDisplay(true, failure -> {
            throw new UnsupportedOperationException("simulated unsupported GPU");
        }));
        Stage stage = VideoTestSupport.onFx(() -> {
            Stage window = new Stage();
            window.setScene(new Scene(new StackPane(display.createVideoView()), 320, 180));
            window.show();
            display.setURI(VideoTestSupport.TEST_VIDEO.toURI());
            display.play();
            return window;
        });
        try {
            assertTrue(VideoTestSupport.waitFor(() -> !display.isGpuActive()
                    && display.imageProperty().get().getWidth() > 1 && showsBlue(stage), 20000));
            // Some systems decode into the image sink in hardware. If that
            // decoder subsequently fails, the last attempt must use software.
            PlayBin initial = playBin(currentPlayer(display));
            boolean hardware = initial.getElementsRecursive().stream().map(element -> element.getFactory())
                    .anyMatch(factory -> factory != null && GpuVideoRoute.isVideoDecoder(factory)
                            && factory.getKlass().contains("Hardware"));
            if (hardware) {
                AtomicInteger frames = new AtomicInteger();
                VideoTestSupport.onFx(() -> display.setOnFrame(frames::incrementAndGet));
                GstErrors errors = GpuVideoOutput.load("gstreamer", GstErrors.class);
                errors.gst_element_message_full(Natives.getRawPointer(initial), MessageType.ERROR.intValue(),
                        errors.gst_stream_error_quark(), 7 /* GST_STREAM_ERROR_DECODE */, null, null,
                        "GpuVideoPlaybackTest", "unavailableGpuUsesImageSink", 0);
                assertTrue(VideoTestSupport.waitFor(() -> display.imageProperty().get().getWidth() > 1
                        && frames.get() > 2 && showsBlue(stage) && VidDisplay.nativePipelineMark() > mark + 1, 10000));
                PlayBin replacement = playBin(currentPlayer(display));
                assertTrue(replacement.getFlags().contains(PlayFlags.FORCE_SW_DECODERS));
                assertTrue(replacement.getCurrentAudio() >= 0);
            }
        } finally {
            VideoTestSupport.onFx(() -> {
                display.dispose();
                stage.close();
            });
            assertTrue(VideoTestSupport.waitForNativePipelines(mark, 20000));
        }
    }

    @Test
    public void pauseSeekAndFallbackKeepPosition() throws Exception {
        VideoTestSupport.assumeVideoAvailable();
        assumeGpuH264Decoder();
        long mark = VidDisplay.nativePipelineMark();
        int outputs = GpuVideoOutput.activeOutputs();
        AtomicReference<Double> position = new AtomicReference<>(0.0);
        VidDisplay display = VideoTestSupport.onFx(() -> new VidDisplay(true));
        Stage stage = VideoTestSupport.onFx(() -> {
            Stage window = new Stage();
            window.setScene(new Scene(new StackPane(display.createVideoView()), 320, 180));
            window.show();
            display.setOnPosChanged(position::set);
            display.setURI(VideoTestSupport.TEST_VIDEO.toURI());
            display.setVolume(0);
            display.play();
            return window;
        });
        try {
            assertTrue(VideoTestSupport.waitFor(() -> display.isGpuActive() && display.gpuHasRendered(), 20000));
            VideoTestSupport.onFx(() -> display.seek(0.4));
            assertTrue(VideoTestSupport.waitFor(() -> position.get() >= 0.35, 10000), "seek should work");
            VideoTestSupport.onFx(display::pause);
            Thread.sleep(600);
            double pausedAt = position.get();
            VideoTestSupport.onFx(() -> {
                display.gpuFailed(new IllegalStateException("simulated failure while paused"));
                position.set(-1.0);
            });
            assertTrue(VideoTestSupport.waitFor(() -> !display.isGpuActive()
                    && display.imageProperty().get().getWidth() > 1, 20000));
            // Position updates only start while playing, so resume to check the restored position.
            VideoTestSupport.onFx(display::play);
            assertTrue(VideoTestSupport.waitFor(() -> position.get() >= pausedAt - 0.05, 10000));
        } finally {
            VideoTestSupport.onFx(() -> {
                display.dispose();
                stage.close();
            });
            assertTrue(VideoTestSupport.waitForNativePipelines(mark, 20000));
            assertTrue(VideoTestSupport.waitFor(() -> GpuVideoOutput.activeOutputs() == outputs, 10000));
        }
    }

    @Test
    public void songBackgroundSharesGpuPlaybackAndFallbackWithProjector() throws Exception {
        VideoTestSupport.assumeVideoAvailable();
        assumeGpuH264Decoder();
        // The aspect-ratio checks use a 16:9 background on square canvases.
        String path = System.getProperty("quelea.test.songWidescreenVideo", VideoTestSupport.TEST_VIDEO.getAbsolutePath());
        ThemeDTO fitted = songTheme(path, false);
        ThemeDTO stretched = songTheme(path, true);
        SongDisplayable song = new SongDisplayable.Builder("Video background", "Author")
                .lyrics("Verse 1\nFirst verse\n\nVerse 2\nSecond verse").get();
        LyricDrawer drawer = new LyricDrawer();
        long mark = VidDisplay.nativePipelineMark();
        int outputs = GpuVideoOutput.activeOutputs();
        DisplayStage previous = QueleaApp.get().getProjectionWindow();
        Stage[] windows = VideoTestSupport.onFx(() -> {
            DisplayStage projector = new DisplayStage(new BoundingBox(40, 40, 320, 320), false);
            QueleaApp.get().setProjectionWindow(projector);
            Stage preview = new Stage();
            preview.setScene(new Scene(new DisplayCanvas(false, null, DisplayCanvas.Priority.LOW), 320, 320));
            preview.show();
            projector.show();
            return new Stage[]{preview, projector};
        });
        try {
            DisplayCanvas[] canvases = {(DisplayCanvas) windows[0].getScene().getRoot(), ((DisplayStage) windows[1]).getCanvas()};
            VideoTestSupport.onFx(() -> {
                for (DisplayCanvas canvas : canvases) {
                    drawer.setCanvas(canvas);
                    drawer.setTheme(fitted);
                    drawer.setText(song, 0);
                }
            });
            var field = LyricDrawer.class.getDeclaredField("vidDisplay");
            field.setAccessible(true);
            VidDisplay display = (VidDisplay) field.get(drawer);
            assertTrue(VideoTestSupport.waitFor(() -> display.isGpuActive() && display.gpuHasRendered()
                    && songVisible(windows[0], false) && songVisible(windows[1], false), 20000));
            assertEquals(1, VideoTestSupport.nativePipelines(mark));
            assertTrue(display.isLoop());
            PlayBin original = playBin(currentPlayer(display));
            assertFalse(original.getFlags().contains(PlayFlags.AUDIO));
            long duration = original.queryDuration(TimeUnit.MILLISECONDS);
            assertTrue(duration > 1500);
            AtomicReference<Double> position = new AtomicReference<>(0.0);
            VideoTestSupport.onFx(() -> {
                display.setOnPosChanged(position::set);
                display.seek(1.0 - 1500.0 / duration);
            });
            assertTrue(VideoTestSupport.waitFor(() -> position.get() > 0.75, 10000));
            assertTrue(VideoTestSupport.waitFor(() -> position.get() < 0.25 && songVisible(windows[1], false), 15000),
                    "The silent background should loop back to the beginning on the projector");
            VideoTestSupport.onFx(() -> {
                for (DisplayCanvas canvas : canvases) {
                    Node view = canvas.getCanvasBackground();
                    drawer.setCanvas(canvas);
                    drawer.setTheme(stretched);
                    drawer.setText(song, 1);
                    assertSame(view, canvas.getCanvasBackground());
                }
            });
            assertTrue(VideoTestSupport.waitFor(() -> songVisible(windows[0], true) && songVisible(windows[1], true), 15000));
            assertSame(original, playBin(currentPlayer(display)), "Changing verse or stretch should keep playback running");
            String fallback = System.getProperty("quelea.test.fallbackVideo");
            VideoTestSupport.onFx(() -> {
                if (fallback == null) {
                    display.gpuFailed(new IllegalStateException("Test song background fallback"));
                } else {
                    ThemeDTO theme = songTheme(fallback, true);
                    for (DisplayCanvas canvas : canvases) {
                        drawer.setCanvas(canvas);
                        drawer.setTheme(theme);
                    }
                }
            });
            assertTrue(VideoTestSupport.waitFor(() -> !display.isGpuActive() && display.imageProperty().get().getWidth() > 1
                    && songVisible(windows[0], true) && songVisible(windows[1], true), 20000));
        } finally {
            VideoTestSupport.onFx(() -> {
                drawer.setPlayVideo(false);
                for (Stage window : windows) window.close();
                QueleaApp.get().setProjectionWindow(previous);
            });
            assertTrue(VideoTestSupport.waitForNativePipelines(mark, 20000));
            assertTrue(VideoTestSupport.waitFor(() -> GpuVideoOutput.activeOutputs() == outputs, 10000));
        }
    }

    private static ThemeDTO songTheme(String path, boolean stretch) {
        ThemeDTO d = ThemeDTO.DEFAULT_THEME;
        return new ThemeDTO(d.getSerializableFont(), Color.LIME, d.getTranslateSerializableFont(), d.getTranslateFontPaint(),
                new VideoBackground(path, stretch), d.getShadow(), false, false, false, false, -1, 0);
    }

    // The test windows are square and the fixture is widescreen. A fitted
    // frame leaves a black band above the green lyrics. Stretching fills it.
    private static boolean songVisible(Stage stage, boolean stretched) {
        Image image = stage.getScene().snapshot(null);
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        int text = 0;
        int video = 0;
        int top = 0;
        for (int y = 2; y < height; y += 3) {
            for (int x = 2; x < width; x += 3) {
                Color pixel = image.getPixelReader().getColor(x, y);
                if (pixel.getGreen() > 0.9 && pixel.getRed() < 0.1 && pixel.getBlue() < 0.1) text++;
                else if (pixel.getRed() > 0.08 || pixel.getBlue() > 0.08) {
                    video++;
                    if (y < height / 5) top++;
                }
            }
        }
        return text > 5 && video > 100 && (stretched ? top > 20 : top == 0);
    }

    @Test
    public void videoDrawerReusesViewsWhenRedrawn() throws Exception {
        VideoTestSupport.assumeVideoAvailable();
        assumeGpuH264Decoder();
        long mark = VidDisplay.nativePipelineMark();
        int outputs = GpuVideoOutput.activeOutputs();
        MultimediaDrawer[] drawer = new MultimediaDrawer[1];
        VidDisplay[] display = new VidDisplay[1];
        DisplayCanvas[] canvases = new DisplayCanvas[2];
        Stage[] stages = VideoTestSupport.onFx(() -> {
            drawer[0] = new MultimediaDrawer(new MultimediaControls());
            var field = MultimediaDrawer.class.getDeclaredField("vidDisplay");
            field.setAccessible(true);
            display[0] = (VidDisplay) field.get(drawer[0]);
            VideoDisplayable video = new VideoDisplayable(VideoTestSupport.TEST_VIDEO.getAbsolutePath());
            Stage[] windows = new Stage[2];
            for (int i = 0; i < windows.length; i++) {
                canvases[i] = new DisplayCanvas(false, null, DisplayCanvas.Priority.LOW);
                windows[i] = new Stage();
                windows[i].setScene(new Scene(canvases[i], 320, 180));
                windows[i].show();
                drawer[0].setCanvas(canvases[i]);
                drawer[0].setPlayVideo();
                drawer[0].draw(video);
            }
            display[0].setVolume(0);
            display[0].play();
            return windows;
        });
        try {
            assertTrue(VideoTestSupport.waitFor(() -> display[0].isGpuActive()
                    && showsBlue(stages[0]) && showsBlue(stages[1]), 20000));
            VideoTestSupport.onFx(() -> {
                for (DisplayCanvas canvas : canvases) {
                    drawer[0].setCanvas(canvas);
                    drawer[0].setPlayVideo();
                    drawer[0].draw(new VideoDisplayable(VideoTestSupport.TEST_VIDEO.getAbsolutePath()));
                }
            });
            assertTrue(VideoTestSupport.waitFor(() -> showsBlue(stages[0]) && showsBlue(stages[1]), 10000),
                    "Redrawing the canvases should keep both views working");
        } finally {
            VideoTestSupport.onFx(() -> {
                display[0].dispose();
                for (Stage stage : stages) stage.close();
            });
            assertTrue(VideoTestSupport.waitForNativePipelines(mark, 20000));
            assertTrue(VideoTestSupport.waitFor(() -> GpuVideoOutput.activeOutputs() == outputs, 10000));
        }
    }

    @Test
    public void videoPreservesAspectRatioAndBackdrop() throws Exception {
        VideoTestSupport.assumeVideoAvailable();
        assumeGpuH264Decoder();
        long mark = VidDisplay.nativePipelineMark();
        int outputs = GpuVideoOutput.activeOutputs();
        VidDisplay display = VideoTestSupport.onFx(() -> new VidDisplay(false));
        Stage stage = VideoTestSupport.onFx(() -> {
            StackPane root = new StackPane(display.createVideoView());
            root.setBackground(Background.fill(Color.MAGENTA));
            Stage window = new Stage();
            window.setScene(new Scene(root, 320, 240));
            window.show();
            display.setURI(VideoTestSupport.TEST_VIDEO.toURI());
            display.play();
            return window;
        });
        try {
            assertTrue(VideoTestSupport.waitFor(() -> display.isGpuActive() && showsBlue(stage), 20000));
            Image image = VideoTestSupport.onFx(() -> stage.getScene().snapshot(null));
            Color corner = image.getPixelReader().getColor(10, 10);
            assertTrue(corner.getRed() > 0.9 && corner.getBlue() > 0.9 && corner.getGreen() < 0.1,
                    "Letterbox should show the backdrop");
        } finally {
            VideoTestSupport.onFx(() -> {
                display.dispose();
                stage.close();
            });
            assertTrue(VideoTestSupport.waitForNativePipelines(mark, 20000));
            assertTrue(VideoTestSupport.waitFor(() -> GpuVideoOutput.activeOutputs() == outputs, 10000));
        }
    }

    @Test
    public void unusedGpuViewIsReleased() throws Exception {
        VideoTestSupport.assumeVideoAvailable();
        assumeGpuH264Decoder();
        int outputs = GpuVideoOutput.activeOutputs();
        VideoTestSupport.onFx(() -> {
            VidDisplay display = new VidDisplay(false);
            display.createVideoView();
            assertTrue(display.isGpuActive());
            display.dispose();
        });
        assertTrue(VideoTestSupport.waitFor(() -> GpuVideoOutput.activeOutputs() == outputs, 10000),
                "An unshown view must release its GPU resources");
    }

    @Test
    public void gpuViewInAnUnshownWindowIsReleased() throws Exception {
        VideoTestSupport.assumeVideoAvailable();
        assumeGpuH264Decoder();
        int outputs = GpuVideoOutput.activeOutputs();
        VideoTestSupport.onFx(() -> {
            VidDisplay display = new VidDisplay(false);
            Stage window = new Stage();
            window.setScene(new Scene(new StackPane(display.createVideoView()), 320, 180));
            display.dispose();
            window.close();
        });
        assertTrue(VideoTestSupport.waitFor(() -> GpuVideoOutput.activeOutputs() == outputs, 10000),
                "A view in an unshown window must release its GPU resources");
    }

    @Test
    public void fallbackWithAnUnshownViewReleasesTheGpuPipeline() throws Exception {
        VideoTestSupport.assumeVideoAvailable();
        assumeGpuH264Decoder();
        long mark = VidDisplay.nativePipelineMark();
        int outputs = GpuVideoOutput.activeOutputs();
        VidDisplay display = VideoTestSupport.onFx(() -> {
            VidDisplay player = new VidDisplay(false);
            player.createVideoView();
            player.setURI(VideoTestSupport.TEST_VIDEO.toURI());
            player.play();
            player.gpuFailed(new IllegalStateException("simulated early GPU failure"));
            return player;
        });
        try {
            assertTrue(VideoTestSupport.waitFor(() -> !display.isGpuActive()
                    && display.imageProperty().get().getWidth() > 1, 20000));
        } finally {
            VideoTestSupport.onFx(display::dispose);
            assertTrue(VideoTestSupport.waitForNativePipelines(mark, 20000));
            assertTrue(VideoTestSupport.waitFor(() -> GpuVideoOutput.activeOutputs() == outputs, 10000));
        }
    }

    @Test
    public void replacingGpuPlayersReleasesOldFrames(@TempDir Path directory) throws Exception {
        VideoTestSupport.assumeVideoAvailable();
        assumeGpuH264Decoder();
        long mark = VidDisplay.nativePipelineMark();
        int outputs = GpuVideoOutput.activeOutputs();
        Path first = Files.copy(VideoTestSupport.TEST_VIDEO.toPath(), directory.resolve("first.mp4"));
        Path second = Files.copy(VideoTestSupport.TEST_VIDEO.toPath(), directory.resolve("second.mp4"));
        VidDisplay display = VideoTestSupport.onFx(() -> new VidDisplay(false));
        Stage stage = VideoTestSupport.onFx(() -> {
            Stage window = new Stage();
            window.setScene(new Scene(new StackPane(display.createVideoView()), 320, 180));
            window.show();
            return window;
        });
        try {
            for (int i = 0; i < 6; i++) {
                Path video = i % 2 == 0 ? first : second;
                VideoTestSupport.onFx(() -> {
                    display.setURI(video.toUri());
                    display.play();
                });
                assertTrue(VideoTestSupport.waitFor(() -> display.isGpuActive() && display.gpuHasRendered(), 15000),
                        "GPU playback should render after changing videos");
            }
        } finally {
            VideoTestSupport.onFx(() -> {
                display.dispose();
                stage.close();
            });
            assertTrue(VideoTestSupport.waitForNativePipelines(mark, 20000));
            assertTrue(VideoTestSupport.waitFor(() -> GpuVideoOutput.activeOutputs() == outputs, 10000));
        }
        Files.delete(first);
        Files.delete(second);
    }

    @Test
    public void suppliedVideoPlaysThroughFallbackWithAudio() throws Exception {
        String path = System.getProperty("quelea.test.fallbackVideo");
        assumeTrue(path != null);
        VideoTestSupport.assumeVideoAvailable();
        File video = new File(path);
        assertTrue(video.isFile());
        long mark = VidDisplay.nativePipelineMark();
        VidDisplay display = VideoTestSupport.onFx(() -> new VidDisplay(true));
        CompletableFuture<Void> finished = new CompletableFuture<>();
        AtomicInteger frames = new AtomicInteger();
        Stage stage = VideoTestSupport.onFx(() -> {
            Stage window = new Stage();
            window.setScene(new Scene(new StackPane(display.createVideoView()), 320, 180));
            window.show();
            display.setURI(video.toURI());
            display.setOnFrame(frames::incrementAndGet);
            display.setOnFinished(() -> finished.complete(null));
            display.play();
            return window;
        });
        try {
            AtomicReference<int[]> first = new AtomicReference<>();
            assertTrue(VideoTestSupport.waitFor(() -> {
                if (display.isGpuActive() || display.imageProperty().get().getWidth() <= 1) return false;
                Image image = stage.getScene().snapshot(null);
                int[] pixels = new int[32 * 18];
                for (int i = 0; i < pixels.length; i++) {
                    pixels[i] = image.getPixelReader().getArgb((i % 32) * 10, (i / 32) * 10);
                }
                if (Arrays.stream(pixels).allMatch(pixel -> pixel == pixels[0])) return false;
                int[] previous = first.getAndSet(pixels);
                return previous != null && !Arrays.equals(pixels, previous);
            }, 9000), "The image fallback should show moving video while the audio track plays");
            PlayBin bin = playBin(currentPlayer(display));
            assertTrue(bin.getCurrentAudio() >= 0);
            assertNotNull(bin.getAudioPad(bin.getCurrentAudio()).getCurrentCaps());
            var decoder = bin.getElementsRecursive().stream().map(element -> element.getFactory())
                    .filter(factory -> factory != null && GpuVideoRoute.isVideoDecoder(factory)).findFirst().orElseThrow();
            assertFalse(decoder.getKlass().contains("Hardware"));
            int initialFrames = frames.get();
            long duration = bin.queryDuration(TimeUnit.SECONDS);
            finished.get(duration + 20, TimeUnit.SECONDS);
            assertTrue(frames.get() > initialFrames + 2);
            System.out.println(video.getName() + " played to EOS with " + decoder.getName()
                    + ", " + frames.get() + " JavaFX frames");
        } finally {
            VideoTestSupport.onFx(() -> {
                display.dispose();
                stage.close();
            });
            assertTrue(VideoTestSupport.waitForNativePipelines(mark, 20000));
        }
    }

    @Test
    public void suppliedVideoPlaysThroughGpu() throws Exception {
        String path = System.getProperty("gpu.experiment.video");
        assumeTrue(path != null);
        VideoTestSupport.assumeVideoAvailable();
        File video = new File(path);
        assertTrue(video.isFile());
        long mark = VidDisplay.nativePipelineMark();
        int outputs = GpuVideoOutput.activeOutputs();
        VidDisplay display = VideoTestSupport.onFx(() -> new VidDisplay(false));
        Stage stage = VideoTestSupport.onFx(() -> {
            Stage window = new Stage();
            window.setScene(new Scene(new StackPane(display.createVideoView()), 640, 360));
            window.show();
            display.setURI(video.toURI());
            display.play();
            return window;
        });
        try {
            assertTrue(VideoTestSupport.waitFor(() -> display.isGpuActive() && display.gpuHasRendered(), 30000));
            Object player = currentPlayer(display);
            var bin = playBin(player);
            var decoder = bin.getElementsRecursive().stream()
                    .filter(element -> element.getFactory() != null && element.getFactory().getKlass() != null
                            && element.getFactory().getKlass().contains("Decoder")
                            && element.getFactory().getKlass().contains("Video"))
                    .findFirst().orElseThrow(() -> new AssertionError("Video decoder not found"));
            var decoderCaps = decoder.getStaticPad("src").getCurrentCaps();
            assertNotNull(decoderCaps);
            var routeField = player.getClass().getDeclaredField("route");
            routeField.setAccessible(true);
            GpuVideoRoute route = (GpuVideoRoute) routeField.get(player);
            String decoderName = decoder.getFactory().getName();
            System.out.println(decoderName + " -> " + decoderCaps);
            String expected = System.getProperty("quelea.test.expectedGpuDecoder");
            if (expected != null) assertEquals(expected, decoderName);
            assertTrue(decoderCaps.toString().contains("memory:" + route.memory),
                    () -> "Video decoder output must remain in GPU memory: " + decoderCaps);
            Thread.sleep(TimeUnit.SECONDS.toMillis(Integer.getInteger("quelea.test.gpuPlaybackSeconds", 10)));
            // A cut or a fade can give a genuinely black frame at the exact
            // instant of the snapshot (NZ8K does this around five seconds).
            assertTrue(VideoTestSupport.waitFor(() -> {
                if (!display.isGpuActive()) return false;
                Image image = stage.getScene().snapshot(null);
                int base = image.getPixelReader().getArgb(0, 0);
                int changed = 0;
                for (int y = 0; y < image.getHeight(); y += 10) {
                    for (int x = 0; x < image.getWidth(); x += 10) {
                        if (image.getPixelReader().getArgb(x, y) != base) changed++;
                    }
                }
                return changed > 100;
            }, 8000), "GPU view should display the supplied video");
        } finally {
            VideoTestSupport.onFx(() -> {
                display.dispose();
                stage.close();
            });
            assertTrue(VideoTestSupport.waitForNativePipelines(mark, 20000));
            assertTrue(VideoTestSupport.waitFor(() -> GpuVideoOutput.activeOutputs() == outputs, 10000));
        }
    }

    private static Object currentPlayer(VidDisplay display) throws ReflectiveOperationException {
        var playerField = VidDisplay.class.getDeclaredField("player");
        playerField.setAccessible(true);
        return playerField.get(display);
    }

    private static PlayBin playBin(Object player) throws ReflectiveOperationException {
        var binField = player.getClass().getDeclaredField("playBin");
        binField.setAccessible(true);
        return (PlayBin) binField.get(player);
    }

    private boolean showsBlue(Stage stage) {
        Image image = stage.getScene().snapshot(null);
        int count = 0;
        for (int y = 0; y < image.getHeight(); y += 10) {
            for (int x = 0; x < image.getWidth(); x += 10) {
                int pixel = image.getPixelReader().getArgb(x, y);
                if ((pixel & 255) > ((pixel >> 16) & 255) + 15) count++;
            }
        }
        return count > 50;
    }

    private static void assumeGpuH264Decoder() throws Exception {
        if (gpuH264Available == null) {
            gpuH264Available = VideoTestSupport.onFx(() -> {
                GpuVideoOutput output;
                try {
                    output = new GpuVideoOutput(error -> {});
                } catch (RuntimeException | LinkageError ex) {
                    return false;
                }
                try (var caps = org.freedesktop.gstreamer.Caps.fromString("video/x-h264")) {
                    output.createView();
                    var decoders = org.freedesktop.gstreamer.ElementFactory.listGetElementsFilter(
                            org.freedesktop.gstreamer.ElementFactory.ListType.DECODER,
                            org.freedesktop.gstreamer.PluginFeature.Rank.MARGINAL,
                            caps, org.freedesktop.gstreamer.PadDirection.SINK, false);
                    return output.routes().stream().anyMatch(route ->
                            decoders.stream().anyMatch(decoder -> output.allows(route, decoder)));
                } catch (UnsupportedOperationException | LinkageError ex) {
                    return false;
                } finally {
                    output.close();
                }
            });
        }
        assumeTrue(gpuH264Available, "The fixture requires GPU presentation and a compatible H.264 decoder");
    }
}
