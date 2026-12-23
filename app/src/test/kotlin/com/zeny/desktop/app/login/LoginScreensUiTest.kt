package com.zeny.desktop.app.login

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.ProbeResult
import com.zeny.desktop.design.theme.ZenyTheme
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val MASK = '•'
private const val PNG_SIGNATURE_SIZE = 8
private const val PNG_CHUNK_OVERHEAD = 3 * Int.SIZE_BYTES
private const val PNG_IDAT = 0x49444154
private val isPassword = SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)
private val noLiveRegion = SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion)

/** O que a tela desenha no campo (o `InputText` cru fica só na semântica, como em todo campo do Compose). */
private fun showsOnlyMask(length: Int) =
    SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(MASK.toString().repeat(length)))

private fun SemanticsNodeInteraction.assertPoliteMessage(text: String) =
    assertTextEquals(text)
        .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))

@OptIn(ExperimentalTestApi::class)
class LoginScreensUiTest {
    private class RecordingBackend : LoginBackend {
        val passwords = mutableListOf<String>()

        override suspend fun probe(url: ServerUrl): ProbeResult = ProbeResult.Ok("1.0")

        override suspend fun login(
            url: ServerUrl,
            login: String,
            password: String,
        ): LoginOutcome {
            passwords += password
            return LoginOutcome.Failed("Login ou senha inválidos.")
        }
    }

    @Test
    fun accessScreensShowPackagedZenyLogo() {
        runSkikoComposeUiTest(size = Size(1366f, 768f), density = Density(1f)) {
            setContent {
                val scope = rememberCoroutineScope()
                val state = remember { LoginState(RecordingBackend(), "http://localhost:8088", "ana", scope) }
                ZenyTheme { LoginScreen(state, notice = null) }
            }
            assertLogoAbove("Entrar no Zeny Hotel Manager")
        }
        runSkikoComposeUiTest(size = Size(1366f, 768f), density = Density(1f)) {
            setContent {
                val scope = rememberCoroutineScope()
                val state = remember { PasswordChangeState({ _, _ -> }, {}, { false }, scope) }
                ZenyTheme { PasswordChangeScreen(state, onLogout = {}) }
            }
            assertLogoAbove("Troque sua senha")
        }
    }

    private fun ComposeUiTest.assertLogoAbove(title: String) {
        val logo = onNodeWithTag("access-logo").assertIsDisplayed().assertContentDescriptionEquals("Zeny Smart Hotel")
        val heading = onNodeWithText(title).assertIsDisplayed()
        val logoBounds = logo.getUnclippedBoundsInRoot()
        assertEquals(120.dp, logoBounds.bottom - logoBounds.top)
        assertEquals(116.dp, logoBounds.right - logoBounds.left)
        assertTrue(logoBounds.bottom <= heading.getUnclippedBoundsInRoot().top)
    }

    @Test
    fun missingOrUnreadableAccessLogoKeepsTitleAndActions() {
        val unreadable =
            object : InputStream() {
                override fun read(): Int = throw IOException("Falha de leitura")
            }
        val logos =
            listOf(
                loadAccessLogo { null },
                loadAccessLogo { "inválido".byteInputStream() },
                loadAccessLogo { unreadable },
            )
        for (logo in logos) {
            assertNull(logo)
            assertAccessPanelFallback(logo)
        }
    }

    @Test
    fun truncatedAccessLogoFallsBackToTitleAndActions() {
        val full = packagedAccessLogo()
        val fullLogo =
            assertNotNull(loadAccessLogo { full.inputStream() }, "o PNG completo do classpath precisa carregar")
        assertEquals(931, fullLogo.width)
        assertEquals(962, fullLogo.height)
        // Truncar dentro dos dados de imagem (IDAT) deixa um cabeçalho válido; o decodificador do Skia
        // tolera o corte e devolve um raster parcial. C03 exige o fallback, não a marca quebrada.
        val truncated = loadAccessLogo { full.copyOf(full.size / 2).inputStream() }
        assertNull(truncated, "PNG truncado em ${full.size / 2} de ${full.size} bytes")
        for (cut in listOf(full.size / 4, full.size - 1)) {
            assertNull(loadAccessLogo { full.copyOf(cut).inputStream() }, "PNG truncado em $cut de ${full.size} bytes")
        }
        assertAccessPanelFallback(truncated)
    }

