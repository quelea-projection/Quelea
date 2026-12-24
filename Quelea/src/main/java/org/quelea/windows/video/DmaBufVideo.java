package org.quelea.windows.video;

import com.huskerdev.grapl.gl.platforms.linux.egl.EGLContext;
import com.sun.jna.Callback;
import com.sun.jna.Function;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import org.freedesktop.gstreamer.Caps;
import org.freedesktop.gstreamer.Sample;
import org.freedesktop.gstreamer.elements.AppSink;
import org.freedesktop.gstreamer.glib.Natives;
import org.lwjgl.opengl.EXTEGLImageStorage;
import org.lwjgl.opengl.GL;
import org.quelea.services.utils.LoggerUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Collectors;
import java.util.logging.Level;

import static org.lwjgl.opengl.GL11.*;

/** Imports Linux DRM PRIME surfaces through EGL, preserving their DRM modifiers. */
final class DmaBufVideo {
    interface Egl extends Library {
        String eglQueryString(Pointer display, int name);
        Pointer eglGetProcAddress(String name);
    }

    interface Va extends Library {
        int vaSyncSurface(Pointer display, int surface);
        int vaExportSurfaceHandle(Pointer display, int surface, int type, int flags, Pointer descriptor);
    }

    interface GstVa extends Library {
        Pointer gst_va_memory_peek_display(Pointer memory);
        Pointer gst_va_display_get_va_dpy(Pointer display);
        int gst_va_memory_get_surface(Pointer memory);
    }

    interface LibC extends Library {
        int close(int fd);
    }

    interface Buffer extends Library {
        void gst_query_add_allocation_meta(Pointer query, long api, Pointer params);
        Pointer gst_buffer_get_meta(Pointer buffer, long api);
        Pointer gst_buffer_peek_memory(Pointer buffer, int index);
        boolean gst_buffer_find_memory(Pointer buffer, long offset, long size, int[] index, int[] count, long[] skip);
        long gst_memory_get_sizes(Pointer memory, long[] offset, Pointer max);
    }

    interface Allocators extends Library {
        boolean gst_is_dmabuf_memory(Pointer memory);
        int gst_dmabuf_memory_get_fd(Pointer memory);
    }

    interface Video extends Library {
        Pointer gst_buffer_get_video_meta(Pointer buffer);
        long gst_video_meta_api_get_type();
        long gst_video_crop_meta_api_get_type();
    }

    enum Layout {
        NV12("NV12", 2, 1, 2, 2), NV21("NV21", 2, 1, 2, 2),
        NV16("NV16", 2, 1, 2, 1), NV61("NV61", 2, 1, 2, 1),
        YU12("I420", 3, 1, 2, 2), YV12("YV12", 3, 1, 2, 2),
        YU16("Y42B", 3, 1, 2, 1), YU24("Y444", 3, 1, 1, 1),
        YU11("Y41B", 3, 1, 4, 1), P010("P010_10LE", 2, 2, 2, 2),
        P012("P012_LE", 2, 2, 2, 2), P016("P016_LE", 2, 2, 2, 2);

        final String gstFormat;
        final int planes, componentBytes, horizontalSubsampling, verticalSubsampling;

        Layout(String gstFormat, int planes, int componentBytes, int horizontalSubsampling, int verticalSubsampling) {
            this.gstFormat = gstFormat;
            this.planes = planes;
            this.componentBytes = componentBytes;
            this.horizontalSubsampling = horizontalSubsampling;
            this.verticalSubsampling = verticalSubsampling;
        }

        static String formats(boolean va) {
            return Arrays.stream(values()).map(layout -> va ? layout.gstFormat : layout.name())
                    .collect(Collectors.joining(",", "(string){", "}"));
        }

        int width(int w, int plane) {
            return plane == 0 ? w : Math.ceilDiv(w, horizontalSubsampling);
        }

        int height(int h, int plane) {
            return plane == 0 ? h : Math.ceilDiv(h, verticalSubsampling);
        }

        static Layout fromCaps(Caps caps, boolean va) {
            // These exact fourcc strings denote linear layouts. A modifier
            // suffix must never be stripped when reinterpreting YUV planes.
            if (!va) return valueOf(caps.getStructure(0).getString("drm-format"));
            String format = caps.getStructure(0).getString("format");
            for (Layout layout : values()) if (layout.gstFormat.equals(format)) return layout;
            throw new IllegalArgumentException("Unsupported VA format " + format);
        }
    }

