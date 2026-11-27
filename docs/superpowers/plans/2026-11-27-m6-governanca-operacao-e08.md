# M6 E08 — Fechamento do dia — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** uma área nova, "Fechamento do dia", mostra as pendências antes de fechar (contas, turnos de caixa, FNRH e Pix a alocar, cada item levando à tela que o app já tem) e as execuções do fechamento com as etapas e as pendências de cada uma, ao vivo; o gerente dispara o fechamento da data corrente (com aprovação de superior quando não tem a permissão) e retoma uma execução com falha; o topo do app passa a mostrar a data operacional nova quando o fechamento avança, em qualquer área.

**Architecture:** uma `EndOfDayFacade` nova no `core` lê as pendências (`getEndOfDayPending`, tag `reporting`), as execuções (`listEndOfDayRuns`, `getEndOfDayRun`, `listEndOfDayRunIssues`, cursor) e monta o disparo e a retomada (`startEndOfDayRun`, `resumeEndOfDayRun`) como `ApprovableAction` com `Intent` (o ajudante `approvable` existente; D2), com prazo por requisição maior que a espera do servidor. A área "Fechamento do dia" aparece com `endofday.runs.read` ou `reporting.pending.read`, com duas abas, cada uma só com a sua permissão efetiva (ADR 0013): "Pendências" (`EndOfDayPendingState`) e "Execuções" (`EndOfDayRunsState`, que assina o tópico `end-of-day`, relê a execução do evento só quando a `version` sobe e recarrega no `reset`). Os itens das pendências abrem telas existentes (o detalhe da reserva, a conta pelo `FolioWiring`, o próprio turno na área "Contas e caixa"). A casca (`ShellState`) passa a assinar `end-of-day` com `endofday.runs.read` e relê a data operacional a cada `endofday.run` e no `reset`, em qualquer área. As escritas seguem a regra única do resultado desconhecido (`classifyWriteFailure`, M4 E01). Nenhuma dependência nova, nenhum módulo novo, nenhuma mudança no `demo-seed`.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, SDK gerado (`EndOfDayApi`, `ReportingApi`), `RealtimeClient` do `core`, diálogo de aprovação do M1 (`ApprovalCoordinator`), JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "E08 — Fechamento do dia" (com "Contexto confirmado", fechamento do dia, e a regra 5 de `docs/roadmaps/README.md`); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §1, §2, §6.2 e §7; ADRs 0007 (D2), 0008, 0013 e 0014; o 0009 (item 2) não se aplica (nada vai ao disco). Contrato: `api/openapi.yaml` (`getEndOfDayPending`, `listEndOfDayRuns`, `getEndOfDayRun`, `listEndOfDayRunIssues`, `startEndOfDayRun`, `resumeEndOfDayRun`, `getBusinessDate`). Base: as áreas da E03 e da E06 (área nova, porta opcional no `ServerConnection`, ciclo de vida por sessão), o `DayPanelState` (assinatura de `end-of-day` por permissão), o `ShellState.refreshShift`/`shiftRead` (job à parte no topo) e as escritas com `classifyWriteFailure` (`CashierState`, `FolioWrite`).

**Riscos:** autenticação ou autorização (`endofday.runs.read`, `reporting.pending.read` e `endofday.runs.execute` decidem abas, assinaturas e botões; sem a última, o disparo e a retomada passam pelo `APPROVAL_REQUIRED` com as ações `endofday.run.start` e `endofday.run.resume`; o PIN do aprovador); dado pessoal ou segredo (o PIN; o `operatorId` dos turnos, usado só para comparar com o usuário da sessão e nunca mostrado; o texto das pendências, mostrado como vem); cálculo de valor monetário (saldo da conta e valor do Pix, texto decimal mostrado em BRL, nunca somado: o "a alocar" não entra no saldo, RN-03 do servidor); migração ou escrita destrutiva de dados (o fechamento é irreversível: no-shows com multa, diárias lançadas, data operacional avançada; um disparo a mais, ou com a data errada, fecha um dia que ninguém confirmou); concorrência (resposta `RUNNING` seguida pelo tópico; espera do servidor de 30 s igual ao prazo padrão do cliente; repetição com a mesma chave devolvendo a resposta guardada; `END_OF_DAY_RUN_EXISTS` sem `runId`; execução nova criada pelo automático ou por outra estação; releituras fora de ordem; duplo clique; `END_OF_DAY_RUN_IN_PROGRESS`); parsing de entrada externa não confiável (`status`, `trigger`, `method`, `operation` e `lastFailure` extensíveis; decimais; instantes; `kind`, `stepName`, `name` e `result` texto livre).

## Fatos do contrato e do código, conferidos em 2026-11-27 (servidor fixado `c942a356df5f`)

