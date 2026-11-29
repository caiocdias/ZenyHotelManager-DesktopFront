package com.zeny.desktop.app.reports

import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.app.reception.PdfKind
import com.zeny.desktop.app.reception.RegistrationCardState
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.pdf.PdfActions
import com.zeny.desktop.design.pdf.PdfDocumentState
import com.zeny.desktop.design.pdf.PrintOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val LOAD_MILLIS = 30_000L
private const val RUN_MILLIS = 240_000L
private const val POLL_MILLIS = 100L
private const val FUTURE_DAYS = 30L
private const val LIVE_REASON = "Fechamento do dia autorizado na verificação ao vivo dos relatórios"

/**
 * Verificação ao vivo dos relatórios (M6 E13), com a sessão real de `ZENY_LIVE_ADMIN_*` (que tem as leituras de
 * relatório) sobre o `CoreConnection` e os estados reais numa thread só, como na UI:
 *
 * 1. [dayPanelStateMatchesTheDirectFacade] (opt-in `ZENY_LIVE_REPORTS=1`): o painel do dia pelo estado do app tem os
 *    mesmos números da `ReportsFacade` direta, e uma data sem fechamento (30 dias à frente) lista vazio pelo estado do
 *    arquivo;
 * 2. [closingTheDayArchivesTheDayReport] (opt-in próprio `ZENY_LIVE_REPORTS_CLOSE=1`): **fecha a data operacional do
 *    ambiente**. Dispara o fechamento manual pela `EndOfDayFacade` (chave nova, aprovação pelo `ZENY_LIVE_APPROVER_*`
 *    se pedida), espera `COMPLETED`, confere que o arquivo da data fechada lista `DAY_REPORT` e que "Abrir" mostra o
 *    PDF (`%PDF-`).
 *
 * Credenciais só do ambiente, nunca impressas. Comando, só num subshell:
 * `(set -a; . <arquivo 600>; set +a; ZENY_LIVE_REPORTS=1 ./gradlew :app:test --tests '*LiveReportsCheck' --rerun)`
 */
