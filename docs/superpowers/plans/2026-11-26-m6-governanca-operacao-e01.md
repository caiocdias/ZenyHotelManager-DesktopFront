# M6 E01 — Governança no mapa de UHs — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** no mapa de UHs da área Governança, quem tem a permissão muda o status de governança, registra a ocupação encontrada e marca ou tira a sinalização de serviço; o painel lateral mostra o histórico de status com autor, origem e hora no fuso do hotel; uma aba própria lista as divergências entre a governança e a recepção; e as mudanças chegam aos outros clientes pelo tópico `rooms`, como já chegam hoje.

**Architecture:** a `RoomsFacade` do `core` ganha a leitura do status com `ETag` e as três escritas (`If-Match` só na mudança de governança, que o contrato exige), o histórico em páginas e as divergências; a `AccountFacade` ganha a leitura dos nomes dos usuários (`iam.users.read`), só para o autor do histórico. No `app`, a área Governança passa a receber da casca o `sessionId`, as permissões e o id e o nome do usuário da sessão (ADR 0013: lidos uma vez pela casca, entregues por parâmetro); o painel lateral do mapa ganha as ações e o histórico; a área ganha as abas "Mapa" e "Divergências". O tempo real não muda: o `RoomMapState` já rebusca a UH a cada `rooms.room-status`. Nenhuma dependência nova, nenhum módulo novo.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, SDK gerado (`RoomsApi`, `IamApi`), JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "E01 — Governança no mapa de UHs" (com "Contexto confirmado" e "Restrições e invariantes"); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §1, §2, §6.2 e §7; ADRs 0008, 0010, 0013, 0014 e 0016. Contrato: `api/openapi.yaml` (`changeRoomHousekeepingStatus`, `recordRoomHousekeepingObservation`, `setRoomServiceFlag`, `listRoomStatusHistory`, `listRoomDiscrepancies`, `getRoomStatus`, `listUsers`). Base: M1 E06 (mapa ao vivo) e M4 E06 (fonte única de permissões).

**Riscos:** autenticação ou autorização (`rooms.status.manage`, `.observe` e `.flag` decidem cada ação, e o servidor decide; `iam.users.read` decide se o nome do autor é lido); dado pessoal ou segredo (os nomes dos usuários lidos de `GET /api/v1/users` para o autor; a resposta traz também login, papéis e bloqueio, que nunca saem do `core`); concorrência (a mudança de governança com `If-Match`/`412`, a UH que muda pelo tempo real enquanto o painel está aberto); parsing de entrada externa não confiável (o número de pessoas encontrado, digitado, de 1 a 40).

## Fatos do contrato e do código, conferidos em 2026-11-26 (servidor fixado `c942a356df5f`)

