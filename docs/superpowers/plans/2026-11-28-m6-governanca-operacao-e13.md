# M6 E13 — Relatórios operacionais e arquivo do fechamento — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** o Gerente ganha a área "Relatórios", com o painel do dia, os relatórios de governança e de manutenção de um período e o arquivo do fechamento (o PDF do dia no visualizador do app); cada relatório, e as pendências do fechamento (E08), saem em CSV ou XLSX só por "Salvar como…".

**Architecture:** a fatia 1 cria no `core` a `ReportsFacade` (leituras em JSON, exportação em bytes pelas variantes `prepare*` do SDK e `ApiExecutor.executeBytes`, arquivo e PDF pelo `downloadSigned` que já existe), o `StaffFacade.employees()` para os nomes, e no `design` o componente comum `FileExport` ("Salvar como…" de bytes); ela já liga a exportação nas pendências do fechamento. A fatia 2 cria a área "Relatórios" no `app`, com a seção do painel do dia e a do arquivo. A fatia 3 acrescenta as seções de governança e de manutenção, com período, nomes resolvidos e rótulos em pt-BR.

**Tech Stack:** Kotlin, Compose Multiplatform, Ktor (cliente do SDK gerado pelo ogen), kotlinx.coroutines, Apache PDFBox (visualizador do ADR 0009), JUnit 5; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "E13 — Relatórios operacionais e arquivo do fechamento" (cópia em `etapa.md` do workspace), com "Contexto confirmado" → "Relatórios e arquivo" e "Restrições e invariantes"; design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §1, §2, §6.2 e §7; ADR 0009 (visualizador em memória e "Salvar como…"), ADR 0008 (o `core` é a única porta para o `sdk`), ADR 0013 (permissões efetivas). Contrato: `api/openapi.yaml`, tag `reporting` (linhas 10465– , `day-panel`, `housekeeping`, `maintenance`, `archive`, `end-of-day-pending` e as variantes `…/csv` e `…/xlsx`).

**Riscos:** autenticação ou autorização (o token de acesso só vai à origem do servidor configurado, também quando a URL de download aponta para outra; cada relatório só aparece com a permissão dele, e o `403` forçado é tratado); dado pessoal ou segredo (o PDF do dia é anexo sensível; nomes de colaboradores no relatório de governança; nada vai para o disco sem "Salvar como…", sem arquivo temporário, e bytes, URL assinada e token nunca em log, mensagem ou `toString`); concorrência (trocar os dias, o período ou a data com uma leitura em voo não deixa a resposta velha sobrescrever a nova; dois "Salvar como…" não se misturam); parsing de entrada externa não confiável (a URL de download vinda do servidor; o tipo de conteúdo e o corpo das exportações; os percentuais e valores decimais das respostas; o texto de data digitado no período).

## Fatos do código, conferidos em 2026-11-28

