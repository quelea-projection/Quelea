# Especificação de Medidas de Qualidade — ISO/IEC 25010 (Quelea)

> **Premissa metodológica:** As medidas abaixo especificam **como o sistema Quelea deveria ser** (requisitos normativos de qualidade para um software desktop de projeção ao vivo de letras, bíblias e mídias em igrejas e eventos), e **não** o estado atual da implementação.

---

## 1. Referencial Normativo e Modelo de Escalas

Este documento baseia-se no modelo de qualidade de produto da **ISO/IEC 25010:2011** (8 características) e nas definições operacionais de medição da **ISO/IEC 25023**. *(Nota: na revisão ISO/IEC 25010:2023, "Usabilidade" passou a denominar-se "Capacidade de Interação", "Portabilidade" passou a "Flexibilidade" e foi acrescentada a característica "Segurança Física / Safety", que não se aplica a sistemas críticos de vida neste domínio.)*

### Escala Padronizada de Avaliação (1 a 5)
Cada medida operacional possui seu **tipo de escala** (Razão ou Ordinal, segundo a teoria de Stevens) mapeado para uma **escala ordinal padronizada de 1 a 5**, adotando o nível **4 (Desejável)** como **meta normativa** e o nível **3 (Mínimo Aceitável)** como limiar inferior de aprovação:

| Nível | Classificação | Significado Normativo |
|:---:|---|---|
| **1** | **Inaceitável** | Compromete o uso ao vivo ou a integridade dos dados; impede liberação. |
| **2** | **Insuficiente** | Abaixo do esperado; gera atrito operacional ou risco recorrente. |
| **3** | **Mínimo Aceitável** | Atende ao limite básico de operação sem comprometer o evento. |
| **4** | **Desejável (Meta)** | Padrão normativo alvo de como o Quelea **deveria ser**. |
| **5** | **Excelente** | Referência superior de qualidade no segmento de projeção ao vivo. |

---

## 2. Matriz de Medidas por Característica da ISO/IEC 25010

### 2.1 Adequação Funcional

| Subcaracterística | Medida e Definição Operacional | Tipo de Escala | Escala de Avaliação (1 a 5) | Meta | Justificativa da Decisão |
|---|---|---|---|:---:|---|
| **Completude Funcional** | **Taxa de cobertura funcional essencial ($C_f$):** $\frac{N_{\text{req. implementados}}}{N_{\text{req. essenciais}}} \times 100\%$ considerando projeção de letras/bíblias, importação de formatos padrão, transposição de cifras e salvamento/carga de agendas. | Razão (%) | **1:** $< 70\%$ · **2:** $70\text{–}84\%$ · **3:** $85\text{–}94\%$ · **4:** $95\text{–}99\%$ · **5:** $100\%$ | **4–5** ($\ge 95\%$) | Um software de projeção de cultos precisa cobrir integralmente o fluxo central (preparar agenda → importar/editar música → projetar ao vivo) sem obrigar o operador a alternar entre ferramentas externas. |
| **Correção Funcional** | **Taxa de exatidão nos algoritmos centrais ($E_c$):** $\frac{N_{\text{saídas exatas}}}{N_{\text{casos válidos e de fronteira}}} \times 100\%$ aplicada a transposição musical, parsing de arquivos/cifras e quebra/ajuste de fonte na tela. | Razão (%) | **1:** $< 85\%$ · **2:** $85\text{–}94\%$ · **3:** $95\text{–}98\%$ · **4:** $99\text{–}99{,}9\%$ · **5:** $100\%$ | **5** ($100\%$ em casos críticos) | Erros de letra cortada, cifra transposta incorretamente ou perda de versos aparecem imediatamente no telão para toda a plateia, prejudicando diretamente a condução musical e litúrgica. |
| **Apropriação Funcional** | **Adequação ao fluxo de culto ao vivo ($A_f$):** número máximo de ações (cliques/atalhos) para executar tarefas críticas (enviar slide ao vivo, limpar texto, avançar verso). | Razão (ações) | **1:** $> 5$ · **2:** $4\text{–}5$ · **3:** $3$ · **4:** $2$ · **5:** $1$ ação/atalho | **4–5** ($\le 2$ ações) | Durante apresentações ao vivo, músicas frequentemente mudam de ordem ou repetem refrões de improviso; o operador precisa responder instantaneamente. |

---

### 2.2 Eficiência de Desempenho

