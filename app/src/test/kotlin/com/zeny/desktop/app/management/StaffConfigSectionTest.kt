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

/** A seção "Pessoal": as abas de setores, turnos, colaboradores e padrões, só leitura sem a permissão de escrita. */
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
    fun withOnlyScheduleReadOnlyThePatternsTabAppears() =
        runComposeUiTest {
            val source = FakeStaffConfigSource()
            setContent { ZenyTheme { StaffConfigSection(source, "s-1", setOf(STAFF_SCHEDULE_READ)) } }
            waitForIdle()
            onNodeWithTag("staff-config-tab-DEPARTMENTS").assertDoesNotExist()
            onNodeWithTag("staff-config-tab-SHIFTS").assertDoesNotExist()
            onNodeWithTag("staff-config-tab-EMPLOYEES").assertDoesNotExist()
            onNodeWithTag("staff-config-tab-PATTERNS").assertExists()
            onNodeWithTag("patterns-read-only").assertExists()
            onNodeWithTag("patterns-create").assertDoesNotExist()
            onNodeWithTag("patterns-toggle-$PATTERN_FIXED").assertDoesNotExist()
            onNodeWithTag("patterns-reminder").assertExists()
            assertEquals(0, source.departmentListReads, "sem a permissão, nem se lê")
        }

    @Test
    fun withNoStaffPermissionThereIsOnlyTheNotice() =
        runComposeUiTest {
            setContent { ZenyTheme { StaffConfigSection(FakeStaffConfigSource(), "s-1", emptySet()) } }
            waitForIdle()
            onNodeWithText(StaffConfigText.NO_TAB).assertExists()
        }

    @Test
    fun withEmployeesReadTheEmployeesTabIsReadOnly() =
        runComposeUiTest {
            val source = FakeStaffConfigSource()
            setContent { ZenyTheme { StaffConfigSection(source, "s-1", read) } }
            waitForIdle()
            onNodeWithTag("staff-config-tab-PATTERNS").assertDoesNotExist()
            onNodeWithTag("staff-config-tab-EMPLOYEES").performClick()
            waitForIdle()
            onNodeWithTag("employees-read-only").assertExists()
            onNodeWithTag("employees-create").assertDoesNotExist()
            onNodeWithTag("employees-toggle-$EMPLOYEE_ANA").assertDoesNotExist()
            onNodeWithTag("employees-row-$EMPLOYEE_ANA").assertExists()
        }

    @Test
    fun creatingAnEmployeeFromTheTabSendsItOnce() =
        runComposeUiTest {
            val source = FakeStaffConfigSource()
            setContent { ZenyTheme { StaffConfigSection(source, "s-1", manage, FakeAccessSource()) } }
            waitForIdle()
            onNodeWithTag("staff-config-tab-EMPLOYEES").performClick()
            waitForIdle()
            onNodeWithTag("employees-create").performClick()
            onNodeWithTag("employees-name").performTextInput("Carla Dias")
            onNodeWithTag("employees-position").performTextInput("Camareira")
            onNodeWithTag("employees-department-$DEPARTMENT_CUSTOM").performScrollTo().performClick()
            onNodeWithTag("employees-save").performScrollTo().performClick()
            waitForIdle()
            val sent = source.employeeCreates.single()
            assertEquals(
                Triple(DEPARTMENT_CUSTOM, "Carla Dias", "Camareira"),
                Triple(sent.departmentId, sent.name, sent.position),
            )
            onNodeWithTag("employees-row-$EMPLOYEE_NEW").assertExists()
        }

    @Test
    fun creatingAPatternFromTheTabSendsItOnceAndRemindsToGenerate() =
        runComposeUiTest {
            val source = FakeStaffConfigSource()
            val permissions = setOf(STAFF_EMPLOYEES_READ, STAFF_SCHEDULE_READ, STAFF_SCHEDULE_MANAGE)
            setContent { ZenyTheme { StaffConfigSection(source, "s-1", permissions) } }
            waitForIdle()
            onNodeWithTag("staff-config-tab-PATTERNS").performClick()
            waitForIdle()
            onNodeWithTag("patterns-create").performClick()
            onNodeWithTag("patterns-employee-$EMPLOYEE_ANA").performScrollTo().performClick()
            onNodeWithTag("patterns-shift-$SHIFT_MORNING").performScrollTo().performClick()
            onNodeWithTag("patterns-startsOn").performTextInput("01/12/2026")
            onNodeWithTag("patterns-save").performScrollTo().performClick()
            waitForIdle()
            assertEquals(SHIFT_MORNING, source.patternCreates.single().shiftId)
            onNodeWithText(StaffConfigText.PATTERN_CREATED).assertExists()
            onNodeWithTag("patterns-row-$PATTERN_NEW").assertExists()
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

    @Test
    fun theBuildTabAppearsWithScheduleReadAndHidesTheButtonsWithoutManage() =
        runComposeUiTest {
            val source = FakeStaffConfigSource()
            setContent { ZenyTheme { StaffConfigSection(source, "s-1", setOf(STAFF_SCHEDULE_READ)) } }
            waitForIdle()
            onNodeWithTag("staff-config-tab-BUILD").performClick()
            waitForIdle()
            onNodeWithTag("schedule-build-read-only").assertExists()
            onNodeWithTag("schedule-build-generate").assertDoesNotExist()
            onNodeWithTag("schedule-build-record").assertDoesNotExist()
        }

    @Test
    fun withoutScheduleReadThereIsNoBuildTab() =
        runComposeUiTest {
            val source = FakeStaffConfigSource()
            setContent { ZenyTheme { StaffConfigSection(source, "s-1", read) } }
            waitForIdle()
            onNodeWithTag("staff-config-tab-BUILD").assertDoesNotExist()
        }

    @Test
    fun generatingFromTheBuildTabSendsTheWeekOnceAndShowsTheCounts() =
        runComposeUiTest {
            val source = FakeStaffConfigSource()
            val permissions = setOf(STAFF_EMPLOYEES_READ, STAFF_SCHEDULE_READ, STAFF_SCHEDULE_MANAGE)
            setContent { ZenyTheme { StaffConfigSection(source, "s-1", permissions) } }
            waitForIdle()
            onNodeWithTag("staff-config-tab-BUILD").performClick()
            waitForIdle()
            onNodeWithTag("schedule-build-generate").performScrollTo().performClick()
            waitForIdle()
            assertEquals(1, source.generations.size)
            onNodeWithTag("schedule-build-generation-result").assertExists()
            onNodeWithTag("schedule-build-record").performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag("schedule-build-error-employeeId").assertExists()
            assertEquals(0, source.recordings.size)
        }

    @Test
    fun deactivatingAnEmployeeAsksWithTheRealConsequence() =
        runComposeUiTest {
            val source = FakeStaffConfigSource()
            setContent { ZenyTheme { StaffConfigSection(source, "s-1", manage, FakeAccessSource()) } }
            waitForIdle()
            onNodeWithTag("staff-config-tab-EMPLOYEES").performClick()
            waitForIdle()
            onNodeWithTag("employees-toggle-$EMPLOYEE_ANA").performScrollTo().performClick()
            waitForIdle()
            onNodeWithText(StaffConfigText.employeeDeactivateQuestion("Ana Souza")).assertExists()
        }

    @Test
    fun anEmployeeCreatedInOneTabShowsInTheOthersWithoutLeavingTheSection() =
        runComposeUiTest {
            val source = FakeStaffConfigSource()
            val all = setOf(STAFF_EMPLOYEES_READ, STAFF_EMPLOYEES_MANAGE, STAFF_SCHEDULE_READ, STAFF_SCHEDULE_MANAGE)
            setContent { ZenyTheme { StaffConfigSection(source, "s-1", all, FakeAccessSource()) } }
            waitForIdle()
            onNodeWithTag("staff-config-tab-PATTERNS").performClick()
            waitForIdle()
            onNodeWithTag("staff-config-tab-BUILD").performClick()
            waitForIdle()
            onNodeWithTag("staff-config-tab-EMPLOYEES").performClick()
            waitForIdle()
            onNodeWithTag("employees-create").performClick()
            onNodeWithTag("employees-name").performTextInput("Carla Dias")
            onNodeWithTag("employees-position").performTextInput("Camareira")
            onNodeWithTag("employees-department-$DEPARTMENT_CUSTOM").performScrollTo().performClick()
            onNodeWithTag("employees-save").performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag("staff-config-tab-PATTERNS").performClick()
            waitForIdle()
            onNodeWithTag("patterns-filter-$EMPLOYEE_NEW").assertExists()
            onNodeWithTag("staff-config-tab-BUILD").performClick()
            waitForIdle()
            onNodeWithTag("schedule-build-entry-employee-$EMPLOYEE_NEW").assertExists()
        }
}