- H5 resolvida sem decisão de arquitetura: as 8 operações `…/csv` e `…/xlsx` saem como `HttpResponseTyped<Any>` (handoff da M0 E05), mas o `ReportingApi` gerado tem `prepareGetDayPanelCsv`/`Xlsx`, `prepareGetHousekeepingReportCsv`/`Xlsx`, `prepareGetMaintenanceReportCsv`/`Xlsx` e `prepareGetEndOfDayPendingCsv`/`Xlsx` (`sdk/build/generated/sources/ogen/.../client/ReportingApi.kt`), que devolvem `HttpStatement`; o `ApiExecutor.executeBytes(maxBytes) { … }` (`core/.../http/ApiExecutor.kt:73`) já lê os bytes como nos PDFs (`DocumentsFacade.registrationCard`, `DocumentsFacade.kt:54`). `BinaryResponse` traz `bytes`, `contentType` e `contentDisposition`.
- Download assinado: `downloadSigned(files, executor, id, maxBytes)` (`core/.../facade/SignedDownload.kt:25`) tira o `token` da URL `…/files/{id}/content?token=…` e pede o conteúdo ao **servidor configurado** (`files.prepareDownloadFileContent`), sem seguir a URL; URL sem token, de outro arquivo ou malformada é `IncompatibleResponse`. O `pdfOf` (tipo `application/pdf` + assinatura `%PDF-`) é privado em `DocumentsFacade.kt:94`; `PdfDocument(bytes, fileName)` é público.
- `EndOfDayFacade.pending()` (`EndOfDayFacade.kt:192`) lê as pendências; a aba "Pendências" fica em `app/.../endofday/EndOfDayScreen.kt` (`PENDING_READ`, linha 50; botão `eod-pending-refresh`, linha 190).
- "Salvar como…" existente: `SaveLocationChooser`, `FileDialogSaveChooser(parent, title)` e `saveDialogResult` em `design/.../pdf/PdfActions.kt:21-51`; `PdfActions.save` grava com `Files.write(target, bytes)`, sem temporário. O visualizador é `PdfViewer(title, document, actions, onClose)` (uso em `app/.../reception/RegistrationCardDialog.kt:60`).
- Menu: `enum class Area(id, label, permissions)` e `IMPLEMENTED_AREAS` em `app/.../shell/Areas.kt`; `visibleAreas` filtra por qualquer permissão da área. Rota das áreas em `app/.../AppRoot.kt`.
- Nomes para o relatório de governança: `HousekeepingTasksFacade.cleaningTypes(): List<CleaningType>` (`id`, `name`), `RoomsFacade.roomTypes(): List<RoomTypeResponse>`; o `StaffFacade` não lista colaboradores (só `scheduleOf`, `departments`, `shifts`), e o SDK tem `StaffApi.listEmployees` (paginado).
- Catálogo: `REPORT_PERIOD_INVALID` → "O período do relatório está inválido." já existe (`core/.../error/ErrorCatalog.kt:480`).
- Contrato: `days` de 1 a 30 (padrão 7); `from`/`to` obrigatórios, no máximo 366 dias, fim antes do início ou período maior → `400 REPORT_PERIOD_INVALID`; percentuais (`occupancy`, `rejectionRate`) são decimais em pontos (`"12.5"` = 12,5%), anuláveis; custos da manutenção são decimais em texto; `status` (`OPEN`, `IN_PROGRESS`, `ON_HOLD`, `DONE`, `CANCELLED`) e `category` (`ELECTRICAL`, `PLUMBING`, `AIR_CONDITIONING`, `FURNITURE`, `OTHER`) são enums extensíveis; `archive?date=` devolve `reports: [{kind, fileId, createdAt}]` (hoje só `DAY_REPORT`), lista vazia sem arquivo. O arquivo e o download exigem `reporting.archive.read`.
- Verificação ao vivo: modelo em `app/src/test/.../housekeeping/LiveHousekeepingTasksCheck.kt` (opt-in por variável de ambiente, `assumeTrue`, segredos de `<checkout principal>/.server/live-secrets.env`); as variáveis `ZENY_LIVE_*` são entradas do `test` em `app/build.gradle.kts:48-`.

## Global Constraints

