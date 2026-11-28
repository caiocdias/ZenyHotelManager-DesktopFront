# M7 E18 — Correções da verificação de 28/11 — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** antes da tag de inauguração, o app só manda a senha por `http://` para endereço da rede local, o fechamento do dia não é cancelado em silêncio ao trocar de área, a data operacional nova aparece para quem não tem `endofday.runs.read`, a derivação não lê `0.500` como R$ 500, a lista de tarefas mantém as páginas carregadas ao recarregar sozinha, e o roteiro de inauguração e o `Zeny.cmd` cobrem as lacunas achadas.

**Architecture:** três fatias independentes, sem interface entre elas. A fatia 1 (conexão) põe a regra do `http://` no `ServerUrl` do `core`, de onde o login, o resolvedor do endereço inicial e o `demo-seed` já leem, com o motivo da recusa para a mensagem do login; junto vão o `Zeny.cmd`, o roteiro e o pedido `PF-09`. A fatia 2 tira a escrita do fechamento do escopo da área (`rememberCoroutineScope` de `EndOfDayArea`) e a põe num escopo e num estado que vivem enquanto a sessão vive, para o resultado (ou o resultado desconhecido) estar lá ao voltar. A fatia 3 faz a casca reler a data operacional ao entrar numa área e quando a governança vê tarefa de data mais nova, e corrige os dois Menores (derivação e paginação).

**Tech Stack:** Kotlin, Compose Multiplatform, kotlinx.coroutines, JUnit 5; `cmd` do Windows e bash para os testes de `tests/`; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E18 — Correções da verificação de 28/11" (cópia em `etapa.md` do workspace); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2 e §6.3 (a §6.3, linha 61, já diz "`http://` segue aceito para a rede local"); ADR 0004 (endereço configurável). Procedimento do servidor (só leitura): `/home/caio/repos/ZenyHotelManager/docs/operacao/implantacao.md`, `checklist-inauguracao-minima.md` e `backup-e-restauracao.md`.

**Riscos:** autenticação ou autorização (a senha e os tokens só saem por `http://` para endereço privado; nenhum caminho deixa um host público passar em claro); concorrência (a escrita do fechamento sobrevive ao fim do escopo da área, sem disparar duas vezes nem perder o resultado; a releitura da data e a página da lista não sobrescrevem um valor mais novo com uma resposta velha); parsing de entrada externa não confiável (o endereço vem do campo, das preferências, da variável `ZENY_SERVER_URL` e do `.env`; o host é classificado pelo texto, sem DNS, e nome que só parece privado é recusado; o valor digitado da derivação).

## Fatos do código, conferidos em 2026-11-28

- `ServerUrl.parse` (`core/src/main/kotlin/com/zeny/desktop/core/config/ServerUrl.kt:15-28`) aceita `http` e `https` para qualquer host. É usado por `LoginState.kt:64,101` (mensagem `INVALID_SERVER`, linha 15, e `SERVER_WITH_PATH`, linha 16, escolhida na linha 132), por `ServerUrlResolver.kt:20-23` (valor salvo, `ZENY_SERVER_URL`, `.env`, padrão `http://localhost:8088`) e por `demo-seed/.../cli/SeedArgs.kt:158`.
- `EndOfDayArea` (`app/.../endofday/EndOfDayScreen.kt:76-`) cria `val scope = rememberCoroutineScope()` (linha 87) e as escritas correm nele (`EndOfDayWrites.kt:100-125`, `confirmStart` e `resume`). Sair da área cancela o `scope.launch` com a chamada em voo, e o `EndOfDayWrites` (com `message`) some junto. O resultado desconhecido já existe: `classifyWriteFailure` → aviso para conferir e releitura da lista e da execução (doc de `EndOfDayWrites`, linhas 44-60).
- `ShellState` relê a data operacional do topo (`refreshBusinessDate`, linha 205) só pelo tópico do fechamento (`listenEndOfDay`, linha 254), que exige `endofday.runs.read`; `select(area)` (linha 226) não relê nada.
- `HousekeepingTasksState`: o evento de tarefa de outra data é descartado (`task.date != day`, linha 379); `refresh()` (linha 212) relê com `keep = true`, mas `read` (linhas 257-300) troca `shown` só pela primeira página (`PAGE_LIMIT = 50`), e as páginas a mais somem.
- `RatePlanDerivationState.kt:25`: `AMOUNT_FORMAT` aceita `0.500` como milhar (`\d{1,3}(?:\.\d{3})+`), e o valor vira 500.
- `tools/prod-package/Zeny.cmd` tem só `start "" javaw -jar "%~dp0app\zeny-desktop.jar"`. Testes que o leem: `tests/test_prod_package.sh` e `tests/test_prod_package_ataque.sh`; o roteiro: `tests/test_roteiro_inauguracao.sh`.
- O procedimento do servidor não cobre limpar ou recriar o banco da VPS depois do ensaio geral nem a data operacional da abertura real: o `backup-e-restauracao.md` (linha 198) só diz que o `db-data` antigo "só se apaga com decisão consciente". Isso vira o pedido `PF-09` (o último em `docs/pedidos-servidor.md` é o `PF-08`).

