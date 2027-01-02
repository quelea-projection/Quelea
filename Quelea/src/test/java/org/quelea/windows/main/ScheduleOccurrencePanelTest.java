package org.quelea.windows.main;

import com.sun.star.lang.XComponent;
import com.sun.star.lang.XEventListener;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.UUID;
import java.util.function.BiConsumer;
import javafx.geometry.BoundingBox;
import org.junit.jupiter.api.Test;
import org.quelea.data.GlobalThemeStore;
import org.quelea.data.Schedule;
import org.quelea.data.displayable.SongDisplayable;
import org.quelea.data.displayable.IndexedDisplayable;
import org.quelea.data.displayable.WebDisplayable;
import org.quelea.data.displayable.PresentationDisplayable;
import org.quelea.data.displayable.TextSection;
import org.quelea.data.powerpoint.OOPresentation;
import org.quelea.data.powerpoint.Presentation;
import org.quelea.data.powerpoint.PresentationSlide;
import org.quelea.server.v2.ItemIds;
import org.quelea.server.v2.RemoteEvent;
import org.quelea.server.v2.RemoteEventBus;
import org.quelea.services.utils.QueleaPropertyKeys;
import org.quelea.services.utils.QueleaProperties;
import org.quelea.services.utils.Utils;
import org.quelea.windows.presentation.powerpoint.PowerPointService;
import org.quelea.windows.presentation.powerpoint.SlideState;
import org.quelea.windows.main.schedule.ScheduleList;
import org.quelea.windows.main.schedule.SchedulePanel;
import static org.junit.jupiter.api.Assertions.*;
import static org.quelea.testutil.FxTestSupport.assumeAvailable;
import static org.quelea.testutil.FxTestSupport.onFx;

/** Checks the real preview-to-live path for two occurrences of one song. */
class ScheduleOccurrencePanelTest {
    @Test
    void navigationWithAnEmptyScheduleKeepsWorkingWithinTheLiveItem() throws Exception {
        assumeAvailable();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        boolean previousOverflow = QueleaProperties.get().getSongOverflow();
        boolean previousAdvance = QueleaProperties.get().getAdvanceOnLive();
        try {
            QueleaProperties.get().setSongOverflow(true);
            QueleaProperties.get().setAdvanceOnLive(true);
            onFx(() -> {
                TestMainPanel main = createPanel();
                LivePanel live = main.live;
                WebDisplayable web = new WebDisplayable("about:blank");
                try {
                    live.setDisplayable(web, 0);
                    assertDoesNotThrow(live::advance);
                    assertDoesNotThrow(live::previous);
                    assertSame(web, live.getDisplayable());

                    // These panels have no internal slides, so both directions
                    // are a no-op when there is no schedule to advance to.
                    assertDoesNotThrow(() -> {
                        var imagePanel = new org.quelea.windows.image.ImagePanel();
                        imagePanel.advance();
                        imagePanel.previous();
                        live.getVideoPanel().advance();
                        live.getVideoPanel().previous();
                        live.getAudioPanel().advance();
                        live.getAudioPanel().previous();
                        live.getTimerPanel().advance();
                        live.getTimerPanel().previous();
                    });

                    var preview = new org.quelea.windows.presentation.PresentationPreview();
                    var image = new javafx.scene.image.WritableImage(2, 2);
                    preview.setSlides(new org.quelea.data.powerpoint.PresentationSlide[]{
                        new org.quelea.data.powerpoint.PresentationSlide(image),
                        new org.quelea.data.powerpoint.PresentationSlide(image)});
                    preview.select(1);
                    assertDoesNotThrow(preview::previousSlide);
                    assertEquals(1, preview.getSelectedIndex());
                    preview.advanceSlide(false);
                    assertEquals(2, preview.getSelectedIndex(), "slides still advance within the live item");
                    assertDoesNotThrow(() -> preview.advanceSlide(false));
                    assertEquals(2, preview.getSelectedIndex());
                    preview.previousSlide();
                    assertEquals(1, preview.getSelectedIndex());

                    SongDisplayable song = new SongDisplayable.Builder("Song", "Author")
                            .lyrics("Verse 1\nFirst\n\nVerse 2\nSecond").get();
                    live.setDisplayable(song, 0);
                    live.advance();
                    assertEquals(1, live.getLyricsPanel().getCurrentIndex(), "lyrics still advance within the live item");
                    live.previous();
                    assertEquals(0, live.getLyricsPanel().getCurrentIndex());

                    main.schedule.list.add(web);
                    main.schedule.list.add(song);
                    var first = main.schedule.list.getItems().getFirst();
                    var second = main.schedule.list.getItems().getLast();
                    live.setScheduleItem(first, 0);
                    main.preview.setScheduleItem(second, 0);
                    live.advance();
                    assertTrue(live.showsScheduleItem(second), "overflow still advances when the schedule has a next item");
                } finally {
                    live.removeDisplayable();
                }
                return null;
            });
        } finally {
            QueleaProperties.get().setSongOverflow(previousOverflow);
            QueleaProperties.get().setAdvanceOnLive(previousAdvance);
            onFx(() -> { QueleaApp.get().setMainWindow(previousWindow); QueleaApp.get().setProjectionWindow(previousProjection); return null; });
        }
    }