    private final Buffer buffers = GpuVideoOutput.load("gstreamer", Buffer.class);
    private final Allocators alloc = GpuVideoOutput.load("gstallocators", Allocators.class);
    private final Video video = GpuVideoOutput.load("gstvideo", Video.class);

    private final Egl egl = Native.load("libEGL.so.1", Egl.class);
    private final LibC libc = Native.load("c", LibC.class);
    private final Pointer display;
    private final Function createImage, destroyImage;
    private final boolean modifiers;
    private final String renderNode;

    static DmaBufVideo open(EGLContext context) {
        try {
            // appsink gained propose-allocation in 1.24. Without it, VA
            // decoders may perform a host copy to apply a crop.
            if (!org.freedesktop.gstreamer.Gst.getVersion().checkSatisfies(
                    org.freedesktop.gstreamer.Version.of(1, 24))) return null;
            return new DmaBufVideo(context);
        } catch (RuntimeException | LinkageError ex) {
            LoggerUtils.getLogger().log(Level.FINE, "DMA-BUF import unavailable", ex);
            return null;
        }
    }

    private DmaBufVideo(EGLContext context) {
        display = new Pointer(context.getDisplay());
        String extensions = " " + egl.eglQueryString(display, 0x3055) + " ";
        if (!extensions.contains(" EGL_EXT_image_dma_buf_import ")) {
            throw new IllegalStateException("EGL cannot import DMA-BUFs");
        }
        modifiers = extensions.contains(" EGL_EXT_image_dma_buf_import_modifiers ");
        renderNode = renderNode();
        createImage = Function.getFunction(egl.eglGetProcAddress("eglCreateImageKHR"));
        destroyImage = Function.getFunction(egl.eglGetProcAddress("eglDestroyImageKHR"));
    }

    private String renderNode() {
        Pointer query = egl.eglGetProcAddress("eglQueryDisplayAttribEXT");
        Pointer deviceString = egl.eglGetProcAddress("eglQueryDeviceStringEXT");
        if (query == null || deviceString == null) return null;
        long[] device = new long[1];
        if (Function.getFunction(query).invokeInt(new Object[]{display, 0x322C, device}) == 0 || device[0] == 0) {
            return null;
        }
        var queryString = Function.getFunction(deviceString);
        Pointer eglDevice = new Pointer(device[0]);
        String node = queryString.invokeString(new Object[]{eglDevice, 0x3377}, false); // EGL_DRM_RENDER_NODE_FILE_EXT
        return node != null ? node : queryString.invokeString(new Object[]{eglDevice, 0x3233}, false); // EGL_DRM_DEVICE_FILE_EXT
    }

    boolean matchesVaDevice(Object decoderPath) {
        if (renderNode == null || !(decoderPath instanceof String path)) return false;
        try {
            Path egl = Path.of(renderNode).toRealPath(), va = Path.of(path).toRealPath();
            if (Files.isSameFile(egl, va)) return true;
            // Older EGL drivers expose a primary node rather than a render node.
            Path drm = Path.of("/sys/class/drm");
            return Files.isSameFile(drm.resolve(egl.getFileName()).resolve("device"),
                    drm.resolve(va.getFileName()).resolve("device"));
        } catch (java.io.IOException ex) {
            return false;
        }
    }

    // Only load the VA libraries when receiving VAMemory. Other DMA-BUF
    // producers can use EGL without a VA driver.
    private static class VaApi {
        static final GstVa GST = GpuVideoOutput.load("gstva", GstVa.class);
        static final Va VA = Native.load("libva.so.2", Va.class);
    }

    interface ProposeAllocation extends Callback {
        boolean invoke(Pointer sink, Pointer query, Pointer userData);
    }

    void requestVideoMetadata(AppSink sink) {
        // Without these allocation metas, a VA decoder may map and copy to
        // remove padding/cropping, even when its negotiated caps say VAMemory.
        ProposeAllocation propose = (element, query, data) -> {
            buffers.gst_query_add_allocation_meta(query, video.gst_video_meta_api_get_type(), null);
            buffers.gst_query_add_allocation_meta(query, video.gst_video_crop_meta_api_get_type(), null);
            return true;
        };
        sink.connect("propose-allocation", ProposeAllocation.class, propose, propose);
    }

