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
    fun jobsReadAloneShowsPrintersAndQueueButNotAgentsOrActions() =
        runComposeUiTest {
            val source = FakePrintingSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PRINTING_JOBS_READ), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-PRINTING").assertExists()
            onNodeWithTag("printing-tab-AGENTS").assertDoesNotExist()
            onNodeWithTag("printing-tab-PRINTERS").assertExists()
            onNodeWithTag("printing-tab-JOBS").assertExists()
            onNodeWithTag("printers-row-${printerId(1)}").assertExists()
            onNodeWithTag("printers-new").assertDoesNotExist()
            onNodeWithTag("printers-edit-${printerId(1)}").assertDoesNotExist()
            onNodeWithTag("printers-deactivate-${printerId(1)}").assertDoesNotExist()
            assertEquals(0, source.reads)
            onNodeWithTag("printing-tab-JOBS").performClick()
            waitForIdle()
            onNodeWithTag("print-jobs-row-${printJob(1).id}").assertExists()
        }

    @Test
    fun managerCreatesAPrinterThroughTheTab() =
        runComposeUiTest {
            val source = FakePrintingSource()
            val permissions = setOf(PRINTING_AGENTS_MANAGE, PRINTING_JOBS_READ)
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", permissions, {}) } }
            waitForIdle()
            onNodeWithTag("printing-tab-PRINTERS").performClick()
            waitForIdle()
            onNodeWithTag("printers-new").performClick()
            onNodeWithTag("printers-name").performTextInput("Balcão")
            onNodeWithTag("printers-address").performTextInput("tcp://10.0.0.5:9100")
            onNodeWithTag("printers-agent-${printAgentId(1)}").performClick()
            onNodeWithTag("printers-save").performClick()
            waitForIdle()
            assertEquals(1, source.createdPrinters.size)
            onNodeWithTag("printers-save").assertDoesNotExist()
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
