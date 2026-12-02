package com.zeny.desktop.app.folio

import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val GENERIC_FAILURE = "O provedor recusou a devolução."

private fun problem(
    status: Int,
    code: String,
) = ApiError.Problem(status, code, null, emptyList())

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions") // um teste por regra do brief
class RefundRequestsStateTest {
    private var changed = 0
    private var shifts = 0

    private fun TestScope.newState(
        source: FakeRefundRequestSource,
        canAllocate: Boolean = true,
    ) = RefundRequestsState(
        source,
        backgroundScope,
        FOLIO_ID.toString(),
        canAllocate,
        { shifts++ },
        { changed++ },
    ).also {
        it.reload()
        runCurrent()
    }

    private fun source(vararg rows: com.zeny.desktop.core.facade.RefundRequest) =
        FakeRefundRequestSource().apply { list = { rows.toList() } }

    @Test
    fun rowsShowPortugueseLabelsAndNeverTheRawCode() =
        runTest {
            val state =
                newState(
                    source(
                        refundRequestOf(id = "a", status = "AWAITING_REFUND"),
                        refundRequestOf(id = "b", status = "UNALLOCATED"),
                        refundRequestOf(id = "c", status = "RECORDED"),
                        refundRequestOf(id = "d", status = "FAILED", failureCode = "PAYMENT_NOT_REFUNDABLE"),
                        refundRequestOf(id = "e", status = "FAILED", failureCode = "CODIGO_QUE_NAO_EXISTE"),
                        refundRequestOf(id = "f", status = "FAILED", failureCode = null),
                        refundRequestOf(id = "g", status = "NOVA_SITUACAO"),
                    ),
                )

            assertTrue(state.loaded)
            assertEquals(
                listOf(
                    "Aguardando o provedor",
                    "A alocar",
                    "Devolvida",
                    "Recusada pelo provedor",
                    "Recusada pelo provedor",
                    "Recusada pelo provedor",
                    "Outro (NOVA_SITUACAO)",
                ),
                state.rows.map { it.status },
            )
            assertEquals("R$ 40,00", state.rows[0].amount)
            assertEquals("Pix", state.rows[0].method)
            assertNull(state.rows[0].failure)
            assertNotNull(state.rows[3].failure)
            assertFalse(
                state.rows[3]
                    .failure
                    .orEmpty()
                    .contains("PAYMENT_NOT_REFUNDABLE"),
            )
            assertEquals(GENERIC_FAILURE, state.rows[4].failure)
            assertEquals(GENERIC_FAILURE, state.rows[5].failure)
            assertTrue(state.rows.none { "CODIGO_QUE_NAO_EXISTE" in it.toString() })
        }

    @Test
    fun onlyUnallocatedCanBeAllocatedAndOnlyWithPermission() =
        runTest {
            val rows =
                source(
                    refundRequestOf(id = "a", status = "AWAITING_REFUND"),
                    refundRequestOf(id = "b", status = "UNALLOCATED"),
                    refundRequestOf(id = "c", status = "RECORDED"),
                    refundRequestOf(id = "d", status = "FAILED"),
                )
            val state = newState(rows)
            assertEquals(listOf(false, true, false, false), state.rows.map { it.canAllocate })

            state.allocate(state.rows[0])
            runCurrent()
            assertTrue(rows.allocateCalls.isEmpty())

            val without = newState(rows, canAllocate = false)
            assertTrue(without.rows.none { it.canAllocate })
            without.allocate(without.rows[1])
            runCurrent()
            assertTrue(rows.allocateCalls.isEmpty())
        }

    @Test
    fun rowToStringHasOnlyIdsAndStatus() =
        runTest {
            val state = newState(source(refundRequestOf(failureCode = "PAYMENT_NOT_REFUNDABLE", status = "FAILED")))

            val text = state.rows.single().toString()

            assertFalse("40" in text, text)
            assertFalse("PAYMENT_NOT_REFUNDABLE" in text, text)
            assertTrue(REFUND_REQUEST_ID in text && "Recusada pelo provedor" in text, text)
        }

    @Test
    fun allocateSuccessRereadsListAndFolioOnce() =
        runTest {
            val rows = source(refundRequestOf(id = "u", status = "UNALLOCATED"))
            val state = newState(rows)

            state.allocate(state.rows.single())
            runCurrent()

            assertEquals(listOf("u"), rows.allocateCalls.map { it.first })
            assertEquals(2, rows.listCalls)
            assertEquals(1, changed)
        }

