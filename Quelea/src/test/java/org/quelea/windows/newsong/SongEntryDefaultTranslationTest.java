package org.quelea.windows.newsong;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import javafx.geometry.BoundingBox;
import javafx.scene.control.CheckBox;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.quelea.data.displayable.Displayable;
import org.quelea.data.displayable.SongDisplayable;
import org.quelea.services.utils.QueleaProperties;
import org.quelea.windows.main.MainPanel;
import org.quelea.windows.main.MainWindow;
import org.quelea.windows.main.PreviewPanel;
import org.quelea.windows.main.QueleaApp;
import org.quelea.windows.main.DisplayStage;
import org.quelea.windows.main.schedule.ScheduleList;
import org.quelea.windows.main.schedule.SchedulePanel;

import static org.quelea.testutil.FxTestSupport.assumeAvailable;
import static org.quelea.testutil.FxTestSupport.onFx;

class SongEntryDefaultTranslationTest {
    @Test
    void newSongAddedToScheduleUsesDefaultTranslation() throws Exception {
        SongDisplayable added = saveNewSong(true, "French");
        Assertions.assertEquals("Paroles", added.getCurrentTranslationLyrics());
    }

    @Test
    void newSongKeepsTranslationInactiveWhenDefaultIsDisabledOrBlank() throws Exception {
        SongDisplayable disabled = saveNewSong(false, "French");
        SongDisplayable blank = saveNewSong(true, " ");
        Assertions.assertNull(disabled.getCurrentTranslationLyrics());
        Assertions.assertNull(blank.getCurrentTranslationLyrics());
        Assertions.assertEquals("Paroles", disabled.getTranslations().get("French"));
        Assertions.assertEquals("Paroles", blank.getTranslations().get("French"));
    }

    private SongDisplayable saveNewSong(boolean enabled, String name) throws Exception {
        assumeAvailable();
        QueleaProperties properties = QueleaProperties.get();
        boolean previousEnabled = properties.getUseDefaultTranslation();
        String previousName = properties.getDefaultTranslationName();
        MainWindow previousWindow = QueleaApp.get().getMainWindow();
        DisplayStage previousProjection = QueleaApp.get().getProjectionWindow();
        try {
            properties.setUseDefaultTranslation(enabled);
            properties.setDefaultTranslationName(name);
            SongDisplayable added = onFx(() -> {
                TestScheduleList list = new TestScheduleList();
                TestSchedulePanel schedule = withoutConstructor(TestSchedulePanel.class);
                schedule.list = list;
                TestMainPanel panel = withoutConstructor(TestMainPanel.class);
                panel.schedule = schedule;
                panel.preview = withoutConstructor(TestPreviewPanel.class);
                TestMainWindow main = withoutConstructor(TestMainWindow.class);
                main.panel = panel;
                QueleaApp.get().setMainWindow(main);
                QueleaApp.get().setProjectionWindow(new DisplayStage(new BoundingBox(0, 0, 1280, 720), false));

                SongEntryWindow editor = new SongEntryWindow();
                editor.resetNewSong();
                editor.getBasicSongPanel().getTitleField().setText("Test song");
                editor.getBasicSongPanel().getLyricsField().getTextArea().replaceText("Verse 1\nWords");
                SongDisplayable translations = new SongDisplayable("Test song", "");
                translations.addTranslation("French", "Paroles");
                editor.getTranslatePanel().setSong(translations);
                ((CheckBox) field(editor, "addToSchedCBox").get(editor)).setSelected(true);
                // Keep the test isolated from the asynchronous song database write.
                field(editor, "updateDBOnHide").setBoolean(editor, false);
                editor.saveSong();
                return (SongDisplayable) list.added;
            });
            Assertions.assertNotNull(added);
            return added;
        } finally {
            properties.setUseDefaultTranslation(previousEnabled);
            properties.setDefaultTranslationName(previousName);
            onFx(() -> {
                QueleaApp.get().setMainWindow(previousWindow);
                QueleaApp.get().setProjectionWindow(previousProjection);
                return null;
            });
        }
    }

    private static Field field(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static <T> T withoutConstructor(Class<T> type) throws Exception {
        Class<?> factoryType = Class.forName("sun.reflect.ReflectionFactory");
        Object factory = factoryType.getMethod("getReflectionFactory").invoke(null);
        Constructor<?> constructor = (Constructor<?>) factoryType
                .getMethod("newConstructorForSerialization", Class.class, Constructor.class)
                .invoke(factory, type, Object.class.getDeclaredConstructor());
        return type.cast(constructor.newInstance());
    }

    private static final class TestScheduleList extends ScheduleList {
        private Displayable added;
        @Override public void add(Displayable displayable) { added = displayable; }
    }
    private static final class TestSchedulePanel extends SchedulePanel {
        private ScheduleList list;
        @Override public ScheduleList getScheduleList() { return list; }
    }
    private static final class TestMainWindow extends MainWindow {
        private MainPanel panel;
        private TestMainWindow() { super(false, false); }
        @Override public MainPanel getMainPanel() { return panel; }
    }
    private static final class TestMainPanel extends MainPanel {
        private SchedulePanel schedule;
        private PreviewPanel preview;
        @Override public SchedulePanel getSchedulePanel() { return schedule; }
        @Override public PreviewPanel getPreviewPanel() { return preview; }
    }
    private static final class TestPreviewPanel extends PreviewPanel {
        @Override public void refresh() { }
    }
}
