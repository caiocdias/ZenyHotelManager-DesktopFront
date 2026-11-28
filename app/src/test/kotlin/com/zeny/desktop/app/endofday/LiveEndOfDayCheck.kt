package com.zeny.desktop.app.endofday

import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.app.cashier.CashierState
import com.zeny.desktop.app.reception.ReceptionSource
import com.zeny.desktop.app.reception.ReservationDetailState
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.app.shell.ShellState
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.DayList
import com.zeny.desktop.core.facade.EndOfDayRun
import com.zeny.desktop.core.facade.PaymentMethod
import com.zeny.desktop.core.facade.RunIssue
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val LIVE_LOAD_MILLIS = 30_000L
private const val LIVE_RUN_MILLIS = 240_000L
private const val LIVE_POLL_MILLIS = 50L
private const val LIVE_OPENING_FLOAT = "100,00"
private const val LIVE_PAGE = 200
private const val LIVE_STEPS = 11
private const val LIVE_TAG = "LiveEndOfDayCheck"
private const val LIVE_REASON = "Fechamento do dia autorizado pelo Gerente na verificação ao vivo"
private val LIVE_TOP_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/**
 * Verificação ao vivo do fechamento do dia (M6 E08). **FECHA A DATA OPERACIONAL DO AMBIENTE** (lança as diárias,
 * marca os não comparecimentos e avança a data, sem volta): só roda uma vez por `zeny-front` recriado e semeado, e o
 * ambiente precisa ser recriado e semeado de novo depois (regra 5 de `docs/roadmaps/README.md`).
 *
 * Com sessões reais sobre o `CoreConnection` e os estados reais numa thread só, como na UI, numa ordem fixa:
 *
 * 1. a Recepcionista abre um turno de caixa pelo `CashierState` e o deixa aberto; as pendências antes de fechar
 *    (`EndOfDayPendingState`) mostram esse turno, com "Ir para o caixa", e "Pix a alocar" vazia (critérios 1 e 2);
 * 2. a Recepcionista (sem `endofday.runs.execute`) dispara "Fechar o dia" pelo `EndOfDayRunsState`; o
 *    `APPROVAL_REQUIRED` abre o `ApprovalCoordinator`, o Gerente aprova pelo PIN, e sai um `POST` sem token e um só
 *    com ele, com a mesma `Intent`; o servidor tem uma execução só da data (critério 4, pela D2);
 * 3. a execução termina `COMPLETED`, com as 11 etapas na ordem do servidor, cada uma com o resultado, e a data do topo
 *    (`ShellState`) avança sem `reload` (critério 3);
 * 4. as pendências da execução trazem a `CASHIER_SHIFT_OPEN` da etapa `end-of-day-pending` e a `PENDING_DEPARTURE` do
 *    seed, cada uma com o texto do servidor e nada além (critérios 2 e 6);
 * 5. uma chegada confirmada do seed sem check-in aparece no detalhe como "Não compareceu", com a linha de no-show no
 *    histórico, ou como pendência `NO_SHOW_FAILED` da execução (critério 7);
 *
 * e, por fim, fecha o turno que abriu, também na falha; se não conseguir, avisa na saída qual turno ficou aberto.
 *
 * Pulada sem o opt-in `ZENY_LIVE_END_OF_DAY=1`; com ele, a falta de credencial **falha**. A Recepcionista vem de
 * `ZENY_LIVE_RECEPTIONIST_LOGIN` (com `ZENY_LIVE_RECEPTIONIST_NEW_PASSWORD` ou `ZENY_LIVE_RECEPTIONIST_PASSWORD`), se
 * definido, ou de `ZENY_LIVE_VIEWER_LOGIN` e `ZENY_LIVE_VIEWER_PASSWORD` (a `recepcao` do seed); o Gerente aprova com
 * `ZENY_LIVE_APPROVER_LOGIN` e `ZENY_LIVE_APPROVER_PIN`. Credenciais só do ambiente, nunca impressas; na saída, só
 * datas, contagens, números de turno, nomes de etapa e tipos de pendência (nunca o texto da pendência nem códigos de
 * reserva). Comando, só num subshell e uma vez por ambiente recriado:
 * `(set -a; . <arquivo 600>; set +a; ZENY_LIVE_END_OF_DAY=1 ./gradlew :app:test --tests '*LiveEndOfDayCheck*'
 * --rerun --max-workers=2)`
 */
class LiveEndOfDayCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    /** A porta real do fechamento, anotando cada `POST` do disparo: se levou token e com que `Intent`. */
    private class CountingEndOfDay(
        private val real: EndOfDaySource,
    ) : EndOfDaySource by real {
        val starts = CopyOnWriteArrayList<Pair<Boolean, Intent>>()

        override fun start(
            date: BusinessDate,
            intent: Intent,
        ): ApprovableAction<EndOfDayRun> {
            val action = real.start(date, intent)
            return ApprovableAction { token ->
                starts += (token != null) to intent
                action.run(token)
            }
        }
    }

    /** O que a verificação abriu na sessão da Recepcionista e precisa devolver no fim. */
    private class Opened {
        var shiftId: String? = null
        var shiftNumber: String? = null
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(
            System.getenv("ZENY_LIVE_END_OF_DAY") == "1",
            "sem ZENY_LIVE_END_OF_DAY=1: verificação pulada (ela FECHA a data operacional do ambiente)",
        )
    }

    @Test
    fun closesTheEnvironmentBusinessDateWithApprovalStepsAndIssues() {
        val approverLogin = env("ZENY_LIVE_APPROVER_LOGIN")
        val approverPin = env("ZENY_LIVE_APPROVER_PIN")
        println("$LIVE_TAG: ATENÇÃO: esta verificação FECHA a data operacional do ambiente; recrie-o depois")
        withDesk { desk ->
            val me = runBlocking { desk.me() }
            assertTrue(
                "endofday.runs.execute" !in me.permissions,
                "a Recepcionista tem endofday.runs.execute: o critério 4 (aprovação) não fica provado",
            )
            val user = SessionUser(me.userId, me.name)
            val endOfDay = CountingEndOfDay(assertNotNull(desk.endOfDaySource(), "a conexão não tem o fechamento"))
            val cashier = assertNotNull(desk.cashierSource(), "a conexão não tem o caixa")
            val reception = assertNotNull(desk.receptionSource(), "a conexão não tem a recepção")
            val opened = Opened()
            withUi { ui, scope ->
                val shift = runBlocking(ui) { CashierState(cashier, scope, me.permissions) {} }
                try {
                    val day = runBlocking { endOfDay.businessDay() }
                    println("$LIVE_TAG: data operacional antes do fechamento: ${day.date.toApi()}")
                    val arrivals = confirmedArrivals(reception, day.date)
                    openShift(ui, shift, opened)
                    pendingShowsTheShiftAndNoPix(ui, scope, endOfDay, me.permissions, user, opened)
                    val shell = runBlocking(ui) { ShellState(desk, devMode = false, scope) }
                    awaitOn(ui, LIVE_LOAD_MILLIS) { !shell.loading && shell.businessDate.isNotEmpty() }
                    assertEquals(day.date.value.format(LIVE_TOP_DATE), runBlocking(ui) { shell.businessDate })
                    val coordinator = ApprovalCoordinator(desk::grant, emptyFlow(), scope)
                    val runs = runBlocking(ui) { EndOfDayRunsState(endOfDay, scope, me.permissions, coordinator) }
                    try {
                        val run =
                            closeWithApproval(ui, runs, coordinator, endOfDay, day.date, approverLogin, approverPin)
                        completedWithElevenSteps(ui, runs, endOfDay, run.id)
                        topDateAdvanced(ui, shell, endOfDay, day.date)
                        val issues = allIssues(endOfDay, run.id)
                        issuesShowTheServerText(ui, runs, endOfDay, issues, opened)
                        noShowOrIssue(ui, scope, reception, arrivals, issues)
                    } finally {
                        runBlocking(ui) {
                            runs.close()
                            shell.close()
                            coordinator.close()
                        }
                    }
                } finally {
                    closeOpenedShift(ui, shift, opened)
                    runBlocking(ui) { shift.close() }
                }
            }
        }
    }

    /** As chegadas `CONFIRMED` da data (o material do critério 7), lidas antes do fechamento. */
    private fun confirmedArrivals(
        reception: ReceptionSource,
        date: BusinessDate,
    ): List<String> =
        runBlocking {
            val ids = mutableListOf<String>()
            var cursor: String? = null
            do {
                val page = reception.dayPage(DayList.ARRIVALS, date, cursor, LIVE_PAGE)
                ids += page.items.filter { it.status == "CONFIRMED" }.map { it.id.toString() }
                cursor = page.nextCursor
            } while (cursor != null)
            println("$LIVE_TAG: ${ids.size} chegada(s) confirmada(s) sem check-in na data")
            ids
        }

    /** Passo 1: abre o turno da Recepcionista (falha, sem tocá-lo, se ela já tiver um) e o deixa aberto. */
    private fun openShift(
        ui: CoroutineDispatcher,
        shift: CashierState,
        opened: Opened,
    ) {
        runBlocking(ui) { shift.start() }
        awaitOn(ui, LIVE_LOAD_MILLIS) { !shift.loading && (shift.shift != null || shift.showsOpenForm) }
        runBlocking(ui) { shift.shift }?.let {
            fail("a Recepcionista já tem o turno ${it.number} aberto: feche-o pela tela e recrie o ambiente")
        }
        val point = runBlocking(ui) { shift.cashPoints.firstOrNull() } ?: fail("sem ponto de caixa ativo")
        runBlocking(ui) {
            shift.cashPointId = point.id
            shift.openingFloat = LIVE_OPENING_FLOAT
            shift.open()
        }
        awaitOn(ui, LIVE_LOAD_MILLIS) { !shift.busy && (shift.shift != null || shift.message != null) }
        val view = assertNotNull(runBlocking(ui) { shift.shift }, "abrir o turno falhou: ${shift.message}")
        opened.shiftId = view.id
        opened.shiftNumber = view.number
        println("$LIVE_TAG: passo 1: turno ${view.number} aberto pela Recepcionista e deixado aberto")
    }

    /** Passo 1: o turno aberto aparece nas pendências antes de fechar, com "Ir para o caixa"; "Pix a alocar" vazia. */
    @Suppress("LongParameterList") // a thread da UI, o escopo, a porta, as permissões, o usuário e o turno
    private fun pendingShowsTheShiftAndNoPix(
        ui: CoroutineDispatcher,
        scope: CoroutineScope,
        source: EndOfDaySource,
        permissions: Set<String>,
        user: SessionUser,
        opened: Opened,
    ) {
        val pending = runBlocking(ui) { EndOfDayPendingState(source, scope, permissions, user) }
        try {
            awaitOn(ui, LIVE_LOAD_MILLIS) { !pending.loading && (pending.view != null || pending.error != null) }
            assertNull(runBlocking(ui) { pending.error }, "as pendências antes de fechar falharam")
            val view = assertNotNull(runBlocking(ui) { pending.view })
            val line =
                assertNotNull(view.shifts.firstOrNull { it.shiftId == opened.shiftId }, "o turno aberto não aparece")
            assertTrue(line.text.contains(checkNotNull(opened.shiftNumber)), "o turno aparece sem o número")
            assertTrue(line.canGoToCashier, "o turno da própria Recepcionista aparece sem \"Ir para o caixa\"")
            assertTrue(view.pix.isEmpty(), "\"Pix a alocar\" não está vazia no zeny-front (${view.pix.size})")
            println(
                "$LIVE_TAG: passo 1: pendências antes de fechar: ${view.folios.size} conta(s), " +
                    "${view.shifts.size} turno(s), ${view.fnrh.size} envio(s) à FNRH, ${view.pix.size} Pix a alocar",
            )
        } finally {
            runBlocking(ui) { pending.close() }
        }
    }

    /** Passo 2: "Fechar o dia" com a aprovação do Gerente; um `POST` sem token e um com ele; uma execução da data. */
    @Suppress("LongParameterList") // a thread da UI, os dois estados, a porta, a data e o aprovador
    private fun closeWithApproval(
        ui: CoroutineDispatcher,
        runs: EndOfDayRunsState,
        coordinator: ApprovalCoordinator,
        source: CountingEndOfDay,
        date: BusinessDate,
        approverLogin: String,
        approverPin: String,
    ): EndOfDayRun {
        awaitOn(ui, LIVE_LOAD_MILLIS) { runs.runs != null || runs.error != null }
        assertNull(runBlocking(ui) { runs.error }, "a lista das execuções falhou")
        assertTrue(runBlocking { runsOf(source, date) }.isEmpty(), "já há execução da data: recrie o ambiente")
        runBlocking(ui) { runs.askStart() }
        awaitOn(ui, LIVE_LOAD_MILLIS) { runs.confirmation != null || runs.writeMessage != null }
        val confirmation = assertNotNull(runBlocking(ui) { runs.confirmation }, "sem confirmação: ${runs.writeMessage}")
        assertTrue(confirmation.startsWith("Fechar o dia ${date.value.format(LIVE_TOP_DATE)}?"), confirmation)
        runBlocking(ui) { runs.confirmStart() }
        awaitOn(ui, LIVE_LOAD_MILLIS) { coordinator.pending != null || (!runs.writing && runs.writeMessage != null) }
        val required =
            assertNotNull(runBlocking(ui) { coordinator.pending }, "sem APPROVAL_REQUIRED: ${runs.writeMessage}")
        assertEquals("endofday.run.start", required.action)
        runBlocking(ui) {
            coordinator.login = approverLogin
            coordinator.pin = approverPin
            coordinator.reason = LIVE_REASON
            coordinator.confirm()
        }
        awaitOn(ui, LIVE_RUN_MILLIS) { coordinator.pending == null && !runs.writing }
        assertNull(runBlocking(ui) { runs.writeMessage }, "o disparo aprovado avisou: ${runs.writeMessage}")
        assertEquals(listOf(false, true), source.starts.map { it.first }, "os POSTs do disparo (com token?)")
        assertTrue(source.starts[0].second === source.starts[1].second, "a repetição aprovada levou outra Intent")
        val ofDate = runBlocking { runsOf(source, date) }
        assertEquals(1, ofDate.size, "o servidor tem ${ofDate.size} execuções da data")
        val run = ofDate.single()
        assertEquals(run.id, runBlocking(ui) { runs.openId }, "a execução disparada não abriu no detalhe")
        assertEquals("MANUAL", run.trigger)
        println("$LIVE_TAG: passo 2: aprovado pelo Gerente; 2 POSTs (sem e com token), 1 execução da data")
        return run
    }

    /** Passo 3: a execução chega a `COMPLETED` pela tela, com as 11 etapas na ordem do servidor e cada resultado. */
    private fun completedWithElevenSteps(
        ui: CoroutineDispatcher,
        runs: EndOfDayRunsState,
        source: EndOfDaySource,
        runId: String,
    ) {
        awaitOn(ui, LIVE_RUN_MILLIS) { runs.detail?.title?.contains("Concluída") == true }
        val run = runBlocking { source.run(runId) }
        assertEquals("COMPLETED", run.status)
        val detail = assertNotNull(runBlocking(ui) { runs.detail })
        assertEquals(run.version, detail.version, "o detalhe não está na versão final")
        assertEquals(LIVE_STEPS, run.steps.size, "etapas: ${run.steps.map { it.name }}")
        assertEquals(run.steps.map { it.position }.sorted(), run.steps.map { it.position })
        assertEquals(LIVE_STEPS, detail.steps.size)
        run.steps.zip(detail.steps).forEach { (step, shown) ->
            assertTrue(shown.startsWith(step.name), "fora da ordem do servidor: $shown")
            val result = assertNotNull(step.result, "a etapa ${step.name} não tem resultado")
            assertTrue(shown.contains("Resultado: $result"), "a etapa ${step.name} aparece sem o resultado")
        }
        println("$LIVE_TAG: passo 3: COMPLETED com ${run.steps.size} etapas: ${run.steps.map { it.name }}")
    }

    /** Passo 3: a data do topo avança para a do servidor depois do fechamento, sem `reload`. */
    private fun topDateAdvanced(
        ui: CoroutineDispatcher,
        shell: ShellState,
        source: EndOfDaySource,
        closed: BusinessDate,
    ) {
        val now = runBlocking { source.businessDay() }.date
        assertTrue(now.value.isAfter(closed.value), "a data operacional do servidor não avançou: ${now.toApi()}")
        val expected = now.value.format(LIVE_TOP_DATE)
        awaitOn(ui, LIVE_LOAD_MILLIS) { shell.businessDate == expected }
        println("$LIVE_TAG: passo 3: topo ${closed.value.format(LIVE_TOP_DATE)} -> $expected sem reload")
    }

    /** Passo 4: a `CASHIER_SHIFT_OPEN` e a `PENDING_DEPARTURE` aparecem com o texto do servidor e nada além. */
    private fun issuesShowTheServerText(
        ui: CoroutineDispatcher,
        runs: EndOfDayRunsState,
        source: EndOfDaySource,
        issues: List<RunIssue>,
        opened: Opened,
    ) {
        println("$LIVE_TAG: passo 4: pendências da execução por tipo: ${issues.groupingBy { it.kind }.eachCount()}")
        val shiftIssue =
            assertNotNull(
                issues.firstOrNull {
                    it.kind == "CASHIER_SHIFT_OPEN" && it.stepName == "end-of-day-pending" &&
                        it.message.contains(checkNotNull(opened.shiftNumber))
                },
                "sem CASHIER_SHIFT_OPEN da etapa end-of-day-pending para o turno ${opened.shiftNumber}",
            )
        val departure = assertNotNull(issues.firstOrNull { it.kind == "PENDING_DEPARTURE" }, "sem PENDING_DEPARTURE")
        while (runBlocking(ui) { runs.detail?.issuesHasMore == true }) {
            val before = runBlocking(ui) { runs.detail?.issues?.size ?: 0 }
            runBlocking(ui) { runs.loadMoreIssues() }
            awaitOn(ui, LIVE_LOAD_MILLIS) { (runs.detail?.issues?.size ?: 0) > before || runs.error != null }
            assertNull(runBlocking(ui) { runs.error }, "\"Carregar mais\" das pendências falhou")
        }
        val zone = runBlocking { source.hotelZone() }
        val shown = runBlocking(ui) { runs.detail?.issues.orEmpty() }.associate { it.id to it.text }
        listOf(shiftIssue, departure).forEach { issue ->
            val text = assertNotNull(shown[issue.id], "a pendência ${issue.kind} não aparece no detalhe")
            assertEquals(EndOfDayText.issue(issue, zone), text, "a pendência ${issue.kind} não mostra só o do servidor")
            assertTrue(text.contains(issue.message), "a pendência ${issue.kind} não traz o texto do servidor")
        }
        assertEquals(issues.size, shown.size, "o detalhe não mostra todas as pendências da execução")
        println("$LIVE_TAG: passo 4: CASHIER_SHIFT_OPEN e PENDING_DEPARTURE com o texto do servidor")
    }

    /** Passo 5: uma chegada confirmada vira "Não compareceu" com a linha no histórico, ou `NO_SHOW_FAILED`. */
    private fun noShowOrIssue(
        ui: CoroutineDispatcher,
        scope: CoroutineScope,
        reception: ReceptionSource,
        arrivals: List<String>,
        issues: List<RunIssue>,
    ) {
        assertTrue(arrivals.isNotEmpty(), "sem chegada confirmada no seed: o critério 7 não fica provado")
        val noShow = arrivals.firstOrNull { runBlocking { reception.reservation(it) }.reservation.status == "NO_SHOW" }
        if (noShow == null) {
            val failed = issues.count { it.kind == "NO_SHOW_FAILED" }
            assertTrue(failed > 0, "nenhuma chegada virou NO_SHOW e não há pendência NO_SHOW_FAILED")
            println("$LIVE_TAG: passo 5: o servidor recusou a multa; $failed pendência(s) NO_SHOW_FAILED")
            return
        }
        val detail = runBlocking(ui) { ReservationDetailState(reception, scope).also { it.open(noShow) } }
        try {
            awaitOn(ui, LIVE_LOAD_MILLIS) { !detail.loading && (detail.view != null || detail.error != null) }
            val view = assertNotNull(runBlocking(ui) { detail.view }, "o detalhe da reserva falhou")
            assertEquals("Não compareceu", view.status.label)
            assertNull(view.historyError, "o histórico da reserva falhou")
            assertTrue(view.history.any { it.title == "Não compareceu" }, "sem a linha de no-show no histórico")
            println("$LIVE_TAG: passo 5: uma chegada confirmada aparece como \"Não compareceu\", com o histórico")
        } finally {
            runBlocking(ui) { detail.close() }
        }
    }

    /** Fecha o turno que a verificação abriu, com o fundo declarado em dinheiro; se não conseguir, avisa qual ficou. */
    private fun closeOpenedShift(
        ui: CoroutineDispatcher,
        shift: CashierState,
        opened: Opened,
    ) {
        val number = opened.shiftNumber ?: return
        val closed =
            runCatching {
                runBlocking(ui) { shift.start() }
                awaitOn(ui, LIVE_LOAD_MILLIS) { !shift.loading && !shift.busy }
                if (runBlocking(ui) { shift.shift?.id } != opened.shiftId) return@runCatching false
                val form = assertNotNull(runBlocking(ui) { shift.startClose().let { shift.closing } })
                runBlocking(ui) {
                    form.setCount(PaymentMethod.CASH, LIVE_OPENING_FLOAT)
                    form.confirm()
                }
                awaitOn(ui, LIVE_LOAD_MILLIS) { shift.report != null || (!form.busy && form.message != null) }
                runBlocking(ui) { shift.report != null }
            }.getOrDefault(false)
        if (closed) {
            println("$LIVE_TAG: turno $number fechado")
        } else {
            println(
                "$LIVE_TAG: ATENÇÃO: não consegui fechar o turno $number da Recepcionista; feche-o pela tela " +
                    "(ou recrie o ambiente, como a regra 5 já pede depois do fechamento)",
            )
        }
    }

    private suspend fun runsOf(
        source: EndOfDaySource,
        date: BusinessDate,
    ): List<EndOfDayRun> {
        val found = mutableListOf<EndOfDayRun>()
        var cursor: String? = null
        do {
            val page = source.runs(cursor, LIVE_PAGE)
            found += page.items.filter { it.businessDate == date }
            cursor = page.nextCursor
        } while (cursor != null)
        return found
    }

    private fun allIssues(
        source: EndOfDaySource,
        runId: String,
    ): List<RunIssue> =
        runBlocking {
            val found = mutableListOf<RunIssue>()
            var cursor: String? = null
            do {
                val page = source.issues(runId, cursor, LIVE_PAGE)
                found += page.items
                cursor = page.nextCursor
            } while (cursor != null)
            found
        }

    /**
     * A sessão da Recepcionista pelo `CoreConnection` real: `ZENY_LIVE_RECEPTIONIST_*`, se definido, ou
     * `ZENY_LIVE_VIEWER_*`; a sessão tem de seguir ativa no fim; fecha tudo.
     */
    private fun withDesk(block: (CoreConnection) -> Unit) {
        val prefix =
            if (System.getenv("ZENY_LIVE_RECEPTIONIST_LOGIN").isNullOrEmpty()) {
                "ZENY_LIVE_VIEWER"
            } else {
                "ZENY_LIVE_RECEPTIONIST"
            }
        val login = env("${prefix}_LOGIN")
        val passwords =
            listOf("${prefix}_NEW_PASSWORD", "${prefix}_PASSWORD")
                .mapNotNull { System.getenv(it)?.takeIf(String::isNotEmpty) }
        if (passwords.isEmpty()) fail("defina ${prefix}_PASSWORD para a verificação real")
        var connection: CoreConnection? = null
        for (password in passwords) {
            val candidate = CoreConnection(ZenyCore(url, MemorySettings()))
            if (runCatching { runBlocking { candidate.login(login, password) } }.isSuccess &&
                candidate.state.value is SessionState.Active
            ) {
                connection = candidate
                break
            }
            candidate.close()
        }
        val session = connection ?: fail("o login da Recepcionista ($prefix) foi recusado")
        try {
            block(session)
            assertIs<SessionState.Active>(session.state.value, "a sessão da Recepcionista caiu")
        } finally {
            runCatching { runBlocking { session.logout() } }
            session.close()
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
        timeoutMillis: Long,
        condition: () -> Boolean,
    ) = runBlocking {
        withTimeout(timeoutMillis) { while (!withContext(ui) { condition() }) delay(LIVE_POLL_MILLIS) }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
