package org.quelea.windows.video;

import org.freedesktop.gstreamer.Caps;
import org.freedesktop.gstreamer.ElementFactory;
import org.freedesktop.gstreamer.PadDirection;
import org.freedesktop.gstreamer.PluginFeature;
import org.freedesktop.gstreamer.Registry;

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
