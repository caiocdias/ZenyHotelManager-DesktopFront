package com.zeny.desktop.app.endofday

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.EndOfDayRun
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ISSUE_1 = "0190f000-0000-7000-8000-000000000101"
private const val ISSUE_2 = "0190f000-0000-7000-8000-000000000102"
private const val ISSUE_3 = "0190f000-0000-7000-8000-000000000103"
private const val SHIFT_MESSAGE = "Turno de caixa T-7 (Recepção principal) ainda aberto."
private const val DEPARTURE_MESSAGE = "Saída prevista para 26/11/2026 sem check-out (UH 12)."

/** A aba "Execuções": a lista por data, o detalhe com as etapas e as pendências, o tópico e as releituras. */
@OptIn(ExperimentalCoroutinesApi::class)
class EndOfDayRunsStateTest {
    private val source = FakeEndOfDaySource()

    private fun TestScope.runsState(permissions: Set<String> = MANAGER): EndOfDayRunsState =
        EndOfDayRunsState(source, backgroundScope, permissions).also { runCurrent() }

    private fun EndOfDayRunsState.lines() = assertNotNull(runs, "a lista não chegou")

    private fun EndOfDayRunsState.shown() = assertNotNull(detail, "o detalhe não chegou")

    @Test
    fun listsRunsNewestFirstWithLoadMore() =
        runTest {
            source.runPages[null] =
                Page(
                    listOf(
                        eodRun(RUN_NEW, day(26)),
                        eodRun(RUN_OLD, day(25), status = "FAILED", trigger = "MANUAL"),
                    ),
                    "c2",
                )
            source.runPages["c2"] = Page(listOf(eodRun(RUN_ID, day(24), status = "RUNNING")), null)
            val state = runsState()

            assertEquals(
                listOf(
                    "26/11/2026 · Concluída · Disparo: Automático · Início: 27/11/2026 03:00 · " +
                        "Fim: 27/11/2026 03:01",
                    "25/11/2026 · Com falha · Disparo: Manual · Início: 27/11/2026 03:00 · Fim: 27/11/2026 03:01",
                ),
                state.lines().map { it.text },
            )
            assertEquals(listOf(RUN_NEW, RUN_OLD), state.lines().map { it.id })
            assertTrue(state.hasMore)

            state.loadMore()
            runCurrent()

            assertEquals(listOf(null, "c2"), source.runsRequests)
            assertEquals(listOf(RUN_NEW, RUN_OLD, RUN_ID), state.lines().map { it.id })
            assertEquals(
                "24/11/2026 · Em andamento · Disparo: Automático · Início: 27/11/2026 03:00",
                state.lines().last().text,
            )
            assertFalse(state.hasMore)
            state.loadMore()
            runCurrent()
            assertEquals(2, source.runsRequests.size, "pediu outra página depois da última")

            source.runPages[null] = Page(emptyList(), null)
            val empty = runsState()
            assertEquals(emptyList(), empty.lines())
            assertFalse(empty.hasMore)
            assertEquals("Nenhum fechamento registrado.", EndOfDayText.NO_RUNS)
        }

    /** Uma execução com três etapas e três pendências em duas páginas (a última resolvida). */
    private fun givenRunWithStepsAndIssues() {
        val run =
            eodRun(
                steps =
                    listOf(
                        runStep("posting-daily-rates", 1, result = "12 diárias lançadas"),
                        runStep("end-of-day-pending", 2, result = null),
                        runStep("advance-business-date", 3, status = "PENDING", result = null, started = false),
                    ),
            )
        source.runPages[null] = Page(listOf(run), null)
        source.issuePages[RUN_ID to null] =
            Page(
                listOf(
                    runIssue(ISSUE_1, "CASHIER_SHIFT_OPEN", SHIFT_MESSAGE),
                    runIssue(ISSUE_2, "DEPARTURE_PENDING", DEPARTURE_MESSAGE, step = null),
                ),
                "i2",
            )
        source.issuePages[RUN_ID to "i2"] =
            Page(listOf(runIssue(ISSUE_3, "NO_SHOW_FEE", "Multa recusada.", resolved = true)), null)
    }

