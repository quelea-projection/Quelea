package org.quelea.windows.video;

import com.huskerdev.openglfx.canvas.GLCanvas;
import com.huskerdev.openglfx.lwjgl.LWJGLExecutor;
import com.huskerdev.grapl.gl.GLContext;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import javafx.scene.Scene;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import org.freedesktop.gstreamer.Bin;
import org.freedesktop.gstreamer.FlowReturn;
import org.freedesktop.gstreamer.Gst;
import org.freedesktop.gstreamer.Sample;
import org.freedesktop.gstreamer.elements.AppSink;
import org.freedesktop.gstreamer.elements.PlayBin;
import org.freedesktop.gstreamer.elements.PlayFlags;
import org.freedesktop.gstreamer.glib.Natives;
import org.junit.jupiter.api.Test;
import org.quelea.testutil.VideoTestSupport;

import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;
import java.lang.management.ManagementFactory;
import java.io.File;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL30.*;

/**
 * Windows-only research prototype, run explicitly with Gradle's --rerun-tasks.
 * Renders GStreamer GLMemory through OpenGLFX and compares process CPU time
 * against FXImageSink over the same six-second portion of a video. Set the
 * Gradle property gpuExperimentVideo to use a file other than the bundled clip.
 * The GL path uses glFinish for safe sample reuse, so it is not optimized.
 */
public class SharedTextureExperiment {
    interface Wgl extends Library {
        Pointer wglGetCurrentContext();
    }
    interface Core extends Library {
        Pointer gst_context_new(String type, boolean persistent);
        Pointer gst_context_writable_structure(Pointer context);
        void gst_structure_set(Pointer structure, String key, Object... values);
        void gst_element_set_context(Pointer element, Pointer context);
        void gst_mini_object_unref(Pointer object);
        void gst_object_unref(Pointer object);
        Pointer gst_buffer_peek_memory(Pointer buffer, int index);
        Pointer gst_buffer_get_meta(Pointer buffer, long api);
    }
    interface Gl extends Library {
        Pointer gst_gl_display_new();
        int gst_gl_context_get_current_gl_api(int platform, Pointer major, Pointer minor);
        Pointer gst_gl_context_new_wrapped(Pointer display, Pointer handle, int platform, int api);
        boolean gst_gl_context_activate(Pointer context, boolean active);
        boolean gst_gl_context_fill_info(Pointer context, Pointer error);
        long gst_gl_context_get_type();
        void gst_context_set_gl_display(Pointer context, Pointer display);
        boolean gst_is_gl_memory(Pointer memory);
        int gst_gl_memory_get_texture_id(Pointer memory);
        int gst_gl_memory_get_texture_width(Pointer memory);
        int gst_gl_memory_get_texture_height(Pointer memory);
        long gst_gl_sync_meta_api_get_type();
        void gst_gl_sync_meta_wait(Pointer meta, Pointer context);
    }

