# M7 E12 — Impressoras, agentes e fila de impressão — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` com TDD; os passos ficam com ele.

**Goal:** o administrador cadastra agentes de impressão (token exibido uma vez) e impressoras, acompanha a fila de jobs, e as três telas de documento (ficha, confirmação e extrato) ganham "Enviar à impressora do hotel".

**Architecture:** uma fachada nova no `core` (a única porta para o `sdk`, ADR 0008): `PrintingFacade`, sobre o `PrintingApi` gerado, com as operações de agentes, impressoras, jobs e os três `POST …/print`. No `app`, a seção "Impressão" da "Gestão" (abas "Agentes", "Impressoras" e "Fila"), nos padrões dos cadastros da E01 a E10 (`RegistryVersion`, `SaveFailure`, `FieldInput`, `ExtensibleEnumLabels`, `CursorPager`), e a ação "Enviar à impressora do hotel" no diálogo de documento compartilhado (`reception/RegistrationCardDialog.kt` e `RegistrationCardState.kt`, usados pela ficha, pela confirmação e pelo extrato). Nada muda no `sdk`, no `design` nem no `demo-seed`.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml` (pin `c942a356df5f`), Ktor `MockEngine` nos testes do `core`, testes de estado e de UI Compose no `app`.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E12 — Impressoras, agentes e fila de impressão" (no workspace, `etapa.md`), o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md`, §6.2 e §7, e o ADR 0009 (`docs/adr/0009-documentos-pdf-e-impressao.md`). Contrato: `api/openapi.yaml`, tag `Printing` (linhas ~9085–9660) e os três `…/print` (`printRegistrationCard`, `printReservationConfirmation`, `printFolioStatement`).

**Riscos:** dado pessoal ou segredo (o token do agente, na criação e na troca); concorrência (`PUT /printers/{id}` com `If-Match` e `412`; o duplo clique em criar agente, que não tem `Idempotency-Key`).

> Não entram em `Riscos:` (ruling do orquestrador): autorização. O front não implementa regra de acesso; mostra seções e ações pelas permissões efetivas (ADR 0013) e trata o `403`. Nenhuma fatia é crítica.

## Revisão de arquitetura

Dispensada. Conferido: a etapa não cria nem contraria ADR (executa a decisão 3 do ADR 0009 e aplica os ADRs 0008, 0013, 0014 e 0016 como os cadastros anteriores), não quebra contrato público (só consome operações do pin), não faz migração, não muda fronteira de módulo (a fachada fica no `core`, as telas no `app`, o diálogo de documento continua no `app`) e não traz peça nova de runtime (o agente de impressão segue fora do desktop, ADR 0009 e design §2).

## Global Constraints

