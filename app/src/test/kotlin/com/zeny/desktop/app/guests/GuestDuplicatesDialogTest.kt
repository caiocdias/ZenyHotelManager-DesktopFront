package com.zeny.desktop.app.guests

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import com.zeny.desktop.sdk.model.GuestRestrictionResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.zeny.desktop.sdk.model.DuplicateCandidateResponse.ReasonsItem as Reason

private const val READ = "guests.profiles.read"
private const val MERGE = "guests.profiles.merge"

/** O diálogo "Duplicados" na área Hóspedes: a entrada, a comparação, a confirmação e a busca refeita ao fechar. */
@OptIn(ExperimentalTestApi::class)
class GuestDuplicatesDialogTest {
    private val ana =
        guest(fullName = "Ana Souza", documents = listOf(GuestDocumentResponse.Type.CPF to "***.456.789-**"))
    private val anaDuplicate =
        guest(fullName = "Ana P. Souza", documents = listOf(GuestDocumentResponse.Type.CPF to "***.456.789-**"))
    private val pairTag = "${ana.id}-${anaDuplicate.id}"

    private fun source() =
        FakeGuestSource().apply {
            namePages[null] = Page(listOf(ana, anaDuplicate), null)
            candidatePages[null] = Page(listOf(candidate(ana, anaDuplicate, listOf(Reason.DOCUMENT))), null)
            profiles[ana.id.toString()] = GuestVersion(ana, "\"4\"")
            profiles[anaDuplicate.id.toString()] = GuestVersion(anaDuplicate, "\"7\"")
        }

