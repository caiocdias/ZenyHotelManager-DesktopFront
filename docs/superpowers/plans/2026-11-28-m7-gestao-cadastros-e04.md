# M7 E04 — Grupos, bloqueios e inventário — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` com TDD; os passos ficam com ele.

**Goal:** o gerente cria pelo app bloqueios de UHs para grupos, acompanha o pick-up por tipo e noite, converte unidades em reservas (pick-up de uma reserva e rooming list de até 30), ajusta o limite de overbooking por tipo de UH e período e pede a recontagem do inventário.

**Architecture:** duas fachadas novas no `core` (a única porta para o `sdk`): `RoomInventoryFacade` (`GET /room-type-inventory`, `POST …/overbooking-limit` e `POST …/recount`) e `RoomBlocksFacade` (`/room-blocks` com `pick-up` e `rooming-list`). No `app`, a seção nova "Grupos" da "Gestão", com as abas "Bloqueios" e "Inventário", uma porta `GroupsSource` na `ServerConnection` e os padrões dos cadastros anteriores (`RegistryVersion`, `SaveFailure`, `FieldInput`, `Intent` do `core/http` para a `Idempotency-Key`, `MoneyInput` do `design` para a tarifa do grupo). O titular do bloqueio e o hóspede de cada reserva do pick-up reusam as buscas que já existem (`GuestPickerPanel` da recepção e `GuestCompanyPicker` dos hóspedes).

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml` (pin `c942a356df5f`), Ktor `MockEngine` nos testes do `core`, testes de estado e de UI Compose no `app`.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E04 — Grupos, bloqueios e inventário", e o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md`, §6.2 e §7. O workspace traz a seção da etapa em `etapa.md`. O contrato das operações está em `api/openapi.yaml` (`/api/v1/room-blocks` e `/api/v1/room-type-inventory`, schemas `RoomBlockRequest`, `RoomBlockChangeRequest`, `RoomBlockResponse`, `BlockAllocationRequest`/`Response`, `BlockPickUpRequest`, `RoomingListRequest`, `BlockReservationDto`, `OverbookingLimitRequest`/`Response`, `InventoryRecountRequest`/`Response`, `InventoryResponse`).

**Riscos:** concorrência (o `PUT` do bloqueio com `If-Match`, `412` e `428`; criar o bloqueio, o pick-up e a rooming list com `Idempotency-Key` por intenção, sem duplicar no duplo clique nem na repetição depois de resultado desconhecido).

> Não entram em `Riscos:` (ruling do orquestrador, como na E07): a tarifa do grupo é digitada e convertida pelo `MoneyInput` já existente e nenhum valor é calculado no front; a autorização é do servidor, e o front só mostra o que as permissões efetivas leem e escrevem.

> Rulings de escopo do orquestrador: (1) "importa ou edita a rooming list" do objetivo é atendido pela edição no app (até 30 linhas); importar arquivo traria parsing de entrada externa e fica fora. (2) Cada reserva do pick-up e da rooming list tem no máximo um hóspede, escolhido entre os perfis existentes (`guests` com um `primary: true`); sem escolha, `guests` vai vazio e o titular é o principal, como o contrato diz. Acompanhantes ficam para o detalhe da reserva (M3). (3) A liberação do bloqueio não existe no contrato do pin (só `releasedAt` na resposta) e não entra.

## Revisão de arquitetura

Dispensada. Conferido: a etapa não cria nem contraria ADR (aplica os ADRs 0013, 0014 e 0016 como os cadastros anteriores), não quebra contrato público (só consome operações do pin), não faz migração, não muda fronteira de módulo (as duas fachadas ficam no `core`, as telas no `app`, nada no `sdk`, no `design` ou no `demo-seed`) e não traz peça nova de runtime. A seção na "Gestão", e não na área "Reservas", segue o roadmap (M7 "Gestão e cadastros"); o pick-up fica no detalhe do bloqueio porque só existe a partir dele.

## Global Constraints