- Nada de JSON ou `code` cru na tela. Enum extensível desconhecido (`PrinterResponse.kind`, `PrintJobResponse.status`) aparece como "Outro (VALOR)" (`ExtensibleEnumLabels`), sem quebrar. Rótulos: `THERMAL_ESCPOS` → "Térmica (ESC/POS)", `A4_PDF` → "A4 (PDF)"; `PENDING` → "Pendente", `SENT` → "Enviado ao agente", `PRINTED` → "Impresso", `FAILED` → "Falhou". `documentType` conhecido com rótulo pt-BR ("Ficha de registro", "Confirmação da reserva", "Extrato da conta", pelos valores que o servidor grava — conferir em `/home/caio/repos/ZenyHotelManager/src/main/kotlin/com/zeny/hotel/printing/`, só leitura), o desconhecido como "Outro (VALOR)".
- Permissões efetivas da casca (ADR 0013), com o servidor decidindo e o `403` tratado em pt-BR: `printing.agents.manage` (agentes; criar, alterar e desativar impressoras) e `printing.jobs.read` (listar e consultar impressoras, fila). A seção "Impressão" aparece com qualquer uma das duas e passa a abrir a área "Gestão".
- **Token do agente (segredo):** vem só no corpo da resposta de `createPrintAgent` e `rotatePrintAgentToken`. Aparece uma única vez, num diálogo com o aviso "Guarde este token agora: ele não aparece de novo" e "Copiar" por ação explícita (com o aviso de que vai para a área de transferência). Fechar o diálogo apaga o token do estado. Nunca em log, `toString`, preferências, disco nem campo pré-preenchido; `PrintAgentTokenResponse` não sai do `core` com o token num tipo cujo `toString` o mostre.
- `createPrintAgent` não tem `Idempotency-Key` (o contrato: repetir cria outro agente). O botão manda uma requisição por intenção (duplo clique = uma requisição) e, na falha de rede, não repete sozinho: mostra "Não foi possível confirmar o cadastro; confira a lista antes de tentar de novo" e relê a lista.
- `rotatePrintAgentToken` pede confirmação ("O token atual deixa de valer na hora"); cancelar não envia nada. Desativar agente e impressora pede confirmação.
- `PUT /printers/{id}` com o `ETag` do `GET` no `If-Match`; `412` relê o formulário e avisa "A impressora mudou; relida". ADR 0016: nome, endereço e agente vão com o valor lido quando a tela não os muda; o `kind` não vai (não muda depois da criação). ADR 0014: o `kind` vai sempre explícito na criação.
- Validação local antes da rede, pelo contrato: nome do agente e da impressora com 1 a 100 caracteres, sem controle; endereço com 1 a 255, sem controle nem espaço (exemplo `tcp://10.0.0.5:9100`); o agente da impressora escolhido entre os ativos.
- Envio de documento: `POST …/print` com `{printerId}` de uma impressora ativa de `GET /api/v1/printers` e uma `Intent` (`core/.../http/Intent.kt`) por intenção: repetir depois de erro de rede reaproveita a mesma `Idempotency-Key`; uma nova escolha de impressora ou um novo envio depois do sucesso é outra intenção. O extrato envia a mesma `audience` do PDF aberto.
- Cadastros são desativados, não apagados (não há `reactivate` no contrato para agentes nem impressoras).
- `APPROVAL_REQUIRED` passa pelo diálogo do M1, se vier.
- Fora de escopo: `/api/v1/print-agents/me/*` (o `core` não as chama; nota da M0 E02, ruling R4) e o `POST /api/v1/print-jobs` manual (ruling do plano: exige `printing.jobs.manage` e conteúdo base64 arbitrário; os documentos do hotel já chegam à fila pelas três telas; fica listado no handoff como sem tela, para o gate E11).
- O servidor é só leitura; o commit fixado não muda. UI em pt-BR, código e identificadores em inglês.
- Verificação da tarefa, por módulo tocado: `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, e no `app` também `:app:detektMain :app:detektTest`. Todo comando com `timeout` (Gradle: `timeout 1800`); nenhum laço de espera. Nunca `./gradlew --stop`.

## Review Focus

1. O token nunca sobra: depois de fechar o diálogo, o estado não guarda o token; ele não aparece no `toString` do estado nem da resposta, nem em log ou preferências (teste com `java.util.prefs` real e captura do log, como o `FnrhSettingsStateTest.secretsNeverReachLogsOrPreferences`).
2. Duplo clique em "Cadastrar agente" e em "Trocar token" manda uma requisição só; a falha de rede no cadastro não repete sozinha.
3. Sem nenhuma impressora ativa, sem `printing.jobs.read`, ou com a leitura das impressoras falhando, "Enviar à impressora do hotel" não aparece (ou aparece desabilitada com o motivo, na falha) e a impressão local continua igual.
4. Um job `PENDING` na fila diz que espera o agente ("Aguardando o agente de impressão"); sem agente, ele fica assim para sempre, e a tela não sugere erro.
5. `412` na alteração de impressora relê e avisa; `PRINTER_INACTIVE` e `UNKNOWN_PRINTER` no envio de documento aparecem em pt-BR e relêem as impressoras ativas.

Cada linha tem o teste na fatia dona (Critérios de aceite abaixo).

---

### Task 1: `PrintingFacade` e Gestão → Impressão → Agentes

**Objetivo:** a fachada do `core` para todas as operações de impressão que a etapa usa, e a seção "Impressão" da "Gestão" com a aba "Agentes": lista (nome, ativo, "visto por último" ou "Nunca conectado"), cadastro, troca de token e desativação, com o token exibido uma vez.

**Critérios de aceite:**
- Fachada `PrintingFacade` (`core/.../facade/PrintingFacade.kt`, exposta como `ZenyCore.printing`, com `sdkApis.printing: PrintingApi`): agentes (`agents()`, `agent(id)`, `createAgent(name)`, `rotateToken(id)`, `deactivateAgent(id)`), impressoras (`printers()`, `printer(id)` com o `ETag`, `createPrinter(...)`, `updatePrinter(id, ..., ifMatch)`, `deactivatePrinter(id)`), fila (`jobs(status?, printerId?, cursor?)` com `nextCursor`) e documentos (`printRegistrationCard(reservationId, printerId, intent)`, `printConfirmation(reservationId, printerId, intent)`, `printStatement(folioId, audience, printerId, intent)`, devolvendo o `printJobId`). Os `print*` exigem `Intent` e mandam o `Idempotency-Key` dela. Validação local (nome, endereço) com `LocalValidationException`, sem rede. Teste: `PrintingFacadeTest` (`documentPrintSendsIdempotencyKeyAndPrinterId`, `sameIntentReusesTheKey`, `statementSendsAudience`, `updateSendsIfMatchWithoutKind`, `jobsFiltersGoInTheQuery`, `invalidNameOrAddressIsRefusedBeforeNetwork`, `createAgentSendsNoIdempotencyKey`).
- Token (Review Focus 1): o tipo que leva o token (`IssuedAgentToken` ou equivalente) tem `toString` sem o token. Teste: `PrintingFacadeTest.issuedTokenToStringHidesTheToken`.
- Aba "Agentes" (`app/.../management/PrintAgentsState.kt` e `PrintAgentsScreen.kt`, porta `PrintingSource` em `PrintingSource.kt` ligada em `session/ServerConnection.kt`): criar e trocar token abrem o diálogo do token com "Copiar" (pela área de transferência só no clique) e o aviso; fechar apaga o token do estado. Teste: `PrintAgentsStateTest` (`createShowsTokenOnceAndCloseClearsIt`, `rotateAsksConfirmationAndCancelSendsNothing`, `tokenNeverReachesLogsOrPreferences`, `stateToStringHidesTheToken`).
- Duplo clique e falha de rede (Review Focus 2): `PrintAgentsStateTest` (`doubleClickCreatesOneAgent`, `doubleClickRotatesOnce`, `networkFailureOnCreateDoesNotRetryAndRereadsTheList`).
- Desativar pede confirmação e relê; `PRINT_AGENT_INACTIVE` na troca aparece em pt-BR. Teste: `PrintAgentsStateTest` (`deactivateAsksConfirmation`, `rotateInactiveShowsPortuguese`).
- Seção "Impressão" com `printing.agents.manage` ou `printing.jobs.read`; a aba "Agentes" só com `printing.agents.manage`; as duas chaves abrem a área "Gestão"; `403` em pt-BR. Teste: `ManagementAreaPrintingTest` (classe própria, como `ManagementAreaFnrhTest`) e `AreasTest`.
- Verificação da tarefa: trios do `core` (`--tests '*PrintingFacade*'`) e do `app` (`--tests '*PrintAgents*' --tests '*ManagementAreaPrinting*' --tests '*Areas*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/` (fachada nova), `core/.../ZenyCore.kt`, `app/.../management/` (seção e aba novas, `ManagementArea.kt`), `app/.../session/ServerConnection.kt`, `app/.../shell/` (área por permissão).

