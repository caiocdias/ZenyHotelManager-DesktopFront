package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.AUTHORIZATION_ID
import com.zeny.desktop.app.folio.CAPTURE_RECEIPT_ID
import com.zeny.desktop.app.folio.FOLIO_ID
import com.zeny.desktop.app.folio.FakeCardAuthorizationSource
import com.zeny.desktop.app.folio.FakeFolioSource
import com.zeny.desktop.app.folio.FakePaymentSource
import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.app.folio.FolioWiring
import com.zeny.desktop.app.folio.cardAuthorizationOf
import com.zeny.desktop.app.folio.cardRequestOf
import com.zeny.desktop.app.folio.folioOf
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.core.facade.CheckOutResult
import com.zeny.desktop.core.facade.DepositSettlementResult
import com.zeny.desktop.core.facade.LateCheckOutQuote
import com.zeny.desktop.core.facade.RefundSuggestion
import com.zeny.desktop.core.facade.SettlementCapture
import com.zeny.desktop.core.facade.SettlementFolio
import com.zeny.desktop.core.facade.SettlementRelease
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val RESERVATION = "20000000-0000-0000-0000-0000000000e1"
private const val RELEASE_ID = "50000000-0000-0000-0000-0000000000b2"
private const val PAYMENT_ID = "70000000-0000-0000-0000-0000000000d1"
private const val POLL = 5_000L
private val A = FOLIO_ID.toString()
private val RECEIVE = setOf("billing.folios.read", "billing.payments.receive")

private fun money(value: String) = Money.parse(value)

private fun problem(
    status: Int,
    code: String,
) = ApiError.Problem(status, code, null, emptyList())

/** O acerto de uma conta só, com as capturas, as liberações e as sugestões dadas. */
private fun settledOf(
    captures: List<SettlementCapture> = emptyList(),
    releases: List<SettlementRelease> = emptyList(),
    suggestions: List<RefundSuggestion> = emptyList(),
    remaining: String = "0.00",
) = DepositSettlementResult.Settled(
    listOf(SettlementFolio(A, "F-0001", money("0.00"), captures, releases, suggestions, money(remaining))),
    latePosted = true,
)

private val SMART_CAPTURE = SettlementCapture(AUTHORIZATION_ID, CAPTURE_RECEIPT_ID, "SMART_POS", money("300.00"))
private val SMART_RELEASE = SettlementRelease(RELEASE_ID, "SMART_POS", "SERVER_RELEASE")

