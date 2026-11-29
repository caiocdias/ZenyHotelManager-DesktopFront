package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.ChecklistItemDto
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

/** A seção "Checklists" dentro da "Gestão": com `checklists.templates.read` ou `checklists.routines.read`. */
@OptIn(ExperimentalTestApi::class)
class ManagementAreaChecklistConfigTest {
    private fun connection(config: ChecklistConfigSource? = FakeChecklistConfigSource()): ServerConnection {
        val flow = MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false))
        return Proxy.newProxyInstance(
            ServerConnection::class.java.classLoader,
            arrayOf(ServerConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getState" -> flow
                "hotelSettingsSource", "roomRegistrySource", "staffConfigSource" -> null
                "checklistConfigSource" -> config
                "close" -> Unit
                else -> error("chamada inesperada: ${method.name}")
            }
        } as ServerConnection
    }

    @Test
    fun withTemplatesReadTheSectionAppearsReadOnly() =
        runComposeUiTest {
            val config = FakeChecklistConfigSource()
            setContent { ZenyTheme { ManagementArea(connection(config), "s-1", setOf(CHECKLIST_TEMPLATES_READ), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-CHECKLIST_CONFIG").assertExists()
            onNodeWithTag("checklist-config-tab-TEMPLATES").assertExists()
            onNodeWithTag("checklist-templates-read-only").assertExists()
            onNodeWithTag("checklist-templates-create").assertDoesNotExist()
            onNodeWithTag("checklist-templates-row-$TEMPLATE_B").assertExists()
            assertEquals(1, config.listReads)
        }

    @Test
    fun withRoutinesReadAloneTheSectionShowsOnlyTheRoutinesTabReadOnly() =
        runComposeUiTest {
            setContent { ZenyTheme { ManagementArea(connection(), "s-1", setOf(CHECKLIST_ROUTINES_READ), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-CHECKLIST_CONFIG").assertExists()
            onNodeWithTag("checklist-config-tab-TEMPLATES").assertDoesNotExist()
            onNodeWithTag("checklist-config-tab-ROUTINES").assertExists()
            onNodeWithTag("checklist-routines-read-only").assertExists()
            onNodeWithTag("checklist-routines-create").assertDoesNotExist()
            onNodeWithTag("checklist-routines-row-$ROUTINE_A").assertExists()
        }

    @Test
    fun theRoutinesTabAppearsAlongsideTheTemplatesTabAndSwitches() =
        runComposeUiTest {
            val permissions = setOf(CHECKLIST_TEMPLATES_READ, CHECKLIST_ROUTINES_READ)
            setContent { ZenyTheme { ManagementArea(connection(), "s-1", permissions, {}) } }
            waitForIdle()
            onNodeWithTag("checklist-config-tab-TEMPLATES").assertExists()
            onNodeWithTag("checklist-config-tab-ROUTINES").performClick()
            waitForIdle()
            onNodeWithTag("checklist-routines-row-$ROUTINE_A").assertExists()
        }

    @Test
    fun creatingAWeeklyRoutineFromTheTabSendsItOnce() =
        runComposeUiTest {
            val config = FakeChecklistConfigSource()
            val permissions =
                setOf(
                    CHECKLIST_ROUTINES_READ,
                    CHECKLIST_ROUTINES_MANAGE,
                    CHECKLIST_TEMPLATES_READ,
                    "staff.employees.read",
                    ROOMS_REGISTRY_READ,
                )
            setContent { ZenyTheme { ManagementArea(connection(config), "s-1", permissions, {}) } }
            waitForIdle()
            onNodeWithTag("checklist-config-tab-ROUTINES").performClick()
            waitForIdle()
            onNodeWithTag("checklist-routines-create").performClick()
            onNodeWithTag("checklist-routines-name").performTextInput("Vistoria semanal")
            onNodeWithTag("checklist-routines-template-$TEMPLATE_B").performScrollTo().performClick()
            onNodeWithTag("checklist-routines-department-$DEPARTMENT_2").performScrollTo().performClick()
            onNodeWithTag("checklist-routines-frequency-WEEKLY").performScrollTo().performClick()
            onNodeWithTag("checklist-routines-weekday-FRIDAY").performScrollTo().performClick()
            onNodeWithTag("checklist-routines-dueAt").performScrollTo().performTextInput("06:00")
            onNodeWithTag("checklist-routines-area-$AREA_1").performScrollTo().performClick()
            onNodeWithTag("checklist-routines-save").performScrollTo().performClick()
            waitForIdle()
            val sent = config.routineCreates.single()
            assertEquals(listOf(java.time.DayOfWeek.FRIDAY), sent.weekdays)
            assertEquals(DEPARTMENT_2, sent.departmentId)
            assertEquals("rooms.area", sent.location?.type)
            onNodeWithTag("checklist-routines-row-$ROUTINE_NEW").assertExists()
        }

    @Test
    fun withoutAnyChecklistReadNeitherTheSectionNorTheSourceIsAsked() =
        runComposeUiTest {
            setContent {
                ZenyTheme { ManagementArea(connection(), "s-1", setOf(CHECKLIST_TEMPLATES_MANAGE), {}) }
            }
            waitForIdle()
            onNodeWithTag("management-section-CHECKLIST_CONFIG").assertDoesNotExist()
        }

    @Test
    fun creatingATemplateWithARequiredPhotoFromTheTabSendsItOnce() =
        runComposeUiTest {
            val config = FakeChecklistConfigSource()
            val permissions = setOf(CHECKLIST_TEMPLATES_READ, CHECKLIST_TEMPLATES_MANAGE)
            setContent { ZenyTheme { ManagementArea(connection(config), "s-1", permissions, {}) } }
            waitForIdle()
            onNodeWithTag("checklist-templates-create").performClick()
            onNodeWithTag("checklist-templates-name").performTextInput("Vistoria final")
            onNodeWithTag("checklist-templates-context-MAINTENANCE").performScrollTo().performClick()
            onNodeWithTag("checklist-templates-section-add").performScrollTo().performClick()
            onNodeWithTag("checklist-templates-section-title-0").performScrollTo().performTextInput("Banheiro")
            onNodeWithTag("checklist-templates-item-add-0").performScrollTo().performClick()
            onNodeWithTag("checklist-templates-item-label-0-0").performScrollTo().performTextInput("Foto do box")
            onNodeWithTag("checklist-templates-item-type-0-0-PHOTO").performScrollTo().performClick()
            onNodeWithTag("checklist-templates-item-required-0-0").performScrollTo().performClick()
            onNodeWithTag("checklist-templates-save").performScrollTo().performClick()
            waitForIdle()
            val sent = config.creates.single()
            assertEquals("Vistoria final", sent.name)
            val item =
                sent.sections
                    .single()
                    .items
                    .single()
            assertEquals("foto_do_box", item.key)
            assertEquals(ChecklistItemDto.Type.PHOTO, item.type)
            assertEquals(true, item.required)
            onNodeWithTag("checklist-templates-row-$TEMPLATE_NEW").assertExists()
        }
}
