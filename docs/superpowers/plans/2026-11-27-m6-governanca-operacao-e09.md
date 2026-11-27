# M6 E09 — Tarefas do dia e distribuição — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** a área Governança ganha a aba "Tarefas" (as tarefas de uma data, por padrão a data operacional, na ordem do servidor, com o detalhe e a tarefa avulsa) e a aba "Plano do dia" (sugerir, ajustar e publicar a distribuição entre as camareiras escaladas), as duas ao vivo pelo tópico `housekeeping`; o seed passa a criar tarefas avulsas para haver material, e a Recepcionista do seed ganha a leitura dos tipos de limpeza, que o modelo dela não tem (pedido PF-07).

**Architecture:** uma `HousekeepingTasksFacade` nova no `core` (com `HousekeepingApi` em `Apis`) lê as tarefas da data (cursor), uma tarefa, os tipos de limpeza (`listCleaningTypes`, com `housekeeping.config.read`) e as áreas comuns (`listAreas`, com `rooms.registry.read`), solicita a avulsa e opera o plano do dia (`getAssignmentPlan`, `suggestAssignmentPlan`, `adjustAssignmentPlan` — o primeiro `PATCH` —, `publishAssignmentPlan`, com `ETag`/`If-Match`). A área Governança passa a aparecer com `rooms.status.read` **ou** `housekeeping.tasks.read`; as abas do mapa, das divergências e dos bloqueios ficam com `rooms.status.read`, "Tarefas" com `housekeeping.tasks.read` e "Plano do dia" com `housekeeping.assignments.manage` (ADR 0013). O tópico `housekeeping` é assinado pela aba "Tarefas" e pela "Plano do dia" só com `housekeeping.tasks.read`. As camareiras do plano vêm da escala da data (`StaffFacade.scheduleOf`, setor de chave `HOUSEKEEPING`). O `demo-seed` ganha um `HousekeepingSeeder` (avulsas idempotentes) e acrescenta `housekeeping.config.read` ao perfil de demo da Recepção. Nenhuma dependência nova, nenhum módulo novo.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, SDK gerado (`HousekeepingApi`, `RoomsApi`), `RealtimeClient`, `StaffFacade`, JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "E09 — Tarefas do dia e distribuição" (com "Contexto confirmado", tarefas de governança, H4, e o ADR 0015); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §1, §2, §6.2 e §7; ADRs 0008, 0013, 0014, 0015 e 0016. Contrato: `api/openapi.yaml` (`listHousekeepingTasks`, `getHousekeepingTask`, `requestHousekeepingTask`, `getAssignmentPlan`, `suggestAssignmentPlan`, `adjustAssignmentPlan`, `publishAssignmentPlan`, `listCleaningTypes`, `listAreas`, `listScheduleEntries`). Base: as abas da Governança (E01/E02: `HousekeepingTabs` em `RoomDiscrepanciesScreen.kt`, `HousekeepingArea` em `AppRoot.kt`), a E06 (escala), a E08 (assinatura de tópico por permissão, primeiro `Ready`, versão) e o seed com perfil de demo da Recepção (`UserSeeder.ensureDepartmentsRole`, PF-01).

**Riscos:** autenticação ou autorização (`housekeeping.tasks.read`, `.request`, `.assignments.manage` e `housekeeping.config.read` decidem abas, ações e nomes; a Camareira, só com `housekeeping.tasks.execute` `OWN`, não vê as tarefas — ADR 0015; o seed amplia o perfil da Recepção com uma leitura); dado pessoal ou segredo (as observações da avulsa — texto livre que o servidor manda não conter dado de hóspede —; nomes das camareiras); concorrência (`If-Match`/`412` no plano; `409 CONCURRENT_UPDATE`; eventos `housekeeping.task` e `housekeeping.assignment-plan`, `reset`, primeiro `Ready`, respostas fora de ordem; duas sessões); migração ou escrita destrutiva de dados (a publicação grava nas tarefas e devolve a `PENDING` as retiradas; o seed cria tarefas e muda o perfil da Recepção no ambiente); parsing de entrada externa não confiável (`status`, `source`, `refusalReason` e o `status` do plano extensíveis; a data digitada; as observações até 500 caracteres).

## Fatos do contrato e do código, conferidos em 2026-11-27 (servidor fixado `c942a356df5f`)