/** O assistente com uma conta de saldo zero, uma caução Smart POS autorizada e o late de R$ 80,00 oferecido. */
private class Harness(
    scope: CoroutineScope,
    permissions: Set<String> = RECEIVE,
) {
    val source =
        FakeCheckOutSource().apply {
            quote = { LateCheckOutQuote("14:00", fee) }
        }
    var fee = money("80.00")
    val cards =
        FakeCardAuthorizationSource().apply {
            page = { CardAuthorizationPage(listOf(cardAuthorizationOf()), null) }
        }
    val receipts = FakeReceiptRequestSource()
    val closings = mutableListOf<Pair<String?, Boolean>>()
    var shiftOpened = 0
    val wiring =
        FolioWiring(
            FakeFolioSource().apply { byReservation = { listOf(folioOf(id = FOLIO_ID, balance = "0.00")) } },
            permissions,
            { null },
            null,
            null,
            payments = FakePaymentSource(),
            openShift = { shiftOpened++ },
            receipts = receipts,
            cardAuthorizations = cards,
        )
    val state = CheckOutState(source, wiring, scope, RESERVATION) { notice, reload -> closings += notice to reload }
    val settlement: DepositSettlementState get() = assertNotNull(state.settlement)
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun TestScope.opened(permissions: Set<String> = RECEIVE): Harness {
    val harness = Harness(backgroundScope, permissions)
    harness.state.reload()
    runCurrent()
    return harness
}

@OptIn(ExperimentalCoroutinesApi::class)
class DepositSettlementStateTest {
    @Test
    fun smartPosSettlesWithTheBoxFeePollsUntilConfirmedAndConcludesWithTheSameFee() =
        runTest {
            val h = opened()
            val settlement = h.settlement
            assertEquals(DepositSettlementText.WARNING, settlement.warning)
            assertFalse(h.state.canConclude)
            h.state.chargeLate = true
            assertTrue(settlement.canSettle)
            h.source.settle = { settledOf(listOf(SMART_CAPTURE), listOf(SMART_RELEASE)) }
            settlement.settle()
            runCurrent()

            assertEquals(listOf(money("80.00")), h.source.settleCalls.map { it.lateFee })
            val line = settlement.lines.single()
            assertEquals("F-0001", line.number)
            assertTrue(line.items.all { it.pending })
            assertFalse(settlement.done)
            assertFalse(h.state.canConclude)

            h.receipts.get = { cardRequestOf(id = CAPTURE_RECEIPT_ID, status = "AWAITING_PAYMENT") }
            h.cards.get = { cardAuthorizationOf(id = it, releaseStatus = "SENT") }
            advanceTimeBy(POLL)
            runCurrent()
            assertEquals(listOf(CAPTURE_RECEIPT_ID), h.receipts.getCalls)
            assertEquals(listOf(RELEASE_ID), h.cards.getCalls)
            assertFalse(settlement.done)

            h.receipts.get = { cardRequestOf(id = CAPTURE_RECEIPT_ID, status = "RECORDED", chargeStatus = "SUCCEEDED") }
            h.cards.get = { cardAuthorizationOf(id = it, status = "RELEASED") }
            advanceTimeBy(POLL)
            runCurrent()
            assertTrue(settlement.done)
            assertTrue(
                settlement.lines
                    .single()
                    .items
                    .none { it.pending },
            )
            assertNull(settlement.blockedReason)

            // Tudo confirmado: a releitura para.
            advanceTimeBy(3 * POLL)
            runCurrent()
            assertEquals(2, h.receipts.getCalls.size)

            // A caixa não muda depois do acerto, nem com a cotação nova.
            h.fee = money("95.00")
            h.state.folioClosed()
            runCurrent()
            h.state.chargeLate = false
            assertTrue(h.state.lateLocked)
            assertTrue(h.state.canConclude)
            h.state.conclude()
            runCurrent()
            assertEquals(listOf(money("80.00")), h.source.calls.map { it.lateFee })
            assertEquals(listOf<Pair<String?, Boolean>>(CheckOutText.DONE to true), h.closings)
        }

    @Test
    fun settledWithoutLateKeepsTheCheckOutWithoutLate() =
        runTest {
            val h = opened()
            h.settlement.settle()
            runCurrent()
            assertEquals(listOf<Money?>(null), h.source.settleCalls.map { it.lateFee })
            assertTrue(h.settlement.done)
            h.state.chargeLate = true
            assertFalse(h.state.chargeLate)
            h.state.conclude()
            runCurrent()
            assertEquals(listOf<Money?>(null), h.source.calls.map { it.lateFee })
        }

    @Test
    fun inProgressShowsWaitingDoesNotConcludeAndTheRepeatUsesANewKey() =
        runTest {
            val h = opened()
            h.source.settle = {
                DepositSettlementResult.InProgress(
                    listOf(AUTHORIZATION_ID, RELEASE_ID),
                    listOf(CAPTURE_RECEIPT_ID),
                    emptyList(),
                )
            }
            h.settlement.settle()
            runCurrent()
            assertEquals(
                listOf("2 cauções no terminal aguardando", "1 pedido de recebimento aguardando"),
                h.settlement.waiting,
            )
            assertFalse(h.settlement.done)
            assertFalse(h.state.canConclude)
            assertFalse(h.state.lateLocked)

            h.source.settle = { settledOf() }
            h.settlement.settle()
            runCurrent()
            val keys = h.source.settleCalls.map { it.intent.key }
            assertEquals(2, keys.size)
            assertNotEquals(keys[0], keys[1])
            assertNull(h.settlement.waiting)
            assertTrue(h.settlement.done)
            assertTrue(h.state.canConclude)
        }

    @Test
    fun feeChangedDoesNotLockTheBoxAndTheRepeatTakesTheRereadValue() =
        runTest {
            val h = opened()
            h.state.chargeLate = true
            h.source.settle = { throw problem(409, "EARLY_LATE_FEE_CHANGED") }
            h.fee = money("90.00")
            h.settlement.settle()
            runCurrent()
            assertEquals(ErrorCatalog.userMessage(409, "EARLY_LATE_FEE_CHANGED", null), h.settlement.message)
            assertEquals(2, h.source.quoteCalls)
            assertFalse(h.state.lateLocked)
            assertTrue(h.state.chargeLate)

            h.source.settle = { settledOf() }
            h.settlement.settle()
            runCurrent()
            assertEquals(listOf(money("80.00"), money("90.00")), h.source.settleCalls.map { it.lateFee })
            assertNotEquals(
                h.source.settleCalls[0]
                    .intent.key,
                h.source.settleCalls[1]
                    .intent.key,
            )
        }

    @Test
    fun rereadsAfterFolioClosedOrReceivedKeepTheSettlementAndItsLines() =
        runTest {
            val h = opened()
            val first = h.settlement
            h.source.settle = { settledOf(listOf(SMART_CAPTURE)) }
            first.settle()
            runCurrent()
            val lines = first.lines
            h.state.folioClosed()
            runCurrent()
            h.state.reload()
            runCurrent()
            assertSame(first, h.state.settlement)
            assertEquals(lines, first.lines)
        }

    @Test
    fun networkErrorRepeatReusesTheKeyAndTheFee() =
        runTest {
            val h = opened()
            h.state.chargeLate = true
            h.source.settle = { throw IOException("rede") }
            h.settlement.settle()
            runCurrent()
            assertTrue(h.settlement.unconfirmed)
            assertTrue(h.state.lateLocked)
            h.state.chargeLate = false
            assertTrue(h.state.chargeLate)

            h.fee = money("90.00")
            h.state.folioClosed()
            runCurrent()
            h.source.settle = { settledOf() }
            h.settlement.settle()
            runCurrent()
            assertEquals(listOf(money("80.00"), money("80.00")), h.source.settleCalls.map { it.lateFee })
            assertEquals(
                h.source.settleCalls[0]
                    .intent.key,
                h.source.settleCalls[1]
                    .intent.key,
            )

            h.state.chargeLate = false
            h.state.conclude()
            runCurrent()
            assertEquals(listOf(money("80.00")), h.source.calls.map { it.lateFee })
        }

    @Test
    fun lateAlreadyPostedRepeatsWithThePostedFee() =
        runTest {
            val h = opened()
            h.state.chargeLate = true
            h.source.settle = { DepositSettlementResult.LateAlreadyPosted(money("50.00")) }
            h.settlement.settle()
            runCurrent()
            assertEquals("A saída tardia já foi lançada: R\$ 50,00.", h.settlement.postedFee)
            assertEquals("Repetir com R\$ 50,00", h.settlement.retryLabel)
            assertFalse(h.state.lateLocked)

            h.source.settle = { settledOf() }
            h.settlement.retryWithPostedFee()
            runCurrent()
            assertEquals(listOf(money("80.00"), money("50.00")), h.source.settleCalls.map { it.lateFee })
            assertNotEquals(
                h.source.settleCalls[0]
                    .intent.key,
                h.source.settleCalls[1]
                    .intent.key,
            )
            assertNull(h.settlement.postedFee)
            h.state.conclude()
            runCurrent()
            assertEquals(listOf(money("50.00")), h.source.calls.map { it.lateFee })
        }

    @Test
    fun zeroPostedFeeRepeatsWithoutLate() =
        runTest {
            val h = opened()
            h.state.chargeLate = true
            h.source.settle = { DepositSettlementResult.LateAlreadyPosted(money("0.00")) }
            h.settlement.settle()
            runCurrent()
            h.source.settle = { settledOf() }
            h.settlement.retryWithPostedFee()
            runCurrent()
            assertEquals(listOf(money("80.00"), null), h.source.settleCalls.map { it.lateFee })
            h.state.conclude()
            runCurrent()
            assertEquals(listOf<Money?>(null), h.source.calls.map { it.lateFee })
        }

    @Test
    fun aSecondLateAlreadyPostedShowsTheCatalogTextWithoutRepeat() =
        runTest {
            val h = opened()
            h.source.settle = { DepositSettlementResult.LateAlreadyPosted(money("50.00")) }
            h.settlement.settle()
            runCurrent()
            h.settlement.retryWithPostedFee()
            runCurrent()
            assertNull(h.settlement.postedFee)
            assertNull(h.settlement.retryLabel)
            assertEquals(ErrorCatalog.userMessage(409, "LATE_CHECK_OUT_ALREADY_POSTED", null), h.settlement.message)
        }

    @Test
    fun checkOutLateAlreadyPostedAfterTheSettlementRepeatsWithThePostedFee() =
        runTest {
            val h = opened()
            h.state.chargeLate = true
            h.settlement.settle()
            runCurrent()
            h.source.checkOut = { CheckOutResult.LateAlreadyPosted(money("0.00")) }
            h.state.conclude()
            runCurrent()
            assertEquals("A saída tardia já foi lançada: R\$ 0,00.", h.state.latePosted)
            h.source.checkOut = { CheckOutResult.Done }
            h.state.retryWithPostedFee()
            runCurrent()
            assertEquals(listOf(money("80.00"), null), h.source.calls.map { it.lateFee })
        }

    @Test
    fun reopenedWithAPendingCaptureGetsInProgressAndWritesNothingElse() =
        runTest {
            val h = Harness(backgroundScope)
            h.cards.page = {
                CardAuthorizationPage(listOf(cardAuthorizationOf(captureReceiptRequestId = CAPTURE_RECEIPT_ID)), null)
            }
            h.state.reload()
            runCurrent()
            h.source.settle = {
                DepositSettlementResult.InProgress(listOf(AUTHORIZATION_ID), listOf(CAPTURE_RECEIPT_ID), emptyList())
            }
            h.settlement.settle()
            runCurrent()
            assertEquals(
                listOf("1 caução no terminal aguardando", "1 pedido de recebimento aguardando"),
                h.settlement.waiting,
            )
            advanceTimeBy(3 * POLL)
            runCurrent()
            assertEquals(1, h.source.settleCalls.size)
            assertTrue(h.source.calls.isEmpty())
            assertTrue(h.cards.captureCalls.isEmpty())
            assertTrue(h.cards.releaseCalls.isEmpty())
            assertTrue(h.cards.requestCalls.isEmpty())
            assertTrue(h.receipts.requestCalls.isEmpty())
            assertTrue(h.receipts.cardCalls.isEmpty())
            assertTrue(h.receipts.allocateCalls.isEmpty())
        }

    @Test
    fun withoutReceivePermissionTheStepAsksSomeoneElseAndBlocksConclude() =
        runTest {
            val h = opened(setOf("billing.folios.read"))
            assertEquals(DepositSettlementText.ASK_RECEIVER, h.settlement.blockedReason)
            assertFalse(h.settlement.canSettle)
            h.settlement.settle()
            runCurrent()
            assertTrue(h.source.settleCalls.isEmpty())
            assertFalse(h.state.canConclude)
        }

    @Test
    fun shiftRequiredOffersOpenShift() =
        runTest {
            val h = opened()
            h.source.settle = { throw problem(422, "CASHIER_SHIFT_REQUIRED") }
            h.settlement.settle()
            runCurrent()
            assertEquals(ErrorCatalog.userMessage(422, "CASHIER_SHIFT_REQUIRED", null), h.settlement.message)
            assertTrue(h.settlement.offersOpenShift)
            h.settlement.openShift()
            assertEquals(1, h.shiftOpened)
            assertEquals(1, h.closings.size)
        }

    @Test
    fun lateNotOfferedTurnsTheBoxOffAndRereads() =
        runTest {
            val h = opened()
            h.state.chargeLate = true
            h.source.settle = { throw problem(422, "EARLY_LATE_NOT_OFFERED") }
            h.settlement.settle()
            runCurrent()
            assertFalse(h.state.chargeLate)
            assertEquals(2, h.source.quoteCalls)
        }

    @Test
    fun reservationChangedRereadsTheWizard() =
        runTest {
            val h = opened()
            h.source.settle = { throw problem(409, "RESERVATION_CHANGED") }
            h.settlement.settle()
            runCurrent()
            assertEquals(2, h.source.quoteCalls)
            assertTrue(h.closings.isEmpty())
            assertTrue(h.settlement.canSettle)
        }

    @Test
    fun reservationGoneClosesTheWizardAndReloadsThePanel() =
        runTest {
            val gone = listOf(409 to "RESERVATION_TRANSITION_NOT_ALLOWED", 404 to "RESERVATION_NOT_FOUND")
            gone.forEach { (status, code) ->
                val h = opened()
                h.source.settle = { throw problem(status, code) }
                h.settlement.settle()
                runCurrent()
                assertEquals(
                    listOf<Pair<String?, Boolean>>(ErrorCatalog.userMessage(status, code, null) to true),
                    h.closings,
                )
            }
        }

    @Test
    fun aRefusedOrExpiredCaptureOffersSettleAgain() =
        runTest {
            listOf("FAILED", "EXPIRED").forEach { charge ->
                val h = opened()
                h.state.chargeLate = true
                h.source.settle = { settledOf(listOf(SMART_CAPTURE)) }
                h.settlement.settle()
                runCurrent()
                h.receipts.get = { cardRequestOf(id = CAPTURE_RECEIPT_ID, chargeStatus = charge) }
                advanceTimeBy(POLL)
                runCurrent()
                val item =
                    h.settlement.lines
                        .single()
                        .items
                        .single()
                assertFalse(item.pending)
                assertEquals(DepositSettlementText.SETTLE_AGAIN, h.settlement.settleLabel)
                assertTrue(h.settlement.canSettle)
                h.settlement.settle()
                runCurrent()
                val calls = h.source.settleCalls
                assertEquals(listOf(money("80.00"), money("80.00")), calls.map { it.lateFee })
                assertNotEquals(calls[0].intent.key, calls[1].intent.key)
            }
        }

    @Test
    fun unknownModeOrActionShowsOtherAndDoesNotBlock() =
        runTest {
            val h = opened()
            h.source.settle = {
                settledOf(
                    listOf(SMART_CAPTURE.copy(mode = "NFC")),
                    listOf(SMART_RELEASE.copy(action = "PROVIDER_RELEASE")),
                )
            }
            h.settlement.settle()
            runCurrent()
            val items =
                h.settlement.lines
                    .single()
                    .items
            assertTrue(items.none { it.pending })
            assertTrue("Outro (NFC)" in items[0].text)
            assertTrue("Outro (PROVIDER_RELEASE)" in items[1].text)
            assertTrue(items.all { it.text.endsWith(DepositSettlementText.CHECK_SECTION) })
            assertTrue(h.settlement.done)
            assertTrue(h.state.canConclude)
        }

    @Test
    fun suggestionsAndRemainingAreShownAndDoNotHold() =
        runTest {
            val h = opened()
            h.source.settle = {
                settledOf(suggestions = listOf(RefundSuggestion(PAYMENT_ID, money("20.00"))), remaining = "-5.00")
            }
            h.settlement.settle()
            runCurrent()
            val line = h.settlement.lines.single()
            val suggestion = line.items.single() as SettlementItem.Suggestion
            assertEquals(PAYMENT_ID, suggestion.paymentId)
            assertEquals("Devolução sugerida: R\$ 20,00", suggestion.text)
            assertFalse(suggestion.pending)
            assertEquals("Resta: Conta credora: R\$ 5,00 a devolver", line.remaining)
            assertTrue(h.settlement.done)
        }

    @Test
    fun tefItemsAreShownAsPending() =
        runTest {
            val h = opened()
            h.source.settle = {
                settledOf(
                    listOf(SMART_CAPTURE.copy(mode = "TEF")),
                    listOf(SMART_RELEASE.copy(mode = "TEF", action = "TERMINAL_RELEASE")),
                )
            }
            h.settlement.settle()
            runCurrent()
            val items =
                h.settlement.lines
                    .single()
                    .items
            assertTrue(items.all { it.pending })
            assertTrue(items[0] is SettlementItem.Capture)
            assertTrue(items[1] is SettlementItem.Release)
            assertFalse(h.state.canConclude)
        }

    @Test
    fun aReadArrivingAfterCloseIsDiscarded() =
        runTest {
            val h = opened()
            h.source.settle = { settledOf(listOf(SMART_CAPTURE)) }
            h.settlement.settle()
            runCurrent()
            val gate = CompletableDeferred<Unit>()
            h.receipts.get = {
                gate.await()
                cardRequestOf(id = CAPTURE_RECEIPT_ID, status = "RECORDED", chargeStatus = "SUCCEEDED")
            }
            advanceTimeBy(POLL)
            runCurrent()
            assertEquals(1, h.receipts.getCalls.size)
            h.state.close()
            gate.complete(Unit)
            runCurrent()
            assertTrue(
                h.settlement.lines
                    .single()
                    .items
                    .single()
                    .pending,
            )
            advanceTimeBy(3 * POLL)
            runCurrent()
            assertEquals(1, h.receipts.getCalls.size)
        }
}
