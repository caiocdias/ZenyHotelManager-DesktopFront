package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.FOLIO_ID
import com.zeny.desktop.app.folio.FakeFolioSource
import com.zeny.desktop.app.folio.FakePaymentSource
import com.zeny.desktop.app.folio.folioOf
import com.zeny.desktop.app.folio.wiringOf
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CheckOutResult
import com.zeny.desktop.core.facade.FolioDue
import com.zeny.desktop.core.facade.LateCheckOutQuote
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val RESERVATION = "20000000-0000-0000-0000-0000000000e1"
private const val POSTED = "A saída tardia já foi lançada: R$ 92,50."
private val QUOTE = LateCheckOutQuote("14:00", Money.parse("80.00"))

/** O check-out que devolve `LATE_CHECK_OUT_ALREADY_POSTED`, sem passo de acerto: o texto e "Repetir com <valor>". */
@OptIn(ExperimentalCoroutinesApi::class)
class CheckOutLatePostedTest {
    private fun TestScope.started(source: FakeCheckOutSource): CheckOutState {
        val folios = FakeFolioSource().apply { byReservation = { listOf(folioOf(balance = "0.00")) } }
        val wiring = wiringOf(folios, setOf("billing.folios.read"), payments = FakePaymentSource())
        return CheckOutState(source, wiring, backgroundScope, RESERVATION) { _, _ -> }.also {
            it.reload()
            runCurrent()
        }
    }

    @Test
    fun alreadyPostedShowsTheTextAndRetryWithThePostedFee() =
        runTest {
            val source = FakeCheckOutSource()
            source.quote = { QUOTE }
            source.checkOut = { fee ->
                if (fee == null || fee == QUOTE.fee) {
                    CheckOutResult.LateAlreadyPosted(Money.parse("92.50"))
                } else {
                    CheckOutResult.Done
                }
            }
            val state = started(source)
            state.chargeLate = true
            state.conclude()
            runCurrent()

            assertEquals(POSTED, state.latePosted)
            assertEquals("Repetir com R$ 92,50", state.retryLabel)

            state.retryWithPostedFee()
            runCurrent()

            assertEquals(listOf(QUOTE.fee, Money.parse("92.50")), source.calls.map { it.lateFee })
            assertNotEquals(source.calls[0].intent.key, source.calls[1].intent.key)
            assertNull(state.latePosted)
        }

    @Test
    fun aRetryAnsweredWithBalanceDueKeepsThePostedFeeForTheNextConclude() =
        runTest {
            val source = FakeCheckOutSource()
            source.quote = { QUOTE }
            source.checkOut = { CheckOutResult.LateAlreadyPosted(Money.parse("92.50")) }
            val state = started(source)
            state.chargeLate = true
            state.conclude()
            runCurrent()
            source.checkOut = {
                CheckOutResult.BalanceDue(
                    listOf(FolioDue(FOLIO_ID.toString(), "F-0001", Money.parse("-10.00"))),
                    Money.parse("-10.00"),
                )
            }
            state.retryWithPostedFee()
            runCurrent()
            source.checkOut = { CheckOutResult.Done }
            state.conclude()
            runCurrent()

            // O "Repetir" respondido com devido: a próxima tentativa leva o late lançado, não o da cotação.
            assertEquals(
                listOf(QUOTE.fee, Money.parse("92.50"), Money.parse("92.50")),
                source.calls.map { it.lateFee },
            )
        }

    @Test
    fun aZeroPostedFeeRetryAnsweredWithBalanceDueConcludesWithoutLate() =
        runTest {
            val source = FakeCheckOutSource()
            source.quote = { QUOTE }
            source.checkOut = { CheckOutResult.LateAlreadyPosted(Money.parse("0.00")) }
            val state = started(source)
            state.chargeLate = true
            state.conclude()
            runCurrent()
            source.checkOut = {
                CheckOutResult.BalanceDue(
                    listOf(FolioDue(FOLIO_ID.toString(), "F-0001", Money.parse("-10.00"))),
                    Money.parse("-10.00"),
                )
            }
            state.retryWithPostedFee()
            runCurrent()
            source.checkOut = { CheckOutResult.Done }
            state.conclude()
            runCurrent()

            assertEquals(listOf<Money?>(QUOTE.fee, null, null), source.calls.map { it.lateFee })
        }

    @Test
    fun zeroPostedFeeRetriesWithoutLate() =
        runTest {
            val source = FakeCheckOutSource()
            source.quote = { QUOTE }
            source.checkOut = { fee ->
                if (fee != null) CheckOutResult.LateAlreadyPosted(Money.parse("0.00")) else CheckOutResult.Done
            }
            val state = started(source)
            state.chargeLate = true
            state.conclude()
            runCurrent()
            assertEquals("Repetir sem late", state.retryLabel)

            state.retryWithPostedFee()
            runCurrent()

            assertEquals(listOf<Money?>(QUOTE.fee, null), source.calls.map { it.lateFee })
        }

    @Test
    fun aSecondAlreadyPostedDoesNotOfferRetryAgain() =
        runTest {
            val source = FakeCheckOutSource()
            source.quote = { QUOTE }
            source.checkOut = { CheckOutResult.LateAlreadyPosted(Money.parse("92.50")) }
            val state = started(source)
            state.chargeLate = true
            state.conclude()
            runCurrent()
            state.retryWithPostedFee()
            runCurrent()

            assertNull(state.retryLabel)
            assertNull(state.latePosted)
            assertTrue(state.message.orEmpty().isNotBlank(), "o texto do catálogo aparece")
            val before = source.calls.size
            state.retryWithPostedFee()
            runCurrent()
            assertEquals(before, source.calls.size, "sem 'Repetir' em laço")
        }

    @Test
    fun otherRefusalsKeepNoRetry() =
        runTest {
            val source = FakeCheckOutSource()
            source.checkOut = { throw ApiError.Problem(409, "RESERVATION_CHANGED", null, emptyList()) }
            val state = started(source)
            state.conclude()
            runCurrent()
            assertNull(state.retryLabel)
        }
}