| Subcaracterística | Medida e Definição Operacional | Tipo de Escala | Escala de Avaliação (1 a 5) | Meta | Justificativa da Decisão |
|---|---|---|---|:---:|---|
| **Comportamento em Relação ao Tempo (Projeção)** | **Latência de troca de slide ($L_s$):** tempo decorrido entre o comando do operador e a renderização completa do novo texto no `DisplayCanvas` (percentil 95, em ms). | Razão (ms) | **1:** $> 500$ ms · **2:** $251\text{–}500$ ms · **3:** $101\text{–}250$ ms · **4:** $51\text{–}100$ ms · **5:** $\le 50$ ms | **4** ($\le 100$ ms) | Acima de 100 ms o atraso torna-se perceptível ao público e dessincroniza a letra projetada com o ritmo da banda/cantor. |
| **Comportamento em Relação ao Tempo (Importação)** | **Tempo de importação em lote ($T_{\text{imp}}$):** tempo total para importar 100 arquivos `.txt` com metadados e cifras (em ms). | Razão (ms) | **1:** $> 10\,000$ ms · **2:** $5\,001\text{–}10\,000$ ms · **3:** $2\,001\text{–}5\,000$ ms · **4:** $501\text{–}2\,000$ ms · **5:** $\le 500$ ms | **4** ($\le 2\,000$ ms) | Equipes frequentemente migram hinários inteiros de outros softwares; importações lentas bloqueiam a preparação do evento e induzem percepção de travamento. |
| **Utilização de Recursos** | **Consumo de memória RAM em operação contínua ($M_{\text{ram}}$):** pico de memória residente (RSS) durante 2h de projeção com agenda de 20 itens (em MB). | Razão (MB) | **1:** $> 2\,048$ MB · **2:** $1\,025\text{–}2\,048$ MB · **3:** $769\text{–}1\,024$ MB · **4:** $513\text{–}768$ MB · **5:** $\le 512$ MB | **4** ($\le 768$ MB) | Muitas igrejas operam em notebooks modestos (4–8 GB de RAM) rodando simultaneamente transmissão ao vivo (OBS) e áudio; o software não deve competir agressivamente por memória. |
| **Capacidade** | **Volume suportado na biblioteca de músicas ($V_{\text{bib}}$):** número máximo de músicas indexadas mantendo busca textual $\le 300$ ms. | Razão (músicas) | **1:** $< 500$ · **2:** $500\text{–}1\,999$ · **3:** $2\,000\text{–}4\,999$ · **4:** $5\,000\text{–}9\,999$ · **5:** $\ge 10\,000$ | **4** ($\ge 5\,000$) | Comunidades ativas acumulam milhares de músicas, traduções e versões ao longo de anos de uso sem degradação perceptível na busca. |

---

### 2.3 Compatibilidade

| Subcaracterística | Medida e Definição Operacional | Tipo de Escala | Escala de Avaliação (1 a 5) | Meta | Justificativa da Decisão |
|---|---|---|---|:---:|---|
| **Interoperabilidade** | **Taxa de fidelidade na importação/exportação de formatos externos ($F_{\text{int}}$):** $\frac{N_{\text{atributos preservados}}}{N_{\text{atributos presentes}}} \times 100\%$ para formatos abertos/comuns (`.txt` UTF-8/ISO-8859-1, ChordPro, OpenLyrics XML, `.qsch`). | Razão (%) | **1:** $< 70\%$ · **2:** $70\text{–}84\%$ · **3:** $85\text{–}94\%$ · **4:** $95\text{–}99\%$ · **5:** $100\%$ | **4–5** ($\ge 95\%$) | O Quelea é frequentemente adotado em substituição a softwares pagos (EasyWorship, OpenLP, ProPresenter); preservar acentuação, metadados e cifras elimina retrabalho manual. |
| **Coexistência** | **Operação simultânea com software de transmissão/múltiplos monitores ($C_{\text{coex}}$):** número de conflitos críticos de foco, áudio ou renderização ao rodar em paralelo com OBS/Zoom em configuração de 2 ou 3 telas. | Razão (conflitos/sessão) | **1:** $\ge 4$ · **2:** $3$ · **3:** $2$ · **4:** $1$ não-crítico · **5:** $0$ conflitos | **5** ($0$ conflitos) | É padrão atual projetar localmente no telão/palco enquanto outra janela compartilha vídeo/áudio para transmissão online; conflitos de janela derrubam a transmissão. |

---

### 2.4 Usabilidade

