package com.zeny.desktop.app.management

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private val BOTH = setOf(PAYMENTS_SETTINGS_MANAGE, PAYMENTS_INTEGRATION_MANAGE)

/**
 * A seção "Pagamentos" na "Gestão": a aba "Configuração" só com `payments.settings.manage` e a "Status" só com
 * `payments.integration.manage`.
 */
@OptIn(ExperimentalTestApi::class)
class ManagementAreaPaymentsTest {
    private fun connection(payments: PaymentProvidersSource?): ServerConnection {
        val flow = MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false))
        return Proxy.newProxyInstance(
            ServerConnection::class.java.classLoader,
            arrayOf(ServerConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getState" -> flow

                "paymentProvidersSource" -> payments

                "hotelSettingsSource", "roomRegistrySource", "rateRegistrySource", "rateCatalogSource",
                "ratePricingSource", "accessSource", "financeRegistrySource", "groupsSource", "auditSource",
                "fnrhSource", "printingSource",
                -> null

                "close" -> Unit

                else -> error("chamada inesperada: ${method.name}")
            }
        } as ServerConnection
    }

    @Test
    fun settingsManageShowsTheSectionAndTheConfigurationTab() =
        runComposeUiTest {
            val source = FakePaymentProvidersSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PAYMENTS_SETTINGS_MANAGE), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-PAYMENTS").assertExists()
            onNodeWithTag("payments-tab-SETTINGS").assertExists()
            onNodeWithTag("payment-settings-clientId").assertExists()
            assertEquals(listOf(PSP), source.reads)
        }

    @Test
    fun integrationManageAloneShowsTheStatusTabButNotTheConfigurationTab() =
        runComposeUiTest {
            val source = FakePaymentProvidersSource()
            setContent {
                ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PAYMENTS_INTEGRATION_MANAGE), {}) }
            }
            waitForIdle()
            onNodeWithTag("management-section-PAYMENTS").assertExists()
            onNodeWithTag("payments-tab-SETTINGS").assertDoesNotExist()
            onNodeWithTag("payment-settings-clientId").assertDoesNotExist()
            onNodeWithTag("payments-tab-STATUS").assertExists()
            onNodeWithTag("payment-status-state").assertExists()
            assertTrue(source.reads.isEmpty())
            assertEquals(listOf(PSP), source.statusReads)
        }

    @Test
    fun settingsManageAloneHasNoStatusTab() =
        runComposeUiTest {
            val source = FakePaymentProvidersSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PAYMENTS_SETTINGS_MANAGE), {}) } }
            waitForIdle()
            onNodeWithTag("payments-tab-STATUS").assertDoesNotExist()
        }

    @Test
    fun bothPermissionsShowBothTabsAndTheStatusTabShowsTheServerStatus() =
        runComposeUiTest {
            val source = FakePaymentProvidersSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", BOTH, {}) } }
            waitForIdle()
            onNodeWithTag("payments-tab-SETTINGS").assertExists()
            onNodeWithTag("payments-tab-STATUS").performClick()
            waitForIdle()
            onNodeWithTag("payment-status-state").assertExists()
            onNodeWithTag("payment-status-refresh").performClick()
            waitForIdle()
            assertEquals(3, source.statusReads.size)
        }

    @Test
    fun webhookSecretDialogOnlyClosesByTheCloseButton() =
        runComposeUiTest {
            val source = FakePaymentProvidersSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PAYMENTS_SETTINGS_MANAGE), {}) } }
            waitForIdle()
            onNodeWithTag("payment-settings-webhook").performClick()
            waitForIdle()
            onNodeWithTag("payment-settings-webhook-value").assertExists()
            onNodeWithTag("payment-settings-webhook-warning").assertExists()
            onNodeWithTag("payment-settings-webhook-dialog").performKeyInput { pressKey(Key.Escape) }
            waitForIdle()
            onNodeWithTag("payment-settings-webhook-value").assertExists()
            onNodeWithTag("payment-settings-webhook-close").performClick()
            waitForIdle()
            onNodeWithTag("payment-settings-webhook-value").assertDoesNotExist()
        }

    @Test
    fun withoutPaymentsPermissionsTheSectionStaysOut() =
        runComposeUiTest {
            val source = FakePaymentProvidersSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf("audit.read"), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-PAYMENTS").assertDoesNotExist()
            assertTrue(source.reads.isEmpty())
        }

    @Test
    fun forbiddenShowsPortugueseOnTheTab() =
        runComposeUiTest {
            val denied = ApiError.Problem(403, "FORBIDDEN", null, emptyList())
            val source = FakePaymentProvidersSource().apply { readFailure = denied }
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PAYMENTS_SETTINGS_MANAGE), {}) } }
            waitForIdle()
            onNodeWithTag("payment-settings-error").assertTextEquals(denied.userMessage)
        }

    @Test
    fun tabsAreDisabledWhileTheWebhookSecretIsBeingGenerated() =
        runComposeUiTest {
            val source = FakePaymentProvidersSource().apply { webhookGate = CompletableDeferred() }
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", BOTH, {}) } }
            waitForIdle()
            onNodeWithTag("payment-settings-webhook").performClick()
            waitForIdle()
            onNodeWithTag("payments-tab-STATUS").assertIsNotEnabled()
            source.webhookGate?.complete(Unit)
            waitForIdle()
            onNodeWithTag("payment-settings-webhook-close").performClick()
            waitForIdle()
            onNodeWithTag("payments-tab-STATUS").assertIsEnabled()
        }

    @Test
    fun notFoundShowsTheExpectedStateWithoutTheForm() =
        runComposeUiTest {
            val source =
                FakePaymentProvidersSource().apply {
                    readFailure = ApiError.Problem(404, "PAYMENT_PROVIDER_NOT_FOUND", null, emptyList())
                }
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PAYMENTS_SETTINGS_MANAGE), {}) } }
            waitForIdle()
            onNodeWithTag("payment-settings-not-found").assertExists()
            onNodeWithTag("payment-settings-not-found-detail").assertExists()
            onNodeWithTag("payment-settings-error").assertDoesNotExist()
            onNodeWithTag("payment-settings-clientId").assertDoesNotExist()
        }

    @Test
    fun managerSavesWithTheSecretAndTheFieldIsCleared() =
        runComposeUiTest {
            val source = FakePaymentProvidersSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PAYMENTS_SETTINGS_MANAGE), {}) } }
            waitForIdle()
            onNodeWithTag("payment-settings-clientSecret").performTextInput("Marcador#Tela-1")
            onNodeWithTag("payment-settings-save").performClick()
            waitForIdle()
            assertEquals(
                "Marcador#Tela-1",
                source.updates
                    .single()
                    .second.clientSecret,
            )
            onNodeWithTag("payment-settings-message").assertExists()
        }

    @Test
    fun clearAsksConfirmationInTheTab() =
        runComposeUiTest {
            val source = FakePaymentProvidersSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PAYMENTS_SETTINGS_MANAGE), {}) } }
            waitForIdle()
            onNodeWithTag("payment-settings-clear").performClick()
            waitForIdle()
            onNodeWithText(PaymentProvidersText.CLEAR_WARNING).assertExists()
            assertTrue(source.clears.isEmpty())
        }

    @Test
    fun requestsTabAppearsOnlyWithIntegrationManage() =
        runComposeUiTest {
            val source = FakePaymentProvidersSource().apply { requestItems = listOf(paymentRequest(1)) }
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", BOTH, {}) } }
            waitForIdle()
            onNodeWithTag("payments-tab-REQUESTS").performClick()
            waitForIdle()
            onNodeWithTag("payment-requests-row-${paymentRequestId(1)}").assertExists()
            onNodeWithTag("payment-requests-retry-${paymentRequestId(1)}").performClick()
            waitForIdle()
            assertEquals(listOf(paymentRequestId(1)), source.retries)
        }

    @Test
    fun settingsManageAloneHasNoRequestsTab() =
        runComposeUiTest {
            val source = FakePaymentProvidersSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PAYMENTS_SETTINGS_MANAGE), {}) } }
            waitForIdle()
            onNodeWithTag("payments-tab-REQUESTS").assertDoesNotExist()
        }

    @Test
    fun authorizationRequestsTabAppearsOnlyWithIntegrationManageAndUsesItsOwnQueue() =
        runComposeUiTest {
            val source =
                FakePaymentProvidersSource().apply {
                    requestItems = listOf(paymentRequest(1))
                    authorizationItems = listOf(paymentRequest(2, operation = "START_TERMINAL_AUTHORIZATION"))
                }
            setContent {
                ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PAYMENTS_INTEGRATION_MANAGE), {}) }
            }
            waitForIdle()
            onNodeWithTag("payments-tab-AUTHORIZATION_REQUESTS").assertTextEquals("Pré-autorizações").performClick()
            waitForIdle()
            onNodeWithTag("payment-requests-row-${paymentRequestId(2)}").assertExists()
            onNodeWithTag("payment-requests-row-${paymentRequestId(1)}").assertDoesNotExist()
            onNodeWithText("Pré-autorização no terminal", substring = true).assertExists()
            onNodeWithTag("payment-requests-retry-${paymentRequestId(2)}").performClick()
            waitForIdle()
            assertEquals(listOf(paymentRequestId(2)), source.authorizationRetries)
            assertTrue(source.retries.isEmpty())
        }

    @Test
    fun theExistingRequestsTabStillReadsOnlyThePaymentQueue() =
        runComposeUiTest {
            val source =
                FakePaymentProvidersSource().apply {
                    requestItems = listOf(paymentRequest(1))
                    authorizationItems = listOf(paymentRequest(2, operation = "START_TERMINAL_AUTHORIZATION"))
                }
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", BOTH, {}) } }
            waitForIdle()
            onNodeWithTag("payments-tab-REQUESTS").assertTextEquals(PaymentProvidersText.TAB_REQUESTS).performClick()
            waitForIdle()
            onNodeWithTag("payment-requests-row-${paymentRequestId(1)}").assertExists()
            onNodeWithTag("payment-requests-row-${paymentRequestId(2)}").assertDoesNotExist()
            assertTrue(source.authorizationReads.isEmpty())
        }

    @Test
    fun settingsManageAloneHasNoAuthorizationRequestsTab() =
        runComposeUiTest {
            val source = FakePaymentProvidersSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(PAYMENTS_SETTINGS_MANAGE), {}) } }
            waitForIdle()
            onNodeWithTag("payments-tab-AUTHORIZATION_REQUESTS").assertDoesNotExist()
            assertTrue(source.authorizationReads.isEmpty())
        }
}
