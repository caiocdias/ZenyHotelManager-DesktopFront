package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.FnrhSubmissionPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val QUEUE_MANAGE = setOf(FNRH_SUBMISSIONS_READ, FNRH_SUBMISSIONS_MANAGE)

/** Ataques à fila da FNRH: duplo disparo, 409 com outro código, ação em linha ausente. */
@OptIn(ExperimentalCoroutinesApi::class)
class FnrhQueueAtaqueTest {
    private fun TestScope.state(
        source: FakeFnrhSource,
        permissions: Set<String> = QUEUE_MANAGE,
    ) = FnrhQueueState(source, backgroundScope, permissions).also { runCurrent() }

    @Test
    fun doubleClickOnDismissSendsOneRequestAndRetryOnSameRowIsIgnored() =
        runTest {
            val source = FakeFnrhSource()
            source.gate = CompletableDeferred()
            val state = state(source)
            state.dismiss(fnrhId(1))
            state.dismiss(fnrhId(1))
            state.retry(fnrhId(1))
            runCurrent()
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.dismissals.size)
            assertEquals(0, source.retries.size)
        }

    @Test
    fun actionCanBeRepeatedAfterTheFirstFinishedWithFailure() =
        runTest {
            val source = FakeFnrhSource()
            source.actionFailure = ApiError.Problem(503, "FNRH_UNAVAILABLE", null, emptyList())
            val state = state(source)
            state.retry(fnrhId(1))
            runCurrent()
            state.retry(fnrhId(1))
            runCurrent()
            assertEquals(2, source.retries.size, "a trava solta depois da falha")
        }

    @Test
    fun conflictWithAnotherCodeShowsMessageButDoesNotCrashOrLeaveTheRowBusy() =
        runTest {
            val source = FakeFnrhSource()
            source.actionFailure = ApiError.Problem(409, "SOMETHING_ELSE", null, emptyList())
            val state = state(source)
            state.retry(fnrhId(1))
            runCurrent()
            assertTrue(!state.notice.isNullOrBlank())
            assertTrue(state.notice?.contains("SOMETHING_ELSE") == false, "código cru na tela")
            source.actionFailure = null
            state.retry(fnrhId(1))
            runCurrent()
            assertEquals(2, source.retries.size)
        }

    @Test
    fun actionOnUnknownIdSendsNothing() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.retry("nao-existe")
            state.dismiss("")
            runCurrent()
            assertTrue(source.retries.isEmpty() && source.dismissals.isEmpty())
        }

    @Test
    fun successfulActionClearsPreviousNotice() =
        runTest {
            val source = FakeFnrhSource()
            source.actionFailure = ApiError.Problem(409, "FNRH_SUBMISSION_NOT_RETRYABLE", null, emptyList())
            val state = state(source)
            state.retry(fnrhId(1))
            runCurrent()
            assertTrue(state.notice != null)
            source.actionFailure = null
            state.retry(fnrhId(1))
            runCurrent()
            assertNull(state.notice)
        }

    @Test
    fun reloadAfterConflictKeepsTheServerRowsNotTheStaleOnes() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            source.pages = mapOf(null to FnrhSubmissionPage(listOf(fnrhSubmission(2, status = "SENT")), null))
            source.actionFailure = ApiError.Problem(409, "FNRH_SUBMISSION_NOT_RETRYABLE", null, emptyList())
            state.retry(fnrhId(1))
            runCurrent()
            assertEquals(listOf(fnrhId(2)), state.rows.map { it.id })
            assertTrue(state.rows.none { it.canAct })
        }
}
