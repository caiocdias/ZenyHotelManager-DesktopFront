package com.zeny.desktop.app.folio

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
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val READ = "billing.folios.read"
private const val CLOSED_TEXT = "A conta está encerrada. Reabra a conta (Reabrir conta) e aloque de novo."
private const val SHIFT_TEXT = "É preciso um turno de caixa aberto."

private fun problem(code: String) = ApiError.Problem(422, code, null, emptyList())

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions") // um teste por regra do brief
class ReceiptRequestsStateTest {
    private var changed = 0
    private var shifts = 0
    private var reopenOffered = true

    private fun TestScope.newState(
        source: FakeReceiptRequestSource,
        canAllocate: Boolean = true,
        openShift: (() -> Unit)? = { shifts++ },
    ) = ReceiptRequestsState(
        source,
        backgroundScope,
        FOLIO_ID.toString(),
        canAllocate,
        openShift,
        { ZoneId.of("America/Sao_Paulo") },
        { reopenOffered },
        { changed++ },
    ).also {
        it.reload()
        runCurrent()
    }

    private fun source(vararg rows: com.zeny.desktop.core.facade.ReceiptRequest) =
        FakeReceiptRequestSource().apply { page = { _, _ -> ReceiptRequestPage(rows.toList(), null) } }

    @Test
    fun listShowsRowsWithPortugueseLabels() =
        runTest {
            val state =
                newState(
                    source(
                        receiptRequestOf(id = "r1", amount = "150.00", status = "AWAITING_PAYMENT"),
                        receiptRequestOf(
                            id = "r2",
                            amount = "20.00",
                            status = "UNALLOCATED",
                            chargeStatus = "SUCCEEDED",
                        ),
                        receiptRequestOf(id = "r3", status = "RECORDED"),
                    ),
                )

            assertTrue(state.loaded)
            assertEquals(
                listOf("Aguardando pagamento", "A alocar", "Registrado na conta"),
                state.rows.map { it.status },
            )
            assertEquals("R$ 150,00", state.rows[0].amount)
            assertEquals("Pendente", state.rows[0].charge)
            assertEquals("Paga", state.rows[1].charge)
            assertEquals("29/11/2026 12:00", state.rows[0].requestedAt)
            assertNull(state.rows[0].confirmedAt)
        }

    @Test
    fun unknownStatusShowsOther() =
        runTest {
            val state = newState(source(receiptRequestOf(status = "SOMETHING_NEW", chargeStatus = "ODD")))

            assertEquals("Outro (SOMETHING_NEW)", state.rows.single().status)
            assertEquals("Outro (ODD)", state.rows.single().charge)
        }

    @Test
    fun listNeverShowsCopyAndPaste() =
        runTest {
            val state = newState(source(receiptRequestOf()))

            val shown = state.rows.single()
            assertFalse(shown.toString().contains(PIX_COPY_AND_PASTE))
            assertFalse(shown.copyOfFields().any { it.contains(PIX_COPY_AND_PASTE) })
            assertFalse(state.toString().contains(PIX_COPY_AND_PASTE))
        }

    private fun ReceiptRequestRow.copyOfFields() =
        listOfNotNull(id, amount, status, statusCode, charge, requestedAt, confirmedAt)

    @Test
    fun filterChangeClearsRowsAndCursor() =
        runTest {
            val source = FakeReceiptRequestSource()
            source.page = { status, cursor ->
                if (status == null && cursor == null) {
                    ReceiptRequestPage(listOf(receiptRequestOf(id = "a")), "c1")
                } else {
                    ReceiptRequestPage(listOf(receiptRequestOf(id = "b", status = "UNALLOCATED")), null)
                }
            }
            val state = newState(source)
            assertTrue(state.hasMore)

            state.filter = ReceiptRequestStatus.UNALLOCATED
            assertTrue(state.rows.isEmpty())
            assertFalse(state.hasMore)
            runCurrent()

            assertEquals(listOf("b"), state.rows.map { it.id })
            assertFalse(state.hasMore)
        }