    Pointer[] importPlanes(Sample sample, Layout layout, boolean va) {
        Pointer buffer = Natives.getRawPointer(sample.getBuffer());
        Pointer meta = video.gst_buffer_get_video_meta(buffer);
        // Public 64-bit GstVideoMeta prefix (GstMeta, buffer, flags, format,
        // id, width, height, n_planes, offset[4], stride[4]).
        if (!va && (meta == null || meta.getInt(44) != layout.planes)) {
            throw new IllegalStateException("Decoder did not supply DMA-BUF plane metadata");
        }
        var caps = sample.getCaps().getStructure(0);
        int width = caps.getInteger("width"), height = caps.getInteger("height");
        Pointer crop = buffers.gst_buffer_get_meta(buffer, video.gst_video_crop_meta_api_get_type());
        if (crop != null && (crop.getInt(16) != 0 || crop.getInt(20) != 0)) {
            throw new IllegalStateException("Unsupported decoder surface crop origin");
        }
        if (va) return importVaPlanes(buffers.gst_buffer_peek_memory(buffer, 0), layout, width, height);
        Pointer[] textures = new Pointer[layout.planes];
        try {
            for (int p = 0; p < textures.length; p++) {
                int w = layout.width(width, p);
                int h = layout.height(height, p);
                boolean rg = p != 0 && layout.planes == 2;
                String format = layout.componentBytes == 2 ? (rg ? "GR32" : "R16 ") : (rg ? "GR88" : "R8  ");
                int stride = meta.getInt(80 + p * 4L);
                long rowBytes = (long) w * layout.componentBytes * (rg ? 2 : 1);
                long length = (h - 1L) * stride + rowBytes;
                int[] index = new int[1], count = new int[1];
                long[] skip = new long[1], offset = new long[1];
                if (stride < rowBytes || !buffers.gst_buffer_find_memory(buffer, meta.getLong(48 + p * 8L),
                        length, index, count, skip) || count[0] != 1) {
                    throw new IllegalStateException("Invalid DMA-BUF plane bounds");
                }
                Pointer memory = buffers.gst_buffer_peek_memory(buffer, index[0]);
                if (!alloc.gst_is_dmabuf_memory(memory)) throw new IllegalStateException("Expected DMA-BUF memory");
                buffers.gst_memory_get_sizes(memory, offset, null);
                int fd = alloc.gst_dmabuf_memory_get_fd(memory); // borrowed until the sample is released
                int fourcc = format.charAt(0) | format.charAt(1) << 8 | format.charAt(2) << 16 | format.charAt(3) << 24;
                textures[p] = new Pointer(Integer.toUnsignedLong(importTexture(w, h, fourcc, new int[]{fd},
                        new int[]{Math.toIntExact(Math.addExact(offset[0], skip[0]))}, new int[]{stride}, new long[]{0})));
            }
            return textures;
        } catch (RuntimeException | Error ex) {
            deletePlanes(textures);
            throw ex;
        }
    }

    static void deletePlanes(Pointer[] textures) {
        for (Pointer ptr : textures) {
            if (ptr != null) glDeleteTextures((int) Pointer.nativeValue(ptr));
        }
    }