## Global Constraints

- `http://` aceito só para host `localhost`, IPv4 literal em `127.0.0.0/8`, `10.0.0.0/8`, `172.16.0.0/12` ou `192.168.0.0/16`, e nome terminado em `.local` (sem diferenciar maiúsculas). Qualquer outro host com `http://` é recusado, sem resolver DNS. `https://` segue aceito para qualquer host, com e sem porta. As demais regras do `ServerUrl` (porta 1–65535, sem query, fragmento, userinfo; caminho recusado pelo login) não mudam.
- Mensagem fixa da recusa do `http://` público (texto exato): `Endereço sem criptografia fora da rede local. Use https://endereço.`
- A mensagem `INVALID_SERVER` (`Endereço inválido. Use https://endereço ou http://endereço:porta.`) e a `SERVER_WITH_PATH` não mudam.
- O fechamento do dia leva uma `Idempotency-Key` por intenção (uma confirmação ou um clique em "Retomar") e nunca sai duas vezes pela mesma intenção, nem ao voltar à área.
- Segredos: senha, PIN, tokens e URL assinada nunca em log, mensagem ou disco (design §6.2). A URL digitada não vai para log.
- Nenhuma dependência nova. UI e docs em pt-BR; código e identificadores em inglês.
- Verificação da tarefa: `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, um trio por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`); script ou doc: `bash tests/run.sh tests/<arquivo>.sh`. Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera. "daemon disappeared": repita uma vez.
- O servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura. Nunca `git clean` no checkout principal.
- Arquivos de teste com commit `Soul: testador` (os `*AtaqueTest*`, `tests/*_ataque.sh`) só o testador altera; o desenvolvedor para com DONE_WITH_CONCERNS se precisar mexer num deles.

## Review Focus

1. **Endereços na borda da faixa privada:** `http://172.15.0.1`, `http://172.32.0.1`, `http://192.169.0.1` e `http://11.0.0.1` recusados; `http://172.16.0.1`, `http://172.31.255.255` e `http://127.8.9.10:8088` aceitos. Teste na Task 1 (`privateRangeBoundaries`).
2. **Host que parece privado mas não é:** `http://localhost.exemplo.com`, `http://192.168.0.10.exemplo.com`, `http://exemplo.local.com.br` e `http://10.0.0.1.nip.io` recusados; `http://RECEPCAO.LOCAL:8088` aceito. Teste na Task 1 (`lookalikeHostsAreRefused`).
3. **Valor salvo antigo com `http://` público:** o resolvedor não o usa como endereço inicial (cai na próxima fonte), e o login mostra a mensagem do `http://` ao tentar com ele. Teste na Task 1 (`savedPublicHttpIsNotUsed`).
4. **Voltar à área do fechamento duas vezes, ou com o fechamento ainda em voo:** nada sai de novo; o botão continua ocupado até a resposta, e a mensagem do resultado aparece uma vez. Teste na Task 2 (`returningWhileInFlightDoesNotResend`).
5. **Resposta velha da data operacional:** uma releitura ao entrar na área que chega depois de uma mais nova (do tópico ou da tarefa) não volta a data. Teste na Task 3 (`staleBusinessDateReadDoesNotWin`).

## Revisão de arquitetura

**Dispensada** (orquestrador, 2026-11-28). Conferido: a etapa não cria nem contraria ADR ou ARCHITECTURE (o ADR 0004 fixa o campo e a ordem do endereço inicial, sem regra de esquema; a §6.3 do design já diz "`http://` segue aceito para a rede local", que a Task 1 torna efetivo); não quebra contrato publicado (nenhuma operação, campo ou formato persistido muda; o `ServerUrl` só fica mais restrito, e o valor salvo antigo com `http://` público cai na próxima fonte, Review Focus 3); sem migração destrutiva; sem mudança de fronteira de módulo ou serviço (a regra fica no `core`, onde o `ServerUrl` já está; o fechamento e a data seguem no `app`); sem peça nova de runtime. A `revisor-seguranca` confere a dispensa contra o diff na revisão final.

### Task 1: `http://` só na rede local, `Zeny.cmd` e roteiro de inauguração

**Objetivo:** a senha nunca sai em claro para um host público: o `ServerUrl` recusa `http://` fora da rede local e o login explica por quê; o `Zeny.cmd` e o roteiro cobrem o que a verificação achou.

