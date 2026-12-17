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
package org.quelea.windows.main;

import javafx.application.Platform;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import org.quelea.data.displayable.Displayable;
import org.quelea.data.displayable.WebDisplayable;
import org.quelea.services.languages.LabelGrabber;
import org.quelea.services.utils.QueleaProperties;

import org.quelea.windows.style.QueleaIcon;
/**
 * The panel displaying the preview lyrics selection - this is viewed before
 * displaying the actual lyrics on the projector.
 */
public class PreviewPanel extends LivePreviewPanel {

    private final Button liveButton;
    private final List<Runnable> previewListeners = new CopyOnWriteArrayList<>();

    public void addPreviewListener(Runnable listener) {
        previewListeners.add(listener);
    }

    private void notifyPreviewListeners() {
        previewListeners.forEach(Runnable::run);
    }

    /**
     * Create a new preview lyrics panel.
     */
    public PreviewPanel() {
        ToolBar header = new ToolBar();
        Label headerLabel = new Label(LabelGrabber.INSTANCE.getLabel("preview.heading"));
        headerLabel.getStyleClass().add("panel-header-label");
        header.getItems().add(headerLabel);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        header.getItems().add(spacer);
        liveButton = new Button(LabelGrabber.INSTANCE.getLabel("go.live.text"), QueleaIcon.GO_LIVE.create());
        liveButton.getStyleClass().add("go-live-button");
        liveButton.setTooltip(new Tooltip(LabelGrabber.INSTANCE.getLabel("go.live.text") + " ("
                + LabelGrabber.INSTANCE.getLabel("space.key") + ")"));
        liveButton.setOnAction(t -> {
            LivePanel live = QueleaApp.get().getMainWindow().getMainPanel().getLivePanel();
            int index = ((ContainedPanel) getCurrentPane()).getCurrentIndex();
            if (getScheduleItem() == null) {
                live.setDisplayable(getDisplayable(), index);
            } else {
                live.setScheduleItem(getScheduleItem(), index);
            }
            QueleaApp.get().getMainWindow().getMainPanel().getLivePanel().getCurrentPane().requestFocus();
            ListView<?> list = QueleaApp.get().getMainWindow().getMainPanel().getSchedulePanel()
                    .getScheduleList().getListView();
            if (list.getSelectionModel().getSelectedIndex() < list.getItems().size() - 1
                    && QueleaProperties.get().getAdvanceOnLive()) {
                list.getSelectionModel().clearAndSelect(list.getSelectionModel().getSelectedIndex() + 1);
            }
        });
        header.getItems().add(liveButton);
        liveButton.setDisable(true);
        setTop(header);
        setOnKeyTyped(t -> {
            if (t.getCharacter().equals(" ")) {
                goLive();
            }
        });
        setOnKeyPressed(t -> {
            if (t.getCode() == KeyCode.RIGHT) {
                QueleaApp.get().getMainWindow().getMainPanel().getLivePanel().requestFocus();
            } else if (t.getCode() == KeyCode.LEFT) {
                QueleaApp.get().getMainWindow().getMainPanel().getSchedulePanel().requestFocus();
            }
        });
    }

    /**
     * Transfer the current preview to live.
     */
    public void goLive() {
        liveButton.fire();
    }

    /**
     * Set the given displayable to be shown on the panel.
     * <p/>
     *
     * @param d     the displayable to show.
     * @param index an index that may be used or ignored depending on the
     *              displayable.
     */
    @Override
    public void setDisplayable(Displayable d, int index) {
        super.setDisplayable(d, index);
        liveButton.setDisable(false);
        if (d instanceof WebDisplayable) {
            final WebDisplayable webDisplayable = (WebDisplayable) d;
            Platform.runLater(() -> {
                if (!webDisplayable
                        .equals(QueleaApp.get().getMainWindow().getMainPanel().getLivePanel().getDisplayable())) {
                    getWebPanel().addWebView(webDisplayable);
                    getWebPanel().blockButtons(false);
                } else {
                    getWebPanel().removeWebView();
                    getWebPanel().blockButtons(true);
                }
            });
        }
        notifyPreviewListeners();
    }

    /**
     * Clear the preview panel.
     */
    @Override
    public void removeDisplayable() {
        super.removeDisplayable();
        liveButton.setDisable(true);
        notifyPreviewListeners();
    }
}
