# M6 E12 — Ordens de serviço da manutenção — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada `### Task` é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** a área "Manutenção" lista as ordens de serviço (OS) com filtros, deixa quem tem `request` abrir uma OS numa UH ou área, e deixa quem tem `manage` editar, agir (iniciar, pausar, retomar, concluir, cancelar), registrar observações, anexar fotos e PDFs e bloquear a UH em OOO (com aprovação) ou OOS.

**Architecture:** o `core` ganha a `WorkOrdersFacade` (a única porta para o `MaintenanceApi` e o `FilesApi` desta área), no padrão da `OutOfOrderFacade` (versão com `ETag`, `If-Match`, `ApprovableAction` sem chave) e da `GuestAttachmentsFacade` (envio, vínculo e download assinado). O `core` registra o `MaintenanceApi` em `Apis` (`ZenyCore.kt`). O `app` ganha o pacote `maintenance` (fonte, estados e telas) e a área no menu, ligada em `ServerConnection` e `AppRoot` como as outras áreas. O bloqueio aparece no mapa pelo tópico `rooms` que já existe; nada novo de tempo real.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK ogen gerado (`MaintenanceApi`, `Option<T?>`), JUnit/kotlin.test, testes de UI `runDesktopComposeUiTest`, Ktor MockEngine nos testes da fachada.

