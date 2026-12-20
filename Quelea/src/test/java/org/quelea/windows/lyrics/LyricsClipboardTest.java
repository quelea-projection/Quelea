package org.quelea.windows.lyrics;

import java.util.Set;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.WindowEvent;
import org.fxmisc.richtext.InlineCssTextArea;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.quelea.services.languages.spelling.SpellTextArea;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.quelea.testutil.FxTestSupport.assumeAvailable;
import static org.quelea.testutil.FxTestSupport.onFx;

class LyricsClipboardTest {
    @Test
    void keyboardAndContextMenuPasteLyricsAsPlainText() throws Exception {
        assumeAvailable();
        Set<DataFormat> formats = onFx(() -> Set.copyOf(Clipboard.getSystemClipboard().getContentTypes()));
        Assumptions.assumeTrue(formats.isEmpty() || formats.equals(Set.of(DataFormat.PLAIN_TEXT)),
                "Cannot safely restore the existing clipboard contents");
        String previousText = onFx(() -> Clipboard.getSystemClipboard().getString());
        try {
            onFx(() -> {
                Clipboard clipboard = Clipboard.getSystemClipboard();
                SpellTextArea spellArea = new SpellTextArea();
                new Scene(spellArea, 400, 300);
                InlineCssTextArea area = spellArea.getArea().getTextArea();

                ClipboardContent external = new ClipboardContent();
                external.putString("Verse 1\nHéllo world");
                clipboard.setContent(external);
                pressShortcut(area, KeyCode.V);
                assertEquals("Verse 1\nHéllo world", area.getText());

                area.selectRange(8, area.getLength());
                pressShortcut(area, KeyCode.C);
                assertEquals("Héllo world", clipboard.getString());
                area.moveTo(area.getLength());
                pressShortcut(area, KeyCode.V);
                assertEquals("Verse 1\nHéllo worldHéllo world", area.getText());

                area.selectRange(8, area.getLength());
                pressShortcut(area, KeyCode.V);
                assertEquals("Verse 1\nHéllo world", area.getText());

                area.selectRange(8, area.getLength());
                Event.fireEvent(area.getContextMenu(), new WindowEvent(area.getContextMenu(), WindowEvent.WINDOW_SHOWN));
                assertFalse(area.getContextMenu().getItems().getFirst().isDisable());
                area.getContextMenu().getItems().getFirst().fire();
                assertEquals("Verse 1\nHéllo world", area.getText());

                clipboard.clear();
                Event.fireEvent(area.getContextMenu(), new WindowEvent(area.getContextMenu(), WindowEvent.WINDOW_SHOWN));
                assertTrue(area.getContextMenu().getItems().getFirst().isDisable());
                area.selectAll();
                pressShortcut(area, KeyCode.V);
                assertEquals("Verse 1\nHéllo world", area.getText());
                return null;
            });
        } finally {
            onFx(() -> {
                Clipboard clipboard = Clipboard.getSystemClipboard();
                if (previousText == null) {
                    clipboard.clear();
                } else {
                    ClipboardContent original = new ClipboardContent();
                    original.putString(previousText);
                    clipboard.setContent(original);
                }
                return null;
            });
        }
    }

    private static void pressShortcut(InlineCssTextArea area, KeyCode key) {
        boolean mac = System.getProperty("os.name").startsWith("Mac");
        Event.fireEvent(area, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, !mac, false, mac));
    }
}
