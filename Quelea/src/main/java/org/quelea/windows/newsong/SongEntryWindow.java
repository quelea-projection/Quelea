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
package org.quelea.windows.newsong;

import javafx.animation.PauseTransition;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import javafx.util.Duration;
import org.fxmisc.richtext.InlineCssTextArea;

import org.javafx.dialog.Dialog;
import org.quelea.data.ThemeDTO;
import org.quelea.data.displayable.SongDisplayable;
import org.quelea.data.displayable.TextSection;
import org.quelea.services.languages.LabelGrabber;
import org.quelea.services.utils.QueleaProperties;
import org.quelea.services.utils.Utils;
import org.quelea.windows.lyrics.TranslatePanel;
import org.quelea.windows.main.QueleaApp;

import org.quelea.windows.style.ScreenFit;
import org.quelea.windows.style.StyleManager;
import org.quelea.windows.style.QueleaIcon;
import org.quelea.windows.style.UiEffects;
import javafx.scene.layout.Region;
import javafx.scene.layout.Priority;

/**
 * A new song window that users use for inserting the text content of a new
 * song.
 * <p/>
 *
 * @author Michael
 */
public class SongEntryWindow extends Stage {

    private BasicSongPanel basicSongPanel;
    private DetailedSongPanel detailedSongPanel;
    private ThemePanel themePanel;
    private TranslatePanel translatePanel;
    private boolean updateDBOnHide;
    private boolean shouldSave;
    private boolean cancel;
    private final TabPane tabPane;
    private final Button confirmButton;
    private final Button cancelButton;
    private final CheckBox addToSchedCBox;
    private SongDisplayable song;
    private boolean disableTextAreaListeners;
    /** How long typing / moving the caret must pause before the slide preview updates. */
    private static final double SLIDE_PREVIEW_DELAY_MS = 150;
    private SlidePreviewPane slidePreview;
    private PauseTransition previewDelay;

    /**
     * Create and initialise the new song window.
     */
    public SongEntryWindow() {
        initModality(Modality.APPLICATION_MODAL);
        updateDBOnHide = true;
        Utils.addIconsToStage(this);

        confirmButton = new Button(LabelGrabber.INSTANCE.getLabel("add.song.button"), QueleaIcon.CHECK.create());
        StyleManager.markPrimaryButton(confirmButton);

        BorderPane mainPane = new BorderPane();
        tabPane = new TabPane();
        tabPane.getStyleClass().add("padded-tabs");
        UiEffects.installTabFade(tabPane);

        setupBasicSongPanel();
        Tab basicTab = new Tab(LabelGrabber.INSTANCE.getLabel("basic.information.heading"));
        basicTab.setContent(basicSongPanel);
        basicTab.setClosable(false);
        tabPane.getTabs().add(basicTab);
        // The theme or translations may have changed on the other tabs
        basicTab.setOnSelectionChanged(e -> {
            if (basicTab.isSelected()) {
                updateSlidePreview();
            }
        });

        setupDetailedSongPanel();
        Tab detailedTab = new Tab(LabelGrabber.INSTANCE.getLabel("detailed.info.heading"));
        detailedTab.setContent(detailedSongPanel);
        detailedTab.setClosable(false);
        tabPane.getTabs().add(detailedTab);

        setupTranslatePanel();
        Tab translateTab = new Tab(LabelGrabber.INSTANCE.getLabel("translate.heading"));
        translateTab.setContent(translatePanel);
        translateTab.setClosable(false);
        tabPane.getTabs().add(translateTab);

        basicSongPanel.getLyricsField().getTextArea().textProperty().addListener((observable, oldValue, newValue) -> {
            if (!disableTextAreaListeners) {
                disableTextAreaListeners = true;
                translatePanel.getDefaultLyricsArea().getTextArea().replaceText(newValue);
                disableTextAreaListeners = false;
            }
        });
        translatePanel.getDefaultLyricsArea().getTextArea().textProperty().addListener((observable, oldValue, newValue) -> {
            if (!disableTextAreaListeners) {
                disableTextAreaListeners = true;
                basicSongPanel.getLyricsField().getTextArea().replaceText(newValue);
                disableTextAreaListeners = false;
            }
        });

        setupThemePanel();
        setupSlidePreview();
        Tab themeTab = new Tab(LabelGrabber.INSTANCE.getLabel("theme.heading"));
        themeTab.setContent(themePanel);
        themeTab.setClosable(false);
        tabPane.getTabs().add(themeTab);
        // Translations may have changed on their tab since the last update
        themeTab.setOnSelectionChanged(e -> {
            if (themeTab.isSelected()) {
                themePanel.updateTheme(false);
            }
        });

        mainPane.setCenter(tabPane);

        confirmButton.setOnAction(t -> {
            cancel = false;
            saveSong();
        });
        cancelButton = new Button(LabelGrabber.INSTANCE.getLabel("cancel.button"), QueleaIcon.CLOSE.create());
        cancelButton.setOnAction(t -> {
            checkSave();
        });
        addToSchedCBox = new CheckBox(LabelGrabber.INSTANCE.getLabel("add.to.schedule.text"));
        // Footer: "add to schedule" on the left, the buttons on the right
        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);
        HBox bottomPanel = new HBox(8, addToSchedCBox, footerSpacer, confirmButton, cancelButton);
        bottomPanel.setAlignment(Pos.CENTER_LEFT);
        bottomPanel.getStyleClass().add("dialog-button-bar");
        mainPane.setBottom(bottomPanel);

