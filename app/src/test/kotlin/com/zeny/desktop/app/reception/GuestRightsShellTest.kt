package com.zeny.desktop.app.reception

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.AppController
import com.zeny.desktop.app.AppRoot
import com.zeny.desktop.app.AreaContent
import com.zeny.desktop.app.LocalGuestFileToolsFactory
import com.zeny.desktop.app.guests.FakeGuestSource
import com.zeny.desktop.app.guests.GuestFileTools
import com.zeny.desktop.app.shell.Area
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.ProbeResult
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.pdf.SaveLocationChooser
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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

/**
 * A exportação do titular pela casca real (AppRoot), com a aprovação de superior (ADR 0013): o servidor pede a
 * aprovação, o coordenador da casca abre o diálogo, e a repetição leva o token. O seletor nativo é trocado por um falso
 * (`LocalGuestFileToolsFactory`), que devolve um caminho de um diretório do teste.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class GuestRightsShellTest {
    private val folder: Path = createTempDirectory("direitos-casca")
    private val target = folder.resolve("saida.json")
    private val chosen = ArrayDeque<Path?>()
    private val grants = mutableListOf<ApprovalInput>()

    @AfterTest
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun fakeTools(): (java.awt.Frame?) -> GuestFileTools =
        {
            val saver = SaveLocationChooser { chosen.removeFirstOrNull() }
            val now = UnconfinedTestDispatcher()
            GuestFileTools({ null }, saver, now, now, saver)
        }

    private fun guests(): FakeGuestSource {
        val source = pfGuests().apply { exportNeedsApproval = true }
        val id = source.profiles.keys.single()
        source.namePages[null] = Page(listOf(source.profiles.getValue(id).guest), null)
        return source
    }

    private fun conn(guests: FakeGuestSource) =
        PfConn(pfReception(), pfPerms, guests) { input ->
            grants += input
            "token-1"
        }

    private fun ComposeUiTest.logIn(conn: PfConn) {
        setContent {
            val scope = rememberCoroutineScope()
            val controller = remember { AppController(PfSettings(), { conn }, { ProbeResult.Ok("1.0") }, scope) }
            ZenyTheme {
                CompositionLocalProvider(LocalGuestFileToolsFactory provides fakeTools()) {
                    AppRoot(controller, devMode = false)
                }
            }
        }
        onNodeWithTag("login-user").performTextInput("ana")
        onNodeWithTag("login-password").performTextInput("segredo-123")
        onNodeWithText("Entrar").performClick()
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

    private fun ComposeUiTest.exists(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    /** Do perfil aberto até a aprovação: aba, "Exportar os dados", "Continuar". */
    private fun ComposeUiTest.exportFromTheProfile() {
        chosen.addLast(target)
        click("guest-tab-rights")
        click("guest-export")
        press("guest-export-continue")
    }

    private fun ComposeUiTest.approve() {
        onNodeWithTag("approval-login").performTextInput("joana.gerente")
        onNodeWithTag("approval-pin").performTextInput("1234")
        onNodeWithTag("approval-reason").performTextInput("Pedido do titular")
        onNodeWithTag("approval-confirm").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.assertExportedAfterApproval(source: FakeGuestSource) {
        assertTrue(exists("approval-login"), "o diálogo de aprovação não abriu")
        assertTrue(!target.exists(), "gravou antes da aprovação")
        approve()
        assertEquals(listOf(ApprovalInput("joana.gerente", "1234", "Pedido do titular")), grants)
        assertEquals(listOf(null, "token-1"), source.exportTokens)
        assertContentEquals(source.exportPackage.json, Files.readAllBytes(target))
        onNodeWithText("Dados exportados.").assertExists()
    }

    @Test
    fun guestsAreaProfileRunsTheApprovalOnExport() =
        runComposeUiTest {
            val source = guests()
            logIn(conn(source))
            onNodeWithText("Hóspedes").performClick()
            waitForIdle()
            onNodeWithTag("guest-search-name").performTextInput("Maria")
            press("guest-search-name-submit")
            press("guest-row-${source.profiles.keys.single()}")

            exportFromTheProfile()

            assertExportedAfterApproval(source)
        }

    @Test
    fun receptionOpenerProfileRunsTheApprovalOnExport() =
        runComposeUiTest {
            val source = guests()
            logIn(conn(source))
            onNodeWithText("Recepção").performClick()
            waitForIdle()
            press("row-$pfResId")
            press("open-check-in")
            press("swap-guest")
            onNodeWithTag("guest-query").performTextInput("Maria")
            press("guest-search")
            click("guest-view-profile-0")

            exportFromTheProfile()

            assertExportedAfterApproval(source)
        }

    @Test
    fun withoutCoordinatorTheForbiddenShowsTheCatalogMessage() =
        runComposeUiTest {
            val source = guests()
            val conn = conn(source)
            conn.state.value = SessionState.Active("u-1", "s-1", false)
            setContent {
                ZenyTheme {
                    CompositionLocalProvider(LocalGuestFileToolsFactory provides fakeTools()) {
                        AreaContent(Area.GUESTS, conn, "s-1", pfPerms)
                    }
                }
            }
            waitForIdle()
            onNodeWithTag("guest-search-name").performTextInput("Maria")
            press("guest-search-name-submit")
            press("guest-row-${source.profiles.keys.single()}")

            exportFromTheProfile()

            assertEquals(listOf<String?>(null), source.exportTokens)
            onNodeWithText("Esta ação precisa da aprovação de um superior.").assertExists()
            assertTrue(!target.exists())
            assertTrue(!exists("approval-login"))
        }
}
