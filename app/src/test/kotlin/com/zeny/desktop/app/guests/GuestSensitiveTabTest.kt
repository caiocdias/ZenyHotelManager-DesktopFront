package com.zeny.desktop.app.guests

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.SensitiveDataInput
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val DOMAINS = "fnrh.domains.read"

/** A aba Dados FNRH no diálogo do perfil: gravar com o aviso, apagar com confirmação e o código em texto. */
@OptIn(ExperimentalTestApi::class)
class GuestSensitiveTabTest {
    private fun ComposeUiTest.open(
        source: FakeGuestSource,
        hasSensitiveData: Boolean = false,
        permissions: Set<String> = setOf(READ, MANAGE, DOMAINS),
    ): String {
        val maria = guest(fullName = "Maria Teste", hasSensitiveData = hasSensitiveData)
        source.profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
        setContent { ZenyTheme { GuestProfileDialog(source, maria.id.toString(), permissions) {} } }
        waitForIdle()
        click("guest-tab-sensitive")
        return maria.id.toString()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    @Test
    fun recordsBothChoicesAfterTheWarning() =
        runComposeUiTest {
            val source = FakeGuestSource()
            val id = open(source)
            onNodeWithText("Nenhum dado sensível gravado").assertExists()
            onNodeWithText("Gravar substitui os dois valores; o que ficar em branco é apagado.").assertExists()
            onNodeWithTag("guest-race-none").assertTextContains("Em branco")
            onNodeWithTag("guest-disability-none").assertTextContains("Em branco")
            onNodeWithTag("guest-sensitive-save").assertIsNotEnabled()

            click("guest-race-BROWN")
            click("guest-disability-FISICA")
            click("guest-sensitive-save")

            assertEquals(id to SensitiveDataInput("BROWN", "FISICA"), source.sensitiveCalls.single())
            onNodeWithTag("guest-sensitive-status").assertExists()
            onNodeWithText("Dados sensíveis gravados").assertExists()
            onNodeWithText("Dados sensíveis gravados.").assertExists()
        }

    @Test
    fun erasingTheRecordedDataAsksFirst() =
        runComposeUiTest {
            val source = FakeGuestSource()
            open(source, hasSensitiveData = true)
            onNodeWithText("Dados sensíveis gravados").assertExists()

            click("guest-sensitive-save")
            onNodeWithText("Apagar os dados sensíveis gravados?").assertExists()
            assertTrue(source.sensitiveCalls.isEmpty())
            onNodeWithText("Apagar").performClick()
            waitForIdle()

            assertEquals(SensitiveDataInput(null, null), source.sensitiveCalls.single().second)
            onNodeWithText("Nenhum dado sensível gravado").assertExists()
        }

    @Test
    fun withoutTheDomainsTheCodeIsTypedAndTheRefusalGoesToTheField() =
        runComposeUiTest {
            val source = FakeGuestSource()
            source.sensitiveFailure = ApiError.Problem(400, "SENSITIVE_DATA_INVALID", "invalid", emptyList())
            open(source, permissions = setOf(READ, MANAGE))

            onNodeWithTag("guest-disability-code").performScrollTo().performTextInput("fisica")
            waitForIdle()
            click("guest-sensitive-save")

            assertEquals(0, source.disabilityCalls)
            assertEquals(SensitiveDataInput(null, "fisica"), source.sensitiveCalls.single().second)
            onNodeWithText("O código de deficiência informado é inválido.").assertExists()
        }
}