    @Test
    fun detailShowsStepsInServerOrderAndIssues() =
        runTest {
            givenRunWithStepsAndIssues()
            val state = runsState()

            state.open(RUN_ID)
            runCurrent()

            val detail = state.shown()
            assertEquals(RUN_ID, state.openId)
            assertEquals(state.lines().single().text, detail.title)
            assertEquals(
                listOf(
                    "posting-daily-rates · Concluída · Início: 27/11/2026 03:00 · Fim: 27/11/2026 03:01 · " +
                        "Tentativas: 1 · Resultado: 12 diárias lançadas",
                    "end-of-day-pending · Concluída · Início: 27/11/2026 03:00 · Fim: 27/11/2026 03:01 · " +
                        "Tentativas: 1",
                    "advance-business-date · Pendente · Tentativas: 1",
                ),
                detail.steps,
            )
            assertEquals(
                listOf(
                    "CASHIER_SHIFT_OPEN · $SHIFT_MESSAGE · Etapa: end-of-day-pending · Registrada em: 27/11/2026 03:00",
                    "DEPARTURE_PENDING · $DEPARTURE_MESSAGE · Registrada em: 27/11/2026 03:00",
                ),
                detail.issues.map { it.text },
            )
            assertTrue(detail.issuesHasMore)
            detail.issues.forEach { assertFalse("T-7" in it.toString() || "UH 12" in it.toString(), it.toString()) }
            assertFalse("T-7" in detail.toString(), detail.toString())

            state.loadMoreIssues()
            runCurrent()

            assertEquals(listOf(RUN_ID to null, RUN_ID to "i2"), source.issuesRequests)
            assertEquals(
                "NO_SHOW_FEE · Multa recusada. · Etapa: end-of-day-pending · Registrada em: 27/11/2026 03:00 · " +
                    "Resolvida",
                state
                    .shown()
                    .issues
                    .last()
                    .text,
            )
            assertEquals(3, state.shown().issues.size)
            assertFalse(state.shown().issuesHasMore)

            state.closeDetail()
            assertNull(state.openId)
            assertNull(state.detail)
        }

    @Test
    fun unknownStatusShowsOther() =
        runTest {
            source.runPages[null] =
                Page(
                    listOf(
                        eodRun(status = "PAUSED", trigger = "SCHEDULER", steps = listOf(runStep("x", 1, "PAUSED"))),
                    ),
                    null,
                )
            val state = runsState()

            state.open(RUN_ID)
            runCurrent()

            val line = state.lines().single().text
            assertTrue(line.startsWith("26/11/2026 · Outro (PAUSED) · Disparo: Outro (SCHEDULER)"), line)
            assertTrue(
                state
                    .shown()
                    .steps
                    .single()
                    .startsWith("x · Outro (PAUSED) ·"),
                state.shown().steps.single(),
            )
        }

    @Test
    fun runningRunFollowsTheTopic() =
        runTest {
            source.runPages[null] = Page(listOf(eodRun(status = "RUNNING", version = 1)), null)
            val state = runsState()
            state.open(RUN_ID)
            runCurrent()
            assertTrue(state.shown().title.contains("Em andamento"))

            source.runsById[RUN_ID] = eodRun(status = "RUNNING", version = 2)
            source.emit(runEvent(version = 2))
            runCurrent()
            assertEquals(2, state.shown().version)

            source.runsById[RUN_ID] = eodRun(status = "COMPLETED", version = 3)
            source.emit(runEvent(version = 3))
            runCurrent()

            assertEquals(listOf(RUN_ID, RUN_ID, RUN_ID), source.runRequests)
            assertEquals(1, source.runsRequests.size, "releu a lista com a execução conhecida")
            assertEquals(3, state.shown().version)
            assertTrue(state.shown().title.contains("Concluída"), state.shown().title)
            assertTrue(
                state
                    .lines()
                    .single()
                    .text
                    .contains("Concluída"),
                state.lines().single().text,
            )
        }

