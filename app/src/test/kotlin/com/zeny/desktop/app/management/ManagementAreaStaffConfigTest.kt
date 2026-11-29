package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

/** A seção "Pessoal" dentro da "Gestão": com `staff.employees.read` ou `staff.schedule.read`. */
@OptIn(ExperimentalTestApi::class)
class ManagementAreaStaffConfigTest {
    private fun connection(
        source: StaffConfigSource? = FakeStaffConfigSource(),
        asked: MutableList<String> = mutableListOf(),
    ): ServerConnection {
        val flow = MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false))
        return Proxy.newProxyInstance(
            ServerConnection::class.java.classLoader,
            arrayOf(ServerConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getState" -> {
                    flow
                }

                "hotelSettingsSource" -> {
                    null
                }

                "staffConfigSource" -> {
                    asked += method.name
                    source
                }

                "close" -> {
                    Unit
                }

                else -> {
                    error("chamada inesperada: ${method.name}")
                }
            }
        } as ServerConnection
    }

    @Test
    fun withEmployeesReadTheStaffSectionAppearsReadOnly() =
        runComposeUiTest {
            val source = FakeStaffConfigSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(STAFF_EMPLOYEES_READ), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-STAFF").assertExists()
            onNodeWithTag("staff-config-tab-DEPARTMENTS").assertExists()
            onNodeWithTag("departments-read-only").assertExists()
            onNodeWithTag("departments-create").assertDoesNotExist()
            assertEquals(1, source.departmentListReads)
        }

    @Test
    fun withScheduleReadAloneTheStaffSectionOffersOnlyThePatternsTab() =
        runComposeUiTest {
            setContent { ZenyTheme { ManagementArea(connection(), "s-1", setOf(STAFF_SCHEDULE_READ), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-STAFF").assertExists()
            onNodeWithTag("staff-config-tab-DEPARTMENTS").assertDoesNotExist()
            onNodeWithTag("staff-config-tab-PATTERNS").assertExists()
        }

    @Test
    fun withoutStaffReadNeitherTheSectionNorTheSourceIsAsked() =
        runComposeUiTest {
            val asked = mutableListOf<String>()
            setContent {
                ZenyTheme {
                    ManagementArea(
                        connection(asked = asked),
                        "s-1",
                        setOf(STAFF_EMPLOYEES_MANAGE, STAFF_SCHEDULE_MANAGE),
                        {},
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("management-section-STAFF").assertDoesNotExist()
            assertEquals(emptyList(), asked)
        }
}
