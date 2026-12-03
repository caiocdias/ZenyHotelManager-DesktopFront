package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.CardAuthorizationSource
import com.zeny.desktop.app.folio.FOLIO_ID
import com.zeny.desktop.app.folio.FakeCardAuthorizationSource
import com.zeny.desktop.app.folio.FakeFolioSource
import com.zeny.desktop.app.folio.FakePaymentSource
import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.app.folio.FolioWiring
import com.zeny.desktop.app.folio.OTHER_FOLIO_ID
import com.zeny.desktop.app.folio.ReceiptRequestSource
import com.zeny.desktop.app.folio.cardAuthorizationOf
import com.zeny.desktop.app.folio.cardRequestOf
import com.zeny.desktop.app.folio.folioOf
import com.zeny.desktop.app.folio.paymentOf
import com.zeny.desktop.app.folio.receiptRequestOf
import com.zeny.desktop.app.folio.wiringOf
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.core.facade.CheckOutResult
import com.zeny.desktop.core.facade.LateCheckOutQuote
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.ReceiptRequestPage
import com.zeny.desktop.core.facade.ReceiptRequestStatus
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
            assertNull(state.settlement)
        }

    /** As cauções integradas de cada conta, em duas páginas: [first] na primeira, nada na segunda. */
    private fun cardsOf(
        log: MutableList<String>,
        first: (String) -> List<CardAuthorization> = { emptyList() },
    ): CardAuthorizationSource =
        object : CardAuthorizationSource by FakeCardAuthorizationSource() {
            override suspend fun page(
                folioId: String,
                cursor: String?,
            ): CardAuthorizationPage {
                log += "cards($folioId,$cursor)"
                return if (cursor ==
                    null
                ) {
                    CardAuthorizationPage(first(folioId), "c2")
                } else {
                    CardAuthorizationPage(emptyList(), null)
                }
            }
        }

    /** Os pedidos `RECORDED` de cada conta, em duas páginas: [first] na primeira, nada na segunda. */
    private fun receiptsOf(
        log: MutableList<String>,
        first: (String) -> List<ReceiptRequest> = { emptyList() },
    ): ReceiptRequestSource =
        object : ReceiptRequestSource by FakeReceiptRequestSource() {
            override suspend fun page(
                folioId: String,
                status: ReceiptRequestStatus?,
                cursor: String?,
            ): ReceiptRequestPage {
                log += "receipts($folioId,$status,$cursor)"
                return if (cursor ==
                    null
                ) {
                    ReceiptRequestPage(first(folioId), "r2")
                } else {
                    ReceiptRequestPage(emptyList(), null)
                }
            }
        }

    private fun detectingWiring(
        log: MutableList<String>,
        cards: CardAuthorizationSource,
        receipts: ReceiptRequestSource,
    ) = FolioWiring(
        foliosOf(log),
        setOf("billing.folios.read", "billing.payments.receive"),
        { null },
        null,
        null,
        payments = paymentsOf(log),
        receipts = receipts,
        cardAuthorizations = cards,
    )

    @Test
    fun withoutAnythingToSettleOnlyTheDetectionReadsAreNew() =
        runTest {
            val log = mutableListOf<String>()
            val source = sourceOf(log)
            // Caução já capturada e liberada e um cartão registrado não pedem acerto.
            val cards =
                cardsOf(log) {
                    listOf(cardAuthorizationOf(status = "CAPTURED"), cardAuthorizationOf(status = "RELEASED"))
                }
            val receipts = receiptsOf(log) { listOf(cardRequestOf(status = "RECORDED")) }
            val closings = mutableListOf<Pair<String?, Boolean>>()
            val state =
                CheckOutState(source, detectingWiring(log, cards, receipts), backgroundScope, RESERVATION) { n, r ->
                    closings += n to r
                }
            state.reload()
            runCurrent()
            assertNull(state.settlement)
            state.chargeLate = true
            state.conclude()
            runCurrent()
            state.receiveDue(B)
            assertNotNull(state.payment).confirm()
            runCurrent()
            state.conclude()
            runCurrent()

            val detection =
                listOf(A, B).flatMap {
                    listOf(
                        "cards($it,null)",
                        "cards($it,c2)",
                        "receipts($it,RECORDED,null)",
                        "receipts($it,RECORDED,r2)",
                    )
                }
            val reads = listOf("quote", "folios", "preAuthorizations($A)", "preAuthorizations($B)") + detection
            val fee = "checkOut(Money(amount=80.00))"
            assertEquals(reads + fee + "receive(Money(amount=50.00))" + reads + fee, log)
            assertTrue(source.settleCalls.isEmpty())
            assertNull(state.settlement)
            assertEquals(listOf<Pair<String?, Boolean>>("Check-out concluído." to true), closings)
        }

    @Test
    fun anAuthorizedCautionOrARecordedPixMakesTheSettlementStep() =
        runTest {
            val log = mutableListOf<String>()
            val pix =
                detectingWiring(log, cardsOf(log), receiptsOf(log) { listOf(receiptRequestOf(status = "RECORDED")) })
            val withPix = CheckOutState(sourceOf(log), pix, backgroundScope, RESERVATION) { _, _ -> }
            withPix.reload()
            runCurrent()
            assertNotNull(withPix.settlement)
            assertFalse(withPix.canConclude)

            val pending =
                detectingWiring(log, cardsOf(log) { listOf(cardAuthorizationOf(status = "PENDING")) }, receiptsOf(log))
            val withCard = CheckOutState(sourceOf(log), pending, backgroundScope, RESERVATION) { _, _ -> }
            withCard.reload()
            runCurrent()
            assertNotNull(withCard.settlement)
            assertFalse(withCard.canConclude)
        }

    @Test
    fun aFailingDetectionReadIsACheckFailure() =
        runTest {
            val log = mutableListOf<String>()
            val failing =
                object : CardAuthorizationSource by FakeCardAuthorizationSource() {
                    override suspend fun page(
                        folioId: String,
                        cursor: String?,
                    ): CardAuthorizationPage = throw IllegalStateException("fora do ar")
                }
            val state =
                CheckOutState(
                    sourceOf(log),
                    detectingWiring(log, failing, receiptsOf(log)),
                    backgroundScope,
                    RESERVATION,
                ) { _, _ -> }
            state.reload()
            runCurrent()
            assertEquals(CheckOutText.CHECK_FAILED, state.error)
            assertFalse(state.canConclude)
            assertNull(state.settlement)
        }
}
