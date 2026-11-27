package com.zeny.desktop.app.endofday

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.folio.FakeFolioSource
import com.zeny.desktop.app.folio.FolioWiring
import com.zeny.desktop.app.reception.FakeReceptionSource
import com.zeny.desktop.app.reception.ReservationDetailState
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** A aba "Pendências" desenhada: as quatro seções, os vazios, as ligações, "Atualizar" e "Tentar de novo". */
@OptIn(ExperimentalTestApi::class)
class EndOfDayPendingScreenTest {
    private val source = FakeEndOfDaySource()
    private val folios = FakeFolioSource()
    private val reception = FakeReceptionSource()

    private fun ComposeUiTest.screen(
        permissions: Set<String> = MANAGER,
        withFolio: Boolean = true,
        withDetail: Boolean = true,
        onOpenShift: () -> Unit = {},
    ) {
        setContent {
            val scope = rememberCoroutineScope()
            val state =
                remember { EndOfDayPendingState(source, scope, permissions, SessionUser(ME_ID, "Ana Souza")) }
            val detail = remember { if (withDetail) ReservationDetailState(reception, scope) else null }
            val wiring = if (withFolio) FolioWiring(folios, permissions, { null }, null, null) else null
            DisposableEffect(state) { onDispose { state.close() } }
            ZenyTheme { EndOfDayPendingScreen(state, wiring, detail, onOpenShift) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    @Test
    fun showsTheFourSectionsWithTheirItems() =
        runComposeUiTest {
            screen()

            listOf("Contas com saldo", "Turnos de caixa abertos", "Envios à FNRH pendentes", "Pix a alocar")
                .forEach { onNodeWithText(it).assertExists() }
            onNodeWithTag("eod-pending-folio-0").assertTextContains("Saldo: R$ 320,50", substring = true)
            onNodeWithTag("eod-pending-shift-0").assertTextContains("Aberto em: 26/11/2026 07:15", substring = true)
            onNodeWithTag("eod-pending-fnrh-0")
                .assertTextContains("Última falha: Serviço indisponível", substring = true)
            onNodeWithTag("eod-pending-pix-0").assertTextContains("R$ 150,00", substring = true)
            listOf("folios", "shifts", "fnrh", "pix").forEach {
                onNodeWithTag("eod-pending-empty-$it").assertDoesNotExist()
            }
        }

    @Test
    fun emptyListsShowTheirEmptyState() =
        runComposeUiTest {
            source.pending = NOTHING_PENDING
            screen()

            onNodeWithTag("eod-pending-empty-folios").assertTextEquals("Nenhuma conta com saldo.")
            onNodeWithTag("eod-pending-empty-shifts").assertTextEquals("Nenhum turno de caixa aberto.")
            onNodeWithTag("eod-pending-empty-fnrh").assertTextEquals("Nenhum envio à FNRH pendente.")
            onNodeWithTag("eod-pending-empty-pix").assertTextEquals("Nenhum Pix a alocar.")
        }

    @Test
    fun openFolioOpensTheFolioFromBothLists() =
        runComposeUiTest {
            screen()

            click("eod-open-folio-0")
            onNodeWithTag("folio-panel").assertExists()
            assertEquals(listOf(FOLIO_ID), folios.folioCalls)
            onNodeWithTag("eod-folio-dialog-close").performClick()
            waitForIdle()
            onNodeWithTag("folio-panel").assertDoesNotExist()

            click("eod-open-folio-pix-0")
            onNodeWithTag("folio-panel").assertExists()
            assertEquals(listOf(FOLIO_ID, FOLIO_ID), folios.folioCalls)
        }

    @Test
    fun seeReservationOpensTheDetailFromBothLists() =
        runComposeUiTest {
            source.pending = pendingOf(fnrh = listOf(fnrh(), fnrh(code = null)))
            screen()

            click("eod-open-reservation-0")
            onNodeWithTag("reservation-detail").assertExists()
            assertEquals(listOf(RESERVATION_ID), reception.reservationCalls)

            click("eod-open-reservation-fnrh-0")
            assertEquals(listOf(RESERVATION_ID, RESERVATION_ID), reception.reservationCalls)
            onNodeWithTag("eod-open-reservation-fnrh-1").assertDoesNotExist()
        }

    @Test
    fun goToCashierCallsTheShortcutOnlyForTheOwnShift() =
        runComposeUiTest {
            var opened = 0
            source.pending = pendingOf(shifts = listOf(cashierShift(ME_ID), cashierShift(OTHER_OPERATOR)))
            screen(onOpenShift = { opened++ })

            click("eod-open-cashier-0")
            assertEquals(1, opened)
            onNodeWithTag("eod-open-cashier-1").assertDoesNotExist()
            onNodeWithTag("eod-pending-shift-1").assertExists()
        }

    @Test
    fun withoutPortsOrPermissionsTheItemsHaveNoButtons() =
        runComposeUiTest {
            screen(permissions = MANAGER, withFolio = false, withDetail = false)

            onNodeWithTag("eod-pending-folio-0").assertExists()
            listOf("eod-open-folio-0", "eod-open-folio-pix-0", "eod-open-reservation-0", "eod-open-reservation-fnrh-0")
                .forEach { onNodeWithTag(it).assertDoesNotExist() }
            onNodeWithTag("eod-open-cashier-0").assertExists()
        }

    @Test
    fun withoutPermissionsTheItemsHaveNoButtons() =
        runComposeUiTest {
            screen(permissions = setOf(PENDING_READ))

            onNodeWithTag("eod-pending-folio-0").assertExists()
            listOf(
                "eod-open-folio-0",
                "eod-open-folio-pix-0",
                "eod-open-reservation-0",
                "eod-open-reservation-fnrh-0",
                "eod-open-cashier-0",
            ).forEach { onNodeWithTag(it).assertDoesNotExist() }
        }

    @Test
    fun refreshRereads() =
        runComposeUiTest {
            screen()
            source.pending = NOTHING_PENDING

            click("eod-pending-refresh")

            assertEquals(2, source.pendingRequests)
            onNodeWithTag("eod-pending-empty-folios").assertExists()
        }

    @Test
    fun failureShowsTheMessageAndRetry() =
        runComposeUiTest {
            source.pendingFailure = ApiError.Network(java.io.IOException("caiu"))
            screen()

            onNodeWithTag("eod-pending-error").assertExists()
            onNodeWithTag("eod-pending-folio-0").assertDoesNotExist()
            source.pendingFailure = null
            click("eod-pending-retry")

            assertEquals(2, source.pendingRequests)
            onNodeWithTag("eod-pending-folio-0").assertExists()
        }
}