**Critérios de aceite:**
- `http://192.168.0.10:8088` e `http://localhost:8088` aceitos, `http://hotel.exemplo.com` recusado com `Endereço sem criptografia fora da rede local. Use https://endereço.`, e `https://hotel.exemplo.com` e `https://hotel.exemplo.com:8443` aceitos — `./gradlew :core:test --tests '*ServerUrl*' :app:test --tests '*LoginState*'` (testes `privateHttpIsAccepted`, `publicHttpIsRefusedWithTheMessage`, `httpsStaysAccepted`, `privateRangeBoundaries`, `lookalikeHostsAreRefused`, `savedPublicHttpIsNotUsed`).
- `demo-seed` inalterado: `--server http://localhost:8088` continua aceito — `./gradlew :demo-seed:test --tests '*SeedArgs*'`.
- `Zeny.cmd` procura o `javaw.exe` nesta ordem e usa o primeiro que existir: (1) o de um JDK 25 instalado pelo Temurin (`%ProgramFiles%\Eclipse Adoptium\jdk-25*\bin\javaw.exe`, o que o `LEIA-ME.md` manda instalar); (2) `%JAVA_HOME%\bin\javaw.exe`; (3) o `javaw` do `PATH` (`where javaw`). Sem nenhum, mostra em pt-BR "Java não encontrado. Instale o JDK 25 (Eclipse Temurin 25) conforme o LEIA-ME.md e abra o Zeny de novo." e espera uma tecla (`pause`), sem fechar calado. Sem comparar versão em `cmd` — `bash tests/run.sh tests/test_prod_package.sh` (asserções sobre o texto do `Zeny.cmd`: o caminho do Temurin 25 antes de `JAVA_HOME`, `JAVA_HOME` antes do `PATH`, a mensagem, o `pause` e o `start ""` com o `javaw` achado e `-jar "%~dp0app\zeny-desktop.jar"`).
- `docs/demo/roteiro-inauguracao.md` traz, cada um com título ou linha própria: plano B se E05, E07 ou E17 não fecharem (o que o hotel faz no dia sem essa tela ou carga); limpar ou recriar o banco da VPS depois do ensaio geral e a data operacional que ela deve ter na abertura real, remetendo a `docs/operacao/implantacao.md` do servidor e ao `PF-09`; em "Problemas comuns", o mapa que não atualiza (SSE no proxy) e a troca do JAR numa versão nova; na seção 5, como outra pessoa muda o status da UH (em qual tela e com qual permissão); na seção 11, o que fazer com pendência da FNRH que não se resolve; e, em "Problemas comuns", a nova mensagem do `http://` — `bash tests/run.sh tests/test_roteiro_inauguracao.sh` (asserções novas por item).
- `docs/pedidos-servidor.md` ganha a linha `PF-09` (procedimento para limpar o banco da VPS depois do ensaio geral e fixar a data operacional da abertura), `aberto`, no formato das linhas `PF-01`–`PF-08` — inspeção do diff.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/config/` (`ServerUrl.kt`), `core/src/test/.../config/`, `app/src/main/kotlin/com/zeny/desktop/app/login/` (`LoginState.kt`), `app/src/test/.../login/`, `demo-seed/src/test/.../cli/` (só se um teste usar host público com `http://`), `tools/prod-package/Zeny.cmd`, `tools/prod-package/LEIA-ME.md` (a linha do Java, se mudar), `tests/test_prod_package.sh`, `tests/test_roteiro_inauguracao.sh`, `docs/demo/roteiro-inauguracao.md`, `docs/pedidos-servidor.md`.

**Tamanho:** ~50 min; 4 arquivos de produção (`ServerUrl.kt`, `LoginState.kt`, `Zeny.cmd`, `LEIA-ME.md`) mais os 2 documentos.

**Depende de:** nenhuma.

**Interfaces:**
- Produces (no `core`, `com.zeny.desktop.core.config`):
  - `enum class ServerUrlProblem { MALFORMED, PLAIN_HTTP_OUTSIDE_LAN }`;
  - `ServerUrl.check(raw: String?): ServerUrlProblem?` — `null` quando o endereço é estruturalmente válido e não é `http://` fora da rede local. `parse(raw)` segue estrutural, sem mudança. A regra vale onde o endereço entra para levar credencial: o `LoginState` (entrar e testar) e o `ServerUrlResolver` (valor inicial: candidato com `check != null` é pulado). O `demo-seed` fica fora (ferramenta de desenvolvimento, fora do pacote de produção). `http://[::1]` (loopback IPv6) é aceito como o `localhost`. (Ruling R3 e R4 do ledger, depois do BLOCKED da primeira rodada: a regra no `parse` quebrava ~120 arquivos de teste.)
- Consumes: nada de outra fatia. O `LoginState` mostra a mensagem fixa quando `check` devolve `PLAIN_HTTP_OUTSIDE_LAN` e mantém `INVALID_SERVER` para `MALFORMED`.