- `POST /api/v1/rooms/{id}/housekeeping-status` (`HousekeepingStatusRequest`: `transition` obrigatório, `MARK_DIRTY | MARK_CLEAN | MARK_INSPECTED | REJECT_INSPECTION`; `requiresInspection` anulável, padrão `false`, só lido com `MARK_CLEAN` — no servidor, `request.requiresInspection ?: false`). Transições da SPEC §8.4: Sujo → Limpo (`MARK_CLEAN`); Limpo → Inspecionado (`MARK_INSPECTED`); Limpo com inspeção pendente → Sujo (`REJECT_INSPECTION`); Limpo ou Inspecionado → Sujo (`MARK_DIRTY`); outras: `422 HOUSEKEEPING_TRANSITION_NOT_ALLOWED`. Repetir o estado atual não muda nada. Exige `rooms.status.manage` e `If-Match` (ausente: `428`; versão diferente: `412`). Responde `RoomStatusResponse` com `ETag` (`RoomStatusController.ok`). Sem `Idempotency-Key`.
- `POST /api/v1/rooms/{id}/housekeeping-observations` (`HousekeepingObservationRequest`: `occupancy` obrigatório `VACANT | OCCUPIED`; `guestCount` anulável, 1 a 40, só com `OCCUPIED`; vaga com número: `400 GUEST_COUNT_INVALID`). Exige `rooms.status.observe`; UH desativada: `422 ROOM_INACTIVE`. Responde `201 HousekeepingObservationResponse`. Sem `If-Match` nem `Idempotency-Key`.
- `POST /api/v1/rooms/{id}/service-flag` (`ServiceFlagRequest.flag`: `NONE | DO_NOT_DISTURB | MAKE_UP_ROOM`). Só numa UH ocupada (`422 ROOM_NOT_OCCUPIED`); `NONE` tira; repetir não muda nada. Exige `rooms.status.flag`. Responde `RoomStatusResponse`. Sem `If-Match` nem `Idempotency-Key`.
- `GET /api/v1/rooms/{id}/status-history` (cursor): um registro por campo mudado, do mais recente ao mais antigo; `RoomStatusChangeResponse`: `field` (`OCCUPANCY | GUEST_COUNT | HOUSEKEEPING_STATUS | INSPECTION_PENDING | SERVICE_FLAG`), `from`/`to` (texto anulável: nome do status, número ou `true`/`false`), `changedBy` (UUID anulável; nulo = o sistema), `changedAt`, `source` (`MANUAL | TASK | CHECK_IN | CHECK_OUT | END_OF_DAY`), `version`. Exige `rooms.status.read`.
- `GET /api/v1/rooms/discrepancies` (cursor): UHs ativas cuja última observação da governança, feita depois da última mudança da recepção, diverge dela, em ordem de número; `RoomDiscrepancyResponse`: `roomId`, `number`, `kind` (`OCCUPIED_BUT_FOUND_VACANT | VACANT_BUT_FOUND_OCCUPIED | GUEST_COUNT_MISMATCH`), `frontDeskOccupancy`, `frontDeskGuestCount`, `observedOccupancy`, `observedGuestCount`, `observedBy` (UUID), `observedAt`, `observationId`. Exige `rooms.status.read`.
- `GET /api/v1/rooms/{id}/status` responde com o `ETag` da UH (o mesmo do cadastro). A lista `listRoomStatuses` não traz `ETag` por item.
- `GET /api/v1/users` (cursor, em ordem de login) exige `iam.users.read`: nos modelos, só o Gerente (`IamPermissions`). `UserResponse` tem `id`, `login`, `name`, entre outros.
- Modelos do servidor (`RoomsPermissions`): `rooms.status.read` — Gerente, Recepcionista, Governanta; `.manage` e `.observe` — Gerente e Governanta; `.flag` — Gerente, Recepcionista e Governanta. A área Governança aparece com `rooms.status.read` (`Areas.kt`).
- Catálogo (`ErrorCatalog`): `HOUSEKEEPING_TRANSITION_NOT_ALLOWED`, `ROOM_NOT_OCCUPIED`, `GUEST_COUNT_INVALID`, `ROOM_INACTIVE`, `ROOM_NOT_FOUND`, `PRECONDITION_FAILED` e `PRECONDITION_REQUIRED` já têm mensagem pt-BR.
- `core`: `RoomsFacade` lê `statuses()`, `roomTypes()`, `room(id)` e `status(id)` (sem `ETag`). `AccountFacade.me()` devolve `Me(userId, login, name, permissions)`. `ApiResponse<T>(value, etag, status)`.
- `app`: `AreaContent` chama `HousekeepingMap(connection)` sem `sessionId` nem permissões (`AppRoot.kt`); o `ShellState` guarda `permissions` e `userName`, não o id. O `RoomMapState` (porta `RoomsSource`) assina `rooms`, rebusca a UH em `rooms.room-status` e mantém `selected: RoomDetail?` acompanhando a maior versão. O fuso vem de `businessDay().zone` (`HotelFacade.businessDay`, como na Recepção); `ReceptionText.instant(iso, zone)` formata no fuso do hotel.
- Credenciais ao vivo em `.server/live-secrets.env` do checkout principal: `ZENY_LIVE_URL`, `ZENY_LIVE_VIEWER_*` (Recepcionista), `ZENY_LIVE_HOUSEKEEPER_*` (Governanta), `ZENY_LIVE_APPROVER_*`, `ZENY_LIVE_ADMIN_*`, `ZENY_LIVE_RECEPTIONIST_*`.

## Global Constraints

