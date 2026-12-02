package com.zeny.desktop.app.reservations

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.reception.DayPanelState
import com.zeny.desktop.app.reception.FakeReceptionSource
import com.zeny.desktop.app.reception.HolderSummary
import com.zeny.desktop.app.reception.ReceptionScreen
import com.zeny.desktop.app.reception.ReceptionSource
import com.zeny.desktop.app.reception.ReservationDetailState
import com.zeny.desktop.core.facade.ReservationCardToken
import com.zeny.desktop.design.theme.ZenyTheme
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private const val OWN_MANAGE = "reservations.reservations.manage"
private const val OWN_READ = "reservations.reservations.read"
private const val REMOVE_TAG = "card-token-remove-t-1"
private val ownId = Uuid.parse("22000000-0000-0000-0000-0000000000a1")

/** A recepção falsa com um token ativo na reserva [ownId]. */
private fun ownSource(): ReceptionSource {
    val base = FakeReceptionSource()
    val detail = confirmDetail(ownId, code = "R-A1", status = "CONFIRMED")
    base.reservations[ownId.toString()] = detail
    base.holders[detail.holderGuestId.toString()] = HolderSummary("Maria Souza", null)
    base.ratePlans[detail.reservation.ratePlanId.toString()] = "Tarifa"
    base.histories[ownId.toString()] = emptyList()
    val token =
        ReservationCardToken(
            "t-1",
            "VISA",
            "4242",
            12,
            2030,
            "ACTIVE",
            "Titular Demo",
            "2026-11-01T10:00:00Z",
            null,
            null,
        )
    return object : ReceptionSource by base {
        override suspend fun cardTokens(id: String) = if (id == ownId.toString()) listOf(token) else emptyList()
    }
}

private fun ownActions(permissions: Set<String>) =
    ReservationsActions(
        permissions,
        change = { error("não usado") },
        confirm = { error("não usado") },
        confirmation = { _, _ -> error("não usado") },
    )

/** Os donos do painel de detalhe que oferecem a remoção de cartão só com `reservations.reservations.manage`. */
@OptIn(ExperimentalTestApi::class)
class CardTokensOwnersAtaqueTest {
    private fun ComposeUiTest.hasTag(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeUiTest.hasText(text: String) = onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeUiTest.reservations(actions: ReservationsActions?) {
        val source = ownSource()
        setContent {
            val scope = rememberCoroutineScope()
            val search = remember { ReservationSearchState(FakeReservationSearchSource(), scope, pageSize = 2) }
            val detail = remember { ReservationDetailState(source, scope) }
            ZenyTheme { ReservationsScreen(search, detail, actions) }
            remember(search) {
                search.start()
                detail.open(ownId.toString())
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.pending(actions: ReservationsActions?) {
        val source = ownSource()
        setContent {
            val scope = rememberCoroutineScope()
            val now = Instant.parse("2026-11-13T12:00:00Z")
            val lists = remember { PendingListsState(FakePendingSource(), scope, { now }) }
            val detail = remember { ReservationDetailState(source, scope).also { it.open(ownId.toString()) } }
            ZenyTheme { PendingTab(lists, detail, actions) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.reception(permissions: Set<String>) {
        val source = ownSource()
        setContent {
            val scope = rememberCoroutineScope()
            val panel = remember { DayPanelState(source, scope, permissions) }
            val detail = remember { ReservationDetailState(source, scope).also { it.open(ownId.toString()) } }
            ZenyTheme { ReceptionScreen(panel, detail) }
        }
        waitForIdle()
    }

    @Test
    fun receptionOffersRemovalOnlyWithManageInTheEffectivePermissions() {
        runComposeUiTest {
            reception(setOf(OWN_MANAGE, OWN_READ))
            assertTrue(hasTag(REMOVE_TAG))
        }
        runComposeUiTest {
            reception(setOf(OWN_READ, "frontdesk.stays.checkin", "frontdesk.stays.checkout"))
            assertTrue(hasText("Garantia com cartão"))
            assertFalse(hasTag(REMOVE_TAG))
        }
    }

    @Test
    fun reservationsOffersRemovalWithManage() =
        runComposeUiTest {
            reservations(ownActions(setOf(OWN_MANAGE, OWN_READ)))

            assertTrue(hasText("Garantia com cartão"))
            assertTrue(hasTag(REMOVE_TAG))
        }

    @Test
    fun reservationsShowsCardsWithoutRemovalWithReadOnly() =
        runComposeUiTest {
            reservations(ownActions(setOf(OWN_READ)))

            assertTrue(hasText("Garantia com cartão"))
            assertFalse(hasTag(REMOVE_TAG))
        }

    @Test
    fun reservationsWithoutActionsIsReadOnly() =
        runComposeUiTest {
            reservations(null)

            assertTrue(hasText("Garantia com cartão"))
            assertFalse(hasTag(REMOVE_TAG))
        }

    @Test
    fun pendingOffersRemovalOnlyWithManage() {
        runComposeUiTest {
            pending(ownActions(setOf(OWN_MANAGE, OWN_READ)))
            assertTrue(hasTag(REMOVE_TAG))
        }
        runComposeUiTest {
            pending(ownActions(setOf(OWN_READ)))
            assertTrue(hasText("Garantia com cartão"))
            assertFalse(hasTag(REMOVE_TAG))
        }
    }
}
