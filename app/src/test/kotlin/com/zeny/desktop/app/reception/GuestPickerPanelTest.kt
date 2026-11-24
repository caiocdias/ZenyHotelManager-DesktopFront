package com.zeny.desktop.app.reception

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.GuestRestrictionResponse
import de.quati.kotlin.util.Option
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val PICKED_DOCUMENT = "CPF ***.456.789-**"
private const val TYPED_CPF = "12345678909"
private val maria = GuestPick("30000000-0000-0000-0000-000000000001", HolderSummary("Maria Teste", PICKED_DOCUMENT))
private val uuidShape = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

@OptIn(ExperimentalTestApi::class)
class GuestPickerPanelTest {
    /** O abridor falso: registra os ids abertos e mostra dois botões que fecham o perfil, com e sem alteração. */
    private class FakeOpener : GuestProfileOpener {
        val opened = mutableListOf<String>()

        @Composable
        override fun Show(
            guestId: String,
            onClosedAfterSave: () -> Unit,
            onClose: () -> Unit,
        ) {
            LaunchedEffect(guestId) { opened += guestId }
            Column {
                Text("Perfil aberto", modifier = Modifier.testTag("fake-profile"))
                Button(onClick = onClose, modifier = Modifier.testTag("fake-close")) { Text("Fechar perfil") }
                Button(
                    onClick = {
                        onClose()
                        onClosedAfterSave()
                    },
                    modifier = Modifier.testTag("fake-save-close"),
                ) { Text("Salvar e fechar perfil") }
            }
        }
    }

    private var locked by mutableStateOf(false)

    private fun ComposeUiTest.panel(
        source: FakeReceptionSource = FakeReceptionSource(),
        canSearch: Boolean = true,
        canCreate: Boolean = true,
        picked: MutableList<GuestPick> = mutableListOf(),
        opener: GuestProfileOpener? = null,
    ): GuestPickerState {
        lateinit var state: GuestPickerState
        setContent {
            val scope = rememberCoroutineScope()
            state =
                androidx.compose.runtime.remember {
                    GuestPickerState(
                        source,
                        scope,
                        canSearch,
                        canCreate,
                        isLocked = { locked },
                    ) { picked += it }
                }
            ZenyTheme {
                Box {
                    GuestPickerPanel(state, opener)
                    GuestProfileLayer(state, opener)
                }
            }
        }
        return state
    }

    private fun ComposeUiTest.searchMaria() {
        type("guest-query", "Maria")
        onNodeWithTag("guest-search").performClick()
        waitForIdle()
    }

    private fun collectTexts(node: SemanticsNode): List<String> =
        node.config
            .getOrNull(SemanticsProperties.Text)
            .orEmpty()
            .map { it.text } +
            node.config
                .getOrNull(SemanticsProperties.EditableText)
                ?.text
                ?.let { listOf(it) }
                .orEmpty() +
            node.children.flatMap { collectTexts(it) }

    private fun ComposeUiTest.allTexts() = collectTexts(onRoot(useUnmergedTree = true).fetchSemanticsNode())

    private fun ComposeUiTest.type(
        tag: String,
        text: String,
    ) {
        onNodeWithTag(tag).performTextInput(text)
        waitForIdle()
    }

    @Test
    fun searchByNameShowsResults() =
        runComposeUiTest {
            val source = FakeReceptionSource().apply { guestsByName["Maria"] = listOf(maria) }
            panel(source)
            type("guest-query", "Maria")
            onNodeWithTag("guest-search").performClick()
            waitForIdle()
            onNodeWithText("Maria Teste").assertExists()
            onNodeWithText(PICKED_DOCUMENT).assertExists()
            onNodeWithText("Escolher").assertExists()
            assertEquals(listOf("Maria"), source.searchCalls)
        }

    @Test
    fun pickGuestByDocument() =
        runComposeUiTest {
            val source = FakeReceptionSource().apply { guestsByDocument[TYPED_CPF] = listOf(maria) }
            val picked = mutableListOf<GuestPick>()
            panel(source, picked = picked)
            onNodeWithText("Por documento").performClick()
            waitForIdle()
            onNodeWithText("País emissor").assertDoesNotExist()
            type("guest-document-number", TYPED_CPF)
            onNodeWithTag("guest-search").performClick()
            waitForIdle()
            onNodeWithText("Escolher").performClick()
            waitForIdle()
            assertEquals(listOf(maria), picked)
            assertFalse(allTexts().any { TYPED_CPF in it })
        }