    @Test
    fun doubleClickAllocatesOnce() =
        runTest {
            val rows = source(refundRequestOf(id = "u", status = "UNALLOCATED"))
            val state = newState(rows)

            state.allocate(state.rows.single())
            state.allocate(state.rows.single())
            runCurrent()

            assertEquals(1, rows.allocateCalls.size)
        }

    @Test
    fun definiteRefusalsShowTheCatalogTextAndRereadTheList() =
        runTest {
            listOf(
                Triple(409, "FOLIO_CLOSED", "A conta já está fechada."),
                Triple(422, "CASHIER_SHIFT_REQUIRED", "É preciso um turno de caixa aberto."),
                Triple(
                    409,
                    "REFUND_REQUEST_NOT_UNALLOCATED",
                    "Este pedido de devolução já foi lançado em uma conta.",
                ),
            ).forEach { (status, code, text) ->
                val rows = source(refundRequestOf(id = "u", status = "UNALLOCATED"))
                rows.allocate = { _, _ -> throw problem(status, code) }
                val state = newState(rows)

                state.allocate(state.rows.single())
                runCurrent()

                assertEquals(text, state.message, code)
                assertEquals(2, rows.listCalls, code)
                assertEquals(0, changed, code)
            }
        }

    @Test
    fun shiftRequiredOffersOpenShift() =
        runTest {
            val rows = source(refundRequestOf(id = "u", status = "UNALLOCATED"))
            rows.allocate = { _, _ -> throw problem(422, "CASHIER_SHIFT_REQUIRED") }
            val state = newState(rows)

            state.allocate(state.rows.single())
            runCurrent()
            assertTrue(state.offersOpenShift)
            state.openShift()

            assertEquals(1, shifts)
        }

    @Test
    fun networkFailureKeepsTheSameIntentForTheRetry() =
        runTest {
            val rows = source(refundRequestOf(id = "u", status = "UNALLOCATED"))
            var attempt = 0
            rows.allocate = { id, _ ->
                if (attempt++ == 0) throw ApiError.Network(IOException("caiu"))
                refundRequestOf(id = id, status = "RECORDED")
            }
            val state = newState(rows)

            state.allocate(state.rows.single())
            runCurrent()
            assertTrue(state.message.orEmpty().isNotBlank())
            state.allocate(state.rows.single())
            runCurrent()

            assertEquals(2, rows.allocateCalls.size)
            assertSame(rows.allocateCalls[0].second, rows.allocateCalls[1].second)
            assertEquals(1, changed)
        }

    @Test
    fun listFailureIsAWarningNotACrash() =
        runTest {
            listOf<Exception>(ApiError.Network(IOException("caiu")), problem(403, "FORBIDDEN")).forEach { failure ->
                val rows = FakeRefundRequestSource().apply { list = { throw failure } }
                val state = newState(rows)

                assertEquals("Não foi possível ler os pedidos de devolução.", state.error)
                assertTrue(state.rows.isEmpty())
                assertTrue(state.loaded)
            }
        }

    @Test
    fun accountIsRereadOnlyWhenARequestBecomesRecorded() =
        runTest {
            var current = refundRequestOf(id = "a", status = "AWAITING_REFUND")
            val rows = FakeRefundRequestSource().apply { list = { listOf(current) } }
            val state = newState(rows)
            assertEquals(0, changed, "a primeira leitura não relê a conta")

            current = refundRequestOf(id = "a", status = "UNALLOCATED")
            state.reload()
            runCurrent()
            assertEquals(0, changed, "AWAITING_REFUND e UNALLOCATED não mexem na conta")

            current = refundRequestOf(id = "a", status = "RECORDED")
            state.reload()
            runCurrent()
            assertEquals(1, changed)

            state.reload()
            runCurrent()
            assertEquals(1, changed, "RECORDED já visto não relê de novo")
        }

    @Test
    fun aNewRequestAlreadyRecordedRereadsTheAccount() =
        runTest {
            var all = listOf(refundRequestOf(id = "a", status = "RECORDED"))
            val rows = FakeRefundRequestSource().apply { list = { all } }
            val state = newState(rows)

            all = all + refundRequestOf(id = "b", status = "RECORDED")
            state.reload()
            runCurrent()

            assertEquals(1, changed)
        }
}
