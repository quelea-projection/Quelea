package org.quelea.utils;

import org.quelea.data.displayable.IndexedDisplayable;
import org.quelea.data.displayable.SongDisplayable;

import java.io.Serializable;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Utility class to wrap a song displayable list to avoid generic type warnings on drag/drop operations.
 */
public class SongDisplayableList implements Serializable {

    // JavaFX no longer deserializes arbitrary objects from the native dragboard.
    // Keep the payload in-process and put only an unpredictable token on it.
    private static String dragToken;
    private static SongDisplayableList draggedSongs;

    private final List<IndexedDisplayable> songDisplayables;

    public SongDisplayableList(List<IndexedDisplayable> songDisplayables) {
        this.songDisplayables = new ArrayList<>(songDisplayables);
    }

    public SongDisplayableList(IndexedDisplayable songDisplayable) {
        this(List.of(songDisplayable));
    }

    public List<IndexedDisplayable> getSongDisplayables() {
        return songDisplayables;
    }

    public String startDrag() {
        dragToken = UUID.randomUUID().toString();
        draggedSongs = this;
        return dragToken;
    }

    /** Copy library songs just as a native serialized drag used to do. */
    public SongDisplayableList copy() {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
                output.writeObject(this);
            }
            try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (SongDisplayableList) input.readObject();
            }
        } catch (IOException | ClassNotFoundException ex) {
            throw new IllegalStateException("Could not copy songs for dragging", ex);
        }
    }

    public static SongDisplayableList fromDragContent(Object content) {
        if (content instanceof String token && token.equals(dragToken)) {
            return draggedSongs;
        }
        return null;
    }

    public static void endDrag() {
        dragToken = null;
        draggedSongs = null;
    }
}
