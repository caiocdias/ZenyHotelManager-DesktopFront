# M6 E02 — OOO e OOS — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** a área Governança ganha a aba "Bloqueios", com a lista dos períodos fora de ordem (OOO) e fora de serviço (OOS), a abertura de um período a partir do painel da UH no mapa, a edição e a liberação, com a aprovação de superior quando o servidor a pede; o mapa e a disponibilidade refletem a mudança.

**Architecture:** uma `OutOfOrderFacade` nova no `core` lê a lista em páginas e o período com `ETag`, e expõe abrir, editar (`If-Match`) e liberar como `ApprovableAction` sem `Idempotency-Key` (o contrato não a declara), no padrão de `Approval.kt`. No `app`, a porta `RoomsSource` ganha essas operações; a aba "Bloqueios" (lista, filtros, editar, liberar) e o formulário de período (abrir e editar) seguem o ciclo de vida da E01 (`remember` com a chave da porta, do `sessionId` e das permissões; `close` no `DisposableEffect`); a aprovação passa pelo `ApprovalCoordinator` da casca, como nas ações da Recepção. O mapa não muda: ele já recarrega a cada `rooms.out-of-order` do tópico `rooms` e mostra a sobreposição. Nenhuma dependência nova, nenhum módulo novo.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, SDK gerado (`RoomsApi`), `DateInput`/`DateField` do `design`, JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "E02 — OOO e OOS" (com "Contexto confirmado" e "Restrições e invariantes"); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0008, 0013, 0014 e 0016. Contrato: `api/openapi.yaml` (`listOutOfOrderPeriods`, `openOutOfOrder`, `getOutOfOrder`, `updateOutOfOrder`, `releaseOutOfOrder`, `OpenOutOfOrderRequest`, `OutOfOrderRequestBody`, `OutOfOrderResponse`). Base: o plano da E01 (painel da UH, `RoomsSource`, `AuthorNames`, ciclo de vida dos estados) e as ações aprováveis da Recepção (M2 E05, `RoomMoveState`).

**Riscos:** autenticação ou autorização (`rooms.outoforder.manage` é sensível: sem ela, abrir, editar e liberar OOO pedem aprovação de superior; OOS exige `rooms.outofservice.manage`, sem aprovação); concorrência (a edição com `If-Match`/`412`; o período que outra sessão liberou ou alterou); migração ou escrita destrutiva de dados (o `PUT` troca o período inteiro, ADR 0016; a liberação devolve a UH ao status de retorno); parsing de entrada externa não confiável (as datas digitadas, o motivo e o responsável).

## Fatos do contrato e do código, conferidos em 2026-11-26 (servidor fixado `c942a356df5f`)

