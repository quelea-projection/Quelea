package org.quelea.server.v2;

import java.lang.reflect.Constructor;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.application.Platform;
import org.junit.jupiter.api.Test;
import org.quelea.data.ThemeDTO;
import org.quelea.data.displayable.Displayable;
import org.quelea.data.displayable.BiblePassage;
import org.quelea.data.displayable.IndexedDisplayable;
import org.quelea.data.displayable.SongDisplayable;
import org.quelea.data.displayable.TextSection;
import org.quelea.data.displayable.WebDisplayable;
import org.quelea.data.bible.Bible;
import org.quelea.data.bible.BibleVerse;
import org.quelea.services.utils.QueleaProperties;
import org.quelea.services.utils.QueleaPropertyKeys;
import org.quelea.windows.main.LivePanel;
import org.quelea.windows.main.DisplayStage;
import org.quelea.windows.main.MainPanel;
import org.quelea.windows.main.MainWindow;
import org.quelea.windows.main.PreviewPanel;
import org.quelea.windows.main.QueleaApp;
import org.quelea.windows.main.schedule.ScheduleList;
import org.quelea.windows.main.schedule.SchedulePanel;
import org.quelea.windows.main.toolbars.MainToolbar;
import org.quelea.windows.lyrics.SelectLyricsList;
import org.quelea.windows.lyrics.SelectLyricsPanel;
import static org.junit.jupiter.api.Assertions.*;
import static org.quelea.testutil.FxTestSupport.assumeAvailable;
import static org.quelea.testutil.FxTestSupport.onFx;

/** The real schedule and v2 control, with an isolated application shell. */
class ScheduleOccurrenceIntegrationTest {
    @Test
    void replacingLiveTimerRepublishesUnchangedMediaState() throws Exception {
        assumeAvailable();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        var executor = Executors.newSingleThreadExecutor();
        try {
            RemoteEventBus bus = new RemoteEventBus(executor);
            CountDownLatch mediaEvents = new CountDownLatch(2);
            var events = new CopyOnWriteArrayList<RemoteEvent>();
            bus.subscribe((sequence, event) -> {
                events.add(event);
                if (event instanceof RemoteEvent.MediaChanged) mediaEvents.countDown();
            });
            MainPanel main = onFx(() -> {
                MainPanel panel = createMainPanel();
                TestToolbar toolbar = withoutConstructor(TestToolbar.class);
                toolbar.recording = new SimpleBooleanProperty(false);
                LiveStateWatcher watcher = new LiveStateWatcher(panel, toolbar, new ItemIds(), bus,
                        new NoticeReader(new org.quelea.services.notice.NoticeDialog(), new NoticeIds()));
                watcher.install();
                ScheduleList list = panel.getSchedulePanel().getScheduleList();
                list.add(new org.quelea.data.displayable.TimerDisplayable("First", 90, "", "", ThemeDTO.DEFAULT_THEME));
                panel.getLivePanel().setScheduleItem(list.getItems().getFirst(), 0);
                return panel;
            });
            onFx(() -> null);
            executor.submit(() -> {}).get(5, TimeUnit.SECONDS);
            onFx(() -> {
                ScheduleList list = main.getSchedulePanel().getScheduleList();
                list.replaceItem(list.getItems().getFirst(),
                        new org.quelea.data.displayable.TimerDisplayable("Edited", 120, "", "", ThemeDTO.DEFAULT_THEME));
                main.getLivePanel().setScheduleItem(list.getItems().getFirst(), 0);
                return null;
            });
            assertTrue(mediaEvents.await(5, TimeUnit.SECONDS));
            var media = events.stream().filter(RemoteEvent.MediaChanged.class::isInstance)
                    .map(RemoteEvent.MediaChanged.class::cast).toList();
            assertEquals(2, media.size());
            assertEquals(media.getFirst(), media.getLast(), "the replacement has the same occurrence and playback state");
            int lastLiveItem = -1;
            int lastMedia = -1;
            for (int i = 0; i < events.size(); i++) {
                if (events.get(i) instanceof RemoteEvent.LiveItemChanged) lastLiveItem = i;
                if (events.get(i) instanceof RemoteEvent.MediaChanged) lastMedia = i;
            }
            assertTrue(lastMedia > lastLiveItem, "the replacement media follows its live item event");
        } finally {
            executor.shutdownNow();
            onFx(() -> {
                QueleaApp.get().setMainWindow(previousWindow);
                QueleaApp.get().setProjectionWindow(previousProjection);
                return null;
            });
        }
    }

