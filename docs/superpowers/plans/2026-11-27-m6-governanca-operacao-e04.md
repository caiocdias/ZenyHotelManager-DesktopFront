# M6 E04 — Relatórios de checklist — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** a área "Checklists" (E03) ganha a aba "Relatórios", com a conformidade por modelo (com uma barra simples da taxa), os itens mais reprovados e o histórico de uma UH, todos com o filtro de período; os números na tela são os da API.

**Architecture:** uma `ChecklistReportsFacade` nova no `core` faz as três leituras (`getChecklistComplianceReport`, `getChecklistFailedItemsReport`, `getChecklistLocationHistory`) e converte as taxas decimais do contrato em `BigDecimal`. A `ChecklistsFacade.start` ganha um sujeito opcional (UH), para que uma execução avulsa possa entrar no histórico do local. No `app`, a porta `ChecklistsSource` ganha as três leituras e a lista das UHs; a aba "Relatórios" fica dentro da área "Checklists", com um estado por relatório e o filtro de período comum, no ciclo de vida da E03. Nenhuma dependência nova: a barra da taxa é um `Box` com largura proporcional.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, SDK gerado (`ChecklistsApi`), `DateField` do `design`, JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "E04 — Relatórios de checklist"; design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0008 e 0013. Contrato: `api/openapi.yaml` (as três operações de `checklist-reports`, `startChecklistExecution`). Base: o plano e o handoff da E03.

**Riscos:** autenticação ou autorização (`checklists.reports.read` — Gerente e Governanta — decide a aba; o servidor decide); dado pessoal ou segredo (o executor de cada linha do histórico, pelo `AuthorNames`); concorrência (leituras assíncronas que competem: dois períodos aplicados seguidos, troca de UH com "Carregar mais" em voo, fechamento com leitura em voo, a data operacional chegando depois de o usuário digitar — acrescentado pela revisão final); parsing de entrada externa não confiável (as datas do filtro digitadas; as taxas decimais vindas do servidor).

## Fatos do contrato e do código, conferidos em 2026-11-27 (servidor fixado `c942a356df5f`)

- `GET /api/v1/checklist-reports/compliance` (`from`, `to` — datas no fuso do hotel, inclusive, opcionais —, `templateId`, `subjectType`, `subjectId`): por modelo, as execuções **concluídas** no período (pela conclusão), com `okCount`, `notOkCount`, `notApplicableCount`, `evaluatedCount` (OK + NÃO OK) e `complianceRate` (texto decimal em pontos, `"12.5"` = 12,5%, até 4 casas; **nulo** sem nada avaliado), em ordem de nome do modelo; `templateName` é o nome atual. Fim antes do início: `400 CHECKLIST_REPORT_PERIOD_INVALID`.
- `GET …/failed-items` (os mesmos filtros e `limit`): os itens de marcação com ao menos um NÃO OK, do mais reprovado ao menos, com `itemKey`, `itemLabel` (o da versão mais nova), as contagens e `failureRate` (não nulo).
- `GET …/location-history` (`subjectType` e `subjectId` **obrigatórios**, `from`, `to`, `templateId`, cursor): as execuções de um local em qualquer situação, inclusive a pendente de rotina, da mais recente para a mais antiga por `referenceAt` (conclusão, senão início, senão prazo), com as contagens (parciais em andamento), `status`, `executorId` (nulo na pendente), `completedAt`, `startedAt`, `dueAt`, `businessDate`, `versionNumber`.
- Os relatórios exigem `checklists.reports.read` (nos modelos, Gerente e Governanta, `ALL`). O catálogo já tem `CHECKLIST_REPORT_PERIOD_INVALID`.
- Sujeito de UH: `subjectType = "rooms.room"` e o id da UH (`ChecklistExecutions.kt:89` do servidor). As avulsas da E03 são iniciadas sem sujeito (`ChecklistsFacade.start(templateId)`), então não entram no histórico de local; `StartChecklistExecutionRequest.subject` é anulável e pode ir com o `templateId`.
- `app`: a área "Checklists" (`ChecklistsSource`, `ChecklistListState`, `ChecklistsScreen`, `AuthorNames` da área) e a casca; as UHs vêm de `core.rooms.statuses()` (número e id; `rooms.status.read`).

## Global Constraints