- `GET /api/v1/out-of-order` (cursor; filtros `from` — padrão a data operacional —, `to` — sem ele, de `from` em diante —, `roomId`, `kind`): os períodos que bloqueiam algum dia do intervalo, em ordem de início; o liberado só bloqueia até a véspera (`blockedUntil`), e o liberado antes de começar não aparece. `to` antes de `from`: `400 OUT_OF_ORDER_PERIOD_INVALID`. Exige `rooms.outoforder.read`.
- `OutOfOrderResponse`: `id`, `roomId`, `kind` (`OUT_OF_ORDER | OUT_OF_SERVICE`), `startsOn`, `endsOn`, `reason`, `responsible`, `returnStatus` (`DIRTY | CLEAN | INSPECTED`), `openedAt`, `openedBy` (anulável; nulo = o sistema), `updatedAt`, `version`; anuláveis `blockedUntil`, `releasedAt`, `releasedBy`, `releasedOn`. Desde o pin `c942a356df5f`, um período também nasce de uma OS (E12), com o motivo "OS <número>" e o nome do responsável; liberar à mão um período de OS é permitido.
- `POST /api/v1/rooms/{id}/out-of-order` (`OpenOutOfOrderRequest`: `kind`, `startsOn`, `endsOn`, `reason` até 500, `responsible` até 120 obrigatórios; `returnStatus` anulável, **padrão `DIRTY`**): até 365 dias; não começa antes da data operacional (`422 OUT_OF_ORDER_PERIOD_IN_PAST`); UH ativa (`422 ROOM_INACTIVE`); sem sobreposição (`409 OUT_OF_ORDER_OVERLAP`); OOO numa UH ocupada com o período incluindo a data operacional: `422 OUT_OF_ORDER_ROOM_OCCUPIED` (OOS pode). OOO: `rooms.outoforder.manage` ou aprovação (ação `rooms.out-of-order.open`); OOS: `rooms.outofservice.manage`. Responde `201` com o período. Declara o `X-Approval-Token`; não declara `Idempotency-Key`.
- `GET /api/v1/rooms/{id}/out-of-order/{periodId}`: com o `ETag`; `404 OUT_OF_ORDER_NOT_FOUND`.
- `PUT …/{periodId}` (`OutOfOrderRequestBody`: `startsOn`, `endsOn`, `reason`, `responsible`, `returnStatus`, todos obrigatórios; o tipo não muda): `If-Match` (ausente `428`; diferente `412`); `422 OUT_OF_ORDER_PERIOD_IN_PAST` (início ou fim alterado antes da data operacional), `422 OUT_OF_ORDER_RELEASED`, `409 OUT_OF_ORDER_OVERLAP`, `422 OUT_OF_ORDER_ROOM_OCCUPIED`. OOO: `manage` ou aprovação (ação `rooms.out-of-order.update`). Declara o `X-Approval-Token`.
- `POST …/{periodId}/release`: libera na data operacional; em vigor, a UH volta ao `returnStatus` (histórico com origem `MANUAL`); que ainda não começou, é cancelado; que já terminou, só é encerrado. Liberar de novo não muda nada. OOO: `manage` ou aprovação (ação `rooms.out-of-order.release`); OOS: `outofservice.manage`. Sem corpo; declara o `X-Approval-Token`; sem `If-Match`.
- Modelos (`RoomsPermissions` do servidor): `rooms.outoforder.read` — Gerente, Recepcionista, Governanta e Manutenção; `rooms.outoforder.manage` (sensível) — Gerente; `rooms.outofservice.manage` — Gerente e Manutenção.
- Tempo real: o tópico `rooms` leva `rooms.out-of-order` (`id` = o período) a cada abertura, alteração e liberação; o `RoomMapState` recarrega tudo em mensagens que não são `rooms.room-status`, e o ladrilho e o painel já mostram a sobreposição (`RoomDisplay.kt`, `RoomMapScreen.kt`, `outOfOrderKindLabel`).
- Catálogo: os seis `OUT_OF_ORDER_*` e `ROOM_INACTIVE` já têm mensagem pt-BR.
- `core`: `ApprovableAction`, `approvableWithoutKey` (`Approval.kt`); `ReservationsFacade.availability(from, to)` devolve o calendário por dia com `outOfOrder` (usado pela M3, `AvailabilityText`). `BusinessDate` e `DateInput.parse`/`DateField` no `design`.
- `app`: a área Governança tem as abas "Mapa" e "Divergências" (E01), o painel da UH com o `RoomActionsState` e o `AuthorNames` por área e sessão; a aprovação nas áreas sai do `LocalApprovalCoordinator` da casca (`approveAction(approval, action)` no `AppRoot`).

## Global Constraints

