package com.zeny.desktop.app.guests

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.pdf.SaveLocationChooser
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val WARNING =
    "O arquivo traz todos os dados pessoais do hóspede guardados no sistema, inclusive os números dos documentos e " +
        "os dados sensíveis. Guarde-o só em local protegido e entregue-o apenas ao titular."

/** A aba Direitos do titular no diálogo do perfil: o botão, o aviso antes do destino, o resultado e o erro. */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class GuestRightsTabTest {
    private val folder: Path = createTempDirectory("direitos-tela")
    private val maria = guest(fullName = "Maria Teste")
    private val chosen = ArrayDeque<Path?>()
    private val chooser = SaveLocationChooser { chosen.removeFirstOrNull() }
    private val tools =
        GuestFileTools({ null }, { null }, UnconfinedTestDispatcher(), UnconfinedTestDispatcher(), chooser)

    @AfterTest
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun source(status: GuestResponse.Status = GuestResponse.Status.ACTIVE) =
        FakeGuestSource().apply {
            profiles[maria.id.toString()] = GuestVersion(maria.copy(status = status), "\"1\"")
        }

    private fun ComposeUiTest.openRights(source: FakeGuestSource) {
        val approvals = GuestApprovals({ it.run(null) }, { it.run(null) })
        setContent {
            ZenyTheme {
                GuestProfileDialog(source, maria.id.toString(), setOf(READ), files = tools, approvals = approvals) {}
            }
        }
        waitForIdle()
        click("guest-tab-rights")
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.press(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun theTabOffersTheExportAndShowsTheFixedWarningBeforeTheDestination() =
        runComposeUiTest {
            val source = source()
            openRights(source)

            onNodeWithTag("guest-export").assertIsEnabled()
            onNodeWithText("Exportar os dados").assertExists()
            onNodeWithTag("guest-export-warning").assertDoesNotExist()

            click("guest-export")

            onNodeWithTag("guest-export-warning").assertExists()
            onNode(hasText(WARNING)).assertExists()
            onNodeWithText("Continuar").assertExists()
            onNodeWithText("Cancelar").assertExists()
            assertTrue(source.exportCalls.isEmpty())
        }

    @Test
    fun continuingWritesTheFileAndShowsTheNotice() =
        runComposeUiTest {
            val source = source()
            val target = folder.resolve("saida.json")
            chosen.addLast(target)
            openRights(source)

            click("guest-export")
            press("guest-export-continue")

            assertContentEquals(source.exportPackage.json, Files.readAllBytes(target))
            onNodeWithTag("guest-rights-notice").assertExists()
            onNodeWithText("Dados exportados.").assertExists()
            onNodeWithTag("guest-rights-error").assertDoesNotExist()
            onNodeWithTag("guest-export-warning").assertDoesNotExist()
        }

    @Test
    fun cancellingTheWarningDoesNothing() =
        runComposeUiTest {
            val source = source()
            val target = folder.resolve("saida.json")
            chosen.addLast(target)
            openRights(source)

            click("guest-export")
            press("guest-export-cancel")

            onNodeWithTag("guest-export-warning").assertDoesNotExist()
            assertTrue(source.exportCalls.isEmpty())
            assertTrue(!target.exists())
            assertEquals(1, chosen.size, "o seletor foi aberto")
        }

    @Test
    fun aFailureShowsTheErrorAndKeepsTheButton() =
        runComposeUiTest {
            val source = source()
            source.exportFailures.addLast(ApiError.Network(IOException("sem rede")))
            chosen.addLast(folder.resolve("saida.json"))
            openRights(source)

            click("guest-export")
            press("guest-export-continue")

            onNodeWithTag("guest-rights-error").assertExists()
            onNodeWithText(ApiError.Network(IOException()).userMessage).assertExists()
            onNodeWithTag("guest-export").assertIsEnabled()
        }

    @Test
    fun theButtonSaysExportingWhileTheRequestIsInFlight() =
        runComposeUiTest {
            val gate = CompletableDeferred<Unit>()
            val source = source().apply { exportGate = gate }
            chosen.addLast(folder.resolve("saida.json"))
            openRights(source)

            click("guest-export")
            press("guest-export-continue")

            onNodeWithText("Exportando…").assertExists()
            onNodeWithTag("guest-export").assertIsNotEnabled()

            gate.complete(Unit)
            waitForIdle()
            onNodeWithText("Exportar os dados").assertExists()
        }

    @Test
    fun anonymizeAsksTwiceAndOnlyTheExactWordEnablesTheFinalButton() =
        runComposeUiTest {
            val source = source()
            openRights(source)

            onNodeWithText("Anonimizar o perfil").assertExists()
            onNodeWithTag("guest-anonymize-step1").assertDoesNotExist()

            click("guest-anonymize")
            onNodeWithTag("guest-anonymize-step1").assertExists()
            onNode(hasText("A anonimização não tem volta.", substring = true)).assertExists()
            onNodeWithTag("guest-anonymize-word").assertDoesNotExist()

            press("guest-anonymize-continue")
            onNodeWithTag("guest-anonymize-word").assertExists()
            onNodeWithTag("guest-anonymize-confirm").assertIsNotEnabled()

            onNodeWithTag("guest-anonymize-word").performTextInput("anonimizar")
            waitForIdle()
            onNodeWithTag("guest-anonymize-confirm").assertIsNotEnabled()

            onNodeWithTag("guest-anonymize-word").performTextClearance()
            onNodeWithTag("guest-anonymize-word").performTextInput("ANONIMIZAR")
            waitForIdle()
            onNodeWithTag("guest-anonymize-confirm").assertIsEnabled()
            assertTrue(source.anonymizeCalls.isEmpty())
        }

    @Test
    fun cancellingTheAnonymizationDoesNotCallTheServer() =
        runComposeUiTest {
            val source = source()
            openRights(source)

            click("guest-anonymize")
            press("guest-anonymize-cancel")

            onNodeWithTag("guest-anonymize-step1").assertDoesNotExist()
            onNodeWithTag("guest-anonymize").assertExists()
            assertTrue(source.anonymizeCalls.isEmpty())
        }

    @Test
    fun confirmingAnonymizesAndShowsTheNoticeWithOnlyTheExportLeft() =
        runComposeUiTest {
            val source = source()
            openRights(source)

            click("guest-anonymize")
            press("guest-anonymize-continue")
            onNodeWithTag("guest-anonymize-word").performTextInput("ANONIMIZAR")
            waitForIdle()
            press("guest-anonymize-confirm")

            assertEquals(listOf(maria.id.toString()), source.anonymizeCalls)
            onNodeWithText("Perfil anonimizado.").assertExists()
            onNodeWithTag("guest-anonymize").assertDoesNotExist()
            onNodeWithTag("guest-anonymize-word").assertDoesNotExist()
            onNodeWithTag("guest-export").assertExists()
            onNodeWithTag("guest-rights-error").assertDoesNotExist()
        }

    @Test
    fun anActiveStayShowsTheCatalogMessage() =
        runComposeUiTest {
            val source = source()
            source.anonymizeFailures.addLast(ApiError.Problem(409, "GUEST_HAS_ACTIVE_STAY", null, emptyList()))
            openRights(source)

            click("guest-anonymize")
            press("guest-anonymize-continue")
            onNodeWithTag("guest-anonymize-word").performTextInput("ANONIMIZAR")
            waitForIdle()
            press("guest-anonymize-confirm")

            onNodeWithTag("guest-rights-error").assertExists()
            onNodeWithText("O hóspede tem uma estadia em andamento.").assertExists()
            onNodeWithTag("guest-anonymize").assertExists()
        }

    @Test
    fun aMergedProfileOnlyShowsTheHint() =
        runComposeUiTest {
            openRights(source(GuestResponse.Status.MERGED))

            onNodeWithTag("guest-export").assertDoesNotExist()
            onNodeWithText("Faça o pedido no perfil atual.").assertExists()
        }
}