- Regras transversais do design §6.2: nada de JSON ou `code` cru na tela; enum extensível tolerado (valor desconhecido vira rótulo neutro, nunca o código); permissões efetivas, com o servidor decidindo.
- Arquivos no disco: exportação em CSV ou XLSX e PDF do arquivo só vão para o disco por "Salvar como…", ação explícita do usuário, com o destino escolhido por ele, sem arquivo temporário (ADR 0009, item 2). Os bytes gravados são exatamente os que o servidor mandou (o CSV com o BOM).
- Depois de salvar, a tela mostra (texto exato, com a pasta escolhida): `Arquivo salvo em <pasta>. Ele fica fora do controle do app: guarde-o em local seguro.`
- O nome sugerido ao "Salvar como…" é composto pelo app, sem usar o `Content-Disposition`: `painel-do-dia-<AAAA-MM-DD>.<ext>` (data operacional do painel), `governanca-<de>-a-<até>.<ext>`, `manutencao-<de>-a-<até>.<ext>`, `pendencias-do-fechamento.<ext>`, `relatorio-do-dia-<AAAA-MM-DD>.pdf`.
- O token de acesso só vai à origem do servidor configurado; o download do arquivo usa só o `downloadSigned` existente, nunca segue a URL recebida.
- Segredos e dados pessoais: bytes, URL assinada, token e nomes de colaboradores nunca em log, mensagem de erro ou `toString` (design §6.2; LGPD).
- O `core` é a única porta para o `sdk` (ADR 0008): o `app` não importa `com.zeny.desktop.sdk`.
- Nenhuma dependência nova. UI e docs em pt-BR; código e identificadores em inglês.
- Verificação da tarefa: `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, um trio por módulo tocado e por módulo que usa o que mudou (`core` → `app`; `design` → `app`). Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera. "daemon disappeared": repita uma vez.
- O servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura. Nunca `git clean` no checkout principal.
- Arquivos de teste com commit `Soul: testador` (os `*AtaqueTest*`, `Live*Check` escritos pelo testador) só o testador altera; o desenvolvedor para com DONE_WITH_CONCERNS se precisar mexer num deles.

## Review Focus

1. **URL de download de outra origem:** `https://outra.exemplo/api/v1/files/<id>/content?token=t` não recebe nenhum pedido (nem `Authorization`); o conteúdo é pedido ao servidor configurado com o token. URL relativa (`/api/v1/files/<id>/content?token=t`) funciona igual. Teste na Task 1 (`archivedPdfNeverCallsAnotherOrigin`).
2. **Exportação que não é o que se pediu:** resposta `200` com `application/json` ou `text/html` no lugar de `text/csv`/XLSX, corpo vazio ou acima de 20 MB vira `IncompatibleResponse`, e nada é gravado. Teste na Task 1 (`exportWithWrongContentTypeIsIncompatible`).
3. **Bytes íntegros:** o CSV com BOM (`EF BB BF`) e um XLSX com os 256 valores de byte chegam ao arquivo salvo idênticos. Teste na Task 1 (`savedFileHasTheServerBytes`).
4. **Percentual e enum fora do esperado:** `occupancy`/`rejectionRate` nulos mostram "—"; `"999.9999"` mostra `999,9999%`; um `status`, `category` ou `kind` desconhecido mostra o rótulo neutro, nunca o código. Testes nas Tasks 2 e 3 (`nullOccupancyShowsDash`, `unknownStatusAndCategoryShowNeutralLabel`, `unknownArchiveKindShowsNeutralLabel`).
5. **Resposta velha:** trocar o período (ou os dias, ou a data do arquivo) enquanto uma leitura está em voo não deixa a resposta antiga sobrescrever a nova. Testes nas Tasks 2 e 3 (`staleDayPanelReadDoesNotWin`, `stalePeriodReadDoesNotWin`).

## Revisão de arquitetura

**Dispensada** (orquestrador, 2026-11-28). Conferido: a etapa não cria nem contraria ADR ou ARCHITECTURE (a leitura dos bytes de CSV e XLSX segue o caminho dos PDFs, `prepare*` + `executeBytes`, sem código à mão no `sdk` nem troca de gerador, então a H5 não aciona o ADR 0007; o "Salvar como…" e o visualizador em memória são os do ADR 0009; o menu segue o ADR 0013); não quebra contrato publicado (só consome operações do pin `c942a356df5f`; nenhum formato persistido muda); sem migração; sem mudança de fronteira de módulo ou serviço (fachada nova no `core`, componente no `design`, área no `app`, no padrão das áreas existentes); sem peça nova de runtime nem dependência. A `revisor-seguranca` confere a dispensa contra o diff na revisão final.

### Task 1: `ReportsFacade`, `FileExport` e a exportação das pendências do fechamento