**Tamanho:** ~50 min; ~8 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces produzidas:** `ZenyCore.printing: PrintingFacade` com as assinaturas acima; tipos de domínio `PrintAgent`, `Printer` (`id`, `name`, `kind: String`, `address`, `agentId`, `active`), `PrintJob` (`id`, `printerId`, `documentType`, `status: String`, `attempts`, `createdAt`, `sentAt`, `finishedAt`, `failureCode`); a porta `PrintingSource` no `app`, que as Tasks 2 e 3 ampliam; a seção "Impressão" em `ManagementArea.kt`, com o lugar das abas "Impressoras" e "Fila"; `PrintingText.kt` com os rótulos pt-BR (tipo, situação, documento).

### Task 2: Gestão → Impressão → Impressoras e Fila

**Objetivo:** a aba "Impressoras" (lista com tipo, agente e situação; cadastro; alteração com `If-Match`; desativação) e a aba "Fila" (jobs dos mais novos aos mais antigos, filtros por situação e impressora, "Carregar mais").

**Critérios de aceite:**
- Cadastro: nome, tipo (só os dois do contrato, rótulos pt-BR), endereço e agente escolhido entre os ativos; validação no campo, sem rede; `UNKNOWN_PRINT_AGENT` e `PRINT_AGENT_INACTIVE` em pt-BR. Critério 2 da etapa: a impressora cadastrada para o agente aparece ativa. Teste: `PrintersStateTest` (`createdPrinterAppearsActive`, `invalidAddressIsRefusedInTheField`, `onlyActiveAgentsAreOffered`, `inactiveAgentShowsPortuguese`).
- Alteração (Review Focus 5, `Riscos:` concorrência): `If-Match` com o `ETag` lido; o tipo aparece só para leitura; `412` relê e avisa "A impressora mudou; relida"; `PRINTER_INACTIVE` em pt-BR. Teste: `PrintersStateTest` (`updateSendsIfMatchAndReadValues`, `preconditionFailedRereadsAndWarns`, `kindIsReadOnlyOnEdit`).
- Desativar pede confirmação e a impressora passa a "Desativada". Tipo desconhecido aparece "Outro (VALOR)". Teste: `PrintersStateTest` (`deactivateAsksConfirmation`, `unknownKindShowsOther`).
- Fila (Review Focus 4): filtros chegam à fachada; nome da impressora no lugar do id (impressora desconhecida: "Impressora removida"); `PENDING` com "Aguardando o agente de impressão"; `FAILED` com o `failureCode` pelo `ErrorCatalog` ou "Falhou (CÓDIGO)"; situação desconhecida "Outro (VALOR)"; "Carregar mais" pelo cursor. Teste: `PrintJobsStateTest` (`filtersReachTheSource`, `pendingSaysItWaitsForTheAgent`, `unknownStatusShowsOther`, `loadMoreUsesTheCursor`) e `PrintingTextTest`.
- A aba "Impressoras" e a "Fila" aparecem com `printing.jobs.read`; as ações de cadastro, alteração e desativação só com `printing.agents.manage`. Teste: `ManagementAreaPrintingTest`.
- Verificação da tarefa: trio do `app` (`--tests '*Printers*' --tests '*PrintJobs*' --tests '*PrintingText*' --tests '*ManagementAreaPrinting*'`), com `:app:detektMain :app:detektTest`; trio do `core` só se a fachada mudar.

