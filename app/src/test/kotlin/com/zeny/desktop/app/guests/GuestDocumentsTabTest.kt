package com.zeny.desktop.app.guests

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val REVEAL = "guests.documents.reveal"
private const val MASKED = "***.456.789-**"
private const val NUMBER = "52998224725"
private const val AUDIT = "Este acesso fica registrado na trilha de auditoria"

/** A aba Documentos no diálogo do perfil: o mascarado, o "Revelar" com o aviso, e o acrescentar e o retirar. */
@OptIn(ExperimentalTestApi::class)
class GuestDocumentsTabTest {
    private val maria = guest(fullName = "Maria Teste", documents = listOf(GuestDocumentResponse.Type.CPF to MASKED))
    private val documentId =
        maria.documents
            .single()
            .id
            .toString()

    private fun source() =
        FakeGuestSource().apply {
            profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
            numbers[documentId] = NUMBER
        }

    private fun ComposeUiTest.documentsTab(
        source: FakeGuestSource,
        permissions: Set<String>,
    ) {
        setContent { ZenyTheme { GuestProfileDialog(source, maria.id.toString(), permissions) {} } }
        waitForIdle()
        onNodeWithTag("guest-tab-documents").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun revealShowsTheNumberUntilTheTabChanges() =
        runComposeUiTest {
            documentsTab(source(), setOf(READ, REVEAL))
            onNodeWithText("CPF $MASKED", substring = true).assertExists()
            onNodeWithText(NUMBER, substring = true).assertDoesNotExist()
            onNodeWithText(AUDIT).assertExists()

            click("guest-reveal-$documentId")

            onNodeWithText(NUMBER, substring = true).assertExists()
            onNodeWithText(AUDIT).assertExists()

            click("guest-tab-data")
            click("guest-tab-documents")

            onNodeWithText(NUMBER, substring = true).assertDoesNotExist()
            onNodeWithTag("guest-reveal-$documentId").assertExists()
        }

    @Test
    fun hideErasesTheNumber() =
        runComposeUiTest {
            documentsTab(source(), setOf(READ, REVEAL))
            click("guest-reveal-$documentId")

            click("guest-hide-$documentId")

            onNodeWithText(NUMBER, substring = true).assertDoesNotExist()
        }

    @Test
    fun withoutPermissionsOnlyTheMaskedListShows() =
        runComposeUiTest {
            documentsTab(source(), setOf(READ))

            onNodeWithText("CPF $MASKED", substring = true).assertExists()
            onNodeWithTag("guest-reveal-$documentId").assertDoesNotExist()
            onNodeWithTag("guest-remove-$documentId").assertDoesNotExist()
            onNodeWithTag("guest-document-add").assertDoesNotExist()
            onNodeWithText(AUDIT).assertDoesNotExist()
        }

    @Test
    fun addAndRemoveRefreshTheMaskedList() =
        runComposeUiTest {
            val source = source()
            documentsTab(source, setOf(READ, MANAGE))

            click("guest-new-document-type-PASSPORT")
            onNodeWithTag("guest-new-document-number").performTextInput("AB123456")
            onNodeWithTag("guest-new-document-country").performTextInput("AR")
            click("guest-document-add")

            assertEquals(
                "PASSPORT",
                source.addCalls
                    .single()
                    .second.type,
            )
            onNodeWithText("Passaporte ***56", substring = true).assertExists()

            click("guest-remove-$documentId")
            assertTrue(source.removeCalls.isEmpty(), "retirou sem confirmar")
            onNode(confirmButton("Cancelar")).assertExists()
            dialogButton("Cancelar")
            assertTrue(source.removeCalls.isEmpty(), "cancelar retirou o documento")
            onNodeWithText("CPF $MASKED", substring = true).assertExists()

            click("guest-remove-$documentId")
            dialogButton("Retirar")

            assertEquals(documentId, source.removeCalls.single().second)
            onNodeWithText("CPF $MASKED", substring = true).assertDoesNotExist()
        }

    @Test
    fun documentActionsWaitForTheOpenEdit() =
        runComposeUiTest {
            documentsTab(source(), setOf(READ, MANAGE))
            click("guest-tab-data")
            click("guest-edit")
            click("guest-tab-documents")

            onNodeWithText("Conclua ou cancele a edição dos Dados.").assertExists()
            onNodeWithTag("guest-document-add").assertDoesNotExist()
            onNodeWithTag("guest-remove-$documentId").assertDoesNotExist()
        }

    @Test
    fun closeWaitsForTheDocumentWrite() =
        runComposeUiTest {
            val source = source().apply { writeGate = CompletableDeferred() }
            documentsTab(source, setOf(READ, MANAGE))
            click("guest-new-document-type-RG")
            onNodeWithTag("guest-new-document-number").performTextInput("123456789")
            click("guest-document-add")

            onNodeWithTag("guest-close").assertIsNotEnabled()

            assertNotNull(source.writeGate).complete(Unit)
            waitForIdle()

            onNodeWithTag("guest-close").assertIsEnabled()
        }

    /** O botão [label] do diálogo de confirmação: o único sem tag (o "Retirar" da linha tem a dela). */
    private fun ComposeUiTest.dialogButton(label: String) {
        onNode(confirmButton(label)).performClick()
        waitForIdle()
    }

    private fun confirmButton(label: String) =
        hasText(label) and hasClickAction() and SemanticsMatcher.keyNotDefined(SemanticsProperties.TestTag)
}