    @Test
    fun accessLogoWithIncompleteImageDataFallsBackToTitleAndActions() {
        val incomplete = truncatePngImageData(packagedAccessLogo())
        val logo = loadAccessLogo { incomplete.inputStream() }
        assertNull(logo, "IDAT incompleto deve ser rejeitado mesmo com CRC e IEND válidos")
        assertAccessPanelFallback(logo)
    }

    private fun assertAccessPanelFallback(logo: ImageBitmap?) {
        runSkikoComposeUiTest(size = Size(640f, 320f), density = Density(1f)) {
            var clicks = 0
            setContent {
                ZenyTheme {
                    FormPanel(title = "Acesso", logo = logo) {
                        Button(onClick = { clicks++ }) { Text("Testar") }
                    }
                }
            }
            onNodeWithTag("access-logo").assertDoesNotExist()
            val heading = onNodeWithText("Acesso").assertIsDisplayed()
            val panel = onNodeWithTag("access-form-panel")
            assertEquals(panel.getUnclippedBoundsInRoot().top, heading.getUnclippedBoundsInRoot().top)
            onNodeWithText("Testar").assertIsDisplayed().performClick()
            runOnIdle { assertEquals(1, clicks) }
        }
    }

    private fun packagedAccessLogo(): ByteArray =
        checkNotNull(LoginState::class.java.getResourceAsStream("/branding/zeny-smart-hotel.png")) {
            "recurso /branding/zeny-smart-hotel.png ausente do classpath de teste"
        }.use { it.readBytes() }

    /** Preserva o cabeçalho e o IEND; reempacota a primeira metade dos dados de imagem com CRC válido. */
    private fun truncatePngImageData(png: ByteArray): ByteArray {
        val chunks = ByteBuffer.wrap(png)
        chunks.position(PNG_SIGNATURE_SIZE)
        val imageData = ByteArrayOutputStream()
        var firstIdat: Int? = null
        while (chunks.hasRemaining()) {
            val chunkStart = chunks.position()
            val length = chunks.int
            val type = chunks.int
            if (type == PNG_IDAT) {
                firstIdat = firstIdat ?: chunkStart
                imageData.write(png, chunks.position(), length)
            }
            chunks.position(chunks.position() + length + Int.SIZE_BYTES)
        }

        val prefixSize = checkNotNull(firstIdat)
        val imageDataSize = imageData.size() / 2
        check(imageDataSize > 0)
        val iendStart = png.size - PNG_CHUNK_OVERHEAD
        val truncated = ByteBuffer.allocate(prefixSize + PNG_CHUNK_OVERHEAD + imageDataSize + PNG_CHUNK_OVERHEAD)
        truncated.put(png, 0, prefixSize)
        truncated.putInt(imageDataSize)
        val typeStart = truncated.position()
        truncated.putInt(PNG_IDAT)
        truncated.put(imageData.toByteArray(), 0, imageDataSize)
        val crc = CRC32().apply { update(truncated.array(), typeStart, truncated.position() - typeStart) }
        truncated.putInt(crc.value.toInt())
        truncated.put(png, iendStart, PNG_CHUNK_OVERHEAD)
        return truncated.array()
    }

    @Test
    fun loginPasswordIsMasked() =
        runComposeUiTest {
            lateinit var state: LoginState
            setContent {
                val scope = rememberCoroutineScope()
                state = remember { LoginState(RecordingBackend(), "http://localhost:8088", "ana", scope) }
                ZenyTheme { LoginScreen(state, notice = null) }
            }
            onNodeWithTag("login-password").performTextInput("segredo")
            waitForIdle()

            assertEquals("segredo", state.password)
            onNodeWithTag("login-password").assert(isPassword).assert(showsOnlyMask("segredo".length))
        }

