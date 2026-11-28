package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.facade.PackagePostingRhythm
import com.zeny.desktop.core.facade.PackagePricing
import com.zeny.desktop.core.facade.TransactionCodeKind
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Ataques de tela da E07: Pacotes e Códigos pela interface, não só pelo estado. */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class FinanceScreensAtaqueTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + testDispatcher)

    @Test
    fun packagesScreenPerStayDisablesDailyAndSendsOnArrivalFromTheUi() =
        runComposeUiTest {
            val source = FakeRateRegistrySource()
            val perms = setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE, BILLING_CODES_READ)
            val state = PackagesState(source, scope, perms)
            setContent { ZenyTheme { PackagesScreen(state) } }
            waitForIdle()
            onNodeWithTag("packages-create").performClick()
            onNodeWithTag("packages-code").performTextInput("spa")
            onNodeWithTag("packages-name").performTextInput("Spa")
            onNodeWithTag("packages-price").performScrollTo().performTextInput("35,5")
            onNodeWithTag("packages-pricing-${PackagePricing.PER_STAY.value}").performScrollTo().performClick()
            onNodeWithTag("packages-rhythm-${PackagePostingRhythm.DAILY.value}").performScrollTo().assertIsNotEnabled()
            onNodeWithTag("packages-rhythm-${PackagePostingRhythm.ON_ARRIVAL.value}").assertIsEnabled()
            onNodeWithTag("packages-code-$CODE_1").performScrollTo().performClick()
            onNodeWithTag("packages-save").performScrollTo().performClick()
            waitForIdle()
            val sent = source.packageCreates.single()
            assertEquals(PackagePricing.PER_STAY, sent.pricing)
            assertEquals(PackagePostingRhythm.ON_ARRIVAL, sent.postingRhythm)
            assertEquals(CODE_1, sent.transactionCodeId)
            assertFalse(sent.includedInRate)
        }

    @Test
    fun codesScreenNonChargeKindDisablesServiceChargeAndSendsNone() =
        runComposeUiTest {
            val source = FakeFinanceRegistrySource()
            val state = TransactionCodesState(source, scope, setOf(BILLING_CODES_MANAGE))
            setContent { ZenyTheme { TransactionCodesScreen(state) } }
            waitForIdle()
            onNodeWithTag("codes-create").performClick()
            val other = TransactionCodeKind.entries.first { it != TransactionCodeKind.CHARGE }
            onNodeWithTag("codes-code").performTextInput("pg")
            onNodeWithTag("codes-name").performTextInput("Pagamento")
            onNodeWithTag("codes-kind-${other.value}").performScrollTo().performClick()
            onNodeWithTag("codes-serviceChargeApplies").performScrollTo().assertIsNotEnabled()
            onNodeWithTag("codes-service-only-charge").assertExists()
            onNodeWithTag("codes-save").performScrollTo().performClick()
            waitForIdle()
            val sent = source.codeCreates.single()
            assertEquals("PG", sent.code)
            assertEquals(other, sent.kind)
            assertFalse(sent.serviceChargeApplies)
            assertTrue(sent.serviceChargeRate == null)
        }

    @Test
    fun codesScreenInvalidRateShowsTheFieldErrorAndSendsNothing() =
        runComposeUiTest {
            val source = FakeFinanceRegistrySource()
            val state = TransactionCodesState(source, scope, setOf(BILLING_CODES_MANAGE))
            setContent { ZenyTheme { TransactionCodesScreen(state) } }
            waitForIdle()
            onNodeWithTag("codes-create").performClick()
            onNodeWithTag("codes-code").performTextInput("fr")
            onNodeWithTag("codes-name").performTextInput("Frigo")
            onNodeWithTag("codes-serviceChargeApplies").performScrollTo().performClick()
            onNodeWithTag("codes-serviceChargeRate").performScrollTo().performTextInput("101")
            onNodeWithTag("codes-save").performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag("codes-error-serviceChargeRate", useUnmergedTree = true).assertExists()
            assertTrue(source.codeCreates.isEmpty())
        }
}
