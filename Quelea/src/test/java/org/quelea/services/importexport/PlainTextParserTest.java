package org.quelea.services.importexport;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.quelea.data.displayable.SongDisplayable;
import org.quelea.services.utils.QueleaProperties;
import org.quelea.services.utils.Utils;
import org.quelea.windows.main.StatusPanel;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Automated tests for {@link PlainTextParser}.
 * <p>
 * Scope: file import and filtering, page breaks, title rules, metadata extraction,
 * section separation and chord positioning. Chord <em>recognition</em> (which bracketed text
 * counts as a chord) belongs to the LineTypeChecker tests, not here.
 */
@ExtendWith(MockitoExtension.class)
class PlainTextParserTest {

    @TempDir
    Path tempDir;

    // Only a collaborator placeholder: the parser's signature requires it but never uses it.
    @Mock
    private StatusPanel statusPanel;

    private PlainTextParser parser;

    @BeforeAll
    static void setUpGlobalEnvironment(@TempDir Path propertiesDir) {
        QueleaProperties.init(propertiesDir.toString());
    }

    @BeforeEach
    void setUp() {
        parser = new PlainTextParser();
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private File writeFile(String fileName, String content) throws IOException {
        Path path = tempDir.resolve(fileName);
        Files.writeString(path, content);
        return path.toFile();
    }

    private SongDisplayable parseSingleSong(String fileName, String content) throws IOException {
        List<SongDisplayable> songs = parser.getSongs(writeFile(fileName, content), statusPanel);
        assertThat(songs).hasSize(1);
        return songs.get(0);
    }

    private static String plainLyrics(SongDisplayable song) {
        return song.getLyrics(false, false, false);
    }

    private static String chordLyrics(SongDisplayable song) {
        return song.getLyrics(true, false, false);
    }

    // =========================================================================
    // File import & extension filtering
    // =========================================================================

    @Test
    @DisplayName("Imports a single .txt file, deriving the title from its filename")
    void should_ImportSingleTxtFile_When_ValidTxtFileProvided() throws IOException {
        SongDisplayable song = parseSingleSong("Amazing Grace.txt",
                "Amazing grace, how sweet the sound\nThat saved a wretch like me");

        assertThat(song.getTitle()).isEqualTo("Amazing Grace");
        assertThat(plainLyrics(song))
                .contains("Amazing grace, how sweet the sound")
                .contains("That saved a wretch like me");
    }

    @Test
    @DisplayName("Imports every .txt file in a directory and ignores other extensions")
    void should_ImportOnlyTxtFiles_When_DirectoryProvided() throws IOException {
        writeFile("Song One.txt", "Lyrics for the first song");
        writeFile("Song Two.txt", "Lyrics for the second song");
        writeFile("Chords.pdf", "PDF placeholder");
        writeFile("Notes.docx", "Word placeholder");

        List<SongDisplayable> songs = parser.getSongs(tempDir.toFile(), statusPanel);

        assertThat(songs).extracting(SongDisplayable::getTitle)
                .containsExactlyInAnyOrder("Song One", "Song Two");
    }

    @Test
    @DisplayName("Returns an empty list when a single non-.txt file is provided")
    void should_ReturnEmptyList_When_SingleNonTxtFileProvided() throws IOException {
        File nonTxtFile = writeFile("Hymn.doc", "Some content in doc format");

        assertThat(parser.getSongs(nonTxtFile, statusPanel)).isEmpty();
    }

    @Test
    @DisplayName("Imports an empty .txt file as a song with empty lyrics")
    void should_ImportEmptySong_When_TxtFileIsEmpty() throws IOException {
        SongDisplayable song = parseSingleSong("Empty Song.txt", "");

        assertThat(song.getTitle()).isEqualTo("Empty Song");
        assertThat(plainLyrics(song)).isEmpty();
    }


    @Test
    @DisplayName("Returns an empty list when the target file does not exist (isFile() is false)")
    void should_ReturnEmptyList_When_FileDoesNotExist(@TempDir Path temporaryFolder) throws IOException {
        File nonExistentFile = temporaryFolder.resolve("NonExistent.txt").toFile();

        List<SongDisplayable> songs = parser.getSongs(nonExistentFile, statusPanel);

        assertThat(songs).isEmpty();
        verifyNoInteractions(statusPanel);
    }

    @Test
    @DisplayName("Propagates IOException when a mocked .txt file reports isFile()=true but cannot be opened")
    void should_ThrowIOException_When_MockedTxtFileCannotBeOpened() {
        File unreadableFile = mock(File.class);
        when(unreadableFile.isDirectory()).thenReturn(false);
        when(unreadableFile.isFile()).thenReturn(true);
        when(unreadableFile.getName()).thenReturn("Missing.txt");
        when(unreadableFile.getPath()).thenReturn(tempDir.resolve("Missing.txt").toString());

        try (MockedStatic<Utils> utilsMock = mockStatic(Utils.class)) {
            utilsMock.when(() -> Utils.getEncoding(unreadableFile)).thenReturn("UTF-8");

            assertThrows(FileNotFoundException.class, () -> parser.getSongs(unreadableFile, statusPanel));
        }
    }

    @Test
    @DisplayName("Propagates UnsupportedEncodingException when Utils.getEncoding returns an invalid charset")
    void should_ThrowIOException_When_DetectedEncodingIsUnsupported() throws IOException {
        File songFile = writeFile("InvalidEncoding.txt", "Some lyrics");

        try (MockedStatic<Utils> utilsMock = mockStatic(Utils.class)) {
            utilsMock.when(() -> Utils.getEncoding(songFile)).thenReturn("INVALID-CHARSET-XYZ");

            assertThrows(UnsupportedEncodingException.class, () -> parser.getSongs(songFile, statusPanel));
        }
    }

    @Test
    @DisplayName("Ignores subdirectories and returns empty list when directory has no .txt files")
    void should_IgnoreSubdirectories_When_DirectoryContainsNestedFolders() throws IOException {
        File subDir = mock(File.class);
        when(subDir.isFile()).thenReturn(false);

        File txtFile = writeFile("ValidSong.txt", "Lyrics inside directory");

        File dirMock = mock(File.class);
        when(dirMock.isDirectory()).thenReturn(true);
        when(dirMock.listFiles()).thenReturn(new File[]{subDir, txtFile});

        List<SongDisplayable> songs = parser.getSongs(dirMock, statusPanel);

        assertThat(songs).extracting(SongDisplayable::getTitle).containsExactly("ValidSong");
        verify(subDir, never()).getName();
        verifyNoInteractions(statusPanel);
    }

    @Test
    @DisplayName("Returns empty list when provided an empty mocked directory")
    void should_ReturnEmptyList_When_DirectoryIsEmpty() throws IOException {
        File emptyDir = mock(File.class);
        when(emptyDir.isDirectory()).thenReturn(true);
        when(emptyDir.listFiles()).thenReturn(new File[0]);

        assertThat(parser.getSongs(emptyDir, statusPanel)).isEmpty();
    }

    // =========================================================================
    // Dependency isolation with Mockito (Utils encoding & SongDisplayable)
    // =========================================================================

    @Test
    @DisplayName("Uses the charset returned by Utils.getEncoding when reading ISO-8859-1 files")
    void should_DecodeLyricsUsingMockedEncoding_When_UtilsReturnsIso88591() throws IOException {
        Path latin1Path = tempDir.resolve("HinoAcentuado.txt");
        Files.writeString(latin1Path, "Coração e bênção\nAlegria sem fim", StandardCharsets.ISO_8859_1);
        File latin1File = latin1Path.toFile();

        try (MockedStatic<Utils> utilsMock = mockStatic(Utils.class)) {
            utilsMock.when(() -> Utils.getEncoding(latin1File)).thenReturn("ISO-8859-1");

            List<SongDisplayable> songs = parser.getSongs(latin1File, statusPanel);

            assertThat(songs).hasSize(1);
            assertThat(plainLyrics(songs.get(0))).isEqualTo("Coração e bênção\nAlegria sem fim");
            utilsMock.verify(() -> Utils.getEncoding(latin1File));
            verifyNoInteractions(statusPanel);
        }
    }

    @Test
    @DisplayName("Delegates all metadata and lyrics calls to SongDisplayable in isolation")
    void should_DelegateMetadataAndLyricsToMockedSongDisplayable_When_ParsingCompleteSong() throws IOException {
        File file = writeFile("IgnoredName.txt", """
                Title: Isolated Title
                Author: Isolated Author
                CCLI: 555123
                Copyright: 2026 Test
                Year: 2026
                Publisher: Test Pub
                Key: D
                Capo: 3
                Notes: Acoustic only

                Verse line 1
                Verse line 2
                """);

        try (MockedStatic<Utils> utilsMock = mockStatic(Utils.class);
             MockedConstruction<SongDisplayable> songConstruction = mockConstruction(SongDisplayable.class,
                     (mockSong, context) -> when(mockSong.getTitle()).thenReturn("Isolated Title"))) {
            utilsMock.when(() -> Utils.getEncoding(file)).thenReturn("UTF-8");

            List<SongDisplayable> result = parser.getSongs(file, statusPanel);

            assertThat(result).hasSize(1);
            SongDisplayable createdSong = songConstruction.constructed().get(0);
            assertThat(result.get(0)).isSameAs(createdSong);

            verify(createdSong).setTitle("Isolated Title");
            verify(createdSong).setAuthor("Isolated Author");
            verify(createdSong).setCcli("555123");
            verify(createdSong).setCopyright("2026 Test");
            verify(createdSong).setYear("2026");
            verify(createdSong).setPublisher("Test Pub");
            verify(createdSong).setKey("D");
            verify(createdSong).setCapo("3");
            verify(createdSong).setInfo("Acoustic only");
            verify(createdSong).setLyrics("Verse line 1\nVerse line 2\n\n");
            verifyNoInteractions(statusPanel);
        }
    }

    @Test
    @DisplayName("Does not invoke metadata setters when song has only lyrics")
    void should_NotCallMetadataSetters_When_NoMetadataLinesPresent() throws IOException {
        File file = writeFile("PlainOnly.txt", "NotMetadata: just lyrics\nSecond line");

        try (MockedStatic<Utils> utilsMock = mockStatic(Utils.class);
             MockedConstruction<SongDisplayable> songConstruction = mockConstruction(SongDisplayable.class,
                     (mockSong, context) -> when(mockSong.getTitle()).thenReturn("PlainOnly"))) {
            utilsMock.when(() -> Utils.getEncoding(file)).thenReturn("UTF-8");

            parser.getSongs(file, statusPanel);

            SongDisplayable createdSong = songConstruction.constructed().get(0);
            verify(createdSong, never()).setTitle(anyString());
            verify(createdSong, never()).setAuthor(anyString());
            verify(createdSong, never()).setCcli(anyString());
            verify(createdSong, never()).setCopyright(anyString());
            verify(createdSong, never()).setYear(anyString());
            verify(createdSong, never()).setPublisher(anyString());
            verify(createdSong, never()).setKey(anyString());
            verify(createdSong, never()).setCapo(anyString());
            verify(createdSong, never()).setInfo(anyString());
            verify(createdSong).setLyrics("NotMetadata: just lyrics\nSecond line\n\n");
        }
    }

    // =========================================================================
    // Page break handling
    // =========================================================================

    @Test
    @DisplayName("Replaces a form feed with a newline (not just removes it)")
    void should_ReplaceFormFeedWithNewline_When_FileContainsPageBreak() throws IOException {
        SongDisplayable song = parseSingleSong("FormFeedSong.txt",
                "Line before page break\fLine after page break");

        assertThat(plainLyrics(song))
                .doesNotContain("\f")
                .contains("Line before page break\nLine after page break");
    }

    // =========================================================================
    // Title rules
    // =========================================================================

    @Test
    @DisplayName("Uses the filename as title when there is no Title metadata")
    void should_UseFilenameAsTitle_When_NoTitleMetadataExists() throws IOException {
        SongDisplayable song = parseSingleSong("Default Filename Title.txt",
                "Verse 1 line 1\nVerse 1 line 2");

        assertThat(song.getTitle()).isEqualTo("Default Filename Title");
    }

    @Test
    @DisplayName("Title metadata overrides the filename")
    void should_OverrideFilenameWithMetadataTitle_When_TitleMetadataIsPresent() throws IOException {
        SongDisplayable song = parseSingleSong("OriginalFilename.txt",
                "Title: Overridden Song Title\nAuthor: John Newton\n\nFirst verse line");

        assertThat(song.getTitle()).isEqualTo("Overridden Song Title");
    }

    @Test
    @DisplayName("Promotes a single-line first section to title when the filename gives no title")
    void should_PromoteFirstLineToTitle_When_FilenameIsUnknownAndFirstSectionIsSingleLine() throws IOException {
        SongDisplayable song = parseSingleSong(".txt",
                "Promoted Song Title\n\nVerse 1 Line 1\nVerse 1 Line 2");

        assertThat(song.getTitle()).isEqualTo("Promoted Song Title");
        assertThat(plainLyrics(song))
                .doesNotContain("Promoted Song Title")
                .contains("Verse 1 Line 1");
    }

    @Test
    @DisplayName("Keeps the (Unknown) title when the first section has several lines")
    void should_KeepUnknownTitle_When_FirstSectionContainsMultipleLines() throws IOException {
        SongDisplayable song = parseSingleSong(".txt",
                "Line 1 of section\nLine 2 of section\n\nVerse 2");

        assertThat(song.getTitle()).isEqualTo("(Unknown)");
        assertThat(plainLyrics(song)).contains("Line 1 of section");
    }

    // =========================================================================
    // Metadata extraction
    // =========================================================================

    @Test
    @DisplayName("Imports all supported metadata fields")
    void should_ImportAllSupportedMetadataFields_When_AllMetadataPresent() throws IOException {
        SongDisplayable song = parseSingleSong("CompleteMetadataSong.txt", """
                Title: My Awesome Hymn
                Author: Jane Doe
                CCLI: 9876543
                Copyright: 2026 Sovereign Grace
                Year: 2026
                Publisher: Quelea Publishing
                Key: E
                Capo: 2
                Notes: Fast tempo with acoustic intro

                Verse 1 line 1
                Verse 1 line 2
                """);

        assertThat(song.getTitle()).isEqualTo("My Awesome Hymn");
        assertThat(song.getAuthor()).isEqualTo("Jane Doe");
        assertThat(song.getCcli()).isEqualTo("9876543");
        assertThat(song.getCopyright()).isEqualTo("2026 Sovereign Grace");
        assertThat(song.getYear()).isEqualTo("2026");
        assertThat(song.getPublisher()).isEqualTo("Quelea Publishing");
        assertThat(song.getKey()).isEqualTo("E");
        assertThat(song.getCapo()).isEqualTo("2");
        assertThat(song.getInfo()).isEqualTo("Fast tempo with acoustic intro");
    }

    @Test
    @DisplayName("Matches prefixes case-insensitively and trims whitespace around values")
    void should_ImportMetadata_When_PrefixesHaveMixedCaseAndExtraWhitespace() throws IOException {
        // Built with explicit concatenation: a text block would strip the trailing spaces.
        String content = "title:   Spaced Title  \n"
                + "AUTHOR:   Spaced Author  \n"
                + "key:   G#m  \n"
                + "\n"
                + "Sing unto the Lord";

        SongDisplayable song = parseSingleSong("MixedCaseMetadata.txt", content);

        assertThat(song.getTitle()).isEqualTo("Spaced Title");
        assertThat(song.getAuthor()).isEqualTo("Spaced Author");
        assertThat(song.getKey()).isEqualTo("G#m");
    }

    @Test
    @DisplayName("Leaves metadata empty and uses the filename title when no metadata is present")
    void should_RetainDefaultValues_When_MetadataFieldsAreMissing() throws IOException {
        SongDisplayable song = parseSingleSong("NoMetadataSong.txt",
                "Just simple lyrics without any metadata headers");

        assertThat(song.getTitle()).isEqualTo("NoMetadataSong");
        assertThat(song.getAuthor()).isEmpty();
        assertThat(song.getCcli()).isEmpty();
        assertThat(song.getCopyright()).isEmpty();
        assertThat(song.getYear()).isEmpty();
        assertThat(song.getPublisher()).isEmpty();
        assertThat(song.getKey()).isEmpty();
        assertThat(song.getCapo()).isEmpty();
        assertThat(song.getInfo()).isEmpty();
    }

    static Stream<Arguments> multiPrefixMetadata() {
        return Stream.of(
                Arguments.of("CCLI Song # 1234567", (Function<SongDisplayable, String>) SongDisplayable::getCcli, "1234567"),
                Arguments.of("CCLI number: 7654321", (Function<SongDisplayable, String>) SongDisplayable::getCcli, "7654321"),
                Arguments.of("CCLI: 1122334", (Function<SongDisplayable, String>) SongDisplayable::getCcli, "1122334"),
                Arguments.of("Copyright: 2024 Integrity Music", (Function<SongDisplayable, String>) SongDisplayable::getCopyright, "2024 Integrity Music"),
                Arguments.of("© 2024 Bethel Music Publishing", (Function<SongDisplayable, String>) SongDisplayable::getCopyright, "2024 Bethel Music Publishing"),
                Arguments.of("Notes: Bridge repeat three times", (Function<SongDisplayable, String>) SongDisplayable::getInfo, "Bridge repeat three times"),
                Arguments.of("Info: Key change on verse 3", (Function<SongDisplayable, String>) SongDisplayable::getInfo, "Key change on verse 3")
        );
    }

    @ParameterizedTest(name = "\"{0}\" -> \"{2}\"")
    @MethodSource("multiPrefixMetadata")
    @DisplayName("Recognises every alternative prefix for CCLI, Copyright and Notes")
    void should_ParseMetadata_When_UsingAlternativePrefixes(String metadataLine,
                                                            Function<SongDisplayable, String> getter,
                                                            String expectedValue) throws IOException {
        SongDisplayable song = parseSingleSong("PrefixSong.txt", metadataLine + "\n\nVerse lyrics");

        assertThat(getter.apply(song)).isEqualTo(expectedValue);
    }

    // =========================================================================
    // Section separation
    // =========================================================================

    @Test
    @DisplayName("Keeps single-line first section as lyrics when Title metadata already replaced (Unknown)")
    void should_KeepFirstSectionAsLyrics_When_TitleMetadataAlreadySetOnDotTxtFile() throws IOException {
        SongDisplayable song = parseSingleSong(".txt",
                "Title: Explicit Title\n\nSingle line verse\n\nChorus line");

        assertThat(song.getTitle()).isEqualTo("Explicit Title");
        assertThat(plainLyrics(song)).isEqualTo("Single line verse\n\nChorus line");
    }

    @Test
    @DisplayName("Separates lyric sections cleanly without duplicating previous section lines")
    void should_SeparateSections_When_DividedByBlankLines() throws IOException {
        SongDisplayable song = parseSingleSong("MultiSectionSong.txt",
                "Verse 1 Line 1\nVerse 1 Line 2\n\nChorus Line 1\nChorus Line 2\n\nVerse 2 Line 1\nVerse 2 Line 2");

        assertThat(plainLyrics(song)).isEqualTo(
                "Verse 1 Line 1\nVerse 1 Line 2\n\nChorus Line 1\nChorus Line 2\n\nVerse 2 Line 1\nVerse 2 Line 2");
    }

    @Test
    @DisplayName("Ignores consecutive blank and whitespace-only lines instead of creating empty sections")
    void should_IgnoreConsecutiveBlankLines_When_MultipleBlankLinesOccur() throws IOException {
        SongDisplayable song = parseSingleSong("WhitespaceSeparatedSong.txt",
                "Verse 1 line 1\n\n\n   \n\t  \n\nVerse 2 line 1\n\n\n\n");

        assertThat(plainLyrics(song)).isEqualTo("Verse 1 line 1\n\nVerse 2 line 1");
    }

    @Test
    @DisplayName("Preserves section when a whitespace-only line is followed by real lyrics in the same section")
    void should_KeepSection_When_WhitespaceLinePrecedesNonBlankLineInSameSection() throws IOException {
        SongDisplayable song = parseSingleSong("MixedBlankSection.txt",
                "   \nReal lyric line");

        assertThat(plainLyrics(song)).isEqualTo("\nReal lyric line");
    }

    // =========================================================================
    // Chord positioning (chord recognition itself is covered elsewhere)
    // =========================================================================

    @Test
    @DisplayName("Moves chords above the lyrics, aligned to their original position")
    void should_AlignChordsAboveLyrics_When_InlineChordsPresent() throws IOException {
        SongDisplayable song = parseSingleSong("AlignedChordsSong.txt",
                "Amazing [G]grace how [C]sweet the [G]sound");

        assertThat(song.hasChords()).isTrue();
        assertThat(chordLyrics(song))
                .contains("        G         C         G\nAmazing grace how sweet the sound");
        assertThat(plainLyrics(song))
                .doesNotContain("[G]")
                .doesNotContain("[C]")
                .contains("Amazing grace how sweet the sound");
    }

    @Test
    @DisplayName("Pads the lyric with underscores and spaces the chords when two chords collide")
    void should_PadLyricsWithUnderscoresAndSpaceChords_When_ChordsCollide() throws IOException {
        SongDisplayable song = parseSingleSong("CollidingChordsSong.txt", "[C][D]singing praise");

        assertThat(song.hasChords()).isTrue();
        assertThat(chordLyrics(song)).isEqualTo("C D\n__singing praise");
    }

    @Test
    @DisplayName("Does not insert extra space or underscores when next chord lands exactly at chordLine length")
    void should_NotPadWithUnderscores_When_ChordPositionEqualsChordLineLength() throws IOException {
        SongDisplayable song = parseSingleSong("ExactBoundaryChordSong.txt", "[C]a[D]b");

        assertThat(song.hasChords()).isTrue();
        assertThat(chordLyrics(song)).isEqualTo("CD\nab");
    }

    @Test
    @DisplayName("Correctly adjusts offset and preserves prefix when multiple chords collide mid-line")
    void should_AdjustOffsetAndPreservePrefix_When_ThreeChordsCollideMidLine() throws IOException {
        SongDisplayable song = parseSingleSong("MultiCollisionMidLine.txt", "Oh [Cmaj7][Dm7][G]praise");

        assertThat(song.hasChords()).isTrue();
        assertThat(chordLyrics(song)).isEqualTo("   Cmaj7 Dm7 G\nOh __________praise");
    }

    @Test
    @DisplayName("Positions a chord at the end of a line after the last lyric character")
    void should_PositionTrailingChord_When_ChordIsAtTheEndOfLyricLine() throws IOException {
        SongDisplayable song = parseSingleSong("TrailingChordSong.txt",
                "Praise the Lord [G]\nHallelujah");

        assertThat(song.hasChords()).isTrue();
        assertThat(chordLyrics(song)).contains(" ".repeat(16) + "G\nPraise the Lord");
        assertThat(plainLyrics(song))
                .doesNotContain("[G]")
                .contains("Hallelujah");
    }
}