    @Test
    fun eventForUnknownRunReloadsTheList() =
        runTest {
            source.runPages[null] = Page(listOf(eodRun(RUN_OLD, day(25))), null)
            val state = runsState()

            source.runPages[null] =
                Page(listOf(eodRun(RUN_NEW, day(26), status = "RUNNING"), eodRun(RUN_OLD, day(25))), null)
            source.emit(RealtimeEvent.Message(EOD_TOPIC, "endofday.other", RUN_NEW, 1))
            source.emit(RealtimeEvent.Message("rooms", "endofday.run", RUN_NEW, 1))
            runCurrent()
            assertEquals(listOf<String?>(null), source.runsRequests, "outro tipo ou tópico releu a lista")

            source.emit(runEvent(RUN_NEW, 1))
            runCurrent()

            assertEquals(listOf<String?>(null, null), source.runsRequests)
            assertEquals(listOf(RUN_NEW, RUN_OLD), state.lines().map { it.id })
            assertEquals(emptyList<String>(), source.runRequests)
        }

    @Test
    fun olderVersionDoesNotOverwrite() =
        runTest {
            source.runPages[null] = Page(listOf(eodRun(status = "RUNNING", version = 1)), null)
            val state = runsState()
            state.open(RUN_ID)
            runCurrent()

            val first = CompletableDeferred<EndOfDayRun>()
            val second = CompletableDeferred<EndOfDayRun>()
            source.heldRuns += first
            source.heldRuns += second
            source.emit(runEvent(version = 2))
            source.emit(runEvent(version = 3))
            runCurrent()

            second.complete(eodRun(status = "COMPLETED", version = 3))
            runCurrent()
            first.complete(eodRun(status = "RUNNING", version = 2))
            runCurrent()

            assertEquals(3, state.shown().version)
            assertTrue(state.shown().title.contains("Concluída"), state.shown().title)
            assertEquals(3, state.lines().single().version)
            assertTrue(
                state
                    .lines()
                    .single()
                    .text
                    .contains("Concluída"),
                state.lines().single().text,
            )
        }

    @Test
    fun resetReloadsListAndDetail() =
        runTest {
            val state = runsState()
            state.open(RUN_ID)
            runCurrent()
            assertEquals(1, source.runsRequests.size)

            source.runsById[RUN_ID] = eodRun(status = "FAILED", version = 1)
            source.emit(RealtimeEvent.Reset)
            runCurrent()

            assertEquals(2, source.runsRequests.size)
            assertEquals(listOf(RUN_ID, RUN_ID), source.runRequests)
            assertEquals(2, source.issuesRequests.size)
            assertTrue(state.shown().title.contains("Com falha"), state.shown().title)
        }

    @Test
    fun staleDetailIsDiscarded() =
        runTest {
            source.runPages[null] = Page(listOf(eodRun(RUN_NEW, day(26)), eodRun(RUN_OLD, day(25))), null)
            val state = runsState()
            val late = CompletableDeferred<EndOfDayRun>()
            source.heldRuns += late

            state.open(RUN_OLD)
            runCurrent()
            state.open(RUN_NEW)
            runCurrent()
            late.complete(eodRun(RUN_OLD, day(25)))
            runCurrent()

            assertEquals(RUN_NEW, state.openId)
            assertEquals(RUN_NEW, state.shown().id)

            val afterClose = CompletableDeferred<EndOfDayRun>()
            source.heldRuns += afterClose
            state.open(RUN_OLD)
            runCurrent()
            state.closeDetail()
            afterClose.complete(eodRun(RUN_OLD, day(25)))
            runCurrent()

            assertNull(state.detail)
            assertNull(state.openId)
        }

    @Test
    fun withoutRunsReadNoSubscription() =
        runTest {
            runsState(setOf(PENDING_READ))
            assertEquals(0, source.subscriptions)
            assertEquals(emptyList<String?>(), source.runsRequests)

            val state = runsState()
            assertEquals(listOf(setOf(EOD_TOPIC)), source.subscribedTopics)
            assertEquals(1, source.activeSubscriptions)

            state.close()
            runCurrent()
            assertEquals(0, source.activeSubscriptions)
        }

