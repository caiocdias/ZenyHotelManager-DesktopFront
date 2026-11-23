package com.zeny.desktop.app.guests

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.ConsentResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"

/** A aba Consentimentos e a aba Dados no diálogo do perfil: conceder, revogar com o aviso e o "Editar" em espera. */
@OptIn(ExperimentalTestApi::class)
class GuestConsentsTabTest {
    private val maria = guest(fullName = "Maria Teste", address = SAMPLE_ADDRESS)

    private fun ComposeUiTest.open(source: FakeGuestSource) {
        setContent { ZenyTheme { GuestProfileDialog(source, maria.id.toString(), setOf(READ, MANAGE)) {} } }
        waitForIdle()
    }

    /** Um nó do corpo do perfil, que rola. */
    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    /** Um botão fora do corpo (os do diálogo de confirmação e o "Editar"/"Salvar" do perfil). */
    private fun ComposeUiTest.press(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun grantsAndRevokesTheDietaryConsentWithTheWarning() =
        runComposeUiTest {
            val source = FakeGuestSource()
            source.profiles[maria.id.toString()] =
                GuestVersion(maria.copy(dietaryRestrictions = Option.Some("Sem glúten")), "\"1\"")
            open(source)
            click("guest-tab-consents")
            onNodeWithText(GuestText.NO_CONSENTS).assertExists()

            click("guest-consent-purpose-DIETARY_RESTRICTIONS")
            click("guest-consent-source-PHONE")
            click("guest-consent-grant")

            val granted = source.consentLists.getValue(maria.id.toString()).single()
            onNodeWithText("Restrições alimentares: ativo", substring = true).assertExists()

            click("guest-consent-revoke-${granted.id}")
            onNodeWithText("Revogar apaga as restrições alimentares gravadas.").assertExists()
            press("guest-consent-revoke-source-IN_PERSON")
            press("guest-consent-revoke-confirm")

            assertEquals("IN_PERSON", source.revokeCalls.single().third)
            onNodeWithText("Restrições alimentares: revogado", substring = true).assertExists()
            assertEquals(
                Option.Some(null),
                source.profiles
                    .getValue(maria.id.toString())
                    .guest.dietaryRestrictions,
            )
        }

    @Test
    fun editWaitsForTheConsentWriteAndTheLockedDietaryFieldSaysWhy() =
        runComposeUiTest {
            val source = FakeGuestSource()
            source.profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
            val gate = CompletableDeferred<Unit>()
            source.consentGate = gate
            open(source)
            click("guest-tab-consents")
            click("guest-consent-purpose-MARKETING")
            click("guest-consent-source-EMAIL")
            click("guest-consent-grant")
            click("guest-tab-data")

            onNodeWithTag("guest-edit").assertDoesNotExist()
            onNodeWithTag("guest-edit-wait").assertExists()
            onNodeWithText("Aguarde a gravação terminar para editar.").assertExists()

            gate.complete(Unit)
            waitForIdle()
            press("guest-edit")

            onNodeWithTag("guest-dietary-hint").assertExists()
            onNodeWithText("Exige o consentimento \"Restrições alimentares\" ativo.").assertExists()
            click("guest-state-SP")
            click("guest-address-remove")
            press("guest-save")

            val sent = source.updateCalls.single()
            assertEquals("\"2\"", sent.first.etag)
            assertNull(sent.second.address)
        }

    @Test
    fun revokedAndSupersededConsentsSayWhenAndHow() =
        runComposeUiTest {
            val source = FakeGuestSource()
            source.profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
            source.consentLists[maria.id.toString()] =
                mutableListOf(
                    consent(
                        maria.id,
                        active = false,
                        revokedAt = "2026-11-21T12:00:00Z",
                        revokedSource = ConsentResponse.RevokedSource.WEBSITE,
                    ),
                    consent(maria.id, active = false, supersededAt = "2026-11-22T11:30:00Z"),
                )
            open(source)
            click("guest-tab-consents")

            onNodeWithText("revogado em 21/11/2026 09:00 (Site)", substring = true).assertExists()
            onNodeWithText("substituído numa unificação de perfis em 22/11/2026 08:30", substring = true)
                .assertExists()
        }

    @Test
    fun lockedDietaryFieldShowsTheServerRefusal() =
        runComposeUiTest {
            val source = FakeGuestSource()
            source.profiles[maria.id.toString()] =
                GuestVersion(maria.copy(dietaryRestrictions = Option.Some("Sem glúten")), "\"1\"")
            source.updateFailures +=
                ApiError.Problem(422, "DIETARY_RESTRICTIONS_REQUIRE_CONSENT", "Unprocessable", emptyList())
            open(source)
            press("guest-edit")
            onNodeWithTag("guest-dietary-hint").assertExists()

            press("guest-save")

            onNodeWithTag("error-dietaryRestrictions").assertExists()
            onNodeWithText("Restrições alimentares exigem o consentimento do hóspede.").assertExists()
        }

    @Test
    fun consentWriteSaysSaving() =
        runComposeUiTest {
            val source = FakeGuestSource()
            source.profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
            val gate = CompletableDeferred<Unit>()
            source.consentGate = gate
            open(source)
            click("guest-tab-consents")
            onNodeWithText("Gravando…").assertDoesNotExist()

            click("guest-consent-purpose-MARKETING")
            click("guest-consent-source-PHONE")
            click("guest-consent-grant")
            onNodeWithText("Gravando…").assertExists()

            gate.complete(Unit)
            waitForIdle()
            onNodeWithText("Gravando…").assertDoesNotExist()
        }
}
