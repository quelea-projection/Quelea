package org.quelea.windows.options.customprefs;

import javafx.beans.property.StringProperty;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;

/** A password editor with an explicit visibility toggle. */
public class RevealablePasswordField extends HBox {
    private final PasswordField masked = new PasswordField();
    private final TextField revealed = new TextField();
    private final ToggleButton toggle = new ToggleButton();

    public RevealablePasswordField() {
        revealed.textProperty().bindBidirectional(masked.textProperty());
        revealed.visibleProperty().bind(toggle.selectedProperty());
        revealed.managedProperty().bind(revealed.visibleProperty());
        masked.visibleProperty().bind(toggle.selectedProperty().not());
        masked.managedProperty().bind(masked.visibleProperty());
        SVGPath eye = new SVGPath();
        eye.setContent("M 1 8 C 4 2 12 2 15 8 C 12 14 4 14 1 8 Z M 8 5 A 3 3 0 1 0 8 11 A 3 3 0 1 0 8 5 Z");
        eye.setFillRule(javafx.scene.shape.FillRule.EVEN_ODD);
        toggle.setGraphic(eye);
        toggle.setAccessibleText("Show password");
        toggle.selectedProperty().addListener((obs, oldValue, selected) -> {
            toggle.setAccessibleText(selected ? "Hide password" : "Show password");
            TextField from = selected ? masked : revealed;
            TextField to = selected ? revealed : masked;
            int anchor = from.getAnchor();
            int caret = from.getCaretPosition();
            to.requestFocus();
            to.selectRange(anchor, caret);
        });
        StackPane fields = new StackPane(masked, revealed);
        HBox.setHgrow(fields, Priority.ALWAYS);
        getChildren().addAll(fields, toggle);
    }

    public StringProperty textProperty() { return masked.textProperty(); }
}
