package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.reception.FakeReceptionSource
import com.zeny.desktop.app.reception.ReceptionSource
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

/** A seção "FNRH" dentro da área "Gestão": por permissão, com a fila só com `fnrh.submissions.read`. */
@OptIn(ExperimentalTestApi::class)
class ManagementAreaFnrhTest {
    private fun connection(
        fnrh: FnrhSource?,
        reception: ReceptionSource? = FakeReceptionSource(),
    ): ServerConnection {
        val flow = MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false))
        return Proxy.newProxyInstance(
            ServerConnection::class.java.classLoader,
            arrayOf(ServerConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getState" -> flow

                "fnrhSource" -> fnrh

                "receptionSource" -> reception

                "hotelSettingsSource", "roomRegistrySource", "rateRegistrySource", "rateCatalogSource",
                "ratePricingSource", "accessSource", "financeRegistrySource", "groupsSource", "auditSource",
                -> null

                "close" -> Unit

                else -> error("chamada inesperada: ${method.name}")
            }
        } as ServerConnection
    }

    @Test
    fun queueTabAppearsWithSubmissionsRead() =
        runComposeUiTest {
            val fnrh = FakeFnrhSource()
            setContent { ZenyTheme { ManagementArea(connection(fnrh), "s-1", setOf(FNRH_SUBMISSIONS_READ), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-FNRH").assertExists()
            onNodeWithTag("fnrh-tab-QUEUE").assertExists()
            onNodeWithTag("fnrh-row-${fnrhId(1)}").assertExists()
            onNodeWithTag("fnrh-open-${fnrhId(1)}").assertDoesNotExist()
            assertEquals(1, fnrh.reads)
        }

    @Test
    fun settingsManageAloneShowsTheConfigurationTabsWithoutTheQueue() =
        runComposeUiTest {
            val fnrh = FakeFnrhSource()
            setContent { ZenyTheme { ManagementArea(connection(fnrh), "s-1", setOf(FNRH_SETTINGS_MANAGE), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-FNRH").assertExists()
            onNodeWithTag("fnrh-tab-QUEUE").assertDoesNotExist()
            onNodeWithTag("fnrh-tab-SETTINGS").assertExists()
            onNodeWithTag("fnrh-tab-REQUESTERS").assertExists()
            onNodeWithTag("fnrh-tab-DOMAINS").assertExists()
            onNodeWithTag("fnrh-settings-save").assertExists()
            assertEquals(0, fnrh.reads)
        }

    @Test
    fun withoutFnrhPermissionsTheSectionStaysOut() =
        runComposeUiTest {
            val fnrh = FakeFnrhSource()
            setContent { ZenyTheme { ManagementArea(connection(fnrh), "s-1", setOf("audit.read"), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-FNRH").assertDoesNotExist()
            assertEquals(0, fnrh.reads)
        }

    @Test
    fun reservationReadAddsTheDetailLink() =
        runComposeUiTest {
            val permissions = setOf(FNRH_SUBMISSIONS_READ, DETAIL_RESERVATIONS_READ)
            setContent { ZenyTheme { ManagementArea(connection(FakeFnrhSource()), "s-1", permissions, {}) } }
            waitForIdle()
            onNodeWithTag("fnrh-open-${fnrhId(1)}").assertExists()
        }
}