- Nada de JSON, `code` cru, enum cru nem id na tela; `code` desconhecido mostra o `detail`; `errors[]` do `400` vai ao campo de mesmo nome (`startsOn`, `endsOn`, `reason`, `responsible`) (design §6.2).
- Enums do contrato (`kind`, `returnStatus`) são fechados (sem `x-extensible-enum`): valor fora do contrato vira `ApiError.IncompatibleResponse` na leitura e cai no erro com "Tentar de novo", sem derrubar a aba nem o mapa; os `when` sobre eles são exaustivos, sem ramo "Outro".
- Campo com padrão no servidor vai sempre explícito (ADR 0014): na abertura, `returnStatus` vai sempre com o valor escolhido (a tela começa em "Suja", o padrão do servidor).
- `PUT` reenvia o que a tela não edita com o valor lido (ADR 0016); aqui os cinco campos do corpo são editáveis e obrigatórios, e o tipo não vai (não muda). O `If-Match` é o `ETag` da leitura mais recente do período (`getOutOfOrder`), nunca um montado a partir da `version`.
- `412` na edição mostra "O bloqueio foi alterado por outra pessoa. Os dados foram recarregados; confira e salve de novo.", relê o período e mantém o formulário aberto com os valores do servidor; `428` segue o mesmo caminho (com corpo, `Problem(428)`; sem corpo, `Unexpected(428)`, como na E01). `404 OUT_OF_ORDER_NOT_FOUND` e `422 OUT_OF_ORDER_RELEASED` fecham o formulário com a mensagem e refazem a lista.
- Sem `Idempotency-Key` em nenhuma das três escritas: com resultado desconhecido (rede), nada se repete sozinho. A abertura avisa "Não foi possível confirmar o bloqueio. Confira a lista antes de abrir de novo." e refaz a lista (a sobreposição `409` protege a repetição); a edição e a liberação avisam "Não foi possível confirmar a alteração." e relêem (a liberação é idempotente).
- Aprovação de superior: o `403 APPROVAL_REQUIRED` passa pelo diálogo do M1 (`ApprovalCoordinator.run`); cancelar a aprovação não faz nada e mantém o formulário; a repetição aprovada leva só o token (`approvableWithoutKey`).
- Permissões efetivas pelo construtor (ADR 0013): a aba "Bloqueios" existe com `rooms.outoforder.read`; abrir, editar e liberar **OOO** aparecem com `rooms.outoforder.read` (sem `rooms.outoforder.manage`, o servidor pede a aprovação; decisão do orquestrador, a registrar em "Decisões para o usuário"); abrir, editar e liberar **OOS** só com `rooms.outofservice.manage` (OOS não tem aprovação); o tipo "Fora de serviço" só aparece no formulário com essa permissão. O `403` sem aprovação mostra a mensagem do catálogo. Nenhuma tela lê o `me`.
- Datas: `DateInput.parse` (dd/mm/aaaa); o fim não antes do início; no máximo 365 dias contando as duas pontas; recusa local no campo, sem ir à rede. O servidor continua decidindo o passado e a sobreposição.
- Motivo e responsável: aparados; em branco, recusa local no campo ("Informe o motivo.", "Informe o responsável."); acima de 500 e 120 caracteres, recusa local no campo.
- Autor ("Aberto por", "Liberado por"): o `AuthorNames` da área (E01), com a mesma regra ("Sistema", o usuário da sessão, o nome com `iam.users.read`, senão "Outro usuário"). Nunca o UUID.
- LGPD: motivo e responsável podem trazer nome de pessoa; nunca vão a log nem a `toString`.
- Features não chamam o `sdk` (ADR 0008): só fachadas do `core`; modelos gerados de leitura (`OutOfOrderResponse`) podem ser usados.
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: aba "Bloqueios"; no painel da UH, a ação "Bloquear UH"; formulário "Novo bloqueio" / "Editar bloqueio", campos "Tipo" ("Fora de ordem", "Fora de serviço" — os rótulos de `outOfOrderKindLabel`), "Início", "Fim", "Motivo", "Responsável" e "Situação na liberação" ("Suja", "Limpa", "Inspecionada"), botões "Salvar" e "Cancelar"; na lista, colunas "UH", "Tipo", "Período", "Motivo", "Responsável", "Situação" ("Em vigor", "Agendado", "Liberado em <data>", "Encerrado"), filtros "De", "Até" e "Tipo" ("Todos", "Fora de ordem", "Fora de serviço"), ações "Editar" e "Liberar", "Carregar mais", "Atualizar"; confirmação da liberação "Liberar o bloqueio da UH <número>? Se ele estiver em vigor, a UH volta a <situação>."; vazio "Nenhum bloqueio no período."
- Verificação rápida (CLAUDE.md): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, um trio por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- Regra C-M6: arquivos de teste com commit `Soul: testador` (os `*AtaqueTest*`, `RoomMapAtaqueSupport.kt`, `RoomActionsMessageAtaqueTest.kt`, `RoomGovernanceAtaqueTest.kt`) só o testador altera; o desenvolvedor estende `FakeRoomsSource.kt` e os próprios testes, e para (DONE_WITH_CONCERNS) se a compilação exigir mexer num arquivo do testador.

