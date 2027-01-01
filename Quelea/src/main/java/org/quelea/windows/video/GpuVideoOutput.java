package org.quelea.windows.video;

import com.huskerdev.grapl.gl.GLContext;
import com.huskerdev.grapl.gl.GLProfile;
import com.huskerdev.grapl.gl.platforms.linux.egl.EGLContext;
import com.huskerdev.grapl.gl.platforms.linux.egl.EGLManager;
import com.huskerdev.grapl.gl.platforms.linux.glx.GLXContext;
import com.huskerdev.grapl.gl.platforms.macos.CGLContext;
import com.huskerdev.grapl.gl.platforms.win.WGLContext;
import com.huskerdev.openglfx.canvas.GLCanvas;
import com.huskerdev.openglfx.internal.GLInteropType;
import com.huskerdev.openglfx.internal.NGGLCanvas;
import com.huskerdev.openglfx.lwjgl.LWJGLExecutor;
import com.sun.javafx.scene.NodeHelper;
import com.sun.javafx.tk.quantum.QuantumToolkit;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.util.Duration;
import org.freedesktop.gstreamer.Bin;
import org.freedesktop.gstreamer.FlowReturn;
import org.freedesktop.gstreamer.ElementFactory;
import org.freedesktop.gstreamer.Gst;
import org.freedesktop.gstreamer.Sample;
import org.freedesktop.gstreamer.elements.AppSink;
import org.freedesktop.gstreamer.glib.Natives;
import org.quelea.services.utils.LoggerUtils;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL30.*;

/**
 * Shared OpenGL video output. View creation and disposal run on the FX
 * thread; frame delivery, rendering and retired-frame cleanup run elsewhere.
 */
