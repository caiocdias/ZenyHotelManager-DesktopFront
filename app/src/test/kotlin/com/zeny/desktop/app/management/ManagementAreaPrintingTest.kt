package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

/** A seção "Impressão" dentro da área "Gestão": por permissão, com a aba "Agentes" só com `printing.agents.manage`. */
@OptIn(ExperimentalTestApi::class)
class ManagementAreaPrintingTest {
    private fun connection(printing: PrintingSource?): ServerConnection {
        val flow = MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false))
        return Proxy.newProxyInstance(
            ServerConnection::class.java.classLoader,
            arrayOf(ServerConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getState" -> flow

                "printingSource" -> printing

                "hotelSettingsSource", "roomRegistrySource", "rateRegistrySource", "rateCatalogSource",
                "ratePricingSource", "accessSource", "financeRegistrySource", "groupsSource", "auditSource",
                "fnrhSource",
                -> null

                "close" -> Unit

                else -> error("chamada inesperada: ${method.name}")
            }
        } as ServerConnection
    }

    @Test
    fun agentsManageShowsTheSectionAndTheAgentsTab() =
        runComposeUiTest {
            val source = FakePrintingSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PRINTING_AGENTS_MANAGE), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-PRINTING").assertExists()
            onNodeWithTag("printing-tab-AGENTS").assertExists()
            onNodeWithTag("print-agents-row-${printAgentId(1)}").assertExists()
            assertEquals(1, source.reads)
        }

    @Test
    fun jobsReadAloneShowsTheSectionWithoutTheAgentsTab() =
        runComposeUiTest {
            val source = FakePrintingSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PRINTING_JOBS_READ), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-PRINTING").assertExists()
            onNodeWithTag("printing-tab-AGENTS").assertDoesNotExist()
            assertEquals(0, source.reads)
        }

    @Test
    fun withoutPrintingPermissionsTheSectionStaysOut() =
        runComposeUiTest {
            val source = FakePrintingSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf("audit.read"), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-PRINTING").assertDoesNotExist()
            assertEquals(0, source.reads)
        }

    @Test
    fun forbiddenShowsPortugueseOnTheTab() =
        runComposeUiTest {
            val source =
                FakePrintingSource().apply { readFailure = ApiError.Problem(403, "FORBIDDEN", null, emptyList()) }
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PRINTING_AGENTS_MANAGE), {}) } }
            waitForIdle()
            onNodeWithTag("print-agents-error").assertExists()
        }

    @Test
    fun creatingAnAgentOpensTheTokenDialogAndClosingRemovesIt() =
        runComposeUiTest {
            val source = FakePrintingSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PRINTING_AGENTS_MANAGE), {}) } }
            waitForIdle()
            onNodeWithTag("print-agents-name").performTextInput("Balcão")
            onNodeWithTag("print-agents-create").performClick()
            waitForIdle()
            onNodeWithTag("print-agents-token-dialog").assertExists()
            onNodeWithTag("print-agents-token-warning").assertExists()
            onNodeWithTag("print-agents-token-close").performClick()
            waitForIdle()
            onNodeWithTag("print-agents-token-dialog").assertDoesNotExist()
        }
}