## Review Focus

1. **Período que mudou por baixo do formulário** (outra sessão editou, liberou, ou o período sumiu): `412` relê e mantém o formulário; liberado (`422 OUT_OF_ORDER_RELEASED`) ou inexistente (`404`) fecha com a mensagem e refaz a lista. Testes na Task 2 (`preconditionFailedRereadsAndKeepsTheForm`, `releasedOrMissingClosesTheFormAndRefreshes`).
2. **Datas digitadas fora do formato ou incoerentes** (31/02, fim antes do início, 366 dias, vazio, "2026-11-30"): recusa no campo sem ir à rede. Teste na Task 2 (`datesAreParsedAndCheckedLocally`).
3. **Aprovação cancelada ou negada** (o superior erra o PIN, o usuário cancela): cancelar não envia nada e mantém o formulário; PIN errado mostra a mensagem do diálogo do M1. Teste na Task 2 (`cancelledApprovalKeepsTheFormAndSendsNothing`).
4. **Período de OS e período sem autor** (motivo "OS 12", `openedBy` nulo): aparecem na lista como os outros, com "Sistema" no autor, e podem ser liberados. Teste na Task 2 (`workOrderPeriodIsListedAndReleasable`).
5. **Lista com filtro de datas invertido ou muitas páginas** ("De" depois de "Até"; mais de uma página): o filtro invertido é recusado no campo sem ir à rede; "Carregar mais" não repete linhas; uma resposta de filtro antigo é descartada. Teste na Task 2 (`filtersAreCheckedAndStaleResponsesDiscarded`).

## Revisão de arquitetura

(pendente)

---

### Task 1: OOO e OOS no `core`

**Objetivo:** o `core` lista os períodos em páginas com os filtros, lê um período com o `ETag` e oferece abrir, editar e liberar como ações aprováveis, com os campos sempre explícitos e as recusas locais antes da rede.

**Critérios de aceite:**
- `OutOfOrderFacadeTest.pageSendsTheFilters`: `page(filter, cursor, limit)` manda `from`, `to`, `roomId` e `kind` só quando dados; devolve `Page<OutOfOrderResponse>` com `nextCursor` em branco como nulo; `to` antes de `from` lança `LocalValidationException` antes da rede.
- `periodVersionReturnsTheEtag`: `period(roomId, periodId)` devolve `OutOfOrderVersion(period, etag)`; sem `ETag` (ou em branco), `IncompatibleResponse`; `404 OUT_OF_ORDER_NOT_FOUND` tipado.
- `openSendsEveryFieldExplicitly`: `open(roomId, input): ApprovableAction<OutOfOrderResponse>`; o corpo traz `kind`, `startsOn`, `endsOn`, `reason` e `responsible` aparados e `returnStatus` sempre explícito; sem `Idempotency-Key`; `run(token)` manda o `X-Approval-Token`; os erros do contrato (`409`, `422 *`, `403 APPROVAL_REQUIRED`) tipados.
- `updateSendsIfMatchAndTheWholeBody`: `update(current, edit): ApprovableAction<OutOfOrderVersion>`; `If-Match` com o `ETag` de `current`, os cinco campos explícitos, sem `kind`; `current.etag` em branco lança antes da rede; `412`/`428` tipados; a resposta sem `ETag` é `IncompatibleResponse`.
- `releaseSendsNoBody`: `release(roomId, periodId): ApprovableAction<OutOfOrderResponse>`, sem `If-Match` nem `Idempotency-Key`.
- `localRefusals`: ids que não são UUID (`IllegalArgumentException`), motivo ou responsável em branco ou acima do limite, fim antes do início e mais de 365 dias lançam `LocalValidationException` antes da rede, sem o valor na mensagem.
- `toStringHidesReasonAndResponsible`: `toString` de `OutOfOrderInput`, `OutOfOrderEdit` e `OutOfOrderVersion` sem motivo nem responsável.
- Enums de entrada no `core`, sem colidir com os gerados: `BlockKind` (`OUT_OF_ORDER`, `OUT_OF_SERVICE`) e o `ReturnHousekeeping` (`DIRTY`, `CLEAN`, `INSPECTED`).
- A fachada entra no `ZenyCore` como `core.outOfOrder`, no padrão das outras.
- Verificação: trio do `core` (`--tests '*OutOfOrder*'`), do `app` (`--tests '*Room*'`) e do `demo-seed`, verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/OutOfOrderFacade.kt` (novo), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`; testes em `core/src/test/.../facade/`.

