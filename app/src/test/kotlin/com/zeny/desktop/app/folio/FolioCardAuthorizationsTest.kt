package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.sdk.model.FolioResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"
private const val POLL = 5_000L

/** As cauções integradas no `FolioState`: quando a seção e a ação existem, a falha isolada e o fechamento. */
@OptIn(ExperimentalCoroutinesApi::class)
class FolioCardAuthorizationsTest {
    private val folios = FakeFolioSource()
    private val receipts = FakeReceiptRequestSource()
    private val authorizations = FakeCardAuthorizationSource()

    private fun TestScope.started(
        withPort: Boolean = true,
        permissions: Set<String> = setOf(READ, RECEIVE),
        terminals: List<String> = listOf("RECEPCAO_01"),
    ): FolioState {
        receipts.terminals = { terminals }
        val wiring =
            FolioWiring(
                folios,
                permissions,
                { it.run(null) },
                null,
                null,
                receipts = receipts,
                cardAuthorizations = authorizations.takeIf { withPort },
            )
        return FolioState(wiring, backgroundScope, FOLIO_ID.toString()).also {
            it.start()
            runCurrent()
        }
    }

    @Test
    fun withoutThePortNothingIsCalledAndNothingAppears() =
        runTest {
            val state = started(withPort = false)
            assertNull(state.cardAuthorizations)
            assertEquals(0, authorizations.pageCalls)
        }

    @Test
    fun withoutReadPermissionThereIsNoSection() =
        runTest {
            val state = started(permissions = setOf(RECEIVE))
            assertNull(state.cardAuthorizations)
            assertEquals(0, authorizations.pageCalls)
        }

    @Test
    fun emptyListWithoutTerminalHasNeitherSectionNorAction() =
        runTest {
            val state = started(terminals = emptyList())
            val section = assertNotNull(state.cardAuthorizations)
            assertEquals(1, authorizations.pageCalls)
            assertFalse(section.visible)
            assertFalse(state.canRequestCardAuthorization)
        }

    @Test
    fun emptyListWithTerminalPermissionAndOpenFolioShowsSectionWithTheAction() =
        runTest {
            val state = started()
            val section = assertNotNull(state.cardAuthorizations)
            assertTrue(state.canRequestCardAuthorization)
            assertEquals(state.canRequestCard, state.canRequestCardAuthorization)
            assertTrue(section.visible)
            assertTrue(section.loaded)
            assertTrue(section.items.isEmpty())
        }

    @Test
    fun withoutReceivePermissionThereIsNoAction() =
        runTest {
            val state = started(permissions = setOf(READ))
            assertFalse(state.canRequestCardAuthorization)
            assertFalse(assertNotNull(state.cardAuthorizations).visible)
        }

    @Test
    fun aClosedFolioHasNoAction() =
        runTest {
            folios.folio = { folioOf(status = FolioResponse.Status.CLOSED) }
            val state = started()
            assertFalse(state.canRequestCardAuthorization)
            assertFalse(assertNotNull(state.cardAuthorizations).visible)
        }

    @Test
    fun listWithItemsAndNoTerminalShowsSectionWithoutAction() =
        runTest {
            authorizations.page = { CardAuthorizationPage(listOf(cardAuthorizationOf()), null) }
            val state = started(terminals = emptyList())
            assertTrue(assertNotNull(state.cardAuthorizations).visible)
            assertFalse(state.canRequestCardAuthorization)
        }

    @Test
    fun aFailedReadDoesNotTouchTheFolioErrorNorTheOtherSections() =
        runTest {
            authorizations.page = { throw IOException("rede") }
            val state = started()
            val section = assertNotNull(state.cardAuthorizations)
            assertEquals(CardAuthorizationText.READ_FAILED, section.error)
            assertNull(state.error)
            assertNotNull(state.view)
            assertTrue(state.canRequestCardAuthorization)
            assertTrue(section.visible)
        }

    @Test
    fun aFailedReadWithoutTheActionLeavesTheSectionHidden() =
        runTest {
            authorizations.page = { throw IOException("rede") }
            val state = started(terminals = emptyList())
            assertFalse(assertNotNull(state.cardAuthorizations).visible)
            assertNull(state.error)
        }

    @Test
    fun theFolioReloadRereadsTheAuthorizations() =
        runTest {
            val state = started()
            state.reload()
            runCurrent()
            assertEquals(2, authorizations.pageCalls)
        }

    @Test
    fun rereadsEveryFiveSecondsAndClosingTheFolioStopsIt() =
        runTest {
            authorizations.page = { CardAuthorizationPage(listOf(cardAuthorizationOf(status = "PENDING")), null) }
            val state = started()
            advanceTimeBy(POLL + 1)
            runCurrent()
            assertEquals(2, authorizations.pageCalls)
            state.close()
            advanceTimeBy(POLL * 3)
            runCurrent()
            assertEquals(2, authorizations.pageCalls)
        }
}