    @Test
    fun enterCallsSubmitAndShowsTheMessage() =
        runComposeUiTest {
            val backend = RecordingBackend()
            lateinit var state: LoginState
            setContent {
                val scope = rememberCoroutineScope()
                state = remember { LoginState(backend, "http://localhost:8088", "ana", scope) }
                ZenyTheme { LoginScreen(state, notice = null) }
            }
            onNodeWithTag("login-server").assertTextContains("http://localhost:8088")
            onNodeWithTag("login-user").assertTextContains("ana")
            onNodeWithTag("login-message").assertDoesNotExist()
            onNodeWithTag("login-password").performTextInput("segredo")
            onNodeWithText("Entrar").performClick()
            waitForIdle()

            assertEquals(listOf("segredo"), backend.passwords)
            assertEquals("", state.password)
            onNodeWithTag("login-message").assertPoliteMessage("Login ou senha inválidos.")
        }

    @Test
    fun testButtonShowsProbeResultAndNoticeIsShown() =
        runComposeUiTest {
            setContent {
                val scope = rememberCoroutineScope()
                val state = remember { LoginState(RecordingBackend(), "http://localhost:8088", null, scope) }
                ZenyTheme { LoginScreen(state, notice = "Sua sessão foi encerrada. Entre novamente.") }
            }
            onNodeWithTag("login-notice")
                .assertTextContains("Sua sessão foi encerrada. Entre novamente.")
                .assert(noLiveRegion)
            onNodeWithTag("login-probe-message").assertDoesNotExist()
            onNodeWithText("Testar").performClick()
            waitForIdle()

            onNodeWithTag("login-probe-message").assertPoliteMessage("Servidor encontrado (versão 1.0).")
        }

    @Test
    fun passwordChangeFieldsAreMaskedAndSubmitCallsChange() =
        runComposeUiTest {
            val changes = mutableListOf<Pair<String, String>>()
            setContent {
                val scope = rememberCoroutineScope()
                val state =
                    remember {
                        PasswordChangeState(
                            change = { current, new -> changes += current to new },
                            retry = {},
                            awaitingRefresh = { false },
                            scope = scope,
                        )
                    }
                ZenyTheme { PasswordChangeScreen(state, onLogout = {}) }
            }
            onNodeWithTag("password-current").performTextInput("senha-antiga")
            onNodeWithTag("password-new").performTextInput("uma-senha-bem-longa")
            onNodeWithTag("password-confirm").performTextInput("uma-senha-bem-longa")
            waitForIdle()
            onNodeWithTag("password-current").assert(isPassword).assert(showsOnlyMask("senha-antiga".length))
            listOf("password-new", "password-confirm").forEach {
                onNodeWithTag(it).assert(isPassword).assert(showsOnlyMask("uma-senha-bem-longa".length))
            }

            onNodeWithText("Trocar senha").performClick()
            waitForIdle()

            assertEquals(listOf("senha-antiga" to "uma-senha-bem-longa"), changes)
        }

    @Test
    fun passwordChangeFailureIsPoliteWithoutAnnouncingStaticInstructions() =
        runComposeUiTest {
            val technicalCause = "causa técnica sintética"
            setContent {
                val scope = rememberCoroutineScope()
                val state =
                    remember {
                        PasswordChangeState(
                            change = { _, _ -> throw IllegalStateException(technicalCause) },
                            retry = {},
                            awaitingRefresh = { false },
                            scope = scope,
                        )
                    }
                ZenyTheme { PasswordChangeScreen(state, onLogout = {}) }
            }
            onNodeWithTag("password-hint")
                .assertTextEquals("O servidor pede uma senha nova antes de continuar. Use de 12 a 128 caracteres.")
                .assert(noLiveRegion)
            onNodeWithTag("password-message").assertDoesNotExist()
            onNodeWithTag("password-current").performTextInput("senha-antiga")
            onNodeWithTag("password-new").performTextInput("uma-senha-bem-longa")
            onNodeWithTag("password-confirm").performTextInput("uma-senha-bem-longa")
            onNodeWithText("Trocar senha").performClick()
            waitForIdle()

            onNodeWithTag("password-message").assertPoliteMessage("Não foi possível trocar a senha.")
            onNodeWithText(technicalCause, substring = true).assertDoesNotExist()
        }