- Nada de JSON ou `code` cru na tela; enum desconhecido do servidor (o `status` do bloqueio é `x-extensible-enum`) é tolerado com rótulo genérico, sem quebrar.
- Uma `Idempotency-Key` por intenção (criar o bloqueio, o pick-up e a rooming list), com o `Intent` do `core/http`; a repetição da mesma intenção reusa a chave; a chave nova só nasce com um formulário novo.
- `ETag` e `If-Match` no `PUT /room-blocks/{id}`; `412` tratado com "O cadastro mudou; relido" e o formulário relido.
- Permissões efetivas, com o servidor decidindo; o front nunca decide delegação nem escopo e trata o `403`.
- ADR 0014: todo campo com padrão vai explícito (`weekdays` do limite de overbooking vai com a lista escolhida, vazia = todos; `segment` da reserva do pick-up vai `EVENT` explícito; `origin` sempre escolhida).
- ADR 0016: no `PUT` do bloqueio, as unidades das noites a partir da data operacional que a tela não mudou vão com o valor lido (a tela remonta `allocations` das noites lidas `>= data operacional`; as anteriores nunca vão, como o contrato manda).
- Cadastros são desativados, não apagados; o bloqueio não é apagado.
- Ação recusada com `APPROVAL_REQUIRED` passa pelo diálogo do M1.
- O servidor é só leitura; o commit fixado não muda.
- UI em pt-BR, código e identificadores em inglês.
- Recorte de inauguração: priorize o fluxo de criar o bloqueio e fazer o pick-up; relatório e exportação ficam fora.
- Verificação da tarefa, por módulo tocado: `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, e no `app` também `:app:detektMain :app:detektTest` (o `:app:detekt` não faz a análise com tipos). Todo comando com `timeout` (Gradle: `timeout 1800`); nenhum laço de espera.

## Review Focus

1. Duplo clique em "Criar bloqueio", "Converter" (pick-up) e "Criar reservas" (rooming list) manda uma requisição só; repetir depois de resultado desconhecido reusa a mesma `Idempotency-Key`; o `Idempotent-Replayed` não cria aviso de erro.
2. Alterar só o nome de um bloqueio com noites passadas manda as noites `>= data operacional` com a quantidade e a tarifa lidas e nenhuma noite anterior (senão `422 ROOM_BLOCK_PERIOD_IN_PAST`); `412` relê o formulário.
3. Recusas do servidor em pt-BR, com o formulário aberto: `409 ROOM_TYPE_UNAVAILABLE`, `422 ROOM_TYPE_NOT_IN_PLAN` (no campo do tipo), `422 ROOM_BLOCK_BELOW_PICK_UP`, `409 ROOM_BLOCK_RELEASED`, `422 ROOM_BLOCK_CUTOFF_PASSED`, `422 ROOM_BLOCK_DATES_NOT_COVERED`, `409 ROOM_BLOCK_UNAVAILABLE`, `422 INVENTORY_PERIOD_IN_PAST`, `422 INVENTORY_DATE_OUT_OF_HORIZON`.
4. Entradas locais recusadas no campo, sem rede: quantidade fora de 1 a 50, tarifa inválida, fim antes do início, saída igual ou antes da chegada (sem day use), limite de overbooking fora de 0 a 50, nenhum tipo escolhido, mais de 30 linhas na rooming list, bloqueio de empresa sem titular da reserva agrupadora.
5. Sem `reservations.blocks.manage` a aba "Bloqueios" é só leitura (sem "Novo" e sem "Editar"); sem `reservations.blocks.pickup` não há "Converter" nem "Rooming list"; sem `reservations.inventory.manage` a aba "Inventário" só consulta; o `403` vira aviso, não quebra.

Cada linha tem o teste na fatia dona (Critérios de aceite abaixo).

---

### Task 1: Gestão → Grupos → Inventário (consulta, limite de overbooking e recontagem)

**Objetivo:** a seção "Grupos" da "Gestão" nasce com a aba "Inventário": o gerente escolhe um tipo de UH e um período e vê, por data, total, vendidas, bloqueadas, em OOO, limite de overbooking e disponível (negativo = sobrevendido, destacado); com `reservations.inventory.manage`, define o mesmo limite para vários tipos num período e dias da semana, e pede a recontagem de um período, vendo o resultado (linhas mudadas, datas, tipos recontados).

**Critérios de aceite:**
- Fachada: `RoomInventoryFacadeTest` (`inventorySendsTypeAndPeriod`, `overbookingLimitSendsEveryFieldExplicitly` — `weekdays` vazia vai `[]`, não omitida —, `recountSendsPeriod`, `problemCodesBecomeApiErrors`).
- Estado: `InventoryStateTest` (`showsCountersPerDateAndFlagsOversold`, `limitOutsideZeroToFiftyIsRefusedWithoutNetwork`, `noRoomTypeChosenIsRefusedWithoutNetwork`, `endBeforeStartIsRefusedWithoutNetwork`, `limitChangeRereadsTheShownInventory` — critério 2 da etapa: depois do `200`, a grade do tipo consultado é relida e mostra o limite novo —, `periodInPastAndOutOfHorizonShowInPortuguese`, `recountShowsTheResultAndRereads`, `doubleClickSendsOneRequest`).
- Permissão (critério 2 da etapa): sem `reservations.inventory.manage`, a aba consulta mas não tem "Definir limite" nem "Recontar"; `403` vira aviso. Teste: `InventoryStateTest.withoutManageOnlyReads` e `ManagementAreaTest` (a seção "Grupos" aparece com `reservations.blocks.read` ou `reservations.availability.read`; a aba "Inventário" só com `reservations.availability.read`).
- A área "Gestão" também abre com `reservations.blocks.manage`, `reservations.blocks.pickup` e `reservations.inventory.manage`. Teste: `AreasTest`.
- Verificação da tarefa: trios do `core` (`--tests '*RoomInventory*'`) e do `app` (`--tests '*InventoryState*' --tests '*ManagementArea*' --tests '*Areas*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/RoomInventoryFacade.kt` (novo), `core/.../ZenyCore.kt`, `core/.../error/ErrorCatalog.kt` (códigos `INVENTORY_*` e `OVERBOOKING_LIMIT_INVALID` em pt-BR, se faltarem); `app/.../management/` (novos: `GroupsSection.kt`, `GroupsSource.kt`, `GroupsText.kt`, `InventoryState.kt`, `InventoryScreen.kt`), `ManagementArea.kt`, `app/.../session/ServerConnection.kt`, `app/.../shell/Areas.kt`; testes correspondentes.