- `GET /api/v1/housekeeping-tasks` (`date` — sem ele, a data operacional —, filtros, cursor, `limit` até 200): as da data, **primeiro as UHs com chegada prevista, depois por prioridade (mais alta primeiro) e id** — a tela mostra na ordem da resposta, sem reordenar. `HousekeepingTaskResponse`: `id`, `date`, `roomId`/`areaId` (um dos dois), `cleaningTypeId`, `status` (`PENDING|ASSIGNED|IN_PROGRESS|PAUSED|AWAITING_INSPECTION|REJECTED|DONE|REFUSED|CANCELLED`, extensível), `source` (`CHECKOUT|ROOM_MOVE|STAYOVER|PRE_ARRIVAL|SCHEDULED|AD_HOC`, extensível), `priority` 1–5, `credits`, `arrivalExpected`, `assignedEmployeeId`/`assignmentPosition` (anuláveis), `notes` (anulável, até 500), `refusalReason` (extensível), `hasConflict`, `createdAt`/`updatedAt`/`startedAt`/`finishedAt`, `workedSeconds`, `version` pelo `ETag`. `GET …/{id}`: `404 HOUSEKEEPING_TASK_NOT_FOUND`.
- `POST /api/v1/housekeeping-tasks` (`housekeeping.tasks.request`; sem `Idempotency-Key` no contrato): `{cleaningTypeId (obrigatório), roomId | areaId (exatamente um), date (anulável: a corrente), notes (anulável, até 500)}` → `201`. Recusas: `HOUSEKEEPING_TASK_LOCATION_INVALID`, `…_UNKNOWN_LOCATION`, `…_UNKNOWN_CLEANING_TYPE`, `…_LOCATION_INACTIVE`, `CLEANING_TYPE_INACTIVE`, `…_DATE_INVALID` (antes da operacional ou mais de 30 dias depois), `409 HOUSEKEEPING_TASK_ALREADY_EXISTS` (mesmo local, data e tipo, em qualquer status). A criação **não** publica no tópico.
- Plano: `GET /api/v1/assignment-plans/{date}` (`housekeeping.tasks.read`; `404 ASSIGNMENT_PLAN_NOT_FOUND` = sem plano), `AssignmentPlanResponse` (`id`, `date`, `status` `DRAFT|PUBLISHED` extensível, `items[]` `{taskId, employeeId, position}` por camareira e posição, `unassigned[]` taskIds), `ETag` = versão. `POST …/{date}/suggest` (corpo opcional `{employeeIds?}`; com plano existente exige `If-Match`), `PATCH /api/v1/assignment-plans/{date}` (`AssignmentAdjustRequest {items?: [{taskId, employeeId (nulo: no plano sem camareira), position (1–1000; omitido: no fim)}], remove?: [taskId]}`; volta a `DRAFT`), `POST …/{date}/publish` (`AssignmentPlanPublicationResponse {id, date, status, version, notified, notNotified[]}`; publica `housekeeping.assignment-plan`). Todos com `housekeeping.assignments.manage` e `If-Match` (ausente `428`, diferente `412`). Recusas: `ASSIGNMENT_PLAN_DATE_INVALID` (fora de operacional..+7), `ASSIGNMENT_PLAN_NOT_FOUND`, `ASSIGNMENT_UNKNOWN_TASK`, `ASSIGNMENT_TASK_NOT_ASSIGNABLE` (com os ids em `errors[].field` na publicação), `ASSIGNMENT_EMPLOYEE_NOT_SCHEDULED`, `HOUSEKEEPING_DATA_INVALID` (nenhuma mudança ou tarefa repetida). A sugestão e o ajuste não publicam no tópico.
- Tópico `housekeeping` (exige `housekeeping.tasks.read`): `housekeeping.task` (a cada transição e inspeção, com `id` e versão, sem dado de hóspede) e `housekeeping.assignment-plan` (só na publicação).
- `GET /api/v1/cleaning-types` (`housekeeping.config.read`, que nos modelos só o Gerente e a Governanta têm): `id`, `code`, `name`, `key`, `active`, `defaultPriority`, `requiresInspection`. `GET /api/v1/areas` (`rooms.registry.read`: Gerente, Recepção e Governanta): áreas comuns com nome. A **Recepção não lê os tipos de limpeza**, e a avulsa exige o `cleaningTypeId` (`checkNotNull` no servidor fixado): sem a leitura, a Recepção não teria como pedir a avulsa → PF-07 e o perfil de demo do seed (decisão abaixo).
- Modelos (ADR 0015 e `HousekeepingPermissions.kt` do servidor fixado): Gerente e Governanta têm tudo; a Recepção tem `housekeeping.tasks.read` e `.request`; a Camareira só `housekeeping.tasks.execute` `OWN` (e nenhuma de `rooms.status.read` ou `rooms.registry.read`): não vê a Governança.
- Catálogo (`ErrorCatalog.kt`): os códigos de `ASSIGNMENT_*`, `HOUSEKEEPING_TASK_*`, `HOUSEKEEPING_DATA_INVALID` e `CLEANING_TYPE_*` já têm mensagem.
- `app`: as abas da Governança são `HousekeepingTab` (`RoomDiscrepanciesScreen.kt`), compostas em `HousekeepingArea` (`AppRoot.kt`); `RoomsSource` dá o número das UHs; a `StaffFacade` (E06) lê a escala da data e os setores. `AreasAtaqueTest`, `LiveServerAtaqueCheck` e o teste do construtor do `AdminContext` são do testador.
- `demo-seed`: o `UserSeeder` garante a role "Consulta de setores (demo)" (`staff.employees.read`, PF-01) e a liga à Recepcionista; o `ChecklistSeeder`/`StaffSeeder` são o molde de seeder com o administrador e linha própria no `SeedReport` (nunca `SeedItem`).

