package org.quelea.server.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.quelea.data.displayable.SongDisplayable;
import org.quelea.services.utils.QueleaProperties;
import org.quelea.testutil.FxTestSupport;

class SongTransposerTest {

    private static final String LYRICS = "Verse 1\nG       C        G\nAmazing grace, how sweet the sound\n\nChorus\nD   G\nGlory";

    @BeforeAll
    static void initializeProperties() throws Exception {
        if (QueleaProperties.get() == null) {
            FxTestSupport.useScratchHome();
        }
    }

    private static SongDisplayable song(String key, String lyrics) {
        return new SongDisplayable.Builder("Song", "Author").key(key).lyrics(lyrics).get();
    }

    @Test
    void keyMoves() {
        assertEquals("A", SongTransposer.transposeKey("G", 2));
        assertEquals("F", SongTransposer.transposeKey("G", -2));
        assertNull(SongTransposer.transposeKey(null, 2));
        assertEquals("", SongTransposer.transposeKey("", 2));
    }

    @Test
    void chordLinesMoveAndTextStays() {
        SongDisplayable transposed = SongTransposer.transposedCopy(song("G", LYRICS), 2);
        String[] lines = transposed.getLyrics(true, true, false).split("\n", -1);
        assertEquals("Verse 1", lines[0]);
        assertTrue(lines[1].strip().startsWith("A"), lines[1]);
        assertTrue(lines[1].contains("D"), lines[1]);
        assertEquals("Amazing grace, how sweet the sound", lines[2]);
        assertEquals("", lines[3], "section breaks stay");
        assertTrue(lines[5].strip().startsWith("E"), lines[5]);
        assertEquals("Glory", lines[6]);
    }

    @Test
    void worksWithoutAKey() {
        SongDisplayable transposed = SongTransposer.transposedCopy(song("", LYRICS), -2);
        assertEquals("", transposed.getKey());
        assertTrue(transposed.getSections()[0].getText(true, true)[0].startsWith("F"));
    }

    @Test
    void roundTripGivesTheSameChords() {
        SongDisplayable up = SongTransposer.transposedCopy(song("G", LYRICS), 2);
        SongDisplayable back = SongTransposer.transposedCopy(up, -2);
        assertEquals(LYRICS, back.getLyrics(true, true, false));
    }

    @Test
    void lyricsWithoutChordsAreUnchanged() {
        String plain = "Verse 1\nAmazing grace\nhow sweet the sound";
        SongDisplayable transposed = SongTransposer.transposedCopy(song("", plain), 3);
        assertEquals(plain, transposed.getLyrics(true, true, false));
    }
}
