# M6 E08 — Fechamento do dia — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** uma área nova, "Fechamento do dia", mostra as pendências antes de fechar (contas, turnos de caixa, FNRH e Pix a alocar, cada item levando à tela que o app já tem) e as execuções do fechamento com as etapas e as pendências de cada uma; o gerente dispara o fechamento da data corrente (com aprovação de superior quando não tem a permissão), retoma uma execução com falha e acompanha a execução em andamento ao vivo; o topo do app passa a mostrar a data operacional nova quando uma execução chega a `COMPLETED`.

**Architecture:** uma `EndOfDayFacade` nova no `core` lê as pendências (`getEndOfDayPending`, tag `reporting`), as execuções (`listEndOfDayRuns`, `getEndOfDayRun`, `listEndOfDayRunIssues`, cursor) e dispara e retoma (`startEndOfDayRun`, `resumeEndOfDayRun`) como `ApprovableAction` com `Intent` (o ajudante `approvable` já existente; decisão D2). A área "Fechamento do dia" aparece com `endofday.runs.read` ou `reporting.pending.read`, com duas abas, cada uma só com a sua permissão efetiva (ADR 0013): "Pendências" (`EndOfDayPendingState`) e "Execuções" (`EndOfDayRunsState`, que assina o tópico `end-of-day` e relê a execução a cada `endofday.run`, recarregando no `reset`). Os itens das pendências abrem as telas existentes pelas portas já existentes (o detalhe da reserva, a conta pelo `FolioWiring`, o turno pela área "Contas e caixa"). A casca ganha `ShellState.refreshBusinessDate()`, chamada pela área quando uma execução mostrada chega a `COMPLETED`. Nenhuma dependência nova, nenhum módulo novo, nenhuma mudança no `demo-seed`.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, SDK gerado (`EndOfDayApi`, `ReportingApi`), `RealtimeClient` do `core`, diálogo de aprovação do M1 (`ApprovalCoordinator`), JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "E08 — Fechamento do dia" (com "Contexto confirmado", fechamento do dia, e a regra 5 de `docs/roadmaps/README.md`); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §1, §2, §6.2 e §7; ADRs 0008, 0009 (item 2, não se aplica: nada vai ao disco), 0013 e 0014. Contrato: `api/openapi.yaml` (`getEndOfDayPending`, `listEndOfDayRuns`, `getEndOfDayRun`, `listEndOfDayRunIssues`, `startEndOfDayRun`, `resumeEndOfDayRun`, `getBusinessDate`). Base: as áreas da E03 e da E06 (área nova, porta opcional no `ServerConnection`, ciclo de vida por sessão), o `DayPanelState` (assinatura de `end-of-day` por permissão) e o `ShellState.refreshShift` (releitura de um pedaço do topo a pedido da área).

**Riscos:** autenticação ou autorização (`endofday.runs.read`, `reporting.pending.read` e `endofday.runs.execute` decidem abas e botões; sem a última, o disparo e a retomada passam pelo `APPROVAL_REQUIRED` com as ações `endofday.run.start` e `endofday.run.resume`; o PIN do aprovador); dado pessoal ou segredo (o PIN; o `operatorId` dos turnos, que não aparece; o texto das pendências, mostrado como vem, sem nada além); cálculo de valor monetário (saldo da conta e valor do Pix, texto decimal mostrado em BRL, nunca somado: o "a alocar" não entra no saldo, RN-03 do servidor); migração ou escrita destrutiva de dados (o fechamento é irreversível: no-shows com multa, diárias lançadas, data operacional avançada; um disparo a mais fecha a data seguinte); concorrência (resposta `RUNNING` seguida pelo tópico, repetição com a mesma chave devolvendo a resposta guardada, `END_OF_DAY_RUN_EXISTS` sem `runId`, duplo clique, respostas fora de ordem, `END_OF_DAY_RUN_IN_PROGRESS`); parsing de entrada externa não confiável (`status`, `trigger`, `method`, `operation` e `lastFailure` extensíveis; decimais; instantes; `kind`, `stepName`, `name` e `result` texto livre).

