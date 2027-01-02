package org.quelea.data.displayable;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

public class IndexedDisplayable implements Serializable {

    private final Displayable displayable;
    private final UUID occurrenceId;
    private int index;

    public IndexedDisplayable(Displayable displayable, int index) {
        this(displayable, index, UUID.randomUUID());
    }

    private IndexedDisplayable(Displayable displayable, int index, UUID occurrenceId) {
        this.displayable = displayable;
        this.index = index;
        this.occurrenceId = occurrenceId;
    }

    /** Identifies this schedule occurrence independently of its contents and position. */
    public UUID occurrenceId() {
        return occurrenceId;
    }

    /** Replace the contents of the same occurrence. */
    public IndexedDisplayable withDisplayable(Displayable replacement, int newIndex) {
        return new IndexedDisplayable(replacement, newIndex, occurrenceId);
    }

    public Displayable displayable() {
        return displayable;
    }

    public int index() {
        return index;
    }

    public void setIndex(int index) {
        this.index = index;
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;
        IndexedDisplayable that = (IndexedDisplayable) o;
        return index == that.index && Objects.equals(displayable, that.displayable);
    }

    @Override
    public int hashCode() {
        return Objects.hash(displayable, index);
    }
}
