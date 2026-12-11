package org.quelea.windows.options.customprefs;

import com.dlsc.formsfx.model.structure.StringField;
import com.dlsc.preferencesfx.formsfx.view.controls.SimpleControl;
import javafx.scene.layout.StackPane;

/** PreferencesFX renderer for a revealable password. */
public class PasswordPreference extends SimpleControl<StringField, StackPane> {
    private RevealablePasswordField editor;

    @Override public void initializeParts() {
        super.initializeParts();
        node = new StackPane();
        node.getStyleClass().add("simple-text-control");
        editor = new RevealablePasswordField();
        node.getChildren().add(editor);
    }

    @Override public void layoutParts() { }

    @Override public void setupBindings() {
        super.setupBindings();
        editor.textProperty().bindBidirectional(field.userInputProperty());
        editor.disableProperty().bind(field.editableProperty().not());
    }
}
