package org.quelea.server.v2;

import java.lang.reflect.Constructor;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import org.junit.jupiter.api.Test;
import org.quelea.data.displayable.Displayable;
import org.quelea.data.displayable.IndexedDisplayable;
import org.quelea.data.displayable.SongDisplayable;
import org.quelea.services.utils.QueleaProperties;
import org.quelea.windows.main.LivePanel;
import org.quelea.windows.main.MainPanel;
import org.quelea.windows.main.MainWindow;
import org.quelea.windows.main.PreviewPanel;
import org.quelea.windows.main.QueleaApp;
import org.quelea.windows.main.schedule.ScheduleList;
import org.quelea.windows.main.schedule.SchedulePanel;
import org.quelea.windows.main.toolbars.MainToolbar;
import static org.junit.jupiter.api.Assertions.*;
import static org.quelea.testutil.FxTestSupport.assumeAvailable;
import static org.quelea.testutil.FxTestSupport.onFx;

/** The real schedule and v2 control, with an isolated application shell. */
class ScheduleOccurrenceIntegrationTest {
    @Test
    void changingLiveOccurrenceOfSameDisplayablePublishesAnEvent() throws Exception {
        assumeAvailable();
        var executor = Executors.newSingleThreadExecutor();
        try {
            RemoteEventBus bus = new RemoteEventBus(executor);
            var itemEvents = new CopyOnWriteArrayList<RemoteEvent.LiveItemChanged>();
            CountDownLatch received = new CountDownLatch(2);
            bus.subscribe((sequence, event) -> {
                if (event instanceof RemoteEvent.LiveItemChanged item) {
                    itemEvents.add(item);
                    received.countDown();
                }
            });
            onFx(() -> {
                TestMainPanel main = withoutConstructor(TestMainPanel.class);
                TestLivePanel live = withoutConstructor(TestLivePanel.class);
                main.live = live;
                ItemIds ids = new ItemIds();
                LiveStateWatcher watcher = new LiveStateWatcher(main, null, ids, bus, null);
                var method = LiveStateWatcher.class.getDeclaredMethod("liveChanged", Displayable.class);
                method.setAccessible(true);
                FakeDisplayable song = new FakeDisplayable("Repeated");
                IndexedDisplayable first = new IndexedDisplayable(song, 0);
                IndexedDisplayable second = new IndexedDisplayable(song, 1);
                live.setScheduleItem(first, 0);
                method.invoke(watcher, song);
                live.setScheduleItem(second, 0);
                method.invoke(watcher, song);
                return null;
            });
            assertTrue(received.await(10, TimeUnit.SECONDS));
            assertNotEquals(itemEvents.get(0).itemId(), itemEvents.get(1).itemId());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void duplicateOccurrencesKeepTheirIdsAndLiveStatus() throws Exception {
        assumeAvailable();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        boolean clearOnRemove = QueleaProperties.get().getClearLiveOnRemove();
        try {
            QueleaProperties.get().setClearLiveOnRemove(true);
            onFx(() -> {
                ScheduleList list = new ScheduleList();
                TestSchedulePanel schedule = withoutConstructor(TestSchedulePanel.class);
                schedule.list = list;
                TestLivePanel live = withoutConstructor(TestLivePanel.class);
                TestPreviewPanel preview = withoutConstructor(TestPreviewPanel.class);
                preview.list = list;
                preview.live = live;
                TestMainPanel main = withoutConstructor(TestMainPanel.class);
                main.schedule = schedule;
                main.live = live;
                main.preview = preview;
                TestMainWindow window = withoutConstructor(TestMainWindow.class);
                window.panel = main;
                QueleaApp.get().setMainWindow(window);
                TestToolbar toolbar = withoutConstructor(TestToolbar.class);
                toolbar.recording = new SimpleBooleanProperty(false);
                ItemIds ids = new ItemIds();
                LiveReader reader = new LiveReader(main, toolbar, ids, () -> 0);
                FxQueleaControl control = new FxQueleaControl(main, toolbar, reader, () -> 0, FxCall.fx(), null);

                FakeDisplayable repeated = new FakeDisplayable("Repeated");
                list.add(repeated);
                list.add(new FakeDisplayable("Middle"));
                list.add(repeated);
                String firstId = reader.schedule().items().get(0).id();
                String secondId = reader.schedule().items().get(2).id();
                assertNotEquals(firstId, secondId);

                assertEquals(secondId, control.goLive(secondId).itemId());
                assertFalse(reader.schedule().items().get(0).live());
                assertTrue(reader.schedule().items().get(2).live());

                control.moveItem(secondId, 0, null);
                assertEquals(secondId, reader.schedule().items().get(0).id());
                assertEquals(firstId, reader.schedule().items().get(1).id());
                assertTrue(reader.schedule().items().get(0).live());
                assertEquals(firstId, control.nextItem().itemId());
                assertEquals(secondId, control.previousItem().itemId());

                control.removeItem(firstId, null);
                assertEquals(secondId, reader.schedule().items().get(0).id());
                assertEquals(secondId, reader.liveItemId());
                assertTrue(reader.schedule().items().get(0).live());
                assertEquals(-1, reader.indexOfId(firstId));

                list.clearSchedule();
                SongDisplayable song = new SongDisplayable.Builder("Song", "Author")
                        .lyrics("Verse 1\n[C]Words").get();
                list.add(song);
                list.add(song);
                String originalSongId = reader.schedule().items().get(0).id();
                String transposedId = reader.schedule().items().get(1).id();
                control.transpose(transposedId, 2, null);
                assertEquals(originalSongId, reader.schedule().items().get(0).id());
                assertEquals(transposedId, reader.schedule().items().get(1).id());
                assertSame(song, list.getItems().get(0).displayable());
                assertNotSame(song, list.getItems().get(1).displayable());
                return null;
            });
        } finally {
            QueleaProperties.get().setClearLiveOnRemove(clearOnRemove);
            onFx(() -> { QueleaApp.get().setMainWindow(previousWindow); return null; });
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
        private TestMainWindow() { super(false, false); }
        @Override public MainPanel getMainPanel() { return panel; }
    }
    private static final class TestMainPanel extends MainPanel {
        private TestSchedulePanel schedule;
        private TestLivePanel live;
        private TestPreviewPanel preview;
        @Override public SchedulePanel getSchedulePanel() { return schedule; }
        @Override public LivePanel getLivePanel() { return live; }
        @Override public PreviewPanel getPreviewPanel() { return preview; }
    }
    private static final class TestSchedulePanel extends SchedulePanel {
        private ScheduleList list;
        @Override public ScheduleList getScheduleList() { return list; }
    }
    private static final class TestLivePanel extends LivePanel {
        private IndexedDisplayable item;
        @Override public IndexedDisplayable getScheduleItem() { return item; }
        @Override public Displayable getDisplayable() { return item == null ? null : item.displayable(); }
        @Override public void setScheduleItem(IndexedDisplayable item, int index) { this.item = item; }
        @Override public void removeDisplayable() { item = null; }
        @Override public boolean getLogoed() { return false; }
        @Override public boolean getBlacked() { return false; }
        @Override public boolean getCleared() { return false; }
    }
    private static final class TestPreviewPanel extends PreviewPanel {
        private ScheduleList list;
        private TestLivePanel live;
        private IndexedDisplayable item;
        @Override public IndexedDisplayable getScheduleItem() { return item; }
        @Override public Displayable getDisplayable() { return item == null ? null : item.displayable(); }
        @Override public void setScheduleItem(IndexedDisplayable item, int index) { this.item = item; }
        @Override public void removeDisplayable() { item = null; }
        @Override public void goLive() { item = list.getSelectionModel().getSelectedItem(); live.setScheduleItem(item, 0); }
    }
    private static final class TestToolbar extends MainToolbar {
        private SimpleBooleanProperty recording;
        @Override public ReadOnlyBooleanProperty recordingProperty() { return recording; }
    }
}
