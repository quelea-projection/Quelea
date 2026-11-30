package org.quelea.windows.video;

import com.sun.jna.Pointer;
import org.freedesktop.gstreamer.Caps;
import org.freedesktop.gstreamer.ElementFactory;
import org.freedesktop.gstreamer.PadDirection;
import org.freedesktop.gstreamer.PluginFeature;
import org.freedesktop.gstreamer.Registry;
import org.freedesktop.gstreamer.glib.Natives;

import java.util.ArrayList;
import java.util.List;

/** Decoder output and the matching GPU-only consumer. */
enum GpuVideoRoute {
    CUDA("CUDAMemory", ""),
    D3D11("D3D11Memory", "d3d11colorconvert ! video/x-raw(memory:D3D11Memory),format=RGBA ! "),
    D3D12("D3D12Memory", "d3d12colorconvert ! video/x-raw(memory:D3D12Memory),format=RGBA ! "),
    VA("VAMemory", ""),
    DMA_BUF("DMABuf", ""),
    GL("GLMemory", "glcolorconvert name=convert ! video/x-raw(memory:GLMemory),format=RGBA,texture-target=2D ! ");

    final String memory;
    final String converter;

    GpuVideoRoute(String memory, String converter) {
        this.memory = memory;
        this.converter = converter;
    }

    String caps() {
        String caps = "video/x-raw(memory:" + memory + ")";
        return switch (this) {
            case DMA_BUF -> caps + ",format=DMA_DRM,drm-format=" + DmaBufVideo.Layout.formats(false);
            case VA -> caps + ",format=" + DmaBufVideo.Layout.formats(true);
            default -> caps;
        };
    }

    static List<GpuVideoRoute> available(boolean mac, boolean dxInterop, boolean dx12Interop, boolean dmaBuf) {
        List<ElementFactory> decoders = ElementFactory.listGetElements(ElementFactory.ListType.DECODER,
                PluginFeature.Rank.MARGINAL);
        List<GpuVideoRoute> routes = new ArrayList<>();
        for (GpuVideoRoute route : values()) {
            boolean supported = switch (route) {
                case GL -> mac;
                // Builds without CUDA/GL interop can still advertise CUDA
                // decoders. Their generic copy helper maps GL buffers on the host.
                case CUDA -> !mac && Registry.get().lookupFeature("cudadownload") instanceof ElementFactory copy
                        && canOutput(copy, "video/x-raw(memory:GLMemory)");
                case VA, DMA_BUF -> dmaBuf;
                case D3D11 -> dxInterop && Registry.get().lookupFeature("d3d11colorconvert") != null;
                case D3D12 -> dx12Interop && Registry.get().lookupFeature("d3d12colorconvert") != null;
            };
            if (supported && decoders.stream().anyMatch(route::supports)) routes.add(route);
        }
        return List.copyOf(routes);
    }

    boolean allows(ElementFactory factory) {
        return !isVideoDecoder(factory) || supports(factory);
    }

    static boolean isVideoDecoder(ElementFactory factory) {
        String klass = factory.getKlass();
        return klass != null && klass.contains("Decoder") && (klass.contains("Video") || klass.contains("Image"));
    }

    // On NVIDIA, D3D12 can advertise 16384-wide H.264 even when its decoder
    // heap fails with DXGI_ERROR_DEVICE_REMOVED above 4096. DXVA11 reports
    // the actual limit on the same adapter. Compare only dimensions because
    // the APIs can advertise different stream formats for the same hardware.
    static boolean exceedsD3d12DecoderSize(ElementFactory factory, Pointer inputCaps) {
        if (!"d3d12".equals(factory.getPluginName()) || !isVideoDecoder(factory)) return false;
        Caps input = Natives.objectFor(inputCaps, Caps.class, false, false);
        if (input == null || input.size() == 0) return false;
        var video = input.getStructure(0);
        if (!video.hasName("video/x-h264") || !video.hasField("width", Integer.class)
                || !video.hasField("height", Integer.class)) return false;
        int width = video.getInteger("width");
        int height = video.getInteger("height");
        if (Math.max(width, height) <= 4096) return false;
        try (var candidate = factory.create(null); Caps codec = Caps.fromString("video/x-h264")) {
            if (candidate == null || !Integer.valueOf(0x10de).equals(candidate.get("vendor-id"))) return false;
            Object adapter = candidate.get("adapter-luid");
            if (adapter == null) return false;
            var decoders = ElementFactory.listGetElementsFilter(ElementFactory.ListType.DECODER,
                    PluginFeature.Rank.NONE, codec, PadDirection.SINK, false);
            for (ElementFactory peer : decoders) {
                if (!"d3d11".equals(peer.getPluginName())) continue;
                try (var dxva = peer.create(null)) {
                    if (dxva != null && adapter.equals(dxva.get("adapter-luid"))) {
                        return !canOutput(peer, "video/x-raw(memory:D3D11Memory),width=" + width + ",height=" + height);
                    }
                }
            }
        }
        return false;
    }

    private boolean supports(ElementFactory factory) {
        String klass = factory.getKlass();
        if (klass == null || !klass.contains("Hardware") || !klass.contains("Decoder")) return false;
        // vtdec can fall back to software internally. nvcodec can download to
        // host memory on GL interop failure. Request their native surfaces.
        if (this == GL && !"vtdec_hw".equals(factory.getName())) return false;
        if (this == D3D11 && !List.of("d3d11", "qsv").contains(factory.getPluginName())) return false;
        if (this == D3D12 && !"d3d12".equals(factory.getPluginName())) return false;
        return canOutput(factory, caps());
    }

    private static boolean canOutput(ElementFactory factory, String caps) {
        try (Caps required = Caps.fromString(caps)) {
            for (var pad : factory.getStaticPadTemplates()) {
                if (pad.getDirection() != PadDirection.SRC) continue;
                try (Caps intersection = pad.getCaps().intersect(required)) {
                    if (!intersection.isEmpty()) return true;
                }
            }
            return false;
        }
    }
}