**Objetivo:** o `core` lê os quatro relatórios, a lista do arquivo e o PDF do dia, e entrega as exportações em bytes; o `design` grava bytes só por "Salvar como…"; a aba "Pendências" do fechamento (E08) já salva em CSV e XLSX.

**Critérios de aceite:**
- `ReportsFacade` lê painel, governança, manutenção e arquivo com os números da resposta, sem arredondar os decimais; `403` e `400 REPORT_PERIOD_INVALID` sobem como `ApiError` com o `code` — `./gradlew :core:test --tests '*ReportsFacade*'` (testes `dayPanelMapsAllCounts`, `housekeepingAndMaintenanceKeepDecimals`, `archiveListsDayReport`, `periodInvalidKeepsCode`).
- Exportação: os 8 pedidos vão às operações `…/csv` e `…/xlsx` certas, com os parâmetros (`days`, `from`, `to`) e o `Accept` do formato; a resposta só é aceita com o tipo do formato (`text/csv`, com ou sem `charset`; `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`), corpo não vazio e até 20 MB, senão `IncompatibleResponse` — mesmo filtro (testes `exportCallsTheRightOperation`, `exportWithWrongContentTypeIsIncompatible`).
- O PDF do arquivo passa por `downloadSigned` e pela validação de PDF; URL de outra origem não recebe pedido nem `Authorization` — mesmo filtro (testes `archivedPdfNeverCallsAnotherOrigin`, `archivedPdfRejectsNonPdf`).
- `StaffFacade.employees()` lê todas as páginas de `listEmployees`, com o nome fora do `toString` — `./gradlew :core:test --tests '*StaffFacade*'`.
- `FileExport.save` grava exatamente os bytes no destino escolhido, não toca o disco quando cancelado, não cria nenhum outro arquivo na pasta (sem temporário) e devolve `Saved(folder)`; falha de escrita vira `Failed("Não foi possível salvar o arquivo.")` — `./gradlew :design:test --tests '*FileExport*'` (testes `savedFileHasTheServerBytes`, `cancelWritesNothing`, `noOtherFileInTheFolder`).
- Na aba "Pendências", "Salvar CSV" e "Salvar XLSX" (tags `eod-pending-save-csv`, `eod-pending-save-xlsx`) pedem a exportação, abrem o "Salvar como…" com `pendencias-do-fechamento.<ext>` e mostram a mensagem de "Arquivo salvo em …"; sem a ação, nada é pedido nem gravado; erro da exportação aparece em pt-BR — `./gradlew :app:test --tests '*EndOfDay*'`.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/` (`ReportsFacade.kt` novo, `StaffFacade.kt`, `DocumentsFacade.kt` para tornar a validação de PDF `internal` e reutilizável), `core/.../ZenyCore.kt` (`val reports`), `core/src/test/.../facade/`; `design/src/main/kotlin/com/zeny/desktop/design/export/FileExport.kt` (novo, reusa `SaveLocationChooser` e `saveDialogResult` de `design/.../pdf/PdfActions.kt`), `design/src/test/.../export/`; `app/src/main/kotlin/com/zeny/desktop/app/endofday/` (`EndOfDayScreen.kt`, `EndOfDaySource.kt`, `EndOfDayText.kt`, `EndOfDayPendingState.kt`), `app/src/test/.../endofday/`.

**Tamanho:** ~50 min; 9 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz):**

```kotlin
// core/.../facade/ReportsFacade.kt
class ReportsFacade internal constructor(reporting: ReportingApi, files: FilesApi, executor: ApiExecutor) {
    suspend fun dayPanel(days: Int): DayPanel                       // days em 1..30; fora: IllegalArgumentException antes da rede
    suspend fun housekeeping(from: BusinessDate, to: BusinessDate): HousekeepingReport
    suspend fun maintenance(from: BusinessDate, to: BusinessDate): MaintenanceReport
    suspend fun archive(date: BusinessDate): List<ArchivedReport>
    suspend fun archivedPdf(fileId: String): PdfDocument            // id não UUID: IllegalArgumentException antes da rede
    suspend fun export(request: ExportRequest, format: ExportFormat): ExportFile
}
enum class ExportFormat(val extension: String) { CSV("csv"), XLSX("xlsx") }
sealed interface ExportRequest {
    data class DayPanel(val days: Int) : ExportRequest
    data class Housekeeping(val from: BusinessDate, val to: BusinessDate) : ExportRequest
    data class Maintenance(val from: BusinessDate, val to: BusinessDate) : ExportRequest
    data object EndOfDayPending : ExportRequest
}
class ExportFile(val bytes: ByteArray, val format: ExportFormat)   // toString sem os bytes
data class DayPanel(val businessDate: BusinessDate, val days: List<DayPanelDay>, val rooms: DayPanelRooms)
data class DayPanelDay(val date: BusinessDate, val arrivals: Long, val departures: Long, val hosted: Long, val occupancyPercent: BigDecimal?)
data class DayPanelRooms(val active: Long, val occupied: Long, val vacant: Long, val clean: Long, val dirty: Long,
    val inspected: Long, val inspectionPending: Long, val outOfOrder: Long, val outOfService: Long)
