# Histórico de Atividades — Qualidade e Testes (Quelea)

## 07/12/2026 — Fase 0: Infraestrutura de Build, Testes e Inspeção

### Alterações realizadas
- **`Quelea/build.gradle`**:
  - Removido `ignoreFailures = true` da task `test` para expor falhas reais nos testes unitários.
  - Configurado **JaCoCo `0.8.14`** (compatível com Java 25) gerando relatórios HTML/XML (`jacocoTestReport` executado automaticamente após `test`) e verificação mínima de **80% em arestas (`BRANCH`)** nas 4 classes-alvo (`jacocoTestCoverageVerification`).
  - Restaurados o `sourceSet` e a task **`integrationTest`** (`src/integrationTest/java`, JVM isolada).
  - Adicionados o `sourceSet` e a task **`systemTest`** (`src/systemTest/java`) com **TestFX `4.0.18`** (`testfx-core` e `testfx-junit5`) para testes E2E desktop em JavaFX 25 (substituindo Selenium).
  - Configurado **PITest** (`info.solidsoft.pitest` `1.19.0`, `pitest` `1.30.2`, `pitest-junit5-plugin` `1.2.3`) para as 4 classes-alvo, com suporte a filtro individual via `-PpitTargetClasses` e `-PpitTargetTests`.
  - Configurado o plugin **SonarQube** (`org.sonarqube` `7.6.0.18749`) para Java 25 integrado ao XML do JaCoCo.
- **`docker-compose.sonarqube.yml`**: criada infraestrutura Docker com `sonarqube:community` + `postgres:16-alpine` (porta `127.0.0.1:9000` e volumes persistentes).

### Validação e linha de base
- **Unitários (`./gradlew -x dependencyUpdates test`)**: 118 executados, 11 falhas expostas (5 em `ChordTransposerTest`, 1 em `PlainTextParserTest`, 5 em `TesteWordDrawer`; `ScheduleSaverTest` 5/5 aprovado).
- **Integração (`./gradlew -x dependencyUpdates integrationTest`)**: 10/10 aprovados (`TesteIntegracaoWordDrawer`).
- **`systemTest` (TestFX `4.0.18`)**: dependências resolvidas e configuração validada.
- **PITest (smoke test em `ScheduleSaver`)**: funcional em Java 25 + JUnit 6 (20 mutantes, 11 mortos — **55%**).
- **Cobertura inicial JaCoCo (`BRANCH` / `LINE`)**:
  - `ChordTransposer` (João): **77,6%** arestas | 86,1% linhas
  - `PlainTextParser` (Matheus): **98,5%** arestas | 100,0% linhas
  - `WordDrawer` (Mikaela): **90,3%** arestas | 95,8% linhas
  - `ScheduleSaver` (Taísa): **59,1%** arestas | 82,9% linhas

## 07/12/2026 — Inspeção de Código (SonarQube) — `ImportDialog.java`

- Executada análise completa do projeto Quelea no SonarQube local (Docker) com coleta dos prints **ANTES**.
- Como `PlainTextParser.java` não apresentou issues no SonarQube, foi escolhida a classe relacionada `org.quelea.services.importexport.ImportDialog` (diálogo base de importação de músicas).
- **Correções realizadas em `Quelea/src/main/java/org/quelea/services/importexport/ImportDialog.java`**:
  - Linha 222 (`Low` — recurso de debug em produção): substituído `ex.printStackTrace()` por `LOGGER.log(Level.WARNING, "Error checking song duplicates", ex)`.
  - Linhas 229–231 (`Medium` — `InterruptedException` ignorada): adicionado `Thread.currentThread().interrupt()` no bloco `catch`.
- Compilação validada (`compileJava` OK) e análise reexecutada no SonarQube para coleta dos prints **DEPOIS** (issues zeradas na classe).

## 07/12/2026 — Testes Unitários (Mockito), Cobertura (JaCoCo) e Mutação (PITest) — `PlainTextParser`

- **Melhorias em `Quelea/src/test/java/org/quelea/services/importexport/PlainTextParserTest.java`** (sem alterar `PlainTextParser.java`):
  - Isolamento de dependências com **Mockito**: `MockedStatic<Utils>` (detecção de encoding ISO-8859-1 e erro de charset), `MockedConstruction<SongDisplayable>` (verificação isolada dos 9 setters de metadados e `setLyrics`), `mock(File.class)` (diretório vazio, subdiretórios ignorados e falha de leitura) e `verifyNoInteractions(statusPanel)`.
  - Ajuste do caso de arquivo inexistente (retorna lista vazia pois `File.isFile()` é `false`) e adição de casos reais de propagação de `IOException` (`FileNotFoundException` e `UnsupportedEncodingException`).
  - Casos funcionais e de fronteira para colisão de acordes (`[C]a[D]b`, `Oh [Cmaj7][Dm7][G]praise`), seção mista com espaços e título explícito em `.txt`.
- **Resultados (`PlainTextParser`)**:
  - **Unitários:** 36/36 aprovados (0 falhas).
  - **JaCoCo (`BRANCH` / `LINE`):** **98,5%** arestas (67/68; única descoberta é o `assert` inalcançável na linha 37) | **100,0%** linhas (116/116) | **100,0%** métodos (9/9).
  - **PITest:** **100%** de escore de mutação (**63/63** mutantes mortos; 0 sobreviventes).
- **Comandos para executar (a partir de `Quelea/`):**
  ```bash
  # Testes unitários + relatório HTML/XML do JaCoCo
  ./gradlew -x dependencyUpdates test --tests org.quelea.services.importexport.PlainTextParserTest jacocoTestReport

  # Análise de mutação PITest focada em PlainTextParser
  ./gradlew -x dependencyUpdates pitest \
    -PpitTargetClasses=org.quelea.services.importexport.PlainTextParser \
    -PpitTargetTests=org.quelea.services.importexport.PlainTextParserTest
  ```
