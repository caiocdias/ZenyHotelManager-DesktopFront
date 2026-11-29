package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** A seção "Pessoal": as abas "Setores" e "Turnos", só leitura sem `staff.employees.manage`. */
@OptIn(ExperimentalTestApi::class)
class StaffConfigSectionTest {
    private val read = setOf(STAFF_EMPLOYEES_READ)
    private val manage = setOf(STAFF_EMPLOYEES_READ, STAFF_EMPLOYEES_MANAGE)

    @Test
    fun withEmployeesReadTheTabsAreReadOnly() =
        runComposeUiTest {
            val source = FakeStaffConfigSource()
            setContent { ZenyTheme { StaffConfigSection(source, "s-1", read) } }
            waitForIdle()
            onNodeWithTag("staff-config-tab-DEPARTMENTS").assertExists()
            onNodeWithTag("staff-config-tab-SHIFTS").assertExists()
            onNodeWithTag("departments-read-only").assertExists()
            onNodeWithTag("departments-create").assertDoesNotExist()
            onNodeWithTag("departments-toggle-$DEPARTMENT_RECEPTION").assertDoesNotExist()
            onNodeWithTag("departments-show-inactive").assertDoesNotExist()
            onNodeWithTag("departments-row-$DEPARTMENT_RECEPTION").assertExists()
            onNodeWithTag("staff-config-tab-SHIFTS").performClick()
            waitForIdle()
            onNodeWithTag("shifts-read-only").assertExists()
            onNodeWithTag("shifts-create").assertDoesNotExist()
            onNodeWithTag("shifts-row-$SHIFT_NIGHT").assertExists()
        }

    @Test
    fun withOnlyScheduleReadThereIsNoTabOfThisSlice() =
        runComposeUiTest {
            val source = FakeStaffConfigSource()
            setContent { ZenyTheme { StaffConfigSection(source, "s-1", setOf(STAFF_SCHEDULE_READ)) } }
            waitForIdle()
            onNodeWithTag("staff-config-tab-DEPARTMENTS").assertDoesNotExist()
            onNodeWithTag("staff-config-tab-SHIFTS").assertDoesNotExist()
            onNodeWithText(StaffConfigText.NO_TAB).assertExists()
            assertEquals(0, source.departmentListReads, "sem a permissão, nem se lê")
        }

    @Test
    fun creatingADepartmentFromTheTabSendsItOnce() =
        runComposeUiTest {
            val source = FakeStaffConfigSource()
            setContent { ZenyTheme { StaffConfigSection(source, "s-1", manage) } }
            waitForIdle()
            onNodeWithTag("departments-create").performClick()
            onNodeWithTag("departments-name").performTextInput("Eventos externos")
            onNodeWithTag("departments-save").performScrollTo().performClick()
            waitForIdle()
            assertEquals(listOf("Eventos externos"), source.departmentCreates)
            onNodeWithTag("departments-row-$DEPARTMENT_NEW").assertExists()
        }

    @Test
    fun creatingAShiftFromTheTabSendsDepartmentAndTimes() =
        runComposeUiTest {
            val source = FakeStaffConfigSource()
            setContent { ZenyTheme { StaffConfigSection(source, "s-1", manage) } }
            waitForIdle()
            onNodeWithTag("staff-config-tab-SHIFTS").performClick()
            waitForIdle()
            onNodeWithTag("shifts-create").performClick()
            onNodeWithTag("shifts-department-$DEPARTMENT_CUSTOM").performScrollTo().performClick()
            onNodeWithTag("shifts-name").performTextInput("Tarde")
            onNodeWithTag("shifts-start").performTextClearance()
            onNodeWithTag("shifts-start").performTextInput("14:00")
            onNodeWithTag("shifts-end").performTextClearance()
            onNodeWithTag("shifts-end").performTextInput("22:00")
            onNodeWithTag("shifts-save").performScrollTo().performClick()
            waitForIdle()
            val sent = source.shiftCreates.single()
            assertEquals(DEPARTMENT_CUSTOM, sent.departmentId)
            assertEquals("14:00", sent.start.toString())
            onNodeWithTag("shifts-row-$SHIFT_NEW").assertExists()
        }
}