**Spec:** `docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "E12 — Ordens de serviço da manutenção", e o item "Manutenção" de "Contexto confirmado" (linhas 91–99). Cópia da seção no workspace: `etapa.md`. Contrato: `api/openapi.yaml`, tag `maintenance`.

**Riscos:** autenticação ou autorização (`maintenance.workorders.read`, `.request` e `.manage` decidem a área, a abertura e a gestão, pelas permissões efetivas — ADR 0013; com `manage` em `OWN`, a OS alheia dá `403`; o OOO e o cancelamento com bloqueio vigente passam pelo `APPROVAL_REQUIRED` e repetem com o `X-Approval-Token`; o token de acesso só vai à origem do servidor no download); dado pessoal ou segredo (descrição, motivos, notas e observações são texto livre que a manutenção lê e não pode levar dado de hóspede; fotos e PDFs; a URL assinada e o token nunca em log, mensagem ou `toString`; o PIN do aprovador); cálculo de valor monetário (custos de mão de obra, peças e terceiro, de 0,00 a 99999,99 com até 2 casas, como texto decimal, nunca somados no cliente); concorrência (`If-Match`/`412` em edição, ações e bloqueio; `409 WORK_ORDER_TRANSITION_NOT_ALLOWED`; duas sessões agindo na mesma OS; os anexos não mudam o `ETag`); migração ou escrita destrutiva de dados (`DONE` e `CANCELLED` são finais; o OOO tira a UH da disponibilidade; concluir libera o bloqueio e deixa a UH Suja); parsing de entrada externa não confiável (`status`, `category`, `priority`, `origin` e `purpose` extensíveis vindos do servidor; os custos e o prazo digitados; o arquivo escolhido no disco; a URL de download).

## Global Constraints

- Nada de JSON ou `code` cru na tela: as recusas aparecem pelo `ErrorCatalog` (os códigos `WORK_ORDER_*`, `FILE_ALREADY_ATTACHED`, `UNKNOWN_AREA` e `UNKNOWN_FILE` já estão nele, M0 E05). Enum desconhecido vindo do servidor aparece como "Outro (VALOR)", a convenção do design §6.2 (`CashierText.kt`, `GuestText.kt`), sem quebrar.
- Uma `Idempotency-Key` por intenção onde o contrato a declara; o `maintenance` não declara nenhuma, então nenhuma escrita a leva (como no `rooms`). O envio de arquivo usa o `clientFileId` UUIDv7 da `AttachmentIntent` do M5, reusado na nova tentativa da mesma intenção.
- `ETag` e `If-Match` em `PUT`, `start`, `hold`, `resume`, `complete`, `cancel` e `room-block`; leitura sem `ETag` é `IncompatibleResponse`. O `412` (`ApiError.PreconditionFailed`) relê a OS, mostra "A ordem de serviço mudou; confira e tente de novo." e não repete sozinho. `409 CONCURRENT_UPDATE` mostra a mensagem do catálogo, sem repetição automática.
- Escritas: campo com valor padrão no servidor vai sempre explícito (ADR 0014). No `PUT`, todo campo que a tela não edita vai com o valor lido, inclusive os anuláveis sem padrão (`assigneeEmployeeId`, `thirdPartyName`, `dueAt`), e retirar manda `null` (ADR 0016). "Sem valor" é campo ausente ou `null`, nunca `""`.
- O `POST` ignora responsável, terceiro e custos: a abertura não os oferece. O `PUT` exige os três custos.
- Custos: `Money` (`core/types/Money.kt`, `BigDecimal` com escala 2, design §6.2) de `0,00` a `99999,99`; a fachada valida a faixa e converte para o texto decimal do contrato (`"12.50"`), como o `moneyOf` da `DamageReportsFacade`. A tela usa o `MoneyInput.parse` do `design` (formato brasileiro `1.234,56`), o mesmo das telas de dano da E11; não crie um segundo parser.
- Textos livres (descrição até 2000, motivo da pausa e do cancelamento, notas da conclusão e observações, com os limites de `api/openapi.yaml`): aparados; vazio é recusado antes da rede onde o contrato exige; cada campo mostra a linha "Não escreva dado de hóspede." (`MaintenanceText.NO_GUEST_DATA`). Nenhum deles vai a log nem a `toString`.
- Anexos: finalidades `maintenance.work-order-photo` (`jpg`, `jpeg`, `png`) e `maintenance.work-order-document` (`pdf`), até 10 MB, escolhidos pelo seletor de arquivos que os anexos do hóspede e os checklists já usam (`LocalGuestFileToolsFactory`). O nome do arquivo do usuário nunca vai ao servidor. Abrir um anexo é em memória; ir ao disco só por "Salvar como…" (ADR 0009, item 2).
- Permissões: a área aparece com `maintenance.workorders.read`; "Nova OS" só com `.request`; edição, ações, anexar/retirar e bloqueio só com `.manage`. Observação: com `.request` ou `.manage`. O servidor decide; o `403` forçado mostra a mensagem do catálogo.
- O app não guarda cópia de foto nem PDF no disco; nada de arquivo temporário.
- UI em pt-BR; código e identificadores em inglês. Mensagens de commit em pt-BR com o trailer `Soul:` no mesmo parágrafo do `Co-Authored-By` (senão o git não o lê).
- Verificação da tarefa: o trio do `CLAUDE.md` (`./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`) para cada módulo tocado e para `app` quando o `core` muda, com `timeout` no comando. Não rode a suíte inteira nem `./gradlew build`; nunca `./gradlew --stop`.
- Fora de escopo: o app offline da manutenção, a OS criada por checklist (só aparece na lista, origem `CHECKLIST`, nunca oferecida na abertura), o relatório de manutenção (E13), fornecedores e estoque, e o seed (a H6 fica no fallback: o roteiro faz a gestão como Gerente).

## Review Focus

1. Abrir a edição e salvar sem tocar em responsável, terceiro e prazo: os três vão com o valor lido (inclusive `null` lido como `null`), e não como `Option.Undefined`; retirar o responsável manda `assigneeEmployeeId: null`. (Task 1, `WorkOrdersFacadeTest`.)
2. Duas sessões: a segunda age com a versão velha → `412`; a tela relê, mostra o estado novo e não perde o texto digitado no motivo/custos. (Task 2, `WorkOrderDetailStateTest`.)
3. Custos digitados como `-1`, `100000`, `100.000,00`, `12,345`, `abc` e em branco: recusados no campo, sem ir à rede; `0`, `12,5`, `1.234,56` e `99999,99` vão como `0.00`/`12.50`/`1234.56`/`99999.99`. (Task 2, teste do formulário de conclusão; Task 3, o da edição.)
4. OS com `status`, `category`, `priority` ou `origin` desconhecidos (enum novo do servidor) e com `roomId` e `areaId` ausentes: a lista e o detalhe mostram "Outro (VALOR)" e nenhuma ação de gestão, sem quebrar. (Task 2, `WorkOrdersStateTest`.)
5. Cancelar ou bloquear em OOO com `403 APPROVAL_REQUIRED`: o diálogo de aprovação do M1 abre, e a repetição leva o `X-Approval-Token` e o mesmo `If-Match`; cancelar o diálogo não muda nada. (Task 1 para o cabeçalho; Task 3 para o bloqueio e Task 2 para o cancelamento.)

## Revisão de arquitetura

**Corrigido sem re-revisão** (`revisor-arquitetura`, opus, uma rodada, 2026-11-29, agente `a67f0d24f35d1e6de`). A revisão foi feita por dúvida (a etapa aplica os ADRs 0014 e 0016 num `PUT` novo; a dispensa da E14 caiu no ADR 0016).

- **C1 (corrigido):** os custos se contradiziam (o parser da E11 é o `MoneyInput`, formato brasileiro, e o Review Focus 3 pedia o contrário). O plano usa o `MoneyInput` e o Review Focus 3 tem casos coerentes.
- **Importantes corrigidos no plano:** I1 (as escritas devolvem `WorkOrderVersion` com o `ETag` novo; notas e anexos mantêm o `ETag`), I2 (`addNote` responde a OS), I3 (custos em `Money`), I4 (`defaultOrigin` por `housekeeping.assignments.manage`), I5 (leituras de apoio independentes e por permissão, com teste dos conjuntos de Recepção e Manutenção), I6 (a aprovação do OOO fica provada por teste; ao vivo depende da H6), I7 (`finally` na verificação ao vivo), I8 (`C-M6` para `AreasAtaqueTest`; filtros `*Areas*` e `*ShellState*`), I9 ("Outro (VALOR)").
- **Menores aplicados:** M1 (`Apis`), M2 (prazo sem fuso do hotel), M3 (`WORK_ORDER_NOT_ROOM` sem botão), M4 (verificação de `:design` e `:demo-seed`; posição da área entre `END_OF_DAY` e `REPORTS`; Task 2 no teto).
- **Não verificado pelo revisor:** as assinaturas do `MaintenanceApi` gerado e o `ShellStateTest` (o desenvolvedor confere).

---

### Task 1: `WorkOrdersFacade` no `core`

**Objetivo:** toda a superfície do `maintenance` que a área usa, com as recusas locais antes da rede.

**Critérios de aceite:**
- `PUT` reenvia o valor lido do responsável, do terceiro e do prazo quando a edição não os muda e manda `null` quando os retira (critério 6 da etapa) — `WorkOrdersFacadeTest.updateResendsReadAssigneeThirdPartyAndDueWhenUnchanged` e `updateSendsNullWhenCleared`, que leem o corpo JSON enviado no MockEngine.
- Ações com `If-Match` da versão; `cancel` e `room-block` como `ApprovableAction` que repete com `X-Approval-Token` e o mesmo `If-Match` — `WorkOrdersFacadeTest.cancelRepeatsWithApprovalTokenAndSameIfMatch`, `blockRoomRepeatsWithApprovalToken`.
- Leitura sem `ETag` é `IncompatibleResponse`; `412` sobe como `ApiError.PreconditionFailed` — `WorkOrdersFacadeTest.readWithoutEtagIsIncompatible`, `staleActionIsPreconditionFailed`.
- Custos fora de 0,00–99999,99, texto vazio onde obrigatório, id fora de UUID, finalidade ou extensão inválida e período invertido lançam antes da rede, sem o valor na mensagem — `WorkOrdersFacadeTest.localRefusalsNeverReachTheNetwork`.
- Envio de anexo: `POST /api/v1/files` com o `clientFileId` da intenção e `anexo.<ext>`, depois `POST …/attachments`; `link` de um arquivo já vinculado sobe o `Problem` `FILE_ALREADY_ATTACHED` — `WorkOrdersFacadeTest.uploadSendsNeutralNameAndLinks`, `linkAlreadyAttachedSurfacesProblem`.
- `toString` dos inputs e da versão sem texto livre, bytes, URL ou token — `WorkOrdersFacadeTest.toStringsHideFreeText`.
- Verificação: `timeout 900 ./gradlew :core:test --tests '*WorkOrdersFacade*' :core:ktlintCheck :core:detekt` e `timeout 900 ./gradlew :app:compileKotlin :design:compileKotlin :demo-seed:compileKotlin` verdes (o `core` muda só por acréscimo).

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/` (arquivo novo `WorkOrdersFacade.kt`), `core/.../ZenyCore.kt` (o `MaintenanceApi` em `Apis` e `val workOrders`), `core/src/test/.../facade/`.