    @Test
    void remoteRemovalKeepsDesktopSelectionAndPreviewInSync() throws Exception {
        assumeAvailable();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        try {
            onFx(() -> {
                MainPanel main = createMainPanel();
                SchedulePanel actualPanel = new SchedulePanel();
                var field = main.getSchedulePanel().getClass().getDeclaredField("list");
                field.setAccessible(true);
                field.set(main.getSchedulePanel(), actualPanel.getScheduleList());
                ScheduleList list = actualPanel.getScheduleList();
                TestToolbar toolbar = withoutConstructor(TestToolbar.class);
                toolbar.recording = new SimpleBooleanProperty(false);
                LiveReader reader = new LiveReader(main, toolbar, new ItemIds(), () -> 0);
                FxQueleaControl control = new FxQueleaControl(main, toolbar, reader, () -> 0, FxCall.fx(), null);
                for (int index : new int[] {0, 1, 2}) {
                    list.clearSchedule();
                    list.add(new SongDisplayable.Builder("First", "Author").lyrics("Verse 1\nFirst").get());
                    list.add(new SongDisplayable.Builder("Second", "Author").lyrics("Verse 1\nSecond").get());
                    list.add(new SongDisplayable.Builder("Third", "Author").lyrics("Verse 1\nThird").get());
                    String id = reader.schedule().items().get(index).id();
                    control.removeItem(id, null);
                    int expected = Math.min(index, 1);
                    assertEquals(expected, list.getSelectionModel().getSelectedIndex());
                    assertTrue(main.getPreviewPanel().showsScheduleItem(list.getItems().get(expected)));
                    main.getPreviewPanel().goLive();
                    assertTrue(main.getLivePanel().showsScheduleItem(list.getItems().get(expected)));
                }
                return null;
            });
        } finally {
            onFx(() -> {
                QueleaApp.get().setMainWindow(previousWindow);
                QueleaApp.get().setProjectionWindow(previousProjection);
                return null;
            });
        }
    }

    @Test
    void changingDesktopPreviewPublishesScheduleEventWithoutChangingRevision() throws Exception {
        assumeAvailable();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        var executor = Executors.newSingleThreadExecutor();
        try {
            RemoteEventBus bus = new RemoteEventBus(executor);
            CountDownLatch received = new CountDownLatch(1);
            var events = new CopyOnWriteArrayList<RemoteEvent.ScheduleChanged>();
            bus.subscribe((sequence, event) -> {
                if (event instanceof RemoteEvent.ScheduleChanged changed) {
                    events.add(changed);
                    received.countDown();
                }
            });
            onFx(() -> {
                MainPanel main = createMainPanel();
                ScheduleList schedule = main.getSchedulePanel().getScheduleList();
                schedule.add(new SongDisplayable.Builder("First", "Author").lyrics("Verse 1\nFirst").get());
                schedule.add(new SongDisplayable.Builder("Second", "Author").lyrics("Verse 1\nSecond").get());
                main.getPreviewPanel().setScheduleItem(schedule.getItems().getFirst(), 0);
                TestToolbar toolbar = withoutConstructor(TestToolbar.class);
                toolbar.recording = new SimpleBooleanProperty(false);
                var dialog = new org.quelea.services.notice.NoticeDialog();
                var watcher = new LiveStateWatcher(main, toolbar, new ItemIds(), bus,
                        new NoticeReader(dialog, new NoticeIds()));
                watcher.install();
                long revision = watcher.scheduleRevision();
                main.getPreviewPanel().setScheduleItem(schedule.getItems().getLast(), 0);
                assertEquals(revision, watcher.scheduleRevision());
                assertFalse(watcher.reader().schedule().items().getFirst().preview());
                assertTrue(watcher.reader().schedule().items().getLast().preview());
                return null;
            });
            assertTrue(received.await(10, TimeUnit.SECONDS));
            assertEquals(0, events.getFirst().revision());
        } finally {
            executor.shutdownNow();
            onFx(() -> {
                QueleaApp.get().setMainWindow(previousWindow);
                QueleaApp.get().setProjectionWindow(previousProjection);
                return null;
            });
        }
    }

