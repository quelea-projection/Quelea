package org.quelea.windows.video;

import com.sun.jna.Library;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;
import org.freedesktop.gstreamer.Caps;
import org.freedesktop.gstreamer.Sample;
import org.freedesktop.gstreamer.glib.Natives;

/** Converts native decoder planes into one shared RGBA texture with GStreamer's GL shaders. */
final class GpuColorConverter implements AutoCloseable {
    interface Cuda extends Library {
        boolean gst_is_cuda_memory(Pointer memory);
        boolean gst_cuda_ensure_element_context(Pointer element, int device, PointerByReference context);
        boolean gst_cuda_buffer_copy(Pointer dst, int dstType, Pointer dstInfo, Pointer src,
                                     int srcType, Pointer srcInfo, Pointer context, Pointer stream);
    }

    interface Gl extends Library {
        Pointer gst_gl_memory_allocator_get_default(Pointer context);
        Pointer gst_gl_video_allocation_params_new_wrapped_texture(Pointer context, Pointer alloc,
                Pointer info, int plane, Pointer alignment, int target, int format, int id, Pointer data, Pointer notify);
        boolean gst_gl_memory_setup_buffer(Pointer allocator, Pointer buffer, Pointer params,
                                           Pointer formats, Pointer[] textureIds, long count);
        void gst_gl_allocation_params_free(Pointer params);
        Pointer gst_gl_context_new(Pointer display);
        boolean gst_gl_context_create(Pointer context, Pointer share, Pointer error);
        Pointer gst_gl_buffer_pool_new(Pointer context);
        boolean gst_is_gl_memory_pbo(Pointer memory);
        Pointer gst_gl_color_convert_new(Pointer context);
        boolean gst_gl_color_convert_set_caps(Pointer convert, Pointer input, Pointer output);
        Pointer gst_gl_color_convert_perform(Pointer convert, Pointer buffer);
    }

    interface Video extends Library {
        Pointer gst_video_info_new_from_caps(Pointer caps);
        void gst_video_info_free(Pointer info);
    }

    interface Pool extends Library {
        Pointer gst_buffer_pool_get_config(Pointer pool);
        void gst_buffer_pool_config_set_params(Pointer config, Pointer caps, int size, int min, int max);
        void gst_buffer_pool_config_add_option(Pointer config, String option);
        boolean gst_buffer_pool_set_config(Pointer pool, Pointer config);
        boolean gst_buffer_pool_set_active(Pointer pool, boolean active);
        int gst_buffer_pool_acquire_buffer(Pointer pool, PointerByReference buffer, Pointer params);
        Pointer gst_buffer_new();
        int gst_buffer_n_memory(Pointer buffer);
    }

    private final GpuVideoOutput.Core core;
    private final Cuda cuda;
    private final Gl gl = GpuVideoOutput.load("gstgl", Gl.class);
    private final Video video = GpuVideoOutput.load("gstvideo", Video.class);
    private final Pool buffers = GpuVideoOutput.load("gstreamer", Pool.class);
    private final Pointer context;
    private Pointer cudaContext, pool, info, converter;
    private Caps format;

    GpuColorConverter(GpuVideoOutput.Core core, Pointer display, Pointer share, Pointer cudaSink) {
        this.core = core;
        cuda = cudaSink == null ? null : GpuVideoOutput.load("gstcuda", Cuda.class);
        context = gl.gst_gl_context_new(display);
        try {
            if (context == null || !gl.gst_gl_context_create(context, share, null)) {
                throw new IllegalStateException("Cannot share conversion textures with the display");
            }
            if (cuda != null) {
                PointerByReference result = new PointerByReference();
                if (!cuda.gst_cuda_ensure_element_context(cudaSink, -1, result)) {
                    throw new IllegalStateException("Cannot obtain a CUDA context");
                }
                cudaContext = result.getValue();
            }
        } catch (RuntimeException | Error ex) {
            close();
            throw ex;
        }
    }

    Pointer convertCuda(Sample frame) {
        Caps caps = frame.getCaps();
        if (!caps.equals(format)) configure(caps, null);
        Pointer src = Natives.getRawPointer(frame.getBuffer());
        if (!cuda.gst_is_cuda_memory(core.gst_buffer_peek_memory(src, 0))) {
            throw new IllegalStateException("Expected a CUDA decoder surface");
        }
        PointerByReference result = new PointerByReference();
        if (buffers.gst_buffer_pool_acquire_buffer(pool, result, null) != 0) {
            throw new IllegalStateException("Cannot allocate GL pixel buffers");
        }
        Pointer dst = result.getValue();
        try {
            for (int i = 0; i < buffers.gst_buffer_n_memory(dst); i++) {
                if (!gl.gst_is_gl_memory_pbo(core.gst_buffer_peek_memory(dst, i))) {
                    throw new IllegalStateException("CUDA interop requires GL pixel buffers");
                }
            }
            // GstCudaBufferCopyType GL=2 and CUDA=1. Unlike cudadownload, this
            // single device-to-device operation returns failure on interop errors.
            if (!cuda.gst_cuda_buffer_copy(dst, 2, info, src, 1, info, cudaContext, null)) {
                throw new IllegalStateException("CUDA and OpenGL devices cannot share pixel buffers");
            }
            return convert(dst);
        } finally {
            core.gst_mini_object_unref(dst);
        }
    }