- `GET /api/v1/reports/end-of-day-pending` (`reporting.pending.read`, sem parâmetro): `folios[]` (`folioId`, `folioNumber`, `reservationId`, `reservationCode`, `departure` date, `balance` decimal; positivo = o hóspede deve), `cashierShifts[]` (`shiftId`, `shiftNumber`, `cashPointName`, `openedOn` date, `openedAt` date-time, `operatorId`; de qualquer data e de qualquer operador), `fnrhSubmissions[]` (`reservationId`, `reservationCode` anulável — nulo se a reserva não existe mais —, `operation`, `status`, `attempts`, `lastFailure` anulável, `createdAt`), `receiptRequests[]` (`receiptRequestId`, `folioId`, `folioNumber`, `amount` decimal, `method`, `confirmedAt`). As quatro listas são obrigatórias.
- `GET /api/v1/end-of-day/runs` (cursor, `limit` até 200; da data mais nova para a mais antiga) e `GET …/{id}`: `EndOfDayRunResponse` (`id`, `businessDate`, `status` `RUNNING|FAILED|COMPLETED` extensível, `trigger` `AUTOMATIC|MANUAL` extensível, `triggeredBy` anulável, `startedAt`, `finishedAt` anulável, `version` — sobe a cada mudança da execução ou de uma etapa —, `steps[]` com `name`, `position`, `status` `PENDING|RUNNING|COMPLETED|FAILED|SKIPPED` extensível, `attempts`, `startedAt`/`finishedAt`/`result` anuláveis). `404 END_OF_DAY_RUN_NOT_FOUND`. `GET …/{id}/issues` (cursor, da mais antiga para a mais nova): `id`, `runId`, `kind`, `message`, `stepName` anulável, `reference` anulável, `resolved`, `createdAt`.
- `POST /api/v1/end-of-day/runs` (`Idempotency-Key`, `X-Approval-Token`; corpo `{businessDate}` obrigatório): espera até 30 s (`zeny.endofday.manual-wait`) e responde `201` no estado em que estiver (`RUNNING` = continua). Recusas na ordem: `END_OF_DAY_ALREADY_CLOSED`; `END_OF_DAY_RUN_EXISTS` com `runId` (ou **sem**, quando outra criação passou à frente: reler a execução da data); `END_OF_DAY_DATE_MISMATCH` com `currentBusinessDate`; `END_OF_DAY_NOT_CONFIGURED`. A data enviada só é recusada se for diferente da corrente. `POST …/{id}/resume` (sem corpo, sem `If-Match`): retoma a `FAILED` (ou aceita a `RUNNING` interrompida por queda), espera até 30 s, `200` no estado em que estiver; `END_OF_DAY_RUN_NOT_RESUMABLE` (`COMPLETED`), `END_OF_DAY_RUN_IN_PROGRESS`, `END_OF_DAY_RUN_NOT_FOUND`. Os dois publicam `endofday.run` no tópico `end-of-day` (o evento traz só `type`, `id` e `version`). A repetição com a mesma chave devolve a resposta guardada, não o estado atual.
- Catálogo (`ErrorCatalog.kt`): os sete `END_OF_DAY_*` já têm mensagem em pt-BR. As extensões do problema (`runId`, `currentBusinessDate`) são lidas no `core`, como `CheckOutFacade.balanceDueOf` faz.
- `core`: `CoreHttpClient` com `REQUEST_TIMEOUT_MILLIS = 30_000` e `SOCKET_TIMEOUT_MILLIS = 30_000` (o mesmo prazo da espera do servidor); `ApiExecutor.approvable(intent, call)` (com token, `executeApproved` troca a chave uma vez; o reenvio da mesma `Intent` com `run(null)` leva a mesma chave e o token guardado); `classifyWriteFailure` (`WriteFailure.kt`: rede, resposta incompatível, sessão encerrada e `IDEMPOTENCY_KEY_IN_USE` → `UNKNOWN`; `Problem` `5xx` → `UNKNOWN_STORED`); `CursorPager`/`Page`; `core.realtime.subscribe(topics)`; `core.hotel.businessDate()`/`businessDay()`; `Money.parse` aceita negativo. SDK: `EndOfDayApi` e `ReportingApi` existem e ainda não estão em `Apis` (`ZenyCore.kt`, campo `sdkApis`).
- `app`: o `DayPanelState` já assina `end-of-day` com `endofday.runs.read` (molde); o `ShellState` tem o `shiftRead` (job à parte, cancelado por `reload` e `close`) como molde da releitura da data; `ShellArea` (`AppRoot.kt`) liga `AreaContent` à casca; `rememberFolioWiring` é `private` em `AppRoot.kt` (a área nova é composta em `AppRoot.kt`, como `ScheduleArea`, ou o ajudante passa a `internal`); `ReservationDetailState` + `ReservationDetailPanel` mostram a reserva pela `receptionSource()`; o atalho `onOpenShift` abre "Contas e caixa" na aba "Caixa", que só conhece o turno do próprio usuário (`CashierSource.currentShift()`). `AreasAtaqueTest` e `LiveServerAtaqueCheck` são do testador e enumeram as áreas.
- Modelos: `endofday.runs.read` e `reporting.pending.read` — Gerente, Recepcionista e Financeiro; `endofday.runs.execute` — Gerente.