        setOnShowing(t -> {
            cancel = true;
        });
        setOnCloseRequest(t -> {
            checkSave();
        });

        Scene scene = new Scene(mainPane);
        StyleManager.apply(scene);
        setScene(scene);
        // Small screens: keep the window (and its buttons) inside the screen
        ScreenFit.keepInsideScreen(this);
    }

    /**
     * Determine if the entry window was cancelled.
     * <p>
     *
     * @return true if it was cancelled, false otherwise.
     */
    public boolean wasCancelled() {
        return cancel;
    }

    private boolean isChangeMade() {
        return basicSongPanel.hashChanged() || detailedSongPanel.hashChanged() || themePanel.hashChanged();
    }

    private void resetChange() {
        basicSongPanel.resetSaveHash();
        detailedSongPanel.resetSaveHash();
        themePanel.resetSaveHash();
    }

    private void checkSave() {
        if (shouldSave && isChangeMade() && attributesOk()) {
            Dialog.buildConfirmation(LabelGrabber.INSTANCE.getLabel("confirm.entry.exit.title"),
                    LabelGrabber.INSTANCE.getLabel("confirm.entry.exit.text"), SongEntryWindow.this)
                    .addLabelledButton(LabelGrabber.INSTANCE.getLabel("save.text"), new EventHandler<ActionEvent>() {
                        @Override
                        public void handle(ActionEvent t) {
                            saveSong();
                        }
                    }).addLabelledButton(LabelGrabber.INSTANCE.getLabel("dont.save.text"), null)
                    .build().showAndWait();
        }
        hide();
    }

    public void saveSong() {
        resetChange();
        hide();
        SongDisplayable localSong = getSong();
        boolean quickInsert = song != null && song.isQuickInsert();
        if (shouldSave) {
            if (updateDBOnHide && !quickInsert) {
                Utils.updateSongInBackground(localSong, true, false);
            }
            if (addToSchedCBox.isSelected()) {
                if (QueleaProperties.get().getUseDefaultTranslation()) {
                    String defaultTranslation = QueleaProperties.get().getDefaultTranslationName();
                    if (defaultTranslation != null && !defaultTranslation.trim().isEmpty()) {
                        localSong.setCurrentTranslationLyrics(defaultTranslation);
                    }
                }
                QueleaApp.get().getMainWindow().getMainPanel().getSchedulePanel().getScheduleList().add(localSong);
            }
            QueleaApp.get().getMainWindow().getMainPanel().getPreviewPanel().refresh();
//            QueleaApp.get().getMainWindow().getMainPanel().getLivePanel().refresh(); //Don't do this - restarts live video unnecessarily
        }
    }

    /**
     * Called by the constructor to initialise the theme panel.
     */
    private void setupThemePanel() {
        themePanel = new ThemePanel(basicSongPanel.getLyricsField().getTextArea(), confirmButton, true);
        themePanel.setPreviewSource(this::getPreviewSong);
    }

    /**
     * Called by the constructor to set up the slide preview beside the lyrics.
     * It shows the slide the caret is in, as it will look live.
     */
    private void setupSlidePreview() {
        slidePreview = new SlidePreviewPane();
        basicSongPanel.setSlidePreview(slidePreview);
        previewDelay = new PauseTransition(Duration.millis(SLIDE_PREVIEW_DELAY_MS));
        previewDelay.setOnFinished(e -> updateSlidePreview());
        InlineCssTextArea lyrics = basicSongPanel.getLyricsField().getTextArea();
        lyrics.textProperty().addListener((ov, oldText, newText) -> previewDelay.playFromStart());
        lyrics.caretPositionProperty().addListener((ov, oldPos, newPos) -> previewDelay.playFromStart());
        basicSongPanel.getTitleField().textProperty().addListener((ov, oldText, newText) -> previewDelay.playFromStart());
        basicSongPanel.getAuthorField().textProperty().addListener((ov, oldText, newText) -> previewDelay.playFromStart());
    }

    /**
     * Show the slide the caret is in, drawn with the theme and translation
     * the song will be shown with.
     */
    private void updateSlidePreview() {
        if (slidePreview == null || !basicSongPanel.isSlidePreviewShown()) {
            return;
        }
        InlineCssTextArea lyrics = basicSongPanel.getLyricsField().getTextArea();
        int index = SlidePreviewPane.sectionAt(lyrics.getText(), lyrics.getCaretPosition());
        slidePreview.show(getPreviewSong(), themePanel.getTheme(), index);
    }

    /**
     * Called by the constructor to initialise the detailed song panel.
     */
    private void setupDetailedSongPanel() {
        detailedSongPanel = new DetailedSongPanel();
    }

    /**
     * Called by the constructor to initialise the basic song panel.
     */
    private void setupBasicSongPanel() {
        basicSongPanel = new BasicSongPanel();
        basicSongPanel.getLyricsField().getTextArea().textProperty().addListener(new ChangeListener<String>() {
            @Override
            public void changed(ObservableValue<? extends String> ov, String t, String t1) {
                checkConfirmButton();
            }
        });

        basicSongPanel.getTitleField().textProperty().addListener(new ChangeListener<String>() {
            @Override
            public void changed(ObservableValue<? extends String> ov, String t, String t1) {
                checkConfirmButton();
            }
        });
    }

    private void setupTranslatePanel() {
        translatePanel = new TranslatePanel();
    }

    /**
     * Get the panel where the user enters the basic song information.
     * <p/>
     *
     * @return the basic song panel.
     */
    public BasicSongPanel getBasicSongPanel() {
        return basicSongPanel;
    }

    /**
     * Get the translation panel.
     *
     * @return the translation panel.
     */
    public TranslatePanel getTranslatePanel() {
        return translatePanel;
    }

    /**
     * Get the panel where the user enters the more detailed song information.
     * <p/>
     *
     * @return the detailed song panel.
     */
    public DetailedSongPanel getDetailedSongPanel() {
        return detailedSongPanel;
    }

    /**
     * Get the theme currently displayed on this window.
     * <p/>
     *
     * @return the current theme.
     */
    public ThemeDTO getTheme() {
        return themePanel.getTheme();
    }

    /**
     * Set this window up ready to enter a new song.
     */
    public void resetNewSong() {
        setTitle(LabelGrabber.INSTANCE.getLabel("new.song.title"));
        shouldSave = true;
        song = null;
        confirmButton.setText(LabelGrabber.INSTANCE.getLabel("new.song.button"));
        basicSongPanel.resetNewSong();
        detailedSongPanel.resetNewSong();
        translatePanel.clearSong();
        themePanel.setTheme(ThemeDTO.DEFAULT_THEME);
        tabPane.getSelectionModel().select(0);
        addToSchedCBox.setSelected(false);
        addToSchedCBox.setDisable(false);
        updateDBOnHide = true;
        confirmButton.setDisable(true);
        resetChange();
    }

    /**
     * Set this window up ready to enter a new song.
     */
    public void resetQuickInsert() {
        setTitle(LabelGrabber.INSTANCE.getLabel("quick.insert.text"));
        shouldSave = false;
        song = null;
        confirmButton.setText(LabelGrabber.INSTANCE.getLabel("library.add.to.schedule.text"));
        confirmButton.setDisable(true);
        basicSongPanel.resetNewSong();
        detailedSongPanel.resetNewSong();
        themePanel.setTheme(ThemeDTO.DEFAULT_THEME);
        tabPane.getSelectionModel().select(0);
        addToSchedCBox.setSelected(false);
        addToSchedCBox.setDisable(true);
        updateDBOnHide = false;
        resetChange();
    }

    /**
     * Set this window up ready to edit an existing song.
     * <p/>
     *
     * @param song the song to edit.
     */
    public void resetEditSong(SongDisplayable song) {
        setTitle(LabelGrabber.INSTANCE.getLabel("edit.song.title"));
        this.song = song;
        shouldSave = true;
        confirmButton.setText(LabelGrabber.INSTANCE.getLabel("edit.song.button"));
        confirmButton.setDisable(false);
        basicSongPanel.resetEditSong(song);
        detailedSongPanel.resetEditSong(song);
        translatePanel.setSong(song);
        if (song.getSections().length > 0) {
            themePanel.setTheme(song.getSections()[0].getTheme());
        }
        tabPane.getSelectionModel().select(0);
        addToSchedCBox.setSelected(false);
        if (QueleaApp.get().getMainWindow().getMainPanel().getSchedulePanel().getScheduleList().itemsProperty().get().contains(song)) {
            addToSchedCBox.setDisable(true);
        } else {
            addToSchedCBox.setDisable(false);
        }
        updateDBOnHide = true;
        resetChange();
    }

    /**
     * A copy of the song as it stands in the editor, for the theme preview.
     * It shows the translation that is shown with the song live, if any.
     *
     * @return a new song with the editor's lyrics and translations.
     */
    private SongDisplayable getPreviewSong() {
        SongDisplayable preview = new SongDisplayable(getBasicSongPanel().getTitleField().getText(),
                getBasicSongPanel().getAuthorField().getText());
        preview.setLyrics(getBasicSongPanel().getLyricsField().getTextArea().getText());
        if (translatePanel != null) {
            preview.setTranslations(translatePanel.getTranslations());
        }
        if (song != null) {
            preview.setCurrentTranslationLyrics(song.getCurrentTranslationName());
        }
        return preview;
    }

    /**
     * Get the song that's been edited or created by the window.
     * <p/>
     *
     * @return the song.
     */
    public SongDisplayable getSong() {
        if (song == null) {
            song = new SongDisplayable(getBasicSongPanel().getTitleField().getText(), getBasicSongPanel().getAuthorField().getText());
        }
        song.setSequence(getBasicSongPanel().getSequenceField().getText().toUpperCase());
        song.setLyrics(getBasicSongPanel().getLyricsField().getTextArea().getText());
        song.setTitle(getBasicSongPanel().getTitleField().getText());
        song.setAuthor(getBasicSongPanel().getAuthorField().getText());
        song.setTranslations(getTranslatePanel().getTranslations());
        song.setCcli(getDetailedSongPanel().getCcliField().getText());
        song.setCopyright(getDetailedSongPanel().getCopyrightField().getText());
        song.setPublisher(getDetailedSongPanel().getPublisherField().getText());
        song.setYear(getDetailedSongPanel().getYearField().getText());
        song.setKey(getDetailedSongPanel().getKeyField().getText());
        song.setCapo(getDetailedSongPanel().getCapoField().getText());
        song.setInfo(getDetailedSongPanel().getInfoField().getText());
        for (TextSection section : song.getSections()) {
            section.setTheme(themePanel.getTheme());
        }
        song.setTheme(themePanel.getTheme());
        return song;
    }

    /**
     * Check whether the confirm button should be enabled or disabled and set it
     * accordingly.
     */
    private void checkConfirmButton() {
        confirmButton.setDisable(!attributesOk());
    }

    /**
     * Determine if this song entry window contains a song that could be saved.
     * <p/>
     *
     * @return true if the song is viable (has a title and lyrics), false
     * otherwise.
     */
    private boolean attributesOk() {
        return !getBasicSongPanel().getTitleField().getText().trim().isEmpty(); //Allow empty lyrics for now
//        return !(getBasicSongPanel().getLyricsField().getText().trim().isEmpty()
//                || getBasicSongPanel().getTitleField().getText().trim().isEmpty());
    }
}