- Nada de JSON, `code` cru, enum cru nem id na tela; `code` desconhecido mostra o `detail`; `errors[]` do `400` vai ao campo (o `guestCount` mostra a mensagem no campo "Pessoas") (design §6.2).
- Enums do contrato: `field`, `source`, `kind`, `housekeepingStatus`, `serviceFlag` e `occupancy` são `enum` fechados no contrato (sem `x-extensible-enum`), e o SDK os gera como `enum class`. Um valor fora do contrato vira `ApiError.IncompatibleResponse` na leitura, como em toda leitura do `core`, e cai no erro com "Tentar de novo" da seção ou da aba, sem derrubar o painel nem o mapa. Os `when` sobre eles são exaustivos, sem ramo "Outro". A tolerância vale só para `from` e `to` do histórico, que são texto livre ("nome do status, número ou `true`/`false`"): texto não reconhecido aparece como "Outro (VALOR)" (a forma do design §6.2, como em `CashierText` e `GuestText`), e o nulo como "—".
- Campo com padrão no servidor vai sempre explícito (ADR 0014, item 1): `requiresInspection` vai sempre com valor (`true`/`false` em `MARK_CLEAN`, `false` nas outras; o servidor o lê só em `MARK_CLEAN`). `guestCount` é anulável e sem padrão (ADR 0014, item 2): sem contagem (vaga, ou ocupada sem contar), vai `Option.Undefined`; com contagem, `Option.Some(n)`.
- `ETag`/`If-Match`: a mudança de governança usa o `ETag` da leitura de `GET …/{id}/status` mais recente da UH aberta no painel, nunca um `ETag` montado pelo cliente a partir da `version`. Se o painel mostra uma versão mais nova do que a do `ETag` guardado (o tempo real chegou), a UH é relida antes de habilitar a ação. `412` mostra "A UH foi alterada por outra pessoa. A situação foi recarregada; confira e tente de novo.", relê o status e mantém o painel aberto, sem repetir sozinho; `428` vira o mesmo caminho (releitura).
- Nenhuma escrita deste plano tem `Idempotency-Key` no contrato: com resultado desconhecido (rede), a tela não repete sozinha, avisa "Não foi possível confirmar a alteração." e relê o status da UH. A mudança de governança e a sinalização são idempotentes no servidor (repetir o estado atual não muda nada); a observação não é (cada envio grava uma nova), e por isso a tela nunca a reenvia sozinha.
- Permissões efetivas pelo construtor (ADR 0013): a seção "Situação" só tem ações com `rooms.status.manage`; a seção "Ocupação encontrada" só aparece com `rooms.status.observe`; a seção "Sinalização" só tem ações com `rooms.status.flag`; o histórico e a aba Divergências com `rooms.status.read` (a da área). Os nomes dos autores só são lidos com `iam.users.read`. Nenhuma tela lê o `me`. O `403` de uma ação mostra a mensagem do catálogo no painel, sem fechar o painel nem derrubar o mapa.
- Autor no histórico e nas divergências (decisão do orquestrador, a registrar em "Decisões para o usuário" com as alternativas descartadas: só "Sistema", o próprio usuário e "Outro usuário", sem ler `/users`; ou um pedido ao servidor por ADR 0005, que não pode virar dependência): `changedBy` nulo → "Sistema"; igual ao usuário da sessão → o nome dele, que a casca já leu; com `iam.users.read` → o nome lido de `GET /api/v1/users`; sem a permissão, ou com a leitura falhando, → "Outro usuário". Nunca o UUID. Os nomes são lidos uma vez por área e sessão (`AuthorNames`, criado com a chave da porta, do `sessionId` e das permissões, compartilhado pelo histórico e pelas divergências) e só na primeira necessidade.
- LGPD: do `UserResponse`, só id → nome sai do `core`; o `toString` de `AuthorNames` e dos estados que guardam nomes não mostra nomes; nomes nunca vão a log nem a mensagem de erro.
- Hora no fuso do hotel (`businessDay().zone`); sem fuso válido, a hora aparece como "—" (nunca o fuso da JVM).
- Features não chamam o `sdk` (ADR 0008): só fachadas do `core`; modelos gerados de leitura (`RoomStatusResponse`, `RoomStatusChangeResponse`, `RoomDiscrepancyResponse`) podem ser usados.
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: abas "Mapa" e "Divergências"; no painel, seções "Situação", "Ocupação encontrada", "Sinalização" e "Histórico"; ações "Marcar suja", "Marcar limpa", "Marcar inspecionada", "Reprovar inspeção", com a opção "Deixar a inspeção pendente" em "Marcar limpa"; ocupação "Vaga" e "Ocupada", campo "Pessoas" e botão "Registrar"; sinalização "Nenhuma", "Não perturbe" e "Arrumar o quarto" (os rótulos que o `RoomDisplay.kt` já usa, conferidos no `RoomDisplayTest`); origens "Manual", "Tarefa", "Check-in", "Check-out" e "Fechamento do dia"; campos "Ocupação", "Número de hóspedes", "Situação da governança", "Inspeção pendente" e "Sinalização"; divergências "Ocupada na recepção, vaga na governança", "Vaga na recepção, ocupada na governança" e "Número de hóspedes diferente"; estado vazio "Nenhuma divergência entre a governança e a recepção."; botão "Atualizar".
- Verificação rápida (CLAUDE.md): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, um trio por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.

## Review Focus