    private Pointer[] importVaPlanes(Pointer memory, Layout layout, int width, int height) {
        Pointer owner = VaApi.GST.gst_va_memory_peek_display(memory);
        if (owner == null) throw new IllegalStateException("Missing VA display");
        Pointer va = VaApi.GST.gst_va_display_get_va_dpy(owner);
        int surface = VaApi.GST.gst_va_memory_get_surface(memory);
        if (surface == -1 || VaApi.VA.vaSyncSurface(va, surface) != 0) {
            throw new IllegalStateException("Cannot synchronize VA surface");
        }
        // VADRMPRIMESurfaceDescriptor (64-bit libva ABI). The type contains
        // four object descriptors and four layer descriptors, even for RGBA.
        try (Memory desc = new Memory(312)) {
            if (VaApi.VA.vaExportSurfaceHandle(va, surface, 0x40000000, 0x0005, desc) != 0) {
                throw new IllegalStateException("VA driver cannot export this surface as DRM PRIME");
            }
            int objects = desc.getInt(12);
            Pointer[] textures = new Pointer[layout.planes];
            try {
                if (objects < 1 || objects > 4 || desc.getInt(80) != layout.planes) {
                    throw new IllegalStateException("Unsupported VA surface layout");
                }
                for (int layer = 0; layer < layout.planes; layer++) {
                    int base = 84 + 56 * layer;
                    int planes = desc.getInt(base + 4);
                    if (planes < 1 || planes > 4) throw new IllegalStateException("Invalid DRM layer");
                    int[] fds = new int[planes], offsets = new int[planes], pitches = new int[planes];
                    long[] mods = new long[planes];
                    for (int p = 0; p < planes; p++) {
                        int index = desc.getInt(base + 8 + p * 4L);
                        if (index < 0 || index >= objects) throw new IllegalStateException("Invalid DRM object index");
                        int obj = 16 + index * 16;
                        fds[p] = desc.getInt(obj);
                        mods[p] = desc.getLong(obj + 8);
                        offsets[p] = desc.getInt(base + 24 + p * 4L);
                        pitches[p] = desc.getInt(base + 40 + p * 4L);
                    }
                    int w = layout.width(width, layer);
                    int h = layout.height(height, layer);
                    textures[layer] = new Pointer(Integer.toUnsignedLong(
                            importTexture(w, h, desc.getInt(base), fds, offsets, pitches, mods)));
                }
                return textures;
            } catch (RuntimeException | Error ex) {
                deletePlanes(textures);
                throw ex;
            } finally {
                for (int i = 0; i < Math.min(objects, 4); i++) libc.close(desc.getInt(16 + i * 16L));
            }
        }
    }

    private int importTexture(int width, int height, int fourcc, int[] fds, int[] offsets, int[] pitches, long[] mods) {
        if (!GL.getCapabilities().GL_EXT_EGL_image_storage) {
            throw new IllegalStateException("OpenGL cannot bind an EGL image as texture storage");
        }
        int[] attrs = new int[7 + 10 * fds.length];
        attrs[0] = 0x3057; attrs[1] = width;  // EGL_WIDTH
        attrs[2] = 0x3056; attrs[3] = height; // EGL_HEIGHT
        attrs[4] = 0x3271; attrs[5] = fourcc; // EGL_LINUX_DRM_FOURCC_EXT
        int n = 6;
        for (int p = 0; p < fds.length; p++) {
            int fdKey = p == 3 ? 0x3440 : 0x3272 + 3 * p;
            attrs[n++] = fdKey; attrs[n++] = fds[p];
            attrs[n++] = fdKey + 1; attrs[n++] = offsets[p];
            attrs[n++] = fdKey + 2; attrs[n++] = pitches[p];
            // DRM_FORMAT_MOD_INVALID means the producer did not supply a modifier.
            if (mods[p] != 0x00ffffffffffffffL) {
                if (!modifiers && mods[p] != 0) throw new IllegalStateException("EGL cannot import tiled DMA-BUFs");
                if (modifiers) {
                    attrs[n++] = 0x3443 + p * 2; attrs[n++] = (int) mods[p];
                    attrs[n++] = 0x3444 + p * 2; attrs[n++] = (int) (mods[p] >>> 32);
                }
            }
        }
        attrs[n++] = 0x3038; // EGL_NONE
        Pointer image = createImage.invokePointer(new Object[]{display, null, 0x3270, null, Arrays.copyOf(attrs, n)});
        if (image == null) throw new IllegalStateException("EGL rejected the DRM format or modifier");
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        try {
            int texture = glGenTextures();
            glBindTexture(GL_TEXTURE_2D, texture);
            EXTEGLImageStorage.nglEGLImageTargetTexStorageEXT(GL_TEXTURE_2D, Pointer.nativeValue(image), 0);
            if (glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH) != width) {
                glDeleteTextures(texture);
                throw new IllegalStateException("OpenGL rejected imported EGL texture storage");
            }
            return texture;
        } finally {
            glBindTexture(GL_TEXTURE_2D, previous);
            destroyImage.invokeInt(new Object[]{display, image});
        }
    }
}
