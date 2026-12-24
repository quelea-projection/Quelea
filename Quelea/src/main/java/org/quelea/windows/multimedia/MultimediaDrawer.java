package org.quelea.windows.multimedia;

import javafx.scene.Node;
import javafx.scene.image.ImageView;
import org.quelea.data.displayable.Displayable;
import org.quelea.data.displayable.MultimediaDisplayable;
import org.quelea.data.displayable.VideoDisplayable;
import org.quelea.services.utils.QueleaProperties;
import org.quelea.services.utils.Utils;
import org.quelea.windows.main.DisplayCanvas;
import org.quelea.windows.main.DisplayableDrawer;
import org.quelea.windows.video.VidDisplay;

import java.io.File;
import java.net.URI;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * @author tomaszpio@gmail.com, Michael
 */
public class MultimediaDrawer extends DisplayableDrawer {

    private final MultimediaControls controlPanel;
    private final VidDisplay vidDisplay;
    private final Map<DisplayCanvas, Node> videoViews = new IdentityHashMap<>();

    public MultimediaDrawer(MultimediaControls controlPanel) {
        this.controlPanel = controlPanel;
        vidDisplay = new VidDisplay();
    }

    @Override
    public void draw(Displayable displayable) {
        MultimediaDisplayable multimediaDisplayable = (MultimediaDisplayable) displayable;
        URI uri = new File(multimediaDisplayable.getLocation()).toURI();

        if (displayable instanceof VideoDisplayable) {
            Node view = videoViews.computeIfAbsent(getCanvas(), canvas -> vidDisplay.createVideoView());
            getCanvas().getChildren().remove(view);
            getCanvas().getChildren().add(0, view);
        } else {
            ImageView imageView = getCanvas().getNewImageView();
            imageView.imageProperty().bind(vidDisplay.imageProperty());
            imageView.setPreserveRatio(true);
            getCanvas().getChildren().add(0, imageView);
        }

        ImageView background = getCanvas().getNewImageView();
        background.setImage(Utils.getImageFromColour(QueleaProperties.get().getStageBackgroundColor()));
        getCanvas().getChildren().add(0, background);

        if(!Objects.equals(vidDisplay.getUri(), uri)) {
            controlPanel.reset();
            vidDisplay.setURI(uri);
            controlPanel.loadMultimedia(((MultimediaDisplayable) displayable).getLocation());
            controlPanel.setOnPlay(vidDisplay::play);
            controlPanel.setOnPause(vidDisplay::pause);
            controlPanel.setOnStop(vidDisplay::stop);
            controlPanel.setOnSeek(vidDisplay::seek);
            controlPanel.setOnLoopChanged(vidDisplay::setLoop);
            controlPanel.setOnVolumeChanged(vidDisplay::setVolume);

            vidDisplay.setOnPosChanged(controlPanel::setPosition);
            // VidDisplay checks the current player on the FX thread. Reset while that check still holds.
            vidDisplay.setOnFinished(controlPanel::reset);
        }

    }

    public void setPlayVideo() {
        getCanvas().clearNonPermanentChildren();
    }

    @Override
    public void clear() {
    }

    @Override
    public void requestFocus() {
    }
}
