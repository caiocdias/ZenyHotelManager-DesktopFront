package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.Test

/** As abas "Configuração", "Solicitantes" e "Domínios" da seção "FNRH" dentro da "Gestão": permissão e recusa `403`. */
@OptIn(ExperimentalTestApi::class)
class ManagementAreaFnrhTabsTest {
    private fun connection(fnrh: FnrhSource?): ServerConnection {
        val flow = MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false))
        return Proxy.newProxyInstance(
            ServerConnection::class.java.classLoader,
            arrayOf(ServerConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getState" -> flow

                "fnrhSource" -> fnrh

                "receptionSource", "hotelSettingsSource", "roomRegistrySource", "rateRegistrySource",
                "rateCatalogSource", "ratePricingSource", "accessSource", "financeRegistrySource", "groupsSource",
                "auditSource",
                -> null

                "close" -> Unit

                else -> error("chamada inesperada: ${method.name}")
            }
        } as ServerConnection
    }

    @Test
    fun domainsReadAloneShowsOnlyTheDomainsTabWithoutRefresh() =
        runComposeUiTest {
            val fnrh = FakeFnrhSource()
            setContent { ZenyTheme { ManagementArea(connection(fnrh), "s-1", setOf(FNRH_DOMAINS_READ), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-FNRH").assertExists()
            onNodeWithTag("fnrh-tab-DOMAINS").assertExists()
            onNodeWithTag("fnrh-tab-SETTINGS").assertDoesNotExist()
            onNodeWithTag("fnrh-tab-REQUESTERS").assertDoesNotExist()
            onNodeWithTag("fnrh-domains-refresh").assertDoesNotExist()
        }

    @Test
    fun forbiddenSettingsShowsThePortugueseMessage() =
        runComposeUiTest {
            val denied = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val fnrh = FakeFnrhSource().also { it.settingsFailure = denied }
            setContent { ZenyTheme { ManagementArea(connection(fnrh), "s-1", setOf(FNRH_SETTINGS_MANAGE), {}) } }
            waitForIdle()
            onNodeWithText(denied.userMessage).assertExists()
        }

    @Test
    fun forbiddenRequestersAndRefreshShowThePortugueseMessage() =
        runComposeUiTest {
            val denied = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val fnrh =
                FakeFnrhSource().also {
                    it.requesterFailure = denied
                    it.refreshFailure = denied
                }
            val permissions = setOf(FNRH_SETTINGS_MANAGE, FNRH_DOMAINS_READ)
            setContent { ZenyTheme { ManagementArea(connection(fnrh), "s-1", permissions, {}) } }
            waitForIdle()
            onNodeWithTag("fnrh-tab-REQUESTERS").performClick()
            waitForIdle()
            onNodeWithText(denied.userMessage).assertExists()
            onNodeWithTag("fnrh-tab-DOMAINS").performClick()
            waitForIdle()
            onNodeWithTag("fnrh-domains-refresh").performClick()
            waitForIdle()
            onNodeWithText(denied.userMessage).assertExists()
        }
}
