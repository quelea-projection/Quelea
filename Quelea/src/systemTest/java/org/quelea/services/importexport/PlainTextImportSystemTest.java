package org.quelea.services.importexport;

import javafx.geometry.BoundingBox;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.quelea.data.db.SongManager;
import org.quelea.data.displayable.SongDisplayable;
import org.quelea.services.languages.LabelGrabber;
import org.quelea.services.utils.QueleaProperties;
import org.quelea.services.utils.UserFileChecker;
import org.quelea.windows.main.DisplayStage;
import org.quelea.windows.main.MainWindow;
import org.quelea.windows.main.QueleaApp;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Testes de sistema (E2E desktop com TestFX) e requisito não funcional de desempenho
 * focados no fluxo completo de importação de texto plano ({@link PlainTextSongsImportDialog},
 * {@link ImportDialog}, {@link PlainTextParser}, {@link SelectImportedSongsDialog},
 * {@link SongManager} e {@link MainWindow}).
 *
 * Executar a partir da pasta Quelea/ (requer sessão gráfica ou xvfb-run no Linux):
 *   ./gradlew -x dependencyUpdates systemTest --tests '*PlainTextImportSystemTest'
 */
@Tag("sistema")
@ExtendWith(ApplicationExtension.class)
@DisplayName("Sistema (E2E Desktop — TestFX): importação de texto plano e desempenho")
class PlainTextImportSystemTest {

    @TempDir
    static Path queleaHomeDir;

    @TempDir
    Path tempFilesDir;

    private static MainWindow mainWindow;
    private PlainTextSongsImportDialog activeDialog;

    @BeforeAll
    static void prepararAmbienteIsolado() {
        QueleaProperties.init(queleaHomeDir.toString());
        new UserFileChecker(QueleaProperties.get().getQueleaUserHome()).checkUserFiles();
        assertThat(SongManager.get())
                .as("SongManager (HSQLDB temporário) deve inicializar em diretório isolado")
                .isNotNull();
    }

    @Start
    void iniciarAplicacao(Stage ignoredStage) {
        if (mainWindow == null) {
            DisplayStage projection = new DisplayStage(new BoundingBox(0, 0, 1280, 720), false);
            projection.hide();
            QueleaApp.get().setProjectionWindow(projection);

            DisplayStage stageView = new DisplayStage(new BoundingBox(0, 0, 1280, 720), true);
            stageView.hide();
            QueleaApp.get().setStageWindow(stageView);

            mainWindow = new MainWindow(true, false);
            mainWindow.setWidth(1000);
            mainWindow.setHeight(700);
            mainWindow.show();
        }
    }

    @AfterEach
    void fecharDialogosAbertos(FxRobot robot) {
        if (activeDialog != null) {
            robot.interact(() -> {
                if (activeDialog.getImportedDialog() != null && activeDialog.getImportedDialog().isShowing()) {
                    activeDialog.getImportedDialog().hide();
                }
                if (activeDialog.isShowing()) {
                    activeDialog.hide();
                }
            });
            activeDialog = null;
        }
    }