    private fun ComposeUiTest.area(
        source: FakeGuestSource,
        permissions: Set<String>,
    ) {
        setContent {
            val scope = rememberCoroutineScope()
            val search = remember { GuestSearchState(source, permissions, scope) }
            ZenyTheme { GuestsScreen(search, source, permissions) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.press(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.searchAna() {
        onNodeWithTag("guest-search-name").performTextInput("Ana")
        press("guest-search-name-submit")
    }

    @Test
    fun theEntryOnlyExistsWithProfilesRead() =
        runComposeUiTest {
            area(source(), setOf(MERGE))

            onNodeWithTag("guest-duplicates-open").assertDoesNotExist()
        }

    @Test
    fun comparesMergesWithConfirmationAndRedoesTheSearchOnClose() =
        runComposeUiTest {
            val source = source()
            area(source, setOf(READ, MERGE))
            searchAna()
            press("guest-duplicates-open")

            onNodeWithTag("guest-duplicates").assertExists()
            onNodeWithText("Documento igual").assertExists()
            click("duplicate-compare-$pairTag")
            onNodeWithTag("duplicate-survivor-first").assertExists()
            onNodeWithText("Fica").assertExists()
            onNodeWithText("Será absorvido").assertExists()
            click("duplicate-swap")
            onNodeWithTag("duplicate-survivor-second").assertExists()
            onNodeWithTag("duplicate-take-EMAIL").assertIsOff()
            click("duplicate-take-EMAIL")
            onNodeWithTag("duplicate-take-EMAIL").assertIsOn()
            onNodeWithText("Gênero (com a descrição)").assertExists()
            onNodeWithTag("duplicate-take-COMPANY").assertDoesNotExist()
            onNodeWithTag("duplicate-empty-fields-note")
                .assertTextEquals("Os campos vazios do perfil que fica recebem os do absorvido, mesmo sem marcar.")
            press("duplicate-merge")

            onNodeWithText(
                "Fica o perfil de Ana P. Souza, à direita (CPF ***.456.789-**); " +
                    "o de Ana Souza, à esquerda (CPF ***.456.789-**), será absorvido. " +
                    "Os campos vazios do perfil que fica recebem os do absorvido, mesmo sem marcar. " +
                    "O perfil absorvido fica como unificado e não volta.",
            ).assertExists()
            assertTrue(source.mergeCalls.isEmpty())
            press("duplicate-merge-confirm")

            val call = source.mergeCalls.single()
            assertEquals(anaDuplicate.id, call.survivor.guest.id)
            assertEquals("\"7\"", call.survivor.etag)
            assertEquals(setOf("EMAIL"), call.takeFromMerged)
            onNodeWithText("Perfis unificados.").assertExists()
            onNodeWithText("Nenhum par de duplicados.").assertExists()
            assertEquals(1, source.nameCalls.size, "a busca só é refeita ao fechar")

            press("guest-duplicates-close")

            onNodeWithTag("guest-duplicates").assertDoesNotExist()
            assertEquals(2, source.nameCalls.size, "a busca da área foi refeita")
        }

    @Test
    fun closingWithoutMergingKeepsTheSearch() =
        runComposeUiTest {
            val source = source()
            area(source, setOf(READ, MERGE))
            searchAna()
            press("guest-duplicates-open")

            press("guest-duplicates-close")

            assertEquals(1, source.nameCalls.size)
        }

    @Test
    fun withoutMergePermissionThereIsNoMergeButton() =
        runComposeUiTest {
            area(source(), setOf(READ))
            press("guest-duplicates-open")
            click("duplicate-compare-$pairTag")

            onNodeWithText("Nome completo").assertExists()
            onNodeWithTag("duplicate-merge").assertDoesNotExist()
            onNodeWithTag("duplicate-take-EMAIL").assertDoesNotExist()
        }

    @Test
    fun aMergeInFlightCannotBeClosedNorRepeated() =
        runComposeUiTest {
            val source = source()
            val gate = CompletableDeferred<Unit>()
            source.mergeGate = gate
            area(source, setOf(READ, MERGE))
            press("guest-duplicates-open")
            click("duplicate-compare-$pairTag")
            press("duplicate-merge")
            press("duplicate-merge-confirm")

            onNodeWithTag("guest-duplicates-close").assertIsNotEnabled()
            onNodeWithTag("duplicate-merge").assertIsNotEnabled()
            onNodeWithTag("duplicate-swap").assertIsNotEnabled()

            gate.complete(Unit)
            waitForIdle()

            onNodeWithText("Perfis unificados.").assertExists()
            assertEquals(1, source.mergeCalls.size)
        }

    @Test
    fun comparisonShowsTheRestrictionRowAndThePropagationNote() =
        runComposeUiTest {
            val source = source()
            val restricted =
                anaDuplicate.copy(
                    restriction =
                        Option.Some(
                            GuestRestrictionResponse("Conduta inadequada", Option.Undefined, "2026-11-20T13:00:00Z"),
                        ),
                )
            source.profiles[anaDuplicate.id.toString()] = GuestVersion(restricted, "\"7\"")
            area(source, setOf(READ, MERGE))
            press("guest-duplicates-open")
            click("duplicate-compare-$pairTag")

            onNodeWithText("Lista de restrição").assertExists()
            onNodeWithText("Hóspede na lista de restrição: Conduta inadequada").assertExists()
            onNodeWithTag("duplicate-restriction-note")
                .assertTextEquals("A restrição do perfil absorvido passa ao perfil que fica.")
        }

    @Test
    fun aFailedListRereadOffersTryAgain() =
        runComposeUiTest {
            val source = source()
            area(source, setOf(READ, MERGE))
            press("guest-duplicates-open")
            click("duplicate-compare-$pairTag")
            source.candidatesFailure = ApiError.Network(IOException("caiu"))
            press("duplicate-merge")
            press("duplicate-merge-confirm")

            onNodeWithTag("guest-duplicates-retry").assertExists()
            val calls = source.candidateCalls.size

            click("guest-duplicates-retry")

            assertEquals(calls + 1, source.candidateCalls.size, "o botão relê a lista")
            onNodeWithTag("guest-duplicates-retry").assertDoesNotExist()
        }
}
