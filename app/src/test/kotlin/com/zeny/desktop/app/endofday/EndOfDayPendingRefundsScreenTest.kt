package com.zeny.desktop.app.endofday

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.folio.FakeFolioSource
import com.zeny.desktop.app.folio.FolioWiring
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** A seção "Devoluções a alocar" da aba "Pendências": só com devoluções, e a ligação para a conta. */
@OptIn(ExperimentalTestApi::class)
class EndOfDayPendingRefundsScreenTest {
    private val source = FakeEndOfDaySource()
    private val folios = FakeFolioSource()

    private fun ComposeUiTest.screen() {
        setContent {
            val scope = rememberCoroutineScope()
            val state =
                remember { EndOfDayPendingState(source, scope, MANAGER, SessionUser(ME_ID, "Ana Souza")) }
            val wiring = FolioWiring(folios, MANAGER, { null }, null, null)
            DisposableEffect(state) { onDispose { state.close() } }
            ZenyTheme { EndOfDayPendingScreen(state, wiring, null, {}) }
        }
        waitForIdle()
    }

    @Test
    fun showsTheRefundSectionWithItsLine() =
        runComposeUiTest {
            source.pending = pendingOf(refunds = listOf(refund()))
            screen()

            onNodeWithText("Devoluções a alocar").assertExists()
            onNodeWithTag("eod-pending-refund-0").assertTextContains("R$ 40,00", substring = true)
        }

    @Test
    fun openFolioOpensTheAccount() =
        runComposeUiTest {
            source.pending = pendingOf(refunds = listOf(refund()))
            screen()

            onNodeWithTag("eod-open-folio-refund-0").performScrollTo().performClick()
            waitForIdle()

            onNodeWithTag("folio-panel").assertExists()
            assertEquals(listOf(FOLIO_ID), folios.folioCalls)
        }

    @Test
    fun withoutRefundsThereIsNoSectionAndTheOthersStay() =
        runComposeUiTest {
            screen()

            onNodeWithText("Devoluções a alocar").assertDoesNotExist()
            onNodeWithTag("eod-pending-refund-0").assertDoesNotExist()
            listOf("Contas com saldo", "Turnos de caixa abertos", "Envios à FNRH pendentes", "Pix a alocar")
                .forEach { onNodeWithText(it).assertExists() }
        }
}