## Fatos do contrato e do código, conferidos em 2026-11-27 (servidor fixado `c942a356df5f`)

- `GET /api/v1/reports/end-of-day-pending` (`reporting.pending.read`, sem parâmetro): `folios[]` (`folioId`, `folioNumber`, `reservationId`, `reservationCode`, `departure` date, `balance` decimal; positivo = o hóspede deve), `cashierShifts[]` (`shiftId`, `shiftNumber`, `cashPointName`, `openedOn` date, `openedAt` date-time, `operatorId`), `fnrhSubmissions[]` (`reservationId`, `reservationCode` anulável, `operation`, `status`, `attempts`, `lastFailure` anulável, `createdAt`), `receiptRequests[]` (`receiptRequestId`, `folioId`, `folioNumber`, `amount` decimal, `method`, `confirmedAt`). As quatro listas são obrigatórias.
- `GET /api/v1/end-of-day/runs` (cursor, `limit` até 200; da data mais nova para a mais antiga) e `GET …/{id}` (`ETag`): `EndOfDayRunResponse` (`id`, `businessDate`, `status` `RUNNING|FAILED|COMPLETED` extensível, `trigger` `AUTOMATIC|MANUAL` extensível, `triggeredBy` anulável, `startedAt`, `finishedAt` anulável, `version`, `steps[]` com `name`, `position`, `status` `PENDING|RUNNING|COMPLETED|FAILED|SKIPPED` extensível, `attempts`, `startedAt`/`finishedAt`/`result` anuláveis). `404 END_OF_DAY_RUN_NOT_FOUND`. `GET …/{id}/issues` (cursor, da mais antiga para a mais nova): `id`, `runId`, `kind`, `message`, `stepName` anulável, `reference` anulável, `resolved`, `createdAt`.
- `POST /api/v1/end-of-day/runs` (`Idempotency-Key`, `X-Approval-Token`; corpo `{businessDate}` = a data de `GET /api/v1/hotel/business-date`): `201` com a execução no estado em que estiver (`RUNNING` = continua). Recusas na ordem: `END_OF_DAY_ALREADY_CLOSED`; `END_OF_DAY_RUN_EXISTS` com `runId` (ou **sem**, quando outra criação passou à frente: reler a execução da data); `END_OF_DAY_DATE_MISMATCH` com `currentBusinessDate`; `END_OF_DAY_NOT_CONFIGURED`. `POST …/{id}/resume` (sem corpo, sem `If-Match`): `200` no estado em que estiver; `END_OF_DAY_RUN_NOT_RESUMABLE` (`COMPLETED`), `END_OF_DAY_RUN_IN_PROGRESS`, `END_OF_DAY_RUN_NOT_FOUND`. Os dois publicam `endofday.run` no tópico `end-of-day`. A repetição com a mesma chave devolve a resposta guardada, não o estado atual.
- Catálogo (`ErrorCatalog.kt`): os sete `END_OF_DAY_*` já têm mensagem em pt-BR. O `ApiError.Problem` expõe as extensões do problema (`runId`, `currentBusinessDate`) para o `core` ler.
- `core`: `ApiExecutor.approvable(intent, call)` (com token, `executeApproved` troca a chave uma vez; o reenvio por rede da tentativa aprovada leva a mesma chave e o mesmo token), `CursorPager`, `core.realtime.subscribe(topics)`, `core.hotel.businessDate()`/`businessDay()`. SDK: `EndOfDayApi` e `ReportingApi` (ainda não estão em `SdkApis` do `ZenyCore`).
- `app`: o `DayPanelState` já assina `end-of-day` com `endofday.runs.read` (molde); `ShellState.refreshShift()` é o molde da releitura do topo; as portas `ServerConnection.folioSource()` (`FolioWiring` abre a conta), `receptionSource()` (`ReservationDetailState` + `ReservationDetailPanel` mostram a reserva) e o atalho `onOpenShift` (abre "Contas e caixa" na aba "Caixa") já existem. `AreasAtaqueTest` e `LiveServerAtaqueCheck` são do testador e enumeram as áreas.
- Modelos: `endofday.runs.read` e `reporting.pending.read` — Gerente, Recepcionista e Financeiro; `endofday.runs.execute` — Gerente.