    @Test
    @DisplayName("E2E Desktop: importa arquivos .txt via PlainTextSongsImportDialog até o banco real e biblioteca da UI")
    void deveImportarMusicasTxtPelaInterfaceDesktopAteBancoEBiblioteca(FxRobot robot) throws Exception {
        File musica1 = criarArquivoTxt("GracaMaravilhosa.txt", """
                Title: Graça Maravilhosa E2E
                Author: John Newton
                CCLI: 998877
                Key: G

                [G]Graça maravilhosa [C]que salvou
                Um [D]pecador como [G]eu
                """);
        File musica2 = criarArquivoTxt("LouvorSimples.txt", """
                Title: Louvor Simples E2E
                Author: Equipe Teste

                Cantai ao Senhor com alegria
                """);

        int quantidadeInicial = SongManager.get().getSongs().length;

        robot.interact(() -> {
            activeDialog = new PlainTextSongsImportDialog();
            selecionarArquivosNoDialogo(activeDialog, List.of(musica1, musica2));
            activeDialog.setX(60);
            activeDialog.setY(60);
            activeDialog.show();
            activeDialog.toFront();
            activeDialog.requestFocus();
        });
        WaitForAsyncUtils.waitForFxEvents();

        // 1. Usuário clica no botão "Import" no diálogo PlainTextSongsImportDialog
        assertThat(activeDialog.getImportButton().isDisable()).isFalse();
        robot.clickOn(activeDialog.getImportButton());

        // 2. Aguarda o parser real terminar e abrir o diálogo SelectImportedSongsDialog
        SelectSongsDialog selectDialog = activeDialog.getImportedDialog();
        aguardarCondicao(selectDialog::isShowing, 10, "Diálogo de seleção de músicas importadas não abriu");
        robot.interact(() -> {
            selectDialog.setX(60);
            selectDialog.setY(40);
            selectDialog.setHeight(450);
            selectDialog.toFront();
            selectDialog.requestFocus();
        });
        WaitForAsyncUtils.waitForFxEvents();
        //// Verifica na árvore JavaFX da tela que títulos e autores parseados estão visíveis
        List<String> textosNaTela = coletarTextosDeLabels(selectDialog.getScene().getRoot());
        assertThat(textosNaTela)
                .contains("Graça Maravilhosa E2E", "John Newton", "Louvor Simples E2E", "Equipe Teste");
        assertThat(selectDialog.getAddButton().isDisable())
                .as("Botão Add deve iniciar desabilitado antes de selecionar músicas")
                .isTrue();

        // 3. Usuário marca o checkbox "Check/Uncheck all" na UI e clica no botão "Add"
        CheckBox selectAll = encontrarPrimeiroNo(selectDialog.getScene().getRoot(), CheckBox.class);
        robot.clickOn(selectAll);
        WaitForAsyncUtils.waitForFxEvents();
        assertThat(selectDialog.getAddButton().isDisable())
                .as("Botão Add deve ficar habilitado após selecionar as músicas")
                .isFalse();

        robot.clickOn(selectDialog.getAddButton());

        // 4. Aguarda persistência no SongManager (HSQLDB real) e atualização da ListView na MainWindow
        aguardarCondicao(() -> !selectDialog.isShowing()
                && SongManager.get().getSongs().length >= quantidadeInicial + 2,
                15, "Músicas importadas não foram persistidas no SongManager");

        aguardarCondicao(() -> {
            List<SongDisplayable> itensBiblioteca = mainWindow.getMainPanel()
                    .getLibraryPanel()
                    .getLibrarySongPanel()
                    .getSongList()
                    .getListView()
                    .getItems();
            return itensBiblioteca.stream().anyMatch(s -> "Graça Maravilhosa E2E".equals(s.getTitle()))
                    && itensBiblioteca.stream().anyMatch(s -> "Louvor Simples E2E".equals(s.getTitle()));
        }, 10, "Biblioteca da janela principal não exibiu as músicas importadas");

        // 5. Valida integridade dos dados gravados no banco real
        List<SongDisplayable> banco = Arrays.asList(SongManager.get().getSongs());
        SongDisplayable graca = banco.stream()
                .filter(s -> "Graça Maravilhosa E2E".equals(s.getTitle()))
                .findFirst()
                .orElseThrow();
        assertThat(graca.getAuthor()).isEqualTo("John Newton");
        assertThat(graca.getCcli()).isEqualTo("998877");
        assertThat(graca.getKey()).isEqualTo("G");
        assertThat(graca.hasChords()).isTrue();
        assertThat(graca.getLyrics(false, false, false))
                .contains("Graça maravilhosa que salvou");
    }

    @Test
    @DisplayName("E2E Desktop: clicar em Cancel fecha o diálogo sem importar músicas ao banco")
    void deveCancelarImportacaoPeloBotaoCancelSemAlterarBanco(FxRobot robot) throws Exception {
        File arquivo = criarArquivoTxt("NaoImportar.txt", "Title: Nao Deve Entrar\n\nLetra qualquer");
        int quantidadeAntes = SongManager.get().getSongs().length;

        robot.interact(() -> {
            activeDialog = new PlainTextSongsImportDialog();
            selecionarArquivosNoDialogo(activeDialog, List.of(arquivo));
            activeDialog.show();
            activeDialog.toFront();
        });
        WaitForAsyncUtils.waitForFxEvents();

        String textoCancelar = LabelGrabber.INSTANCE.getLabel("cancel.button");
        Button botaoCancelar = encontrarBotaoPorTexto(activeDialog.getScene().getRoot(), textoCancelar);
        robot.clickOn(botaoCancelar);
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(activeDialog.isShowing()).isFalse();
        assertThat(activeDialog.getImportedDialog().isShowing()).isFalse();
        assertThat(SongManager.get().getSongs()).hasSize(quantidadeAntes);
    }

