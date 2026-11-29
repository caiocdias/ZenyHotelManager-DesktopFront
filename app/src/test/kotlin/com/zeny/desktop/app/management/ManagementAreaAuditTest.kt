package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

/** A seção "Auditoria" dentro da área "Gestão": só com `audit.read`, e o `403` em pt-BR. */
@OptIn(ExperimentalTestApi::class)
class ManagementAreaAuditTest {
    private fun connection(audit: AuditSource? = FakeAuditSource()): ServerConnection {
        val flow = MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false))
        return Proxy.newProxyInstance(
            ServerConnection::class.java.classLoader,
            arrayOf(ServerConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getState" -> flow

                "auditSource" -> audit

                "hotelSettingsSource", "roomRegistrySource", "rateRegistrySource", "rateCatalogSource",
                "ratePricingSource", "accessSource", "financeRegistrySource", "groupsSource",
                -> null

                "close" -> Unit

                else -> error("chamada inesperada: ${method.name}")
            }
        } as ServerConnection
    }

    @Test
    fun auditSectionAppearsWithAuditRead() =
        runComposeUiTest {
            val audit = FakeAuditSource()
            setContent { ZenyTheme { ManagementArea(connection(audit), "s-1", setOf(AUDIT_READ), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-AUDIT").assertExists()
            onNodeWithTag("management-section-HOTEL").assertDoesNotExist()
            onNodeWithTag("audit-row-${auditEntry(1).id}").assertExists()
            assertEquals(1, audit.reads)
        }

    @Test
    fun withoutAuditReadTheSectionAndItsSourceStayOut() =
        runComposeUiTest {
            val audit = FakeAuditSource()
            setContent { ZenyTheme { ManagementArea(connection(audit), "s-1", setOf("hotel.settings.read"), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-AUDIT").assertDoesNotExist()
            assertEquals(0, audit.reads)
        }

    @Test
    fun forbiddenShowsThePortugueseMessage() =
        runComposeUiTest {
            val denied = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val audit = FakeAuditSource(failure = denied)
            setContent { ZenyTheme { ManagementArea(connection(audit), "s-1", setOf(AUDIT_READ), {}) } }
            waitForIdle()
            onNodeWithText(denied.userMessage).assertExists()
        }
}