## Global Constraints

- Nada de JSON, `code` cru, enum cru nem id na tela; `code` desconhecido mostra o `detail` (design §6.2). Exceção da spec: `kind`, `stepName`, o `name` e o `result` das etapas e a `message` das pendências são texto livre do servidor e aparecem como ele manda, sem lista fixa.
- Enums extensíveis tolerados: valor desconhecido aparece como "Outro (VALOR)". Rótulos: execução `RUNNING` "Em andamento", `FAILED` "Com falha", `COMPLETED` "Concluída"; etapa `PENDING` "Pendente", `RUNNING` "Em andamento", `COMPLETED` "Concluída", `FAILED` "Com falha", `SKIPPED` "Pulada"; disparo `AUTOMATIC` "Automático", `MANUAL` "Manual"; forma `PIX` "Pix"; FNRH `operation` `REGISTER_RESERVATION` "Registro da reserva", `UPDATE_RESERVATION` "Alteração da reserva", `CANCEL_RESERVATION` "Cancelamento da reserva", `CHECK_IN` "Check-in", `UNDO_CHECK_IN` "Check-in desfeito", `CHECK_OUT` "Check-out", `NO_SHOW` "Não comparecimento"; FNRH `status` `PENDING` "Não enviada", `FAILED` "Com falha", `INVALID` "Inválida"; `lastFailure` `VALIDATION` "Dados recusados", `UNAUTHORIZED` "Credencial recusada", `FORBIDDEN` "Acesso negado", `NOT_FOUND` "Não encontrada no serviço", `SERVER_ERROR` "Erro no serviço", `UNAVAILABLE` "Serviço indisponível", `UNKNOWN_OUTCOME` "Resultado desconhecido", `INTERNAL_ERROR` "Erro interno", `REMOTE_CANCELLED` "Cancelada no serviço", `NO_REMOTE_OPERATION` "Sem operação no serviço", `REMOTE_NO_SHOW` "Não comparecimento no serviço".
- Valores: decimal do contrato lido sem arredondar e mostrado em BRL (`R$ 1.234,50`), pelo tipo de dinheiro do `core`; nenhum total é calculado. Datas `dd/MM/aaaa`; instantes no fuso do hotel (`dd/MM/aaaa HH:mm`), como os `PendingListsState` e `ChecklistListState` já fazem.
- Escritas: uma `Intent` por clique em "Fechar o dia" ou "Retomar"; botão desabilitado enquanto a ação está em voo (duplo clique não gera segundo `POST`); a repetição aprovada segue o ajudante `approvable` (D2); o estado depois da ação vem da resposta e, se `RUNNING`, do tópico ou do `GET …/{id}`, nunca de um novo `POST`. Antes de disparar, um diálogo de confirmação: "Fechar o dia dd/MM/aaaa? O fechamento lança as diárias, marca os não comparecimentos e avança a data operacional. Não pode ser desfeito." com "Fechar o dia" e "Cancelar".
- Recusas: `END_OF_DAY_RUN_EXISTS` com `runId` abre essa execução; sem `runId`, relê a lista e abre a execução da data disparada; `END_OF_DAY_DATE_MISMATCH` mostra a mensagem do catálogo mais "Data operacional atual: dd/MM/aaaa." (de `currentBusinessDate`) e relê a data; as demais, a mensagem do catálogo. `409 CONCURRENT_UPDATE` e `IDEMPOTENCY_KEY_IN_USE` mostram a mensagem do catálogo, sem repetição automática.
- Permissões efetivas pelo construtor (ADR 0013): área com `endofday.runs.read` ou `reporting.pending.read`; aba "Pendências" só com `reporting.pending.read`; aba "Execuções" e a assinatura de `end-of-day` só com `endofday.runs.read`; "Fechar o dia" e "Retomar" aparecem com `endofday.runs.read` (o servidor decide; sem `endofday.runs.execute`, o `APPROVAL_REQUIRED` abre o diálogo do M1). Nenhuma tela lê o `me`.
- LGPD: nenhum `toString` com texto de pendência, `operatorId` ou PIN; a tela não mostra `operatorId`, `triggeredBy` nem `reference`.
- Features não chamam o `sdk` (ADR 0008). UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: área "Fechamento do dia"; abas "Pendências" e "Execuções"; seções "Contas com saldo", "Turnos de caixa abertos", "Envios à FNRH pendentes", "Pix a alocar"; vazios "Nenhuma conta com saldo.", "Nenhum turno de caixa aberto.", "Nenhum envio à FNRH pendente.", "Nenhum Pix a alocar.", "Nenhum fechamento registrado.", "Nenhuma pendência neste fechamento."; botões "Fechar o dia", "Retomar", "Atualizar", "Tentar de novo", "Carregar mais"; seções do detalhe "Etapas" e "Pendências do fechamento"; marca "Resolvida".
- Verificação rápida (com o `detektMain`/`detektTest` que o `build` roda): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektMain :<módulo>:detektTest`, um grupo por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Script que lê `Areas.kt` por texto: `bash tests/run.sh tests/test_roteiro_m1_ataque.sh tests/test_gate_m1_ataque.sh` continua verde. Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- Regra C-M6: arquivos de teste com commit `Soul: testador` só o testador altera (inclusive `AreasAtaqueTest.kt` e `LiveServerAtaqueCheck.kt`, que enumeram as áreas); o orquestrador despacha o testador logo depois do desenvolvedor da Task 1 para adaptá-los; parâmetros novos entram no fim, com padrão.

## Review Focus

1. **Disparo que responde `RUNNING`** (o servidor esperou 30 s e o fechamento continua): a tela mostra "Em andamento" e as etapas, e cada `endofday.run` do tópico relê a execução até o estado final, sem reenviar o `POST`; o `reset` do stream recarrega. Teste na Task 2 (`runningRunFollowsTheTopicWithoutAnotherPost`).
2. **`END_OF_DAY_RUN_EXISTS` sem `runId`** (duas pessoas disparam ao mesmo tempo): relê a lista e abre a execução da data, sem erro de tela; com `runId`, abre essa. Teste na Task 2 (`runExistsWithoutRunIdRereadsTheRunOfTheDate`).
3. **Duplo clique e aprovação** (clique duplo em "Fechar o dia"; Recepcionista sem `endofday.runs.execute`): um `POST` só por clique confirmado; o `APPROVAL_REQUIRED` abre o diálogo, e a repetição aprovada sai uma vez, com o token; recusa do PIN não dispara de novo. Teste na Task 2 (`startGoesThroughApprovalOnce`, `doubleClickStartsOnce`).
4. **Valor e forma fora do esperado** (Pix com `method` `"BOLETO"`, saldo negativo `"-12.50"`, decimal ilegível): "Outro (BOLETO)", "-R$ 12,50" (o hóspede tem crédito) e, para o ilegível, `IncompatibleResponse` com "Tentar de novo", sem o valor na mensagem. Teste na Task 1 (`pendingShowsUnknownMethodAndNegativeBalance`, `unreadableDecimalIsIncompatible`).
5. **Execução que chega a `COMPLETED` com a área aberta** (pelo disparo ou pelo tópico, inclusive o fechamento automático): o topo da casca relê a data operacional uma vez por execução concluída, e o botão "Fechar o dia" passa a oferecer a data nova. Teste na Task 2 (`completedRunRefreshesTheShellDateOnce`).

## Revisão de arquitetura

(preenchida antes da execução)

---

### Task 1: O fechamento no `core` e a aba "Pendências"

**Objetivo:** o `core` lê as pendências antes de fechar, as execuções e as pendências de cada execução, e monta o disparo e a retomada como ações aprováveis; a área nova "Fechamento do dia" mostra as quatro listas de pendências, cada item levando à tela que o app já tem.

**Critérios de aceite:**
- `EndOfDayFacadeTest`: `pendingReadsTheFourLists` (os campos do contrato nos tipos do `core`: `BusinessDate`, `Instant`, o dinheiro do `core`; as quatro listas vazias são válidas); `runsPageReadsTheCursor`, `runReadsStepsInPositionOrder` e `issuesPageReadsTheCursor` (`404 END_OF_DAY_RUN_NOT_FOUND` tipado); `startSendsTheBusinessDateWithAnIdempotencyKey` e `resumeSendsNoBody` (mesma chave no reenvio por rede; com token, a chave muda uma vez — D2); `runExistsExposesTheRunIdWhenPresent` e `dateMismatchExposesTheCurrentBusinessDate` (as extensões do problema lidas pelo `core` num tipo próprio, sem o `sdk` vazar); `unreadableDecimalIsIncompatible` (Review Focus 4: decimal fora do padrão → `IncompatibleResponse`, sem o valor na mensagem); `toString` de `PendingCashierShift` sem `operatorId` e de `RunIssue` sem `message`.
- A fachada entra no `ZenyCore` como `core.endOfDay`, com `EndOfDayApi` e `ReportingApi` em `SdkApis`.
- Área: `Area.END_OF_DAY("fechamento", "Fechamento do dia", setOf("endofday.runs.read", "reporting.pending.read"))` em `Areas.kt`, logo depois de `SCHEDULE` e antes de `MANAGEMENT`, e em `IMPLEMENTED_AREAS`; `AreaContent` chama `EndOfDayArea(connection, sessionId, permissions, onOpenShift, onBusinessDateChanged)` (o último parâmetro novo, no fim, com padrão `{}`, usado pela Task 2); o desenvolvedor atualiza os testes dele que enumeram as áreas (`AreasTest`, `ShellStateTest`); os do testador ficam com o testador (Global Constraints).
- Porta: `EndOfDaySource` (`ServerConnection.endOfDaySource(): EndOfDaySource? = null`; sem a porta, "Fechamento do dia indisponível nesta conexão.") com `pending()`, `hotelZone()` e, para a Task 2, `runs(cursor, limit)`, `run(id)`, `issues(id, cursor, limit)`, `start(date)`, `resume(id)`, `businessDay()` e `events(topics)`.
- Abas: "Pendências" só com `reporting.pending.read`, "Execuções" só com `endofday.runs.read` (a Task 1 deixa a aba "Execuções" com um conteúdo vazio que a Task 2 preenche); com uma permissão só, só a aba dela; a primeira aba visível é a padrão.
- `EndOfDayPendingStateTest`: `showsTheFourListsInPortuguese` (critério 1: as quatro seções com os rótulos fixos; FNRH com a operação, a situação, as tentativas e a última falha rotuladas; turno com número, ponto de caixa, data de abertura e a hora no fuso do hotel); `emptyListsShowTheirEmptyState` (cada lista vazia com o seu vazio; no `zeny-front`, "Pix a alocar" vazia); `pixToAllocateShowsFolioAmountAndConfirmation` (critério 1: um Pix a alocar com o número da conta, "R$ 150,00" e a confirmação no fuso do hotel); `pendingShowsUnknownMethodAndNegativeBalance` (Review Focus 4: "Outro (BOLETO)" e o saldo negativo); erro com "Tentar de novo"; "Atualizar" relê; `toString` sem números de conta nem códigos de reserva.
- Ligações: conta com saldo e Pix a alocar → "Abrir conta" (a conta pelo `FolioWiring`, só com a porta e `billing.folios.read`); FNRH e conta com saldo → "Ver reserva" (o `ReservationDetailPanel` da Recepção, só com `receptionSource()` e `reservations.reservations.read`; FNRH sem `reservationCode` não oferece); turno → "Ir para o caixa" (o `onOpenShift`, que abre "Contas e caixa" na aba "Caixa", só com `billing.cashier.operate`). Sem a permissão ou a porta, o item aparece sem o botão. Teste de tela `EndOfDayPendingScreenTest` com as tags `eod-tab-pending`, `eod-tab-runs`, `eod-pending-folio-<índice>`, `eod-pending-shift-<índice>`, `eod-pending-fnrh-<índice>`, `eod-pending-pix-<índice>`, `eod-pending-empty-<lista>`, `eod-open-folio-<índice>`, `eod-open-reservation-<índice>`, `eod-open-cashier-<índice>`, `eod-pending-refresh`, `eod-pending-retry`; teste de casca `EndOfDayShellTest.endOfDayAreaFollowsItsPermissions`.
- Ciclo de vida: o estado nasce no `EndOfDayArea` com `remember(source, sessionId, permissions)` e fecha no `DisposableEffect`; o quadro fica vazio enquanto a sessão ativa não é a da casca.
- Verificação: grupo do `core` (`--tests '*EndOfDay*'`), do `app` (`--tests '*EndOfDay*' --tests '*Shell*' --tests '*AppRoot*' --tests '*Areas*'`) e do `demo-seed` (`--tests '*Seed*'`, só compila contra o `core`), verdes (exceto os testes do testador que enumeram as áreas, que ele adapta em seguida); os dois scripts das Global Constraints, verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/EndOfDayFacade.kt` (novo), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`; `app/src/main/kotlin/com/zeny/desktop/app/endofday/` (`EndOfDaySource.kt`, `EndOfDayPendingState.kt`, `EndOfDayScreen.kt`, `EndOfDayText.kt`, novos); `app/src/main/kotlin/com/zeny/desktop/app/shell/Areas.kt`; `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `core/src/test/...` e `app/src/test/.../endofday/` e a casca.