- Nada de JSON, `code` cru, enum cru nem id na tela; `code` desconhecido mostra o `detail` (design §6.2).
- Enums do contrato fechados: valor fora vira `IncompatibleResponse` e cai no erro com "Tentar de novo"; `when` exaustivos.
- Taxas: o texto decimal do contrato é convertido no `core` em `BigDecimal` (texto ilegível → `IncompatibleResponse`, sem o valor na mensagem); a tela mostra com vírgula e no máximo uma casa ("12,5%"; "100%"; "0%"); taxa nula mostra "—" e a barra vazia. Os números (contagens e taxas) são os do servidor, sem recálculo no cliente.
- Período: "De" e "Até" pelo `DateInput` (dd/mm/aaaa); padrão: os 30 dias que terminam na data operacional (`businessDay()`); "Até" antes de "De" é recusado no campo sem ir à rede; o `400 CHECKLIST_REPORT_PERIOD_INVALID` mostra a mensagem do catálogo. O filtro é comum aos três relatórios.
- Permissões efetivas pelo construtor (ADR 0013): a aba "Relatórios" só existe com `checklists.reports.read`; o histórico por UH lista as UHs com `rooms.status.read` (sem ela, o relatório mostra "Sem acesso à lista de UHs."). O `403` mostra a mensagem do catálogo. Nenhuma tela lê o `me`.
- Executor no histórico: pelo `AuthorNames` da área; nulo mostra "Sem executor".
- Estados vazios em pt-BR: "Nenhuma execução concluída no período.", "Nenhum item reprovado no período.", "Nenhuma execução nesta UH no período."; antes de escolher a UH: "Escolha uma UH."
- Features não chamam o `sdk` (ADR 0008).
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: aba "Relatórios"; seções "Conformidade por modelo", "Itens mais reprovados", "Histórico por UH"; filtro "De", "Até", "Aplicar"; colunas "Modelo", "Execuções", "OK", "Não OK", "Não se aplica", "Conformidade"; "Item", "Reprovações", "Taxa de reprovação"; "Data", "Modelo", "Situação", "Executor", "Conformidade"; "UH"; "Carregar mais"; "Tentar de novo".
- Verificação rápida (com o `detektMain`/`detektTest` que o `build` roda): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektMain :<módulo>:detektTest`, um grupo por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- Regra C-M6: arquivos de teste com commit `Soul: testador` (os `*AtaqueTest*`, `ChecklistAtaqueTest.kt`, `LiveChecklistCheck.kt`, `ChecklistPhotoDownloadAtaqueTest.kt`) só o testador altera; parâmetros novos de construtores e composables entram no fim, com padrão; o desenvolvedor para (DONE_WITH_CONCERNS) se a compilação exigir mexer num arquivo do testador.

## Review Focus

1. **Período sem dados ou invertido** (um mês sem execução; "Até" antes de "De"; datas digitadas fora do formato): o estado vazio em pt-BR; o invertido e o ilegível recusados no campo, sem rede. Teste na Task 2 (`emptyAndInvertedPeriodsAreHandled`).
2. **Taxa nula ou nas pontas** (modelo só com "não se aplica", 0%, 100%, "12.3456"): "—" e barra vazia na nula; arredondamento para uma casa só na exibição. Testes nas Tasks 1 e 2 (`ratesAreParsedFromTheContractText`, `ratesAreShownWithOneDecimalAndTheBar`).
3. **Troca rápida do filtro ou da UH** (o usuário aplica dois períodos seguidos): a resposta mais velha é descartada. Teste na Task 2 (`staleReportResponsesAreDiscarded`).
4. **Histórico longo** (mais de uma página): "Carregar mais" sem repetir linhas. Teste na Task 2 (`historyPagesWithoutRepeating`).

## Revisão de arquitetura

- **Veredito:** dispensada (orquestrador, 2026-11-27).
- **O que foi conferido para dispensar:** a etapa não cria nem contraria ADR (segue o 0008 e o 0013 como estão; não há `ARCHITECTURE.md`); não muda contrato público, schema nem formato persistido (só consome três leituras do contrato fixado e o campo `subject`, já existente e anulável, da criação da execução); não toca persistência nem migração; não muda fronteira de módulo ou serviço (nenhum módulo Gradle novo, nenhuma dependência nova entre módulos; a fachada nova é do `core` e a porta é a `ChecklistsSource` da E03, no padrão das outras); não traz peça nova de runtime (a barra da taxa é um `Box`, sem biblioteca de gráfico). O parâmetro novo de `ChecklistsFacade.start` entra no fim, com padrão, sem mudar as chamadas existentes.

---

### Task 1: Os relatórios no `core` e a avulsa com UH

**Objetivo:** o `core` lê os três relatórios com o filtro de período e converte as taxas; a execução avulsa pode levar a UH como sujeito.

**Critérios de aceite:**
- `ChecklistReportsFacadeTest.complianceSendsThePeriod` (`from`/`to` como datas, só quando dados; devolve `List<TemplateCompliance>` com as contagens e `rate: BigDecimal?`), `failedItemsSendsThePeriodAndLimit` (padrão 20), `locationHistoryNeedsTheRoom` (`subjectType = "rooms.room"`, o id da UH, cursor em branco como fim; devolve `Page<LocationHistoryEntry>`); `periodInvertedIsRefusedLocally` (`LocalValidationException` antes da rede); `400 CHECKLIST_REPORT_PERIOD_INVALID` e `403` tipados.
- `ratesAreParsedFromTheContractText` ("12.5", "0", "100", "12.3456" → `BigDecimal` exato; nulo → `null`; texto ilegível → `IncompatibleResponse`, sem o valor na mensagem).
- `ChecklistsFacadeTest.startCanCarryTheRoom`: `start(templateId, roomId: String? = null)` manda `subject = {type: "rooms.room", id}` quando dado e `Undefined` quando não; id que não é UUID lança antes da rede; as chamadas existentes continuam iguais.
- `toString` dos tipos novos sem nome de modelo nem id de executor.
- A fachada entra no `ZenyCore` como `core.checklistReports`.
- Verificação: grupo do `core` (`--tests '*ChecklistReports*' --tests '*ChecklistsFacade*'`), do `app` (`--tests '*Checklist*'`) e do `demo-seed`, verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/ChecklistReportsFacade.kt` (novo), `ChecklistsFacade.kt`, `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`; testes em `core/src/test/.../facade/`.