## Global Constraints

- Nada de JSON, `code` cru, enum cru nem id na tela; `code` desconhecido mostra o `detail` (design §6.2). Valor extensível desconhecido: "Outro (VALOR)".
- Rótulos: tarefa `PENDING` "Pendente", `ASSIGNED` "Atribuída", `IN_PROGRESS` "Em andamento", `PAUSED` "Pausada", `AWAITING_INSPECTION` "Aguardando inspeção", `REJECTED` "Reprovada", `DONE` "Concluída", `REFUSED` "Recusada", `CANCELLED` "Cancelada"; origem `CHECKOUT` "Saída", `ROOM_MOVE` "Troca de UH", `STAYOVER` "Permanência", `PRE_ARRIVAL` "Pré-chegada", `SCHEDULED` "Faxina programada", `AD_HOC` "Avulsa"; recusa `DO_NOT_DISTURB` "Não perturbe", `GUEST_REFUSED` "Recusada pelo hóspede"; plano `DRAFT` "Rascunho", `PUBLISHED` "Publicado"; "Chegada prevista" quando `arrivalExpected`; prioridade "Prioridade N"; créditos "N créditos" ("1 crédito").
- Local: "UH <número>" (número pelo `RoomsSource`; desconhecido "UH") ou o nome da área (com `rooms.registry.read`; sem ela ou desconhecida, "Área"). Tipo de limpeza: o `name` (com `housekeeping.config.read`; sem ela ou desconhecido, "Tipo de limpeza"). Camareira: o nome da escala da data (com `staff.schedule.read`; sem ela ou desconhecida, "Camareira"); sem camareira, "Sem camareira".
- Ordem: a lista mostra as tarefas na ordem da resposta do servidor, sem reordenar; o plano mostra por camareira (na ordem da escala) e, dentro, por `position`, e depois "Sem camareira" na ordem de `unassigned`.
- Escritas: `If-Match` com a versão lida em toda escrita do plano (e na sugestão com plano existente); `412` relê o plano e mostra "O plano mudou desde a última leitura. Confira e tente de novo.", sem repetir; `409 CONCURRENT_UPDATE` mostra a mensagem do catálogo, sem repetição automática; o estado depois da escrita vem da resposta dela (a sugestão e o ajuste não publicam no tópico). Botão desabilitado com a escrita em voo. A avulsa não tem `Idempotency-Key` no contrato: um clique por pedido, botão desabilitado em voo, e o resultado desconhecido (rede) mostra "Não foi possível confirmar o pedido. Atualize a lista antes de pedir de novo." e relê a lista; `409 HOUSEKEEPING_TASK_ALREADY_EXISTS` mostra a mensagem do catálogo.
- Campos (ADR 0014 e entrada estrita): a avulsa envia `date` sempre explícita (a data da aba) e `notes` ausente quando vazia (nunca `""`), aparada, até 500; `roomId` ou `areaId`, exatamente um. O `PATCH` envia só o que muda: mover/atribuir = um item `{taskId, employeeId, position}`; deixar sem camareira = item com `employeeId` nulo; retirar = `remove`.
- Recusas da distribuição em pt-BR: `ASSIGNMENT_EMPLOYEE_NOT_SCHEDULED` no seletor da camareira; `ASSIGNMENT_TASK_NOT_ASSIGNABLE` na tarefa (pelos ids de `errors[].field` na publicação; senão na mensagem do plano); `ASSIGNMENT_PLAN_DATE_INVALID` e `HOUSEKEEPING_DATA_INVALID` na mensagem do plano.
- Data: as duas abas usam a data da aba "Tarefas" (padrão a data operacional; "Dia anterior", "Próximo dia", "Hoje" e o campo `DateInput` dd/mm/aaaa, como a Escala da E06); trocar a data recarrega; resposta de data antiga é descartada. O plano só é editável da data operacional até +7 (fora disso o servidor recusa; a tela mostra a recusa).
- Tempo real: o tópico `housekeeping`, só com `housekeeping.tasks.read`. Na aba "Tarefas": `housekeeping.task` relê a tarefa do `id` (aplica só se a versão subir; `id` fora da lista relê a primeira página), `housekeeping.assignment-plan` relê a lista, `reset` e o primeiro `Ready` recarregam. Na aba "Plano do dia": `housekeeping.assignment-plan` e `housekeeping.task` relêem o plano da data, `reset` e o primeiro `Ready` também. Filtrar por `type`. A lista tem "Atualizar" (a avulsa, a sugestão e o ajuste de outra sessão não publicam).
- Permissões efetivas pelo construtor (ADR 0013): área Governança com `rooms.status.read` ou `housekeeping.tasks.read`; abas "Mapa", "Divergências" e "Bloqueios" (esta já com a regra dela) só com `rooms.status.read`; "Tarefas" com `housekeeping.tasks.read`; "Plano do dia" com `housekeeping.assignments.manage`; "Nova tarefa avulsa" com `housekeeping.tasks.request` **e** `housekeeping.config.read` (sem a segunda, o botão não aparece e a aba mostra "Para pedir uma tarefa avulsa, o seu perfil precisa ler os tipos de limpeza."). Nenhuma tela lê o `me`.
- LGPD: `notes` e nomes de camareira fora de `toString` e de log; a tela mostra as observações só no detalhe.
- Seed: idempotente; sessão do administrador; linha própria no `SeedReport` (nunca `SeedItem`); avulsas em UHs **vagas** da data operacional com o tipo de chave de carga inicial de limpeza de saída ou, na falta, o primeiro ativo; `409 HOUSEKEEPING_TASK_ALREADY_EXISTS` = já existe.
- Features não chamam o `sdk` (ADR 0008). UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Verificação rápida (com o `detektMain`/`detektTest` que o `build` roda): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektMain :<módulo>:detektTest`, um grupo por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Script que lê `Areas.kt` ou o `SeedReport.kt` por texto: `bash tests/run.sh tests/test_roteiro_m1_ataque.sh tests/test_roteiro_m2_ataque.sh tests/test_roteiro_m3_ataque.sh tests/test_roteiro_m4_ataque.sh tests/test_roteiro_m5_ataque.sh tests/test_gate_m1_ataque.sh` continua verde. Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- Regra C-M6: arquivos de teste com commit `Soul: testador` só o testador altera (inclusive `AreasAtaqueTest.kt`, `LiveServerAtaqueCheck.kt` e o teste do construtor do `AdminContext`); o orquestrador despacha o testador logo depois do desenvolvedor que os deixar vermelhos; parâmetros novos entram no fim, com padrão.
- Commits com `Soul: <soul>` e `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` no mesmo parágrafo final.

## Review Focus

1. **Publicação com versão velha** (outra sessão ajustou ou publicou antes): `412` relê o plano e avisa, sem repetir; nenhuma tarefa muda. Teste na Task 3 (`staleVersionPublishRereadsThePlan`).
2. **Camareira fora da escala e tarefa que já andou** (a camareira tirada da escala; a tarefa iniciada por outra sessão): `ASSIGNMENT_EMPLOYEE_NOT_SCHEDULED` no seletor; `ASSIGNMENT_TASK_NOT_ASSIGNABLE` marca a tarefa pelos ids de `errors[].field`. Teste na Task 3 (`distributionRefusalsLandOnTheFieldOrTheTask`).
3. **Data sem plano e data trocada rápido** (`404 ASSIGNMENT_PLAN_NOT_FOUND`; dois cliques em "Próximo dia"): "Sem plano para esta data." com "Sugerir"; a resposta da data antiga é descartada nas duas abas. Testes na Task 1 (`staleDateResponsesAreDiscarded`) e na Task 3 (`missingPlanOffersSuggest`).
4. **Evento de tarefa desconhecida, versão velha e primeiro `Ready`** (a tarefa gerada por um check-out em outra estação; duas releituras invertidas): a lista relê a primeira página; a versão mais velha não sobrescreve; o primeiro `Ready` recarrega. Teste na Task 1 (`taskEventsFollowVersionAndUnknownIds`).
5. **Perfil sem os nomes** (um usuário com `housekeeping.tasks.read` sem `housekeeping.config.read`, `rooms.registry.read` ou `staff.schedule.read`): "Tipo de limpeza", "Área", "Camareira" e a avulsa indisponível com o aviso, sem quebrar. Testes na Task 1 (`withoutNameReadsTheListUsesGenericLabels`) e na Task 2 (`requestNeedsTheCleaningTypesRead`).

## Revisão de arquitetura

(preenchida antes da execução)

---

### Task 1: A aba "Tarefas" ao vivo

**Objetivo:** o `core` lê as tarefas de uma data, uma tarefa, os tipos de limpeza e as áreas; a área Governança passa a aparecer também com `housekeeping.tasks.read`, cada aba com a sua permissão, e a aba "Tarefas" mostra as tarefas da data na ordem do servidor, com o detalhe, troca de data e atualização ao vivo pelo tópico `housekeeping`.

**Critérios de aceite:**
- `HousekeepingTasksFacadeTest`: `tasksOfReadsEveryPageInServerOrder` (a data enviada explícita; a ordem da resposta preservada; os campos do contrato nos tipos do `core`, com a versão do `ETag` ou do campo); `taskReadsOneWithItsVersion` (`404 HOUSEKEEPING_TASK_NOT_FOUND` tipado); `cleaningTypesAndAreasReadEveryPage`; `toString` de `HousekeepingTask` sem `notes`. A fachada entra no `ZenyCore` como `core.housekeeping`, com `HousekeepingApi` em `Apis`.
- Área: `Area.HOUSEKEEPING` passa a `setOf("rooms.status.read", "housekeeping.tasks.read")`; o desenvolvedor atualiza os testes dele que enumeram as áreas; os do testador ficam com ele (Global Constraints).
- Abas: "Mapa", "Divergências" e "Bloqueios" só com `rooms.status.read`; "Tarefas" com `housekeeping.tasks.read`; a primeira visível é a padrão; com só `housekeeping.tasks.read`, a área abre em "Tarefas" sem ler o mapa.
- Porta: `HousekeepingTasksSource` (`ServerConnection.housekeepingTasksSource(): HousekeepingTasksSource? = null`) com `tasksOf(date, cursor, limit)`, `task(id)`, `cleaningTypes()`, `areas()`, `roomNumbers()`, `businessDay()` e `events(topics)`; as Tasks 2 e 3 a estendem.
- `HousekeepingTasksStateTest`: `startsOnTheBusinessDateInServerOrder` (critério 1: a ordem da resposta, sem reordenar; cada linha com situação, tipo, local, camareira, créditos e "Chegada prevista"); `unknownStatusShowsOther` (critério 1: `status` `"BLOCKED"` → "Outro (BLOCKED)"; idem `source`); `detailShowsTheTaskFields` (observações, origem, prioridade, recusa, horários no fuso do hotel); `changingTheDateReloads` e `staleDateResponsesAreDiscarded` (Review Focus 3); `taskEventsFollowVersionAndUnknownIds` (Review Focus 4: `housekeeping.task` relê a tarefa e só aplica se a versão subir; `id` fora da lista relê a primeira página; `housekeeping.assignment-plan` relê a lista; `reset` e o primeiro `Ready` recarregam; outro `type` é ignorado); `withoutTasksReadNoSubscription`; `withoutNameReadsTheListUsesGenericLabels` (Review Focus 5); "Atualizar" relê; erro com "Tentar de novo"; vazio "Nenhuma tarefa nesta data."; `toString` sem `notes` nem nomes.
- Casca e ciclo de vida: `HousekeepingTasksShellTest.housekeepingAreaFollowsTasksRead` (a Camareira — só `housekeeping.tasks.execute` — não vê a área: critério 4 da etapa; só com `housekeeping.tasks.read`, a área mostra só "Tarefas"); o estado nasce com `remember(source, sessionId, permissions)` e fecha ao sair.
- Telas (`HousekeepingTasksScreenTest`): `hk-tab-tasks`, `hk-tasks-date`, `hk-tasks-previous`, `hk-tasks-next`, `hk-tasks-today`, `hk-task-<índice>`, `hk-task-detail`, `hk-task-detail-close`, `hk-tasks-empty`, `hk-tasks-more`, `hk-tasks-refresh`, `hk-tasks-retry`.
- Verificação: grupo do `core` (`--tests '*Housekeeping*'`), do `app` (`--tests '*Housekeeping*' --tests '*RoomMap*' --tests '*Shell*' --tests '*AppRoot*' --tests '*Areas*'`) e do `demo-seed` (`--tests '*Seed*'`), verdes (exceto os testes do testador que enumeram as áreas); os scripts das Global Constraints, verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/HousekeepingTasksFacade.kt` (novo), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`; `app/src/main/kotlin/com/zeny/desktop/app/housekeeping/` (`HousekeepingTasksSource.kt`, `HousekeepingTasksState.kt`, `HousekeepingTasksScreen.kt`, `HousekeepingText.kt`, novos); `app/src/main/kotlin/com/zeny/desktop/app/shell/Areas.kt`; `app/src/main/kotlin/com/zeny/desktop/app/rooms/RoomDiscrepanciesScreen.kt` (as abas); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `core/src/test/...` e `app/src/test/.../housekeeping/` e a casca.

**Tamanho:** ~60 min; 10 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: A tarefa avulsa e o material do seed

**Objetivo:** quem tem `housekeeping.tasks.request` e lê os tipos de limpeza pede uma tarefa avulsa numa UH ou numa área, na data da aba; o seed cria avulsas na data operacional e dá à Recepcionista a leitura dos tipos de limpeza pelo perfil de demo.

**Critérios de aceite:**
- `HousekeepingTasksFacadeTest`: `requestSendsExactlyOneLocationAndExplicitDate` (`roomId` ou `areaId`, nunca os dois; `date` explícita; `notes` ausente quando vazia, aparada); `requestRefusalsAreTyped` (`HOUSEKEEPING_TASK_ALREADY_EXISTS`, `…_DATE_INVALID`, `…_LOCATION_INACTIVE`, `CLEANING_TYPE_INACTIVE`); recusa local (os dois locais ou nenhum; notas acima de 500) antes da rede, sem o valor na mensagem.
- `HousekeepingRequestFormStateTest`: `requestNeedsTheCleaningTypesRead` (Review Focus 5: sem `housekeeping.config.read`, sem botão e com o aviso; sem `housekeeping.tasks.request`, sem botão nem aviso); `formOffersActiveTypesAndRoomsOrAreas` (só tipos ativos, por nome; UH pelo número; área pelo nome, só com `rooms.registry.read`); `requestAppearsInTheListAtOnce` (critério 2: a tarefa da resposta entra na lista da sessão que pediu, sem esperar o tópico); `alreadyExistsShowsTheCatalogMessage`; `unknownOutcomeRereadsWithoutResending` (rede → aviso fixo, lista relida, nenhum segundo `POST`); `doubleClickRequestsOnce`; `toString` sem `notes`.
- Telas: `hk-request`, `hk-request-type`, `hk-request-room`, `hk-request-area`, `hk-request-notes`, `hk-request-submit`, `hk-request-cancel`, `hk-request-error`, `hk-request-unavailable`.
- `demo-seed`: `HousekeepingGateway` (porta, em `seed/housekeeping/`), `SdkHousekeepingGateway` (em `seed/sdk/`) e `HousekeepingSeeder`, ligados no corpo do `AdminContext` (sem mudar o construtor), com a sessão do administrador: 3 avulsas na data operacional, em 3 UHs **vagas** (sem hospedagem nem chegada do seed), com o tipo de chave de limpeza de saída da carga inicial ou, na falta, o primeiro ativo, e `notes` "Avulsa de demonstração" numa delas; `housekeepingSeedIsIdempotent` (a segunda execução não cria nada; `409 HOUSEKEEPING_TASK_ALREADY_EXISTS` conta como já existe); linha própria no `SeedReport` ("Tarefas de governança: N avulsas criadas, M já existiam"), nunca `SeedItem`.
- `UserSeeder`: a role de demo da Recepção (a "Consulta de setores (demo)" do PF-01) passa a conceder também `housekeeping.config.read` `ALL`, com nome e descrição que citem os dois pedidos (por exemplo "Consultas da recepção (demo)", "Leitura de setores e de tipos de limpeza para a recepção (pedidos PF-01 e PF-07)."); a role existente com o nome antigo é atualizada ou substituída sem duplicar, e o seed segue idempotente (`receptionDemoRoleGrantsCleaningTypesRead`).
- Verificação: grupo do `core` (`--tests '*Housekeeping*'`), do `app` (`--tests '*Housekeeping*'`) e do `demo-seed` (`--tests '*Housekeeping*' --tests '*User*' --tests '*Seed*'`), verdes (exceto o teste do testador que trava o construtor do `AdminContext`, se ficar vermelho); os scripts das Global Constraints, verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/HousekeepingTasksFacade.kt`; `app/src/main/kotlin/com/zeny/desktop/app/housekeeping/` (`HousekeepingRequestFormState.kt`, `HousekeepingRequestDialog.kt`, novos; `HousekeepingTasksSource.kt`, `HousekeepingTasksScreen.kt`, `HousekeepingText.kt`); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `demo-seed/src/main/kotlin/com/zeny/desktop/seed/` (`housekeeping/HousekeepingGateway.kt`, `housekeeping/HousekeepingSeeder.kt`, `sdk/SdkHousekeepingGateway.kt`, novos; `DemoSeed.kt`; `data/SeedReport.kt`; `people/UserSeeder.kt`); testes em `core/src/test/...`, `app/src/test/.../housekeeping/` e `demo-seed/src/test/...`.