## Global Constraints

- Nada de JSON, `code` cru, enum cru nem id na tela; `code` desconhecido mostra o `detail` (design §6.2). Exceção da spec: `kind`, `stepName`, o `name` e o `result` das etapas e a `message` das pendências são texto livre do servidor e aparecem como ele manda, sem lista fixa.
- Enums extensíveis tolerados: valor desconhecido aparece como "Outro (VALOR)". Rótulos: execução `RUNNING` "Em andamento", `FAILED` "Com falha", `COMPLETED` "Concluída"; etapa `PENDING` "Pendente", `RUNNING` "Em andamento", `COMPLETED` "Concluída", `FAILED` "Com falha", `SKIPPED` "Pulada"; disparo `AUTOMATIC` "Automático", `MANUAL` "Manual"; forma `PIX` "Pix"; FNRH `operation` `REGISTER_RESERVATION` "Registro da reserva", `UPDATE_RESERVATION` "Alteração da reserva", `CANCEL_RESERVATION` "Cancelamento da reserva", `CHECK_IN` "Check-in", `UNDO_CHECK_IN` "Check-in desfeito", `CHECK_OUT` "Check-out", `NO_SHOW` "Não comparecimento"; FNRH `status` `PENDING` "Não enviada", `FAILED` "Com falha", `INVALID` "Inválida"; `lastFailure` `VALIDATION` "Dados recusados", `UNAUTHORIZED` "Credencial recusada", `FORBIDDEN` "Acesso negado", `NOT_FOUND` "Não encontrada no serviço", `SERVER_ERROR` "Erro no serviço", `UNAVAILABLE` "Serviço indisponível", `UNKNOWN_OUTCOME` "Resultado desconhecido", `INTERNAL_ERROR` "Erro interno", `REMOTE_CANCELLED` "Cancelada no serviço", `NO_REMOTE_OPERATION` "Sem operação no serviço", `REMOTE_NO_SHOW` "Não comparecimento no serviço".
- Valores: decimal do contrato lido sem arredondar (`Money`) e mostrado em BRL (`R$ 1.234,50`; negativo `-R$ 12,50`); nenhum total é calculado. Datas `dd/MM/aaaa`; instantes no fuso do hotel (`dd/MM/aaaa HH:mm`), como os `PendingListsState` e `ChecklistListState` já fazem.
- Escritas (Task 3): uma `Intent` por confirmação de "Fechar o dia" ou clique em "Retomar"; botão desabilitado enquanto a ação está em voo (duplo clique não gera segundo `POST`); a repetição aprovada segue o ajudante `approvable` e a D2 (ADR 0007): **o critério 4 da spec ("executa uma vez só (mesma `Idempotency-Key`)") se verifica pela D2** — um `POST` aprovado e uma execução, a chave nova uma vez na repetição aprovada e a mesma em qualquer reenvio dessa tentativa; o estado depois da ação vem da resposta e, se `RUNNING`, do tópico ou do `GET …/{id}`, nunca de um novo `POST`. `start` e `resume` usam prazo por requisição de 60 s no `core` (maior que a espera de 30 s do servidor). Falha classificada por `classifyWriteFailure`: `UNKNOWN`/`UNKNOWN_STORED` mostram "Não foi possível confirmar o resultado do fechamento. Confira a lista abaixo antes de tentar de novo.", relêem a lista e abrem a execução da data (no disparo) ou relêem a execução (na retomada), sem reenviar; `DEFINITIVE` mostra a mensagem do catálogo. "Tentar de novo" (`eod-retry`) só relê.
- Confirmação do disparo: "Fechar o dia dd/MM/aaaa? O fechamento lança as diárias, marca os não comparecimentos e avança a data operacional. Não pode ser desfeito." com "Fechar o dia" e "Cancelar". `askStart` guarda a data mostrada no diálogo e `confirmStart` envia exatamente essa data; se a data operacional relida mudar com o diálogo aberto, o diálogo fecha sem enviar e mostra "A data operacional mudou para dd/MM/aaaa."
- Recusas: `END_OF_DAY_RUN_EXISTS` com `runId` abre essa execução; sem `runId`, relê a lista e abre a execução da data disparada; `END_OF_DAY_DATE_MISMATCH` mostra a mensagem do catálogo mais "Data operacional atual: dd/MM/aaaa." (de `currentBusinessDate`) e relê a data; `END_OF_DAY_RUN_IN_PROGRESS` e `END_OF_DAY_RUN_NOT_RESUMABLE` mostram a mensagem do catálogo e relêem a execução; as demais, a mensagem do catálogo.
- Tempo real: a aba "Execuções" e a casca assinam `end-of-day` só com `endofday.runs.read` no conjunto. Na aba, um `endofday.run` com `id` fora da lista relê a primeira página; com `id` conhecido, relê a execução e só aplica a resposta se a `version` for maior que a mostrada; `reset` recarrega a lista e o detalhe aberto. Na casca, cada `endofday.run` e cada `reset` relêem só a data operacional do topo.
- Permissões efetivas pelo construtor (ADR 0013): área com `endofday.runs.read` ou `reporting.pending.read`; aba "Pendências" só com `reporting.pending.read`; aba "Execuções" só com `endofday.runs.read`; "Fechar o dia" e "Retomar" aparecem com `endofday.runs.read` (o servidor decide; sem `endofday.runs.execute`, o `APPROVAL_REQUIRED` abre o diálogo do M1). Nenhuma tela lê o `me`; o usuário da sessão vem da casca (`SessionUser`).
- LGPD: nenhum `toString` com texto de pendência, número de conta, código de reserva, `operatorId` ou PIN; a tela não mostra `operatorId`, `triggeredBy` nem `reference`.
- Features não chamam o `sdk` (ADR 0008). UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: área "Fechamento do dia"; abas "Pendências" e "Execuções"; seções "Contas com saldo", "Turnos de caixa abertos", "Envios à FNRH pendentes", "Pix a alocar"; vazios "Nenhuma conta com saldo.", "Nenhum turno de caixa aberto.", "Nenhum envio à FNRH pendente.", "Nenhum Pix a alocar.", "Nenhum fechamento registrado.", "Nenhuma pendência neste fechamento."; botões "Fechar o dia", "Retomar", "Atualizar", "Tentar de novo", "Carregar mais", "Abrir conta", "Ver reserva", "Ir para o caixa"; seções do detalhe "Etapas" e "Pendências do fechamento"; marca "Resolvida"; sem a porta, "Fechamento do dia indisponível nesta conexão."
- Verificação rápida (com o `detektMain`/`detektTest` que o `build` roda): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektMain :<módulo>:detektTest`, um grupo por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Script que lê `Areas.kt` por texto: `bash tests/run.sh tests/test_roteiro_m1_ataque.sh tests/test_gate_m1_ataque.sh` continua verde. Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- Regra C-M6: arquivos de teste com commit `Soul: testador` só o testador altera (inclusive `AreasAtaqueTest.kt` e `LiveServerAtaqueCheck.kt`, que enumeram as áreas); o orquestrador despacha o testador logo depois do desenvolvedor da Task 1 para adaptá-los; parâmetros novos entram no fim, com padrão.

## Review Focus

1. **Disparo que leva perto de 30 s ou passa disso** (o servidor responde `RUNNING` no limite, ou a resposta não chega): com o prazo de 60 s, o `RUNNING` chega e a tela segue pelo tópico; se ainda assim a resposta se perde, a tela avisa que o resultado não foi confirmado, relê e abre a execução da data, sem reenviar. Testes na Task 3 (`runningResponseFollowsTheTopicWithoutAnotherPost`, `startWithUnknownOutcomeRereadsTheRunOfTheDate`) e na Task 1 (`startAndResumeUseTheLongerTimeout`).
2. **A data muda com o diálogo de confirmação aberto** (o automático das 03:00 fecha enquanto o gerente lê o aviso): o diálogo fecha sem enviar; nunca sai a data seguinte sem confirmação. Teste na Task 3 (`confirmSendsTheDateShownInTheDialog`).
3. **Execução nova pelo tópico e releituras fora de ordem** (o automático cria uma execução que a lista não tem; duas releituras da mesma execução voltam invertidas): a nova aparece no topo; a versão mais velha não sobrescreve a mais nova. Testes na Task 2 (`eventForUnknownRunReloadsTheList`, `olderVersionDoesNotOverwrite`).
4. **`END_OF_DAY_RUN_EXISTS` sem `runId`, duplo clique e aprovação** (duas estações disparam juntas; clique duplo; Recepcionista sem `endofday.runs.execute`): relê e abre a execução da data; um `POST` por confirmação; o `APPROVAL_REQUIRED` abre o diálogo, e a repetição aprovada sai uma vez, com o token; PIN recusado não dispara de novo. Testes na Task 3 (`runExistsWithoutRunIdRereadsTheRunOfTheDate`, `doubleClickStartsOnce`, `startGoesThroughApprovalOnce`).
5. **Valor, forma e turno fora do esperado** (Pix com `method` `"BOLETO"`, saldo `"-12.50"`, decimal ilegível; turno aberto de outro operador): "Outro (BOLETO)", "-R$ 12,50", `IncompatibleResponse` com "Tentar de novo" sem o valor na mensagem; o turno alheio aparece sem "Ir para o caixa". Testes na Task 1 (`pendingShowsUnknownMethodAndNegativeBalance`, `unreadableDecimalIsIncompatible`, `goToCashierOnlyForTheOwnShift`).

## Revisão de arquitetura

(preenchida antes da execução)

---

### Task 1: As pendências antes de fechar e a área

**Objetivo:** o `core` lê as pendências antes de fechar; a área nova "Fechamento do dia" aparece por permissão, com as abas, e a aba "Pendências" mostra as quatro listas, cada item levando à tela que o app já tem.

**Critérios de aceite:**
- `EndOfDayFacadeTest`: `pendingReadsTheFourLists` (os campos do contrato nos tipos do `core`: `BusinessDate`, `Instant`, `Money`; as quatro listas vazias são válidas); `unreadableDecimalIsIncompatible` (Review Focus 5: decimal fora do padrão → `IncompatibleResponse`, sem o valor na mensagem); `toString` de `PendingCashierShift` sem `operatorId`, e de `PendingFolio`, `PendingFnrhSubmission` e `PendingReceipt` sem número de conta nem código de reserva.
- A fachada entra no `ZenyCore` como `core.endOfDay`, com `EndOfDayApi` e `ReportingApi` em `Apis` (`sdkApis`).
- Área: `Area.END_OF_DAY("fechamento", "Fechamento do dia", setOf("endofday.runs.read", "reporting.pending.read"))` em `Areas.kt`, logo depois de `SCHEDULE` e antes de `MANAGEMENT`, e em `IMPLEMENTED_AREAS`; `AreaContent` chama `EndOfDayArea(connection, sessionId, permissions, onOpenShift, user)`; o desenvolvedor atualiza os testes dele que enumeram as áreas (`AreasTest`, `ShellStateTest`); os do testador ficam com o testador (Global Constraints).
- Porta: `EndOfDaySource` (`ServerConnection.endOfDaySource(): EndOfDaySource? = null`) com `pending()` e `hotelZone()`; as Tasks 2 e 3 a estendem.
- Abas: "Pendências" só com `reporting.pending.read`, "Execuções" só com `endofday.runs.read` (a Task 1 deixa "Execuções" com um conteúdo vazio que a Task 2 preenche); com uma permissão só, só a aba dela; a primeira aba visível é a padrão.
- `EndOfDayPendingStateTest`: `showsTheFourListsInPortuguese` (critério 1: as quatro seções com os rótulos fixos; FNRH com a operação, a situação, as tentativas e a última falha rotuladas; turno com número, ponto de caixa, data de abertura e a hora no fuso do hotel; conta com número, código da reserva, saída e saldo); `emptyListsShowTheirEmptyState` (cada lista vazia com o seu vazio; no `zeny-front`, "Pix a alocar" vazia); `pixToAllocateShowsFolioAmountAndConfirmation` (critério 1: um Pix a alocar com o número da conta, "R$ 150,00" e a confirmação no fuso do hotel); `pendingShowsUnknownMethodAndNegativeBalance` (Review Focus 5); erro com "Tentar de novo"; "Atualizar" relê; `toString` sem números de conta nem códigos de reserva.
- Ligações (cada uma só com a porta e a permissão dela; sem elas, o item aparece sem o botão): conta com saldo e Pix a alocar → "Abrir conta" (a conta pelo `FolioWiring`, com `billing.folios.read`); conta com saldo e FNRH → "Ver reserva" (o `ReservationDetailPanel` pela `receptionSource()`, com `reservations.reservations.read`; a FNRH só com `reservationCode` não nulo, porque nulo quer dizer que a reserva não existe mais); turno → "Ir para o caixa" (o `onOpenShift`) **só quando `operatorId` é o `SessionUser.id` da casca** e com `billing.cashier.operate`: o app não tem tela do turno de outro operador (`goToCashierOnlyForTheOwnShift`, Review Focus 5).
- Casca e ciclo de vida, em `EndOfDayShellTest`: `endOfDayAreaFollowsItsPermissions`, `withoutThePortShowsUnavailable`, `otherActiveSessionDrawsNothing` (o quadro fica vazio enquanto a sessão ativa não é a da casca) e `leavingTheAreaClosesTheStates` (o estado nasce com `remember(source, sessionId, permissions)` e fecha no `DisposableEffect`).
- Telas (`EndOfDayPendingScreenTest`): `eod-tab-pending`, `eod-tab-runs`, `eod-pending-folio-<índice>`, `eod-pending-shift-<índice>`, `eod-pending-fnrh-<índice>`, `eod-pending-pix-<índice>`, `eod-pending-empty-<lista>`, `eod-open-folio-<índice>`, `eod-open-reservation-<índice>`, `eod-open-cashier-<índice>`, `eod-pending-refresh`, `eod-pending-retry`.
- Composição: a área é composta em `AppRoot.kt` (como `ScheduleArea`) ou `rememberFolioWiring` passa a `internal`; o desenvolvedor escolhe e registra no relatório.
- Verificação: grupo do `core` (`--tests '*EndOfDay*'`), do `app` (`--tests '*EndOfDay*' --tests '*Shell*' --tests '*AppRoot*' --tests '*Areas*'`) e do `demo-seed` (`--tests '*Seed*'`), verdes (exceto os testes do testador que enumeram as áreas, que ele adapta em seguida); os dois scripts das Global Constraints, verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/EndOfDayFacade.kt` (novo), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`; `app/src/main/kotlin/com/zeny/desktop/app/endofday/` (`EndOfDaySource.kt`, `EndOfDayPendingState.kt`, `EndOfDayScreen.kt`, `EndOfDayText.kt`, novos); `app/src/main/kotlin/com/zeny/desktop/app/shell/Areas.kt`; `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `core/src/test/...` e `app/src/test/.../endofday/` e a casca.