### Task 2: Fechamento do dia que sobrevive à troca de área

**Objetivo:** trocar de área durante "Fechar o dia" (ou "Retomar") não cancela a chamada nem perde o resultado: ao voltar, a aba "Execuções" mostra a execução e a mensagem do resultado ou, se a chamada não chegou a uma resposta, o aviso de resultado desconhecido, sem reenviar.

**Critérios de aceite:**
- Com a escrita em voo, sair da área (o escopo da área é cancelado) não cancela a chamada; ao voltar, a resposta está aplicada (execução aberta, `message` como sem a troca) — `./gradlew :app:test --tests '*EndOfDay*'` (teste `leavingTheAreaKeepsTheStartResult`).
- Se a chamada termina com falha de resultado desconhecido (`classifyWriteFailure`), o aviso para conferir aparece ao voltar e a lista é relida — teste `leavingTheAreaKeepsTheUnknownOutcome`.
- O mesmo para "Retomar" — teste `leavingTheAreaKeepsTheResumeResult`.
- Voltar à área com a escrita em voo não reenvia nem abre nova confirmação; `busy` continua verdadeiro até a resposta; cada intenção sai uma vez, com a mesma `Idempotency-Key` — teste `returningWhileInFlightDoesNotResend`.
- Fim da sessão (logout ou troca de sessão) encerra o escopo das escritas; nada da sessão anterior aparece na seguinte — teste `sessionEndDropsThePendingWrite`.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/endofday/` (`EndOfDayScreen.kt`, `EndOfDayWrites.kt`, e onde o estado passar a morar), o ponto da casca que já guarda estado por sessão (`app/.../shell/`), `app/src/test/.../endofday/`.

**Tamanho:** ~50 min; até 4 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces:**
- Produces: nada que outra fatia consuma. O desenvolvedor escolhe onde as escritas passam a viver (um escopo e um `EndOfDayWrites` por sessão, criados fora de `EndOfDayArea` e encerrados no fim da sessão), seguindo o padrão que a casca já usa para estado por sessão; a área só observa.
- Consumes: nada de outra fatia.

### Task 3: Data operacional sem `endofday.runs.read`, derivação e paginação

**Objetivo:** quem não tem `endofday.runs.read` (a Governanta) vê a data nova depois da virada, ao entrar numa área ou quando chega tarefa de data mais nova, e não publica o plano de um dia já fechado; e os dois Menores somem.

**Critérios de aceite:**
- Usuário sem `endofday.runs.read`: ao selecionar uma área, a casca relê a data operacional e mostra a nova — `./gradlew :app:test --tests '*ShellState*'` (teste `selectingAnAreaRereadsTheBusinessDate`).
- Usuário sem `endofday.runs.read`: na governança, um evento de tarefa com `date` mais nova que a mostrada faz a casca e a lista relerem a data operacional; a lista passa à data nova e o plano do dia antigo não é publicado — `./gradlew :app:test --tests '*HousekeepingTasks*'` (testes `newerTaskDateRereadsTheBusinessDate` e `planOfAClosedDayIsNotPublished`).
- Uma releitura velha da data não sobrescreve uma mais nova — teste `staleBusinessDateReadDoesNotWin` (em `*ShellState*`).
- `0.500` não vira 500: é recusado no campo de valor fixo (formato inválido); `1.500` continua 1500, `0,50` continua 0.50, e `500` continua 500 — `./gradlew :app:test --tests '*RatePlanDerivation*'` (teste `leadingZeroThousandsIsRefused`).
- A recarga automática (`refresh` com `keep = true`, disparada por evento) mantém tantas tarefas quanto estavam à vista (relê as páginas até cobrir a quantidade mostrada, ou até acabar), sem voltar às primeiras 50 — teste `autoRefreshKeepsTheLoadedPages`.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/shell/` (`ShellState.kt`), `app/src/main/kotlin/com/zeny/desktop/app/housekeeping/` (`HousekeepingTasksState.kt` e o estado que publica o plano, se for outro), `app/src/main/kotlin/com/zeny/desktop/app/management/RatePlanDerivationState.kt`, os testes correspondentes em `app/src/test/`.

**Tamanho:** ~55 min; até 5 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces:**
- Produces: nada que outra fatia consuma. A governança avisa a casca da data mais nova por um callback `onNewerBusinessDate: () -> Unit` (ligado a `ShellState.refreshBusinessDate`), ou pelo mecanismo que a casca já usa para falar com as áreas — o desenvolvedor escolhe o que já existir.
- Consumes: nada de outra fatia.

## Interfaces

Sem interface entre as fatias. A única interface pública nova é a do `core` (Task 1): `ServerUrlProblem` e `ServerUrl.check(raw: String?): ServerUrlProblem?`.
