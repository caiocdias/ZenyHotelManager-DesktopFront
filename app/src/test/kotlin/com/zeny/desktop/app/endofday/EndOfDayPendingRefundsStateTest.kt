package com.zeny.desktop.app.endofday

import com.zeny.desktop.app.shell.SessionUser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** As devoluções "a alocar" da aba "Pendências": a linha, o caminho para a conta e a aba igual à de antes sem elas. */
@OptIn(ExperimentalCoroutinesApi::class)
class EndOfDayPendingRefundsStateTest {
    private val source = FakeEndOfDaySource()

    private fun TestScope.pending(permissions: Set<String> = MANAGER): EndOfDayPendingView {
        val state = EndOfDayPendingState(source, backgroundScope, permissions, SessionUser(ME_ID, "Ana Souza"))
        runCurrent()
        return assertNotNull(state.view, "as pendências não chegaram")
    }

    @Test
    fun refundToAllocateShowsFolioAmountMethodAndConfirmation() =
        runTest {
            source.pending = pendingOf(refunds = listOf(refund()))

            val line = pending().refunds.single()

            assertEquals(
                "Conta $FOLIO_NUMBER · R$ 40,00 · Forma: Pix · Confirmada pelo provedor em: 27/11/2026 10:45",
                line.text,
            )
            assertEquals(FOLIO_ID, line.folioId)
            assertTrue(line.canOpenFolio)
        }

    @Test
    fun unknownMethodShowsOther() =
        runTest {
            source.pending = pendingOf(refunds = listOf(refund(method = "BOLETO")))

            assertTrue("Forma: Outro (BOLETO)" in pending().refunds.single().text)
        }

    @Test
    fun openFolioFollowsTheReadPermission() =
        runTest {
            source.pending = pendingOf(refunds = listOf(refund()))

            assertFalse(pending(setOf(PENDING_READ)).refunds.single().canOpenFolio)
        }

    @Test
    fun withoutRefundsTheOtherListsAreTheSameAndRefundsIsEmpty() =
        runTest {
            val lists = pending()

            assertTrue(lists.refunds.isEmpty())
            assertEquals(1, lists.folios.size)
            assertEquals(1, lists.shifts.size)
            assertEquals(1, lists.fnrh.size)
            assertEquals(1, lists.pix.size)
        }

    @Test
    fun lineToStringHidesNumbers() =
        runTest {
            source.pending = pendingOf(refunds = listOf(refund()))

            val text = pending().refunds.single().toString()

            assertFalse(FOLIO_NUMBER in text, text)
            assertFalse("40" in text, text)
        }
}