    @Test
    fun loadMoreUsesTheCursorOfTheCurrentFilter() =
        runTest {
            val calls = mutableListOf<Pair<ReceiptRequestStatus?, String?>>()
            val source = FakeReceiptRequestSource()
            source.page = { status, cursor ->
                calls += status to cursor
                when (cursor) {
                    null -> ReceiptRequestPage(listOf(receiptRequestOf(id = "a")), "c1")
                    else -> ReceiptRequestPage(listOf(receiptRequestOf(id = "b")), null)
                }
            }
            val state = newState(source)
            state.filter = ReceiptRequestStatus.RECORDED
            runCurrent()
            state.loadMore()
            runCurrent()

            assertEquals(
                listOf(null to null, ReceiptRequestStatus.RECORDED to null, ReceiptRequestStatus.RECORDED to "c1"),
                calls,
            )
            assertEquals(listOf("a", "b"), state.rows.map { it.id })
            assertFalse(state.hasMore)
        }

    @Test
    fun allocateOnlyOnUnallocated() =
        runTest {
            val rows = source(receiptRequestOf(id = "u", status = "UNALLOCATED"), receiptRequestOf(id = "w"))
            val state = newState(rows)

            assertTrue(state.canAllocate(state.rows[0]))
            assertFalse(state.canAllocate(state.rows[1]))
            state.allocate(state.rows[1])
            runCurrent()
            assertTrue(rows.allocateCalls.isEmpty())

            val without = newState(rows, canAllocate = false)
            assertFalse(without.canAllocate(without.rows[0]))
            without.allocate(without.rows[0])
            runCurrent()
            assertTrue(rows.allocateCalls.isEmpty())
        }

    @Test
    fun allocateSuccessRereadsListAndFolio() =
        runTest {
            val rows = source(receiptRequestOf(id = "u", status = "UNALLOCATED"))
            var pages = 0
            val base = rows.page
            rows.page = { s, c ->
                pages++
                base(s, c)
            }
            val state = newState(rows)

            state.allocate(state.rows.single())
            runCurrent()

            assertEquals(listOf("u"), rows.allocateCalls.map { it.first })
            assertEquals(2, pages)
            assertEquals(1, changed)
        }

    @Test
    fun allocateShiftRequiredOffersOpenShift() =
        runTest {
            val rows = source(receiptRequestOf(id = "u", status = "UNALLOCATED"))
            rows.allocate = { _, _ -> throw problem("CASHIER_SHIFT_REQUIRED") }
            val state = newState(rows)

            state.allocate(state.rows.single())
            runCurrent()

            assertEquals(SHIFT_TEXT, state.allocateMessage)
            assertTrue(state.offersOpenShift)
            state.openShift()
            assertEquals(1, shifts)
            assertEquals(0, changed)
        }

    @Test
    fun allocateShiftRequiredWithoutShortcutHasOnlyTheText() =
        runTest {
            val rows = source(receiptRequestOf(id = "u", status = "UNALLOCATED"))
            rows.allocate = { _, _ -> throw problem("CASHIER_SHIFT_REQUIRED") }
            val state = newState(rows, openShift = null)

            state.allocate(state.rows.single())
            runCurrent()

            assertEquals(SHIFT_TEXT, state.allocateMessage)
            assertFalse(state.offersOpenShift)
        }

    @Test
    fun allocateFolioClosedShowsReopenPath() =
        runTest {
            val rows = source(receiptRequestOf(id = "u", status = "UNALLOCATED"))
            rows.allocate = { _, _ -> throw problem("FOLIO_CLOSED") }
            val state = newState(rows)

            state.allocate(state.rows.single())
            runCurrent()

            assertEquals(CLOSED_TEXT, state.allocateMessage)
            assertTrue(state.showsReopenPath)
            assertEquals(1, changed)

            reopenOffered = false
            assertFalse(state.showsReopenPath)
        }

    @Test
    fun allocateNotUnallocatedRereads() =
        runTest {
            val rows = source(receiptRequestOf(id = "u", status = "UNALLOCATED"))
            rows.allocate = { _, _ -> throw problem("RECEIPT_REQUEST_NOT_UNALLOCATED") }
            var pages = 0
            val base = rows.page
            rows.page = { s, c ->
                pages++
                base(s, c)
            }
            val state = newState(rows)

            state.allocate(state.rows.single())
            runCurrent()

            assertEquals(2, pages)
            assertFalse(state.allocateMessage.orEmpty().contains("RECEIPT_REQUEST"))
            assertTrue(state.allocateMessage.orEmpty().isNotBlank())
            assertEquals(0, changed)
        }

