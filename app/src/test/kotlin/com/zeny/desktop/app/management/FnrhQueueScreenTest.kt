package com.zeny.desktop.app.management

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.reception.FakeReceptionSource
import com.zeny.desktop.app.reception.ReservationDetailState
import com.zeny.desktop.core.facade.FnrhSubmissionPage
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class FnrhQueueScreenTest {
    private val source =
        FakeFnrhSource(
            pages =
                mapOf(
                    null to
                        FnrhSubmissionPage(
                            listOf(fnrhSubmission(1, "INVALID", errors = listOf("person.name" to "REQUIRED"))),
                            null,
                        ),
                ),
        )
    private val reception = FakeReceptionSource()

    private fun ComposeUiTest.screen(withDetail: Boolean) {
        setContent {
            val scope = rememberCoroutineScope()
            val state =
                remember { FnrhQueueState(source, scope, setOf(FNRH_SUBMISSIONS_READ, FNRH_SUBMISSIONS_MANAGE)) }
            val detail = remember { if (withDetail) ReservationDetailState(reception, scope) else null }
            DisposableEffect(state) { onDispose { state.close() } }
            ZenyTheme { FnrhQueueScreen(state, detail) }
        }
        waitForIdle()
    }

    @Test
    fun reservationCodeOpensTheDetailWithPermission() =
        runComposeUiTest {
            screen(withDetail = true)
            onNodeWithTag("fnrh-code-${fnrhId(1)}").assertDoesNotExist()
            onNodeWithTag("fnrh-open-${fnrhId(1)}").performClick()
            waitForIdle()
            onNodeWithTag("reservation-detail").assertExists()
            assertEquals(listOf(FNRH_RESERVATION_ID), reception.reservationCalls)
        }

    @Test
    fun withoutReservationReadTheCodeIsPlainText() =
        runComposeUiTest {
            screen(withDetail = false)
            onNodeWithTag("fnrh-open-${fnrhId(1)}").assertDoesNotExist()
            onNodeWithTag("fnrh-code-${fnrhId(1)}").assertTextEquals("Reserva R-1")
        }

    @Test
    fun showsStatusErrorsAndActions() =
        runComposeUiTest {
            screen(withDetail = false)
            onNodeWithTag("fnrh-state").assertTextEquals("Ligada")
            onNodeWithTag("fnrh-error-${fnrhId(1)}-0").assertTextEquals("Nome: obrigatório")
            onNodeWithTag("fnrh-retry-${fnrhId(1)}").performClick()
            waitForIdle()
            assertEquals(listOf(fnrhId(1)), source.retries)
            onNodeWithTag("fnrh-retry-${fnrhId(1)}").assertDoesNotExist()
        }
}