**Tamanho:** ~45 min, 9 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `RoomInventoryFacade` no `core`: `suspend fun inventory(roomTypeId: String, from: LocalDate, to: LocalDate): InventoryResponse`, `suspend fun setOverbookingLimit(input: OverbookingLimitInput): OverbookingLimitResponse` (`data class OverbookingLimitInput(roomTypeIds: List<String>, from: LocalDate, to: LocalDate, limit: Int, weekdays: Set<DayOfWeek>)`), `suspend fun recount(from: LocalDate?, to: LocalDate?): InventoryRecountResponse`; exposta como `ZenyCore.roomInventory`.
- `GroupsSource` no `app` (interface; a Task 2 acrescenta os métodos dos bloqueios) com os três métodos acima e `suspend fun roomTypes(): List<RoomTypeResponse>` (os ativos, para as escolhas), mais `ServerConnection.groupsSource(): GroupsSource?`.
- `GroupsSection(source, sessionId, permissions)` com o `enum GroupsTab { BLOCKS, INVENTORY }`; nesta fatia só `INVENTORY` é oferecida.

---

### Task 2: Gestão → Grupos → Bloqueios (lista, detalhe, criar e alterar)

**Objetivo:** a aba "Bloqueios": lista por cursor (mais novo primeiro, filtro Ativos/Liberados/Todos) com código, nome, titular, data de corte, situação e "contratadas / convertidas"; o detalhe mostra a grade por tipo de UH e noite (contratadas, convertidas, liberadas, restantes, tarifa) e a conta master; com `reservations.blocks.manage`, "Novo" e "Editar".