    Pointer convertDmaBuf(Sample frame, DmaBufVideo importer, boolean va) {
        Caps caps = frame.getCaps();
        var layout = DmaBufVideo.Layout.fromCaps(caps, va);
        if (!caps.equals(format)) configure(caps, layout.gstFormat);
        Pointer[] textures = importer.importPlanes(frame, layout, va);
        Pointer wrapped = buffers.gst_buffer_new();
        Pointer allocator = null, params = null;
        try {
            // Publish the imported GL objects to the conversion context before
            // its worker thread samples them. Only synchronization crosses the CPU.
            org.lwjgl.opengl.GL11.glFinish();
            allocator = gl.gst_gl_memory_allocator_get_default(context);
            params = gl.gst_gl_video_allocation_params_new_wrapped_texture(context, null, info,
                    0, null, 1, 0, (int) Pointer.nativeValue(textures[0]), null, null);
            if (params == null || allocator == null || !gl.gst_gl_memory_setup_buffer(allocator, wrapped, params,
                    null, textures, textures.length)) throw new IllegalStateException("Cannot share DMA-BUF planes with GL");
            return convert(wrapped);
        } finally {
            if (params != null) gl.gst_gl_allocation_params_free(params);
            if (allocator != null) core.gst_object_unref(allocator);
            core.gst_mini_object_unref(wrapped);
            DmaBufVideo.deletePlanes(textures);
        }
    }

    private Pointer convert(Pointer buffer) {
        Pointer rgba = gl.gst_gl_color_convert_perform(converter, buffer);
        if (rgba == null) throw new IllegalStateException("Cannot convert decoder surface to RGBA");
        return rgba;
    }

    private void configure(Caps caps, String dmaFormat) {
        clearFormat();
        var structure = caps.getStructure(0).copy();
        if (dmaFormat != null) {
            structure.removeFields("format", "drm-format");
        }
        String input = structure.toString().replaceFirst("^video/x-raw", "video/x-raw(memory:GLMemory)");
        if (input.endsWith(";")) input = input.substring(0, input.length() - 1);
        structure.dispose();
        if (dmaFormat != null) input += ",format=" + dmaFormat;
        // Preserve the decoder's colorimetry for YUV conversion. The RGB output
        // has its own matrix/range and the same visible dimensions.
        var size = caps.getStructure(0);
        String output = "video/x-raw(memory:GLMemory),format=RGBA,texture-target=2D,width="
                + size.getInteger("width") + ",height=" + size.getInteger("height");
        try (Caps in = Caps.fromString(input + ",texture-target=2D"); Caps out = Caps.fromString(output)) {
            Pointer inPtr = Natives.getRawPointer(in);
            info = video.gst_video_info_new_from_caps(inPtr);

            converter = gl.gst_gl_color_convert_new(context);
            if (info == null || converter == null
                    || !gl.gst_gl_color_convert_set_caps(converter, inPtr, Natives.getRawPointer(out))) {
                throw new IllegalStateException("Unsupported GL conversion format " + caps);
            }
            if (cuda != null) {
                pool = gl.gst_gl_buffer_pool_new(context);
                if (pool == null) throw new IllegalStateException("Cannot create GL buffer pool");
                Pointer config = buffers.gst_buffer_pool_get_config(pool);
                buffers.gst_buffer_pool_config_set_params(config, inPtr, 0, 0, 0);
                buffers.gst_buffer_pool_config_add_option(config, "GstBufferPoolOptionVideoMeta");
                if (!buffers.gst_buffer_pool_set_config(pool, config) || !buffers.gst_buffer_pool_set_active(pool, true)) {
                    throw new IllegalStateException("Cannot configure the GL buffer pool");
                }
            }
            format = caps.copy();
        }
    }

    private void clearFormat() {
        if (converter != null) core.gst_object_unref(converter);
        if (pool != null) {
            buffers.gst_buffer_pool_set_active(pool, false);
            core.gst_object_unref(pool);
        }
        if (info != null) video.gst_video_info_free(info);
        if (format != null) format.dispose();
        pool = info = converter = null;
        format = null;
    }

    public void close() {
        clearFormat();
        if (cudaContext != null) core.gst_object_unref(cudaContext);
        if (context != null) core.gst_object_unref(context);
    }
}