**Tamanho:** ~45 min; 2 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `enum class WorkOrderCategory { ELECTRICAL, PLUMBING, AIR_CONDITIONING, FURNITURE, OTHER }`, `enum class WorkOrderPriority { LOW, NORMAL, HIGH, URGENT }`, `enum class WorkOrderStatus { OPEN, IN_PROGRESS, ON_HOLD, DONE, CANCELLED }`, `enum class WorkOrderOrigin { RECEPTION, HOUSEKEEPING, MAINTENANCE }` (sem `CHECKLIST`: não se abre por aqui), `enum class WorkOrderFilePurpose(val serial: String) { PHOTO("maintenance.work-order-photo"), DOCUMENT("maintenance.work-order-document") }`.
- `sealed interface WorkOrderLocation { data class Room(val roomId: String); data class Area(val areaId: String) }`.
- `sealed interface FieldChange<out T> { data object Unchanged; data class Set<T>(val value: T?) }` — `Set(null)` retira.
- `data class WorkOrderFilter(val status: WorkOrderStatus?, val roomId: String?, val areaId: String?, val priority: WorkOrderPriority?, val assigneeEmployeeId: String?)`.
- `data class WorkOrderOpenInput(val location: WorkOrderLocation, val category: WorkOrderCategory, val priority: WorkOrderPriority, val description: String, val dueAt: Instant?, val origin: WorkOrderOrigin)`.
- `data class WorkOrderEdit(val location: FieldChange<WorkOrderLocation>, val category: WorkOrderCategory, val priority: WorkOrderPriority, val description: String, val assigneeEmployeeId: FieldChange<String>, val thirdPartyName: FieldChange<String>, val dueAt: FieldChange<Instant>, val laborCost: Money, val partsCost: Money, val thirdPartyCost: Money)` — `location` `Unchanged` reenvia o `roomId`/`areaId` lido.
- `data class WorkOrderCompletion(val notes: String?, val laborCost: Money?, val partsCost: Money?, val thirdPartyCost: Money?)` — nulo fica ausente (o servidor mantém o valor).
- `data class WorkOrderVersion(val order: WorkOrderResponse, val etag: String)`.
- `class WorkOrderUpload(val purpose: WorkOrderFilePurpose, val extension: String, val bytes: ByteArray)`; reusa `AttachmentIntent` e `AttachmentContent` da `GuestAttachmentsFacade`.
- `class WorkOrdersFacade` exposta como `ZenyCore.workOrders`:
  - `suspend fun page(filter: WorkOrderFilter, cursor: String?, limit: Int = 50): Page<WorkOrderResponse>`
  - `suspend fun workOrder(id: String): WorkOrderVersion`
  - `suspend fun open(input: WorkOrderOpenInput): WorkOrderVersion`
  - `suspend fun update(current: WorkOrderVersion, edit: WorkOrderEdit): WorkOrderVersion`
  - `suspend fun start(current: WorkOrderVersion): WorkOrderVersion`, `hold(current, reason: String)`, `resume(current)`, `complete(current, completion: WorkOrderCompletion)`, todas devolvendo `WorkOrderVersion` com o `ETag` novo da resposta (padrão `versioned(...)` da `DamageReportsFacade`; resposta sem `ETag` é `IncompatibleResponse`)
  - `fun cancel(current: WorkOrderVersion, reason: String): ApprovableAction<WorkOrderVersion>` (a versão sai do `ApiResponse.etag`)
  - `fun blockRoom(current: WorkOrderVersion, kind: BlockKind, startsOn: BusinessDate, endsOn: BusinessDate): ApprovableAction<WorkOrderVersion>` (`BlockKind` da `OutOfOrderFacade`)
  - `suspend fun addNote(current: WorkOrderVersion, text: String): WorkOrderVersion` (o contrato responde `201` com `WorkOrderResponse`; notas e anexos não mudam o `ETag`, então a versão devolvida mantém `current.etag`)
  - `suspend fun upload(current: WorkOrderVersion, input: WorkOrderUpload, intent: AttachmentIntent): WorkOrderVersion`, `suspend fun link(current: WorkOrderVersion, fileId: String): WorkOrderVersion`, `suspend fun detach(current: WorkOrderVersion, fileId: String): WorkOrderVersion` (mantêm `current.etag`), `suspend fun download(fileId: String, purpose: WorkOrderFilePurpose = PHOTO): AttachmentContent` (teto de 20 MB; a foto pelo `downloadSignedOrDirect`, porque o servidor pode devolver URL direta ao armazenamento — mudança da Task 3, 4749ac0 —, e o PDF só pelo `downloadSigned`, com o token na origem do servidor — rodada de correção).
