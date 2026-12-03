package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.FOLIO_ID
import com.zeny.desktop.app.folio.FakeFolioSource
import com.zeny.desktop.app.folio.FakePaymentSource
import com.zeny.desktop.app.folio.OTHER_FOLIO_ID
import com.zeny.desktop.app.folio.folioOf
import com.zeny.desktop.app.folio.paymentOf
import com.zeny.desktop.app.folio.wiringOf
import com.zeny.desktop.core.facade.CheckOutResult
import com.zeny.desktop.core.facade.LateCheckOutQuote
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val RESERVATION = "20000000-0000-0000-0000-0000000000e1"
private val A = FOLIO_ID.toString()
private val B = OTHER_FOLIO_ID.toString()

/**
 * Caracterização do check-out de hoje (sem caução integrada e sem Pix `RECORDED`): as leituras e as escritas e a ordem
 * delas nas portas falsas. Deve ficar verde antes e depois do passo de acerto; o passo só acrescenta leituras de
 * detecção a este roteiro.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CheckOutUnchangedTest {
    private fun sourceOf(log: MutableList<String>) =
        FakeCheckOutSource().apply {
            quote = {
                log += "quote"
                LateCheckOutQuote("14:00", Money.parse("80.00"))
            }
            checkOut = { fee ->
                log += "checkOut($fee)"
                if (log.count { it.startsWith("checkOut") } == 1) {
                    CheckOutResult.BalanceDue(listOf(dueOf(B, "F-0002", "50.00")), Money.parse("50.00"))
                } else {
                    CheckOutResult.Done
                }
            }
        }

    private fun foliosOf(log: MutableList<String>) =
        FakeFolioSource().apply {
            byReservation = {
                log += "folios"
                listOf(folioOf(id = FOLIO_ID, balance = "0.00"), folioOf(id = OTHER_FOLIO_ID, balance = "50.00"))
            }
        }

    private fun paymentsOf(log: MutableList<String>) =
        FakePaymentSource().apply {
            preAuthorizations = {
                log += "preAuthorizations($it)"
                emptyList()
            }
            receive = {
                log += "receive(${it.amount})"
                paymentOf(amount = it.amount.toApi())
            }
        }

    @Test
    fun theWizardReadsAndWritesAsBefore() =
        runTest {
            val log = mutableListOf<String>()
            val source = sourceOf(log)
            val perms = setOf("billing.folios.read", "billing.payments.receive")
            val wiring = wiringOf(foliosOf(log), perms, payments = paymentsOf(log))
            val closings = mutableListOf<Pair<String?, Boolean>>()
            val state =
                CheckOutState(source, wiring, backgroundScope, RESERVATION) { notice, reload ->
                    closings += notice to reload
                }
            state.reload()
            runCurrent()
            state.chargeLate = true
            state.conclude()
            runCurrent()
            state.receiveDue(B)
            assertNotNull(state.payment).confirm()
            runCurrent()
            state.conclude()
            runCurrent()

            val reads = listOf("quote", "folios", "preAuthorizations($A)", "preAuthorizations($B)")
            val fee = "checkOut(Money(amount=80.00))"
            assertEquals(reads + fee + "receive(Money(amount=50.00))" + reads + fee, log)
            assertTrue(source.settleCalls.isEmpty())
            assertEquals(listOf<Pair<String?, Boolean>>("Check-out concluído." to true), closings)
            assertNull(state.latePosted)
            assertNull(state.retryLabel)
        }
}
