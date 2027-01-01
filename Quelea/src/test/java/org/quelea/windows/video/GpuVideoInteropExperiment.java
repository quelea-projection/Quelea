package org.quelea.windows.video;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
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

import static org.junit.jupiter.api.Assertions.*;

/**
 * Experimental Windows probe. Run explicitly to check that GStreamer can
 * deliver a video frame as GLMemory, without mapping it into system memory.
 * This does not yet share the texture with a JavaFX OpenGL context.
 */
public class GpuVideoInteropExperiment {
    interface GstMemoryApi extends Library {
        Pointer gst_buffer_peek_memory(Pointer buffer, int index);
    }

    interface GstGlApi extends Library {
        boolean gst_is_gl_memory(Pointer memory);
        int gst_gl_memory_get_texture_id(Pointer memory);
        int gst_gl_memory_get_texture_width(Pointer memory);
        int gst_gl_memory_get_texture_height(Pointer memory);
    }

    @Test
    public void decodedFrameReachesGlMemory() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        VideoTestSupport.assumeVideoAvailable();
        GstMemoryApi memoryApi = Native.load("gstreamer-1.0-0", GstMemoryApi.class);
        GstGlApi glApi = Native.load("gstgl-1.0-0", GstGlApi.class);
        Bin sinkBin = Gst.parseBinFromDescription(
                "glupload ! glcolorconvert ! video/x-raw(memory:GLMemory),format=RGBA,texture-target=2D ! appsink name=frames", true);
        AppSink sink = (AppSink) sinkBin.getElementByName("frames");
        sink.set("emit-signals", true);
        sink.set("max-buffers", 1);
        sink.set("drop", true);
        CompletableFuture<int[]> frame = new CompletableFuture<>();
        sink.connect((AppSink.NEW_PREROLL) source -> {
            Sample sample = source.pullPreroll();
            try {
                Pointer memory = memoryApi.gst_buffer_peek_memory(Natives.getRawPointer(sample.getBuffer()), 0);
                if (memory == null || !glApi.gst_is_gl_memory(memory)) {
                    frame.completeExceptionally(new IllegalStateException("Frame is not GLMemory"));
                } else {
                    frame.complete(new int[]{glApi.gst_gl_memory_get_texture_id(memory),
                            glApi.gst_gl_memory_get_texture_width(memory),
                            glApi.gst_gl_memory_get_texture_height(memory)});
                }
            } catch (Throwable ex) {
                frame.completeExceptionally(ex);
            } finally {
                sample.dispose();
            }
            return FlowReturn.OK;
        });
        PlayBin player = new PlayBin("gpu-probe");
        try {
            var flags = EnumSet.copyOf(player.getFlags());
            flags.remove(PlayFlags.AUDIO);
            flags.remove(PlayFlags.TEXT);
            player.setFlags(flags);
            player.setVideoSink(sinkBin);
            player.setURI(VideoTestSupport.TEST_VIDEO.toURI());
            player.pause();
            int[] texture = frame.get(30, TimeUnit.SECONDS);
            assertTrue(texture[0] > 0, "Expected an OpenGL texture");
            assertEquals(1280, texture[1]);
            assertEquals(720, texture[2]);
            System.out.printf("GStreamer GL texture %d, %dx%d%n", texture[0], texture[1], texture[2]);
        } finally {
            player.stop();
            player.getState();
            player.dispose();
        }
    }
}
