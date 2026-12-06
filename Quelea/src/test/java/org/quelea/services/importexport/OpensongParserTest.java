package org.quelea.services.importexport;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quelea.data.displayable.SongDisplayable;
import org.quelea.services.utils.QueleaProperties;

@DisplayName("OpenSong import")
public class OpensongParserTest {
    @TempDir Path directory;

    @BeforeAll
    public static void initializeProperties() throws Exception {
        if (QueleaProperties.get() == null) {
            QueleaProperties.init(Files.createTempDirectory("quelea-opensong-test").toString());
        }
    }

    @Test
    public void importsMetadataAndSectionLabelsFromZip() throws Exception {
        Path zip = directory.resolve("songs.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            entry(out, "song.xml", "<song><title>Grace &amp; peace</title><author>Jane</author>"
                    + "<copyright>2020</copyright><key>G</key><ccli>123</ccli><capo>2</capo>"
                    + "<lyrics>[V1]\nAmazing grace\n[C]\nSing with joy</lyrics></song>");
            entry(out, "untitled.xml", "<song><lyrics>no title</lyrics></song>");
        }
        List<SongDisplayable> songs = new OpensongParser().getSongs(zip.toFile(), null);
        Assertions.assertEquals(1, songs.size());
        SongDisplayable song = songs.get(0);
        Assertions.assertEquals("Grace & peace", song.getTitle());
        Assertions.assertEquals("Jane", song.getAuthor());
        Assertions.assertEquals("2020", song.getCopyright());
        Assertions.assertEquals("G", song.getKey());
        Assertions.assertEquals("123", song.getCcli());
        Assertions.assertEquals("2", song.getCapo());
        Assertions.assertTrue(song.getLyrics(false, false, false).contains("Amazing grace"));
        Assertions.assertTrue(song.getLyrics(false, false, false).contains("Sing with joy"));
    }

    @Test
    public void keepsAdjacentVerseAndChorusAsSeparateSections() throws Exception {
        Path zip = directory.resolve("sections.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            entry(out, "song.xml", "<song><title>Test</title><lyrics>[V1]\nAmazing grace\n[C]\nSing with joy</lyrics></song>");
        }
        SongDisplayable song = new OpensongParser().getSongs(zip.toFile(), null).get(0);
        Assertions.assertEquals("Verse 1\nAmazing grace\n\nChorus\nSing with joy", song.getLyrics(false, false, false));
    }

    @Test
    public void groupsInterleavedNumberedLinesIntoSeparateVerses() throws Exception {
        Path zip = directory.resolve("numbered.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            entry(out, "song.xml", "<song><title>Test</title><lyrics>[V]\n"
                    + "1First verse first line\n2Second verse first line\n\n"
                    + "1First verse second line\n2Second verse second line\n"
                    + "[C]\n Chorus words</lyrics></song>");
        }
        SongDisplayable song = new OpensongParser().getSongs(zip.toFile(), null).get(0);
        Assertions.assertEquals("Verse 1\nFirst verse first line\nFirst verse second line\n\n"
                        + "Verse 2\nSecond verse first line\nSecond verse second line\n\nChorus\nChorus words",
                song.getLyrics(false, false, false));
    }

    @Test
    public void groupsNumberedChorusesAndPreservesSharedChordsAndIndentedNumbers() throws Exception {
        Path zip = directory.resolve("mixed-formats.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            entry(out, "song.xml", "<song><title>Test</title><lyrics>[V1]\n 10,000 reasons\n"
                    + "[c]\n.C G\n1First chorus\n2Second chorus\n"
                    + ".F G\n1First ending\n2Second ending\n"
                    + "[V2]\n Last verse</lyrics></song>");
        }
        SongDisplayable song = new OpensongParser().getSongs(zip.toFile(), null).get(0);
        Assertions.assertEquals("Verse 1\n10,000 reasons\n\nChorus 1\nFirst chorus\nFirst ending\n\n"
                        + "Chorus 2\nSecond chorus\nSecond ending\n\nVerse 2\nLast verse",
                song.getLyrics(false, false, false));
        Assertions.assertEquals("Verse 1\n10,000 reasons\n\nChorus 1\nC G\nFirst chorus\nF G\nFirst ending\n\n"
                        + "Chorus 2\nC G\nSecond chorus\nF G\nSecond ending\n\nVerse 2\nLast verse",
                song.getLyrics(true, false, false));
    }

    @Test
    public void groupsNumberedLinesWithoutAHeadingAsVerses() throws Exception {
        Path zip = directory.resolve("no-heading.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            entry(out, "song.xml", "<song><title>Test</title><lyrics>1First verse\n2Second verse</lyrics></song>");
        }
        SongDisplayable song = new OpensongParser().getSongs(zip.toFile(), null).get(0);
        Assertions.assertEquals("Verse 1\nFirst verse\n\nVerse 2\nSecond verse", song.getLyrics(false, false, false));
    }

    @Test
    public void groupsNumberedPreChoruses() throws Exception {
        Path zip = directory.resolve("pre-choruses.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            entry(out, "song.xml", "<song><title>Test</title><lyrics>[P]\n1First lead-in\n2Second lead-in</lyrics></song>");
        }
        SongDisplayable song = new OpensongParser().getSongs(zip.toFile(), null).get(0);
        Assertions.assertEquals("Pre-Chorus 1\nFirst lead-in\n\nPre-Chorus 2\nSecond lead-in",
                song.getLyrics(false, false, false));
    }

    @Test
    public void badEntryDoesNotStopOtherSongsBeingImported() throws Exception {
        Path zip = directory.resolve("mixed.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            entry(out, "broken.xml", "<song>");
            entry(out, "good.xml", "<song><title>Good</title><lyrics>Words</lyrics></song>");
        }
        List<SongDisplayable> songs = new OpensongParser().getSongs(zip.toFile(), null);
        Assertions.assertEquals(1, songs.size());
        Assertions.assertEquals("Good", songs.get(0).getTitle());
    }

    @Test
    public void rejectsExternalXmlEntitiesInImportedSongs() throws Exception {
        Path secret = Files.writeString(directory.resolve("local-data.txt"), "SENTINEL-PRIVATE-DATA");
        String xml = "<!DOCTYPE song [<!ENTITY data SYSTEM \"" + secret.toUri().toASCIIString() + "\">]>"
                + "<song><title>&data;</title><lyrics>Words</lyrics></song>";
        Path zip = directory.resolve("untrusted.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            entry(out, "song.xml", xml);
            entry(out, "good.xml", "<song><title>Good</title><lyrics>Grace &amp; peace</lyrics></song>");
        }
        List<SongDisplayable> songs = new OpensongParser().getSongs(zip.toFile(), null);
        Assertions.assertEquals(1, songs.size());
        Assertions.assertEquals("Good", songs.get(0).getTitle());
        Assertions.assertEquals("Grace & peace", songs.get(0).getLyrics(false, false, false));
    }

    private void entry(ZipOutputStream out, String name, String text) throws Exception {
        out.putNextEntry(new ZipEntry(name));
        out.write(text.getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
    }
}
