package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.AUTHORIZATION_ID
import com.zeny.desktop.app.folio.CAPTURE_RECEIPT_ID
import com.zeny.desktop.app.folio.FOLIO_ID
import com.zeny.desktop.app.folio.FakeCardAuthorizationSource
import com.zeny.desktop.app.folio.FakeFolioSource
import com.zeny.desktop.app.folio.FakePaymentSource
import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.app.folio.FolioWiring
import com.zeny.desktop.app.folio.OTHER_FOLIO_ID
import com.zeny.desktop.app.folio.cardAuthorizationOf
import com.zeny.desktop.app.folio.cardRequestOf
import com.zeny.desktop.app.folio.folioOf
import com.zeny.desktop.app.folio.paymentOf
import com.zeny.desktop.app.folio.receiptRequestOf
import com.zeny.desktop.app.folio.refundRequestOf
import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.core.facade.CheckOutResult
import com.zeny.desktop.core.facade.DepositSettlementResult
import com.zeny.desktop.core.facade.LateCheckOutQuote
import com.zeny.desktop.core.facade.ReceiptRequestPage
import com.zeny.desktop.core.facade.RefundSuggestion
import com.zeny.desktop.core.facade.SettlementCapture
import com.zeny.desktop.core.facade.SettlementFolio
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private const val ATTACK_POLL = 5_000L
private val SMART_POS_CAPTURE =
    SettlementCapture(AUTHORIZATION_ID, CAPTURE_RECEIPT_ID, "SMART_POS", Money.parse("300.00"))

private fun fee(value: String) = Money.parse(value)

