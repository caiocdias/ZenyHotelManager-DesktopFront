package com.zeny.desktop.app.folio

import com.zeny.desktop.app.cashier.LateAnswer
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ReceiptRequestPage
import com.zeny.desktop.core.facade.ReceiptRequestStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Ataque à lista "Pedidos Pix": leituras superadas, cursor de filtro trocado e alocações repetidas. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions") // um ataque por teste
class ReceiptRequestsStateAtaqueTest {
    private var changed = 0

    private fun TestScope.newState(source: FakeReceiptRequestSource) =
        ReceiptRequestsState(
            source,
            backgroundScope,
            FOLIO_ID.toString(),
            true,
            null,
            { ZoneId.of("America/Sao_Paulo") },
            { true },
            { changed++ },
        )

    @Test
    fun readSupersededByAFilterChangeIsDiscarded() =
        runTest {
            val source = FakeReceiptRequestSource()
            val first = LateAnswer<ReceiptRequestPage>()
            var calls = 0
            source.page = { _, _ ->
                if (calls++ == 0) {
                    first.await()
                } else {
                    ReceiptRequestPage(listOf(receiptRequestOf(id = "novo")), null)
                }
            }
            val state = newState(source)
            state.reload()
            runCurrent()
            state.filter = ReceiptRequestStatus.RECORDED
            runCurrent()
            first.answer(ReceiptRequestPage(listOf(receiptRequestOf(id = "velho")), "cursor-velho"))
            runCurrent()

            assertEquals(listOf("novo"), state.rows.map { it.id })
            assertFalse(state.hasMore, "o cursor do filtro antigo não sobra")
            assertFalse(state.loading)
        }

    @Test
    fun loadMoreInFlightWhenTheFilterChangesNeverAppendsToTheNewFilter() =
        runTest {
            val source = FakeReceiptRequestSource()
            val more = LateAnswer<ReceiptRequestPage>()
            source.page = { status, cursor ->
                when {
                    cursor == "c1" -> more.await()
                    status == null -> ReceiptRequestPage(listOf(receiptRequestOf(id = "a")), "c1")
                    else -> ReceiptRequestPage(listOf(receiptRequestOf(id = "r")), null)
                }
            }
            val state = newState(source)
            state.reload()
            runCurrent()
            state.loadMore()
            runCurrent()
            state.filter = ReceiptRequestStatus.RECORDED
            runCurrent()
            more.answer(ReceiptRequestPage(listOf(receiptRequestOf(id = "intruso")), "c2"))
            runCurrent()

            assertEquals(listOf("r"), state.rows.map { it.id })
            assertFalse(state.hasMore)
        }

    @Test
    fun loadMoreWhileLoadingMoreRequestsOnce() =
        runTest {
            val source = FakeReceiptRequestSource()
            val more = LateAnswer<ReceiptRequestPage>()
            var pages = 0
            source.page = { _, cursor ->
                pages++
                if (cursor == null) ReceiptRequestPage(listOf(receiptRequestOf(id = "a")), "c1") else more.await()
            }
            val state = newState(source)
            state.reload()
            runCurrent()
            state.loadMore()
            state.loadMore()
            state.loadMore()
            runCurrent()
            assertEquals(2, pages)
        }

    @Test
    fun loadMoreFailureKeepsTheRowsAndTheCursorForAnotherTry() =
        runTest {
            val source = FakeReceiptRequestSource()
            var fail = true
            source.page = { _, cursor ->
                when {
                    cursor == null -> ReceiptRequestPage(listOf(receiptRequestOf(id = "a")), "c1")
                    fail -> throw ApiError.Network(IOException("sem rede"))
                    else -> ReceiptRequestPage(listOf(receiptRequestOf(id = "b")), null)
                }
            }
            val state = newState(source)
            state.reload()
            runCurrent()
            state.loadMore()
            runCurrent()
            assertEquals(listOf("a"), state.rows.map { it.id })
            assertTrue(state.hasMore)
            assertEquals(PixText.LIST_FAILED, state.error)

            fail = false
            state.loadMore()
            runCurrent()
            assertEquals(listOf("a", "b"), state.rows.map { it.id })
            assertEquals(null, state.error)
        }

    @Test
    fun readAnsweringAfterCloseChangesNothing() =
        runTest {
            val source = FakeReceiptRequestSource()
            val late = LateAnswer<ReceiptRequestPage>()
            source.page = { _, _ -> late.await() }
            val state = newState(source)
            state.reload()
            runCurrent()
            state.close()
            late.answer(ReceiptRequestPage(listOf(receiptRequestOf(id = "a")), null))
            runCurrent()
            assertTrue(state.rows.isEmpty())
        }

    @Test
    fun allocateRetryAfterNetworkErrorWithAnotherClickStillUsesOneKeyAndSuccessReportsOnce() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.page = { _, _ ->
                ReceiptRequestPage(listOf(receiptRequestOf(id = "u", status = "UNALLOCATED")), null)
            }
            var fail = true
            source.allocate = { _, _ ->
                if (fail) throw ApiError.Network(IOException("sem rede"))
                receiptRequestOf(id = "u", status = "RECORDED")
            }
            val state = newState(source)
            state.reload()
            runCurrent()
            val row = state.rows.single()
            state.allocate(row)
            runCurrent()
            fail = false
            state.allocate(row)
            state.allocate(row)
            runCurrent()

            assertEquals(2, source.allocateCalls.size)
            assertSame(source.allocateCalls[0].second, source.allocateCalls[1].second)
            assertEquals(1, changed)
        }
}