1. **A UH muda por baixo do painel aberto** (outra sessão, uma tarefa, o check-out): o painel mostra a versão nova e a próxima ação usa o `ETag` dela, não o velho; se mesmo assim o servidor responder `412`, o painel relê e avisa. Testes na Task 2 (`actionAfterRealtimeChangeUsesTheFreshEtag`, `preconditionFailedRereadsAndKeepsThePanel`).
2. **Transição que não cabe na situação atual** (Inspecionada → "Marcar limpa", Suja → "Marcar inspecionada"): o painel só oferece as transições da SPEC §8.4 para a situação mostrada; um `422 HOUSEKEEPING_TRANSITION_NOT_ALLOWED` vindo mesmo assim (corrida) mostra a mensagem do catálogo. Teste na Task 2 (`offeredTransitionsFollowTheCurrentStatus`).
3. **Número de pessoas fora do formato** (vazio com "Ocupada", 0, 41, texto, "3,5", espaços): vazio com "Ocupada" vai como `null` (não contou); 1 a 40 vai como número; o resto mostra o erro no campo sem ir à rede; com "Vaga", o campo some e vai `null`. Teste na Task 2 (`guestCountIsParsedOrRefusedLocally`).
4. **Sinalização numa UH vaga** (a UH ficou vaga depois de o painel abrir): a sinalização só aparece com a UH ocupada; o `422 ROOM_NOT_OCCUPIED` da corrida mostra a mensagem do catálogo. Teste na Task 2 (`serviceFlagIsOfferedOnlyWhenOccupied`).
5. **Histórico longo ou com valores inesperados** (mais de uma página, `from`/`to` nulos ou com texto que a tela não conhece): "Carregar mais" traz a página seguinte sem repetir linhas; valor nulo aparece como "—"; texto desconhecido como "Outro (VALOR)". Teste na Task 3 (`historyPagesAndToleratesUnknownValues`).

## Revisão de arquitetura

- **Veredito:** aprovado com notas (rodada 1), `revisor-arquitetura`, modelo opus.
- **Rodadas:** 1. Rodada 0: bloqueado (I1 enums fechados do contrato tratados como extensíveis; I2 `Riscos:` sem dado pessoal; I3 ciclo de vida e versão dos estados do painel indefinidos; I4 fiação da `AreaContent` e regra do `C-M6`; I5 testes de tela sem nome; 13 Menores). Rodada 1: aprovado com notas, os achados da rodada 0 resolvidos.
- **Notas Menores:** N1 com `user` depois de `onOpenShift`, a chamada do `AppRoot` com lambda no fim deixa de compilar: o desenvolvedor passa a usar `onOpenShift = { … }, user = state.user` (o `AppRoot.kt` já está na Task 2); N2 o rótulo antigo da verificação ao vivo (aplicada no texto); a falta de `ARCHITECTURE.md` fica como nota (julgado contra a spec, o design, os ADRs e o código).

---

### Task 1: As operações de governança no `core`

**Objetivo:** o `core` lê o status de uma UH com o `ETag`, muda a governança com `If-Match`, registra a ocupação encontrada e a sinalização, lê o histórico em páginas e as divergências por inteiro, e lê os nomes dos usuários para o autor.

