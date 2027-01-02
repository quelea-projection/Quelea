package org.quelea.server.v2;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Test;

class PublicLiveTest {
    @Test
    void snapshotOwnsItsNestedCollections() {
        var lines = new ArrayList<>(List.of("Line"));
        var chords = new ArrayList<>(List.of(new ChordSheet.ChordedLine("Line", List.of(new ChordSheet.ChordAt(0, "C")))));
        var translated = new ArrayList<>(List.of("Rad"));
        var translations = new HashMap<String, List<String>>();
        translations.put("Swedish", translated);
        var verses = new ArrayList<>(List.of(new PublicLive.VerseRef(3, 16)));
        PublicLive.BibleSlide bible = new PublicLive.BibleSlide("Bible", "John 3:16", 43, verses);
        PublicLive snapshot = new PublicLive("Title", "song", 0, lines, chords, translations, "", bible,
                false, false, false);
        lines.clear();
        chords.clear();
        translated.clear();
        translations.clear();
        verses.clear();
        assertEquals(List.of("Line"), snapshot.lines());
        assertEquals("C", snapshot.chorded().get(0).chords().get(0).chord());
        assertEquals(List.of("Rad"), snapshot.translations().get("Swedish"));
        assertEquals(List.of(new PublicLive.VerseRef(3, 16)), snapshot.bible().verses());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.translations().get("Swedish").clear());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.chorded().clear());
    }
}