    @Test
    @Tag("rnf")
    @Tag("desempenho")
    @DisplayName("RNF Desempenho: importação em lote de 100 músicas .txt com cifras ocorre abaixo de 2000 ms")
    void deveImportarLoteDeCemMusicasTxtAbaixoDoLimiarDeDesempenho() throws IOException {
        Path loteDir = tempFilesDir.resolve("lote-100-musicas");
        Files.createDirectories(loteDir);

        final int totalMusicas = 100;
        for (int i = 1; i <= totalMusicas; i++) {
            String conteudo = """
                    Title: Música de Desempenho %03d
                    Author: Autor %03d
                    CCLI: %06d
                    Key: G

                    [G]Verso um da música [C]número %d
                    [D]Com cifras alinhadas [G]na projeção

                    [Em]Refrão de louvor [C]e adoração
                    [G]Paz e alegria no [D]coração
                    """.formatted(i, i, 100000 + i, i);
            Files.writeString(loteDir.resolve("musica_%03d.txt".formatted(i)), conteudo, StandardCharsets.UTF_8);
        }

        PlainTextParser parser = new PlainTextParser();

        long inicioNs = System.nanoTime();
        List<SongDisplayable> importadas = parser.getSongs(loteDir.toFile(), null);
        long duracaoMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicioNs);

        assertThat(importadas).hasSize(totalMusicas);
        assertThat(importadas).allSatisfy(song -> {
            assertThat(song.getTitle()).startsWith("Música de Desempenho ");
            assertThat(song.hasChords()).isTrue();
            assertThat(song.getSections()).hasSize(2);
        });
        assertThat(duracaoMs)
                .as("Importação de %d músicas .txt levou %d ms (meta normativa < 2000 ms)", totalMusicas, duracaoMs)
                .isLessThan(2000L);
    }

    // =========================================================================
    // Helpers de suporte ao TestFX
    // =========================================================================

    private File criarArquivoTxt(String nome, String conteudo) throws IOException {
        Path caminho = tempFilesDir.resolve(nome);
        Files.writeString(caminho, conteudo, StandardCharsets.UTF_8);
        return caminho.toFile();
    }

    /**
     * Simula apenas o retorno do FileChooser nativo do sistema operacional (fora da Scene Graph),
     * mantendo intacto todo o restante do fluxo real na interface JavaFX.
     */
    @SuppressWarnings("unchecked")
    private static void selecionarArquivosNoDialogo(ImportDialog dialog, List<File> arquivos) {
        try {
            Field filesField = ImportDialog.class.getDeclaredField("files");
            filesField.setAccessible(true);
            List<File> listaInterna = (List<File>) filesField.get(dialog);
            listaInterna.clear();
            listaInterna.addAll(arquivos);
            dialog.getImportButton().setDisable(false);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Não foi possível preparar arquivos no ImportDialog", ex);
        }
    }

    private static void aguardarCondicao(BooleanSupplier condicao, int timeoutSegundos, String mensagemErro)
            throws InterruptedException {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSegundos);
        while (System.nanoTime() < limite) {
            if (condicao.getAsBoolean()) {
                return;
            }
            Thread.sleep(100);
        }
        assertThat(condicao.getAsBoolean()).as(mensagemErro).isTrue();
    }

    private static List<String> coletarTextosDeLabels(Parent raiz) {
        List<String> textos = new ArrayList<>();
        coletarNos(raiz, Label.class, label -> textos.add(label.getText()));
        return textos;
    }

    private static Button encontrarBotaoPorTexto(Parent raiz, String textoEsperado) {
        List<Button> encontrados = new ArrayList<>();
        coletarNos(raiz, Button.class, btn -> {
            if (textoEsperado.equals(btn.getText())) {
                encontrados.add(btn);
            }
        });
        assertThat(encontrados)
                .as("Botão '%s' deve existir na tela", textoEsperado)
                .isNotEmpty();
        return encontrados.get(0);
    }

    private static <T extends Node> T encontrarPrimeiroNo(Parent raiz, Class<T> tipo) {
        List<T> encontrados = new ArrayList<>();
        coletarNos(raiz, tipo, encontrados::add);
        assertThat(encontrados)
                .as("Componente %s deve existir na tela", tipo.getSimpleName())
                .isNotEmpty();
        return encontrados.get(0);
    }

    private static <T extends Node> void coletarNos(Node no, Class<T> tipo, java.util.function.Consumer<T> consumidor) {
        if (tipo.isInstance(no)) {
            consumidor.accept(tipo.cast(no));
        }
        if (no instanceof Parent parent) {
            for (Node filho : parent.getChildrenUnmodifiable()) {
                coletarNos(filho, tipo, consumidor);
            }
        }
    }
}