**Critérios de aceite:**
- `RoomsFacadeTest.statusVersionReturnsTheEtag`: `statusVersion(id)` devolve `RoomStatusVersion(status, etag)`; resposta sem `ETag` (ou em branco) é `ApiError.IncompatibleResponse`; `404 ROOM_NOT_FOUND` tipado.
- `changeHousekeepingSendsIfMatchAndExplicitFields`: `changeHousekeeping(current, transition, requiresInspection)` manda o `ETag` de `current` no `If-Match`, `transition` e `requiresInspection` sempre explícitos (o `Boolean` dado em `MARK_CLEAN`; `false` nas outras, mesmo que o chamador passe `true`), sem `Idempotency-Key`; devolve `RoomStatusVersion` com o `ETag` da resposta; `412` vira `ApiError.PreconditionFailed` e `428` o tipo que o `ApiExecutor` já dá; `422 HOUSEKEEPING_TRANSITION_NOT_ALLOWED` tipado.
- `recordObservationSendsTheGuestCount`: `recordObservation(id, occupancy, guestCount)` manda `occupancy`; `guestCount` nulo vai `Option.Undefined` e o número vai `Option.Some(n)` (ADR 0014, item 2); `guestCount` fora de 1..40, ou não nulo com `VACANT`, lança `LocalValidationException` antes da rede, sem o valor na mensagem; `400 GUEST_COUNT_INVALID` e `422 ROOM_INACTIVE` tipados.
- `setServiceFlagSendsTheFlag`: `setServiceFlag(id, flag)` manda o `flag`; devolve `RoomStatusVersion` com o `ETag` da resposta (sem `ETag`: `IncompatibleResponse`); `422 ROOM_NOT_OCCUPIED` tipado.
- `historyPageReadsTheCursor`: `historyPage(id, cursor, limit)` devolve `Page<RoomStatusChangeResponse>` com `nextCursor` em branco como nulo.
- `discrepanciesReadsEveryPage`: `discrepancies()` lê todas as páginas e devolve a lista na ordem do servidor.
- `AccountFacadeTest.userNamesReadsEveryPage`: `userNames()` lê `listUsers` página a página e devolve `UserNames` (id → nome), sem login, papéis nem outro campo; o `toString` de `UserNames` mostra só a contagem (`userNamesToStringHidesNames`); `403` sobe tipado (quem chama decide).
- Os enums de entrada são do `core`, como em `CashierFacade`, `ReservationsFacade` e `TracesFacade`: `HousekeepingTransition` (`MARK_DIRTY`, `MARK_CLEAN`, `MARK_INSPECTED`, `REJECT_INSPECTION`), `FoundOccupancy` (`VACANT`, `OCCUPIED`) e `RoomServiceFlag` (`NONE`, `DO_NOT_DISTURB`, `MAKE_UP_ROOM`), com nomes que não colidem com `RoomStatusResponse.Occupancy` e `.ServiceFlag`. Um `id` que não é UUID lança `IllegalArgumentException` antes da rede.
- Verificação: trio do `core` (`--tests '*RoomsFacade*' --tests '*AccountFacade*'`), do `app` (`--tests '*Room*'`) e do `demo-seed`, verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/` (`RoomsFacade.kt`, `Facades.kt`); testes em `core/src/test/.../facade/`.

**Tamanho:** ~40 min; 2 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: As ações no painel do mapa

**Objetivo:** a área Governança recebe da casca a sessão, as permissões e o usuário; o painel lateral do mapa oferece, conforme a permissão e a situação, mudar a governança, registrar a ocupação encontrada e a sinalização, com o `ETag` da leitura mais recente e o `412`, o `403` e o resultado desconhecido tratados.

**Critérios de aceite:**
- Fiação (ADR 0013):
  - `ShellState` guarda também o usuário do `me` que deu certo, como `user: SessionUser?` (`data class SessionUser(val id: String, val name: String)` em `com.zeny.desktop.app.shell`, com `toString` sem o nome), atribuído e zerado junto com as `permissions`.
  - `AreaContent` ganha o parâmetro `user: SessionUser? = null` **no fim da lista** (as 68 chamadas posicionais dos testes continuam compilando); o `AppRoot` passa `state.user` a partir do `state` que já tem, sem mudar a assinatura do `areaContent` do `ShellScreen`. Com `user` nulo (teste ou casca sem leitura), nenhum autor casa com "o próprio usuário" e a regra segue para os outros casos.
  - `HousekeepingMap(connection)` vira `HousekeepingArea(connection, sessionId, permissions, user)`; os estados nascem com a chave da porta, do `sessionId` e das permissões, e o quadro fica vazio enquanto a sessão ativa da conexão não é a da casca, como nas outras áreas.
  - Teste de casca `RoomMapShellTest.housekeepingAreaReceivesTheShellPermissions`: uma sessão sem `rooms.status.manage` não mostra nenhuma `room-action-<TRANSITION>`; com ela, mostra.
  - Regra do `C-M6` (conferida pelo orquestrador em 2026-11-26, `git log --format=%B -- <arquivo> | grep -c '^Soul: testador'`): `FakeRoomsSource.kt`, `RoomMapShellTest.kt`, `RoomMapScreenTest.kt` e `RoomDisplayTest.kt` dão 0 — o desenvolvedor pode estendê-los. Os `*AtaqueTest*` e o `RoomMapAtaqueSupport.kt` são do testador: o desenvolvedor não os edita; se a fiação obrigar a mudá-los, ele para e reporta (DONE_WITH_CONCERNS), e a mudança vai ao testador.
- `RoomsSource` ganha `statusVersion`, `changeHousekeeping`, `recordObservation` e `setServiceFlag` (implementados no `ServerConnection` sobre as fachadas; `FakeRoomsSource` estendido).
- Ciclo de vida e versão (o mesmo mecanismo que a Task 3 usa): o `RoomMapState` não muda. Os estados do painel (`RoomActionsState` aqui; `RoomHistoryState` na Task 3) nascem na composição do painel com `remember(source, sessionId, permissions, roomId)`, fecham com `DisposableEffect { onDispose { close() } }` (o `close` cancela a leitura e a escrita em voo da UH anterior) e recebem a versão do mapa por `onStatus(status: RoomStatusResponse)`, chamado por um `LaunchedEffect(state, selected.status)`. O painel mostra a maior versão entre a do mapa e a guardada pelo estado das ações (a própria escrita chega antes do SSE).
- `RoomActionsStateTest`:
  - `offeredTransitionsFollowTheCurrentStatus`: Suja → "Marcar limpa" (com "Deixar a inspeção pendente"); Limpa sem inspeção pendente → "Marcar inspecionada" e "Marcar suja"; Limpa com inspeção pendente → "Marcar inspecionada", "Reprovar inspeção" e "Marcar suja"; Inspecionada → "Marcar suja"; o `422 HOUSEKEEPING_TRANSITION_NOT_ALLOWED` de uma corrida mostra a mensagem do catálogo.
  - `actionsFollowThePermissions`: sem `rooms.status.manage`, nenhuma transição; sem `.observe`, sem a seção "Ocupação encontrada"; sem `.flag`, sem ações de sinalização (critério 2 da etapa: a Recepcionista do modelo tem só as de sinalização).
  - `forbiddenIsShownAndKeepsThePanel` (critério 2 da etapa: a ação forçada sem permissão, chamada direto no estado, recebe `403` e mostra a mensagem do catálogo; o painel e o mapa seguem).
  - `transitionUsesTheLatestEtag` e `actionAfterRealtimeChangeUsesTheFreshEtag`: o `If-Match` é o `ETag` da última `RoomStatusVersion` da UH; quando `onStatus` traz uma versão mais nova que a guardada, o estado relê antes de habilitar a ação; a resposta da escrita (transição ou sinalização) passa a ser a versão guardada.
  - `closeCancelsTheReadOfThePreviousRoom`: trocar a seleção fecha o estado, e a leitura em voo da UH anterior não altera o estado novo.
  - `preconditionFailedRereadsAndKeepsThePanel`: mensagem fixa do `412`, releitura, painel aberto, sem repetição automática.
  - `unknownResultWarnsAndRereads`: falha de rede numa escrita mostra "Não foi possível confirmar a alteração." e relê o status.
  - `guestCountIsParsedOrRefusedLocally` (Review Focus 3) e `serviceFlagIsOfferedOnlyWhenOccupied` (Review Focus 4).
  - `noDoubleSubmitWhileWriting`: enquanto uma escrita voa, as ações ficam desabilitadas.
  - `toString` dos estados sem dado.
- `RoomMapScreenTest` (tela): etiquetas `room-action-<TRANSITION>`, `room-requires-inspection`, `room-observation-vacant`, `room-observation-occupied`, `room-observation-count`, `room-observation-submit`, `error-guestCount`, `room-flag-<FLAG>`, `room-action-message`; o painel mostra a situação, a inspeção pendente e a sinalização em pt-BR.
- Verificação: trio do `app` (`--tests '*Room*' --tests '*Shell*' --tests '*AppRoot*'`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/rooms/` (`RoomsSource.kt`, `RoomActionsState.kt` novo, `RoomMapScreen.kt`, `RoomDisplay.kt` para os rótulos — o único arquivo de rótulos da área); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/shell/ShellState.kt` (com o `SessionUser`); `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `app/src/test/.../rooms/` e `.../shell/`.

