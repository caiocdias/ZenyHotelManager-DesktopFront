package com.zeny.desktop.app.reception

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import com.zeny.desktop.app.reservations.etResponse
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.ReservationDetailResponse
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Os botões novos do painel de detalhe: só existem com a ação, e cada um chama a sua. */
@OptIn(ExperimentalTestApi::class)
class ReservationDetailActionsTest {
    private val newTags = listOf("open-reservation-change", "open-reservation-confirm", "open-reservation-confirmation")

    private fun ComposeUiTest.panel(actions: DetailActions) =
        setContent {
            val scope = rememberCoroutineScope()
            val detail = remember { ReservationDetailState(FakeReceptionSource(), scope) }
            ZenyTheme { ReservationDetailPanel(detail, actions) }
        }

    @Test
    fun newButtonsOnlyWithActions() =
        runComposeUiTest {
            panel(DetailActions(onCheckIn = {}, onMove = {}, onUndo = {}, onCard = {}))
            waitForIdle()

            newTags.forEach { onNodeWithTag(it).assertDoesNotExist() }
            onNodeWithTag("open-check-in").assertExists()
            onNodeWithTag("open-room-move").assertExists()
            onNodeWithTag("open-undo-check-in").assertExists()
            onNodeWithTag("open-registration-card").assertExists()
        }

    @Test
    fun buttonsCallTheirActions() =
        runComposeUiTest {
            val calls = mutableListOf<String>()
            panel(
                DetailActions(
                    onChange = { calls += "change" },
                    onConfirmReservation = { calls += "confirm" },
                    onConfirmationPdf = { calls += "pdf" },
                ),
            )
            waitForIdle()

            onNodeWithText("Alterar").performClick()
            onNodeWithText("Confirmar reserva").performClick()
            onNodeWithText("Confirmação (PDF)").performClick()

            assertEquals(listOf("change", "confirm", "pdf"), calls)
            onNodeWithTag("open-reservation-change").assertExists()
            onNodeWithTag("open-reservation-confirm").assertExists()
            onNodeWithTag("open-reservation-confirmation").assertExists()
        }

    @Test
    fun shortDetailKeepsActionsReachableWithoutInventingPermissions() =
        checkShortDetailAfterReloadFailure(ApiError.Network(IOException("offline")))

    @Test
    fun longReloadErrorLeavesShortDetailReachable() {
        val message = List(30) { "Falha ao atualizar a reserva na etapa ${it + 1}." }.joinToString("\n")
        val error = ApiError.Problem(status = 500, code = null, detail = message, fieldErrors = emptyList())
        assertEquals(message, error.userMessage)
        checkShortDetailAfterReloadFailure(error)
    }

    @Suppress("LongMethod") // O cenário acompanha a mesma reserva da abertura até a releitura e o fechamento.
    private fun checkShortDetailAfterReloadFailure(reloadError: ApiError) =
        runSkikoComposeUiTest(size = Size(380f, 320f), density = Density(1f)) {
            val booking = etResponse()
            val reservation = booking.reservations.single()
            val id = reservation.id.toString()
            val maskedDocument = "CPF ***.***.***-34"
            val source =
                FakeReceptionSource().apply {
                    reservations[id] =
                        ReservationDetailResponse(
                            bookingCode = booking.code,
                            holderGuestId = booking.holderGuestId,
                            reservation = reservation,
                            restrictionAlerts = emptyList(),
                        )
                    holders[booking.holderGuestId.toString()] = HolderSummary("Titular fictício", maskedDocument)
                    ratePlans[reservation.ratePlanId.toString()] = "Balcão"
                }
            val calls = mutableListOf<String>()
            val actions =
                DetailActions(
                    onCheckIn = { calls += "open-check-in" },
                    onCheckOut = { calls += "check-out" },
                    onMove = { calls += "open-room-move" },
                    onUndo = { calls += "open-undo-check-in" },
                    onCard = { calls += "open-registration-card" },
                    onChange = { calls += "open-reservation-change" },
                    onConfirmReservation = { calls += "open-reservation-confirm" },
                    onConfirmationPdf = { calls += "open-reservation-confirmation" },
                    onCancel = { calls += "open-reservation-cancel" },
                    onFolio = { calls += "open-folio" },
                )
            lateinit var detail: ReservationDetailState
            setContent {
                val scope = rememberCoroutineScope()
                detail = remember { ReservationDetailState(source, scope) }
                ZenyTheme {
                    if (detail.openId != null) ReservationDetailPanel(detail, actions, focusCloseOnOpen = true)
                }
            }
            runOnIdle { detail.open(id) }

            val close = onNodeWithText("Fechar").assertIsDisplayed().assertIsFocused()
            val code = onNodeWithText(reservation.code).assertIsDisplayed()
            val status = onNodeWithText("Confirmada").assertIsDisplayed()
            val checkIn = onNodeWithTag("open-check-in").assertIsDisplayed().getBoundsInRoot()
            val checkOut = onNodeWithTag("check-out").assertIsDisplayed().getBoundsInRoot()
            assertEquals(checkIn.top, checkOut.top)
            assertTrue(checkIn.right < checkOut.left)
            onNodeWithTag("open-reservation-reactivate").assertDoesNotExist()

            val history = onNodeWithText("Histórico")
            history.performScrollTo().assertIsDisplayed()
            onNodeWithTag("open-check-in").assertIsNotDisplayed()
            runOnIdle {
                source.reservationError = reloadError
                detail.reload()
            }
            val errorBand = onNodeWithTag("detail-error").assertIsDisplayed()
            onNodeWithText(reloadError.userMessage).assertIsDisplayed()
            val retry = onNode(hasText("Tentar de novo") and hasAnyAncestor(hasTestTag("detail-error")))
            retry.assertIsDisplayed()

            close.assertIsFocused().performKeyInput { pressKey(Key.Tab) }
            val actionTags =
                listOf(
                    "open-check-in",
                    "check-out",
                    "open-room-move",
                    "open-undo-check-in",
                    "open-registration-card",
                    "open-reservation-change",
                    "open-reservation-confirm",
                    "open-reservation-confirmation",
                    "open-reservation-cancel",
                    "open-folio",
                )
            var focused = retry.assertIsFocused()
            for (tag in actionTags) {
                focused.performKeyInput { pressKey(Key.Tab) }
                focused = onNodeWithTag(tag).assertIsFocused().assertIsDisplayed()
                focused.performKeyInput { pressKey(Key.Enter) }
            }
            runOnIdle { assertEquals(actionTags, calls) }
            onNodeWithText(maskedDocument).performScrollTo().assertIsDisplayed()
            history.performScrollTo().assertIsDisplayed()
            errorBand.assertIsDisplayed()
            close.assertIsDisplayed()
            code.assertIsDisplayed()
            status.assertIsDisplayed()

            runOnIdle {
                assertEquals(listOf(id, id), source.reservationCalls)
                source.reservationError = null
            }
            close.performSemanticsAction(SemanticsActions.RequestFocus)
            close.assertIsFocused().performKeyInput { pressKey(Key.Tab) }
            retry.assertIsFocused().assertIsDisplayed().performKeyInput { pressKey(Key.Enter) }
            errorBand.assertDoesNotExist()
            runOnIdle { assertEquals(listOf(id, id, id), source.reservationCalls) }

            close.performSemanticsAction(SemanticsActions.RequestFocus)
            close.assertIsFocused().performKeyInput { pressKey(Key.Enter) }
            onNodeWithTag("reservation-detail").assertDoesNotExist()
        }
}