**Critérios de aceite:**
- Criar: nome, titular hóspede **ou** empresa (as duas buscas existentes; nunca os dois), plano tarifário ativo, data de corte e uma ou mais linhas de unidades (tipo de UH do plano, de, até, quantidade por noite, tarifa do grupo). Teste: `RoomBlocksFacadeTest.createSendsIdempotencyKeyAndEveryField` e `RoomBlockFormStateTest` (`holderIsGuestOrCompanyNeverBoth`, `onlyRoomTypesOfThePlanAreOffered`, `quantityOutsideOneToFiftyIsRefusedWithoutNetwork`, `invalidRateIsRefusedWithoutNetwork`, `endBeforeStartIsRefusedWithoutNetwork`, `doubleClickCreatesOnce`, `unknownResultRetryReusesTheKey`).
- Critério 1 da etapa (parte da disponibilidade): o bloqueio criado reduz a disponibilidade. Prova: `RoomBlockFormStateTest.createdBlockRereadsTheListAndTheInventory` (depois do `201`, a lista é relida e a aba "Inventário", se aberta no mesmo tipo, relê a grade, que vem do servidor com `blocked` maior) e a inspeção manual contra o `zeny-front`, quando houver servidor (ver handoff).
- Alterar: nome, data de corte e as unidades das noites a partir da data operacional, com `If-Match`; as noites anteriores não aparecem editáveis e nunca vão; o que a tela não mudou vai com o valor lido (ADR 0016). Teste: `RoomBlocksFacadeTest.changeSendsIfMatch`, `RoomBlockFormStateTest` (`editSendsOnlyNightsFromTheOperationalDateWithReadValues`, `preconditionFailedRereadsTheForm`, `belowPickUpAndReleasedShowInPortuguese`).
- Recusas do servidor (Review Focus 3) no campo ou no aviso, em pt-BR, com o formulário aberto: `RoomBlockFormStateTest.serverRefusalsKeepTheFormOpen` (parametrizado com `ROOM_TYPE_UNAVAILABLE`, `ROOM_TYPE_NOT_IN_PLAN` no campo do tipo, `ROOM_BLOCK_CUTOFF_IN_PAST`, `ROOM_BLOCK_PERIOD_IN_PAST`, `INVENTORY_DATE_OUT_OF_HORIZON`, `RATE_PLAN_INACTIVE`, `COMPANY_INACTIVE`, `GUEST_ANONYMIZED`).
- Lista e detalhe: `RoomBlocksStateTest` (`listsByCursorAndFiltersByStatus`, `unknownStatusGetsAGenericLabel`, `detailShowsUnitsPerTypeAndNight`, `withoutManageHasNoCreateNorEdit`, `forbiddenBecomesANotice`).
- A seção "Grupos" passa a oferecer a aba "Bloqueios" com `reservations.blocks.read`. Teste: `ManagementAreaTest`.
- O `roteiro-inauguracao.md`, na tabela de "Cadastros iniciais", ganha a linha "Bloqueios de grupo e overbooking (se houver grupo)" → "Gestão → Grupos (Bloqueios e Inventário)"; `bash tests/run.sh tests/test_roteiro_inauguracao.sh` verde (o teste passa a fixar a linha).
- Verificação da tarefa: trios do `core` (`--tests '*RoomBlocks*'`) e do `app` (`--tests '*RoomBlock*' --tests '*ManagementArea*'`), com `:app:detektMain :app:detektTest`, e `bash tests/run.sh tests/test_roteiro_inauguracao.sh`.

**Áreas tocadas:** `core/.../facade/RoomBlocksFacade.kt` (novo), `core/.../ZenyCore.kt`, `core/.../error/ErrorCatalog.kt` (códigos `ROOM_BLOCK_*`, `ROOM_TYPE_NOT_IN_PLAN`, `ROOM_TYPE_UNAVAILABLE`, se faltarem); `app/.../management/` (novos: `RoomBlocksState.kt`, `RoomBlocksScreen.kt`, `RoomBlockFormState.kt`, `RoomBlockFormDialog.kt`), `GroupsSource.kt`, `GroupsSection.kt`, `GroupsText.kt`, `app/.../session/ServerConnection.kt`; `docs/demo/roteiro-inauguracao.md`, `tests/test_roteiro_inauguracao.sh`; testes correspondentes.

**Tamanho:** ~60 min, 10 arquivos de produção.

**Depende de:** Task 1 (`GroupsSource`, `GroupsSection`, `GroupsText`).

**Interfaces (produz):**
- `RoomBlocksFacade` no `core`: `suspend fun blocks(status: String?, cursor: String?, limit: Int): Page<RoomBlockResponse>` (ou a forma de página que as fachadas existentes já usam), `suspend fun block(id: String): RegistryVersion<RoomBlockResponse>`, `suspend fun create(input: RoomBlockInput, intent: Intent): RoomBlockResponse`, `suspend fun change(id: String, input: RoomBlockChangeInput, etag: String): RegistryVersion<RoomBlockResponse>`; `data class BlockAllocationInput(roomTypeId: String, from: LocalDate, to: LocalDate, quantity: Int, rate: BigDecimal)`, `data class RoomBlockInput(name: String, holderGuestId: String?, holderCompanyId: String?, ratePlanId: String, cutoffDate: LocalDate, allocations: List<BlockAllocationInput>)`, `data class RoomBlockChangeInput(name: String, cutoffDate: LocalDate, allocations: List<BlockAllocationInput>)`; exposta como `ZenyCore.roomBlocks`.
- `GroupsSource` ganha esses métodos e `suspend fun ratePlans(): List<RatePlanResponse>` (os ativos, com `roomTypeIds`) e `suspend fun operationalDate(): LocalDate` (da fonte que a casca já usa).
- `RoomBlocksState.openDetail(id: String)` e `RoomBlocksState.reloadDetail()` (a Task 3 chama depois de converter).