**Tamanho:** ~60 min; 7 arquivos de produção.

**Depende de:** Task 1 (`RoomStatusVersion`, `statusVersion`, `changeHousekeeping`, `recordObservation`, `setServiceFlag`).

### Task 3: Histórico, divergências e a verificação ao vivo

**Objetivo:** o painel mostra o histórico de status da UH com autor, origem e hora no fuso do hotel; a área ganha a aba Divergências; uma verificação ao vivo prova a etapa contra o `zeny-front` com duas sessões.

**Critérios de aceite:**
- `RoomsSource` ganha `historyPage`, `discrepancies`, `userNames` e `businessDay()` (no `ServerConnection` sobre as fachadas; `FakeRoomsSource` estendido).
- `AuthorNamesTest`: `AuthorNames(source, permissions, user)`, criado no `HousekeepingArea` com a chave da porta, do `sessionId` e das permissões; `authorFollowsTheRule` (nulo → "Sistema"; o próprio usuário → o nome da casca; com `iam.users.read` → o nome lido; sem ela ou na falha → "Outro usuário"); `userNamesIsReadOnceAndOnlyWithThePermission` (sem a permissão, `userNames()` nunca é chamado; com ela, uma vez por área e sessão, na primeira necessidade, compartilhado pelo histórico e pelas divergências; uma falha não é repetida a cada linha); `toString` sem nomes.
- `RoomHistoryStateTest` (mesmo ciclo de vida e `onStatus` do `RoomActionsState`): ao abrir o painel, o histórico da UH é lido (primeira página); cada linha mostra o campo, "de → para" em pt-BR (situação, ocupação, sinalização e `true`/`false` como "Sim"/"Não"; número como número; nulo como "—"; texto desconhecido como "Outro (VALOR)"), a origem, o autor (`AuthorNames`) e a hora no fuso do hotel; `historyPagesAndToleratesUnknownValues` (Review Focus 5); `historyRefreshesWhenTheRoomChanges` (uma versão nova por `onStatus` relê a primeira página; a resposta de uma leitura mais velha é descartada); `historyFailureShowsRetry` (erro no histórico, inclusive `IncompatibleResponse`, não derruba o painel; "Tentar de novo" relê); `ownChangeShowsTheUserNameAndHotelTime` (critério 3 da etapa).
- `RoomDiscrepanciesStateTest`: a aba "Divergências" lista as UHs com o número, o tipo em pt-BR, o que a recepção diz e o que a governança encontrou (ocupação e número de hóspedes), o autor e a hora no fuso do hotel; lê ao abrir a aba e no "Atualizar"; vazio mostra "Nenhuma divergência entre a governança e a recepção."; erro mostra a mensagem com "Tentar de novo"; clicar numa linha abre a UH no painel do mapa (aba "Mapa").
- `RoomMapScreenTest` (histórico no painel): `room-history`, `room-history-row-<índice>`, `room-history-more` (traz a página seguinte) e `room-history-retry`. `RoomDiscrepanciesScreenTest` (aba): `housekeeping-tab-map` e `housekeeping-tab-discrepancies` trocam de aba; `discrepancy-row-<índice>` mostra a linha e, clicada, volta ao mapa com a UH aberta; `discrepancies-empty` no vazio; `discrepancies-refresh` relê.
- `LiveRoomGovernanceCheck` (opt-in por `ZENY_LIVE_HOUSEKEEPING=1`, no molde da `LiveRoomMapCheck`; com `ZENY_LIVE_URL`, `ZENY_LIVE_HOUSEKEEPER_*` e `ZENY_LIVE_VIEWER_*`; credenciais nunca impressas; nada além de ids e números de UH na saída):
  1. a Governanta, pelo state holder real sobre o `CoreConnection`, muda a governança de uma UH vaga; o `RoomMapState` da Recepcionista, em outra sessão, mostra a situação nova em até 2 s (critério 1 da etapa), medido como na `LiveRoomMapCheck`;
  2. o estado das ações da Recepcionista não oferece transição nem a seção "Ocupação encontrada"; a transição chamada direto no estado recebe `403` e mostra a mensagem do catálogo (critério 2);
  3. o histórico da UH, lido pelo state holder da Governanta, mostra a mudança com o nome dela, a origem "Manual" e a hora no fuso do hotel (critério 3);
  4. uma observação "Vaga" registrada numa UH que a recepção tem ocupada aparece na aba Divergências; a verificação desfaz o que fez (volta a situação de governança e registra a observação coerente, que tira a divergência; as observações ficam gravadas, porque o servidor só acrescenta), para não sujar o roteiro. Sem UH ocupada no ambiente (o seed deixa hospedados), o teste **falha** com a mensagem dizendo isso, nunca pula.
  O orquestrador roda: `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; ZENY_LIVE_HOUSEKEEPING=1 timeout 540 ./gradlew :app:test --tests '*LiveRoomGovernanceCheck' --rerun)`, com a contagem conferida no XML do JUnit (4 testes, 0 pulados).