| Subcaracterística | Medida e Definição Operacional | Tipo de Escala | Escala de Avaliação (1 a 5) | Meta | Justificativa da Decisão |
|---|---|---|---|:---:|---|
| **Apreensibilidade** | **Tempo de conclusão da primeira agenda por operador iniciante ($T_{\text{apr}}$):** tempo para um voluntário sem treinamento prévio importar 1 música, montar uma agenda de 3 itens e projetar um slide (em minutos). | Razão (min) | **1:** $> 30$ min · **2:** $21\text{–}30$ min · **3:** $11\text{–}20$ min · **4:** $6\text{–}10$ min · **5:** $\le 5$ min | **4** ($\le 10$ min) | A operação do Quelea costuma ser feita em escala rotativa por voluntários não-técnicos; curva de aprendizado alta inviabiliza a adoção pela equipe. |
| **Proteção contra Erro do Usuário** | **Taxa de proteção em ações destrutivas ou de sobrescrita ($P_{\text{err}}$):** $\frac{N_{\text{ações protegidas por confirmação ou desfazer}}}{N_{\text{ações destrutivas mapeadas}}} \times 100\%$ (excluir música, fechar com agenda não salva, sobrescrever `.qsch`, limpar tela). | Razão (%) | **1:** $< 60\%$ · **2:** $60\text{–}79\%$ · **3:** $80\text{–}89\%$ · **4:** $90\text{–}99\%$ · **5:** $100\%$ | **5** ($100\%$) | Sob pressão durante eventos ao vivo, cliques acidentais são comuns; o software deve prevenir perda silenciosa de agendas e alterações. |
| **Operabilidade e Acessibilidade Visual** | **Conformidade de legibilidade na projeção ($L_{\text{vis}}$):** verificação de ajuste automático de fonte sem sobreposição/corte de texto e contraste mínimo WCAG AA ($\ge 4{,}5:1$) nos temas padrão. | Ordinal (1–5) | **1:** Texto corta/sobrepõe com frequência · **2:** Exige ajuste manual constante · **3:** Ajusta texto simples, falha em cifras/palavras longas · **4:** Ajusta texto, cifras e bíblia sem corte com contraste $\ge 4{,}5:1$ · **5:** Nível 4 + suporte completo a temas alto contraste/atalhos | **4** | O público lê a projeção a dezenas de metros de distância; qualquer texto truncado, minúsculo ou com baixo contraste compromete a acessibilidade de idosos e pessoas com baixa visão. |

---

### 2.5 Confiabilidade

| Subcaracterística | Medida e Definição Operacional | Tipo de Escala | Escala de Avaliação (1 a 5) | Meta | Justificativa da Decisão |
|---|---|---|---|:---:|---|
| **Maturidade / Estabilidade** | **Taxa de sessões sem encerramento inesperado ($S_{\text{est}}$):** $\frac{N_{\text{sessões de 2h sem crash/exceção fatal}}}{N_{\text{sessões executadas}}} \times 100\%$. | Razão (%) | **1:** $< 90\%$ · **2:** $90\text{–}94\%$ · **3:** $95\text{–}97\%$ · **4:** $98\text{–}99{,}4\%$ · **5:** $\ge 99{,}5\%$ | **5** ($\ge 99{,}5\%$) | Uma queda do software durante um evento ao vivo interrompe imediatamente a projeção diante de dezenas ou centenas de pessoas. |
| **Tolerância a Falhas** | **Taxa de tratamento gracioso de entradas inválidas ($T_{\text{falha}}$):** $\frac{N_{\text{entradas malformadas tratadas sem crash}}}{N_{\text{entradas inválidas testadas}}} \times 100\%$ (arquivos corrompidos, cifras malformadas como `"C/"`, diretórios vazios, ausência de monitor secundário). | Razão (%) | **1:** $< 70\%$ · **2:** $70\text{–}84\%$ · **3:** $85\text{–}94\%$ · **4:** $95\text{–}99\%$ · **5:** $100\%$ | **5** ($100\%$) | Arquivos importados da internet frequentemente contêm erros de formatação ou encoding inesperado; o sistema deve exibir feedback claro ou degradar suavemente sem lançar exceções não tratadas. |
| **Recuperabilidade** | **Tempo máximo de recuperação da projeção após falha ($RTO$):** tempo para reabrir o aplicativo e restaurar a última agenda ativa com auto-salvamento (em segundos). | Razão (s) | **1:** $> 120$ s (ou perda de dados) · **2:** $61\text{–}120$ s · **3:** $31\text{–}60$ s · **4:** $11\text{–}30$ s · **5:** $\le 10$ s | **4** ($\le 30$ s) | Caso ocorra queda de energia ou reinício do computador, o operador precisa retomar exatamente o ponto da agenda em poucos segundos sem perder a ordenação do culto. |

---

### 2.6 Segurança

