package org.quelea.windows.main;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.UUID;
import javafx.geometry.BoundingBox;
import org.junit.jupiter.api.Test;
import org.quelea.data.GlobalThemeStore;
import org.quelea.data.displayable.SongDisplayable;
import org.quelea.services.utils.QueleaProperties;
import org.quelea.windows.main.schedule.ScheduleList;
import org.quelea.windows.main.schedule.SchedulePanel;
import static org.junit.jupiter.api.Assertions.*;
import static org.quelea.testutil.FxTestSupport.assumeAvailable;
import static org.quelea.testutil.FxTestSupport.onFx;

/** Checks the real preview-to-live path for two occurrences of one song. */
class ScheduleOccurrencePanelTest {
    @Test
    void previewAndLiveKeepTheSelectedOccurrence() throws Exception {
        assumeAvailable();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        boolean advanceOnLive = QueleaProperties.get().getAdvanceOnLive();
        boolean overflow = QueleaProperties.get().getSongOverflow();
        boolean clearOnRemove = QueleaProperties.get().getClearLiveOnRemove();
        try {
            QueleaProperties.get().setAdvanceOnLive(false);
            QueleaProperties.get().setClearLiveOnRemove(true);
            onFx(() -> {
                TestMainWindow window = withoutConstructor(TestMainWindow.class);
                TestMainPanel main = withoutConstructor(TestMainPanel.class);
                TestSchedulePanel schedule = withoutConstructor(TestSchedulePanel.class);
                window.panel = main;
                window.themes = new GlobalThemeStore();
                main.schedule = schedule;
                schedule.list = new ScheduleList();
                QueleaApp.get().setMainWindow(window);
                QueleaApp.get().setProjectionWindow(new DisplayStage(new BoundingBox(0, 0, 1280, 720), false));
                main.live = new LivePanel();
                main.preview = new PreviewPanel();
                var liveOccurrences = new ArrayList<UUID>();
                main.live.addDisplayableListener(d -> liveOccurrences.add(main.live.getScheduleItem() == null
                        ? null : main.live.getScheduleItem().occurrenceId()));
                main.live.getLyricsPanel().updateCanvas();
                main.preview.getLyricsPanel().updateCanvas();
                SongDisplayable song = new SongDisplayable.Builder("Repeated", "Author").lyrics("Verse 1\nWords").get();
                schedule.list.add(song);
                schedule.list.add(song);
                var first = schedule.list.getItems().get(0);
                var second = schedule.list.getItems().get(1);
                main.preview.setScheduleItem(second, 0);
                main.preview.goLive();
                assertTrue(main.live.showsScheduleItem(second));
                assertFalse(main.live.showsScheduleItem(first));
                assertSame(song, main.live.getDisplayable());
                main.live.refresh();
                assertTrue(main.live.showsScheduleItem(second));
                main.preview.setScheduleItem(first, 0);
                main.preview.goLive();
                assertTrue(main.live.showsScheduleItem(first));
                assertFalse(main.live.showsScheduleItem(second));

                QueleaProperties.get().setAdvanceOnLive(true);
                QueleaProperties.get().setSongOverflow(true);
                schedule.list.getSelectionModel().clearAndSelect(1);
                main.preview.setScheduleItem(second, 0);
                main.live.advance();
                assertTrue(main.live.showsScheduleItem(second));
                assertEquals(second.occurrenceId(), liveOccurrences.getLast());

                schedule.list.getSelectionModel().clearAndSelect(0);
                schedule.list.removeCurrentItem();
                assertSame(song, main.live.getDisplayable());
                assertTrue(main.live.showsScheduleItem(second));
                assertEquals(1, schedule.list.getItems().size());

                main.preview.setDisplayable(song, 0);
                assertNull(main.preview.getScheduleItem());
                main.preview.goLive();
                assertNull(main.live.getScheduleItem());
                return null;
            });
            onFx(() -> null);
        } finally {
            QueleaProperties.get().setAdvanceOnLive(advanceOnLive);
            QueleaProperties.get().setSongOverflow(overflow);
            QueleaProperties.get().setClearLiveOnRemove(clearOnRemove);
            onFx(() -> {
                QueleaApp.get().setMainWindow(previousWindow);
                QueleaApp.get().setProjectionWindow(previousProjection);
                return null;
            });
        }
    }

    private static <T> T withoutConstructor(Class<T> type) throws Exception {
        Class<?> factoryType = Class.forName("sun.reflect.ReflectionFactory");
        Object factory = factoryType.getMethod("getReflectionFactory").invoke(null);
        Constructor<?> ctor = (Constructor<?>) factoryType
                .getMethod("newConstructorForSerialization", Class.class, Constructor.class)
                .invoke(factory, type, Object.class.getDeclaredConstructor());
        return type.cast(ctor.newInstance());
    }

    private static final class TestMainWindow extends MainWindow {
        private TestMainPanel panel;
        private GlobalThemeStore themes;
        private TestMainWindow() { super(false, false); }
        @Override public MainPanel getMainPanel() { return panel; }
        @Override public GlobalThemeStore getGlobalThemeStore() { return themes; }
    }
    private static final class TestMainPanel extends MainPanel {
        private TestSchedulePanel schedule;
        private LivePanel live;
        private PreviewPanel preview;
        @Override public SchedulePanel getSchedulePanel() { return schedule; }
        @Override public LivePanel getLivePanel() { return live; }
        @Override public PreviewPanel getPreviewPanel() { return preview; }
    }
    private static final class TestSchedulePanel extends SchedulePanel {
        private ScheduleList list;
        @Override public ScheduleList getScheduleList() { return list; }
    }
}