data class HousekeepingReport(val from: BusinessDate, val to: BusinessDate, val attendants: List<AttendantLine>,
    val cleaningTypes: List<CleaningTypeLine>, val voluntary: VoluntaryInspections)
data class AttendantLine(val employeeId: String, val rooms: Long, val credits: Long)
data class CleaningTypeLine(val cleaningTypeId: String, val roomTypeId: String, val tasks: Long, val averageMinutes: Double?,
    val inspections: Long, val rejections: Long, val rejectionRatePercent: BigDecimal?)
data class VoluntaryInspections(val inspections: Long, val rejections: Long, val rejectionRatePercent: BigDecimal?)
data class MaintenanceReport(val from: BusinessDate, val to: BusinessDate, val byStatus: List<StatusCount>,
    val byCategory: List<CategoryCount>, val completed: CompletedOrders)
data class StatusCount(val status: String, val orders: Long)
data class CategoryCount(val category: String, val orders: Long)
data class CompletedOrders(val orders: Long, val averageHours: Double?, val laborCost: BigDecimal, val partsCost: BigDecimal,
    val thirdPartyCost: BigDecimal, val totalCost: BigDecimal)
data class ArchivedReport(val kind: String, val fileId: String, val createdAt: Instant)
// ZenyCore: val reports: ReportsFacade
// StaffFacade: suspend fun employees(): List<Employee>; data class Employee(val id: String, val name: String) // toString sem o nome