- Instantes do `dueAt` em ISO-8601 com offset (`Instant.toString()`); o `app` converte da data/hora local digitada com a zona do `BusinessDay`. Com `BusinessDay.zone` nulo, o campo de prazo fica desabilitado com o aviso "Fuso do hotel indisponível." e o prazo lido é mostrado em UTC com o rótulo "UTC"; nunca use o fuso da JVM.

### Task 2: área "Manutenção": lista, abertura, detalhe, ações e observações

**Objetivo:** a Recepção, a Governanta e o Gerente veem e abrem OS; quem gere age nela e registra observações.

**Critérios de aceite:**
- Menu: `Area.MAINTENANCE("manutencao", "Manutenção", setOf("maintenance.workorders.read"))`, entre `END_OF_DAY` e `REPORTS`, e em `IMPLEMENTED_AREAS` — `AreasTest`. Arquivos do testador (`C-M6`): antes de alterar um teste, confira `git log --format=%B -- <arquivo> | grep -c '^Soul: testador'`; com contagem maior que zero (por exemplo `AreasAtaqueTest`), não o altere e reporte `DONE_WITH_CONCERNS` com o arquivo, o teste e a saída; o orquestrador manda o testador adaptá-lo.
- Como Recepcionista (`read` + `request`), abrir uma OS numa UH a mostra `OPEN` na lista, com o número como veio (`OS-AAAA-NNNNNN`), e o detalhe sem ações de gestão (critério 1) — `WorkOrdersStateTest.openedOrderAppearsOpenWithNumber`, `WorkOrderDetailStateTest.requestOnlyHasNoManagementActions` e um teste de UI `MaintenanceScreenTest.receptionistSeesNoManagementButtons`.
- Filtros por situação, UH, área, prioridade e responsável vão à leitura; "Carregar mais" pelo cursor; resposta velha não sobrescreve a nova — `WorkOrdersStateTest`.
- Abertura: UH **ou** área (uma só), categoria, prioridade, descrição (obrigatória, até 2000), prazo opcional (data e hora local), origem com padrão pelas permissões (`defaultOrigin(permissions)`: `maintenance.workorders.manage` → Manutenção; `housekeeping.assignments.manage` → Governança; senão Recepção), sem `CHECKLIST` — `WorkOrderOpenFormStateTest`.
- Leituras de apoio independentes e por permissão (ADR 0013): responsáveis e nomes (`employees()`) só com `staff.employees.read`; áreas e números de UH só com as permissões que as leituras exigem (`rooms.registry.read`/`rooms.status.read`, conferir no contrato). Sem a permissão ou com `403`, a tela degrada: o seletor ou filtro some e o rótulo vira "—", e o resto da área funciona — `WorkOrdersStateTest.receptionPermissionSetWorks` e `maintenancePermissionSetWorks`, com os conjuntos reais dos modelos Recepção e Manutenção do servidor (ADR 0015 e `RoomsPermissions`/`StaffPermissions` do servidor, só leitura).
- Com `manage`: iniciar, pausar com motivo, retomar e concluir com notas e custos levam a OS a `DONE`, sem ações (critério 2); só as ações válidas para a situação aparecem (`OPEN`: iniciar, pausar, cancelar; `IN_PROGRESS`: pausar, concluir, cancelar; `ON_HOLD`: retomar, cancelar; finais e desconhecida: nenhuma) — `WorkOrderDetailStateTest.lifecycleToDone`, `actionsBySituation`.
- `412` numa ação relê a OS e mostra o aviso; `409 WORK_ORDER_TRANSITION_NOT_ALLOWED` mostra "Esta ação não vale para a situação atual da ordem de serviço." (critério 2) — `WorkOrderDetailStateTest.staleVersionRereads`, `transitionRefusedInPortuguese`.
- Cancelar com motivo passa pelo `ApprovalCoordinator` quando vem `APPROVAL_REQUIRED` — `WorkOrderDetailStateTest.cancelGoesThroughApproval`.
- Observação adicionada aparece no detalhe, com o autor pelo `AuthorNames`/`UserNames` que a área já usa noutras telas.
- Cada campo de texto livre (descrição, motivo, notas, observação) mostra "Não escreva dado de hóspede." (critério 7) — `MaintenanceScreenTest.freeTextFieldsWarnAboutGuestData`.
- Rótulos genéricos para enum desconhecido e local ausente (Review Focus 4); custos da conclusão pelo parser da E11 (Review Focus 3).
- Verificação: `timeout 1200 ./gradlew :app:test --tests '*maintenance*' --tests '*Areas*' --tests '*ShellState*' :app:ktlintCheck :app:detekt` verde (salvo teste do testador reportado pelo `C-M6`).

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/maintenance/` (novo: `MaintenanceSource.kt`, `MaintenanceText.kt`, `WorkOrdersState.kt`, `WorkOrderOpenFormState.kt`, `WorkOrderDetailState.kt`, `MaintenanceScreen.kt`, `WorkOrderDetailView.kt`), `app/.../shell/Areas.kt`, `app/.../session/ServerConnection.kt` (`maintenanceSource()`), `app/.../AppRoot.kt` (`MaintenanceArea`), `app/src/test/.../maintenance/`.

**Tamanho:** ~60 min (no teto); 10 arquivos de produção.

**Depende de:** Task 1.

**Interfaces:**
- Consome: `ZenyCore.workOrders` e os tipos da Task 1; `StaffFacade.employees()` para o responsável e os nomes; as áreas comuns e os números de UH pelas leituras que `HousekeepingTasksSource` (`areas()`, `roomNumbers()`) já usa; `ApprovalCoordinator`; `ErrorCatalog`.
- Produz: `interface MaintenanceSource` com `page`, `workOrder`, `open`, `update`, `start`, `hold`, `resume`, `complete`, `cancel`, `blockRoom`, `addNote`, `upload`, `link`, `detach`, `download`, `employees(): List<Employee>`, `areas(): List<CommonArea>`, `roomNumbers(): Map<String, String>`, `businessDay(): BusinessDay` (assinaturas iguais às da fachada; leituras de apoio que podem falhar com `403` sem derrubar a área); `class WorkOrderDetailState` com `version: WorkOrderVersion?`, `canManage: Boolean`, `reload()`, e o ponto em que a Task 3 pendura edição, anexos e bloqueio; `MaintenanceText.NO_GUEST_DATA`; `fun defaultOrigin(permissions: Set<String>): WorkOrderOrigin`.

### Task 3: edição, anexos, bloqueio da UH e verificação ao vivo

**Objetivo:** quem gere edita a OS, anexa e retira fotos e PDFs e bloqueia a UH; a etapa é verificada contra o `zeny-front`.

**Critérios de aceite:**
- Edição (`manage`): o formulário nasce com os valores lidos; mudar só a prioridade manda o resto lido (ADR 0016); retirar o responsável, o terceiro ou o prazo manda `null`; custos obrigatórios pelo parser da E11; trocar o local de uma OS com bloqueio vigente mostra `WORK_ORDER_LOCATION_LOCKED` em pt-BR (critério 4) — `WorkOrderEditFormStateTest`.
- Anexos: escolher uma foto e um PDF os envia e mostra na OS (finalidade pela extensão), retirar desvincula, abrir baixa em memória; `FILE_ALREADY_ATTACHED` em pt-BR (critério 5) — `WorkOrderAttachmentsStateTest`.
- Bloqueio (`manage`, botão só em OS de UH não final): pede tipo (OOO/OOS) e período (padrão: a data operacional), confirma com a UH e o período; OOO com `APPROVAL_REQUIRED` abre o diálogo do M1 e repete com o token — a aprovação do critério 3 fica provada aqui e no teste da fachada (Task 1), porque a verificação ao vivo não tem usuário Manutenção (H6); a recusa `WORK_ORDER_NOT_ROOM` (OS de área) é coberta no state e na verificação ao vivo, não por botão (critério 3 e 4) — `WorkOrderBlockStateTest`.
- Verificação ao vivo `LiveWorkOrdersCheck` (`app/src/test/.../maintenance/`), ligada por `ZENY_LIVE_WORK_ORDERS=1` e pulada sem ela, pelos state holders reais e os segredos `ZENY_LIVE_*` (Recepcionista; administrador como gestor, que não precisa de aprovação no OOO; Governanta como segunda sessão do mapa), com um `finally` que conclui a OS de UH (concluir libera o OOO sem aprovação) e cancela as demais que ficaram abertas, para o `zeny-front` compartilhado não ficar com OOO nem OS abertos:
  - como Recepcionista, abre uma OS numa UH vaga e livre do seed: `OPEN`, número `^OS-\d{4}-\d{6}$`, sem ações de gestão;
  - como gestor, inicia, pausa com motivo, retoma; uma ação com a versão velha dá `412` e relê; bloqueia a UH em OOO (com aprovação, se pedida) e o `RoomMapState` da sessão da Governanta mostra a UH em OOO em até 2 s; troca de local com o bloqueio dá `WORK_ORDER_LOCATION_LOCKED`; anexa um PNG e um PDF pequenos gerados no teste; vincular o arquivo da primeira OS numa segunda dá `FILE_ALREADY_ATTACHED`; conclui com custos → `DONE`, sem ações, e o mapa mostra a UH Suja e sem OOO; agir de novo dá a mensagem de `WORK_ORDER_TRANSITION_NOT_ALLOWED`;
  - uma OS de área recusa o bloqueio com `WORK_ORDER_NOT_ROOM` (pela fachada/state, sem botão).
  - comando: `(set -a; . /home/caio/repos/ZenyHotelManager-DesktopFront/.server/live-secrets.env; set +a; ZENY_LIVE_WORK_ORDERS=1 timeout 1200 ./gradlew :app:test --tests '*LiveWorkOrdersCheck' --rerun --max-workers=2)`, com o XML do resultado guardado no report file.
- Verificação: `timeout 1200 ./gradlew :app:test --tests '*maintenance*' :app:ktlintCheck :app:detekt` verde, e a verificação ao vivo verde (se o `zeny-front` não responder em `http://127.0.0.1:8088`, relate e não recrie o ambiente).

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/maintenance/` (novos: `WorkOrderEditFormState.kt`, `WorkOrderAttachmentsState.kt`, `WorkOrderBlockState.kt`, `WorkOrderForms.kt`; mudam `WorkOrderDetailView.kt` e `WorkOrderDetailState.kt`), `app/.../AppRoot.kt` (seletor de arquivos e coordenador de aprovação para a área), `app/src/test/.../maintenance/`.

**Tamanho:** ~60 min; 7 arquivos de produção.

**Depende de:** Task 2.

**Interfaces:**
- Consome: `MaintenanceSource`, `WorkOrderDetailState`, `MaintenanceText` (Task 2); `update`, `upload`, `link`, `detach`, `download`, `blockRoom`, `FieldChange`, `WorkOrderEdit`, `WorkOrderUpload` (Task 1); `LocalGuestFileToolsFactory`; `RoomMapState` nos testes ao vivo.
- Produz: nada que outra fatia consuma.