**Tamanho:** ~40 min; 3 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: A aba "Relatórios"

**Objetivo:** a área "Checklists" ganha a aba "Relatórios", com os três relatórios, o filtro de período comum, a barra da conformidade e o histórico de uma UH escolhida.

**Critérios de aceite:**
- `ChecklistsSource` ganha `compliance`, `failedItems`, `locationHistory` e `rooms(): List<RoomChoice>` (número e id, pela `core.rooms.statuses()`, só as ativas, em ordem natural do número); o `CoreConnection` implementa; o fake estendido (o do desenvolvedor).
- `ChecklistReportsStateTest`:
  - `tabIsOfferedOnlyWithReportsRead`; a aba lê os dois relatórios do período ao abrir e no "Aplicar"; o histórico só depois de escolher a UH;
  - `defaultPeriodIsTheLastThirtyDays` (até a data operacional);
  - `emptyAndInvertedPeriodsAreHandled` (Review Focus 1);
  - `ratesAreShownWithOneDecimalAndTheBar` (Review Focus 2: "12,5%", "—" e a fração da barra de 0 a 1);
  - `staleReportResponsesAreDiscarded` (Review Focus 3);
  - `historyPagesWithoutRepeating` (Review Focus 4); `historyShowsTheExecutorThroughAuthorNames` ("Sem executor" no nulo);
  - `numbersAreTheApis` (critério 1 da etapa: as linhas mostram exatamente as contagens e as taxas do fake, sem recálculo);
  - `roomsWithoutPermissionShowTheNotice`; `forbiddenShowsTheCatalogMessage`; erro com "Tentar de novo" por relatório;
  - `toString` sem dados.