**Tamanho:** ~55 min; 9 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: As execuções ao vivo e a data do topo

**Objetivo:** a aba "Execuções" lista as execuções por data operacional e abre o detalhe com as etapas e as pendências da execução, acompanhando ao vivo pelo tópico `end-of-day`; a casca relê a data operacional do topo a cada `endofday.run`, em qualquer área. Só leitura.

**Critérios de aceite:**
- `EndOfDayFacadeTest`: `runsPageReadsTheCursor`, `runReadsStepsInPositionOrder` e `issuesPageReadsTheCursor` (`404 END_OF_DAY_RUN_NOT_FOUND` tipado; `toString` de `RunIssue` sem `message`).
- Porta: `EndOfDaySource` ganha `runs(cursor, limit)`, `run(id)`, `issues(id, cursor, limit)`, `businessDay()` e `events(topics)`.
- `EndOfDayRunsStateTest`: `listsRunsNewestFirstWithLoadMore` (data, situação, disparo, início e fim no fuso do hotel; "Carregar mais" pelo cursor; vazio "Nenhum fechamento registrado."); `detailShowsStepsInServerOrderAndIssues` (critério 3: as etapas na ordem de `position`, cada uma com o nome e o `result` como o servidor manda, a situação rotulada, início, fim e tentativas; as pendências da execução com `kind`, `message`, etapa, hora e "Resolvida", com "Carregar mais"; critérios 2 e 6: a `CASHIER_SHIFT_OPEN` e a de saída pendente com o texto do servidor, sem nada além); `unknownStatusShowsOther` (critério 8: `status` `"PAUSED"` → "Outro (PAUSED)", na execução e na etapa); `runningRunFollowsTheTopic` (critério 5: dois `endofday.run` do `id` aberto relêem a execução até `COMPLETED`); `eventForUnknownRunReloadsTheList` e `olderVersionDoesNotOverwrite` (Review Focus 3); `resetReloadsListAndDetail`; `staleDetailIsDiscarded` (a resposta do detalhe de uma execução que deixou de ser a aberta não sobrescreve); sem `endofday.runs.read`, nenhuma assinatura; erro com "Tentar de novo" (só relê).
- Casca: o `ShellState` assina `end-of-day` (pela porta do fechamento ou por uma porta de eventos da conexão) só com `endofday.runs.read` no conjunto, e a cada `endofday.run` e `reset` relê só a data operacional num job à parte (como o `shiftRead`: cancelado pela releitura seguinte, por `reload` e por `close`; a falha mantém a data mostrada); a assinatura nasce com o conjunto e termina no `reload` e no `close`. `ShellStateTest`: `endOfDayEventRefreshesTheTopDateOnly`, `withoutRunsReadNoSubscription`, `staleDateReadIsDiscarded`. `EndOfDayShellTest.completedRunAdvancesTheTopDate` (casca e área com fonte falsa: o evento de uma execução `COMPLETED` faz mudar `ShellState.businessDate`, em qualquer área aberta, sem `reload`).
- Telas (`EndOfDayRunsScreenTest`): `eod-run-<índice>`, `eod-runs-more`, `eod-runs-empty`, `eod-run-detail`, `eod-step-<índice>`, `eod-issue-<índice>`, `eod-issues-empty`, `eod-issues-more`, `eod-error`, `eod-retry`.
- Verificação: grupo do `core` (`--tests '*EndOfDay*'`) e do `app` (`--tests '*EndOfDay*' --tests '*Shell*' --tests '*AppRoot*'`), verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/EndOfDayFacade.kt`; `app/src/main/kotlin/com/zeny/desktop/app/endofday/` (`EndOfDayRunsState.kt`, `EndOfDayRunsScreen.kt`, novos; `EndOfDayScreen.kt`, `EndOfDayText.kt`, `EndOfDaySource.kt`); `app/src/main/kotlin/com/zeny/desktop/app/shell/ShellState.kt`; `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt` (só se a ligação pedir); testes em `core/src/test/...`, `app/src/test/.../endofday/` e da casca.

**Tamanho:** ~60 min; 9 arquivos de produção.

**Depende de:** Task 1 (`EndOfDayFacade`, `EndOfDaySource`, `EndOfDayArea`, as abas).

### Task 3: O disparo e a retomada

**Objetivo:** o gerente dispara o fechamento da data corrente e retoma a execução com falha, com confirmação, aprovação quando preciso e a regra do resultado desconhecido; a execução disparada abre no detalhe e segue ao vivo pela Task 2.

**Critérios de aceite:**
- `EndOfDayFacadeTest`: `startSendsTheBusinessDateWithAnIdempotencyKey` e `resumeSendsNoBody` (mesma chave no reenvio da mesma `Intent`; com token, a chave muda uma vez — D2); `startAndResumeUseTheLongerTimeout` (Review Focus 1: prazo de 60 s nessas duas, o padrão nas outras); `runExistsExposesTheRunIdWhenPresent` e `dateMismatchExposesTheCurrentBusinessDate` (as extensões lidas no `core` num tipo próprio, sem o `sdk` vazar).
- Porta: `EndOfDaySource` ganha `start(date, intent)` e `resume(id, intent)`, que devolvem `ApprovableAction<EndOfDayRun>`; a área recebe o `ApprovalCoordinator` como as outras escritas com aprovação.
- `EndOfDayRunsStateTest`: `startConfirmsAndSendsTheBusinessDate` (o diálogo com a data e o texto fixo; cancelar não envia); `confirmSendsTheDateShownInTheDialog` (Review Focus 2: a data relida muda entre `askStart` e `confirmStart` → o diálogo fecha sem enviar, com o aviso); `startGoesThroughApprovalOnce` (critério 4 pela D2 e Review Focus 4: `APPROVAL_REQUIRED` abre o coordenador; aprovado, uma repetição só, com o token; PIN recusado mostra a mensagem do diálogo e não dispara de novo); `doubleClickStartsOnce`; `runningResponseFollowsTheTopicWithoutAnotherPost` (critério 5 e Review Focus 1: resposta `RUNNING`, o detalhe abre e os eventos o levam a `COMPLETED`; nenhum `POST` a mais); `startWithUnknownOutcomeRereadsTheRunOfTheDate` (Review Focus 1: rede/`IDEMPOTENCY_KEY_IN_USE`/`5xx` → o aviso fixo, a lista relida e a execução da data aberta; nenhum `POST` a mais); `runExistsWithoutRunIdRereadsTheRunOfTheDate` (critério 8 e Review Focus 4; com `runId`, abre essa); `dateMismatchShowsTheCurrentDate`; `resumeOnlyForFailedRuns` ("Retomar" só em `FAILED`; `END_OF_DAY_RUN_IN_PROGRESS` e `END_OF_DAY_RUN_NOT_RESUMABLE` mostram a mensagem e relêem; o resultado desconhecido relê a execução); "Fechar o dia" usa a data operacional relida (a casca e a aba a relêem a cada evento).
- Telas (`EndOfDayRunsScreenTest`): `eod-start`, `eod-confirm`, `eod-confirm-ok`, `eod-confirm-cancel`, `eod-resume`, `eod-write-error`.
- Verificação: grupo do `core` (`--tests '*EndOfDay*'`) e do `app` (`--tests '*EndOfDay*' --tests '*Shell*' --tests '*AppRoot*'`), verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/EndOfDayFacade.kt`; `app/src/main/kotlin/com/zeny/desktop/app/endofday/` (`EndOfDayRunsState.kt`, `EndOfDayRunsScreen.kt`, `EndOfDayText.kt`, `EndOfDaySource.kt`); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt` (o coordenador de aprovação); testes em `core/src/test/...` e `app/src/test/.../endofday/`.

**Tamanho:** ~60 min; 6 arquivos de produção.

**Depende de:** Task 2 (`EndOfDayRunsState`, o detalhe e o tópico).

### Verificação ao vivo (testador de etapa)

O testador de etapa escreve a `LiveEndOfDayCheck` (opt-in por `ZENY_LIVE_END_OF_DAY=1`, que **avisa no nome e na mensagem que fecha a data do ambiente**; com `ZENY_LIVE_VIEWER_*`, `ZENY_LIVE_RECEPTIONIST_*` e `ZENY_LIVE_APPROVER_*`; credenciais nunca impressas), numa ordem fixa, pelos estados reais: (1) a Recepcionista abre um turno de caixa e o deixa aberto; as pendências antes de fechar mostram esse turno, e "Pix a alocar" vazia (critérios 1 e 2); (2) a Recepcionista dispara "Fechar o dia", o `APPROVAL_REQUIRED` vem, o Gerente aprova pelo PIN, e um fechamento só é criado (critério 4, pela D2); (3) a execução termina `COMPLETED`, com as 11 etapas na ordem do servidor e cada resultado, e a data do topo (`ShellState`) avança sem `reload` (critério 3); (4) as pendências da execução trazem a `CASHIER_SHIFT_OPEN` e a saída pendente do seed com o texto do servidor (critérios 2 e 6); (5) uma chegada confirmada do seed sem check-in aparece no detalhe como "Não compareceu", com a linha de no-show no histórico, ou como pendência da execução (critério 7); por fim fecha o turno que abriu. O orquestrador recria o `zeny-front` e roda o seed antes e a verificação uma vez, guardando o XML, e recria e semeia de novo depois (regra 5: o fechamento avança a data). O critério 5 (`RUNNING`) fica no teste de estado, se o servidor responder dentro da espera no ambiente da demo.

## Decisões de desenho (com as alternativas descartadas)

- **Data do topo:** a casca assina `end-of-day` (uma conexão multiplexada por sessão; custo baixo) e relê a data a cada evento, em qualquer área. Descartadas: o callback da área (estreitaria a spec: o fechamento das 03:00 com o usuário na Recepção deixaria o topo velho enquanto o painel avança) e o callback também chamado pela Recepção (dois caminhos para o mesmo efeito).
- **Turno de outro operador:** sem botão; o app não tem tela do turno alheio (a área de caixa só conhece o próprio). Navegar até o turno de outro operador seria escopo novo, para o usuário decidir.
- **Retomar uma `RUNNING` presa por queda:** fora da tela (a spec pede retomar a que falhou); limitação levada ao handoff.
- **Critério 4 e D2:** verificado pela D2; o texto do critério e o design §6.2 ("a mesma `Idempotency-Key`") ficam para o arquiteto corrigir, como na M2 E04.

## Interfaces

Produzidas pela Task 1:

```kotlin
// core.facade
data class PendingFolio(val folioId: String, val folioNumber: String, val reservationId: String, val reservationCode: String, val departure: BusinessDate, val balance: Money)
data class PendingCashierShift(val shiftId: String, val shiftNumber: String, val cashPointName: String, val openedOn: BusinessDate, val openedAt: Instant, val operatorId: String)   // toString sem operatorId
data class PendingFnrhSubmission(val reservationId: String, val reservationCode: String?, val operation: String, val status: String, val attempts: Int, val lastFailure: String?, val createdAt: Instant)
data class PendingReceipt(val receiptRequestId: String, val folioId: String, val folioNumber: String, val amount: Money, val method: String, val confirmedAt: Instant)
data class EndOfDayPending(val folios: List<PendingFolio>, val cashierShifts: List<PendingCashierShift>, val fnrhSubmissions: List<PendingFnrhSubmission>, val receipts: List<PendingReceipt>)
class EndOfDayFacade { suspend fun pending(): EndOfDayPending }
// ZenyCore: val endOfDay: EndOfDayFacade