    @Test
    void goingLiveAgainAfterEditingSameSongNotifiesRemoteClients() throws Exception {
        assumeAvailable();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        var dispatcher = java.util.concurrent.Executors.newSingleThreadExecutor();
        var events = new java.util.concurrent.CopyOnWriteArrayList<RemoteEvent>();
        try {
            var busConstructor = RemoteEventBus.class.getDeclaredConstructor(java.util.concurrent.ExecutorService.class);
            busConstructor.setAccessible(true);
            RemoteEventBus bus = busConstructor.newInstance(dispatcher);
            bus.subscribe((sequence, event) -> events.add(event));
            onFx(() -> {
                TestMainPanel main = createPanel();
                Class<?> watcherType = Class.forName("org.quelea.server.v2.LiveStateWatcher");
                var watcherConstructor = watcherType.getDeclaredConstructors()[0];
                watcherConstructor.setAccessible(true);
                Object watcher = watcherConstructor.newInstance(main, null, new ItemIds(), bus, null);
                var liveChanged = watcherType.getDeclaredMethod("liveChanged", org.quelea.data.displayable.Displayable.class);
                liveChanged.setAccessible(true);
                main.live.addDisplayableListener(d -> {
                    try {
                        liveChanged.invoke(watcher, d);
                    } catch (ReflectiveOperationException ex) {
                        throw new RuntimeException(ex);
                    }
                });
                SongDisplayable song = new SongDisplayable.Builder("Song", "Author")
                        .lyrics("Verse 1\nFirst\n\nVerse 2\nSecond").get();
                main.schedule.list.add(song);
                var occurrence = main.schedule.list.getItems().getFirst();
                main.preview.setScheduleItem(occurrence, 0);
                main.preview.goLive();
                song.addSection(1, new TextSection("Inserted", new String[]{"New words"}, null, false));
                main.preview.setScheduleItem(occurrence, 0);
                main.preview.goLive();
                assertEquals(3, main.live.getLyricsPanel().getLyricsList().getItems().size());
                assertTrue(main.live.showsScheduleItem(occurrence));
                return null;
            });
            dispatcher.submit(() -> { }).get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(1, events.stream().filter(RemoteEvent.LiveSectionsChanged.class::isInstance).count());
        } finally {
            dispatcher.shutdownNow();
            onFx(() -> { QueleaApp.get().setMainWindow(previousWindow); QueleaApp.get().setProjectionWindow(previousProjection); return null; });
        }
    }

