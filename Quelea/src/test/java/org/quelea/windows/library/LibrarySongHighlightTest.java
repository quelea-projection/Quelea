package org.quelea.windows.library;

import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.quelea.windows.style.StyleManager;

import static org.quelea.testutil.FxTestSupport.assumeAvailable;
import static org.quelea.testutil.FxTestSupport.onFx;

class LibrarySongHighlightTest {
    @Test
    void highlightsChineseTitleMatch() throws Exception {
        assumeAvailable();
        onFx(() -> {
            HBox title = LibrarySongList.titleGraphic("奇異恩典", "異恩");
            Scene scene = new Scene(new StackPane(title));
            StyleManager.apply(scene);
            scene.getRoot().applyCss();
            Assertions.assertEquals(3, title.getChildren().size());
            Text match = (Text) title.getChildren().get(1);
            Assertions.assertEquals("異恩", match.getText());
            Assertions.assertTrue(match.getStyleClass().contains("search-match"));
            Assertions.assertTrue(match.getFont().getStyle().toLowerCase().contains("bold"), match.getFont().toString());
            return null;
        });
    }
}