| Subcaracterística | Medida e Definição Operacional | Tipo de Escala | Escala de Avaliação (1 a 5) | Meta | Justificativa da Decisão |
|---|---|---|---|:---:|---|
| **Integridade** | **Taxa de validação segura de arquivos importados ($I_{\text{arq}}$):** $\frac{N_{\text{vetores bloqueados}}}{N_{\text{vetores testados}}} \times 100\%$ contra *Zip Slip* (path traversal em `.zip`/`.qsch`), *XXE* em XML e corrupção silenciosa ao salvar agendas. | Razão (%) | **1:** $0\%$ · **2:** $1\text{–}49\%$ · **3:** $50\text{–}79\%$ · **4:** $80\text{–}99\%$ · **5:** $100\%$ | **5** ($100\%$) | Usuários compartilham pacotes `.qsch` e `.zip` entre igrejas por e-mail/mensageiros; extração sem validação de caminho ou XML inseguro permite sobrescrever arquivos fora da pasta temporária. |
| **Confidencialidade e Autenticidade (Servidores Locais)** | **Proteção de acesso ao controle remoto e exposição de informações ($S_{\text{rem}}$):** exigência de autenticação forte no servidor de controle remoto web + ausência de vazamento de stack traces/debug em produção (0 vulnerabilidades/hotspots não revisados no SonarQube). | Ordinal (1–5) | **1:** Sem senha e vulnerabilidades críticas · **2:** Senha fraca/texto plano ou vulnerabilidades altas · **3:** Autenticação ativa, apenas hotspots baixos · **4:** Autenticação segura + 0 vulnerabilidades + logs sanitizados · **5:** Nível 4 + TLS/token temporário e bloqueio por tentativas | **4** | O servidor de controle remoto opera na rede Wi-Fi local (frequentemente aberta ao público da igreja); sem controle adequado, terceiros podem alterar o que aparece no telão ao vivo. |

---

### 2.7 Manutenibilidade

| Subcaracterística | Medida e Definição Operacional | Tipo de Escala | Escala de Avaliação (1 a 5) | Meta | Justificativa da Decisão |
|---|---|---|---|:---:|---|
| **Testabilidade (Estrutural)** | **Cobertura de arestas (Branches — JaCoCo) em módulos críticos ($C_{\text{branch}}$):** $\frac{N_{\text{arestas cobertas}}}{N_{\text{arestas totais}}} \times 100\%$. | Razão (%) | **1:** $< 40\%$ · **2:** $40\text{–}59\%$ · **3:** $60\text{–}79\%$ · **4:** $80\text{–}89\%$ · **5:** $\ge 90\%$ | **4** ($\ge 80\%$) | Garante que decisões lógicas complexas (parsers, transposição, cálculos de layout e persistência) sejam exercitadas nos ramos verdadeiro e falso, reduzindo regressões em software *open source* mantido por voluntários. |
| **Testabilidade (Baseada em Defeitos)** | **Escore de mutação (PITest) em módulos críticos ($E_{\text{mut}}$):** $\frac{N_{\text{mutantes mortos}}}{N_{\text{mutantes gerados não-equivalentes}}} \times 100\%$. | Razão (%) | **1:** $< 40\%$ · **2:** $40\text{–}59\%$ · **3:** $60\text{–}79\%$ · **4:** $80\text{–}89\%$ · **5:** $\ge 90\%$ | **4** ($\ge 80\%$) | Cobertura estrutural isolada não garante qualidade das asserções; o escore de mutação assegura que os testes realmente detectam falhas sutis injetadas na lógica. |
| **Analisabilidade e Modificabilidade** | **Densidade de problemas de inspeção estática e complexidade ($D_{\text{sonar}}$):** quantidade de issues de confiabilidade/segurança e índice de complexidade cognitiva por método (SonarQube). | Ordinal (1–5) | **1:** Bugs/Vulnerabilities Blocker/High; Complexidade Cognitiva $> 35$ · **2:** Bugs Medium; Complexidade $26\text{–}35$ · **3:** 0 Blocker/High; Complexidade $16\text{–}25$ · **4:** 0 Bugs/Vulnerabilities; Complexidade $\le 15$ · **5:** Nível 4 + 0 Code Smells e cobertura $\ge 85\%$ | **4** | O Quelea é um projeto comunitário com múltiplos contribuidores assíncronos; baixa complexidade cognitiva e ausência de code smells reduzem o custo de revisão e correção de bugs. |
| **Modularidade** | **Isolamento de dependências para teste unitário ($M_{\text{iso}}$):** capacidade de instanciar e testar classes de domínio/serviço sem inicializar interface gráfica (`Stage`/JavaFX) ou estado global (`QueleaApp`). | Ordinal (1–5) | **1:** Totalmente acoplado a singletons/UI · **2:** Exige JavaFX real para lógica pura · **3:** Testável apenas com mock estático pesado · **4:** Injeção de dependências na maioria dos serviços · **5:** Separação estrita entre domínio puro e camada JavaFX | **4** | Reduz o acoplamento observado em sistemas desktop legados, acelerando a suíte unitária e facilitando a evolução independente de UI e regras de negócio. |