    @Test
    fun allocateNotFoundRereadsTheListWithTheCatalogText() =
        runTest {
            val rows = source(receiptRequestOf(id = "u", status = "UNALLOCATED"))
            rows.allocate = { _, _ -> throw problem("RECEIPT_REQUEST_NOT_FOUND") }
            val state = newState(rows)
            val pages = rows.pageCalls

            state.allocate(state.rows.single())
            runCurrent()

            assertEquals(pages + 1, rows.pageCalls)
            assertEquals("O pedido de recebimento não foi encontrado.", state.allocateMessage)
        }

    @Test
    fun reloadUnlocksAllocateAfterStoredServerError() =
        runTest {
            val rows = source(receiptRequestOf(id = "u", status = "UNALLOCATED"))
            var attempts = 0
            rows.allocate = { _, _ ->
                attempts++
                if (attempts == 1) throw ApiError.Problem(500, "INTERNAL_ERROR", null, emptyList())
                receiptRequestOf(id = "u", status = "RECORDED")
            }
            val state = newState(rows)

            state.allocate(state.rows.single())
            runCurrent()
            state.allocate(state.rows.single())
            runCurrent()
            assertEquals(1, attempts, "com a resposta guardada, repetir não adianta")

            state.reload()
            runCurrent()
            state.allocate(state.rows.single())
            runCurrent()

            assertEquals(2, attempts)
        }

    @Test
    fun allocateNetworkFailureRetryReusesTheKey() =
        runTest {
            val rows = source(receiptRequestOf(id = "u", status = "UNALLOCATED"))
            var attempt = 0
            rows.allocate = { _, _ ->
                if (attempt++ ==
                    0
                ) {
                    throw ApiError.Network(IOException("caiu"))
                } else {
                    receiptRequestOf(status = "RECORDED")
                }
            }
            val state = newState(rows)

            state.allocate(state.rows.single())
            runCurrent()
            assertTrue(state.allocateMessage.orEmpty().isNotBlank())
            state.allocate(state.rows.single())
            runCurrent()

            assertEquals(2, rows.allocateCalls.size)
            assertSame(rows.allocateCalls[0].second, rows.allocateCalls[1].second)
            assertEquals(1, changed)
        }

    @Test
    fun definitiveRefusalGeneratesAnotherKey() =
        runTest {
            val rows = source(receiptRequestOf(id = "u", status = "UNALLOCATED"))
            rows.allocate = { _, _ -> throw problem("CASHIER_SHIFT_REQUIRED") }
            val state = newState(rows)

            state.allocate(state.rows.single())
            runCurrent()
            state.allocate(state.rows.single())
            runCurrent()

            assertNotSame(rows.allocateCalls[0].second, rows.allocateCalls[1].second)
        }

    @Test
    fun doubleClickAllocatesOnce() =
        runTest {
            val rows = source(receiptRequestOf(id = "u", status = "UNALLOCATED"))
            val state = newState(rows)

            state.allocate(state.rows.single())
            state.allocate(state.rows.single())
            runCurrent()

            assertEquals(1, rows.allocateCalls.size)
        }

    @Test
    fun unallocatedRowDoesNotChangeTheBalance() =
        runTest {
            val folios = FakeFolioSource().apply { folio = { folioOf(balance = "300.00") } }
            val rows = source(receiptRequestOf(id = "u", amount = "999.00", status = "UNALLOCATED"))
            val state =
                FolioState(
                    wiringOf(folios, setOf(READ, "billing.payments.receive"), receipts = rows),
                    backgroundScope,
                    FOLIO_ID.toString(),
                )
            state.start()
            runCurrent()

            assertEquals(
                "A alocar",
                state.receiptRequests
                    ?.rows
                    ?.single()
                    ?.status,
            )
            assertEquals("R$ 300,00", state.view?.balance)
            assertEquals(1, folios.folioCalls.size)
        }

    @Test
    fun sectionNeedsReadPermissionAndThePort() =
        runTest {
            val none = FolioState(wiringOf(FakeFolioSource(), setOf(), receipts = source()), backgroundScope, "f")
            assertNull(none.receiptRequests)
            val noPort = FolioState(wiringOf(FakeFolioSource(), setOf(READ)), backgroundScope, "f")
            assertNull(noPort.receiptRequests)
        }
}