// app.endofday
interface EndOfDaySource { suspend fun pending(): EndOfDayPending; suspend fun hotelZone(): ZoneId? }
class EndOfDayPendingState(source: EndOfDaySource, scope: CoroutineScope, permissions: Set<String>, user: SessionUser?) { fun refresh(); fun close() }
@Composable fun EndOfDayArea(connection: ServerConnection, sessionId: String?, permissions: Set<String>, onOpenShift: () -> Unit, user: SessionUser?)
// app.shell: Area.END_OF_DAY
```

Produzidas pela Task 2:

```kotlin
// core.facade
data class RunStep(val name: String, val position: Int, val status: String, val attempts: Int, val startedAt: Instant?, val finishedAt: Instant?, val result: String?)
data class EndOfDayRun(val id: String, val businessDate: BusinessDate, val status: String, val trigger: String, val startedAt: Instant, val finishedAt: Instant?, val version: Long, val steps: List<RunStep>)   // steps por position
data class RunIssue(val id: String, val kind: String, val message: String, val stepName: String?, val resolved: Boolean, val createdAt: Instant)   // toString sem message
// EndOfDayFacade: suspend fun runs(cursor: String?, limit: Int): Page<EndOfDayRun>; suspend fun run(id: String): EndOfDayRun; suspend fun issues(runId: String, cursor: String?, limit: Int): Page<RunIssue>

