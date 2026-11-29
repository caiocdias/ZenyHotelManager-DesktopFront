package com.zeny.desktop.app.folio

import com.zeny.desktop.app.cashier.LateAnswer
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.ReceiptRequestProblem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"
private const val POLL = 5_000L

private fun problem(code: String) = ApiError.Problem(422, code, null, emptyList())

/** A rodada de correção da etapa: a lista relida pelo diálogo, o replay da chave e as recusas do pedido. */
@OptIn(ExperimentalCoroutinesApi::class)
class PixRequestFixTest {
    private var listChanged = 0

    private fun TestScope.newState(source: FakeReceiptRequestSource) =
        PixRequestState(
            source,
            backgroundScope,
            FOLIO_ID.toString(),
            null,
            { ZoneId.of("America/Sao_Paulo") },
            {},
            {},
            { listChanged++ },
        ).also { it.amount = "150,00" }

    private fun TestScope.panel(
        folios: FakeFolioSource,
        receipts: FakeReceiptRequestSource,
    ): FolioState =
        FolioState(
            wiringOf(folios, setOf(READ, RECEIVE), payments = FakePaymentSource(), receipts = receipts),
            backgroundScope,
            FOLIO_ID.toString(),
        ).also {
            it.start()
            runCurrent()
            it.startPix()
            runCurrent()
        }

    @Test
    fun requestRereadsTheListButNotTheFolio() =
        runTest {
            val folios = FakeFolioSource()
            val receipts = FakeReceiptRequestSource()
            val folio = panel(folios, receipts)
            val folioReads = folios.folioCalls.size
            val pages = receipts.pageCalls

            folio.pix!!.amount = "150,00"
            folio.pix!!.confirm()
            runCurrent()

            assertEquals(pages + 1, receipts.pageCalls)
            assertEquals(folioReads, folios.folioCalls.size)
        }

    @Test
    fun unallocatedRereadsTheListButNotTheFolio() =
        runTest {
            val folios = FakeFolioSource()
            val receipts = FakeReceiptRequestSource()
            val folio = panel(folios, receipts)
            folio.pix!!.amount = "150,00"
            folio.pix!!.confirm()
            runCurrent()
            val folioReads = folios.folioCalls.size
            val pages = receipts.pageCalls

            receipts.get = { receiptRequestOf(status = "UNALLOCATED") }
            advanceTimeBy(POLL + 1)
            runCurrent()

            assertEquals(pages + 1, receipts.pageCalls)
            assertEquals(folioReads, folios.folioCalls.size)
        }

    @Test
    fun listCallbackRunsOnRequestAndOnUnallocatedOnly() =
        runTest {
            val source = FakeReceiptRequestSource()
            val state = newState(source)
            state.confirm()
            runCurrent()
            assertEquals(1, listChanged)

            source.get = { receiptRequestOf() }
            advanceTimeBy(POLL + 1)
            assertEquals(1, listChanged)
            source.get = { receiptRequestOf(status = "UNALLOCATED") }
            advanceTimeBy(POLL)
            assertEquals(2, listChanged)
        }

    @Test
    fun replayedAnswerIsRereadBeforeShowingCopyAndPaste() =
        runTest {
            val source = FakeReceiptRequestSource()
            var failures = 1
            source.request = { _, _ ->
                if (failures-- > 0) throw ApiError.Network(IOException("sem rede"))
                receiptRequestOf()
            }
            val late = LateAnswer<ReceiptRequest>()
            source.get = { late.await() }
            val state = newState(source)

            state.confirm()
            runCurrent()
            assertTrue(state.unconfirmed)
            state.confirm()
            runCurrent()

            assertTrue(late.asked, "a resposta repetida é conferida por uma leitura antes de mostrar")
            assertNull(state.copyAndPaste)
            late.answer(receiptRequestOf(chargeStatus = "SUCCEEDED", copyAndPaste = null))
            runCurrent()
            assertNull(state.copyAndPaste)
            assertEquals(1, source.getCalls.size)
            assertTrue(state.requested)
        }

    @Test
    fun firstAnswerIsNotRereadBeforeShowing() =
        runTest {
            val source = FakeReceiptRequestSource()
            val state = newState(source)
            state.confirm()
            runCurrent()
            assertTrue(source.getCalls.isEmpty())
            assertNotNull(state.copyAndPaste)
        }

    @Test
    fun methodNotSupportedShowsTheCatalogText() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.request = { _, _ -> throw problem("RECEIPT_REQUEST_METHOD_NOT_SUPPORTED") }
            val state = newState(source)
            state.confirm()
            runCurrent()
            assertEquals("Esta forma de pagamento não permite pedir o recebimento.", state.message)
        }

    @Test
    fun paymentInvalidShowsOnlyOnTheAmountField() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.request = { _, _ -> throw problem("PAYMENT_INVALID") }
            val state = newState(source)
            state.confirm()
            runCurrent()
            assertNotNull(state.errors[ReceiptRequestProblem.AMOUNT])
            assertNull(state.message)
        }
}