---

### Task 3: Pick-up e rooming list no detalhe do bloqueio

**Objetivo:** no detalhe de um bloqueio ativo, com `reservations.blocks.pickup`, "Converter" abre o pick-up de uma reserva e "Rooming list" abre uma lista editável de 1 a 30 reservas criadas de uma vez (tudo ou nada); depois do `201`, o app mostra o código da reserva agrupadora e o detalhe relido mostra as convertidas a mais.

**Critérios de aceite:**
- Cada reserva: tipo de UH (só os do bloqueio), chegada e saída dentro das noites do bloqueio (sem day use), adultos (mínimo 1), idades das crianças, pedidos especiais (até 1000) e, opcional, um hóspede existente (vai `guests = [{guestId, primary: true}]`; sem ele, `guests = []`); `segment` vai `EVENT` explícito. Na agrupadora: origem (obrigatória, rótulos em pt-BR) e titular hóspede, opcional num bloqueio de hóspede e obrigatório num bloqueio de empresa. Teste: `RoomBlocksFacadeTest` (`pickUpSendsIdempotencyKeyAndEveryField`, `roomingListSendsEveryReservation`) e `BlockPickUpStateTest` (`departureNotAfterArrivalIsRefusedWithoutNetwork`, `datesOutsideTheBlockAreRefusedWithoutNetwork`, `companyBlockRequiresHolder`, `moreThanThirtyRowsIsRefused`, `guestChosenGoesAsPrimary`, `noGuestSendsEmptyGuests`).
- Critério 1 da etapa (parte do pick-up): o pick-up de uma reserva aparece no bloqueio. Teste: `BlockPickUpStateTest.successShowsTheBookingCodeAndRereadsTheBlock` (depois do `201`, `RoomBlocksState.reloadDetail()` é chamado e o detalhe mostra `pickedUp` e `totalPickedUp` do servidor).
- Concorrência: `BlockPickUpStateTest` (`doubleClickConvertsOnce`, `unknownResultRetryReusesTheKey`, `replayedResponseIsSuccess`).
- Recusas em pt-BR com o diálogo aberto: `BlockPickUpStateTest.serverRefusalsKeepTheDialogOpen` (parametrizado com `ROOM_BLOCK_RELEASED`, `ROOM_BLOCK_CUTOFF_PASSED`, `ROOM_BLOCK_DATES_NOT_COVERED`, `ROOM_BLOCK_UNAVAILABLE`, `STAY_INVALID`).
- Sem `reservations.blocks.pickup`, nem bloqueio liberado, não há "Converter" nem "Rooming list". Teste: `RoomBlocksStateTest.pickUpActionsNeedPermissionAndActiveBlock`.
- Verificação da tarefa: trios do `core` (`--tests '*RoomBlocks*'`) e do `app` (`--tests '*BlockPickUp*' --tests '*RoomBlocks*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/RoomBlocksFacade.kt`; `app/.../management/` (novos: `BlockPickUpState.kt`, `BlockPickUpDialog.kt`), `RoomBlocksScreen.kt`, `RoomBlocksState.kt`, `GroupsSource.kt`, `GroupsText.kt`; testes correspondentes.

**Tamanho:** ~45 min, 6 arquivos de produção.

**Depende de:** Task 2 (`RoomBlocksFacade`, `RoomBlocksState.openDetail`/`reloadDetail`, `GroupsSource`).

**Interfaces (produz):**
- `RoomBlocksFacade.pickUp(id: String, input: BlockPickUpInput, intent: Intent): BookingResponse` e `RoomBlocksFacade.roomingList(id: String, input: RoomingListInput, intent: Intent): BookingResponse`; `data class BlockReservationInput(roomTypeId: String, arrival: LocalDate, departure: LocalDate, adults: Int, childAges: List<Int>, specialRequests: String?, guestId: String?)`, `data class BlockPickUpInput(holderGuestId: String?, origin: String, reservation: BlockReservationInput)`, `data class RoomingListInput(holderGuestId: String?, origin: String, reservations: List<BlockReservationInput>)`.
