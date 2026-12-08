package org.quelea.services.importexport;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quelea.data.Schedule;
import org.quelea.data.chord.ChordLineTransposer;
import org.quelea.data.chord.ChordTransposer;
import org.quelea.data.displayable.SongDisplayable;
import org.quelea.data.displayable.TextSection;
import org.quelea.services.utils.LineTypeChecker;
import org.quelea.services.utils.QueleaProperties;
import org.quelea.services.utils.Utils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Testes de integração reais envolvendo {@link PlainTextParser} e seus colaboradores
 * sem mocks: {@link Utils} (detecção de charset via juniversalchardet e extração de ZIP),
 * {@link LineTypeChecker}, {@link SongDisplayable} (seções e serialização XML),
 * {@link ChordLineTransposer}/{@link ChordTransposer} e {@link Schedule} (persistência .qsch).
 *
 * Executar a partir da pasta Quelea/:
 *   ./gradlew -x dependencyUpdates integrationTest --tests '*PlainTextParserIntegrationTest'
 */
@Tag("integracao")
@DisplayName("Integração PlainTextParser: encoding real, ZIP, cifras, XML e Schedule")
class PlainTextParserIntegrationTest {

    @TempDir
    static Path propertiesDir;

    @TempDir
    Path tempDir;

    private PlainTextParser parser;

    @BeforeAll
    static void inicializarAmbienteReal() {
        QueleaProperties.init(propertiesDir.toString());
    }

    @BeforeEach
    void preparar() {
        parser = new PlainTextParser();
    }

    @Test
    @DisplayName("Encoding real: Utils + juniversalchardet detectam UTF-8 com acentos e preservam letra e metadados")
    void deveDetectarEncodingUtf8RealEPreservarAcentos() throws IOException {
        Path arquivo = tempDir.resolve("CancaoAcentuada.txt");
        // Repete texto acentuado suficiente para o detector estatístico (juniversalchardet) identificar UTF-8.
        String conteudo = """
                Title: Oração de Bênção e Gratidão
                Author: João & Taísa Conceição
                Key: G

                Oração no coração traz bênção, paz e comunhão
                Canção de gratidão em cada geração
                """;
        Files.writeString(arquivo, conteudo, StandardCharsets.UTF_8);

        List<SongDisplayable> songs = parser.getSongs(arquivo.toFile(), null);

        assertThat(songs).hasSize(1);
        SongDisplayable song = songs.get(0);
        assertThat(song.getTitle()).isEqualTo("Oração de Bênção e Gratidão");
        assertThat(song.getAuthor()).isEqualTo("João & Taísa Conceição");
        assertThat(song.getKey()).isEqualTo("G");
        assertThat(song.getLyrics(false, false, false))
                .contains("Oração no coração traz bênção, paz e comunhão")
                .contains("Canção de gratidão em cada geração");
    }