**Tamanho:** ~60 min; 9 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: As execuções, o disparo, a retomada e a data do topo

**Objetivo:** a aba "Execuções" lista as execuções por data operacional, abre o detalhe com as etapas e as pendências da execução, dispara o fechamento da data corrente e retoma a execução com falha, com aprovação quando preciso, acompanha a execução ao vivo pelo tópico `end-of-day` e faz a casca reler a data operacional quando uma execução chega a `COMPLETED`.

**Critérios de aceite:**
- `EndOfDayRunsStateTest`: `listsRunsNewestFirstWithLoadMore` (data, situação, disparo, início e fim no fuso do hotel; "Carregar mais" pelo cursor; vazio "Nenhum fechamento registrado."); `detailShowsStepsInServerOrderAndIssues` (critério 3: as etapas na ordem de `position`, cada uma com o nome e o `result` como o servidor manda, a situação rotulada, início, fim e tentativas; as pendências da execução com `kind`, `message`, etapa, hora e "Resolvida"; critério 2 e 6: a `CASHIER_SHIFT_OPEN` e a de saída pendente com o texto do servidor, sem nada além); `unknownStatusShowsOther` (critério 8: `status` `"PAUSED"` → "Outro (PAUSED)", na execução e na etapa); `startConfirmsAndSendsTheBusinessDate` (o diálogo de confirmação com a data; cancelar não envia); `startGoesThroughApprovalOnce` (critério 4 e Review Focus 3: `APPROVAL_REQUIRED` abre o coordenador de aprovação; aprovado, uma repetição só, com o token; PIN recusado mostra a mensagem do diálogo e não dispara de novo); `doubleClickStartsOnce` (Review Focus 3); `runningRunFollowsTheTopicWithoutAnotherPost` (critério 5 e Review Focus 1: resposta `RUNNING`, dois `endofday.run` relêem a execução até `COMPLETED`; nenhum `POST` a mais; `reset` recarrega a lista e o detalhe); `runExistsWithoutRunIdRereadsTheRunOfTheDate` (critério 8 e Review Focus 2; com `runId`, abre essa); `dateMismatchShowsTheCurrentDate`; `resumeOnlyForFailedRuns` ("Retomar" só em `FAILED`; `END_OF_DAY_RUN_IN_PROGRESS` e `END_OF_DAY_RUN_NOT_RESUMABLE` mostram a mensagem do catálogo e relêem); `staleResponsesAreDiscarded` (a resposta do detalhe de uma execução que deixou de ser a aberta não sobrescreve); `completedRunRefreshesTheShellDateOnce` (Review Focus 5: a chamada `onBusinessDateChanged` uma vez por execução que passa a `COMPLETED` — na resposta do disparo, da retomada ou na releitura pelo tópico — e a data do botão relida); sem `endofday.runs.read`, nenhuma assinatura; `toString` sem `message`.
- Casca: `ShellState.refreshBusinessDate()` relê só a data operacional (a leitura anterior em voo é cancelada; não faz nada depois do `close` nem antes do conjunto; a falha mantém a data mostrada) e `ShellStateTest.refreshBusinessDateUpdatesTheTopOnly`; o `ShellScreen`/`AppRoot` liga o `onBusinessDateChanged` da área a ela.
- Telas (`EndOfDayRunsScreenTest`): `eod-start`, `eod-confirm`, `eod-confirm-cancel`, `eod-run-<índice>`, `eod-runs-more`, `eod-runs-empty`, `eod-run-detail`, `eod-step-<índice>`, `eod-issue-<índice>`, `eod-issues-empty`, `eod-issues-more`, `eod-resume`, `eod-error`, `eod-retry`.
- Verificação: grupo do `app` (`--tests '*EndOfDay*' --tests '*Shell*' --tests '*AppRoot*'`) e do `core` (`--tests '*EndOfDay*'`, se a Task 2 tocar o `core`), verdes.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/endofday/` (`EndOfDayRunsState.kt`, `EndOfDayRunsScreen.kt`, novos; `EndOfDayScreen.kt`, `EndOfDayText.kt`, `EndOfDaySource.kt`); `app/src/main/kotlin/com/zeny/desktop/app/shell/ShellState.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt` (e `ShellScreen.kt`, se a ligação passar por ele); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt` (só se a porta precisar de ajuste); testes em `app/src/test/.../endofday/` e da casca.