    @Test
    fun countryOnlyForForeignTypes() =
        runComposeUiTest {
            panel()
            onNodeWithText("Por documento").performClick()
            onNodeWithTag("doc-type-PASSPORT").performClick()
            waitForIdle()
            onNodeWithTag("guest-issuing-country").assertExists()
            onNodeWithTag("doc-type-CPF").performClick()
            waitForIdle()
            onNodeWithTag("guest-issuing-country").assertDoesNotExist()
        }

    @Test
    fun createGuestFromPanel() =
        runComposeUiTest {
            val source = FakeReceptionSource().apply { createdGuest = maria }
            val picked = mutableListOf<GuestPick>()
            panel(source, picked = picked)
            type("field-fullName", "Maria Teste")
            type("field-documentNumber", TYPED_CPF)
            type("field-birthDate", "10/05/1990")
            onNodeWithText("Cadastrar hóspede").performClick()
            waitForIdle()
            assertEquals(1, source.createGuestCalls)
            assertEquals(listOf(maria), picked)
            assertFalse(allTexts().any { TYPED_CPF in it || "123.456.789-09" in it })
            assertFalse(allTexts().any { "Maria Teste" in it })
        }

    @Test
    fun fieldErrorShownOnField() =
        runComposeUiTest {
            val source =
                FakeReceptionSource().apply {
                    createGuestError =
                        ApiError.Problem(
                            422,
                            "VALIDATION_ERROR",
                            null,
                            listOf(FieldError("profile.nationality", "INVALID", "Nacionalidade inválida.")),
                        )
                }
            panel(source)
            type("field-fullName", "Maria Teste")
            type("field-documentNumber", TYPED_CPF)
            type("field-birthDate", "10/05/1990")
            onNodeWithText("Cadastrar hóspede").performClick()
            waitForIdle()
            onNodeWithTag("error-nationality", useUnmergedTree = true).assertExists()
            onNodeWithText("Nacionalidade inválida.").assertExists()
        }

    @Test
    fun searchErrorIsHighlighted() =
        runComposeUiTest {
            panel()
            type("guest-query", "M")
            onNodeWithTag("guest-search").performClick()
            waitForIdle()
            onNodeWithTag("guest-error").assertExists()
            onNodeWithText("Digite ao menos 2 letras do nome.").assertExists()
        }

    @Test
    fun actionsFollowPermissions() =
        runComposeUiTest {
            panel(canSearch = false, canCreate = false)
            onNodeWithTag("guest-search").assertDoesNotExist()
            onNodeWithText("Cadastrar hóspede").assertDoesNotExist()
        }

    @Test
    fun noUuidInPanel() =
        runComposeUiTest {
            val source = FakeReceptionSource().apply { guestsByName["Maria"] = listOf(maria) }
            panel(source)
            type("guest-query", "Maria")
            onNodeWithTag("guest-search").performClick()
            waitForIdle()
            assertTrue(allTexts().isNotEmpty())
            assertFalse(allTexts().any { uuidShape.containsMatchIn(it) })
        }

    @Test
    fun restrictedResultShowsTheNotice() =
        runComposeUiTest {
            val restricted = maria.copy(restriction = "Calote")
            val source = FakeReceptionSource().apply { guestsByName["Maria"] = listOf(maria, restricted) }
            panel(source)
            searchMaria()
            onNodeWithTag("guest-restricted-0", useUnmergedTree = true).assertDoesNotExist()
            onNodeWithTag("guest-restricted-1", useUnmergedTree = true)
                .assertTextEquals("Hóspede na lista de restrição: Calote")
        }