**Áreas tocadas:** `app/.../management/` (abas novas, `PrintingSource.kt`, `PrintingText.kt`).

**Tamanho:** ~45 min; ~6 arquivos de produção.

**Depende de:** Task 1 (`PrintingFacade`, `PrintingSource`, seção "Impressão").

### Task 3: "Enviar à impressora do hotel" nas telas de documento

**Objetivo:** no diálogo de documento compartilhado (ficha da M2 E07, confirmação da M3 E03 e extrato da M4 E02), ao lado de "Imprimir" (local), a ação "Enviar à impressora do hotel": escolhe uma impressora ativa (nome e tipo) e envia; o sucesso diz "Enviado à fila da impressora <nome>. Sem agente conectado, o trabalho fica pendente."

**Critérios de aceite:**
- Visibilidade (Review Focus 3): a ação só aparece com `printing.jobs.read` nas permissões da casca e com pelo menos uma impressora ativa de `GET /printers`; sem isso, a impressão local fica igual; falha na leitura das impressoras deixa a ação desabilitada com o motivo em pt-BR. Critério 2 da etapa: impressora desativada não aparece na escolha. Teste: `DocumentPrintStateTest` (`hiddenWithoutPermission`, `hiddenWithoutActivePrinters`, `inactivePrintersAreNotOffered`, `printersReadFailureDisablesWithReason`).
- Idempotência (critério 3 da etapa): repetir após erro de rede reaproveita a mesma `Idempotency-Key`; depois do sucesso ou com outra impressora, a chave é nova; duplo clique manda uma requisição só. Teste: `DocumentPrintStateTest` (`retryAfterNetworkErrorReusesTheKey`, `newSendAfterSuccessUsesNewKey`, `doubleClickSendsOnce`).
- Critério 4 da etapa: `UNKNOWN_PRINTER` e `PRINTER_INACTIVE` aparecem em pt-BR (mensagens do `ErrorCatalog`), sem `code` cru, e relêem as impressoras. Teste: `DocumentPrintStateTest.unknownOrInactivePrinterShowsPortugueseAndRereads`.
- Os três documentos chamam a operação certa: ficha → `printRegistrationCard`, confirmação → `printConfirmation`, extrato → `printStatement` com a `audience` do PDF aberto. Teste: `DocumentPrintStateTest.eachKindCallsItsOperation` e um teste de UI do diálogo (`RegistrationCardDialogPrintTest`: botão presente com impressora ativa, ausente sem).
- Ao vivo (critério 3 e inspeção manual da etapa): `LivePrintingCheck` (opt-in `ZENY_LIVE_PRINTING=1`, administrador do seed pelas variáveis lidas de `<checkout principal>/.server/live-secrets.env`, como `LiveFnrhCheck`) contra o `zeny-front` em `http://127.0.0.1:8088`: cria um agente (o token chega uma vez), uma impressora `A4_PDF` para ele, envia a ficha de uma reserva hospedada do seed e lê o job `PENDING` na fila; desativa a impressora e confere que ela sai das ativas. O relatório traz o resultado JUnit.
- Verificação da tarefa: trio do `app` (`--tests '*DocumentPrint*' --tests '*RegistrationCard*' --tests '*Folio*'`), com `:app:detektMain :app:detektTest`, e o `LivePrintingCheck` uma vez com o opt-in.

**Áreas tocadas:** `app/.../reception/` (diálogo e estado do documento), `app/.../AppRoot.kt` e `app/.../folio/FolioWiring.kt` (ligação das três telas), `app/.../session/ServerConnection.kt`, `app/src/test/.../management/` (check ao vivo).

**Tamanho:** ~45 min; ~6 arquivos de produção.

**Depende de:** Task 1 (`PrintingFacade.print*`, `printers()`, `PrintingSource`).