**Tamanho:** ~45 min; 2 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: A aba "Bloqueios" e o formulário do período

**Objetivo:** a área Governança ganha a aba "Bloqueios", com a lista filtrada, "Editar" e "Liberar"; o painel da UH no mapa ganha "Bloquear UH"; o formulário abre e edita com validação no campo, aprovação de superior, `If-Match` e o resultado desconhecido tratados.

**Critérios de aceite:**
- `RoomsSource` ganha `outOfOrderPage`, `outOfOrderPeriod`, `openOutOfOrder`, `updateOutOfOrder` e `releaseOutOfOrder` (no `ServerConnection` sobre `core.outOfOrder`; `FakeRoomsSource` estendido).
- `OutOfOrderListStateTest`: a aba existe com `rooms.outoforder.read` (`tabIsOfferedOnlyWithOutOfOrderRead`); começa com "De" = a data operacional (`businessDay()`), sem "Até" e "Todos"; mostra o número da UH (do mapa; sem ele, "UH" sem número, nunca o id), o tipo, o período, o motivo, o responsável, a situação ("Em vigor", "Agendado", "Liberado em <data>", "Encerrado", calculada com `startsOn`, `endsOn`, `releasedOn` e a data operacional) e "Aberto por" pelo `AuthorNames`; `filtersAreCheckedAndStaleResponsesDiscarded` (Review Focus 5); `workOrderPeriodIsListedAndReleasable` (Review Focus 4); "Atualizar" e a volta de uma escrita refazem a lista; vazio mostra "Nenhum bloqueio no período."; erro com "Tentar de novo".
- `OutOfOrderFormStateTest`:
  - abrir pelo painel da UH (`openFor(roomId)`) e editar pela lista (`edit(period)`, que lê o período com `ETag`);
  - `kindOffersOutOfServiceOnlyWithItsPermission`: "Fora de serviço" só com `rooms.outofservice.manage`; "Editar" e "Liberar" de um OOS só com ela;
  - `datesAreParsedAndCheckedLocally` (Review Focus 2), `reasonAndResponsibleAreRequired`, os limites de tamanho;
  - `openGoesThroughApproval` (critério 1 da etapa: sem `manage`, o `403 APPROVAL_REQUIRED` abre o diálogo; com o token, a abertura sai e a lista se refaz); `cancelledApprovalKeepsTheFormAndSendsNothing` (Review Focus 3);
  - `occupiedRoomShowsTheCatalogMessage` (critério 2 da etapa: `422 OUT_OF_ORDER_ROOM_OCCUPIED` mostra "A UH está ocupada e não pode ser bloqueada." e mantém o formulário);
  - `serverFieldErrorsGoToTheirFields` (`400` com `errors[]`), `overlapAndPastShowTheCatalogMessage`;
  - `preconditionFailedRereadsAndKeepsTheForm`, `releasedOrMissingClosesTheFormAndRefreshes` (Review Focus 1);
  - `unknownOpenResultWarnsAndDoesNotRepeat`, `unknownEditOrReleaseResultWarnsAndRereads`;
  - `releaseAsksForConfirmation` (critério 3 da etapa: com a confirmação fixa, a liberação sai pela aprovação quando pedida, e a lista se refaz);
  - `noDoubleSubmitWhileWriting`; `toString` dos estados sem motivo nem responsável.
