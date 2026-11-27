package com.zeny.desktop.app.checklists

import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.ReportPeriod
import com.zeny.desktop.design.input.DateInput
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** O texto do catálogo para o `403` (`ErrorCatalog`), conferido literalmente. */
private const val PERMISSION_DENIED_TEXT = "Você não tem permissão para esta ação."
private const val PERIOD_INVALID_TEXT = "O período do relatório de checklists está inválido."

/**
 * Ataque à aba "Relatórios" (E04): concorrência (falha atrasada de leitura superada, troca de UH com "Carregar mais"
 * em voo, `close` com leitura em voo, "Aplicar" durante a leitura da data operacional), o "Carregar mais" depois de
 * trocar os campos, o `403` e o período recusado com o texto literal do catálogo e as pontas do arredondamento.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChecklistReportsAtaqueTest {
    private val source = FakeChecklistsSource()
    private val defaultPeriod = ReportPeriod(day(10, 29), day(11, 27))
    private val p1 = ReportPeriod(day(11, 1), day(11, 20))
    private var dayCalls = 0

    private fun TestScope.reports(port: ChecklistsSource = source): ChecklistReportsState =
        ChecklistReportsState(port, backgroundScope, REPORTER, AuthorNames(port, REPORTER, ME)).also {
            it.open()
            runCurrent()
        }

    private fun TestScope.applyPeriod(
        state: ChecklistReportsState,
        from: String,
        to: String,
    ) {
        state.from = from
        state.to = to
        state.apply()
        runCurrent()
    }

    @Test
    fun lateFailureOfASupersededReadDoesNotOverwriteTheShownLines() =
        runTest {
            source.complianceOf = { listOf(compliance(executions = if (it.from == day(11, 2)) 2 else 1)) }
            val state = reports()
            val late = CompletableDeferred<Unit>()
            source.nextCompliance = late
            applyPeriod(state, "01/11/2026", "20/11/2026")
            applyPeriod(state, "02/11/2026", "20/11/2026")
            assertEquals(listOf("2"), state.compliance.lines.map { it.executions })

            source.complianceError = IOException("caiu atrasado")
            late.complete(Unit)
            runCurrent()

            assertNull(state.compliance.error, "a falha da leitura superada virou o erro da seção")
            assertEquals(listOf("2"), state.compliance.lines.map { it.executions }, "a falha atrasada apagou as linhas")
            assertFalse(state.compliance.loading)
            assertFalse(state.compliance.empty)
        }

    @Test
    fun lateSuccessOfASupersededReadDoesNotHideTheCurrentError() =
        runTest {
            val state = reports()
            val late = CompletableDeferred<Unit>()
            source.nextCompliance = late
            applyPeriod(state, "01/11/2026", "20/11/2026")
            val forbidden = ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList())
            source.complianceError = forbidden
            applyPeriod(state, "02/11/2026", "20/11/2026")
            assertSame(forbidden, state.compliance.error)

            source.complianceError = null
            source.complianceRows += compliance()
            late.complete(Unit)
            runCurrent()

            assertSame(forbidden, state.compliance.error, "a resposta velha escondeu o erro atual")
            assertTrue(state.compliance.lines.isEmpty(), "a resposta velha pôs linhas de outro período")
        }

    @Test
    fun selectingAnotherRoomWhileLoadMoreIsInFlightDropsTheOldPage() =
        runTest {
            source.rooms += listOf(room(1), room(2))
            source.historyPageSize = 2
            source.history[roomId(1)] = listOf(entry(1), entry(2), entry(3))
            source.history[roomId(2)] = listOf(entry(4), entry(5), entry(6))
            val state = reports()
            state.selectRoom(0)
            runCurrent()
            val late = CompletableDeferred<Unit>()
            source.nextHistory = late
            state.loadMoreHistory()
            runCurrent()

            state.selectRoom(1)
            runCurrent()
            late.complete(Unit)
            runCurrent()

            assertEquals(listOf(executionId(4), executionId(5)), state.history.lines.map { it.executionId })
            assertTrue(state.historyHasMore, "a página velha (o fim da UH anterior) tirou o \"Carregar mais\"")
            assertFalse(state.history.loading)
            state.loadMoreHistory()
            runCurrent()
            assertEquals(Triple(roomId(2), defaultPeriod, "2"), source.historyRequests.last())
            assertEquals((4..6).map(::executionId), state.history.lines.map { it.executionId })
        }

    @Test
    fun loadMoreAfterEditingTheFieldsKeepsTheShownPeriod() =
        runTest {
            source.rooms += room(1)
            source.historyPageSize = 2
            source.history[roomId(1)] = listOf(entry(1), entry(2), entry(3))
            val state = reports()
            state.selectRoom(0)
            runCurrent()

            state.from = "01/11/2026"
            state.to = "20/11/2026"
            state.loadMoreHistory()
            runCurrent()

            assertEquals(Triple(roomId(1), defaultPeriod, "2"), source.historyRequests.last(), "seguiu o digitado")
            assertEquals((1..3).map(::executionId), state.history.lines.map { it.executionId })
        }

    @Test
    fun applyingWhileLoadMoreIsInFlightDropsThePendingPage() =
        runTest {
            source.rooms += room(1)
            source.historyPageSize = 2
            source.history[roomId(1)] = listOf(entry(1), entry(2), entry(3))
            val state = reports()
            state.selectRoom(0)
            runCurrent()
            val late = CompletableDeferred<Unit>()
            source.nextHistory = late
            state.loadMoreHistory()
            runCurrent()

            applyPeriod(state, "01/11/2026", "20/11/2026")
            late.complete(Unit)
            runCurrent()

            assertEquals(
                listOf(executionId(1), executionId(2)),
                state.history.lines.map { it.executionId },
                "a página do período anterior entrou no novo",
            )
            assertTrue(state.historyHasMore)
            state.loadMoreHistory()
            runCurrent()
            assertEquals(Triple(roomId(1), p1, "2"), source.historyRequests.last(), "o cursor não segue o novo período")
        }

    @Test
    fun closeWithReadsInFlightLeavesNothingMutatedAfterwards() =
        runTest {
            source.rooms += room(1)
            source.history[roomId(1)] = listOf(entry(1))
            val state = reports()
            state.selectRoom(0)
            runCurrent()
            source.nextCompliance = CompletableDeferred()
            source.nextHistory = CompletableDeferred()
            val lateCompliance = source.nextCompliance
            val lateHistory = source.nextHistory
            source.complianceRows += compliance()
            applyPeriod(state, "01/11/2026", "20/11/2026")
            val shown = state.history.lines

            state.close()
            source.complianceError = IOException("caiu depois do close")
            lateCompliance?.complete(Unit)
            lateHistory?.complete(Unit)
            runCurrent()

            assertTrue(state.compliance.lines.isEmpty(), "a leitura em voo mexeu nas linhas depois do close")
            assertNull(state.compliance.error, "a leitura em voo pôs erro depois do close")
            assertEquals(shown, state.history.lines)
            val requests = source.complianceRequests.size
            state.apply()
            state.retryCompliance()
            runCurrent()
            assertEquals(requests, source.complianceRequests.size, "leu depois do close")
        }

    @Test
    fun closeWhileTheBusinessDayIsInFlightDoesNotFillTheFields() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val state = reports(gatedDay(gate))
            state.close()
            gate.complete(Unit)
            runCurrent()

            assertEquals("", state.from, "o período padrão chegou depois do close")
            assertEquals("", state.to)
            assertTrue(source.complianceRequests.isEmpty() && source.failedRequests.isEmpty(), "leu depois do close")
        }

    @Test
    fun applyWhileTheBusinessDayIsInFlightReadsOnceAndTheFieldsMatchTheRead() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val state = reports(gatedDay(gate))
            applyPeriod(state, "01/11/2026", "20/11/2026")
            assertEquals(1, dayCalls, "o Aplicar leu a data operacional de novo")
            assertTrue(source.complianceRequests.isEmpty(), "leu antes da data operacional")

            gate.complete(Unit)
            runCurrent()

            assertEquals(1, dayCalls)
            assertEquals(1, source.complianceRequests.size, "o Aplicar em voo virou uma leitura a mais")
            assertEquals(1, source.failedRequests.size)
            val read = source.complianceRequests.single()
            assertEquals(read, source.failedRequests.single())
            assertEquals(
                listOf(read.from, read.to).map { it?.let(DateInput::format) },
                listOf(state.from, state.to),
                "os campos não mostram o período que foi lido",
            )
            assertFalse(state.compliance.loading)
            assertFalse(state.failed.loading)
        }

    @Test
    fun forbiddenShowsTheLiteralCatalogText() =
        runTest {
            source.rooms += room(1)
            source.history[roomId(1)] = listOf(entry(1))
            val forbidden = ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList())
            source.complianceError = forbidden
            source.failedError = forbidden
            source.historyError = forbidden
            val state = reports()
            state.selectRoom(0)
            runCurrent()

            assertEquals(PERMISSION_DENIED_TEXT, state.compliance.error?.userMessage)
            assertEquals(PERMISSION_DENIED_TEXT, state.failed.error?.userMessage)
            assertEquals(PERMISSION_DENIED_TEXT, state.history.error?.userMessage)
            assertNull(state.message, "o 403 virou a mensagem do período")
        }

    @Test
    fun periodRejectedByTheServerShowsTheLiteralCatalogTextOnce() =
        runTest {
            val state = reports()
            val invalid = ApiError.Problem(400, "CHECKLIST_REPORT_PERIOD_INVALID", null, emptyList())
            source.complianceError = invalid
            source.failedError = invalid
            applyPeriod(state, "01/11/2026", "20/11/2026")

            assertEquals(PERIOD_INVALID_TEXT, state.message)
            assertNull(state.compliance.error, "o período recusado virou o erro da seção")
            assertFalse(state.compliance.loading)
            assertFalse(state.compliance.empty, "o período recusado mostra \"Nenhuma execução\"")

            source.complianceError = null
            source.failedError = null
            applyPeriod(state, "02/11/2026", "20/11/2026")
            assertNull(state.message, "a mensagem do período ficou depois de um período aceito")
        }

    @Test
    fun ratesRoundOnlyForDisplayAtTheEdges() {
        val shown =
            listOf("99.96", "99.94", "0.05", "0.04", "10.0", "100.0000", "12.25", "0")
                .map { ChecklistText.rate(BigDecimal(it)) }
        assertEquals(listOf("100%", "99,9%", "0,1%", "0%", "10%", "100%", "12,3%", "0%"), shown)
        assertEquals(1f, ChecklistText.bar(BigDecimal("150")))
        assertEquals(0f, ChecklistText.bar(BigDecimal("-5")))
        assertEquals(0.125f, ChecklistText.bar(BigDecimal("12.5")))
        assertEquals(0.123456f, ChecklistText.bar(BigDecimal("12.3456")), 0.000001f)
    }

    /** A porta do fake com a leitura da data operacional presa até o [gate]. */
    private fun gatedDay(gate: CompletableDeferred<Unit>): ChecklistsSource =
        object : ChecklistsSource by source {
            override suspend fun businessDay(): BusinessDay {
                dayCalls++
                gate.await()
                return source.businessDay()
            }
        }
}
