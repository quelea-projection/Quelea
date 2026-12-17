package org.quelea.windows.library;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quelea.services.utils.GStreamerInitState;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.quelea.testutil.FxTestSupport.assumeAvailable;
import static org.quelea.testutil.FxTestSupport.onFx;

class VideoListPanelPreviewTest {
    @Test
    void libraryPreviewIsAvailableToRemoteWithoutGStreamer(@TempDir Path directory) throws Exception {
        assumeAvailable();
        boolean previous = GStreamerInitState.INIT_SUCCESS;
        GStreamerInitState.INIT_SUCCESS = false;
        try {
            onFx(() -> {
                VideoListPanel panel = new VideoListPanel(directory.toString());
                var video = directory.resolve("clip.mp4").toFile();
                panel.addVideoFile(video);
                assertSame(VideoListPanel.BLANK, panel.getPreview(video));
                return null;
            });
        } finally {
            GStreamerInitState.INIT_SUCCESS = previous;
        }
    }
}