- Verificação: trio do `app` (`--tests '*Room*' --tests '*Discrepanc*' --tests '*Shell*' --tests '*AppRoot*'`), verde; a verificação ao vivo roda pelo orquestrador.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/rooms/` (`AuthorNames.kt` novo, `RoomHistoryState.kt` novo, `RoomDiscrepanciesState.kt` novo, `RoomDiscrepanciesScreen.kt` novo, `RoomDisplay.kt` para os rótulos, `RoomMapScreen.kt`, `RoomsSource.kt`); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt` (as abas da área); testes em `app/src/test/.../rooms/` (com a verificação ao vivo).

**Tamanho:** ~60 min; 9 arquivos de produção. Está no teto: se estourar, não há 4ª fatia; o desenvolvedor reporta DONE_WITH_CONCERNS com o que ficou, e o orquestrador decide o corte (a aba Divergências é a parte independente).

**Depende de:** Task 1 (`historyPage`, `discrepancies`, `userNames`, `UserNames`) e Task 2 (`SessionUser`, a fiação da área, o ciclo de vida com `onStatus`, o painel com as ações que a verificação ao vivo usa).

## Interfaces

Existentes, consumidas:

```kotlin
// core.facade
class RoomsFacade { suspend fun statuses(): List<RoomStatusResponse>; suspend fun status(id: String): RoomStatusResponse /* … */ }
data class Me(val userId: String, val login: String, val name: String, val permissions: Set<String>)
class AccountFacade { suspend fun me(): Me }
class HotelFacade { suspend fun businessDay(): BusinessDay }   // BusinessDay(date, zone: ZoneId?)
class LocalValidationException(message: String) : IllegalArgumentException(message)
// core.http
class Page<I>(items: List<I>, nextCursor: String?); class ApiResponse<T>(value, etag, status)
// app.rooms
interface RoomsSource { /* statuses, roomTypes, room, status, events, realtimeStatus */ }
class RoomMapState(source: RoomsSource, scope: CoroutineScope)   // selected: RoomDetail?
```