    @Test
    fun shortLoginScrollsToSubmitWithKeyboard() =
        runSkikoComposeUiTest(size = Size(640f, 320f), density = Density(1f)) {
            val backend = RecordingBackend()
            lateinit var state: LoginState
            setContent {
                val scope = rememberCoroutineScope()
                state = remember { LoginState(backend, "http://localhost:8088", "ana", scope) }
                ZenyTheme { LoginScreen(state, notice = "Sua sessão foi encerrada. Entre novamente.") }
            }

            val submit = onNodeWithText("Entrar")
            onNodeWithTag("access-form-scroll").assert(hasScrollAction())
            assertNotEquals(submit.getUnclippedBoundsInRoot(), submit.getBoundsInRoot())
            onNodeWithTag("login-server").performClick().assertIsFocused().performKeyInput { pressKey(Key.Tab) }
            onNodeWithText("Testar").assertIsFocused().performKeyInput { pressKey(Key.Tab) }
            onNodeWithTag("login-user").assertIsFocused().performKeyInput { pressKey(Key.Tab) }
            val password = onNodeWithTag("login-password").assertIsFocused()
            password.performTextInput("senha-ficticia")
            password.assert(isPassword).assert(showsOnlyMask("senha-ficticia".length))
            password.performKeyInput { pressKey(Key.Tab) }

            submit.assertIsFocused()
            assertEquals(submit.getUnclippedBoundsInRoot(), submit.getBoundsInRoot())
            submit.performKeyInput { pressKey(Key.Enter) }
            waitForIdle()

            assertEquals(listOf("senha-ficticia"), backend.passwords)
            assertEquals("", state.password)
            onNodeWithTag("login-message").assertTextContains("Login ou senha inválidos.")
        }

    @Test
    fun shortPasswordChangeCanReachSubmitAndLogout() =
        runSkikoComposeUiTest(size = Size(640f, 320f), density = Density(1f)) {
            val changes = mutableListOf<Pair<String, String>>()
            var logouts = 0
            setContent {
                val scope = rememberCoroutineScope()
                val state =
                    remember {
                        PasswordChangeState(
                            change = { current, new -> changes += current to new },
                            retry = {},
                            awaitingRefresh = { false },
                            scope = scope,
                        )
                    }
                ZenyTheme { PasswordChangeScreen(state, onLogout = { logouts++ }) }
            }

            val current = onNodeWithTag("password-current").performClick().assertIsFocused()
            current.performTextInput("senha-antiga")
            current.assert(isPassword).assert(showsOnlyMask("senha-antiga".length))
            current.performKeyInput { pressKey(Key.Tab) }
            val new = onNodeWithTag("password-new").assertIsFocused()
            new.performTextInput("uma-senha-bem-longa")
            new.assert(isPassword).assert(showsOnlyMask("uma-senha-bem-longa".length))
            new.performKeyInput { pressKey(Key.Tab) }
            val confirm = onNodeWithTag("password-confirm").assertIsFocused()
            confirm.performTextInput("uma-senha-bem-longa")
            confirm.assert(isPassword).assert(showsOnlyMask("uma-senha-bem-longa".length))

            val submit = onNodeWithText("Trocar senha").performScrollTo()
            assertEquals(submit.getUnclippedBoundsInRoot(), submit.getBoundsInRoot())
            confirm.performKeyInput { pressKey(Key.Tab) }
            submit.assertIsFocused().performKeyInput { pressKey(Key.Enter) }
            waitForIdle()
            assertEquals(listOf("senha-antiga" to "uma-senha-bem-longa"), changes)

            submit.performKeyInput { pressKey(Key.Tab) }
            val logout = onNodeWithText("Sair").assertIsFocused()
            assertEquals(logout.getUnclippedBoundsInRoot(), logout.getBoundsInRoot())
            logout.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
            submit.assertIsFocused().performKeyInput { pressKey(Key.Tab) }
            logout.assertIsFocused().performKeyInput { pressKey(Key.Enter) }
            waitForIdle()

            assertEquals(1, logouts)
        }
}