**Tamanho:** ~60 min; 12 arquivos de produção.

**Depende de:** Task 1 (`HousekeepingTasksFacade`, `HousekeepingTasksSource`, a aba "Tarefas").

### Task 3: O plano do dia

**Objetivo:** a Governanta e o Gerente pedem a sugestão do servidor, ajustam (movem, atribuem, deixam sem camareira, retiram) e publicam o plano da data, com `If-Match`, as recusas no campo ou na tarefa e a atualização ao vivo.

**Critérios de aceite:**
- `HousekeepingTasksFacadeTest`: `planReadsWithItsEtagAndMissingIsTyped` (`404 ASSIGNMENT_PLAN_NOT_FOUND` → "sem plano", não erro); `suggestSendsIfMatchOnlyWithAnExistingPlan`; `adjustSendsOnlyTheChange` (mover = item com `employeeId` e `position`; sem camareira = `employeeId` nulo; retirar = `remove`; pelo método `PATCH` gerado); `publishSendsIfMatchAndReadsThePublication`; `staleVersionIsTyped` (`412`); `notAssignableExposesTheTaskIds` (`errors[].field` lidos no `core`).
- Porta: `HousekeepingTasksSource` ganha `plan(date)`, `suggest(date, version)`, `adjust(date, version, change)`, `publish(date, version)` e `scheduledHousekeepers(date)` (as camareiras da escala da data no setor de chave `HOUSEKEEPING`, pela `StaffFacade`).
- Aba "Plano do dia" (`housekeeping.assignments.manage`), na data da aba "Tarefas". `HousekeepingPlanStateTest`: `missingPlanOffersSuggest` (Review Focus 3: "Sem plano para esta data." e "Sugerir"); `suggestMoveAndPublishAssignTheTasks` (critério 3: sugerir, mover uma tarefa para outra camareira e publicar; a resposta da publicação e a lista relida mostram as tarefas `ASSIGNED` com a camareira e a posição); `planShowsHousekeepersInScheduleOrderThenUnassigned`; `leaveWithoutHousekeeperAndRemoveSendTheirShape`; `staleVersionPublishRereadsThePlan` (Review Focus 1 e critério 3); `distributionRefusalsLandOnTheFieldOrTheTask` (critério 5 e Review Focus 2); `publicationShowsNotNotified` ("N camareiras avisadas" e as não avisadas com o motivo rotulado, desconhecido "Outro (VALOR)"); `planEventsRereadThePlan` (`housekeeping.assignment-plan`, `housekeeping.task`, `reset` e o primeiro `Ready`; outro `type` ignorado); `writesAreDisabledInFlight`; `unknownPlanStatusShowsOther`; `toString` sem nomes.
- Critério 4 da etapa: com o conjunto da Recepcionista (`housekeeping.tasks.read` e `.request`, sem `.assignments.manage`), a aba "Plano do dia" não aparece e nenhuma ação do plano existe na tela (`receptionistSeesListAndRequestWithoutPlan`).
- Critério 2 (a parte do plano), em `HousekeepingTasksShellTest.publicationUpdatesAnotherSessionList`: com duas casca e fonte falsas, o evento `housekeeping.assignment-plan` da publicação faz a lista da outra sessão relerem e mostrarem as tarefas atribuídas, sem `reload`.
- Telas (`HousekeepingPlanScreenTest`): `hk-tab-plan`, `hk-plan-suggest`, `hk-plan-publish`, `hk-plan-housekeeper-<índice>`, `hk-plan-task-<índice>-<índice>`, `hk-plan-unassigned-<índice>`, `hk-plan-move-<taskId curto ou índice>`, `hk-plan-remove-<índice>`, `hk-plan-empty`, `hk-plan-error`, `hk-plan-notice`.
- Verificação: grupo do `core` (`--tests '*Housekeeping*'`) e do `app` (`--tests '*Housekeeping*' --tests '*Shell*' --tests '*AppRoot*'`), verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/HousekeepingTasksFacade.kt` (ou `HousekeepingPlanFacade.kt`, novo, se o arquivo passar de ~350 linhas); `app/src/main/kotlin/com/zeny/desktop/app/housekeeping/` (`HousekeepingPlanState.kt`, `HousekeepingPlanScreen.kt`, novos; `HousekeepingTasksSource.kt`, `HousekeepingText.kt`); `app/src/main/kotlin/com/zeny/desktop/app/rooms/RoomDiscrepanciesScreen.kt` (a aba); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `core/src/test/...` e `app/src/test/.../housekeeping/`.

**Tamanho:** ~60 min; 8 arquivos de produção.

**Depende de:** Task 1 (a fachada, a porta, a aba e a data); Task 2 não.

### Verificação ao vivo (testador de etapa)

O testador de etapa escreve a `LiveHousekeepingTasksCheck` (opt-in por `ZENY_LIVE_HOUSEKEEPING=1`; com `ZENY_LIVE_HOUSEKEEPER_*`, `ZENY_LIVE_RECEPTIONIST_*` e `ZENY_LIVE_VIEWER_*` (Gerente); credenciais nunca impressas; exige o seed do dia), pelos estados reais: (1) a Governanta vê as tarefas da data operacional na ordem do servidor, iguais às que a fachada lê da API (critério 1); (2) a Recepcionista pede uma avulsa numa UH vaga: ela aparece na lista dela na hora e na da Governanta ao "Atualizar" (critério 2); (3) a Governanta sugere, move uma tarefa para a outra camareira escalada e publica: as tarefas ficam `ASSIGNED` com a camareira e a posição, e a lista do Gerente, aberta em outra sessão, mostra a atribuição em até 2 s sem recarregar (critérios 2 e 3); (4) uma publicação com a versão anterior recebe `412` e a tela relê o plano (critério 3); (5) a Recepcionista não tem a aba "Plano do dia" (critério 4). Ela deixa o ambiente com o plano publicado e as avulsas que criou (o servidor não apaga tarefa avulsa); por isso cada execução usa outra UH vaga, ou aceita o `409 HOUSEKEEPING_TASK_ALREADY_EXISTS` como "já existe" e segue. O orquestrador roda o seed antes e a verificação uma vez, guardando o XML.

## Decisões de desenho (com as alternativas descartadas)

- **A Recepção e os tipos de limpeza:** o servidor fixado exige `housekeeping.config.read` para listar os tipos, e a Recepção não a tem, mas a avulsa exige o tipo. Como no PF-01, o seed amplia o perfil de demo da Recepção com essa leitura, e o pedido PF-07 ("Tipos de limpeza ativos legíveis com `housekeeping.tasks.request`") vai ao servidor; o desktop segue as permissões efetivas e, sem a leitura, mostra a avulsa indisponível com o aviso. Descartadas: um catálogo fixo de tipos no front (os ids mudam por banco, e o nome viria de fora do servidor); a avulsa sem tipo (o servidor recusa); deixar a Recepção sem avulsa no desktop (contraria o critério 2 e o ADR 0015).
- **Abas na Governança, não área nova:** a spec põe as tarefas na área Governança; a área passa a aparecer com `rooms.status.read` ou `housekeeping.tasks.read`, e cada aba com a sua permissão. Descartada a área própria "Tarefas" (dividiria a rotina da governanta em dois lugares).
- **Camareiras do plano pela escala:** o servidor só aceita quem está na escala da data no setor de governança; a lista vem da escala (`StaffFacade.scheduleOf`), sem outra leitura de colaboradores.

## Interfaces

Produzidas pela Task 1:

```kotlin
// core.facade
data class HousekeepingTask(
    val id: String, val date: BusinessDate, val roomId: String?, val areaId: String?, val cleaningTypeId: String,
    val status: String, val source: String?, val priority: Int, val credits: Int, val arrivalExpected: Boolean,
    val assignedEmployeeId: String?, val assignmentPosition: Int?, val notes: String?, val refusalReason: String?,
    val hasConflict: Boolean, val createdAt: Instant, val startedAt: Instant?, val finishedAt: Instant?, val version: Long,
)   // toString sem notes
data class CleaningType(val id: String, val name: String, val key: String?, val active: Boolean)
data class CommonArea(val id: String, val name: String, val active: Boolean)
class HousekeepingTasksFacade {
    suspend fun tasksOf(date: BusinessDate, cursor: String?, limit: Int): Page<HousekeepingTask>
    suspend fun task(id: String): HousekeepingTask
    suspend fun cleaningTypes(): List<CleaningType>
    suspend fun areas(): List<CommonArea>
}
// ZenyCore: val housekeeping: HousekeepingTasksFacade