    @Test
    @DisplayName("ZIP real: Utils.extractZip extrai arquivos e PlainTextParser importa apenas os .txt")
    void deveImportarMusicasExtraidasDeArquivoZipReal() throws IOException {
        File zipFile = tempDir.resolve("coletanea.zip").toFile();
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile), StandardCharsets.UTF_8)) {
            escreverEntradaZip(zos, "Hino1.txt", "Title: Primeiro Hino\nAuthor: Autor A\n\n[G]Santo é o [C]Senhor");
            escreverEntradaZip(zos, "subpasta/Hino2.txt", "Title: Segundo Hino\n\nCantai ao Senhor um cântico novo");
            escreverEntradaZip(zos, "leia-me.pdf", "Conteudo binario ficticio");
        }

        List<File> extraidos = Utils.extractZip(zipFile);
        List<SongDisplayable> importadas = new ArrayList<>();
        for (File f : extraidos) {
            importadas.addAll(parser.getSongs(f, null));
        }

        assertThat(importadas)
                .extracting(SongDisplayable::getTitle)
                .containsExactlyInAnyOrder("Primeiro Hino", "Segundo Hino");
        SongDisplayable primeiro = importadas.stream()
                .filter(s -> s.getTitle().equals("Primeiro Hino"))
                .findFirst()
                .orElseThrow();
        assertThat(primeiro.hasChords()).isTrue();
        assertThat(primeiro.getLyrics(true, false, false)).contains("G         C\nSanto é o Senhor");
    }

    @Test
    @DisplayName("Cifras e seções: PlainTextParser integra com LineTypeChecker e TextSection de SongDisplayable")
    void deveClassificarLinhasDeCifraEMontarSecoesReais() throws IOException {
        Path arquivo = tempDir.resolve("ComCifras.txt");
        Files.writeString(arquivo, """
                Title: Graça Maravilhosa
                Key: G

                [G]Maravilhosa [C]graça que [D/F#]alcançou meu [G]ser
                [Em7]Trouxe nova [C]vida ao meu [D]viver

                [G]Cantarei [D]para sempre o teu [Em]louvor
                """, StandardCharsets.UTF_8);

        SongDisplayable song = parser.getSongs(arquivo.toFile(), null).get(0);

        assertThat(song.hasChords()).isTrue();
        TextSection[] sections = song.getSections();
        assertThat(sections).hasSize(2);

        String[] linhasComCifra = song.getLyrics(true, false, false).split("\n");
        assertThat(new LineTypeChecker(linhasComCifra[0]).getLineType()).isEqualTo(LineTypeChecker.Type.CHORDS);
        assertThat(new LineTypeChecker(linhasComCifra[1]).getLineType()).isEqualTo(LineTypeChecker.Type.NORMAL);
        assertThat(song.getLyrics(false, false, false))
                .doesNotContain("D/F#")
                .contains("Maravilhosa graça que alcançou meu ser")
                .contains("Cantarei para sempre o teu louvor");
    }

    @Test
    @DisplayName("Transposição: cifras geradas pelo PlainTextParser são transpostas via ChordLineTransposer e ChordTransposer")
    void deveTransporCifrasGeradasPeloPlainTextParser() throws IOException {
        Path arquivo = tempDir.resolve("Transponivel.txt");
        Files.writeString(arquivo, """
                Title: Louvor em Sol
                Key: G

                [G]Amazing [C]grace how [D/F#]sweet the [G]sound
                """, StandardCharsets.UTF_8);

        SongDisplayable song = parser.getSongs(arquivo.toFile(), null).get(0);
        String novoTom = new ChordTransposer(song.getKey()).transpose(2, null);
        assertThat(novoTom).isEqualTo("A");

        String[] linhas = song.getLyrics(true, false, false).split("\n");
        List<String> linhasTranspostas = new ArrayList<>();
        for (String linha : linhas) {
            if (new LineTypeChecker(linha).getLineType() == LineTypeChecker.Type.CHORDS) {
                linhasTranspostas.add(new ChordLineTransposer(linha).transpose(2, novoTom));
            } else {
                linhasTranspostas.add(linha);
            }
        }

        assertThat(linhasTranspostas).hasSize(2);
        assertThat(linhasTranspostas.get(0)).isEqualTo("A       D         E/G#      A");
        assertThat(linhasTranspostas.get(1)).isEqualTo("Amazing grace how sweet the sound");
    }

    @Test
    @DisplayName("XML real: música importada preserva metadados, seções e cifras após getXML() -> parseXML()")
    void deveManterIntegridadeAposSerializacaoEDesserializacaoXml() throws IOException {
        Path arquivo = tempDir.resolve("XmlRoundTrip.txt");
        Files.writeString(arquivo, """
                Title: Hino Completo
                Author: John Newton
                CCLI: 123456
                Copyright: 2026 Public Domain
                Year: 1779
                Publisher: Hymnal Press
                Key: E
                Capo: 2
                Notes: Intro suave no violão

                [E]Verso um linha [A]um
                Verso um linha dois

                [B]Refrão de [E]celebração
                """, StandardCharsets.UTF_8);

        SongDisplayable original = parser.getSongs(arquivo.toFile(), null).get(0);
        String xml = original.getXML();
        SongDisplayable restaurada = SongDisplayable.parseXML(xml);

        assertThat(restaurada).isNotNull();
        assertThat(restaurada.getTitle()).isEqualTo("Hino Completo");
        assertThat(restaurada.getAuthor()).isEqualTo("John Newton");
        assertThat(restaurada.getCcli()).isEqualTo("123456");
        assertThat(restaurada.getCopyright()).isEqualTo("2026 Public Domain");
        assertThat(restaurada.getYear()).isEqualTo("1779");
        assertThat(restaurada.getPublisher()).isEqualTo("Hymnal Press");
        assertThat(restaurada.getKey()).isEqualTo("E");
        assertThat(restaurada.getCapo()).isEqualTo("2");
        assertThat(restaurada.getInfo()).isEqualTo("Intro suave no violão");
        assertThat(restaurada.hasChords()).isTrue();
        assertThat(restaurada.getLyrics(true, false, false))
                .isEqualTo(original.getLyrics(true, false, false));
    }

    @Test
    @DisplayName("Persistência em Schedule (.qsch): músicas importadas de diretório são salvas e recarregadas do disco")
    void devePersistirERecarregarMusicasImportadasEmAgendaQsch() throws IOException {
        Path pastaMusicas = tempDir.resolve("musicas");
        Files.createDirectories(pastaMusicas);
        Files.writeString(pastaMusicas.resolve("Abertura.txt"),
                "Title: Abertura do Culto\nAuthor: Equipe A\nKey: C\n\n[C]Vinde e [G]adorai",
                StandardCharsets.UTF_8);
        Files.writeString(pastaMusicas.resolve("Encerramento.txt"),
                "Title: Bênção Final\nAuthor: Equipe B\n\nA paz esteja convosco",
                StandardCharsets.UTF_8);

        List<SongDisplayable> importadas = parser.getSongs(pastaMusicas.toFile(), null);
        assertThat(importadas).hasSize(2);

        Schedule agendaOriginal = new Schedule();
        for (SongDisplayable song : importadas) {
            song.setNoDBUpdate();
            agendaOriginal.add(song);
        }

        File arquivoAgenda = tempDir.resolve("culto-domingo.qsch").toFile();
        agendaOriginal.setFile(arquivoAgenda);
        assertThat(agendaOriginal.writeToFile()).isTrue();
        assertThat(arquivoAgenda).exists().isFile();

        Schedule agendaRecarregada = Schedule.fromFile(arquivoAgenda);
        assertThat(agendaRecarregada).isNotNull();
        assertThat(agendaRecarregada.getSize()).isEqualTo(2);

        List<SongDisplayable> recarregadas = List.of(
                (SongDisplayable) agendaRecarregada.getDisplayable(0),
                (SongDisplayable) agendaRecarregada.getDisplayable(1)
        );
        assertThat(recarregadas)
                .extracting(SongDisplayable::getTitle)
                .containsExactlyInAnyOrder("Abertura do Culto", "Bênção Final");
        SongDisplayable abertura = recarregadas.stream()
                .filter(s -> s.getTitle().equals("Abertura do Culto"))
                .findFirst()
                .orElseThrow();
        assertThat(abertura.getAuthor()).isEqualTo("Equipe A");
        assertThat(abertura.hasChords()).isTrue();
        assertThat(abertura.getLyrics(true, false, false)).contains("C       G\nVinde e adorai");
    }

    @Test
    @DisplayName("Lote em diretório real: ignora subdiretórios e formatos não-.txt mantendo músicas válidas")
    void deveImportarLoteDeDiretorioRealIgnorandoSubpastasEOutrosFormatos() throws IOException {
        Path pasta = tempDir.resolve("lote");
        Path subpasta = pasta.resolve("aninhada");
        Files.createDirectories(subpasta);

        Files.writeString(pasta.resolve("Hino Valido.txt"), "Linha única de louvor", StandardCharsets.UTF_8);
        Files.writeString(pasta.resolve("notas.md"), "# Não é música", StandardCharsets.UTF_8);
        Files.writeString(subpasta.resolve("IgnoradoNaSubpasta.txt"), "Não deve ser lido diretamente", StandardCharsets.UTF_8);

        List<SongDisplayable> songs = parser.getSongs(pasta.toFile(), null);

        assertThat(songs).hasSize(1);
        assertThat(songs.get(0).getTitle()).isEqualTo("Hino Valido");
        assertThat(songs.get(0).getLyrics(false, false, false)).isEqualTo("Linha única de louvor");
    }

    private static void escreverEntradaZip(ZipOutputStream zos, String nome, String conteudo) throws IOException {
        zos.putNextEntry(new ZipEntry(nome));
        zos.write(conteudo.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }
}