**Tamanho:** ~60 min; 8 arquivos de produção.

**Depende de:** Task 1 (`EndOfDayFacade`, os tipos do fechamento, `EndOfDaySource`, `EndOfDayArea`).

### Verificação ao vivo (testador de etapa)

O testador de etapa escreve a `LiveEndOfDayCheck` (opt-in por `ZENY_LIVE_END_OF_DAY=1`, que **avisa no nome e na mensagem que fecha a data do ambiente**; com `ZENY_LIVE_VIEWER_*` (Gerente), `ZENY_LIVE_RECEPTIONIST_*` e `ZENY_LIVE_APPROVER_*`; credenciais nunca impressas), numa ordem fixa, pelos estados reais: (1) a Recepcionista abre um turno de caixa e o deixa aberto; as pendências antes de fechar mostram esse turno, e "Pix a alocar" vazia (critérios 1 e 2); (2) a Recepcionista dispara "Fechar o dia", o `APPROVAL_REQUIRED` vem, o Gerente aprova pelo PIN, e um fechamento só é criado (critério 4); (3) a execução termina `COMPLETED`, com as 11 etapas na ordem do servidor e cada resultado, e a data do topo (`ShellState`) avança sem `reload` (critério 3); (4) as pendências da execução trazem a `CASHIER_SHIFT_OPEN` e a saída pendente do seed com o texto do servidor (critérios 2 e 6); (5) uma chegada confirmada do seed sem check-in aparece no detalhe como "Não compareceu", com a linha de no-show no histórico, ou como pendência da execução (critério 7); por fim fecha o turno que abriu. O orquestrador recria o `zeny-front` e roda o seed antes e a verificação uma vez, guardando o XML, e recria e semeia de novo depois (regra 5: o fechamento avança a data). O critério 5 (`RUNNING`) fica no teste de estado: o servidor responde dentro dos 30 s no ambiente da demo.