- Telas (`ChecklistReportsScreenTest`): `checklists-tab-reports`, `reports-from`, `reports-to`, `reports-apply`, `error-from`, `error-to`, `compliance-row-<índice>`, `compliance-bar-<índice>`, `compliance-empty`, `failed-row-<índice>`, `failed-empty`, `history-room`, `history-room-<índice>`, `history-row-<índice>`, `history-more`, `history-empty`, `reports-message`; a aba "Execuções" (a lista da E03) continua sendo a primeira.
- Ciclo de vida: o estado nasce no `ChecklistsArea` com `remember(source, sessionId, permissions)` e fecha no `DisposableEffect`; o `AuthorNames` é o da área.
- Verificação: grupo do `app` (`--tests '*Checklist*' --tests '*Shell*' --tests '*AppRoot*'`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/checklists/` (`ChecklistReportsState.kt`, `ChecklistReportsScreen.kt`, novos; `ChecklistsSource.kt`; `ChecklistsScreen.kt` para as abas da área; `ChecklistText.kt` para os rótulos); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `app/src/test/.../checklists/`.

**Tamanho:** ~60 min; 7 arquivos de produção.

**Depende de:** Task 1 (`ChecklistReportsFacade`, `TemplateCompliance`, `FailedItem`, `LocationHistoryEntry`, `ReportPeriod`).

### Verificação ao vivo (testador de etapa)

O testador de etapa escreve a `LiveChecklistReportsCheck` (opt-in por `ZENY_LIVE_HOUSEKEEPING=1`, com `ZENY_LIVE_HOUSEKEEPER_*`; credenciais nunca impressas): (1) a Governanta conclui uma avulsa do modelo do seed com a UH como sujeito (`start(templateId, roomId)`), com `bed = NOT_OK` e a descrição do dano, e uma segunda com `bed = OK`; (2) pelos state holders reais, a conformidade do modelo, o item `bed` entre os mais reprovados e o histórico da UH mostram exatamente os números que a fachada lê direto da API no mesmo período (critério 1); (3) um período sem execuções (no futuro distante não é aceito: um período antigo, de um ano atrás) mostra os estados vazios (critério 2). Ele conclui o que abrir. O orquestrador roda e guarda o XML.

## Interfaces

Existentes, consumidas:

```kotlin
// core.facade (E03)
class ChecklistsFacade { suspend fun start(templateId: String): ChecklistExecutionVersion /* … */ }
class RoomsFacade { suspend fun statuses(): List<RoomStatusResponse> }
// app.checklists (E03)
interface ChecklistsSource : UserNamesSource { /* … */ }
class AuthorNames(source: UserNamesSource, permissions: Set<String>, user: SessionUser?)
```

Produzidas pela Task 1:

```kotlin
// core.facade
data class ReportPeriod(val from: BusinessDate?, val to: BusinessDate?)
data class TemplateCompliance(val templateId: String, val templateName: String, val executions: Long, val ok: Long, val notOk: Long, val notApplicable: Long, val evaluated: Long, val rate: BigDecimal?)
data class FailedItem(val templateId: String, val templateName: String, val itemKey: String, val itemLabel: String, val ok: Long, val notOk: Long, val notApplicable: Long, val evaluated: Long, val failureRate: BigDecimal)
data class LocationHistoryEntry(val executionId: String, val templateName: String, val status: ExecutionStatus, val executorId: String?, val referenceAt: String, val ok: Long, val notOk: Long, val notApplicable: Long, val evaluated: Long, val rate: BigDecimal?)
class ChecklistReportsFacade {
    suspend fun compliance(period: ReportPeriod): List<TemplateCompliance>
    suspend fun failedItems(period: ReportPeriod, limit: Int = 20): List<FailedItem>
    suspend fun locationHistory(roomId: String, period: ReportPeriod, cursor: String?, limit: Int = 50): Page<LocationHistoryEntry>
}
class ChecklistsFacade { suspend fun start(templateId: String, roomId: String? = null): ChecklistExecutionVersion }
// ZenyCore: val checklistReports: ChecklistReportsFacade
```

Produzidas pela Task 2:

```kotlin
// app.checklists
data class RoomChoice(val id: String, val number: String)
interface ChecklistsSource { suspend fun compliance(period: ReportPeriod): List<TemplateCompliance>; suspend fun failedItems(period: ReportPeriod): List<FailedItem>
    suspend fun locationHistory(roomId: String, period: ReportPeriod, cursor: String?): Page<LocationHistoryEntry>; suspend fun rooms(): List<RoomChoice> }
class ChecklistReportsState   // construtor no padrão da área (porta, escopo, permissões, AuthorNames)
```
