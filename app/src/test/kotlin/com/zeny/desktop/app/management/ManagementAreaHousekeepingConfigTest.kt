package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

/** A seção "Governança" dentro da "Gestão": só com `housekeeping.config.read`, e a aba "Tipos de limpeza". */
@OptIn(ExperimentalTestApi::class)
class ManagementAreaHousekeepingConfigTest {
    private val read = setOf(HOUSEKEEPING_CONFIG_READ)

    private fun connection(config: HousekeepingConfigSource? = FakeHousekeepingConfigSource()): ServerConnection {
        val flow = MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false))
        return Proxy.newProxyInstance(
            ServerConnection::class.java.classLoader,
            arrayOf(ServerConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getState" -> flow
                "hotelSettingsSource", "roomRegistrySource", "checklistConfigSource" -> null
                "housekeepingConfigSource" -> config
                "close" -> Unit
                else -> error("chamada inesperada: ${method.name}")
            }
        } as ServerConnection
    }

    @Test
    fun withConfigReadTheHousekeepingConfigSectionAppearsReadOnly() =
        runComposeUiTest {
            val config = FakeHousekeepingConfigSource()
            setContent { ZenyTheme { ManagementArea(connection(config), "s-1", read, {}) } }
            waitForIdle()
            onNodeWithTag("management-section-HOUSEKEEPING_CONFIG").assertExists()
            onNodeWithTag("housekeeping-config-tab-TYPES").assertExists()
            onNodeWithTag("cleaning-types-read-only").assertExists()
            onNodeWithTag("cleaning-types-create").assertDoesNotExist()
            onNodeWithTag("cleaning-types-row-$CLEANING_TYPE_CHECKOUT").assertExists()
            assertEquals(1, config.typeReads)
        }

    @Test
    fun withoutConfigReadNeitherTheSectionNorTheSourceIsAsked() =
        runComposeUiTest {
            setContent {
                ZenyTheme { ManagementArea(connection(), "s-1", setOf(HOUSEKEEPING_CONFIG_MANAGE), {}) }
            }
            waitForIdle()
            onNodeWithTag("management-section-HOUSEKEEPING_CONFIG").assertDoesNotExist()
        }

    @Test
    fun creatingATypeFromTheTabSendsItOnce() =
        runComposeUiTest {
            val config = FakeHousekeepingConfigSource()
            val permissions =
                setOf(
                    HOUSEKEEPING_CONFIG_READ,
                    HOUSEKEEPING_CONFIG_MANAGE,
                    CHECKLIST_TEMPLATES_READ,
                    ROOMS_REGISTRY_READ,
                )
            setContent { ZenyTheme { ManagementArea(connection(config), "s-1", permissions, {}) } }
            waitForIdle()
            onNodeWithTag("cleaning-types-create").performClick()
            onNodeWithTag("cleaning-types-code").performTextInput("retoque")
            onNodeWithTag("cleaning-types-name").performTextInput("Retoque")
            onNodeWithTag("cleaning-types-defaultPriority").performTextClearance()
            onNodeWithTag("cleaning-types-defaultPriority").performTextInput("2")
            onNodeWithTag("cleaning-types-credit-add").performScrollTo().performClick()
            onNodeWithTag("cleaning-types-credit-type-0-$ROOM_TYPE_SUITE").performScrollTo().performClick()
            onNodeWithTag("cleaning-types-credit-value-0").performScrollTo().performTextInput("4")
            onNodeWithTag("cleaning-types-template-$TEMPLATE_OTHER").performScrollTo().performClick()
            onNodeWithTag("cleaning-types-save").performScrollTo().performClick()
            waitForIdle()
            val sent = config.creates.single()
            assertEquals("RETOQUE", sent.code)
            assertEquals(2, sent.defaultPriority)
            assertEquals(TEMPLATE_OTHER, sent.checklistTemplateId)
            assertEquals(listOf(ROOM_TYPE_SUITE to 4), sent.credits.map { it.roomTypeId to it.credits })
            onNodeWithTag("cleaning-types-row-$CLEANING_TYPE_NEW").assertExists()
        }

    @Test
    fun schedulingACleaningFromTheTabShowsTheServerNextDue() =
        runComposeUiTest {
            val config = FakeHousekeepingConfigSource()
            val permissions = setOf(HOUSEKEEPING_CONFIG_READ, HOUSEKEEPING_CONFIG_MANAGE, ROOMS_REGISTRY_READ)
            setContent { ZenyTheme { ManagementArea(connection(config), "s-1", permissions, {}) } }
            waitForIdle()
            onNodeWithTag("management-section-HOUSEKEEPING_CONFIG").performClick()
            onNodeWithTag("housekeeping-config-tab-SCHEDULES").performClick()
            onNodeWithTag("scheduled-cleanings-create").performClick()
            onNodeWithTag("scheduled-cleanings-room-$ROOM_1").performScrollTo().performClick()
            onNodeWithTag("scheduled-cleanings-type-$CLEANING_TYPE_CHECKOUT").performScrollTo().performClick()
            onNodeWithTag("scheduled-cleanings-save").performScrollTo().performClick()
            waitForIdle()
            val sent = config.scheduleCreates.single()
            assertEquals(7, sent.frequencyDays)
            onNodeWithTag("scheduled-cleanings-row-$SCHEDULE_2").assertExists()
        }
}
