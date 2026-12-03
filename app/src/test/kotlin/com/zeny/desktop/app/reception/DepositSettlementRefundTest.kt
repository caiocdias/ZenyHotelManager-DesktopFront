package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.FOLIO_ID
import com.zeny.desktop.app.folio.paymentOf
import com.zeny.desktop.app.folio.refundRequestOf
import com.zeny.desktop.core.facade.CheckOutResult
import com.zeny.desktop.core.facade.FolioDue
import com.zeny.desktop.core.facade.RefundSuggestion
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private val PAYMENT_UUID = Uuid.parse(SETTLEMENT_PAYMENT)

/** A devolução sugerida do acerto abre o "Devolver pelo provedor" com o recebimento e o valor dela. */
@OptIn(ExperimentalCoroutinesApi::class)
class DepositSettlementRefundTest {
    private var rig: SettlementRig? = null

    @AfterTest
    fun cleanUp() {
        rig?.cleanUp()
    }

    private fun TestScope.settled(
        paymentListed: Boolean = true,
        withRefunds: Boolean = true,
    ): SettlementRig {
        val r = SettlementRig(backgroundScope, withRefunds = withRefunds).also { rig = it }
        r.payments.payments = {
            if (paymentListed) {
                listOf(paymentOf(id = PAYMENT_UUID, method = "PIX", amount = "100.00", refundable = "100.00"))
            } else {
                emptyList()
            }
        }
        r.source.settle = {
            settlementOf(suggestions = listOf(RefundSuggestion(SETTLEMENT_PAYMENT, Money.parse("20.00"))))
        }
        r.state.reload()
        runCurrent()
        r.settlement.settle()
        runCurrent()
        return r
    }

    private fun SettlementRig.suggestion() =
        settlement.lines
            .single()
            .items
            .filterIsInstance<SettlementItem.Suggestion>()
            .single()

    @Test
    fun theSuggestionOpensTheDialogWithThePaymentAndTheSuggestedAmount() =
        runTest {
            val r = settled()
            val dialog = assertNotNull(r.settlement.refund(r.suggestion()))
            assertEquals(dialog, r.settlement.refundDialog)
            assertEquals(SETTLEMENT_PAYMENT, dialog.payment.id)
            assertEquals("R$ 20,00", dialog.amount)
            // O reembolsável é o do recebimento, não o da sugestão.
            assertEquals("Reembolsável: R$ 100,00", dialog.refundable)
            assertNull(r.settlement.refund(r.suggestion()), "com um diálogo aberto, nada abre outro")
        }

    @Test
    fun aPaymentOutsideTheListSaysSoAndOpensNothing() =
        runTest {
            val r = settled(paymentListed = false)
            assertNull(r.settlement.refund(r.suggestion()))
            assertNull(r.settlement.refundDialog)
            assertEquals("Recebimento não encontrado; confira a conta.", r.settlement.note)
        }

    @Test
    fun withoutTheRefundPortTheSuggestionOpensNothing() =
        runTest {
            val r = settled(withRefunds = false)
            assertNull(r.settlement.refund(r.suggestion()))
        }

    @Test
    fun theRequestGoesThroughTheApprovalAndARecordedRefundRereadsTheSettlement() =
        runTest {
            val r = settled()
            val dialog = assertNotNull(r.settlement.refund(r.suggestion()))
            r.refunds.request = { _, _ -> refundRequestOf(paymentId = SETTLEMENT_PAYMENT, amount = "20.00") }
            dialog.reason = "Hóspede pagou a mais"
            dialog.confirm()
            runCurrent()

            assertEquals(listOf("asked"), r.approvals)
            assertEquals(
                Money.parse("20.00"),
                r.refunds.requestCalls
                    .single()
                    .input.amount,
            )
            assertEquals(1, r.source.settleCalls.size)

            r.refunds.get =
                { refundRequestOf(id = it, paymentId = SETTLEMENT_PAYMENT, amount = "20.00", status = "RECORDED") }
            r.source.settle = { settlementOf() }
            advanceTimeBy(5_000)
            runCurrent()

            assertEquals(2, r.source.settleCalls.size)
            assertNotEquals(
                r.source.settleCalls[0]
                    .intent.key,
                r.source.settleCalls[1]
                    .intent.key,
            )
            assertTrue(
                r.settlement.lines
                    .single()
                    .items
                    .isEmpty(),
            )
            assertTrue(r.settlement.done)
        }

    @Test
    fun anAwaitingRefundWithTheDialogClosedIsRereadUntilRecordedAndThenSettlesAgain() =
        runTest {
            val r = settled()
            val dialog = assertNotNull(r.settlement.refund(r.suggestion()))
            r.refunds.request = { _, _ ->
                refundRequestOf(paymentId = SETTLEMENT_PAYMENT, amount = "20.00", status = "AWAITING_REFUND")
            }
            r.refunds.get = {
                refundRequestOf(id = it, paymentId = SETTLEMENT_PAYMENT, amount = "20.00", status = "AWAITING_REFUND")
            }
            dialog.reason = "Hóspede pagou a mais"
            dialog.confirm()
            runCurrent()
            r.settlement.closeRefund()
            assertNull(r.settlement.refundDialog)
            assertNull(r.settlement.refund(r.suggestion()), "a sugestão pedida não abre outro diálogo")
            assertEquals("A devolução já foi pedida e aguarda o provedor.", r.settlement.note)

            advanceTimeBy(5_001)
            runCurrent()
            assertEquals(1, r.refunds.getCalls.size, "com o diálogo fechado, o acerto relê o pedido")
            assertFalse(r.settlement.done)
            assertFalse(r.state.canConclude)

            r.refunds.get =
                { refundRequestOf(id = it, paymentId = SETTLEMENT_PAYMENT, amount = "20.00", status = "RECORDED") }
            r.source.settle = { settlementOf() }
            advanceTimeBy(5_001)
            runCurrent()

            assertEquals(2, r.source.settleCalls.size, "a devolução feita relê o acerto")
            assertTrue(r.settlement.done)
            assertTrue(r.state.canConclude)
        }

    @Test
    fun anIgnoredSuggestionConcludesAndTheCheckOutIsCreditor() =
        runTest {
            val r = settled()
            assertTrue(r.settlement.done)
            assertTrue(r.state.canConclude)
            r.source.checkOut = {
                CheckOutResult.BalanceDue(
                    listOf(FolioDue(SETTLEMENT_FOLIO, "F-0001", Money.parse("-20.00"))),
                    Money.parse("-20.00"),
                )
            }
            r.state.conclude()
            runCurrent()

            assertEquals(1, r.source.calls.size)
            assertTrue(r.closings.isEmpty())
            val line = r.state.dueLines.single()
            assertTrue("Conta credora" in line.text, line.text)
            assertNull(line.receive, "conta credora não oferece Receber")
        }

    @Test
    fun theTypedReasonNeverShowsInToString() =
        runTest {
            val r = settled()
            val dialog = assertNotNull(r.settlement.refund(r.suggestion()))
            dialog.reason = "segredo-do-motivo"
            assertFalse("segredo-do-motivo" in dialog.toString())
            assertFalse("segredo-do-motivo" in r.settlement.toString())
            assertEquals(FOLIO_ID.toString(), SETTLEMENT_FOLIO)
        }
}
