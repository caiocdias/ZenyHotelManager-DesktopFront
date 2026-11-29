package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

/** A seção "Grupos" dentro da área "Gestão": quando aparece e o que a aba "Inventário" oferece por permissão. */
@OptIn(ExperimentalTestApi::class)
class ManagementAreaGroupsTest {
    private fun connection(groups: GroupsSource? = FakeGroupsSource()): ServerConnection {
        val flow = MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false))
        return Proxy.newProxyInstance(
            ServerConnection::class.java.classLoader,
            arrayOf(ServerConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getState" -> flow

                "groupsSource" -> groups

                "hotelSettingsSource", "roomRegistrySource", "rateRegistrySource", "rateCatalogSource",
                "ratePricingSource", "accessSource", "financeRegistrySource",
                -> null

                "close" -> Unit

                else -> error("chamada inesperada: ${method.name}")
            }
        } as ServerConnection
    }

    @Test
    fun groupsSectionAppearsWithAvailabilityReadWithTheInventoryTab() =
        runComposeUiTest {
            setContent { ZenyTheme { ManagementArea(connection(), "s-1", setOf(RESERVATIONS_AVAILABILITY_READ), {}) } }
            onNodeWithTag("management-section-GROUPS").assertExists()
            onNodeWithTag("groups-tab-INVENTORY").assertExists()
        }

    @Test
    fun groupsSectionAppearsWithBlocksReadButWithoutTheInventoryTab() =
        runComposeUiTest {
            setContent { ZenyTheme { ManagementArea(connection(), "s-1", setOf(RESERVATIONS_BLOCKS_READ), {}) } }
            onNodeWithTag("management-section-GROUPS").assertExists()
            onNodeWithTag("groups-tab-INVENTORY").assertDoesNotExist()
        }

    @Test
    fun withoutGroupsPermissionsTheSectionIsAbsentAndAsksForNothing() =
        runComposeUiTest {
            val groups = FakeGroupsSource()
            setContent {
                ZenyTheme {
                    ManagementArea(
                        connection(groups = groups),
                        "s-1",
                        setOf("hotel.settings.read"),
                        {},
                    )
                }
            }
            onNodeWithTag("management-section-GROUPS").assertDoesNotExist()
            assertEquals(0, groups.inventoryReads.size)
        }

    @Test
    fun inventoryTabIsReadOnlyWithoutInventoryManage() =
        runComposeUiTest {
            setContent { ZenyTheme { ManagementArea(connection(), "s-1", setOf(RESERVATIONS_AVAILABILITY_READ), {}) } }
            waitForIdle()
            onNodeWithTag("inventory-read-only").assertExists()
            onNodeWithTag("inventory-limit-save").assertDoesNotExist()
            onNodeWithTag("inventory-recount-run").assertDoesNotExist()
        }

    @Test
    fun inventoryTabOffersLimitAndRecountWithInventoryManage() =
        runComposeUiTest {
            val permissions = setOf(RESERVATIONS_AVAILABILITY_READ, RESERVATIONS_INVENTORY_MANAGE)
            setContent { ZenyTheme { ManagementArea(connection(), "s-1", permissions, {}) } }
            waitForIdle()
            onNodeWithTag("inventory-read-only").assertDoesNotExist()
            onNodeWithTag("inventory-limit-save").assertExists()
            onNodeWithTag("inventory-recount-run").assertExists()
        }

    @Test
    fun blocksTabAppearsWithBlocksReadAndListsTheBlocksReadOnly() =
        runComposeUiTest {
            val groups = FakeGroupsSource().apply { blocks = listOf(roomBlockResponse(status = "ACTIVE")) }
            setContent {
                ZenyTheme { ManagementArea(connection(groups), "s-1", setOf(RESERVATIONS_BLOCKS_READ), {}) }
            }
            waitForIdle()
            onNodeWithTag("groups-tab-BLOCKS").assertExists()
            onNodeWithTag("groups-tab-INVENTORY").assertDoesNotExist()
            onNodeWithTag("blocks-row-$BLOCK_1").assertExists()
            onNodeWithTag("blocks-read-only").assertExists()
            onNodeWithTag("blocks-new").assertDoesNotExist()
            assertEquals("ACTIVE", groups.blockReads.first().first)
        }

    @Test
    fun blocksTabOffersNewWithBlocksManageAndOpensTheDetailWithEdit() =
        runComposeUiTest {
            val groups =
                FakeGroupsSource().apply {
                    blocks = listOf(roomBlockResponse(allocations = listOf(allocationResponse("2026-12-02"))))
                }
            val permissions = setOf(RESERVATIONS_BLOCKS_READ, RESERVATIONS_BLOCKS_MANAGE)
            setContent { ZenyTheme { ManagementArea(connection(groups), "s-1", permissions, {}) } }
            waitForIdle()
            onNodeWithTag("blocks-new").assertExists()
            onNodeWithTag("blocks-open-$BLOCK_1").performClick()
            waitForIdle()
            onNodeWithTag("blocks-detail").assertExists()
            onNodeWithTag("blocks-edit").assertExists()
            onNodeWithTag("blocks-master").assertExists()
        }
}
