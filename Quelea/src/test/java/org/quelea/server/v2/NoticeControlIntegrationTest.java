package org.quelea.server.v2;

import java.util.List;
import java.util.NoSuchElementException;
import javafx.geometry.BoundingBox;
import org.junit.jupiter.api.Test;
import org.quelea.services.notice.NoticeDialog;
import org.quelea.windows.main.DisplayStage;
import org.quelea.windows.main.QueleaApp;

import static org.junit.jupiter.api.Assertions.*;
import static org.quelea.testutil.FxTestSupport.assumeAvailable;
import static org.quelea.testutil.FxTestSupport.onFx;

class NoticeControlIntegrationTest {
    @Test
    void deletingTheSecondOfTwoIdenticalNoticesKeepsTheFirstId() throws Exception {
        assumeAvailable();
        onFx(() -> {
            DisplayStage previous = QueleaApp.get().getProjectionWindow();
            DisplayStage projection = new DisplayStage(new BoundingBox(0, 0, 1280, 720), false);
            NoticeDialog dialog = new NoticeDialog();
            try {
                QueleaApp.get().setProjectionWindow(projection);
                dialog.registerCanvas(projection.getCanvas());
                NoticeReader reader = new NoticeReader(dialog, new NoticeIds());
                var control = new FxQueleaControl(null, null, null, null, FxCall.fx(), reader);
                var request = new Notices.Request("Welcome", 2, null);
                var first = control.addNotice(request).notices().getFirst();
                var both = control.addNotice(request).notices();
                var second = both.get(1);
                assertNotEquals(first.id(), second.id());

                assertEquals(List.of(first), control.removeNotice(second.id()).notices());
                dialog.noticesUpdated();
                assertEquals(List.of(first), control.notices().notices());
                assertThrows(NoSuchElementException.class, () -> control.removeNotice(second.id()));

                var withDuplicateAgain = control.addNotice(request).notices();
                dialog.noticesUpdated();
                assertEquals(withDuplicateAgain, control.notices().notices());
            } finally {
                for (var notice : projection.getCanvas().getNoticeDrawer().getNotices()) {
                    dialog.removeNotice(notice);
                }
                QueleaApp.get().setProjectionWindow(previous);
            }
            return null;
        });
    }
}