    @Test
    fun errorShowsRetryThatOnlyRereads() =
        runTest {
            source.runsFailure = ApiError.Network(IOException("caiu"))
            val state = runsState()
            assertIs<ApiError.Network>(state.error)
            assertNull(state.runs)

            source.runsFailure = null
            state.retry()
            runCurrent()
            assertNull(state.error)
            assertEquals(listOf(RUN_ID), state.lines().map { it.id })

            source.runFailure = ApiError.Problem(404, "END_OF_DAY_RUN_NOT_FOUND", null, emptyList())
            state.open(RUN_ID)
            runCurrent()
            assertEquals("O fechamento do dia não foi encontrado.", state.error?.userMessage)
            assertNull(state.detail)

            source.runFailure = null
            state.retry()
            runCurrent()
            assertNull(state.error)
            assertEquals(RUN_ID, state.shown().id)
            assertEquals(listOf<String?>(null, null, null), source.runsRequests)
            assertEquals(setOf(50), source.limits)
        }

    @Test
    fun firstReadyRereadsListAndDetail() =
        runTest {
            val state = runsState()
            state.open(RUN_ID)
            runCurrent()
            assertEquals(1, source.runsRequests.size)

            source.runPages[null] = Page(listOf(eodRun(RUN_NEW, day(27), status = "RUNNING"), eodRun()), null)
            source.runsById[RUN_ID] = eodRun(status = "FAILED", version = 1)
            source.emit(RealtimeEvent.Ready)
            runCurrent()

            assertEquals(2, source.runsRequests.size, "o primeiro ready não releu a lista")
            assertEquals(listOf(RUN_ID, RUN_ID), source.runRequests, "o primeiro ready não releu o detalhe")
            assertEquals(listOf(RUN_NEW, RUN_ID), state.lines().map { it.id })
            assertTrue(state.shown().title.contains("Com falha"), state.shown().title)

            source.emit(RealtimeEvent.Ready)
            runCurrent()
            assertEquals(2, source.runsRequests.size, "um ready seguinte releu a lista")
        }

    @Test
    fun listReloadKeepsTheNewerLineVersion() =
        runTest {
            source.runPages[null] = Page(listOf(eodRun(status = "RUNNING", version = 4)), null)
            val state = runsState()

            val slow = CompletableDeferred<Page<EndOfDayRun>>()
            source.heldRunPages += slow
            source.emit(RealtimeEvent.Reset)
            runCurrent()
            source.runsById[RUN_ID] = eodRun(status = "COMPLETED", version = 6)
            source.emit(runEvent(version = 6))
            runCurrent()
            assertEquals(6, state.lines().single().version)

            slow.complete(Page(listOf(eodRun(status = "RUNNING", version = 5), eodRun(RUN_OLD, day(25))), null))
            runCurrent()

            assertEquals(listOf(RUN_ID, RUN_OLD), state.lines().map { it.id })
            assertEquals(6, state.lines().first().version)
            val newest = state.lines().first().text
            assertTrue(newest.contains("Concluída"), newest)
        }

    @Test
    fun successfulRereadClearsTheTopicError() =
        runTest {
            val state = runsState()
            state.open(RUN_ID)
            runCurrent()

            source.runFailure = ApiError.Network(IOException("caiu"))
            source.emit(runEvent(version = 2))
            runCurrent()
            assertIs<ApiError.Network>(state.error)

            source.runFailure = null
            source.runsById[RUN_ID] = eodRun(version = 3)
            source.emit(runEvent(version = 3))
            runCurrent()
            assertNull(state.error, "a releitura que deu certo deixou o erro")
            assertEquals(3, state.shown().version)

            source.runsFailure = ApiError.Network(IOException("caiu"))
            source.emit(runEvent(RUN_NEW, 1))
            runCurrent()
            assertIs<ApiError.Network>(state.error)
            source.runsFailure = null
            source.emit(runEvent(RUN_NEW, 1))
            runCurrent()
            assertNull(state.error, "a lista relida deixou o erro")
        }

    @Test
    fun failedDetailKeepsItsErrorWhenTheListRereads() =
        runTest {
            val state = runsState()
            source.runFailure = ApiError.Problem(404, "END_OF_DAY_RUN_NOT_FOUND", null, emptyList())
            state.open(RUN_ID)
            runCurrent()
            assertIs<ApiError.Problem>(state.error)

            source.emit(runEvent(RUN_NEW, 1))
            runCurrent()

            assertIs<ApiError.Problem>(state.error, "a lista relida apagou o erro do detalhe que não abriu")
            assertNull(state.detail)
        }
}