// design/.../export/FileExport.kt
class FileExport(chooser: SaveLocationChooser, uiDispatcher: CoroutineDispatcher, ioDispatcher: CoroutineDispatcher) {
    suspend fun save(bytes: ByteArray, suggestedName: String): ExportSaveResult
}
sealed interface ExportSaveResult {
    data class Saved(val folder: String) : ExportSaveResult
    data object Cancelled : ExportSaveResult
    data class Failed(val message: String) : ExportSaveResult
}
```

Valores fora do contrato (data, instante, decimal fora do padrão) são `IncompatibleResponse`, sem o valor na mensagem, como nas outras fachadas.

### Task 2: área "Relatórios" com o painel do dia e o arquivo do fechamento

**Objetivo:** o menu ganha "Relatórios", com as seções que a permissão do usuário abre; o painel do dia mostra as UHs de hoje e os próximos dias, e o arquivo lista os PDFs da data e abre o do dia no visualizador.

**Critérios de aceite:**
- `Area.REPORTS("relatorios", "Relatórios", setOf("reporting.dashboard.read", "reporting.housekeeping.read", "reporting.maintenance.read", "reporting.archive.read"))`, entre `END_OF_DAY` e `MANAGEMENT`, em `IMPLEMENTED_AREAS`; sem nenhuma dessas, a área não aparece (permissões da Camareira do seed: não aparece); dentro dela, cada seção só aparece com a sua permissão ("Painel do dia" → `dashboard`, "Arquivo do fechamento" → `archive`; as de governança e manutenção vêm na Task 3) — `./gradlew :app:test --tests '*Areas*' --tests '*Reports*'` (testes `reportsAreaNeedsAReportingPermission`, `sectionsFollowPermissions`).
- Painel do dia: seletor de dias de 1 a 30 (padrão 7); a grade das UHs de hoje (ativas, ocupadas, vagas, limpas, sujas, inspecionadas, aguardando inspeção, OOO, OOS) e, por dia, chegadas, saídas, hospedados e ocupação (`12,5%`; nula → `—`); estado de carga, de erro em pt-BR (`403` → mensagem de sem permissão do catálogo) e "Salvar CSV"/"Salvar XLSX" com `painel-do-dia-<data>.<ext>` — mesmo filtro (testes `dayPanelShowsTheApiNumbers`, `nullOccupancyShowsDash`, `staleDayPanelReadDoesNotWin`, `dayPanelForbiddenShowsMessage`, `dayPanelExportSavesOnlyOnAction`).
- Arquivo do fechamento: campo de data (padrão: a data operacional anterior à de hoje do topo), lista com tipo (`DAY_REPORT` → "Relatório do dia"; desconhecido → "Outro documento") e criação na hora local; data sem arquivo → "Nenhum documento arquivado nesta data." ; "Abrir" baixa por `archivedPdf` e mostra no `PdfViewer` com `relatorio-do-dia-<data>.pdf` como nome sugerido; data digitada inválida → mensagem local, sem pedido — mesmo filtro (testes `archiveShowsDayReport`, `archiveEmptyDate`, `unknownArchiveKindShowsNeutralLabel`, `openArchiveShowsViewer`, `staleArchiveReadDoesNotWin`).
- Verificação ao vivo `LiveReportsCheck` (opt-in `ZENY_LIVE_REPORTS=1`, declarada como entrada do `test` em `app/build.gradle.kts`, segredos de `.server/live-secrets.env`): como Gerente, o painel do dia pelo estado do app tem os mesmos números da `ReportsFacade` direta; uma data sem fechamento lista vazio pelo estado do arquivo. Um segundo teste, com opt-in próprio `ZENY_LIVE_REPORTS_CLOSE=1` (também entrada do `test`), dispara como `ZENY_LIVE_ADMIN_*` o fechamento manual da data operacional pela `EndOfDayFacade` existente (com `Idempotency-Key` nova, aprovação pelo `ZENY_LIVE_APPROVER_*` se pedida), espera `COMPLETED` e confere que o arquivo da data fechada lista `DAY_REPORT` e que "Abrir" mostra o PDF (`%PDF-`). O `zeny-front` atual não tem nenhuma execução de fechamento (sonda de 2026-11-28). Os dois rodam pelo orquestrador; o segundo fecha a data do ambiente.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/shell/Areas.kt`, `app/.../AppRoot.kt` (rota da área), `app/src/main/kotlin/com/zeny/desktop/app/reports/` (novos: `ReportsArea.kt`, `ReportsSource.kt`, `ReportsText.kt`, `DayPanelState.kt`, `DayPanelScreen.kt`, `ArchiveState.kt`, `ArchiveScreen.kt`), `app/build.gradle.kts` (só a entrada `ZENY_LIVE_REPORTS`), `app/src/test/.../reports/`, `app/src/test/.../shell/`.

**Tamanho:** ~55 min; 10 arquivos de produção.

**Depende de:** Task 1 (`ReportsFacade`, `ExportRequest.DayPanel`, `FileExport`, `ExportSaveResult`).