/** O assistente com uma conta de saldo zero, o late de R$ 80,00 oferecido e as portas de detecção dadas. */
private class AttackHarness(
    scope: CoroutineScope,
    cards: FakeCardAuthorizationSource? = defaultCards(),
    receipts: FakeReceiptRequestSource? = FakeReceiptRequestSource(),
    twoFolios: Boolean = false,
) {
    val source = FakeCheckOutSource().apply { quote = { LateCheckOutQuote("14:00", fee("80.00")) } }
    val receiptPort = receipts
    val wiring =
        FolioWiring(
            FakeFolioSource().apply {
                byReservation = {
                    listOfNotNull(
                        folioOf(id = FOLIO_ID, balance = "0.00"),
                        folioOf(id = OTHER_FOLIO_ID, balance = "0.00").takeIf { twoFolios },
                    )
                }
            },
            SETTLEMENT_PERMISSIONS,
            { null },
            null,
            null,
            payments = FakePaymentSource(),
            receipts = receipts,
            cardAuthorizations = cards,
        )
    val state = CheckOutState(source, wiring, scope, SETTLEMENT_RESERVATION) { _, _ -> }
    val settlement: DepositSettlementState get() = assertNotNull(state.settlement)

    companion object {
        fun defaultCards() =
            FakeCardAuthorizationSource().apply {
                page = { CardAuthorizationPage(listOf(cardAuthorizationOf()), null) }
            }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun TestScope.attackOpened(): AttackHarness {
    val h = AttackHarness(backgroundScope)
    h.state.reload()
    runCurrent()
    return h
}

/**
 * Ataque do testador à E13 (acerto da caução): o late do acerto e do check-out, as devoluções pedidas que ainda
 * aguardam o provedor, a resposta tardia do acerto e a detecção por todas as páginas e contas.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DepositSettlementAttackTest {
    private var rig: SettlementRig? = null

    @AfterTest
    fun cleanUp() {
        rig?.cleanUp()
    }

    /** O acerto com uma sugestão de R$ 20,00 do recebimento Pix e a devolução pedida, ainda `AWAITING_REFUND`. */
    private fun TestScope.refundAwaiting(): SettlementRig {
        val r = SettlementRig(backgroundScope).also { rig = it }
        val payment = Uuid.parse(SETTLEMENT_PAYMENT)
        r.payments.payments = {
            listOf(paymentOf(id = payment, method = "PIX", amount = "100.00", refundable = "100.00"))
        }
        r.source.settle = {
            settlementOf(suggestions = listOf(RefundSuggestion(SETTLEMENT_PAYMENT, fee("20.00"))))
        }
        r.state.reload()
        runCurrent()
        r.settlement.settle()
        runCurrent()
        val suggestion =
            r.settlement.lines
                .single()
                .items
                .filterIsInstance<SettlementItem.Suggestion>()
                .single()
        val dialog = assertNotNull(r.settlement.refund(suggestion))
        r.refunds.request = { _, _ ->
            refundRequestOf(paymentId = SETTLEMENT_PAYMENT, amount = "20.00", status = "AWAITING_REFUND")
        }
        r.refunds.get = { refundRequestOf(id = it, paymentId = SETTLEMENT_PAYMENT, amount = "20.00") }
        dialog.reason = "Hóspede pagou a mais"
        dialog.confirm()
        runCurrent()
        assertEquals(1, r.refunds.requestCalls.size, "a devolução foi pedida")
        return r
    }

    @Test
    fun aRequestedRefundStillAwaitingTheProviderHoldsConcludeWhileTheDialogIsOpen() =
        runTest {
            val r = refundAwaiting()
            assertNotNull(r.settlement.refundDialog)
            assertFalse(r.settlement.done, "devolução pedida em AWAITING_REFUND não deixa o acerto feito")
            assertFalse(r.state.canConclude)
        }

    @Test
    fun aRequestedRefundStillAwaitingTheProviderHoldsConcludeAfterTheDialogCloses() =
        runTest {
            val r = refundAwaiting()
            r.settlement.closeRefund()
            assertNull(r.settlement.refundDialog)
            assertFalse(r.settlement.done, "devolução pedida em AWAITING_REFUND não deixa o acerto feito")
            assertFalse(r.state.canConclude)
            r.state.conclude()
            runCurrent()
            assertTrue(r.source.calls.isEmpty(), "nenhum check-out com a devolução aguardando o provedor")
        }

    @Test
    fun aSuggestionAlreadyRequestedAndAwaitingDoesNotOpenAnotherRefund() =
        runTest {
            val r = refundAwaiting()
            r.settlement.closeRefund()
            val suggestion =
                r.settlement.lines
                    .single()
                    .items
                    .filterIsInstance<SettlementItem.Suggestion>()
                    .single()
            assertNull(r.settlement.refund(suggestion), "a sugestão já pedida não abre outra devolução")
            assertNull(r.settlement.refundDialog)
        }

    @Test
    fun aSettlementAnswerArrivingAfterTheWizardClosesChangesNothing() =
        runTest {
            val h = attackOpened()
            val gate = CompletableDeferred<Unit>()
            h.source.settle = {
                gate.await()
                DepositSettlementResult.Settled(
                    listOf(
                        SettlementFolio(
                            SETTLEMENT_FOLIO,
                            "F-0001",
                            fee("0.00"),
                            listOf(SMART_POS_CAPTURE),
                            emptyList(),
                            emptyList(),
                            fee("0.00"),
                        ),
                    ),
                    latePosted = false,
                )
            }
            val settlement = h.settlement
            settlement.settle()
            runCurrent()
            assertEquals(1, h.source.settleCalls.size)
            h.state.close()
            gate.complete(Unit)
            runCurrent()
            assertTrue(settlement.lines.isEmpty(), "a resposta tardia não mostra linhas")
            advanceTimeBy(3 * ATTACK_POLL)
            runCurrent()
            assertTrue(
                assertNotNull(h.receiptPort).getCalls.isEmpty(),
                "nenhuma releitura depois de fechar",
            )
        }

    @Test
    fun lateAlreadyPostedOnSettleAgainMakesThePostedFeeTheCheckOutFee() =
        runTest {
            val h = attackOpened()
            h.state.chargeLate = true
            h.source.settle = { settlementOf(captures = listOf(SMART_POS_CAPTURE)) }
            h.settlement.settle()
            runCurrent()
            assertNotNull(h.receiptPort).get = { cardRequestOf(id = CAPTURE_RECEIPT_ID, chargeStatus = "FAILED") }
            advanceTimeBy(ATTACK_POLL)
            runCurrent()
            assertTrue(h.settlement.canSettle, "captura recusada oferece \"Acertar de novo\"")

            h.source.settle = { DepositSettlementResult.LateAlreadyPosted(fee("50.00")) }
            h.settlement.settle()
            runCurrent()
            assertEquals("A saída tardia já foi lançada: R\$ 50,00.", h.settlement.postedFee)

            h.source.settle = { settlementOf() }
            h.settlement.retryWithPostedFee()
            runCurrent()
            assertEquals(
                listOf(fee("80.00"), fee("80.00"), fee("50.00")),
                h.source.settleCalls.map { it.lateFee },
            )
            val keys = h.source.settleCalls.map { it.intent.key }
            assertEquals(3, keys.distinct().size, "cada intenção tem chave nova")
            assertTrue(h.state.canConclude)
            h.state.conclude()
            runCurrent()
            assertEquals(listOf(fee("50.00")), h.source.calls.map { it.lateFee })
        }

    @Test
    fun aDoubleClickOnSettleSendsOnlyOneSettlement() =
        runTest {
            val h = attackOpened()
            val gate = CompletableDeferred<Unit>()
            h.source.settle = {
                gate.await()
                settlementOf()
            }
            h.settlement.settle()
            h.settlement.settle()
            runCurrent()
            h.settlement.settle()
            gate.complete(Unit)
            runCurrent()
            assertEquals(1, h.source.settleCalls.size)
        }

    @Test
    fun aCheckOutWithUnknownResultAfterTheSettlementRepeatsTheSettledFeeWithTheSameKey() =
        runTest {
            val h = attackOpened()
            h.state.chargeLate = true
            h.source.settle = { settlementOf() }
            h.settlement.settle()
            runCurrent()
            h.source.checkOut = { throw IOException("rede") }
            h.state.conclude()
            runCurrent()
            h.state.chargeLate = false
            h.state.folioClosed()
            runCurrent()
            h.source.checkOut = { CheckOutResult.Done }
            h.state.conclude()
            runCurrent()
            assertEquals(listOf(fee("80.00"), fee("80.00")), h.source.calls.map { it.lateFee })
            val keys = h.source.calls.map { it.intent.key }
            assertEquals(1, keys.distinct().size, "a repetição reaproveita a chave")
        }

    @Test
    fun aCautionFoundOnlyOnTheFirstPageStillMakesTheSettlementStep() =
        runTest {
            val cards =
                FakeCardAuthorizationSource().apply {
                    page = { cursor ->
                        if (cursor == null) {
                            CardAuthorizationPage(listOf(cardAuthorizationOf(status = "AUTHORIZED")), "c2")
                        } else {
                            CardAuthorizationPage(listOf(cardAuthorizationOf(status = "CAPTURED")), null)
                        }
                    }
                }
            val h = AttackHarness(backgroundScope, cards = cards)
            h.state.reload()
            runCurrent()
            assertEquals(2, cards.pageCalls, "as duas páginas são lidas")
            assertNotNull(h.state.settlement, "a caução da primeira página pede o acerto")
            assertFalse(h.state.canConclude)
        }

    @Test
    fun aRecordedPixFoundOnlyOnTheFirstPageStillMakesTheSettlementStep() =
        runTest {
            val receipts =
                FakeReceiptRequestSource().apply {
                    page = { _, cursor ->
                        if (cursor == null) {
                            ReceiptRequestPage(listOf(receiptRequestOf(status = "RECORDED")), "r2")
                        } else {
                            ReceiptRequestPage(listOf(cardRequestOf(status = "RECORDED")), null)
                        }
                    }
                }
            val emptyCards = FakeCardAuthorizationSource()
            val h = AttackHarness(backgroundScope, cards = emptyCards, receipts = receipts)
            h.state.reload()
            runCurrent()
            assertNotNull(h.state.settlement, "o Pix RECORDED da primeira página pede o acerto")
        }

    @Test
    fun aCautionOnlyOnTheSecondFolioStillMakesTheSettlementStep() =
        runTest {
            var calls = 0
            val cards =
                FakeCardAuthorizationSource().apply {
                    page = {
                        calls++
                        val items = if (calls == 1) emptyList() else listOf(cardAuthorizationOf(status = "PENDING"))
                        CardAuthorizationPage(items, null)
                    }
                }
            val h = AttackHarness(backgroundScope, cards = cards, twoFolios = true)
            h.state.reload()
            runCurrent()
            assertEquals(2, calls, "uma leitura por conta")
            assertNotNull(h.state.settlement, "a caução da segunda conta pede o acerto")
        }

    @Test
    fun onlyTheCardPortWiredStillDetectsAndSettles() =
        runTest {
            val h = AttackHarness(backgroundScope, receipts = null)
            h.state.reload()
            runCurrent()
            assertNotNull(h.state.settlement)
            h.source.settle = { settlementOf() }
            h.settlement.settle()
            runCurrent()
            assertTrue(h.settlement.done)
            assertTrue(h.state.canConclude)
        }
}
