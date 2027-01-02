package org.quelea.windows.options.customprefs;

import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import org.quelea.testutil.FxTestSupport;
import static org.junit.jupiter.api.Assertions.*;

class RevealablePasswordFieldTest {
    @Test void togglingPreservesEditsAndStartsMasked() throws Exception {
        FxTestSupport.assumeAvailable();
        FxTestSupport.onFx(() -> {
            var control = new RevealablePasswordField();
            var fields = (StackPane) control.getChildren().get(0);
            var masked = (PasswordField) fields.getChildren().get(0);
            var revealed = (TextField) fields.getChildren().get(1);
            var toggle = (ToggleButton) control.getChildren().get(1);
            control.textProperty().set("secret");
            assertTrue(masked.isVisible());
            assertFalse(revealed.isVisible());
            toggle.fire();
            assertTrue(revealed.isVisible());
            assertFalse(masked.isVisible());
            assertEquals("secret", revealed.getText());
            revealed.setText("changed");
            toggle.fire();
            assertTrue(masked.isVisible());
            assertEquals("changed", control.textProperty().get());
            return null;
        });
    }
}