@Suppress("InjectDispatcher") // o "Salvar como…" do teste roda no Unconfined, sem relógio virtual
class LiveReportsCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @Test
    fun dayPanelStateMatchesTheDirectFacade() {
        assumeTrue(System.getenv("ZENY_LIVE_REPORTS") == "1", "sem ZENY_LIVE_REPORTS=1: verificação real pulada")
        withAdmin { core, connection ->
            val source = assertNotNull(connection.reportsSource())
            withUi { ui, scope ->
                val panel = runBlocking(ui) { DayPanelState(source, scope) }
                val archive = runBlocking(ui) { archiveState(source, scope, null) }
                try {
                    awaitOn(ui) { panel.view != null || panel.error != null }
                    assertNull(runBlocking(ui) { panel.error }, "o painel falhou")
                    val shown = assertNotNull(runBlocking(ui) { panel.view })
                    val direct = runBlocking { core.reports.dayPanel(DEFAULT_DAYS) }
                    assertEquals(direct.businessDate, shown.businessDate)
                    assertEquals(direct.rooms, shown.rooms)
                    assertEquals(direct.days.map(ReportsText::dayLine), shown.lines)

                    val future = BusinessDate(direct.businessDate.value.plusDays(FUTURE_DAYS))
                    runBlocking(ui) {
                        archive.onDateText(ReportsText.date(future))
                        archive.search()
                    }
                    awaitOn(ui) { !archive.loading && (archive.lines != null || archive.error != null) }
                    assertNull(runBlocking(ui) { archive.error }, "o arquivo falhou")
                    assertTrue(runBlocking(ui) { archive.lines }.orEmpty().isEmpty(), "há arquivo em ${future.toApi()}")
                    println("LiveReportsCheck: painel de ${direct.businessDate.toApi()} igual à fachada; arquivo vazio")
                } finally {
                    runBlocking(ui) {
                        panel.close()
                        archive.close()
                    }
                }
            }
        }
    }

    @Test
    fun periodReportStatesMatchTheDirectFacade() {
        assumeTrue(System.getenv("ZENY_LIVE_REPORTS") == "1", "sem ZENY_LIVE_REPORTS=1: verificação real pulada")
        withAdmin { core, connection ->
            val source = assertNotNull(connection.reportsSource())
            val today = runBlocking { core.hotel.businessDate() }
            val start = BusinessDate(today.value.withDayOfMonth(1))
            withUi { ui, scope ->
                val housekeeping = runBlocking(ui) { housekeepingReportState(source, scope, today) }
                val maintenance = runBlocking(ui) { maintenanceReportState(source, scope, today) }
                try {
                    awaitOn(ui) { housekeeping.view != null || housekeeping.error != null }
                    awaitOn(ui) { maintenance.view != null || maintenance.error != null }
                    assertNull(runBlocking(ui) { housekeeping.error }, "a governança falhou")
                    assertNull(runBlocking(ui) { maintenance.error }, "a manutenção falhou")
                    val directHousekeeping = runBlocking { core.reports.housekeeping(start, today) }
                    val directMaintenance = runBlocking { core.reports.maintenance(start, today) }
                    val names = runBlocking { source.employeeNames() }
                    val shownHousekeeping = assertNotNull(runBlocking(ui) { housekeeping.view })
                    assertEquals(
                        housekeepingView(
                            directHousekeeping,
                            names,
                            runBlocking { source.cleaningTypeNames() },
                            runBlocking { source.roomTypeNames() },
                        ),
                        shownHousekeeping,
                    )
                    assertEquals(maintenanceView(directMaintenance), runBlocking(ui) { maintenance.view })

                    runBlocking(ui) {
                        housekeeping.from = ReportsText.date(today)
                        housekeeping.to = ReportsText.date(BusinessDate(today.value.minusDays(1)))
                        housekeeping.apply()
                    }
                    awaitOn(ui) { housekeeping.error != null }
                    assertEquals(
                        ApiError.Problem(400, "REPORT_PERIOD_INVALID", null, emptyList()).userMessage,
                        runBlocking(ui) { housekeeping.error },
                    )
                    println("LiveReportsCheck: governança e manutenção de ${start.toApi()} a ${today.toApi()} iguais")
                } finally {
                    runBlocking(ui) {
                        housekeeping.close()
                        maintenance.close()
                    }
                }
            }
        }
    }

    @Test
    fun closingTheDayArchivesTheDayReport() {
        assumeTrue(
            System.getenv("ZENY_LIVE_REPORTS_CLOSE") == "1",
            "sem ZENY_LIVE_REPORTS_CLOSE=1: o fechamento do dia do ambiente fica pulado",
        )
        val approverLogin = env("ZENY_LIVE_APPROVER_LOGIN")
        val approverPin = env("ZENY_LIVE_APPROVER_PIN")
        withAdmin { core, connection ->
            val source = assertNotNull(connection.reportsSource())
            val date = runBlocking { core.hotel.businessDate() }
            withUi { ui, scope ->
                val coordinator = ApprovalCoordinator(connection::grant, emptyFlow(), scope)
                val archive = runBlocking(ui) { archiveState(source, scope, date) }
                try {
                    val started = closeTheDay(ui, scope, coordinator, core, date, approverLogin, approverPin)
                    val done = awaitCompleted(core, started)
                    assertEquals("COMPLETED", done)
                    runBlocking(ui) { archive.onDateText(ReportsText.date(date)) }
                    runBlocking(ui) { archive.search() }
                    awaitOn(ui) { !archive.loading && (archive.lines != null || archive.error != null) }
                    assertNull(runBlocking(ui) { archive.error }, "o arquivo falhou")
                    val line = runBlocking(ui) { archive.lines }.orEmpty().firstOrNull { it.kind == "Relatório do dia" }
                    assertNotNull(line, "o arquivo de ${date.toApi()} não lista o DAY_REPORT")
                    runBlocking(ui) { archive.open(line.fileId) }
                    awaitOn(ui) { archive.viewer?.viewer != null || archive.viewer?.error != null }
                    assertNotNull(runBlocking(ui) { archive.viewer?.viewer }, "o PDF não abriu no visualizador")
                    val pdf = runBlocking { source.archivedPdf(line.fileId) }
                    assertEquals("%PDF-", String(pdf.bytes.copyOf(5), Charsets.US_ASCII))
                    println("LiveReportsCheck: ${date.toApi()} fechado; DAY_REPORT aberto como PDF")
                } finally {
                    runBlocking(ui) {
                        archive.close()
                        coordinator.close()
                    }
                }
            }
        }
    }

    /** Dispara o fechamento com a chave nova e, se pedida, a aprovação do aprovador; devolve o id da execução. */
    @Suppress("LongParameterList") // o que o fechamento usa: a UI, a aprovação, o núcleo, a data e o aprovador
    private fun closeTheDay(
        ui: CoroutineDispatcher,
        scope: CoroutineScope,
        coordinator: ApprovalCoordinator,
        core: ZenyCore,
        date: BusinessDate,
        approverLogin: String,
        approverPin: String,
    ): String {
        val result = CompletableDeferred<String>()
        scope.launch(ui) {
            val response = coordinator.run(core.endOfDay.start(date, Intent()))
            result.complete(assertNotNull(response, "o fechamento não foi aprovado").value.id)
        }
        awaitOn(ui) { coordinator.pending != null || result.isCompleted }
        if (!result.isCompleted) {
            runBlocking(ui) {
                coordinator.login = approverLogin
                coordinator.pin = approverPin
                coordinator.reason = LIVE_REASON
                coordinator.confirm()
            }
        }
        return runBlocking { withTimeout(RUN_MILLIS) { result.await() } }
    }

    private fun awaitCompleted(
        core: ZenyCore,
        runId: String,
    ): String =
        runBlocking {
            withTimeout(RUN_MILLIS) {
                var status = core.endOfDay.run(runId).status
                while (status == "RUNNING" || status == "PENDING") {
                    delay(POLL_MILLIS * 10)
                    status = core.endOfDay.run(runId).status
                }
                status
            }
        }

    private fun archiveState(
        source: ReportsSource,
        scope: CoroutineScope,
        initial: BusinessDate?,
    ): ArchiveState =
        ArchiveState(source, scope, initial) { id, code ->
            RegistrationCardState(
                source = archiveCards(source),
                scope = scope,
                reservationId = id,
                reservationCode = code,
                newDocument = { bytes, documentScope -> PdfDocumentState(bytes, documentScope) },
                newActions = { bytes, name ->
                    PdfActions(
                        bytes,
                        name,
                        { null },
                        { PrintOutcome.CANCELLED },
                        Dispatchers.Unconfined,
                        Dispatchers.Unconfined,
                    )
                },
                kind = PdfKind.DAY_REPORT,
            )
        }

    /** Entra como `ZENY_LIVE_ADMIN_*`; a sessão tem de seguir ativa no fim. */
    private fun withAdmin(block: (ZenyCore, CoreConnection) -> Unit) {
        val core = ZenyCore(url, MemorySettings())
        val connection = CoreConnection(core)
        runBlocking { connection.login(env("ZENY_LIVE_ADMIN_LOGIN"), env("ZENY_LIVE_ADMIN_PASSWORD")) }
        if (connection.state.value !is SessionState.Active) fail("o login do administrador foi recusado")
        try {
            block(core, connection)
            assertIs<SessionState.Active>(connection.state.value, "a sessão do administrador caiu")
        } finally {
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    private fun withUi(block: (CoroutineDispatcher, CoroutineScope) -> Unit) =
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { ui ->
            val scope = CoroutineScope(SupervisorJob() + ui)
            try {
                block(ui, scope)
            } finally {
                scope.cancel()
            }
        }

    private fun awaitOn(
        ui: CoroutineDispatcher,
        condition: () -> Boolean,
    ) = runBlocking {
        withTimeout(LOAD_MILLIS) { while (!withContext(ui) { condition() }) delay(POLL_MILLIS) }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