---

### 2.8 Portabilidade

| Subcaracterística | Medida e Definição Operacional | Tipo de Escala | Escala de Avaliação (1 a 5) | Meta | Justificativa da Decisão |
|---|---|---|---|:---:|---|
| **Adaptabilidade** | **Paridade funcional entre sistemas operacionais ($P_{\text{so}}$):** $\frac{N_{\text{funcionalidades equivalentes nos 3 SOs}}}{N_{\text{funcionalidades totais}}} \times 100\%$ considerando Windows, Linux e macOS (incluindo detecção de múltiplos monitores, atalhos e diálogos de sobrescrita). | Razão (%) | **1:** $< 70\%$ · **2:** $70\text{–}84\%$ · **3:** $85\text{–}94\%$ · **4:** $95\text{–}99\%$ · **5:** $100\%$ | **4–5** ($\ge 95\%$) | Como software livre multiplataforma em Java/JavaFX, o Quelea precisa oferecer experiência consistente independentemente do SO adotado pela instituição. |
| **Instalabilidade** | **Taxa de sucesso na instalação padrão sem configuração manual extra ($I_{\text{inst}}$):** $\frac{N_{\text{instalações funcionais no 1º uso}}}{N_{\text{ambientes limpos testados}}} \times 100\%$ (JRE/JavaFX empacotados, sem exigir configuração manual de variáveis de ambiente). | Razão (%) | **1:** $< 70\%$ · **2:** $70\text{–}84\%$ · **3:** $85\text{–}94\%$ · **4:** $95\text{–}99\%$ · **5:** $100\%$ | **5** ($100\%$) | Usuários finais em igrejas normalmente não sabem instalar JDK ou configurar bibliotecas nativas manualmente; o instalador deve funcionar prontamente após o download. |
| **Substituibilidade** | **Facilidade de migração a partir de concorrentes ($S_{\text{mig}}$):** número de formatos de bibliotecas concorrentes importáveis nativamente sem conversão manual prévia (OpenLyrics, EasyWorship, OpenLP, OpenSong, texto plano, PowerPoint/PDF). | Razão (formatos) | **1:** $0\text{–}1$ · **2:** $2$ · **3:** $3\text{–}4$ · **4:** $5\text{–}6$ · **5:** $\ge 7$ formatos | **4** ($\ge 5$ formatos) | Reduz a barreira de troca para equipes que já possuem centenas ou milhares de músicas cadastradas em outros softwares de projeção. |

---

## 3. Rastreabilidade entre Metas ISO/IEC 25010 e Verificação no Trabalho

| Característica ISO/IEC 25010 | Como é verificada no trabalho |
|---|---|
| **Adequação Funcional** | Testes unitários funcionais (equivalência, valor limite, tabela de decisão), integração e E2E desktop (TestFX). |
| **Eficiência de Desempenho** | Teste de requisito não funcional de desempenho (`PlainTextImportSystemTest`: lote de 100 músicas `.txt` com meta $< 2\,000$ ms). |
| **Compatibilidade** | Testes de integração de encoding real (UTF-8 / `juniversalchardet`), extração `.zip`, XML e persistência `.qsch`. |
| **Usabilidade** | Testes E2E desktop com TestFX validando fluxo real de telas, botões desabilitados/habilitados e cancelamento seguro. |
| **Confiabilidade** | Testes de entradas inválidas/fronteira, propagação controlada de `IOException` e verificação de falhas reais (sem `ignoreFailures`). |
| **Segurança** | Inspeção estática no SonarQube (Security / Reliability / Hotspots — ex.: remoção de `printStackTrace` e tratamento de `InterruptedException` em `ImportDialog`). |
| **Manutenibilidade** | JaCoCo ($\ge 80\%$ em todas-arestas), PITest ($\ge 80\%$ de escore de mutação), isolamento com Mockito e redução de issues no SonarQube. |
| **Portabilidade** | Uso de caminhos independentes de SO (`Path`/`@TempDir`), comportamento multiplataforma (ex.: tratamento Linux vs. Windows em `ScheduleSaver`) e build reproduzível via Gradle/Docker. |
