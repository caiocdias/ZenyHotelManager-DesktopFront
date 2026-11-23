package com.zeny.desktop.app.guests

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.pdf.OpenFileChooser
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val ATTACH_READ = "guests.attachments.read"
private const val ATTACH_MANAGE = "guests.attachments.manage"
private const val PHOTO = "guests.id-document-photo"
private val ALL = setOf(READ, MANAGE, ATTACH_READ, ATTACH_MANAGE)

/** A aba Anexos no diálogo do perfil: as cinco abas numa linha, enviar, tentar de novo e retirar com confirmação. */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class GuestAttachmentsTabTest {
    private val folder: Path = createTempDirectory("anexos-tela")
    private val maria = guest(fullName = "Maria Teste")
    private val chosen = ArrayDeque<Path?>()
    private val chooser = OpenFileChooser { chosen.removeFirstOrNull() }

    // Despachantes imediatos: a leitura e o seletor terminam dentro do clique, sem relógio de teste.
    private val tools = GuestFileTools(chooser, { null }, UnconfinedTestDispatcher(), UnconfinedTestDispatcher())

    @AfterTest
    @OptIn(ExperimentalPathApi::class)
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun source(status: GuestResponse.Status = GuestResponse.Status.ACTIVE) =
        FakeGuestSource().apply {
            profiles[maria.id.toString()] = GuestVersion(maria.copy(status = status), "\"1\"")
        }

    private fun ComposeUiTest.open(
        source: FakeGuestSource,
        permissions: Set<String> = ALL,
        files: GuestFileTools? = tools,
    ) {
        setContent { ZenyTheme { GuestProfileDialog(source, maria.id.toString(), permissions, files = files) {} } }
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

    private fun ComposeUiTest.lineCount(tab: GuestTab): Int {
        val node =
            onNode(
                hasText(tab.label) and hasAnyAncestor(hasTestTag("guest-tab-${tab.name.lowercase()}")),
                useUnmergedTree = true,
            ).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single().lineCount
    }

    @Test
    fun theFiveTabLabelsFitInOneLine() =
        runComposeUiTest {
            open(source())

            GuestTab.entries.forEach { assertEquals(1, lineCount(it), "o rótulo \"${it.label}\" quebrou") }
        }

    @Test
    fun theAttachmentsTabNeedsAttachmentsRead() =
        runComposeUiTest {
            open(source(), setOf(READ, MANAGE))

            onNodeWithTag("guest-tab-attachments").assertDoesNotExist()
            onNodeWithTag("guest-tab-consents").assertExists()
        }

    @Test
    fun uploadsTheChosenFileAndShowsTheNotice() =
        runComposeUiTest {
            val source = source()
            open(source)
            click("guest-tab-attachments")
            onNodeWithText(GuestText.NO_ATTACHMENTS).assertExists()

            chosen.addLast(folder.resolve("foto.png").also { it.writeBytes(byteArrayOf(1, 2, 3)) })
            click("guest-attachment-purpose-$PHOTO")
            click("guest-attachment-upload")

            assertEquals(PHOTO, source.uploadCalls.single().purpose)
            onNodeWithText("Arquivo enviado.").assertExists()
            onNodeWithText("Foto de documento · 3 bytes", substring = true).assertExists()
        }

    @Test
    fun failedUploadOffersTryAgainWithTheSameIntent() =
        runComposeUiTest {
            val source = source()
            source.uploadFailure = ApiError.Problem(422, "GUEST_ATTACHMENT_INVALID", null, emptyList())
            open(source)
            click("guest-tab-attachments")

            chosen.addLast(folder.resolve("foto.png").also { it.writeBytes(byteArrayOf(1, 2, 3)) })
            click("guest-attachment-purpose-$PHOTO")
            click("guest-attachment-upload")
            onNodeWithText("O anexo do hóspede é inválido.").assertExists()
            click("guest-attachment-retry")

            assertEquals(2, source.uploadCalls.size)
            assertEquals(source.uploadCalls[0].clientFileId, source.uploadCalls[1].clientFileId)
            onNodeWithText("Arquivo enviado.").assertExists()
            onNodeWithTag("guest-attachment-retry").assertDoesNotExist()
        }

    @Test
    fun removeAsksForConfirmationAndRereadsTheList() =
        runComposeUiTest {
            val source = source()
            val item = attachment(maria.id)
            source.attachmentLists[maria.id.toString()] = mutableListOf(item)
            open(source)
            click("guest-tab-attachments")

            click("guest-attachment-remove-${item.fileId}")
            onNodeWithText("Retirar o anexo? O arquivo é apagado e não pode ser recuperado.").assertExists()
            press("guest-attachment-remove-cancel")
            assertEquals(0, source.removeAttachmentCalls.size)

            click("guest-attachment-remove-${item.fileId}")
            press("guest-attachment-remove-confirm")

            assertEquals(listOf(maria.id.toString() to item.fileId.toString()), source.removeAttachmentCalls)
            onNodeWithText(GuestText.NO_ATTACHMENTS).assertExists()
        }

    @Test
    fun mergedProfileOffersRemoveButNotUpload() =
        runComposeUiTest {
            val source = source(GuestResponse.Status.MERGED)
            val item = attachment(maria.id)
            source.attachmentLists[maria.id.toString()] = mutableListOf(item)
            open(source)
            click("guest-tab-attachments")

            onNodeWithTag("guest-attachment-remove-${item.fileId}").assertExists()
            onNodeWithTag("guest-attachment-upload").assertDoesNotExist()
        }

    @Test
    fun removalInFlightShowsNoUploadOnAMergedProfile() =
        runComposeUiTest {
            val source = source(GuestResponse.Status.MERGED)
            val item = attachment(maria.id)
            source.attachmentLists[maria.id.toString()] = mutableListOf(item)
            source.attachmentGate = CompletableDeferred()
            open(source)
            click("guest-tab-attachments")

            click("guest-attachment-remove-${item.fileId}")
            press("guest-attachment-remove-confirm")

            onNodeWithTag("guest-attachment-upload").assertDoesNotExist()
            source.attachmentGate?.complete(Unit)
            waitForIdle()
        }

    @Test
    fun removalInFlightDoesNotSayUploading() =
        runComposeUiTest {
            val source = source()
            val item = attachment(maria.id)
            source.attachmentLists[maria.id.toString()] = mutableListOf(item)
            source.attachmentGate = CompletableDeferred()
            open(source)
            click("guest-tab-attachments")

            click("guest-attachment-remove-${item.fileId}")
            press("guest-attachment-remove-confirm")

            onNodeWithText("Enviando…").assertDoesNotExist()
            source.attachmentGate?.complete(Unit)
            waitForIdle()
        }

    @Test
    fun withoutFileToolsThereIsNoUpload() =
        runComposeUiTest {
            open(source(), files = null)
            click("guest-tab-attachments")

            onNodeWithText(GuestText.NO_ATTACHMENTS).assertExists()
            onNodeWithTag("guest-attachment-upload").assertDoesNotExist()
        }
}