    @Test
    void webRefreshStopsOnReplacementAndRemoval() throws Exception {
        assumeAvailable();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        try {
            onFx(() -> {
                TestMainPanel main = createPanel();
                var field = LivePanel.class.getDeclaredField("updateWebPreview");
                field.setAccessible(true);
                java.util.concurrent.ScheduledExecutorService first = null;
                java.util.concurrent.ScheduledExecutorService second = null;
                try {
                    main.live.setDisplayable(new WebDisplayable("about:blank"), 0);
                    first = (java.util.concurrent.ScheduledExecutorService) field.get(main.live);
                    assertFalse(first.isShutdown());
                    main.live.setDisplayable(new WebDisplayable("about:blank"), 0);
                    second = (java.util.concurrent.ScheduledExecutorService) field.get(main.live);
                    assertTrue(first.isShutdown(), "the previous web refresh must stop");
                    assertFalse(second.isShutdown(), "the new web page must keep refreshing");
                    var events = new ArrayList<org.quelea.data.displayable.Displayable>();
                    main.live.addDisplayableListener(events::add);
                    main.live.removeDisplayable();
                    assertTrue(second.isShutdown(), "removing the live web page must stop its refresh");
                    assertNull(main.live.getDisplayable());
                    assertEquals(1, events.size());
                    assertNull(events.get(0));
                    main.live.setDisplayable(new SongDisplayable.Builder("Song", "Author").lyrics("Verse 1\nWords").get(), 0);
                    assertNull(field.get(main.live));
                } finally {
                    if (first != null) first.shutdownNow();
                    if (second != null) second.shutdownNow();
                }
                return null;
            });
            onFx(() -> null);
        } finally {
            onFx(() -> { QueleaApp.get().setMainWindow(previousWindow); QueleaApp.get().setProjectionWindow(previousProjection); return null; });
        }
    }

