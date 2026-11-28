package com.zeny.desktop.app.endofday

import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.EndOfDayRun
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val ISSUE_1 = "0190f000-0000-7000-8000-000000000101"
private const val ISSUE_2 = "0190f000-0000-7000-8000-000000000102"
private const val ISSUE_3 = "0190f000-0000-7000-8000-000000000103"
private const val SHIFT_MESSAGE = "Turno de caixa T-7 (Recepção principal) ainda aberto."
private const val DEPARTURE_MESSAGE = "Saída prevista para 26/11/2026 sem check-out (UH 12)."
private const val CONFIRM_27 =
    "Fechar o dia 27/11/2026? O fechamento lança as diárias, marca os não comparecimentos e avança a data " +
        "operacional. Não pode ser desfeito."
private const val UNCONFIRMED =
    "Não foi possível confirmar o resultado do fechamento. Confira a lista abaixo antes de tentar de novo."

/** A recusa do servidor com as extensões do problema, como o `core` a recebe. */
private fun refusal(
    code: String,
    vararg extensions: Pair<String, String>,
) = ApiError.Problem(
    409,
    code,
    null,
    emptyList(),
    JsonObject(extensions.associate { (key, value) -> key to JsonPrimitive(value) }),
)

/**
 * A aba "Execuções": a lista por data, o detalhe com as etapas e as pendências, o tópico, as releituras, "Fechar o dia"
 * e "Retomar".
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass") // um teste por regra da lista, do detalhe, do tópico, do disparo e da retomada
class EndOfDayRunsStateTest {
    private val source = FakeEndOfDaySource()

    private fun TestScope.runsState(
        permissions: Set<String> = MANAGER,
        approval: ApprovalCoordinator? = null,
    ): EndOfDayRunsState = EndOfDayRunsState(source, backgroundScope, permissions, approval).also { runCurrent() }

    /** "Fechar o dia" e a confirmação do diálogo. */
    private fun TestScope.startClosing(state: EndOfDayRunsState) {
        state.askStart()
        runCurrent()
        state.confirmStart()
        runCurrent()
    }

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

    @Test
    fun startConfirmsAndSendsTheBusinessDate() =
        runTest {
            val state = runsState()
            assertNull(state.confirmation)

            state.askStart()
            runCurrent()
            assertEquals(CONFIRM_27, state.confirmation)
            assertTrue(source.starts.isEmpty())

            state.cancelStart()
            runCurrent()
            assertNull(state.confirmation)
            state.confirmStart()
            runCurrent()
            assertTrue(source.starts.isEmpty(), "cancelar enviou o fechamento")

            startClosing(state)
            assertNull(state.confirmation)
            assertEquals(listOf("2026-11-27"), source.starts.map { it.target })
            assertNull(source.starts.single().token)

            startClosing(state)
            assertEquals(2, source.starts.size)
            assertNotSame(source.starts[0].intent, source.starts[1].intent, "a confirmação nova reusou a Intent")
        }

    @Test
    fun eachEventRereadsTheBusinessDate() =
        runTest {
            val state = runsState()
            val before = source.businessDayRequests

            source.emit(runEvent(version = 2))
            runCurrent()
            source.emit(RealtimeEvent.Reset)
            runCurrent()
            assertEquals(before + 2, source.businessDayRequests)

            source.businessDate = day(28)
            source.emit(runEvent(version = 3))
            runCurrent()
            state.askStart()
            runCurrent()
            assertTrue(state.confirmation.orEmpty().startsWith("Fechar o dia 28/11/2026?"), state.confirmation)
        }

    @Test
    fun confirmSendsTheDateShownInTheDialog() =
        runTest {
            val state = runsState()
            state.askStart()
            runCurrent()

            source.businessDate = day(28)
            source.emit(runEvent(version = 2))
            runCurrent()
            assertNull(state.confirmation, "o diálogo ficou aberto com a data velha")
            assertEquals("A data operacional mudou para 28/11/2026.", state.writeMessage)
            state.confirmStart()
            runCurrent()
            assertTrue(source.starts.isEmpty())

            state.askStart()
            runCurrent()
            assertTrue(state.confirmation.orEmpty().startsWith("Fechar o dia 28/11/2026?"), state.confirmation)
            assertNull(state.writeMessage)
            source.businessDate = day(29)
            state.confirmStart()
            runCurrent()
            assertTrue(source.starts.isEmpty(), "enviou com a data mudada sem o tópico")
            assertNull(state.confirmation)
            assertEquals("A data operacional mudou para 29/11/2026.", state.writeMessage)

            startClosing(state)
            assertEquals(listOf("2026-11-29"), source.starts.map { it.target })
        }

    /** A releitura pelo tópico pedida antes da do "Fechar o dia" e que volta depois não fecha a confirmação. */
    @Test
    fun staleDateReadDoesNotCloseTheConfirmation() =
        runTest {
            val state = runsState()
            val stale = CompletableDeferred<BusinessDate>()
            source.heldBusinessDates += stale
            source.emit(runEvent(version = 2))
            runCurrent()

            source.businessDate = day(28)
            state.askStart()
            runCurrent()
            stale.complete(day(27))
            runCurrent()

            assertTrue(state.confirmation.orEmpty().startsWith("Fechar o dia 28/11/2026?"), state.confirmation)
            assertNull(state.writeMessage)
        }

    @Test
    fun startGoesThroughApprovalOnce() =
        runTest {
            var grantFailure: ApiError? = null
            val coordinator =
                ApprovalCoordinator(
                    grant = { _, _ ->
                        grantFailure?.let { throw it }
                        "tok-gerente"
                    },
                    sessionEnded = MutableSharedFlow(),
                    scope = backgroundScope,
                )
            source.startResult = { date, token ->
                if (token == null) {
                    throw ApiError.ApprovalRequired(
                        "endofday.run.start",
                        "endofday.runs.execute",
                        "endofday.business-date:2026-11-27",
                        null,
                        null,
                    )
                }
                eodRun(RUN_NEW, date, status = "COMPLETED", trigger = "MANUAL")
            }
            source.runPages[null] = Page(listOf(eodRun(RUN_NEW, day(27), status = "COMPLETED")), null)
            val state = runsState(approval = coordinator)

            startClosing(state)
            assertNotNull(coordinator.pending)
            assertTrue(state.writing)

            grantFailure = ApiError.Problem(401, "APPROVAL_CREDENTIALS_INVALID", null, emptyList())
            coordinator.login = "joana.gerente"
            coordinator.pin = "1234"
            coordinator.reason = "Fechamento manual"
            coordinator.confirm()
            runCurrent()
            assertEquals("Login ou senha do aprovador incorretos.", coordinator.dialog?.message)
            assertEquals(1, source.starts.size, "o PIN recusado disparou de novo")

            grantFailure = null
            coordinator.pin = "1234"
            coordinator.confirm()
            runCurrent()

            assertNull(coordinator.pending)
            assertEquals(listOf(null, "tok-gerente"), source.starts.map { it.token })
            assertSame(source.starts[0].intent, source.starts[1].intent)
            assertEquals(RUN_NEW, state.openId)
            assertFalse(state.writing)
            assertNull(state.writeMessage)

            startClosing(state)
            coordinator.cancel()
            runCurrent()
            assertEquals(3, source.starts.size, "cancelar a aprovação disparou de novo")
            assertFalse(state.writing)
        }

    @Test
    fun doubleClickStartsOnce() =
        runTest {
            val hold = CompletableDeferred<Unit>()
            source.heldWrites += hold
            val state = runsState()
            state.askStart()
            state.askStart()
            runCurrent()

            state.confirmStart()
            state.confirmStart()
            runCurrent()
            assertTrue(state.writing)
            state.askStart()
            runCurrent()
            assertNull(state.confirmation, "abriu outra confirmação com o disparo em voo")

            hold.complete(Unit)
            runCurrent()
            assertEquals(1, source.starts.size)
            assertFalse(state.writing)

            source.runPages[null] = Page(listOf(eodRun(RUN_OLD, day(26), status = "FAILED")), null)
            source.emit(RealtimeEvent.Reset)
            runCurrent()
            state.open(RUN_OLD)
            runCurrent()
            val resumeHold = CompletableDeferred<Unit>()
            source.heldWrites += resumeHold
            state.resume()
            state.resume()
            runCurrent()
            resumeHold.complete(Unit)
            runCurrent()
            assertEquals(1, source.resumes.size)
        }

    @Test
    fun runningResponseFollowsTheTopicWithoutAnotherPost() =
        runTest {
            val state = runsState()
            source.runPages[null] =
                Page(listOf(eodRun(RUN_NEW, day(27), status = "RUNNING", trigger = "MANUAL"), eodRun()), null)

            startClosing(state)

            assertEquals(RUN_NEW, state.openId)
            assertTrue(state.shown().title.startsWith("27/11/2026 · Em andamento"), state.shown().title)
            assertEquals(listOf(RUN_NEW, RUN_ID), state.lines().map { it.id })
            assertNull(state.writeMessage)

            source.runsById[RUN_NEW] = eodRun(RUN_NEW, day(27), status = "COMPLETED", trigger = "MANUAL", version = 3)
            source.emit(runEvent(RUN_NEW, 3))
            runCurrent()

            assertTrue(state.shown().title.contains("Concluída"), state.shown().title)
            assertTrue(
                state
                    .lines()
                    .first()
                    .text
                    .contains("Concluída"),
                state.lines().first().text,
            )
            assertEquals(1, source.starts.size, "seguiu o RUNNING com outro POST")
        }

    @Test
    fun startWithUnknownOutcomeRereadsTheRunOfTheDate() =
        runTest {
            val failures =
                listOf(
                    ApiError.Network(IOException("sem resposta em 60 s")),
                    ApiError.Problem(409, "IDEMPOTENCY_KEY_IN_USE", null, emptyList()),
                    ApiError.Problem(500, "INTERNAL_ERROR", null, emptyList()),
                )
            failures.forEach { failure ->
                source.starts.clear()
                source.runPages[null] = Page(listOf(eodRun()), null)
                source.startResult = { _, _ -> throw failure }
                val state = runsState()
                source.runPages[null] =
                    Page(listOf(eodRun(RUN_NEW, day(27), status = "RUNNING", trigger = "MANUAL"), eodRun()), null)
                val lists = source.runsRequests.size

                startClosing(state)

                assertEquals(UNCONFIRMED, state.writeMessage, failure.toString())
                assertEquals(lists + 1, source.runsRequests.size, "não releu a lista")
                assertEquals(RUN_NEW, state.openId, "não abriu a execução da data")
                assertEquals(RUN_NEW, state.shown().id)
                assertEquals(1, source.starts.size, "reenviou com o resultado desconhecido")
                assertFalse(state.writing)
                state.close()
            }

            source.starts.clear()
            source.runPages[null] = Page(listOf(eodRun()), null)
            val state = runsState()
            startClosing(state)
            assertNull(state.openId, "abriu uma execução de outra data")
            startClosing(state)
            assertNotSame(source.starts[0].intent, source.starts[1].intent)
        }

    /** O `endofday.run` da execução criada chega com a releitura em voo: a lista relida por ele abre a da data. */
    @Test
    fun unknownOutcomeOpensTheRunOfTheDateWhenAnEventRereadsTheList() =
        runTest {
            source.startResult = { _, _ -> throw ApiError.Network(IOException("sem resposta em 60 s")) }
            val state = runsState()
            val slow = CompletableDeferred<Page<EndOfDayRun>>()
            source.heldRunPages += slow

            startClosing(state)
            source.runPages[null] =
                Page(listOf(eodRun(RUN_NEW, day(27), status = "RUNNING", trigger = "MANUAL"), eodRun()), null)
            source.emit(runEvent(RUN_NEW, 1))
            runCurrent()
            slow.complete(Page(listOf(eodRun()), null))
            runCurrent()

            assertEquals(RUN_NEW, state.openId, "a releitura pelo tópico perdeu a execução da data")
            assertEquals(RUN_NEW, state.shown().id)
        }

    @Test
    fun alreadyClosedOpensTheRunOfTheDate() =
        runTest {
            source.startResult = { _, _ -> throw refusal("END_OF_DAY_ALREADY_CLOSED") }
            val state = runsState()
            source.runPages[null] =
                Page(listOf(eodRun(RUN_NEW, day(27), status = "COMPLETED", trigger = "AUTOMATIC"), eodRun()), null)
            val lists = source.runsRequests.size

            startClosing(state)

            assertEquals("Esta data já foi fechada.", state.writeMessage)
            assertEquals(lists + 1, source.runsRequests.size, "não releu a lista")
            assertEquals(RUN_NEW, state.openId, "não abriu a execução da data")
            assertEquals(RUN_NEW, state.shown().id)
            assertEquals(1, source.starts.size)
        }

    /** A resposta do disparo abre o detalhe antes de a lista relida chegar com uma versão maior: o detalhe a segue. */
    @Test
    fun listReadAfterTheStartResponseBringsTheNewerVersionToTheDetail() =
        runTest {
            val write = CompletableDeferred<Unit>()
            source.heldWrites += write
            source.startResult =
                { date, _ -> eodRun(RUN_NEW, date, status = "RUNNING", trigger = "MANUAL", version = 3) }
            val state = runsState()
            startClosing(state)

            val eventPage = CompletableDeferred<Page<EndOfDayRun>>()
            val startPage = CompletableDeferred<Page<EndOfDayRun>>()
            source.heldRunPages += eventPage
            source.heldRunPages += startPage
            source.emit(runEvent(RUN_NEW, 4))
            runCurrent()
            write.complete(Unit)
            runCurrent()
            assertEquals(3, state.shown().version)

            val completed = eodRun(RUN_NEW, day(27), status = "COMPLETED", trigger = "MANUAL", version = 4)
            startPage.complete(Page(listOf(completed, eodRun()), null))
            runCurrent()
            eventPage.complete(Page(listOf(eodRun()), null))
            runCurrent()

            assertEquals(4, state.shown().version)
            assertTrue(state.shown().title.contains("Concluída"), state.shown().title)
            assertEquals(1, source.starts.size)
        }

    @Test
    fun runExistsWithoutRunIdRereadsTheRunOfTheDate() =
        runTest {
            source.startResult = { _, _ -> throw refusal("END_OF_DAY_RUN_EXISTS") }
            val state = runsState()
            source.runPages[null] =
                Page(listOf(eodRun(RUN_NEW, day(27), status = "FAILED", trigger = "MANUAL"), eodRun()), null)
            val lists = source.runsRequests.size

            startClosing(state)

            assertEquals("Já existe um fechamento em andamento ou com falha para esta data.", state.writeMessage)
            assertEquals(lists + 1, source.runsRequests.size)
            assertEquals(RUN_NEW, state.openId)
            assertEquals(1, source.starts.size)

            source.startResult = { _, _ -> throw refusal("END_OF_DAY_RUN_EXISTS", "runId" to RUN_OLD) }
            source.runsById[RUN_OLD] = eodRun(RUN_OLD, day(27), status = "RUNNING")
            startClosing(state)

            assertEquals(RUN_OLD, state.openId)
            assertEquals(RUN_OLD, state.shown().id)
            assertEquals(2, source.starts.size)
        }

    @Test
    fun dateMismatchShowsTheCurrentDate() =
        runTest {
            source.startResult = { _, _ ->
                throw refusal("END_OF_DAY_DATE_MISMATCH", "currentBusinessDate" to "2026-11-28")
            }
            val state = runsState()
            val reads = source.businessDayRequests

            startClosing(state)

            assertEquals(
                "A data informada não é a data operacional atual. Data operacional atual: 28/11/2026.",
                state.writeMessage,
            )
            assertEquals(reads + 3, source.businessDayRequests, "não releu a data depois da recusa")
            assertEquals(1, source.starts.size)

            source.startResult = { _, _ -> throw refusal("END_OF_DAY_DATE_MISMATCH") }
            startClosing(state)
            assertEquals("A data informada não é a data operacional atual.", state.writeMessage)

            source.startResult = { _, _ -> throw refusal("END_OF_DAY_ALREADY_CLOSED", "runId" to RUN_OLD) }
            startClosing(state)
            assertEquals("Esta data já foi fechada.", state.writeMessage)
            assertNull(state.openId)
        }

    @Test
    fun resumeOnlyForFailedRuns() =
        runTest {
            source.runPages[null] =
                Page(
                    listOf(
                        eodRun(RUN_NEW, day(27), status = "RUNNING"),
                        eodRun(RUN_OLD, day(26), status = "FAILED"),
                        eodRun(RUN_ID, day(25), status = "COMPLETED"),
                    ),
                    null,
                )
            val state = runsState()
            listOf(RUN_NEW, RUN_ID).forEach { id ->
                state.open(id)
                runCurrent()
                assertFalse(state.canResume, id)
                state.resume()
                runCurrent()
            }
            assertTrue(source.resumes.isEmpty(), "retomou uma execução que não falhou")

            state.open(RUN_OLD)
            runCurrent()
            assertTrue(state.canResume)
            source.resumeResult = { id, _ -> eodRun(id, day(26), status = "RUNNING", version = 2) }
            state.resume()
            runCurrent()

            assertEquals(listOf(RUN_OLD), source.resumes.map { it.target })
            assertNull(source.resumes.single().token)
            assertEquals(2, state.shown().version)
            assertTrue(state.shown().title.contains("Em andamento"), state.shown().title)
            assertFalse(state.canResume)
            assertTrue(state.lines()[1].text.contains("Em andamento"), state.lines()[1].text)

            val refusals =
                listOf(
                    "END_OF_DAY_RUN_IN_PROGRESS" to "Este fechamento já está sendo executado por outra pessoa.",
                    "END_OF_DAY_RUN_NOT_RESUMABLE" to "Este fechamento já foi concluído e não pode ser retomado.",
                )
            refusals.forEach { (code, message) ->
                givenFailedRunOpen(state)
                source.resumeResult = { _, _ -> throw refusal(code) }
                val reads = source.runRequests.size
                state.resume()
                runCurrent()
                assertEquals(message, state.writeMessage)
                assertTrue(source.runRequests.size > reads, "$code não releu a execução")
            }

            givenFailedRunOpen(state)
            source.resumeResult = { _, _ -> throw ApiError.Network(IOException("caiu")) }
            source.runsById[RUN_OLD] = eodRun(RUN_OLD, day(26), status = "RUNNING", version = 9)
            val reads = source.runRequests.size
            state.resume()
            runCurrent()
            assertEquals(UNCONFIRMED, state.writeMessage)
            assertTrue(source.runRequests.size > reads, "o resultado desconhecido não releu a execução")
            assertEquals(9, state.shown().version)
            assertEquals(RUN_OLD, state.openId)
            val intents = source.resumes.map { it.intent }
            assertEquals(intents.size, intents.toSet().size, "um clique em Retomar reusou a Intent")
        }

    /** A execução [RUN_OLD] de volta a `FAILED`, aberta. */
    private fun TestScope.givenFailedRunOpen(state: EndOfDayRunsState) {
        source.runsById[RUN_OLD] = eodRun(RUN_OLD, day(26), status = "FAILED", version = 5)
        state.closeDetail()
        state.open(RUN_OLD)
        runCurrent()
        assertTrue(state.canResume)
    }
}