    @Test
    public void renderVideoTexture() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        VideoTestSupport.assumeVideoAvailable();
        File video = new File(System.getProperty("gpu.experiment.video", VideoTestSupport.TEST_VIDEO.getPath()));
        assertTrue(video.isFile(), "Video does not exist: " + video);
        System.out.println("Video: " + video.getAbsolutePath());
        Core core = Native.load("gstreamer-1.0-0", Core.class);
        Gl gl = Native.load("gstgl-1.0-0", Gl.class);
        Wgl wgl = Native.load("opengl32", Wgl.class);
        AtomicReference<Sample> pending = new AtomicReference<>();
        AtomicReference<Sample> current = new AtomicReference<>();
        Object frameLock = new Object();
        AtomicLong received = new AtomicLong();
        AtomicLong rendered = new AtomicLong();
        AtomicLong displayed = new AtomicLong();
        CompletableFuture<Pointer[]> contextReady = new CompletableFuture<>();
        AtomicReference<GLContext> bridgeContext = new AtomicReference<>();
        CompletableFuture<Void> drawn = new CompletableFuture<>();
        CompletableFuture<Void> disposed = new CompletableFuture<>();
        AtomicReference<GLCanvas> secondCanvas = new AtomicReference<>();
        AtomicReference<Stage> secondStage = new AtomicReference<>();
        CompletableFuture<Void> secondDrawn = new CompletableFuture<>();
        CompletableFuture<Void> secondDisposed = new CompletableFuture<>();
        AtomicReference<Throwable> renderFailure = new AtomicReference<>();
        GLCanvas canvas = VideoTestSupport.onFx(() -> {
            GLCanvas c = new GLCanvas(new GLCanvas.Builder().setExecutor(LWJGLExecutor.LWJGL_MODULE).setFps(30));
            c.addOnInitEvent(event -> {
                try {
                    System.out.println("OpenGLFX interop: " + c.getInteropType());
                    System.out.println("OpenGL renderer: " + glGetString(GL_RENDERER));
                    Pointer display = gl.gst_gl_display_new();
                    Pointer nativeContext = wgl.wglGetCurrentContext();
                    int api = gl.gst_gl_context_get_current_gl_api(4, null, null);
                    Pointer renderContext = gl.gst_gl_context_new_wrapped(display, nativeContext, 4, api);
                    assertNotNull(renderContext);
                    assertTrue(gl.gst_gl_context_activate(renderContext, true));
                    assertTrue(gl.gst_gl_context_fill_info(renderContext, null));
                    GLContext bridge = GLContext.create(c.getContext());
                    bridgeContext.set(bridge);
                    assertTrue(bridge.makeCurrent());
                    Pointer wrapped = gl.gst_gl_context_new_wrapped(display, wgl.wglGetCurrentContext(), 4, api);
                    assertNotNull(wrapped);
                    assertTrue(gl.gst_gl_context_activate(wrapped, true));
                    assertTrue(gl.gst_gl_context_fill_info(wrapped, null));
                    gl.gst_gl_context_activate(wrapped, false);
                    assertTrue(c.getContext().makeCurrent());
                    contextReady.complete(new Pointer[]{display, wrapped, renderContext});
                } catch (Throwable t) {
                    contextReady.completeExceptionally(t);
                }
            });
            c.addOnRenderEvent(event -> {
                synchronized (frameLock) {
                    Sample next = pending.getAndSet(null);
                    Sample s = current.get();
                    if (next != null) {
                        if (s != null) s.dispose();
                        s = next;
                        current.set(s);
                        displayed.incrementAndGet();
                    }
                    if (s == null) return;
                    try {
                        Pointer buffer = Natives.getRawPointer(s.getBuffer());
                        Pointer memory = core.gst_buffer_peek_memory(buffer, 0);
                        if (!gl.gst_is_gl_memory(memory)) throw new IllegalStateException("Not GLMemory");
                        Pointer sync = core.gst_buffer_get_meta(buffer, gl.gst_gl_sync_meta_api_get_type());
                        if (sync == null) throw new IllegalStateException("No GL sync metadata");
                        gl.gst_gl_sync_meta_wait(sync, contextReady.join()[2]);
                        int texture = gl.gst_gl_memory_get_texture_id(memory);
                        int fbo = glGenFramebuffers();
                        int original = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
                        glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo);
                        glFramebufferTexture2D(GL_READ_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
                        if (glCheckFramebufferStatus(GL_READ_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE)
                            throw new IllegalStateException("Cannot read shared texture");
                        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, original);
                        glBlitFramebuffer(0, 0, gl.gst_gl_memory_get_texture_width(memory),
                                gl.gst_gl_memory_get_texture_height(memory), 0, c.getScaledHeight(), c.getScaledWidth(),
                                0, GL_COLOR_BUFFER_BIT, GL_LINEAR);
                        glFinish();
                        glBindFramebuffer(GL_READ_FRAMEBUFFER, original);
                        glDeleteFramebuffers(fbo);
                        rendered.incrementAndGet();
                        drawn.complete(null);
                    } catch (Throwable t) {
                    renderFailure.compareAndSet(null, t);
                        drawn.completeExceptionally(t);
                    }
                }
            });
            c.addOnDisposeEvent(event -> {
                try {
                    Sample sample = pending.getAndSet(null);
                    if (sample != null) sample.dispose();
                    sample = current.getAndSet(null);
                    if (sample != null) sample.dispose();
                    if (contextReady.isDone() && !contextReady.isCompletedExceptionally()) {
                        Pointer[] contexts = contextReady.join();
                        gl.gst_gl_context_activate(contexts[2], false);
                        core.gst_object_unref(contexts[2]);
                        core.gst_object_unref(contexts[1]);
                        core.gst_object_unref(contexts[0]);
                    }
                    if (bridgeContext.get() != null) bridgeContext.get().delete();
                    disposed.complete(null);
                } catch (Throwable t) {
                    disposed.completeExceptionally(t);
                }
            });
            return c;
        });
        Stage stage = VideoTestSupport.onFx(() -> {
            Stage window = new Stage();
            window.setScene(new Scene(canvas, 640, 360));
            window.show();
            return window;
        });
        PlayBin player = null;
        try {
            Pointer[] context = contextReady.get(20, TimeUnit.SECONDS);
            Bin bin = Gst.parseBinFromDescription("glupload name=upload ! glcolorconvert name=convert ! "
                    + "video/x-raw(memory:GLMemory),format=RGBA,texture-target=2D ! appsink name=frames", true);
            for (var element : new org.freedesktop.gstreamer.Element[]{bin, bin.getElementByName("upload"), bin.getElementByName("convert")}) {
                Pointer dc = core.gst_context_new("gst.gl.GLDisplay", true);
                gl.gst_context_set_gl_display(dc, context[0]);
                core.gst_element_set_context(Natives.getRawPointer(element), dc);
                core.gst_mini_object_unref(dc);
                Pointer ac = core.gst_context_new("gst.gl.app_context", true);
                core.gst_structure_set(core.gst_context_writable_structure(ac), "context", gl.gst_gl_context_get_type(), context[1], null);
                core.gst_element_set_context(Natives.getRawPointer(element), ac);
                core.gst_mini_object_unref(ac);
            }
            AppSink sink = (AppSink) bin.getElementByName("frames");
            sink.set("emit-signals", true);
            sink.set("max-buffers", 1);
            sink.set("drop", true);
            sink.connect((AppSink.NEW_PREROLL) source -> {
                Sample old = pending.getAndSet(source.pullPreroll());
                received.incrementAndGet();
                if (old != null) old.dispose();
                return FlowReturn.OK;
            });
            sink.connect((AppSink.NEW_SAMPLE) source -> {
                Sample old = pending.getAndSet(source.pullSample());
                received.incrementAndGet();
                if (old != null) old.dispose();
                return FlowReturn.OK;
            });
            player = new PlayBin("shared-texture");
            player.getBus().connect((org.freedesktop.gstreamer.Bus.ERROR) (source, code, message) ->
                    drawn.completeExceptionally(new IllegalStateException("GStreamer: " + message)));
            var flags = EnumSet.copyOf(player.getFlags());
            flags.remove(PlayFlags.AUDIO);
            flags.remove(PlayFlags.TEXT);
            player.setFlags(flags);
            player.setVideoSink(bin);
            player.setURI(VideoUri.forGStreamer(video.toURI()));
            player.play();
            drawn.get(30, TimeUnit.SECONDS);
            Thread.sleep(2000);
            describePipeline("Shared GL", player);
            long beforeFrames = received.get(), beforeDraws = rendered.get(), beforeDisplayed = displayed.get();
            long cpuStart = processCpu();
            long start = System.nanoTime();
            Thread.sleep(6000);
            long elapsed = System.nanoTime() - start;
            long cpu = processCpu() - cpuStart;
            long frameCount = received.get() - beforeFrames;
            long drawCount = rendered.get() - beforeDraws;
            long displayedCount = displayed.get() - beforeDisplayed;
            WritableImage snapshot = VideoTestSupport.onFx(() -> stage.getScene().snapshot(null));
            if (System.getProperty("gpu.experiment.snapshot") != null) {
                javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(snapshot, null), "png",
                        new java.io.File(System.getProperty("gpu.experiment.snapshot")));
            }
            int bluePixels = 0;
            for (int y = 0; y < (int)snapshot.getHeight(); y += 10)
                for (int x = 0; x < (int)snapshot.getWidth(); x += 10) {
                    int pixel = snapshot.getPixelReader().getArgb(x, y);
                    if ((pixel & 255) > ((pixel >> 16) & 255) + 15) bluePixels++;
                }
            if (System.getProperty("gpu.experiment.video") == null) {
                assertTrue(bluePixels > 100, "JavaFX snapshot did not show the blue test video: " + bluePixels);
            }
            System.out.printf("Shared GL: %.2fs wall, %.2fs process CPU, %d received, %d displayed, %d GL draws%n",
                    elapsed / 1e9, cpu / 1e9, frameCount, displayedCount, drawCount);
            VideoTestSupport.onFx(() -> {
                var shared = new GLCanvas.Builder.ContextDescription.New().setShareWith(bridgeContext.get());
                GLCanvas mirror = new GLCanvas(new GLCanvas.Builder().setExecutor(LWJGLExecutor.LWJGL_MODULE)
                        .setFps(30).setContextDescription(shared));
                AtomicReference<Pointer> mirrorContext = new AtomicReference<>();
                mirror.addOnInitEvent(event -> {
                    try {
                        int api = gl.gst_gl_context_get_current_gl_api(4, null, null);
                        Pointer wrapped = gl.gst_gl_context_new_wrapped(context[0], wgl.wglGetCurrentContext(), 4, api);
                        if (wrapped == null || !gl.gst_gl_context_activate(wrapped, true)
                                || !gl.gst_gl_context_fill_info(wrapped, null)) {
                            throw new IllegalStateException("Cannot initialize mirror context");
                        }
                        mirrorContext.set(wrapped);
                    } catch (Throwable ex) {
                        secondDrawn.completeExceptionally(ex);
                    }
                });
                mirror.addOnRenderEvent(event -> {
                    synchronized (frameLock) {
                        Sample sample = current.get();
                        if (sample == null || mirrorContext.get() == null) return;
                        try {
                            Pointer buffer = Natives.getRawPointer(sample.getBuffer());
                            Pointer memory = core.gst_buffer_peek_memory(buffer, 0);
                            int texture = gl.gst_gl_memory_get_texture_id(memory);
                            if (!glIsTexture(texture)) throw new IllegalStateException("Mirror cannot see texture " + texture);
                            Pointer sync = core.gst_buffer_get_meta(buffer, gl.gst_gl_sync_meta_api_get_type());
                            if (sync == null) throw new IllegalStateException("No GL sync metadata");
                            gl.gst_gl_sync_meta_wait(sync, mirrorContext.get());
                            int fbo = glGenFramebuffers();
                            int original = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
                            glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo);
                            glFramebufferTexture2D(GL_READ_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D,
                                    texture, 0);
                            if (glCheckFramebufferStatus(GL_READ_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE)
                                throw new IllegalStateException("Cannot read mirror texture");
                            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, original);
                            glBlitFramebuffer(0, 0, gl.gst_gl_memory_get_texture_width(memory),
                                    gl.gst_gl_memory_get_texture_height(memory), 0, mirror.getScaledHeight(),
                                    mirror.getScaledWidth(), 0, GL_COLOR_BUFFER_BIT, GL_LINEAR);
                            glFinish();
                            glBindFramebuffer(GL_READ_FRAMEBUFFER, original);
                            glDeleteFramebuffers(fbo);
                            secondDrawn.complete(null);
                        } catch (Throwable ex) {
                            renderFailure.compareAndSet(null, ex);
                            secondDrawn.completeExceptionally(ex);
                        }
                    }
                });
                mirror.addOnDisposeEvent(event -> {
                    Pointer wrapped = mirrorContext.get();
                    if (wrapped != null) {
                        gl.gst_gl_context_activate(wrapped, false);
                        core.gst_object_unref(wrapped);
                    }
                    secondDisposed.complete(null);
                });
                Stage window = new Stage();
                window.setScene(new Scene(mirror, 320, 180));
                secondCanvas.set(mirror);
                secondStage.set(window);
                window.show();
            });
            secondDrawn.get(30, TimeUnit.SECONDS);
            Thread.sleep(1000);
            WritableImage mirrorImage = VideoTestSupport.onFx(() -> secondStage.get().getScene().snapshot(null));
            if (System.getProperty("gpu.experiment.snapshot") != null) {
                javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(mirrorImage, null), "png",
                        new java.io.File(System.getProperty("gpu.experiment.snapshot") + ".mirror.png"));
                WritableImage mainImage = VideoTestSupport.onFx(() -> stage.getScene().snapshot(null));
                javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(mainImage, null), "png",
                        new java.io.File(System.getProperty("gpu.experiment.snapshot") + ".main.png"));
            }
            int distinctPixels = 0;
            int firstPixel = mirrorImage.getPixelReader().getArgb(0, 0);
            for (int y = 0; y < mirrorImage.getHeight(); y += 10) {
                for (int x = 0; x < mirrorImage.getWidth(); x += 10) {
                    if (mirrorImage.getPixelReader().getArgb(x, y) != firstPixel) distinctPixels++;
                }
            }
            assertTrue(distinctPixels > 50, "Mirror did not render the video");
            if (renderFailure.get() != null) throw new AssertionError("Rendering failed", renderFailure.get());
            VideoTestSupport.onFx(() -> {
                secondCanvas.get().dispose();
                secondStage.get().close();
            });
            secondDisposed.get(10, TimeUnit.SECONDS);
            secondCanvas.set(null);
            secondStage.set(null);
        } finally {
            if (player != null) {
                player.stop();
                player.getState();
                player.dispose();
            }
            VideoTestSupport.onFx(() -> {
                if (secondCanvas.get() != null) {
                    secondCanvas.get().dispose();
                    secondStage.get().close();
                }
            });
            if (secondCanvas.get() != null) secondDisposed.get(10, TimeUnit.SECONDS);
            VideoTestSupport.onFx(() -> {
                canvas.dispose();
                stage.close();
            });
            disposed.get(10, TimeUnit.SECONDS);
        }
        benchmarkExisting(video);
    }

    private static long processCpu() {
        return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean())
                .getProcessCpuTime();
    }

    private static void describePipeline(String name, PlayBin player) {
        player.getElementsRecursive().stream().filter(element -> element.getFactory() != null)
                .filter(element -> element.getFactory().getName().toLowerCase().contains("dec"))
                .forEach(element -> {
                    var pad = element.getStaticPad("src");
                    System.out.println(name + " decoder: " + element.getFactory().getName()
                            + ", output: " + (pad == null ? "unavailable" : pad.getCurrentCaps()));
                });
    }

    private static void benchmarkExisting(File video) throws Exception {
        AtomicLong received = new AtomicLong();
        FXImageSink sink = VideoTestSupport.onFx(() -> {
            FXImageSink s = new FXImageSink();
            s.setOnFrame(received::incrementAndGet);
            return s;
        });
        Stage stage = VideoTestSupport.onFx(() -> {
            ImageView view = new ImageView();
            view.setFitWidth(640);
            view.setFitHeight(360);
            view.imageProperty().bind(sink.imageProperty());
            Stage window = new Stage();
            window.setScene(new Scene(new javafx.scene.layout.StackPane(view), 640, 360));
            window.show();
            return window;
        });
        PlayBin player = new PlayBin("existing-sink");
        try {
            var flags = EnumSet.copyOf(player.getFlags());
            flags.remove(PlayFlags.AUDIO);
            flags.remove(PlayFlags.TEXT);
            player.setFlags(flags);
            player.setVideoSink(sink.getSinkElement());
            player.setURI(VideoUri.forGStreamer(video.toURI()));
            player.play();
            assertTrue(VideoTestSupport.waitFor(() -> received.get() > 0, 30000));
            Thread.sleep(2000);
            describePipeline("Existing sink", player);
            long beforeFrames = received.get();
            long cpuStart = processCpu();
            long start = System.nanoTime();
            Thread.sleep(6000);
            long elapsed = System.nanoTime() - start;
            long cpu = processCpu() - cpuStart;
            long frames = received.get() - beforeFrames;
            System.out.printf("Existing sink: %.2fs wall, %.2fs process CPU, %d video frames%n",
                    elapsed / 1e9, cpu / 1e9, frames);
        } finally {
            player.stop();
            player.getState();
            VideoTestSupport.onFx(sink::dispose);
            player.dispose();
            VideoTestSupport.onFx(stage::close);
        }
    }
}