    @Test
    void removingLivePowerPointClosesItsShow() throws Exception {
        assumeAvailable();
        org.junit.jupiter.api.Assumptions.assumeTrue(Utils.isWindows() || Utils.isMac());
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        String previousSetting = QueleaProperties.get().getProperty(QueleaPropertyKeys.usePpKey);
        PowerPointService service = PowerPointService.get();
        var backendField = PowerPointService.class.getDeclaredField("backend");
        backendField.setAccessible(true);
        Object previousBackend = backendField.get(service);
        var closed = new java.util.concurrent.CountDownLatch(1);
        Class<?> backendType = Class.forName("org.quelea.windows.presentation.powerpoint.PowerPointBackend");
        Object backend = java.lang.reflect.Proxy.newProxyInstance(backendType.getClassLoader(), new Class<?>[]{backendType},
                (proxy, method, args) -> {
                    if (method.getName().equals("close")) closed.countDown();
                    if (method.getReturnType() == boolean.class) return false;
                    if (method.getReturnType() == SlideState.class) return SlideState.NOT_RUNNING;
                    return null;
                });
        try {
            backendField.set(service, backend);
            QueleaProperties.get().setProperty(QueleaPropertyKeys.usePpKey, "true");
            onFx(() -> {
                TestMainPanel main = createPanel();
                var old = LivePanel.class.getDeclaredField("oldD");
                old.setAccessible(true);
                old.set(main.live, withoutConstructor(PresentationDisplayable.class));
                main.live.removeDisplayable();
                return null;
            });
            assertTrue(closed.await(5, java.util.concurrent.TimeUnit.SECONDS), "PowerPoint must be told to close");
            service.refresh().get(5, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            backendField.set(service, previousBackend);
            if (previousSetting == null) QueleaProperties.get().remove(QueleaPropertyKeys.usePpKey);
            else QueleaProperties.get().setProperty(QueleaPropertyKeys.usePpKey, previousSetting);
            onFx(() -> { QueleaApp.get().setMainWindow(previousWindow); QueleaApp.get().setProjectionWindow(previousProjection); return null; });
        }
    }

    @Test
    void removedOpenOfficeDeckClosesOnGoingLiveWithASong() throws Exception {
        withOpenOfficeDeck((main, deck) -> {
            var list = main.schedule.list;
            var song = new SongDisplayable.Builder("Song", "").lyrics("Words").get();
            list.add(deck);
            list.add(deck);
            main.live.setScheduleItem(list.getItems().getLast(), 0);
            list.removeCurrentItem();
            main.live.setDisplayable(song, 0);
            assertEquals(0, deck.document.closes, "the other schedule entry still owns the document");

            main.live.setScheduleItem(list.getItems().getFirst(), 0);
            list.getSelectionModel().clearAndSelect(0);
            list.removeCurrentItem();
            assertTrue(list.isEmpty());
            assertSame(deck, main.live.getDisplayable());
            assertEquals(0, deck.document.closes, "removing the last entry must keep the live deck usable");
            main.live.setDisplayable(song, 0);
            assertEquals(1, deck.document.closes);
        });
    }

    @Test
    void removedOpenOfficeDeckStaysOpenUntilPreviewReleasesIt() throws Exception {
        withOpenOfficeDeck((main, deck) -> {
            var list = main.schedule.list;
            list.add(deck);
            main.live.setScheduleItem(list.getItems().getFirst(), 0);
            list.removeCurrentItem();
            list.add(deck);
            main.live.removeDisplayable();
            assertEquals(0, deck.document.closes, "adding the deck back cancels its pending disposal");

            var row = list.getItems().getFirst();
            main.preview.setScheduleItem(row, 0);
            main.live.setScheduleItem(row, 0);
            list.clearSchedule();
            main.live.removeDisplayable();
            assertEquals(0, deck.document.closes, "preview still owns the document");
            main.preview.removeDisplayable();
            assertEquals(1, deck.document.closes);
        });
    }

    @Test
    void shutdownClosesADeckRetainedAfterScheduleReplacement() throws Exception {
        withOpenOfficeDeck((main, deck) -> {
            var list = main.schedule.list;
            list.add(deck);
            var replacement = new Schedule();
            replacement.add(deck);
            list.setSchedule(replacement);
            assertEquals(0, deck.document.closes, "the replacement schedule retained the same deck");
            main.live.setScheduleItem(list.getItems().getFirst(), 0);
            list.setSchedule(new Schedule());
            assertEquals(0, deck.document.closes);
            list.disposeAllItems();
            assertEquals(1, deck.document.closes);
        });
    }

    private void withOpenOfficeDeck(BiConsumer<TestMainPanel, TestDeck> test) throws Exception {
        assumeAvailable();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        var properties = QueleaProperties.get();
        boolean previousClear = properties.getClearLiveOnRemove();
        String previousPP = properties.getProperty(QueleaPropertyKeys.usePpKey);
        try {
            properties.setClearLiveOnRemove(false);
            properties.setProperty(QueleaPropertyKeys.usePpKey, "false");
            onFx(() -> {
                var main = createPanel();
                var deck = withoutConstructor(TestDeck.class);
                var office = withoutConstructor(OOPresentation.class);
                deck.document = new TestOfficeDocument();
                var documentField = OOPresentation.class.getDeclaredField("doc");
                documentField.setAccessible(true);
                documentField.set(office, deck.document);
                var backend = PresentationDisplayable.class.getDeclaredField("ooPresentation");
                backend.setAccessible(true);
                backend.set(deck, office);
                test.accept(main, deck);
                return null;
            });
        } finally {
            properties.setClearLiveOnRemove(previousClear);
            if (previousPP == null) properties.remove(QueleaPropertyKeys.usePpKey);
            else properties.setProperty(QueleaPropertyKeys.usePpKey, previousPP);
            onFx(() -> { QueleaApp.get().setMainWindow(previousWindow); QueleaApp.get().setProjectionWindow(previousProjection); return null; });
        }
    }

    private static final class TestDeck extends PresentationDisplayable implements Presentation {
        private TestOfficeDocument document;
        private TestDeck() throws java.io.IOException { super(null); }
        @Override public String getPreviewText() { return "Test deck"; }
        @Override public Presentation getPresentation() { return this; }
        @Override public PresentationSlide[] getSlides() { return new PresentationSlide[0]; }
        @Override public PresentationSlide getSlide(int index) { throw new IndexOutOfBoundsException(index); }
    }

    private static final class TestOfficeDocument implements XComponent {
        private int closes;
        @Override public void addEventListener(XEventListener listener) { }
        @Override public void removeEventListener(XEventListener listener) { }
        @Override public void dispose() { closes++; }
    }

    private static TestMainPanel createPanel() throws Exception {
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
        main.live.getLyricsPanel().updateCanvas();
        main.preview.getLyricsPanel().updateCanvas();
        return main;
    }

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
        @Override public void updateScheduleDisplay() {
            IndexedDisplayable selected = list.getSelectionModel().getSelectedItem();
            if (selected != null) {
                QueleaApp.get().getMainWindow().getMainPanel().getPreviewPanel().setScheduleItem(selected, 0);
            }
        }
    }
}
