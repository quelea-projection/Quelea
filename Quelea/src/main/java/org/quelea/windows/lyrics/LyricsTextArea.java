/*
 * This file is part of Quelea, free projection software for churches.
 *
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.quelea.windows.lyrics;

import javafx.application.Platform;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.Clipboard;
import javafx.scene.input.DataFormat;
import javafx.scene.layout.StackPane;
import javafx.stage.WindowEvent;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.InlineCssTextArea;
import org.fxmisc.undo.UndoManagerFactory;
import org.quelea.services.languages.LabelGrabber;
import org.quelea.services.utils.LineTypeChecker;
import org.quelea.services.utils.LineTypeChecker.Type;
import org.quelea.services.utils.QueleaProperties;

/**
 * @author Michael
 */
public class LyricsTextArea extends StackPane {

    // The colours are looked up from the active theme (-q-lyrics-* in theme-*.css).
    private static final String TITLE_STYLE = "-fx-fill: -q-lyrics-title; -fx-font-weight: bold;";
    private static final String CHORDS_STYLE = "-fx-fill: -q-lyrics-chords; -fx-font-style: italic;";
    private static final String ERROR_STYLE = "-fx-fill: -q-lyrics-error; -fx-font-weight: bold;";

    private InlineCssTextArea textArea;

    public LyricsTextArea() {
        textArea = new InlineCssTextArea() {
            @Override
            public void paste() {
                // RichTextFX expects its custom clipboard data to be a byte[],
                // but current JavaFX can return a ByteBuffer instead. Lyrics
                // are styled by Quelea, so paste the plain text in either case.
                String text = Clipboard.getSystemClipboard().getString();
                if (text != null) {
                    replaceSelection(text);
                }
            }
        };
        ContextMenu contextMenu = new ContextMenu();
        Clipboard systemClipboard = Clipboard.getSystemClipboard();
        MenuItem paste = new MenuItem(LabelGrabber.INSTANCE.getLabel("paste.label"));
        contextMenu.addEventHandler(WindowEvent.WINDOW_SHOWN, e -> {
            paste.setDisable(!systemClipboard.hasContent(DataFormat.PLAIN_TEXT));
        });

        paste.setOnAction(e -> textArea.paste());

        contextMenu.getItems().add(paste);
        textArea.setContextMenu(contextMenu);
        textArea.textProperty().addListener((ObservableValue<? extends String> observable, String oldValue, String newValue) -> {
            Platform.runLater(this::refreshStyle);
        });

        // Font: see .lyrics-editor in base.css
        textArea.setUndoManager(UndoManagerFactory.zeroHistorySingleChangeUM(textArea.richChanges()));
        getChildren().add(new VirtualizedScrollPane<>(textArea));
        textArea.getStyleClass().addAll("text-area", "lyrics-editor");
    }

    public InlineCssTextArea getTextArea() {
        return textArea;
    }

    public void refreshStyle() {
        setStyles(textArea.getText());
    }

    private String[] oldLines;

    private void setStyles(String text) {
        String[] lines = text.split("\n");
        int charPos = 0;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String oldLine = null;
            if (oldLines != null && i < oldLines.length) {
                oldLine = oldLines[i];
            }
            if (new LineTypeChecker(line).getLineType() == Type.TITLE) {
                textArea.clearStyle(charPos, charPos + line.length());
                textArea.setStyle(charPos, charPos + line.length(), TITLE_STYLE);
            } else if (new LineTypeChecker(line).getLineType() == Type.CHORDS) {
                textArea.clearStyle(charPos, charPos + line.length());
                textArea.setStyle(charPos, charPos + line.length(), CHORDS_STYLE);
            } else if (new LineTypeChecker(line).getLineType() == Type.NONBREAK) {
                textArea.clearStyle(charPos, charPos + line.length());
                textArea.setStyle(charPos, charPos + line.length(), ERROR_STYLE);
            } else if (new LineTypeChecker(line).getLineType() != new LineTypeChecker(oldLine).getLineType()) {
                textArea.clearStyle(charPos, charPos + line.length());
                textArea.setStyle(charPos, charPos + line.length(), "");
            }
            charPos += line.length() + 1;
        }
        oldLines = lines;
    }

}