**Interfaces (produz):** `interface ReportsSource` em `app/.../reports/ReportsSource.kt` (a porta da área sobre `ZenyCore.reports`, `ZenyCore.staff`, `ZenyCore.housekeepingTasks`/`rooms` para os nomes), que a Task 3 estende; `enum class ReportSection(val label: String, val permission: String, val tag: String)` em `ReportsArea.kt`, com `DAY_PANEL` e `ARCHIVE`, onde a Task 3 acrescenta `HOUSEKEEPING` e `MAINTENANCE`; `ReportsText` com os textos da área.

### Task 3: relatórios de governança e de manutenção de um período

**Objetivo:** o Gerente escolhe um período e vê o relatório de governança (por camareira, por tipo de limpeza e tipo de UH, inspeções voluntárias) e o de manutenção (por status, por categoria, concluídas com custos), e salva os dois em CSV ou XLSX.

**Critérios de aceite:**
- Período com "De" e "Até" (padrão: do primeiro dia do mês da data operacional até ela); data digitada inválida → mensagem local, sem pedido; fim antes do início ou período acima de 366 dias vai ao servidor e mostra `O período do relatório está inválido.` — `./gradlew :app:test --tests '*Reports*'` (testes `periodDefaultsToMonthToDate`, `periodInvalidShowsCatalogMessage`, `typedDateInvalidSendsNothing`, `stalePeriodReadDoesNotWin`).
- Governança: camareira pelo nome (`StaffFacade.employees()`), tipo de limpeza e tipo de UH pelo nome; id sem nome, ou leitura dos nomes recusada, mostra "Não identificado", nunca o UUID; tempo médio em minutos e taxa de reprovação em `%` (nula → `—`); período sem dados (listas vazias e zeros) mostra "Nenhum dado no período." — mesmo filtro (testes `housekeepingShowsNames`, `missingNameShowsNotIdentified`, `emptyPeriodShowsEmptyState`).
- Manutenção: rótulos de status (`OPEN` "Aberta", `IN_PROGRESS` "Em andamento", `ON_HOLD` "Em espera", `DONE` "Concluída", `CANCELLED` "Cancelada"; outro → "Outro status") e de categoria (`ELECTRICAL` "Elétrica", `PLUMBING` "Hidráulica", `AIR_CONDITIONING` "Ar-condicionado", `FURNITURE` "Mobiliário", `OTHER` "Outros"; outro → "Outra categoria"); concluídas com quantidade, tempo médio em horas (nulo → `—`) e os custos em R$ (mão de obra, peças, terceiros, total) sem arredondar além dos centavos do formatador existente; vazio → "Nenhum dado no período." — mesmo filtro (testes `maintenanceShowsLabelsAndCosts`, `unknownStatusAndCategoryShowNeutralLabel`).
- Seções `HOUSEKEEPING` ("Governança", `reporting.housekeeping.read`) e `MAINTENANCE` ("Manutenção", `reporting.maintenance.read`) só com a permissão; "Salvar CSV"/"Salvar XLSX" com `governanca-<de>-a-<até>.<ext>` e `manutencao-<de>-a-<até>.<ext>`, só pela ação — mesmo filtro (testes `periodSectionsFollowPermissions`, `periodExportSavesOnlyOnAction`).
- `LiveReportsCheck` ganha: governança e manutenção de um período do seed pelo estado do app iguais à `ReportsFacade` direta, e `to` antes de `from` mostra a mensagem do `REPORT_PERIOD_INVALID`.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/reports/` (novos: `PeriodInput.kt`, `HousekeepingReportState.kt`, `HousekeepingReportScreen.kt`, `MaintenanceReportState.kt`, `MaintenanceReportScreen.kt`; alterados: `ReportsArea.kt`, `ReportsSource.kt`, `ReportsText.kt`), `app/src/test/.../reports/`.

**Tamanho:** ~50 min; 8 arquivos de produção.

**Depende de:** Task 1 (`ReportsFacade.housekeeping`/`maintenance`, `ExportRequest.Housekeeping`/`Maintenance`, `StaffFacade.employees`) e Task 2 (`ReportsSource`, `ReportSection`, `ReportsText`, `LiveReportsCheck`).