    @Test
    fun guestResponseWithRestrictionBecomesAPickWithTheReason() {
        val restriction = GuestRestrictionResponse(reason = "Calote", since = "2026-11-01T10:00:00Z")
        val restricted = guestOf("Maria Teste").copy(restriction = Option.Some(restriction))
        assertEquals("Calote", restricted.toGuestPick().restriction)
        assertEquals(null, guestOf("Maria Teste").toGuestPick().restriction)
        assertEquals(null, guestOf("Maria Teste").copy(restriction = Option.Some(null)).toGuestPick().restriction)
        assertEquals("GuestPick(***)", restricted.toGuestPick().toString())
    }

    @Test
    fun viewProfileOpensTheProfileOfThatResult() =
        runComposeUiTest {
            val other = GuestPick("30000000-0000-0000-0000-000000000002", HolderSummary("Maria Outra", null))
            val source = FakeReceptionSource().apply { guestsByName["Maria"] = listOf(maria, other) }
            val opener = FakeOpener()
            val picked = mutableListOf<GuestPick>()
            panel(source, picked = picked, opener = opener)
            searchMaria()
            onNodeWithTag("fake-profile").assertDoesNotExist()
            onNodeWithTag("guest-view-profile-1").performClick()
            waitForIdle()
            onNodeWithTag("fake-profile").assertExists()
            assertEquals(listOf(other.id), opener.opened)
            assertTrue(picked.isEmpty())
            onNodeWithTag("fake-close").performClick()
            waitForIdle()
            onNodeWithTag("fake-profile").assertDoesNotExist()
            assertEquals(1, source.searchCalls.size, "fechar sem salvar refez a busca")
        }

    @Test
    fun viewProfileIsAbsentWithoutTheOpener() =
        runComposeUiTest {
            val source = FakeReceptionSource().apply { guestsByName["Maria"] = listOf(maria) }
            panel(source)
            searchMaria()
            onNodeWithTag("guest-pick-0").assertExists()
            onNodeWithTag("guest-view-profile-0").assertDoesNotExist()
            onNodeWithText("Ver perfil").assertDoesNotExist()
        }

    @Test
    fun viewProfileIsDisabledWhileTheHostDialogIsBusy() =
        runComposeUiTest {
            val source = FakeReceptionSource().apply { guestsByName["Maria"] = listOf(maria) }
            panel(source, opener = FakeOpener())
            searchMaria()
            onNodeWithTag("guest-view-profile-0").assertIsEnabled()
            locked = true
            waitForIdle()
            onNodeWithTag("guest-view-profile-0").assertIsNotEnabled()
            locked = false
            waitForIdle()
            onNodeWithTag("guest-view-profile-0").assertIsEnabled()
        }

    @Test
    fun closingAProfileThatWasSavedRefreshesTheNameSearch() =
        runComposeUiTest {
            val source = FakeReceptionSource().apply { guestsByName["Maria"] = listOf(maria) }
            panel(source, opener = FakeOpener())
            searchMaria()
            source.guestsByName["Maria"] = listOf(maria.copy(restriction = "Calote"))
            onNodeWithTag("guest-view-profile-0").performClick()
            waitForIdle()
            onNodeWithTag("fake-save-close").performClick()
            waitForIdle()
            assertEquals(listOf("Maria", "Maria"), source.searchCalls)
            onNodeWithTag("guest-restricted-0", useUnmergedTree = true).assertExists()
        }

    @Test
    fun closingAProfileSavedAfterADocumentSearchClearsTheResultsWithANotice() =
        runComposeUiTest {
            val source = FakeReceptionSource().apply { guestsByDocument[TYPED_CPF] = listOf(maria) }
            panel(source, opener = FakeOpener())
            onNodeWithText("Por documento").performClick()
            waitForIdle()
            type("guest-document-number", TYPED_CPF)
            onNodeWithTag("guest-search").performClick()
            waitForIdle()
            onNodeWithTag("guest-view-profile-0").performClick()
            waitForIdle()
            onNodeWithTag("fake-save-close").performClick()
            waitForIdle()
            onNodeWithTag("guest-result-0").assertDoesNotExist()
            onNodeWithText("Busque de novo para ver os dados atualizados.").assertExists()
            assertEquals(1, source.documentSearchCalls.size)
            assertTrue(source.searchCalls.isEmpty())
        }
}