- Ciclo de vida (o da E01): o estado da lista nasce no `HousekeepingArea` com `remember(source, sessionId, permissions)` e fecha no `DisposableEffect`; o formulário nasce por abertura e fecha ao sair; a aprovação vem do `LocalApprovalCoordinator` da casca pelo mesmo `approveAction` do `AppRoot`.
- Telas (`OutOfOrderScreenTest`): etiquetas `housekeeping-tab-blocks`, `block-filter-from`, `block-filter-to`, `block-filter-kind-<KIND|ALL>`, `block-row-<índice>`, `block-edit-<índice>`, `block-release-<índice>`, `blocks-more`, `blocks-refresh`, `blocks-empty`, `room-block` (a ação no painel da UH), `block-form`, `block-kind-<KIND>`, `block-starts-on`, `block-ends-on`, `block-reason`, `block-responsible`, `block-return-<STATUS>`, `block-save`, `error-startsOn`, `error-endsOn`, `error-reason`, `error-responsible`, `block-form-message`.
- Verificação: trio do `app` (`--tests '*OutOfOrder*' --tests '*Room*' --tests '*Shell*' --tests '*AppRoot*'`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/rooms/` (`OutOfOrderListState.kt` novo, `OutOfOrderFormState.kt` novo, `OutOfOrderScreen.kt` novo, `OutOfOrderForm.kt` novo, `RoomsSource.kt`, `RoomDisplay.kt` para os rótulos, `RoomActionsPanel.kt` para "Bloquear UH"); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt` (a aba e a aprovação); testes em `app/src/test/.../rooms/`.

**Tamanho:** ~60 min; 9 arquivos de produção. Está no teto: se estourar, o desenvolvedor reporta DONE_WITH_CONCERNS com o que ficou.

**Depende de:** Task 1 (`OutOfOrderFacade`, `OutOfOrderInput`, `OutOfOrderEdit`, `OutOfOrderVersion`, `BlockKind`, `ReturnHousekeeping`).

### Task 3: A verificação ao vivo

**Objetivo:** uma verificação ao vivo prova os três critérios da etapa contra o `zeny-front`, pelos state holders reais, e deixa o ambiente como estava.

**Critérios de aceite:**
- `LiveOutOfOrderCheck` (opt-in por `ZENY_LIVE_HOUSEKEEPING=1`, no molde da `LiveRoomGovernanceCheck`; com `ZENY_LIVE_URL`, `ZENY_LIVE_HOUSEKEEPER_*`, `ZENY_LIVE_APPROVER_LOGIN`/`PIN` e `ZENY_LIVE_VIEWER_*`; credenciais nunca impressas; só ids, números de UH e contagens na saída; com o opt-in, a falta de credencial, de UH vaga ou de UH ocupada **falha**, nunca pula):
  1. a Governanta abre, pelo `OutOfOrderFormState` real com um `ApprovalCoordinator` que responde com o login e o PIN do aprovador, um OOO de amanhã a depois de amanhã numa UH vaga sem alocação nesse período; o `RoomMapState` da Recepcionista, noutra sessão, mostra a sobreposição só quando o período estiver em vigor — então o teste confere a lista (o período aparece "Agendado") e a disponibilidade de `core.reservations.availability(amanhã, depois de amanhã)`: `outOfOrder` sobe 1 em cada dia e o disponível cai 1 (critério 1). Uma segunda abertura, de hoje a amanhã, numa UH vaga diferente, aparece no mapa da Recepcionista como "Fora de ordem" em até 2 s;
  2. a abertura de um OOO de hoje numa UH ocupada mostra "A UH está ocupada e não pode ser bloqueada." e não cria nada (critério 2);
  3. a liberação dos dois períodos pela lista (com a aprovação) devolve a UH (o mapa da Recepcionista volta a mostrar a UH sem sobreposição, e a situação de governança é a de retorno), a lista se refaz e a disponibilidade volta (critério 3).
  O teste libera tudo o que abriu mesmo quando falha no meio (`finally`).
  O orquestrador roda: `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; ZENY_LIVE_HOUSEKEEPING=1 timeout 540 ./gradlew :app:test --tests '*LiveOutOfOrderCheck' --rerun)`, com a contagem conferida no XML do JUnit (3 testes, 0 pulados), copiado para o workspace logo depois.
- Verificação: trio do `app` (`--tests '*OutOfOrder*' --tests '*Room*'`), verde.

**Áreas tocadas:** `app/src/test/kotlin/com/zeny/desktop/app/rooms/LiveOutOfOrderCheck.kt` (novo); se a verificação revelar defeito de produção, a correção entra aqui, nos arquivos da Task 2.

**Tamanho:** ~35 min; 0 arquivos de produção previstos.

**Depende de:** Task 2 (`OutOfOrderFormState`, `OutOfOrderListState`, a porta).

## Interfaces

Existentes, consumidas:

```kotlin
// core.facade
fun interface ApprovableAction<T : Any> { suspend fun run(approvalToken: String?): ApiResponse<T> }
internal fun <T : Any> ApiExecutor.approvableWithoutKey(call: suspend (CallOptions) -> HttpResponseTyped<T>): ApprovableAction<T>
class ReservationsFacade { suspend fun availability(from: BusinessDate, to: BusinessDate): AvailabilityResponse }
class LocalValidationException(message: String) : IllegalArgumentException(message)
// app.rooms (E01)
interface RoomsSource { /* …, businessDay(), userNames() */ }
class AuthorNames(source: RoomsSource, permissions: Set<String>, user: SessionUser?) { suspend fun authorOf(userId: String?): String }
// app.approval
class ApprovalCoordinator { suspend fun <T : Any> run(action: ApprovableAction<T>): ApiResponse<T>? }   // null = cancelado
```

Produzidas pela Task 1:

```kotlin
// core.facade
enum class BlockKind { OUT_OF_ORDER, OUT_OF_SERVICE }
enum class ReturnHousekeeping { DIRTY, CLEAN, INSPECTED }
data class OutOfOrderFilter(val from: BusinessDate?, val to: BusinessDate?, val roomId: String?, val kind: BlockKind?)
data class OutOfOrderInput(val kind: BlockKind, val startsOn: BusinessDate, val endsOn: BusinessDate, val reason: String, val responsible: String, val returnStatus: ReturnHousekeeping)
data class OutOfOrderEdit(val startsOn: BusinessDate, val endsOn: BusinessDate, val reason: String, val responsible: String, val returnStatus: ReturnHousekeeping)
data class OutOfOrderVersion(val period: OutOfOrderResponse, val etag: String)
class OutOfOrderFacade {
    suspend fun page(filter: OutOfOrderFilter, cursor: String?, limit: Int = 50): Page<OutOfOrderResponse>
    suspend fun period(roomId: String, periodId: String): OutOfOrderVersion
    fun open(roomId: String, input: OutOfOrderInput): ApprovableAction<OutOfOrderResponse>
    fun update(current: OutOfOrderVersion, edit: OutOfOrderEdit): ApprovableAction<OutOfOrderVersion>
    fun release(roomId: String, periodId: String): ApprovableAction<OutOfOrderResponse>
}
// ZenyCore: val outOfOrder: OutOfOrderFacade
```

Produzidas pela Task 2:

```kotlin
// app.rooms
interface RoomsSource {
    suspend fun outOfOrderPage(filter: OutOfOrderFilter, cursor: String?): Page<OutOfOrderResponse>
    suspend fun outOfOrderPeriod(roomId: String, periodId: String): OutOfOrderVersion
    fun openOutOfOrder(roomId: String, input: OutOfOrderInput): ApprovableAction<OutOfOrderResponse>
    fun updateOutOfOrder(current: OutOfOrderVersion, edit: OutOfOrderEdit): ApprovableAction<OutOfOrderVersion>
    fun releaseOutOfOrder(roomId: String, periodId: String): ApprovableAction<OutOfOrderResponse>
}
class OutOfOrderListState(source: RoomsSource, scope: CoroutineScope, permissions: Set<String>, authors: AuthorNames, roomNumbers: () -> Map<String, String>) { fun refresh(); fun close() }
class OutOfOrderFormState(source: RoomsSource, scope: CoroutineScope, permissions: Set<String>, approve: suspend (ApprovableAction<*>) -> ApiResponse<*>?, onDone: () -> Unit) {
    fun openFor(roomId: String); fun edit(period: OutOfOrderResponse); fun release(period: OutOfOrderResponse); fun close()
}
```