    @Test
    void rejectedDocumentAdditionDisposesTheOpenedDocument() throws Exception {
        var disposals = new java.util.concurrent.atomic.AtomicInteger();
        Displayable opened = (Displayable) java.lang.reflect.Proxy.newProxyInstance(
                Displayable.class.getClassLoader(), new Class<?>[]{Displayable.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("dispose")) {
                        disposals.incrementAndGet();
                    }
                    return null;
                });
        var control = new FxQueleaControl(null, null, null, () -> 5,
                new FxCall(Runnable::run, () -> true), null);
        assertThrows(ScheduleConflictException.class, () -> control.addOpenedLibraryFile(
                MediaLibrary.Kind.DOCUMENT, new java.io.File("test.pptx"), opened, 4L));
        assertEquals(1, disposals.get());
    }

    @Test
    void cancelledDocumentAdditionDisposesTheOpenedDocument() {
        var disposals = new java.util.concurrent.atomic.AtomicInteger();
        Displayable opened = (Displayable) java.lang.reflect.Proxy.newProxyInstance(
                Displayable.class.getClassLoader(), new Class<?>[]{Displayable.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("dispose")) {
                        disposals.incrementAndGet();
                    }
                    return null;
                });
        var control = new FxQueleaControl(null, null, null, () -> 5,
                new FxCall(task -> {}, () -> false), null);
        assertThrows(FxCall.TimeoutException.class, () -> control.addOpenedLibraryFile(
                MediaLibrary.Kind.DOCUMENT, new java.io.File("test.pptx"), opened, 5L));
        assertEquals(1, disposals.get());
    }

    @Test
    void documentAcceptedByScheduleIsNotDisposedIfReplyFails() throws Exception {
        assumeAvailable();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        try {
            onFx(() -> {
                MainPanel main = createMainPanel();
                var disposals = new java.util.concurrent.atomic.AtomicInteger();
                WebDisplayable opened = new WebDisplayable("about:blank") {
                    @Override public void dispose() {
                        disposals.incrementAndGet();
                    }
                };
                var control = new FxQueleaControl(main, null, null, () -> 5, FxCall.fx(), null);
                assertThrows(NullPointerException.class, () -> control.addOpenedLibraryFile(
                        MediaLibrary.Kind.DOCUMENT, new java.io.File("test.pptx"), opened, 5L));
                assertSame(opened, main.getSchedulePanel().getScheduleList().getItems().getFirst().displayable());
                assertEquals(0, disposals.get());
                return null;
            });
        } finally {
            onFx(() -> {
                QueleaApp.get().setMainWindow(previousWindow);
                QueleaApp.get().setProjectionWindow(previousProjection);
                return null;
            });
        }
    }

    @Test
    void navigatingPastEitherEndOfTheScheduleKeepsTheLiveVerse() throws Exception {
        assumeAvailable();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        try {
            onFx(() -> {
                MainPanel main = createMainPanel();
                TestToolbar toolbar = withoutConstructor(TestToolbar.class);
                toolbar.recording = new SimpleBooleanProperty(false);
                LiveReader reader = new LiveReader(main, toolbar, new ItemIds(), () -> 0);
                FxQueleaControl control = new FxQueleaControl(main, toolbar, reader, () -> 0, FxCall.fx(), null);

                ScheduleList schedule = main.getSchedulePanel().getScheduleList();
                schedule.add(new SongDisplayable.Builder("Song", "Author")
                        .lyrics("Verse 1\nFirst\n\nVerse 2\nSecond").get());
                var onlyItem = schedule.getItems().getFirst();
                main.getPreviewPanel().setScheduleItem(onlyItem, 0);
                main.getLivePanel().setScheduleItem(onlyItem, 1);
                LiveState secondVerse = control.getState();
                assertEquals(1, secondVerse.sectionIndex());
                assertAll(
                        () -> assertEquals(secondVerse, control.nextItem()),
                        () -> assertEquals(secondVerse, control.previousItem()));
                return null;
            });
        } finally {
            onFx(() -> {
                QueleaApp.get().setMainWindow(previousWindow);
                QueleaApp.get().setProjectionWindow(previousProjection);
                return null;
            });
        }
    }

    @Test
    void remoteNavigationWorksAfterRemovingTheLastLiveScheduleItem() throws Exception {
        assumeAvailable();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        boolean previousClear = QueleaProperties.get().getClearLiveOnRemove();
        var dispatcher = Executors.newSingleThreadExecutor();
        RemoteApiServer server = null;
        MainPanel[] main = new MainPanel[1];
        try {
            QueleaProperties.get().setClearLiveOnRemove(false);
            FxQueleaControl control = onFx(() -> {
                main[0] = createMainPanel();
                ScheduleList schedule = main[0].getSchedulePanel().getScheduleList();
                WebDisplayable web = new WebDisplayable("about:blank");
                schedule.add(web);
                schedule.getSelectionModel().clearAndSelect(0);
                main[0].getPreviewPanel().setScheduleItem(schedule.getItems().getFirst(), 0);
                main[0].getPreviewPanel().goLive();
                schedule.getSelectionModel().clearAndSelect(0);
                schedule.removeCurrentItem();
                assertTrue(schedule.getItems().isEmpty());
                assertSame(web, main[0].getLivePanel().getDisplayable());
                TestToolbar toolbar = withoutConstructor(TestToolbar.class);
                toolbar.recording = new SimpleBooleanProperty(false);
                LiveReader reader = new LiveReader(main[0], toolbar, new ItemIds(), () -> 0);
                return new FxQueleaControl(main[0], toolbar, reader, () -> 0, FxCall.fx(), null);
            });
            DeviceAuth auth = token -> "test-token".equals(token)
                    ? java.util.Optional.of(new DeviceAuth.Device("d_test", "Test", Scope.CONTROL))
                    : java.util.Optional.empty();
            server = new RemoteApiServer(new RemoteApiServer.Config(0, false, "test", null), control,
                    new RemoteEventBus(dispatcher), auth, null);
            server.start();
            var http = java.net.http.HttpClient.newHttpClient();
            String itemId = control.getState().itemId();
            assertNotNull(itemId);
            for (String path : List.of("/api/v2/live/next", "/api/v2/live/prev")) {
                var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + server.getPort() + path))
                        .header("Authorization", "Bearer test-token")
                        .POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build();
                var response = http.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, response.statusCode(), response.body());
                assertEquals(itemId, com.google.gson.JsonParser.parseString(response.body()).getAsJsonObject().get("itemId").getAsString());
            }
            assertEquals(itemId, control.getState().itemId());
        } finally {
            if (server != null) server.stop();
            dispatcher.shutdownNow();
            QueleaProperties.get().setClearLiveOnRemove(previousClear);
            onFx(() -> {
                if (main[0] != null) main[0].getLivePanel().removeDisplayable();
                QueleaApp.get().setMainWindow(previousWindow);
                QueleaApp.get().setProjectionWindow(previousProjection);
                return null;
            });
        }
    }

    @Test
    void sectionPreconditionIsCheckedWhenTheFxCommandExecutes() throws Exception {
        assumeAvailable();
        var switchBeforeCommand = new java.util.concurrent.atomic.AtomicBoolean();
        var firstId = new java.util.concurrent.atomic.AtomicReference<String>();
        var secondId = new java.util.concurrent.atomic.AtomicReference<String>();
        var sectionsVersion = new java.util.concurrent.atomic.AtomicReference<String>();
        var selected = new java.util.concurrent.atomic.AtomicInteger();
        FxQueleaControl control = onFx(() -> {
            TestMainPanel main = withoutConstructor(TestMainPanel.class);
            TestLivePanel live = withoutConstructor(TestLivePanel.class);
            TestLyricsPanel lyrics = withoutConstructor(TestLyricsPanel.class);
            lyrics.list = new SelectLyricsList();
            live.lyrics = lyrics;
            main.live = live;
            TestToolbar toolbar = withoutConstructor(TestToolbar.class);
            toolbar.recording = new SimpleBooleanProperty(false);
            SongDisplayable song = new SongDisplayable.Builder("Song", "Author")
                    .lyrics("Verse 1\nFirst\n\nVerse 2\nSecond").get();
            IndexedDisplayable first = new IndexedDisplayable(song, 0);
            IndexedDisplayable second = new IndexedDisplayable(song, 1);
            lyrics.list.getItems().setAll(song.getSections());
            lyrics.list.getSelectionModel().select(0);
            live.setScheduleItem(first, 0);
            LiveReader reader = new LiveReader(main, toolbar, new ItemIds(), () -> 0);
            firstId.set(reader.liveItemId());
            sectionsVersion.set(reader.sections().sectionsVersion());
            FxCall fx = new FxCall(task -> Platform.runLater(() -> {
                if (switchBeforeCommand.getAndSet(false)) {
                    live.setScheduleItem(second, 0);
                    lyrics.list.getSelectionModel().select(0);
                    secondId.set(reader.liveItemId());
                }
                task.run();
                selected.set(lyrics.list.getSelectionModel().getSelectedIndex());
            }), Platform::isFxApplicationThread);
            return new FxQueleaControl(main, toolbar, reader, () -> 0, fx, null);
        });
        assertEquals(1, control.gotoSection(firstId.get(), sectionsVersion.get(), 1).sectionIndex());
        switchBeforeCommand.set(true);
        ApiException error = assertThrows(ApiException.class, () -> control.gotoSection(firstId.get(), sectionsVersion.get(), 1));
        assertEquals(409, error.getStatus());
        assertEquals("live_item_changed", error.getCode());
        onFx(() -> null);
        assertEquals(0, selected.get());
        assertNotEquals(firstId.get(), secondId.get(), "duplicate occurrences have distinct IDs");
        assertEquals(1, control.gotoSection(secondId.get(), sectionsVersion.get(), 1).sectionIndex());
        ApiException staleMedia = assertThrows(ApiException.class, () -> control.setMedia(firstId.get(), 0.75, null));
        assertEquals("live_item_changed", staleMedia.getCode());
    }

    @Test
    void stoppedVideoRejectsSeekingAndPausedVideoAllowsIt() throws Exception {
        org.quelea.testutil.VideoTestSupport.assumeVideoAvailable();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        boolean previousAutoplay = QueleaProperties.get().getAutoPlayVideo();
        MainPanel[] main = new MainPanel[1];
        try {
            QueleaProperties.get().setAutoPlayVideo(false);
            onFx(() -> {
                main[0] = createMainPanel();
                TestToolbar toolbar = withoutConstructor(TestToolbar.class);
                toolbar.recording = new SimpleBooleanProperty(false);
                LiveReader reader = new LiveReader(main[0], toolbar, new ItemIds(), () -> 0);
                FxQueleaControl control = new FxQueleaControl(main[0], toolbar, reader, () -> 0, FxCall.fx(), null);
                main[0].getLivePanel().setDisplayable(new org.quelea.data.displayable.VideoDisplayable(
                        org.quelea.testutil.VideoTestSupport.TEST_VIDEO.getAbsolutePath()), 0);
                String id = control.getState().itemId();
                assertFalse(control.getState().media().seekable());
                ApiException error = assertThrows(ApiException.class, () -> control.setMedia(id, 0.75, true));
                assertEquals("media_not_seekable", error.getCode());
                assertEquals(0.0, control.getState().media().position());
                assertFalse(control.getState().media().loop());
                assertTrue(control.playMedia(id).media().seekable());
                assertTrue(control.pauseMedia(id).media().seekable());
                assertEquals(0.5, control.setMedia(id, 0.5, null).media().position());
                assertFalse(control.stopMedia(id).media().seekable());
                assertEquals("media_not_seekable",
                        assertThrows(ApiException.class, () -> control.setMedia(id, 0.75, null)).getCode());
                return null;
            });
        } finally {
            QueleaProperties.get().setAutoPlayVideo(previousAutoplay);
            onFx(() -> {
                if (main[0] != null) main[0].getLivePanel().removeDisplayable();
                QueleaApp.get().setMainWindow(previousWindow);
                QueleaApp.get().setProjectionWindow(previousProjection);
                return null;
            });
        }
    }

    @Test
    void delayedMediaCommandRejectsChangedLiveItem() throws Exception {
        assumeAvailable();
        var firstId = new java.util.concurrent.atomic.AtomicReference<String>();
        FxQueleaControl control = onFx(() -> {
            TestMainPanel main = withoutConstructor(TestMainPanel.class);
            TestLivePanel live = withoutConstructor(TestLivePanel.class);
            TestLyricsPanel lyrics = withoutConstructor(TestLyricsPanel.class);
            lyrics.list = new SelectLyricsList();
            live.lyrics = lyrics;
            main.live = live;
            TestToolbar toolbar = withoutConstructor(TestToolbar.class);
            toolbar.recording = new SimpleBooleanProperty(false);
            SongDisplayable song = new SongDisplayable.Builder("Song", "Author")
                    .lyrics("Verse 1\nFirst").get();
            IndexedDisplayable first = new IndexedDisplayable(song, 0);
            IndexedDisplayable second = new IndexedDisplayable(song, 1);
            live.setScheduleItem(first, 0);
            LiveReader reader = new LiveReader(main, toolbar, new ItemIds(), () -> 0);
            firstId.set(reader.liveItemId());
            FxCall fx = new FxCall(task -> Platform.runLater(() -> {
                live.setScheduleItem(second, 0);
                task.run();
            }), Platform::isFxApplicationThread);
            return new FxQueleaControl(main, toolbar, reader, () -> 0, fx, null);
        });
        ApiException error = assertThrows(ApiException.class, () -> control.setMedia(firstId.get(), 0.75, null));
        assertEquals(409, error.getStatus());
        assertEquals("live_item_changed", error.getCode());
    }

    @Test
    void editedLiveSectionsAreAnnouncedAndStaleSelectionIsRejected() throws Exception {
        assumeAvailable();
        var executor = Executors.newSingleThreadExecutor();
        try {
            RemoteEventBus bus = new RemoteEventBus(executor);
            var events = new CopyOnWriteArrayList<RemoteEvent>();
            bus.subscribe((sequence, event) -> events.add(event));
            onFx(() -> {
                TestMainPanel main = withoutConstructor(TestMainPanel.class);
                TestLivePanel live = withoutConstructor(TestLivePanel.class);
                TestLyricsPanel lyrics = withoutConstructor(TestLyricsPanel.class);
                lyrics.list = new SelectLyricsList();
                live.lyrics = lyrics;
                main.live = live;
                TestToolbar toolbar = withoutConstructor(TestToolbar.class);
                toolbar.recording = new SimpleBooleanProperty(false);
                SongDisplayable song = new SongDisplayable.Builder("Song", "Author")
                        .lyrics("Verse 1\nFirst\n\nVerse 2\nSecond").get();
                IndexedDisplayable occurrence = new IndexedDisplayable(song, 0);
                live.setScheduleItem(occurrence, 0);
                lyrics.list.getItems().setAll(song.getSections());
                lyrics.list.getSelectionModel().select(0);
                LiveStateWatcher watcher = new LiveStateWatcher(main, toolbar, new ItemIds(), bus, null);
                LiveReader reader = watcher.reader();
                FxQueleaControl control = new FxQueleaControl(main, toolbar, reader, () -> 0, FxCall.fx(), null);
                var changed = LiveStateWatcher.class.getDeclaredMethod("liveChanged", Displayable.class);
                changed.setAccessible(true);
                changed.invoke(watcher, song);
                String itemId = reader.liveItemId();
                String oldVersion = reader.sections().sectionsVersion();

                song.addSection(1, new TextSection("Inserted", new String[]{"New words"}, null, false));
                lyrics.list.getItems().setAll(song.getSections());
                lyrics.list.getSelectionModel().select(0);
                changed.invoke(watcher, song);
                String newVersion = reader.sections().sectionsVersion();
                assertNotEquals(oldVersion, newVersion);
                ApiException stale = assertThrows(ApiException.class, () -> control.gotoSection(itemId, oldVersion, 1));
                assertEquals("live_sections_changed", stale.getCode());
                assertEquals(0, lyrics.list.getSelectionModel().getSelectedIndex());
                assertEquals(1, control.gotoSection(itemId, newVersion, 1).sectionIndex());
                changed.invoke(watcher, song);

                SongDisplayable replacement = new SongDisplayable(song);
                live.setScheduleItem(occurrence.withDisplayable(replacement, 0), 0);
                lyrics.list.getItems().setAll(replacement.getSections());
                lyrics.list.getSelectionModel().select(0);
                assertEquals(itemId, reader.liveItemId(), "replacement retains its occurrence ID");
                assertNotEquals(newVersion, reader.sections().sectionsVersion(),
                        "a replacement has a new version even if its text is the same");
                assertEquals("live_sections_changed", assertThrows(ApiException.class,
                        () -> control.gotoSection(itemId, newVersion, 1)).getCode());
                changed.invoke(watcher, replacement);
                return null;
            });
            executor.submit(() -> { }).get(5, TimeUnit.SECONDS);
            var updates = events.stream().filter(RemoteEvent.LiveSectionsChanged.class::isInstance)
                    .map(RemoteEvent.LiveSectionsChanged.class::cast).toList();
            assertEquals(1, updates.size(), "only the edit, not a selection, changes the sections version");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void publicSnapshotUsesTheVersesOnEachParallelBibleSlide() throws Exception {
        assumeAvailable();
        QueleaProperties props = QueleaProperties.get();
        String oldMax = props.getProperty(QueleaPropertyKeys.maxBibleVersesKey);
        String oldUseChars = props.getProperty(QueleaPropertyKeys.useMaxBibleCharsKey);
        String oldNumbers = props.getProperty(QueleaPropertyKeys.showVerseNumbersKey);
        String oldMaxChars = props.getProperty(QueleaPropertyKeys.maxCharsKey);
        String oldSplit = props.getProperty(QueleaPropertyKeys.splitBibleVersesKey);
        try {
            onFx(() -> {
                props.setProperty(QueleaPropertyKeys.maxBibleVersesKey, "2");
                props.setProperty(QueleaPropertyKeys.useMaxBibleCharsKey, "true");
                Bible[] bibles = new Bible[2];
                for (int i = 0; i < bibles.length; i++) {
                    String name = i == 0 ? "Alpha" : "Beta";
                    String first = i == 0 ? "First verse words" : "Un deux trois";
                    String second = i == 0 ? "Second verse words" : "Quatre cinq six";
                    String xml = "<XMLBIBLE biblename=\"" + name + "\"><BIBLEBOOK bnumber=\"43\" bname=\"John\">"
                            + "<CHAPTER cnumber=\"3\"><VERS vnumber=\"16\">" + first + "</VERS>"
                            + "<VERS vnumber=\"17\">" + second + "</VERS></CHAPTER></BIBLEBOOK></XMLBIBLE>";
                    var document = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                            .parse(new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                    bibles[i] = Bible.parseXML(document.getDocumentElement(), name);
                }
                var chapter = bibles[0].getBookByNumber(43).getChapter(0);
                TestMainPanel main = withoutConstructor(TestMainPanel.class);
                TestLivePanel live = withoutConstructor(TestLivePanel.class);
                TestLyricsPanel lyrics = withoutConstructor(TestLyricsPanel.class);
                lyrics.list = new SelectLyricsList();
                live.lyrics = lyrics;
                main.live = live;
                TestToolbar toolbar = withoutConstructor(TestToolbar.class);
                toolbar.recording = new SimpleBooleanProperty(false);
                LiveReader reader = new LiveReader(main, toolbar, new ItemIds(), () -> 0);
                for (boolean showNumbers : new boolean[]{true, false}) {
                    props.setProperty(QueleaPropertyKeys.showVerseNumbersKey, Boolean.toString(showNumbers));
                    BiblePassage passage = new BiblePassage("Alpha", "John 3:16-17",
                            new BibleVerse[]{chapter.getVerse(16), chapter.getVerse(17)}, false)
                            .withVersions(List.of(bibles));
                    live.setScheduleItem(new IndexedDisplayable(passage, 0), 0);
                    lyrics.list.getItems().setAll(passage.getSections());
                    assertEquals(2, lyrics.list.getItems().size());
                    lyrics.list.getSelectionModel().select(0);
                    assertEquals(List.of(new PublicLive.VerseRef(3, 16)), reader.publicLive().bible().verses());
                    lyrics.list.getSelectionModel().select(1);
                    assertEquals(List.of(new PublicLive.VerseRef(3, 17)), reader.publicLive().bible().verses());
                }

                String missingXml = "<XMLBIBLE biblename=\"Missing\"><BIBLEBOOK bnumber=\"43\" bname=\"John\">"
                        + "<CHAPTER cnumber=\"3\"><VERS vnumber=\"16\">Un deux trois</VERS>"
                        + "</CHAPTER></BIBLEBOOK></XMLBIBLE>";
                var missingDocument = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                        .parse(new java.io.ByteArrayInputStream(missingXml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                Bible missing = Bible.parseXML(missingDocument.getDocumentElement(), "Missing");
                BiblePassage missingPrimary = new BiblePassage("Alpha", "John 3:16-17",
                        new BibleVerse[]{chapter.getVerse(16), chapter.getVerse(17)}, false)
                        .withVersions(List.of(missing, bibles[0]));
                live.setScheduleItem(new IndexedDisplayable(missingPrimary, 0), 0);
                lyrics.list.getItems().setAll(missingPrimary.getSections());
                lyrics.list.getSelectionModel().select(1);
                assertEquals(List.of(new PublicLive.VerseRef(3, 17)), reader.publicLive().bible().verses(),
                        "a verse visible only in another translation is still reported");

                props.setProperty(QueleaPropertyKeys.useMaxBibleCharsKey, "false");
                props.setProperty(QueleaPropertyKeys.maxCharsKey, "8");
                props.setProperty(QueleaPropertyKeys.splitBibleVersesKey, "false");
                BiblePassage split = new BiblePassage("Alpha", "John 3:16",
                        new BibleVerse[]{chapter.getVerse(16)}, false).withVersions(List.of(bibles));
                live.setScheduleItem(new IndexedDisplayable(split, 0), 0);
                lyrics.list.getItems().setAll(split.getSections());
                assertTrue(lyrics.list.getItems().size() > 1);
                for (int i = 0; i < lyrics.list.getItems().size(); i++) {
                    lyrics.list.getSelectionModel().select(i);
                    assertEquals(List.of(new PublicLive.VerseRef(3, 16)), reader.publicLive().bible().verses(),
                            "each part of a split verse retains its reference");
                }
                return null;
            });
        } finally {
            restoreProperty(props, QueleaPropertyKeys.maxBibleVersesKey, oldMax);
            restoreProperty(props, QueleaPropertyKeys.useMaxBibleCharsKey, oldUseChars);
            restoreProperty(props, QueleaPropertyKeys.showVerseNumbersKey, oldNumbers);
            restoreProperty(props, QueleaPropertyKeys.maxCharsKey, oldMaxChars);
            restoreProperty(props, QueleaPropertyKeys.splitBibleVersesKey, oldSplit);
        }
    }

    private static void restoreProperty(QueleaProperties properties, String key, String value) {
        if (value == null) properties.remove(key);
        else properties.setProperty(key, value);
    }

    @Test
    void publicSnapshotIncludesBibleReferencesForTheSelectedSlide() throws Exception {
        assumeAvailable();
        PublicLive snapshot = onFx(() -> {
            String xml = "<XMLBIBLE biblename=\"Test Bible\"><BIBLEBOOK bnumber=\"43\" bname=\"John\">"
                    + "<CHAPTER cnumber=\"3\"><VERS vnumber=\"16\">First verse words</VERS>"
                    + "<VERS vnumber=\"17\">Second verse words</VERS></CHAPTER></BIBLEBOOK></XMLBIBLE>";
            var document = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            Bible bible = Bible.parseXML(document.getDocumentElement(), "Test Bible");
            var chapter = bible.getBookByNumber(43).getChapter(0);
            BiblePassage passage = new BiblePassage("Test Bible", "John 3:16-17",
                    new BibleVerse[]{chapter.getVerse(16), chapter.getVerse(17)}, false);
            TestMainPanel main = withoutConstructor(TestMainPanel.class);
            TestLivePanel live = withoutConstructor(TestLivePanel.class);
            TestLyricsPanel lyrics = withoutConstructor(TestLyricsPanel.class);
            lyrics.list = new SelectLyricsList();
            lyrics.list.getItems().setAll(
                    new TextSection("", new String[]{"<sup>16</sup> First verse words"}, null, false),
                    new TextSection("", new String[]{"<sup>17</sup> Second verse words"}, null, false));
            lyrics.list.getSelectionModel().select(1);
            live.lyrics = lyrics;
            live.setScheduleItem(new IndexedDisplayable(passage, 0), 0);
            main.live = live;
            TestToolbar toolbar = withoutConstructor(TestToolbar.class);
            toolbar.recording = new SimpleBooleanProperty(false);
            return new LiveReader(main, toolbar, new ItemIds(), () -> 0).publicLive();
        });
        assertEquals("bible", snapshot.itemType());
        assertEquals(1, snapshot.sectionIndex());
        assertEquals(List.of("17 Second verse words"), snapshot.lines());
        assertEquals("Test Bible", snapshot.bible().translation());
        assertEquals(43, snapshot.bible().book());
        assertEquals(List.of(new PublicLive.VerseRef(3, 17)), snapshot.bible().verses());
    }

    @Test
    void publicSnapshotCapturesTheSameLiveItemAndSectionInOneFxCall() throws Exception {
        assumeAvailable();
        CountDownLatch changed = new CountDownLatch(1);
        var submissions = new java.util.concurrent.atomic.AtomicInteger();
        FxQueleaControl control = onFx(() -> {
            TestMainPanel main = withoutConstructor(TestMainPanel.class);
            TestLivePanel live = withoutConstructor(TestLivePanel.class);
            TestLyricsPanel lyrics = withoutConstructor(TestLyricsPanel.class);
            lyrics.list = new SelectLyricsList();
            live.lyrics = lyrics;
            main.live = live;
            TestToolbar toolbar = withoutConstructor(TestToolbar.class);
            toolbar.recording = new SimpleBooleanProperty(false);

            SongDisplayable first = new SongDisplayable.Builder("First", "Author")
                    .lyrics("Verse 1\nFirst line\n\nVerse 2\nFirst second line")
                    .translations(new HashMap<>(java.util.Map.of("Swedish", "Första raden\n\nAndra raden"))).get();
            SongDisplayable second = new SongDisplayable.Builder("Second", "Author")
                    .lyrics("Verse 1\nOther first line\n\nVerse 2\nOther second line")
                    .translations(new HashMap<>(java.util.Map.of("Swedish", "Annan första\n\nAnnan andra"))).get();
            live.setScheduleItem(new IndexedDisplayable(first, 0), 0);
            lyrics.list.getItems().setAll(first.getSections());
            lyrics.list.getSelectionModel().select(0);
            FxCall fx = new FxCall(task -> {
                submissions.incrementAndGet();
                Platform.runLater(() -> {
                    task.run();
                    // A slide change queued immediately after the capture can
                    // only happen after all fields have been collected.
                    live.setScheduleItem(new IndexedDisplayable(second, 1), 0);
                    lyrics.list.getItems().setAll(second.getSections());
                    lyrics.list.getSelectionModel().select(1);
                    changed.countDown();
                });
            }, Platform::isFxApplicationThread);
            return new FxQueleaControl(main, toolbar, new LiveReader(main, toolbar, new ItemIds(), () -> 0),
                    () -> 0, fx, null);
        });

        PublicLive snapshot = control.getPublicLive();
        assertTrue(changed.await(5, TimeUnit.SECONDS));
        assertEquals(1, submissions.get(), "all public fields must be read in one FX operation");
        assertEquals("First · Author", snapshot.title());
        assertEquals(0, snapshot.sectionIndex());
        assertEquals(List.of("First line"), snapshot.lines());
        assertEquals(List.of("Första raden"), snapshot.translations().get("Swedish"));

        PublicLive next = control.getPublicLive();
        assertEquals("Second · Author", next.title());
        assertEquals(1, next.sectionIndex());
        assertEquals(List.of("Other second line"), next.lines());
        assertEquals(List.of("Annan andra"), next.translations().get("Swedish"));
        assertEquals("First · Author", snapshot.title(), "later live changes must not change an earlier snapshot");
    }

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

    @Test
    void transposingALiveSongPreservesItsTranslationAndSlideFormatting() throws Exception {
        assumeAvailable();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        try {
            onFx(() -> {
                MainPanel main = createMainPanel();
                ScheduleList list = main.getSchedulePanel().getScheduleList();
                SongDisplayable song = new SongDisplayable("Song", "Author");
                song.setKey("C");
                var theme = ThemeDTO.getDTO(ThemeDTO.DEFAULT_THEME.getTheme());
                theme.setThemeName("Verse theme");
                song.addSection(new TextSection("Verse 1", new String[]{"C", "First line"},
                        new String[]{"Verse credit"}, false, theme));
                song.addSection(new TextSection("Chorus", new String[]{"G", "Sing together"}, null, true));
                song.setSequence("C V1 C");
                song.addTranslation("French", "Couplet\n\nRefrain");
                song.setCurrentTranslationLyrics("French");
                String originalXml = song.getXML();
                list.add(song);
                list.add(song);
                main.getLivePanel().setScheduleItem(list.getItems().getLast(), 1);

                LiveReader reader = new LiveReader(main, null, new ItemIds(), () -> 0);
                FxQueleaControl control = new FxQueleaControl(main, null, reader, () -> 0, FxCall.fx(), null);
                String liveId = reader.liveItemId();
                control.transpose(liveId, 2, null);

                SongDisplayable live = (SongDisplayable) main.getLivePanel().getDisplayable();
                assertSame(list.getItems().getLast().displayable(), live);
                assertEquals(liveId, reader.liveItemId());
                assertEquals(1, reader.sectionIndex());
                assertEquals("D", live.getKey());
                assertEquals("Couplet", live.getCurrentTranslationSection(1));
                TextSection verse = live.getSections()[1];
                assertArrayEquals(new String[]{"D", "First line"}, verse.getText(true, true));
                assertArrayEquals(new String[]{"Verse credit"}, verse.getSmallText());
                assertFalse(verse.shouldCapitaliseFirst());
                assertSame(theme, verse.getTheme());
                assertEquals("Refrain", live.getCurrentTranslationSection(2));
                // The schedule must save exactly the same song apart from its key, chords and database link.
                String expectedXml = originalXml.replace("<key>C</key>", "<key>D</key>")
                        .replace("<lyrics>C\n", "<lyrics>D\n").replace("<lyrics>G\n", "<lyrics>A\n")
                        .replace("<updateInDB>true</updateInDB>", "<updateInDB>false</updateInDB>");
                assertEquals(expectedXml, live.getXML());
                assertEquals(originalXml, list.getItems().getFirst().displayable().getXML());
                return null;
            });
        } finally {
            onFx(() -> { QueleaApp.get().setMainWindow(previousWindow); QueleaApp.get().setProjectionWindow(previousProjection); return null; });
        }
    }

    private static MainPanel createMainPanel() throws ReflectiveOperationException {
        Class<?> fixture = Class.forName("org.quelea.windows.main.ScheduleOccurrencePanelTest");
        var createPanel = fixture.getDeclaredMethod("createPanel");
        createPanel.setAccessible(true);
        return (MainPanel) createPanel.invoke(null);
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
        @Override public void updateScheduleDisplay() { }
    }
    private static final class TestLivePanel extends LivePanel {
        private IndexedDisplayable item;
        private TestLyricsPanel lyrics;
        @Override public IndexedDisplayable getScheduleItem() { return item; }
        @Override public Displayable getDisplayable() { return item == null ? null : item.displayable(); }
        @Override public void setScheduleItem(IndexedDisplayable item, int index) { this.item = item; }
        @Override public void removeDisplayable() { item = null; }
        @Override public boolean getLogoed() { return false; }
        @Override public boolean getBlacked() { return false; }
        @Override public boolean getCleared() { return false; }
        @Override public SelectLyricsPanel getLyricsPanel() { return lyrics; }
    }
    private static final class TestLyricsPanel extends SelectLyricsPanel {
        private SelectLyricsList list;
        private TestLyricsPanel() { super(null); }
        @Override public SelectLyricsList getLyricsList() { return list; }
        @Override public int getCurrentIndex() { return list.getSelectionModel().getSelectedIndex(); }
        @Override public void select(int index) { list.getSelectionModel().select(index); }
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