final class GpuVideoOutput {
    // GstGLPlatform values, determined from the actual Grapl context.
    private static final int EGL = 1, GLX = 2, WGL = 4, CGL = 8;
    private static final Logger LOGGER = LoggerUtils.getLogger();
    private static final AtomicInteger ACTIVE_OUTPUTS = new AtomicInteger();
    // GObject types and their native vtables are registered for the lifetime
    // of the process. Letting JNA unload a library between players invalidates
    // those vtables and a subsequent load tries to register the types twice.
    private static final Map<Class<?>, Library> LIBRARIES = new ConcurrentHashMap<>();
    private final Field renderThread;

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
        Pointer gst_gl_display_x11_new_with_display(Pointer display);
        Pointer gst_gl_display_egl_new_with_egl_display(Pointer display);
        Pointer gst_gl_context_get_current_gl_context(int platform);
        int gst_gl_context_get_current_gl_api(int platform, Pointer major, Pointer minor);
        Pointer gst_gl_context_new_wrapped(Pointer display, Pointer handle, int platform, int api);
        boolean gst_gl_context_activate(Pointer context, boolean active);
        boolean gst_gl_context_fill_info(Pointer context, Pointer error);
        long gst_gl_context_get_type();
        void gst_context_set_gl_display(Pointer context, Pointer display);
        boolean gst_is_gl_memory(Pointer memory);
        int gst_gl_memory_get_texture_id(Pointer memory);
        long gst_gl_sync_meta_api_get_type();
        void gst_gl_sync_meta_wait(Pointer meta, Pointer context);
    }

    private final Core core;
    private final Gl gl;
    private final int platform;
    private final List<GpuVideoRoute> routes;
    private final long adapterLuid;
    private final Map<String, Boolean> matchingAdapters = new ConcurrentHashMap<>();
    private final DmaBufVideo dmaBuf;
    private GpuColorConverter colorConverter;
    private AppSink currentSink;
    private Pointer convertedFrame;
    private GpuVideoRoute currentRoute;
    private Consumer<Throwable> streamFailure;
    private long failedGeneration = -1;
    private final GLContext shareContext;
    private final Pointer display;
    private final Pointer wrappedContext;
    private final Consumer<Throwable> failure;
    private final AtomicBoolean failed = new AtomicBoolean();
    private final AtomicLong renderedGeneration = new AtomicLong(-1);
    private final Object frameLock = new Object();
    private volatile boolean preserveRatio = true;
    private final List<View> views = new ArrayList<>();
    private final AtomicLong firstFrameGeneration = new AtomicLong(-1);
    private Sample frame;
    private volatile long frameGeneration;
    private final AtomicLong generation = new AtomicLong();
    private boolean closed;
    private final AtomicInteger closingViews = new AtomicInteger();

    GpuVideoOutput(Consumer<Throwable> failure) {
        if (Native.POINTER_SIZE != Long.BYTES) {
            throw new UnsupportedOperationException("GPU video output is unavailable on this platform");
        }
        this.failure = failure;
        try {
            Class.forName(GLCanvas.class.getName(), true, GLCanvas.class.getClassLoader());
            // OpenGLFX 4.2.3 does not signal disposal for a peer whose render
            // thread was never started. Check that state under the Prism lock.
            // If a later version changes this field, initialization fails and
            // the video player uses the image sink instead.
            renderThread = NGGLCanvas.class.getDeclaredField("renderThread");
            renderThread.setAccessible(true);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("OpenGLFX is unavailable", ex);
        }
        core = load("gstreamer", Core.class);
        gl = load("gstgl", Gl.class);
        GLContext context = createShareContext();
        Pointer displayPtr = null;
        Pointer wrapped = null;
        boolean active = false;
        try {
            if (!context.makeCurrent()) throw new IllegalStateException("Cannot make GL context current");
            if (context instanceof GLXContext glx) {
                platform = GLX;
                displayPtr = gl.gst_gl_display_x11_new_with_display(new Pointer(glx.getDisplay()));
            } else if (context instanceof EGLContext egl) {
                platform = EGL;
                displayPtr = gl.gst_gl_display_egl_new_with_egl_display(new Pointer(egl.getDisplay()));
            } else if (context instanceof WGLContext || context instanceof CGLContext) {
                platform = context instanceof WGLContext ? WGL : CGL;
                displayPtr = gl.gst_gl_display_new();
            } else {
                throw new UnsupportedOperationException("Unsupported native OpenGL context");
            }
            if (displayPtr == null) throw new IllegalStateException("Cannot share the OpenGL display");
            wrapped = wrapCurrent(displayPtr);
            if (wrapped == null || !(active = gl.gst_gl_context_activate(wrapped, true))
                    || !gl.gst_gl_context_fill_info(wrapped, null)) {
                throw new IllegalStateException("Cannot initialize GStreamer GL context");
            }
            gl.gst_gl_context_activate(wrapped, false);
            active = false;
            dmaBuf = context instanceof EGLContext egl ? DmaBufVideo.open(egl) : null;
            adapterLuid = platform == WGL && context.getExtensions().contains("GL_EXT_memory_object_win32")
                    ? D3dGlTexture.adapterLuid() : 0;
            routes = GpuVideoRoute.available(platform == CGL, platform == WGL
                    && context.hasFunction("wglDXOpenDeviceNV"), adapterLuid != 0, dmaBuf != null);
            if (routes.isEmpty()) throw new UnsupportedOperationException("No GPU video decoder available");
        } catch (Throwable ex) {
            if (active) gl.gst_gl_context_activate(wrapped, false);
            if (wrapped != null) core.gst_object_unref(wrapped);
            if (displayPtr != null) core.gst_object_unref(displayPtr);
            clearCurrent(context);
            context.delete();
            throw ex;
        }
        clearCurrent(context);
        shareContext = context;
        display = displayPtr;
        wrappedContext = wrapped;
        ACTIVE_OUTPUTS.incrementAndGet();
    }

    private static GLContext createShareContext() {
        if (com.sun.jna.Platform.isLinux()) {
            // Use EGL for the video render threads. Prism keeps its own GLX
            // context and OpenGLFX bridges the two with external GPU memory.
            try {
                EGLContext egl = new EGLManager().createContext(GLProfile.CORE, 0, 3, 3, false);
                if (egl.getHandle() != 0) return egl;
            } catch (RuntimeException | LinkageError ex) {
                LOGGER.log(Level.FINE, "EGL unavailable, trying the default GL context", ex);
            }
        }
        return GLContext.create();
    }

    private static void clearCurrent(GLContext context) {
        if (context instanceof EGLContext) EGLContext.Companion.clear();
        else GLContext.clear();
    }

    static <T extends Library> T load(String name, Class<T> api) {
        return api.cast(LIBRARIES.computeIfAbsent(api, key -> {
            String library = name + "-1.0";
            if (com.sun.jna.Platform.isWindows()) library += "-0";
            if (com.sun.jna.Platform.isLinux()) library = "lib" + library + ".so.0";
            return Native.load(library, api);
        }));
    }

    private Pointer wrapCurrent(Pointer nativeDisplay) {
        Pointer handle = gl.gst_gl_context_get_current_gl_context(platform);
        int api = gl.gst_gl_context_get_current_gl_api(platform, null, null);
        return handle == null || api == 0 ? null
                : gl.gst_gl_context_new_wrapped(nativeDisplay, handle, platform, api);
    }

    List<GpuVideoRoute> routes() {
        return routes;
    }

    boolean allows(GpuVideoRoute route, ElementFactory factory) {
        if (!route.allows(factory)) return false;
        if (!GpuVideoRoute.isVideoDecoder(factory)) return true;
        boolean vaDecoder = dmaBuf != null && "va".equals(factory.getPluginName());
        if (!vaDecoder && (adapterLuid == 0 || route != GpuVideoRoute.D3D11 && route != GpuVideoRoute.D3D12)) {
            return true;
        }
        return matchingAdapters.computeIfAbsent(factory.getName(), name -> {
            try (var decoder = factory.create(null)) {
                if (decoder == null) return false;
                if (vaDecoder) return dmaBuf.matchesVaDevice(decoder.get("device-path"));
                return decoder.listPropertyNames().contains("adapter-luid")
                        && decoder.get("adapter-luid") instanceof Number id && id.longValue() == adapterLuid;
            }
        });
    }

    static int activeOutputs() {
        return ACTIVE_OUTPUTS.get();
    }

    void setPreserveRatio(boolean preserve) {
        preserveRatio = preserve;
    }

    Node createView() {
        GLCanvas.Builder.ContextDescription shared;
        GLContext eglView = null;
        if (shareContext instanceof EGLContext) {
            eglView = new EGLManager().createContext(GLProfile.CORE, shareContext.getHandle(), 3, 3, false);
            if (eglView.getHandle() == 0) throw new IllegalStateException("Cannot share EGL video context");
            shared = new GLCanvas.Builder.ContextDescription.Existing(eglView);
        } else {
            shared = new GLCanvas.Builder.ContextDescription.New().setShareWith(shareContext);
        }
        GLCanvas canvas;
        try {
            canvas = new GLCanvas(new GLCanvas.Builder()
                    .setExecutor(LWJGLExecutor.LWJGL_MODULE).setFps(60).setContextDescription(shared));
        } catch (RuntimeException | Error ex) {
            if (eglView != null) eglView.delete();
            throw ex;
        }
        // OpenGLFX's default minimum is 400 x 400, which makes it overflow
        // smaller live and preview canvases unless explicitly overridden.
        canvas.setMinSize(0, 0);
        if (canvas.getInteropType() == GLInteropType.Blit) {
            canvas.getContext().delete();
            throw new UnsupportedOperationException("JavaFX GPU texture sharing is unavailable");
        }
        View view = new View(canvas);
        canvas.sceneProperty().addListener((observable, oldScene, newScene) -> {
            if (newScene != null) {
                view.attached = true;
                if (firstFrameGeneration.get() == generation.get()) view.checkForFrames();
            }
        });
        final Pointer[] viewContext = new Pointer[1];
        canvas.addOnInitEvent(event -> {
            Pointer ptr = null;
            boolean active = false;
            try {
                ptr = wrapCurrent(display);
                if (ptr == null || !(active = gl.gst_gl_context_activate(ptr, true))
                        || !gl.gst_gl_context_fill_info(ptr, null)) {
                    throw new IllegalStateException("Cannot initialize video render context");
                }
                viewContext[0] = ptr;
            } catch (Throwable ex) {
                if (active) gl.gst_gl_context_activate(ptr, false);
                if (ptr != null) core.gst_object_unref(ptr);
                fail(ex);
            }
        });
        canvas.addOnRenderEvent(event -> {
            synchronized (frameLock) {
                if (closed || viewContext[0] == null || failedGeneration == generation.get()) return;
                if (frame == null || frameGeneration != generation.get()) {
                    glClearColor(0, 0, 0, 0);
                    glClear(GL_COLOR_BUFFER_BIT);
                    return;
                }
                int fbo = 0;
                int importedTexture = 0;
                int previousRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
                long renderingGeneration = frameGeneration;
                try {
                    Pointer buffer = Natives.getRawPointer(frame.getBuffer());
                    Pointer memory = core.gst_buffer_peek_memory(buffer, 0);
                    int width = frame.getCaps().getStructure(0).getInteger("width");
                    int height = frame.getCaps().getStructure(0).getInteger("height");
                    fbo = glGenFramebuffers();
                    glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo);
                    int texture;
                    if (currentRoute == GpuVideoRoute.D3D11) {
                        texture = view.d3d.lock(memory);
                    } else if (currentRoute == GpuVideoRoute.D3D12) {
                        importedTexture = D3dGlTexture.importD3d12(memory);
                        texture = importedTexture;
                    } else {
                        if (currentRoute != GpuVideoRoute.GL) {
                            boolean cuda = currentRoute == GpuVideoRoute.CUDA;
                            if (colorConverter == null) colorConverter = new GpuColorConverter(core, display,
                                    wrappedContext, cuda ? Natives.getRawPointer(currentSink) : null);
                            if (convertedFrame == null) convertedFrame = cuda ? colorConverter.convertCuda(frame)
                                    : colorConverter.convertDmaBuf(frame, dmaBuf, currentRoute == GpuVideoRoute.VA);
                            buffer = convertedFrame;
                            memory = core.gst_buffer_peek_memory(buffer, 0);
                        }
                        if (memory == null || !gl.gst_is_gl_memory(memory)) {
                            throw new IllegalStateException("Expected an OpenGL texture");
                        }
                        Pointer sync = core.gst_buffer_get_meta(buffer, gl.gst_gl_sync_meta_api_get_type());
                        if (sync == null) throw new IllegalStateException("Missing video synchronization metadata");
                        gl.gst_gl_sync_meta_wait(sync, viewContext[0]);
                        texture = gl.gst_gl_memory_get_texture_id(memory);
                    }
                    glFramebufferTexture2D(GL_READ_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
                    if (glCheckFramebufferStatus(GL_READ_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
                        throw new IllegalStateException("Cannot access video texture");
                    }
                    int outputWidth = canvas.getScaledWidth();
                    int outputHeight = canvas.getScaledHeight();
                    int fittedWidth = outputWidth;
                    int fittedHeight = outputHeight;
                    if (preserveRatio) {
                        double scale = Math.min((double) outputWidth / width, (double) outputHeight / height);
                        fittedWidth = (int) Math.round(width * scale);
                        fittedHeight = (int) Math.round(height * scale);
                    }
                    int x = (outputWidth - fittedWidth) / 2;
                    int y = (outputHeight - fittedHeight) / 2;
                    glClearColor(0, 0, 0, 0);
                    glClear(GL_COLOR_BUFFER_BIT);
                    glBlitFramebuffer(0, 0, width, height, x, y + fittedHeight, x + fittedWidth,
                            y, GL_COLOR_BUFFER_BIT, GL_LINEAR);
                    // A buffer can be returned to GStreamer as soon as the lock
                    // is released, so finish all reads from its texture first.
                    glFinish();
                    view.renderedGeneration.set(renderingGeneration);
                    if (renderedGeneration.getAndSet(renderingGeneration) != renderingGeneration) {
                        LOGGER.log(Level.INFO, "GPU video rendered from {0} at {1} x {2}",
                                new Object[]{currentRoute.memory, width, height});
                    }
                } catch (Throwable ex) {
                    failStream(renderingGeneration, ex);
                } finally {
                    glBindFramebuffer(GL_READ_FRAMEBUFFER, previousRead);
                    if (fbo != 0) glDeleteFramebuffers(fbo);
                    if (importedTexture != 0) glDeleteTextures(importedTexture);
                    view.d3d.unlock();
                }
            }
        });
        canvas.addOnDisposeEvent(event -> {
            view.d3d.close();
            if (viewContext[0] != null) {
                gl.gst_gl_context_activate(viewContext[0], false);
                core.gst_object_unref(viewContext[0]);
            }
            viewClosed(view);
        });
        views.add(view);
        if (firstFrameGeneration.get() == generation.get()) view.checkForFrames();
        return canvas;
    }

    Bin createSink(GpuVideoRoute route, Consumer<Throwable> onFailure) {
        long sinkGeneration;
        synchronized (frameLock) {
            sinkGeneration = generation.incrementAndGet();
            releaseConvertedFrame();
            if (colorConverter != null) {
                colorConverter.close();
                colorConverter = null;
            }
            currentRoute = route;
            streamFailure = onFailure;
        }
        // PlayBin's software deinterlacer would download the frames. Restrict
        // this path to progressive video so interlaced input uses the fallback.
        Bin bin = Gst.parseBinFromDescription("capsfilter caps=\"" + route.caps()
                + ",interlace-mode=progressive\" ! " + route.converter + "appsink name=frames", true);
        try {
            for (var element : route == GpuVideoRoute.GL ? List.of(bin, bin.getElementByName("convert")) : List.of(bin)) {
                Pointer dc = core.gst_context_new("gst.gl.GLDisplay", true);
                try {
                    gl.gst_context_set_gl_display(dc, display);
                    core.gst_element_set_context(Natives.getRawPointer(element), dc);
                } finally {
                    core.gst_mini_object_unref(dc);
                }
                Pointer ac = core.gst_context_new("gst.gl.app_context", true);
                try {
                    core.gst_structure_set(core.gst_context_writable_structure(ac), "context",
                            gl.gst_gl_context_get_type(), wrappedContext, null);
                    core.gst_element_set_context(Natives.getRawPointer(element), ac);
                } finally {
                    core.gst_mini_object_unref(ac);
                }
            }
            AppSink sink = (AppSink) bin.getElementByName("frames");
            if (route == GpuVideoRoute.VA || route == GpuVideoRoute.DMA_BUF) dmaBuf.requestVideoMetadata(sink);
            synchronized (frameLock) { currentSink = sink; }
            sink.set("enable-last-sample", false);
            sink.set("emit-signals", true);
            sink.set("max-buffers", 1);
            sink.set("drop", true);
            sink.connect((AppSink.NEW_PREROLL) source -> offer(source.pullPreroll(), sinkGeneration));
            sink.connect((AppSink.NEW_SAMPLE) source -> offer(source.pullSample(), sinkGeneration));
            return bin;
        } catch (Throwable ex) {
            bin.dispose();
            throw ex;
        }
    }

    boolean hasRendered() {
        return renderedGeneration.get() == generation.get();
    }

    boolean hasVisibleView() {
        return views.stream().anyMatch(view -> isShowing(view.canvas));
    }

    private FlowReturn offer(Sample sample, long sinkGeneration) {
        if (sample == null) return FlowReturn.OK;
        boolean notifyFirst = false;
        synchronized (frameLock) {
            if (closed || generation.get() != sinkGeneration) {
                sample.dispose();
            } else {
                releaseConvertedFrame();
                Sample old = frame;
                frame = sample;
                frameGeneration = sinkGeneration;
                if (old != null) old.dispose();
                notifyFirst = firstFrameGeneration.getAndSet(sinkGeneration) != sinkGeneration;
            }
        }
        if (notifyFirst) {
            Platform.runLater(() -> {
                if (!closed && firstFrameGeneration.get() == generation.get()) {
                    for (View view : views) view.checkForFrames();
                }
            });
        }
        return FlowReturn.OK;
    }

    long invalidate() {
        long retiredGeneration = generation.incrementAndGet();
        return retiredGeneration;
    }

    void clear(long retiredGeneration) {
        synchronized (frameLock) {
            if (generation.get() == retiredGeneration) {
                releaseConvertedFrame();
                if (frame != null) frame.dispose();
                frame = null;
                currentSink = null;
                if (colorConverter != null) {
                    colorConverter.close();
                    colorConverter = null;
                }
            }
        }
    }

    /** Dispose views on their render threads before releasing the shared context. */
    void close() {
        synchronized (frameLock) {
            if (closed) return;
            closed = true;
            generation.incrementAndGet();
            if (frame != null) {
                releaseConvertedFrame();
                frame.dispose();
                frame = null;
            }
        }
        closingViews.set(views.size() + 1);
        for (View view : views) {
            GLCanvas canvas = view.canvas;
            if (view.timeout != null) view.timeout.stop();
            if (!view.attached) {
                canvas.getContext().delete();
                viewClosed(view);
                continue;
            }
            try {
                Thread thread = QuantumToolkit.runWithRenderLock(() -> {
                    canvas.dispose();
                    NGGLCanvas peer = NodeHelper.getPeer(canvas);
                    try {
                        return (Thread) renderThread.get(peer);
                    } catch (IllegalAccessException ex) {
                        throw new IllegalStateException("Cannot inspect OpenGLFX renderer", ex);
                    }
                });
                if (thread == null || (!thread.isAlive() && !view.releaseCounted.get())) {
                    canvas.getContext().delete();
                    viewClosed(view);
                }
            } catch (RuntimeException | LinkageError ex) {
                // An active render thread may still own the context. Leaving
                // it alive is safer than destroying native resources in use.
                LOGGER.log(Level.WARNING, "Could not release GPU video view", ex);
            }
        }
        views.clear();
        viewClosed();
    }

    private final class View {
        private final GLCanvas canvas;
        private final D3dGlTexture d3d = new D3dGlTexture();
        private final AtomicLong renderedGeneration = new AtomicLong(-1);
        private final AtomicBoolean releaseCounted = new AtomicBoolean();
        private PauseTransition timeout;
        private boolean attached;

        private View(GLCanvas canvas) {
            this.canvas = canvas;
        }

        private void checkForFrames() {
            long expected = generation.get();
            if (renderedGeneration.get() == expected) return;
            if (timeout != null) timeout.stop();
            timeout = new PauseTransition(Duration.seconds(10));
            timeout.setOnFinished(event -> {
                if (!closed && generation.get() == expected && firstFrameGeneration.get() == expected
                        && frameGeneration == expected && renderedGeneration.get() != expected && isShowing(canvas)) {
                    fail(new IllegalStateException("A GPU video view did not render a frame"));
                }
            });
            timeout.play();
        }
    }

    private static boolean isShowing(Node node) {
        if (node.getScene() == null || node.getScene().getWindow() == null
                || !node.getScene().getWindow().isShowing()) return false;
        for (Node current = node; current != null; current = current.getParent()) {
            if (!current.isVisible()) return false;
        }
        return true;
    }

    private void viewClosed() {
        if (closingViews.decrementAndGet() == 0) {
            try {
                if (colorConverter != null) colorConverter.close();
                core.gst_object_unref(wrappedContext);
                core.gst_object_unref(display);
                shareContext.delete();
            } finally {
                ACTIVE_OUTPUTS.decrementAndGet();
            }
        }
    }

    private void viewClosed(View view) {
        if (view.releaseCounted.compareAndSet(false, true)) viewClosed();
    }

    private void releaseConvertedFrame() {
        if (convertedFrame != null) {
            core.gst_mini_object_unref(convertedFrame);
            convertedFrame = null;
        }
    }

    private void failStream(long id, Throwable error) {
        if (failedGeneration == id) return;
        failedGeneration = id;
        Consumer<Throwable> callback = streamFailure;
        Platform.runLater(() -> {
            if (!closed && generation.get() == id) callback.accept(error);
        });
    }

    private void fail(Throwable ex) {
        if (failed.compareAndSet(false, true)) {
            Platform.runLater(() -> failure.accept(ex));
        }
    }
}