## Interfaces

Produzidas pela Task 1:

```kotlin
// core.facade
data class PendingFolio(val folioId: String, val folioNumber: String, val reservationId: String, val reservationCode: String, val departure: BusinessDate, val balance: Money)
data class PendingCashierShift(val shiftId: String, val shiftNumber: String, val cashPointName: String, val openedOn: BusinessDate, val openedAt: Instant, val operatorId: String)   // toString sem operatorId
data class PendingFnrhSubmission(val reservationId: String, val reservationCode: String?, val operation: String, val status: String, val attempts: Int, val lastFailure: String?, val createdAt: Instant)
data class PendingReceipt(val receiptRequestId: String, val folioId: String, val folioNumber: String, val amount: Money, val method: String, val confirmedAt: Instant)
data class EndOfDayPending(val folios: List<PendingFolio>, val cashierShifts: List<PendingCashierShift>, val fnrhSubmissions: List<PendingFnrhSubmission>, val receipts: List<PendingReceipt>)
data class RunStep(val name: String, val position: Int, val status: String, val attempts: Int, val startedAt: Instant?, val finishedAt: Instant?, val result: String?)
data class EndOfDayRun(val id: String, val businessDate: BusinessDate, val status: String, val trigger: String, val startedAt: Instant, val finishedAt: Instant?, val version: Long, val steps: List<RunStep>)   // steps por position
data class RunIssue(val id: String, val kind: String, val message: String, val stepName: String?, val resolved: Boolean, val createdAt: Instant)   // toString sem message
// As recusas do fechamento com as extensões lidas no core (nomes livres para o desenvolvedor, desde que tipados):
//   runId de END_OF_DAY_RUN_EXISTS (String?) e currentBusinessDate de END_OF_DAY_DATE_MISMATCH (BusinessDate?)
class EndOfDayFacade {
    suspend fun pending(): EndOfDayPending
    suspend fun runs(cursor: String?, limit: Int): Page<EndOfDayRun>
    suspend fun run(id: String): EndOfDayRun
    suspend fun issues(runId: String, cursor: String?, limit: Int): Page<RunIssue>
    fun start(date: BusinessDate, intent: Intent): ApprovableAction<EndOfDayRun>
    fun resume(runId: String, intent: Intent): ApprovableAction<EndOfDayRun>
}
// ZenyCore: val endOfDay: EndOfDayFacade

// app.endofday
interface EndOfDaySource { suspend fun pending(): EndOfDayPending; suspend fun hotelZone(): ZoneId?; /* e os da Task 2 */ }
class EndOfDayPendingState(source: EndOfDaySource, scope: CoroutineScope, permissions: Set<String>) { fun refresh(); fun close() }
@Composable fun EndOfDayArea(connection: ServerConnection, sessionId: String?, permissions: Set<String>, onOpenShift: () -> Unit, onBusinessDateChanged: () -> Unit = {})
// app.shell: Area.END_OF_DAY
```

Produzidas pela Task 2:

```kotlin
// app.endofday
class EndOfDayRunsState(source: EndOfDaySource, scope: CoroutineScope, permissions: Set<String>, approval: ApprovalCoordinator?, onBusinessDateChanged: () -> Unit) {
    fun open(runId: String); fun closeDetail(); fun loadMore(); fun loadMoreIssues()
    fun askStart(); fun confirmStart(); fun cancelStart(); fun resume(); fun retry(); fun close()
}
// app.shell
fun ShellState.refreshBusinessDate()   // membro de ShellState
```