// app.endofday
// EndOfDaySource: + runs, run, issues, businessDay(): BusinessDay, events(topics: Set<String>): Flow<RealtimeEvent>
class EndOfDayRunsState(source: EndOfDaySource, scope: CoroutineScope, permissions: Set<String>) {
    fun open(runId: String); fun closeDetail(); fun loadMore(); fun loadMoreIssues(); fun retry(); fun close()
}
// app.shell: ShellState assina end-of-day e relê a data (função interna livre, por exemplo refreshBusinessDate())
```

Produzidas pela Task 3:

```kotlin
// core.facade
// As recusas do fechamento com as extensões lidas no core (nomes livres, desde que tipados):
//   runId de END_OF_DAY_RUN_EXISTS (String?) e currentBusinessDate de END_OF_DAY_DATE_MISMATCH (BusinessDate?)
// EndOfDayFacade: fun start(date: BusinessDate, intent: Intent): ApprovableAction<EndOfDayRun>; fun resume(runId: String, intent: Intent): ApprovableAction<EndOfDayRun>

// app.endofday
// EndOfDaySource: + start(date, intent), resume(id, intent)
// EndOfDayRunsState ganha o ApprovalCoordinator? no construtor (no fim, com padrão null) e:
//   fun askStart(); fun confirmStart(); fun cancelStart(); fun resume()
```
