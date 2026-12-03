package com.zeny.desktop.app.folio

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.sdk.model.FolioResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"
private const val POLL = 5_000L

/** "Caução no terminal" no `FolioState`: quando abre, a releitura da seção ao fechar e o fechamento da conta. */
@OptIn(ExperimentalCoroutinesApi::class)
class FolioCardAuthorizationRequestTest {
    private val folios = FakeFolioSource()
    private val receipts = FakeReceiptRequestSource()
    private val authorizations = FakeCardAuthorizationSource()

    private fun TestScope.started(permissions: Set<String> = setOf(READ, RECEIVE)): FolioState {
        receipts.terminals = { listOf("RECEPCAO_01") }
        val wiring =
            FolioWiring(
                folios,
                permissions,
                { it.run(null) },
                null,
                null,
                receipts = receipts,
                cardAuthorizations = authorizations,
            )
        return FolioState(wiring, backgroundScope, FOLIO_ID.toString()).also {
            it.start()
            runCurrent()
        }
    }

    private fun TestScope.pending(state: FolioState) {
        state.openCardAuthorizationRequest()
        val form = assertNotNull(state.cardAuthorizationRequest)
        form.amount = "500,00"
        form.confirm()
        runCurrent()
    }

    @Test
    fun opensWithTheActionAndWithoutAnOpenCashierShift() =
        runTest {
            val state = started()
            assertNull(state.cardAuthorizationRequest)
            state.openCardAuthorizationRequest()
            assertNotNull(state.cardAuthorizationRequest)
            assertEquals("RECEPCAO_01", state.cardAuthorizationRequest?.terminal)
        }

    @Test
    fun doesNotOpenWithoutTheActionAvailable() =
        runTest {
            started(setOf(READ)).also {
                it.openCardAuthorizationRequest()
                assertNull(it.cardAuthorizationRequest)
            }
            folios.folio = { folioOf(status = FolioResponse.Status.CLOSED) }
            started().also {
                it.openCardAuthorizationRequest()
                assertNull(it.cardAuthorizationRequest)
            }
        }

    @Test
    fun creatingTheRequestRereadsTheSectionAndFinishRereadsItAgain() =
        runTest {
            val state = started()
            val before = authorizations.pageCalls
            pending(state)
            assertEquals(1, authorizations.requestCalls.size)
            assertTrue(authorizations.pageCalls > before, "a nova caução aparece na seção")
            val afterCreate = authorizations.pageCalls
            state.finishCardAuthorizationRequest()
            runCurrent()
            assertNull(state.cardAuthorizationRequest)
            assertTrue(authorizations.pageCalls > afterCreate, "Fechar relê a seção")
        }

    @Test
    fun declinedKeepsTheDialogUntilClosedAndTheActionStaysAvailable() =
        runTest {
            authorizations.get = { id -> cardAuthorizationOf(id = id, status = "DECLINED") }
            authorizations.page = { CardAuthorizationPage(listOf(cardAuthorizationOf(status = "DECLINED")), null) }
            val state = started()
            pending(state)
            advanceTimeBy(POLL + 1)
            val form = assertNotNull(state.cardAuthorizationRequest)
            assertEquals("Recusada", form.situationText)
            state.finishCardAuthorizationRequest()
            runCurrent()
            assertTrue(state.canRequestCardAuthorization)
            state.openCardAuthorizationRequest()
            assertNotNull(state.cardAuthorizationRequest)
        }

    @Test
    fun closingTheFolioStopsTheDialogRereadAndRepeatsNoWrite() =
        runTest {
            val state = started()
            pending(state)
            val form = assertNotNull(state.cardAuthorizationRequest)
            state.close()
            val gets = authorizations.getCalls.size
            advanceTimeBy(POLL * 4)
            runCurrent()
            assertEquals(gets, authorizations.getCalls.size)
            assertEquals(1, authorizations.requestCalls.size)
            assertFalse(form.requested)
        }

    @Test
    fun aNotifiedFolioClosedRefusalRereadsTheFolio() =
        runTest {
            authorizations.request = { _, _ ->
                throw ApiError.Problem(409, "FOLIO_CLOSED", null, emptyList())
            }
            val state = started()
            val reads = folios.folioCalls.size
            pending(state)
            assertNotNull(state.cardAuthorizationRequest?.message)
            assertTrue(folios.folioCalls.size > reads)
        }
}