Produzidas pela Task 1:

```kotlin
// core.facade
data class RoomStatusVersion(val status: RoomStatusResponse, val etag: String)
class RoomsFacade {
    suspend fun statusVersion(id: String): RoomStatusVersion
    suspend fun changeHousekeeping(current: RoomStatusVersion, transition: HousekeepingTransition, requiresInspection: Boolean): RoomStatusVersion
    suspend fun recordObservation(id: String, occupancy: FoundOccupancy, guestCount: Int?): HousekeepingObservationResponse
    suspend fun setServiceFlag(id: String, flag: RoomServiceFlag): RoomStatusVersion
    suspend fun historyPage(id: String, cursor: String?, limit: Int = 50): Page<RoomStatusChangeResponse>
    suspend fun discrepancies(): List<RoomDiscrepancyResponse>
}
enum class HousekeepingTransition { MARK_DIRTY, MARK_CLEAN, MARK_INSPECTED, REJECT_INSPECTION }
enum class FoundOccupancy { VACANT, OCCUPIED }
enum class RoomServiceFlag { NONE, DO_NOT_DISTURB, MAKE_UP_ROOM }
class UserNames(/* id → nome */) { fun nameOf(userId: String): String? }   // toString só com a contagem
class AccountFacade { suspend fun userNames(): UserNames }   // exige iam.users.read
```

Produzidas pela Task 2:

```kotlin
// app.shell
data class SessionUser(val id: String, val name: String)   // toString sem o nome; ShellState.user: SessionUser?
// app
internal fun AreaContent(area, connection, sessionId, permissions, onShiftChanged = {}, onOpenShift = {}, user: SessionUser? = null)
// app.rooms
interface RoomsSource {
    suspend fun statusVersion(id: String): RoomStatusVersion
    suspend fun changeHousekeeping(current: RoomStatusVersion, transition: HousekeepingTransition, requiresInspection: Boolean): RoomStatusVersion
    suspend fun recordObservation(id: String, occupancy: FoundOccupancy, guestCount: Int?): HousekeepingObservationResponse
    suspend fun setServiceFlag(id: String, flag: RoomServiceFlag): RoomStatusVersion
}
class RoomActionsState(source: RoomsSource, scope: CoroutineScope, roomId: String, permissions: Set<String>) {
    fun onStatus(status: RoomStatusResponse)   // a versão do mapa; relê se for mais nova que a guardada
    fun close()
}
```

Produzidas pela Task 3:

```kotlin
// app.rooms
interface RoomsSource {
    suspend fun historyPage(id: String, cursor: String?): Page<RoomStatusChangeResponse>
    suspend fun discrepancies(): List<RoomDiscrepancyResponse>
    suspend fun userNames(): UserNames
    suspend fun businessDay(): BusinessDay
}
class AuthorNames(source: RoomsSource, permissions: Set<String>, user: SessionUser?) { suspend fun authorOf(userId: String?): String }
class RoomHistoryState(source: RoomsSource, scope: CoroutineScope, roomId: String, authors: AuthorNames) { fun onStatus(status: RoomStatusResponse); fun close() }
class RoomDiscrepanciesState(source: RoomsSource, scope: CoroutineScope, authors: AuthorNames)
```
