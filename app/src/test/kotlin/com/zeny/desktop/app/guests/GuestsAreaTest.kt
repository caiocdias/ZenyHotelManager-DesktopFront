package com.zeny.desktop.app.guests

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.AreaContent
import com.zeny.desktop.app.guestFileTools
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.app.shell.Area
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.HotelInfo
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.pdf.FileDialogOpenChooser
import com.zeny.desktop.design.pdf.FileDialogSaveChooser
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val DOMAINS = "fnrh.domains.read"
private const val MASKED = "***.456.789-**"

/** A área Hóspedes ligada à casca: a busca, o perfil em diálogo e o aviso sem a porta. */
@OptIn(ExperimentalTestApi::class)
class GuestsAreaTest {
    private class Conn(
        private val guests: GuestSource?,
    ) : ServerConnection {
        override val state = MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false))

        override suspend fun login(
            login: String,
            password: String,
        ) = Unit

        override suspend fun changePassword(
            current: String,
            new: String,
        ) = Unit

        override suspend fun retryPasswordChangeRefresh() = Unit

        override suspend fun logout() = Unit

        override suspend fun me(): Me = Me("u-1", "ana", "Ana Souza", setOf(READ))

        override suspend fun hotel(): HotelInfo = HotelInfo("Hotel Mar Azul", configured = true)

        override suspend fun businessDate(): BusinessDate = BusinessDate(LocalDate.of(2026, 3, 7))

        override suspend fun grant(
            required: ApiError.ApprovalRequired,
            input: ApprovalInput,
        ): String = error("não usado")

        override fun guestSource(): GuestSource? = guests

        override fun close() = Unit
    }

    private class Settings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val maria =
        guest(
            fullName = "Maria Teste",
            gender = GuestResponse.Gender.FEMALE,
            documents = listOf(GuestDocumentResponse.Type.CPF to MASKED),
        )

    private fun source() =
        FakeGuestSource().apply {
            namePages[null] = Page(listOf(maria), null)
            profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
        }

    private fun ComposeUiTest.area(
        source: GuestSource?,
        permissions: Set<String>,
    ) {
        setContent { ZenyTheme { AreaContent(Area.GUESTS, Conn(source), "s-1", permissions) } }
        waitForIdle()
    }

    private fun ComposeUiTest.searchMaria() {
        onNodeWithTag("guest-search-name").performTextInput("Maria")
        onNodeWithTag("guest-search-name-submit").performClick()
        waitForIdle()
    }

    @Test
    fun connectionWithoutGuestSourceShowsANotice() =
        runComposeUiTest {
            area(null, setOf(READ))

            onNodeWithText("Hóspedes indisponível nesta conexão.").assertExists()
        }

    @Test
    fun searchListsTheMaskedDocumentAndOpensTheProfile() =
        runComposeUiTest {
            val source = source()
            area(source, setOf(READ, MANAGE))

            searchMaria()
            onNodeWithText("CPF $MASKED").assertExists()
            onNodeWithText("Maria Teste").performClick()
            waitForIdle()

            assertEquals(listOf(maria.id.toString()), source.profileCalls)
            onNodeWithText("Dados").assertExists()
            onNodeWithText("Documentos").assertExists()
            onNodeWithText("Gênero: Feminino").assertExists()
            onNodeWithTag("guest-edit").assertExists()
        }

    @Test
    fun theAreaHandsTheFileToolsToTheProfile() =
        runComposeUiTest {
            area(source(), setOf(READ, "guests.attachments.read", "guests.attachments.manage"))

            searchMaria()
            onNodeWithText("Maria Teste").performClick()
            waitForIdle()
            click("guest-tab-attachments")

            onNodeWithTag("guest-attachment-upload").assertExists()
        }

    @Test
    fun fileToolsUseTheAttachmentTitles() {
        val tools = guestFileTools(null)

        assertEquals("Enviar arquivo", assertIs<FileDialogOpenChooser>(tools.open).title)
        assertEquals("Salvar anexo", assertIs<FileDialogSaveChooser>(tools.save).title)
    }

    @Test
    fun withoutManageThereIsNoEditButton() =
        runComposeUiTest {
            area(source(), setOf(READ))

            searchMaria()
            onNodeWithText("Maria Teste").performClick()
            waitForIdle()

            onNodeWithText("Dados").assertExists()
            onNodeWithTag("guest-edit").assertDoesNotExist()
        }

    @Test
    fun coreConnectionOffersTheGuestSource() =
        runTest {
            val core = ZenyCore(checkNotNull(ServerUrl.parse("http://servidor.teste")), Settings())
            CoreConnection(core).use { connection ->
                val source = assertNotNull(connection.guestSource())

                // O id é validado pela fachada do `core`, antes de ir à rede.
                assertFailsWith<IllegalArgumentException> { source.profile("não-é-uuid") }
            }
        }

    @Test
    fun coreConnectionMergesThroughTheCurationFacade() =
        runTest {
            val core = ZenyCore(checkNotNull(ServerUrl.parse("http://servidor.teste")), Settings())
            CoreConnection(core).use { connection ->
                val source = assertNotNull(connection.guestSource())

                // A fachada de curadoria valida antes de ir à rede: id inválido e sobrevivente sem ETag.
                assertFailsWith<IllegalArgumentException> {
                    source.mergeGuests(GuestVersion(maria, "\"1\""), "não-é-uuid", emptySet())
                }
                assertFailsWith<IllegalArgumentException> {
                    source.mergeGuests(GuestVersion(maria, " "), UUID.randomUUID().toString(), emptySet())
                }
            }
        }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    @Test
    fun savingTheProfileRedoesTheSearchAndTheRowShowsTheNewNameAndVip() =
        runComposeUiTest {
            val source = source()
            area(source, setOf(READ, MANAGE))
            searchMaria()
            onNodeWithText("Maria Teste").performClick()
            waitForIdle()

            onNodeWithTag("guest-edit").performClick()
            waitForIdle()
            onNodeWithTag("field-fullName").performScrollTo().performTextReplacement("Maria Nova")
            click("guest-vip")
            onNodeWithTag("guest-save").performClick()
            waitForIdle()
            val saved = source.profiles.getValue(maria.id.toString()).guest
            source.namePages[null] = Page(listOf(saved), null)
            assertEquals(1, source.nameCalls.size, "a busca foi refeita antes de fechar o perfil")

            onNodeWithTag("guest-close").performClick()
            waitForIdle()

            assertEquals(listOf<Pair<String, String?>>("Maria" to null, "Maria" to null), source.nameCalls)
            onNodeWithText("Maria Nova").assertExists()
            onNodeWithText("VIP").assertExists()
        }

    @Test
    fun closingWithoutSavingKeepsTheList() =
        runComposeUiTest {
            val source = source()
            area(source, setOf(READ, MANAGE))
            searchMaria()
            onNodeWithText("Maria Teste").performClick()
            waitForIdle()

            onNodeWithTag("guest-close").performClick()
            waitForIdle()

            assertEquals(1, source.nameCalls.size)
        }

    @Test
    fun theSearchByDocumentIsRedoneAndTheNumberStaysInTheField() =
        runComposeUiTest {
            val source = source().apply { byDocument = listOf(maria) }
            area(source, setOf(READ, MANAGE))
            onNodeWithTag("guest-search-number").performTextInput("52998224725")
            onNodeWithTag("guest-search-document-submit").performClick()
            waitForIdle()
            onNodeWithText("Maria Teste").performClick()
            waitForIdle()

            onNodeWithTag("guest-edit").performClick()
            waitForIdle()
            click("guest-vip")
            onNodeWithTag("guest-save").performClick()
            waitForIdle()
            source.byDocument = listOf(source.profiles.getValue(maria.id.toString()).guest)
            onNodeWithTag("guest-close").performClick()
            waitForIdle()

            assertEquals(2, source.documentCalls.size)
            assertEquals(source.documentCalls[0], source.documentCalls[1])
            onNodeWithText("VIP").assertExists()
            onNodeWithTag("guest-search-number").assertTextEquals("Número do documento", "52998224725")
        }

    @Test
    fun theRecordedSensitiveLabelAppearsNowhere() =
        runComposeUiTest {
            val source = source()
            area(source, setOf(READ, MANAGE, DOMAINS))
            searchMaria()
            onNodeWithText("Maria Teste").performClick()
            waitForIdle()
            click("guest-tab-sensitive")
            click("guest-race-BROWN")
            click("guest-disability-FISICA")
            click("guest-sensitive-save")
            onNodeWithText("Gravação concluída.").assertExists()

            // Na aba, "Parda" e "Física" só existem como escolhas, nenhuma marcada.
            onNodeWithTag("guest-race-BROWN").assertIsNotSelected()
            onNodeWithTag("guest-race-none").assertIsSelected()
            onNodeWithTag("guest-disability-FISICA").assertIsNotSelected()
            onNodeWithTag("guest-disability-none").assertIsSelected()
            assertNowhere("BROWN", "FISICA")
            listOf("guest-tab-data", "guest-tab-documents", "guest-tab-consents").forEach {
                click(it)
                assertNowhere("Parda", "Física", "BROWN", "FISICA")
            }

            onNodeWithTag("guest-close").performClick()
            waitForIdle()
            searchMaria()
            onNodeWithText("Maria Teste").assertExists()
            assertNowhere("Parda", "Física", "BROWN", "FISICA")
        }

    private fun ComposeUiTest.assertNowhere(vararg texts: String) {
        texts.forEach { text ->
            val found = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes()
            assertTrue(found.isEmpty(), "\"$text\" apareceu na tela")
        }
    }
}
