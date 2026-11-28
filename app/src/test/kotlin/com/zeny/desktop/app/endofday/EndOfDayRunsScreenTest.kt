package com.zeny.desktop.app.endofday

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.CompletableDeferred
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A aba "Execuções" desenhada: a lista, "Carregar mais", o vazio, o detalhe, as pendências, "Tentar de novo", "Fechar
 * o dia" com a confirmação, "Retomar" e a falha da escrita.
 */
@OptIn(ExperimentalTestApi::class)
class EndOfDayRunsScreenTest {
    private val source = FakeEndOfDaySource()

    private fun ComposeUiTest.screen() {
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { EndOfDayRunsState(source, scope, MANAGER) }
            DisposableEffect(state) { onDispose { state.close() } }
            ZenyTheme { EndOfDayRunsScreen(state) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    @Test
    fun listLoadsMoreAndOpensTheDetail() =
        runComposeUiTest {
            source.runPages[null] = Page(listOf(eodRun(RUN_NEW, day(26))), "c2")
            source.runPages["c2"] = Page(listOf(eodRun(RUN_OLD, day(25), status = "FAILED")), null)
            source.runsById[RUN_OLD] =
                eodRun(
                    RUN_OLD,
                    day(25),
                    status = "FAILED",
                    steps = listOf(runStep("posting-daily-rates", 1), runStep("advance-business-date", 2, "FAILED")),
                )
            source.issuePages[RUN_OLD to null] = Page(listOf(runIssue("i-1")), "p2")
            source.issuePages[RUN_OLD to "p2"] = Page(listOf(runIssue("i-2", resolved = true)), null)
            screen()

            onNodeWithTag("eod-run-0").assertTextContains("26/11/2026 · Concluída", substring = true)
            onNodeWithTag("eod-runs-empty").assertDoesNotExist()
            click("eod-runs-more")
            onNodeWithTag("eod-run-1").assertTextContains("25/11/2026 · Com falha", substring = true)
            onNodeWithTag("eod-runs-more").assertDoesNotExist()

            click("eod-run-1")

            onNodeWithTag("eod-run-detail").assertExists()
            onNodeWithText(EndOfDayText.STEPS).assertExists()
            onNodeWithText(EndOfDayText.RUN_ISSUES).assertExists()
            onNodeWithTag("eod-step-0").assertTextContains("posting-daily-rates · Concluída", substring = true)
            onNodeWithTag("eod-step-1").assertTextContains("advance-business-date · Com falha", substring = true)
            onNodeWithTag("eod-issue-0").assertTextContains("CASHIER_SHIFT_OPEN · Turno T-7 aberto", substring = true)
            onNodeWithTag("eod-issues-empty").assertDoesNotExist()
            click("eod-issues-more")
            onNodeWithTag("eod-issue-1").assertTextContains("Resolvida", substring = true)
            onNodeWithTag("eod-issues-more").assertDoesNotExist()
            assertEquals(listOf(RUN_OLD to null, RUN_OLD to "p2"), source.issuesRequests)

            click("eod-run-detail-close")
            onNodeWithTag("eod-run-detail").assertDoesNotExist()
        }

    @Test
    fun emptyListShowsTheEmptyState() =
        runComposeUiTest {
            source.runPages[null] = Page(emptyList(), null)
            screen()

            onNodeWithTag("eod-runs-empty").assertTextEquals("Nenhum fechamento registrado.")
            onNodeWithTag("eod-runs-more").assertDoesNotExist()
        }

    @Test
    fun runWithoutIssuesShowsTheEmptyState() =
        runComposeUiTest {
            screen()

            click("eod-run-0")

            onNodeWithTag("eod-issues-empty").assertTextEquals("Nenhuma pendência neste fechamento.")
            onNodeWithTag("eod-issues-more").assertDoesNotExist()
        }

    @Test
    fun errorShowsRetryThatRereads() =
        runComposeUiTest {
            source.runsFailure = ApiError.Network(IOException("caiu"))
            screen()

            onNodeWithTag("eod-error").assertExists()
            source.runsFailure = null
            click("eod-retry")

            onNodeWithTag("eod-error").assertDoesNotExist()
            onNodeWithTag("eod-run-0").assertExists()
            assertEquals(2, source.runsRequests.size)
        }

    @Test
    fun startAsksConfirmationAndCancelSendsNothing() =
        runComposeUiTest {
            source.runPages[null] = Page(listOf(eodRun(RUN_NEW, day(27), status = "RUNNING")), null)
            screen()

            onNodeWithTag("eod-start").assertTextEquals("Fechar o dia")
            click("eod-start")
            onNodeWithTag("eod-confirm").assertExists()
            onNodeWithText("Fechar o dia 27/11/2026?", substring = true).assertExists()
            onNodeWithTag("eod-confirm-cancel").assertTextEquals("Cancelar").performClick()
            waitForIdle()
            onNodeWithTag("eod-confirm").assertDoesNotExist()
            assertEquals(0, source.starts.size)

            val hold = CompletableDeferred<Unit>()
            source.heldWrites += hold
            click("eod-start")
            onNodeWithTag("eod-confirm-ok").assertTextEquals("Fechar o dia").performClick()
            waitForIdle()
            onNodeWithTag("eod-confirm").assertDoesNotExist()
            onNodeWithTag("eod-start").assertIsNotEnabled()
            hold.complete(Unit)
            waitForIdle()

            onNodeWithTag("eod-start").assertIsEnabled()
            assertEquals(listOf("2026-11-27"), source.starts.map { it.target })
            onNodeWithTag("eod-run-detail").assertExists()
            onNodeWithTag("eod-write-error").assertDoesNotExist()
        }

    @Test
    fun resumeOnlyOnFailedRunAndRefusalShowsTheMessage() =
        runComposeUiTest {
            source.runPages[null] =
                Page(listOf(eodRun(RUN_NEW, day(27)), eodRun(RUN_OLD, day(26), status = "FAILED")), null)
            source.resumeResult = { _, _ ->
                throw ApiError.Problem(409, "END_OF_DAY_RUN_IN_PROGRESS", null, emptyList())
            }
            screen()

            click("eod-run-0")
            onNodeWithTag("eod-resume").assertDoesNotExist()
            click("eod-run-1")
            onNodeWithTag("eod-resume").assertTextEquals("Retomar")
            click("eod-resume")

            onNodeWithTag("eod-write-error")
                .assertTextEquals("Este fechamento já está sendo executado por outra pessoa.")
            assertEquals(listOf(RUN_OLD), source.resumes.map { it.target })
        }
}