// app.housekeeping
interface HousekeepingTasksSource { /* tasksOf, task, cleaningTypes, areas, roomNumbers, businessDay, events */ }
class HousekeepingTasksState(source: HousekeepingTasksSource, scope: CoroutineScope, permissions: Set<String>) {
    val date: BusinessDate?; fun previous(); fun next(); fun today(); fun setDate(text: String)
    fun open(taskId: String); fun closeDetail(); fun loadMore(); fun refresh(); fun retry(); fun close()
}
```

Produzidas pela Task 2:

```kotlin
// core.facade
data class TaskRequest(val cleaningTypeId: String, val roomId: String?, val areaId: String?, val date: BusinessDate, val notes: String?)   // toString sem notes
// HousekeepingTasksFacade: suspend fun request(input: TaskRequest): HousekeepingTask
// app.housekeeping
class HousekeepingRequestFormState(source: HousekeepingTasksSource, scope: CoroutineScope, permissions: Set<String>, onCreated: (HousekeepingTask) -> Unit)
// demo-seed: HousekeepingGateway, SdkHousekeepingGateway, HousekeepingSeeder
```

Produzidas pela Task 3:

```kotlin
// core.facade
data class AssignmentPlan(val id: String, val date: BusinessDate, val status: String, val items: List<PlanItem>, val unassigned: List<String>, val version: Long)
data class PlanItem(val taskId: String, val employeeId: String, val position: Int)
sealed interface PlanChange { data class Move(val taskId: String, val employeeId: String?, val position: Int?) : PlanChange; data class Remove(val taskId: String) : PlanChange }
data class PlanPublication(val id: String, val date: BusinessDate, val status: String, val version: Long, val notified: Int, val notNotified: List<NotNotified>)
// HousekeepingTasksFacade (ou HousekeepingPlanFacade): plan(date): AssignmentPlan?; suggest(date, version: Long?): AssignmentPlan; adjust(date, version: Long, change: PlanChange): AssignmentPlan; publish(date, version: Long): PlanPublication
// app.housekeeping
class HousekeepingPlanState(source: HousekeepingTasksSource, scope: CoroutineScope, permissions: Set<String>, dateOf: () -> BusinessDate?)
```
