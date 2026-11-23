package com.zeny.desktop.app.guests

import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.NewGuest
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.util.UUID
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

private const val WIDTH = 1280
private const val HEIGHT = 900
private const val LOAD_TIMEOUT_MILLIS = 60_000L
private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val ATTACH_READ = "guests.attachments.read"
private const val ATTACH_MANAGE = "guests.attachments.manage"
private const val PHOTO = "guests.id-document-photo"
private const val GUEST_NAME = "Hóspede Verificação E07"
private const val CPF_BASE_DIGITS = 9
private const val CPF_FIRST_WEIGHT = 10
private const val CPF_SECOND_WEIGHT = 11
private const val CPF_MODULUS = 11
private const val DIGITS = 10

/**
 * Verificação da E07 contra um servidor real (o ambiente `zeny-front`), pelo `CoreConnection` real e pela aba Anexos
 * real. **Escreve** no servidor: cria um hóspede fictício "Hóspede Verificação E07" com um CPF válido sorteado (o
 * contrato não apaga hóspedes, então cada rodada deixa um), envia um PNG gerado no teste como "Foto de documento", vê
 * o anexo na lista, abre (o download pela URL assinada decodifica como imagem no visualizador) e retira. A trilha da
 * emissão da URL e do download fica no servidor (`GET /api/v1/audit-entries`, como administrador).
 *
 * Opt-in próprio: pulada sem `ZENY_LIVE_GUESTS=1`. Com ele, exige `ZENY_LIVE_URL`, `ZENY_LIVE_VIEWER_LOGIN` e
 * `ZENY_LIVE_VIEWER_PASSWORD`; se esse usuário não tiver `guests.profiles.manage` e `guests.attachments.manage`, tudo
 * vai com `ZENY_LIVE_ADMIN_LOGIN` e `ZENY_LIVE_ADMIN_PASSWORD` (ou `ZENY_LIVE_ADMIN_NEW_PASSWORD`). Nada do hóspede
 * nem do arquivo vai para a saída além dos ids: as conferências são booleanas. Comando, só num subshell:
 * `(set -a; . <arquivo>; set +a; ZENY_LIVE_GUESTS=1 ./gradlew :app:test --tests '*LiveGuestAttachmentCheck' --rerun)`
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class LiveGuestAttachmentCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    /** Um usuário logado: a fonte de hóspedes da conexão real e as permissões efetivas do `me`. */
    private class Actor(
        val core: ZenyCore,
        val connection: CoreConnection,
        val permissions: Set<String>,
    ) {
        val source: GuestSource = checkNotNull(connection.guestSource()) { "a conexão não tem hóspedes" }
    }

    /** Um anexo enviado pela verificação, de [guestId], por [actor]. */
    private class Sent(
        val actor: Actor,
        val guestId: String,
        val fileId: String,
    )

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_GUESTS") == "1", "sem ZENY_LIVE_GUESTS=1: verificação real pulada")
    }

    @Test
    @OptIn(ExperimentalPathApi::class)
    fun attachmentFlowAgainstTheServer() {
        val opened = mutableListOf<Actor>()
        val folder = createTempDirectory("live-anexo")
        // O anexo enviado e ainda não retirado: o finally o retira se a verificação cair no meio.
        var leftover: Sent? = null
        try {
            val viewer = login("ZENY_LIVE_VIEWER_LOGIN", listOf("ZENY_LIVE_VIEWER_PASSWORD")).also { opened += it }
            val needed = setOf(READ, MANAGE, ATTACH_READ, ATTACH_MANAGE)
            val manager =
                if (viewer.permissions.containsAll(needed)) {
                    viewer
                } else {
                    login("ZENY_LIVE_ADMIN_LOGIN", listOf("ZENY_LIVE_ADMIN_PASSWORD", "ZENY_LIVE_ADMIN_NEW_PASSWORD"))
                        .also { opened += it }
                }
            assertTrue(manager.permissions.containsAll(needed), "sem as permissões de perfil e de anexo")

            val guestId = runBlocking { manager.core.guests.create(newGuest(validCpf())) }.id.toString()
            println("LiveGuestAttachmentCheck: hóspede $guestId")
            val png = Files.write(folder.resolve("anexo.png"), samplePng())
            val tools =
                GuestFileTools({ png }, { null }, UnconfinedTestDispatcher(), UnconfinedTestDispatcher())

            runDesktopComposeUiTest(WIDTH, HEIGHT) {
                setContent {
                    ZenyTheme { GuestProfileDialog(manager.source, guestId, manager.permissions, files = tools) {} }
                }
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-tab-attachments") }
                click("guest-tab-attachments")
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-attachment-upload") }
                click("guest-attachment-purpose-$PHOTO")
                click("guest-attachment-upload")
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) {
                    exists("guest-attachments-notice") || exists("guest-attachments-error")
                }
                assertTrue(exists("guest-attachments-notice"), "o envio foi recusado")

                val listed = runBlocking { manager.source.attachments(guestId) }
                listed.firstOrNull()?.let { leftover = Sent(manager, guestId, it.fileId.toString()) }
                assertTrue(listed.size == 1 && listed.single().purpose == PHOTO, "a lista não tem a foto enviada")
                val fileId = listed.single().fileId.toString()
                println("LiveGuestAttachmentCheck: anexo $fileId")
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-attachment-$fileId") }

                openAndRemove(fileId)
                assertTrue(runBlocking { manager.source.attachments(guestId) }.isEmpty(), "o anexo não saiu")
                leftover = null
                println("LiveGuestAttachmentCheck: E07 conferida no hóspede $guestId, anexo $fileId")
            }
        } finally {
            leftover?.let(::removeLeftover)
            folder.deleteRecursively()
            opened.forEach { actor ->
                runCatching { runBlocking { actor.connection.logout() } }
                actor.connection.close()
            }
        }
    }

    /** Abre o anexo (a imagem precisa decodificar), fecha o visualizador e o retira pela tela. */
    private fun DesktopComposeUiTest.openAndRemove(fileId: String) {
        click("guest-attachment-open-$fileId")
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) {
            exists("guest-attachment-image") || exists("guest-attachment-unreadable") ||
                exists("guest-attachments-error")
        }
        assertTrue(exists("guest-attachment-image"), "o conteúdo baixado não decodificou como imagem")
        press("guest-attachment-close")

        click("guest-attachment-remove-$fileId")
        press("guest-attachment-remove-confirm")
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { !exists("guest-attachment-$fileId") }
    }

    /** A retirada de limpeza de um anexo que a verificação enviou e não chegou a retirar; a saída leva só o id. */
    private fun removeLeftover(sent: Sent) {
        val removed = runCatching { runBlocking { sent.actor.source.removeAttachment(sent.guestId, sent.fileId) } }
        println("LiveGuestAttachmentCheck: retirada de limpeza do anexo ${sent.fileId}: ${removed.isSuccess}")
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.press(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.exists(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun login(
        loginVariable: String,
        passwordVariables: List<String>,
    ): Actor {
        val url = ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida")
        val login = env(loginVariable)
        val passwords = passwordVariables.mapNotNull { System.getenv(it)?.takeIf(String::isNotEmpty) }
        if (passwords.isEmpty()) fail("defina ${passwordVariables.first()} para a verificação real")
        for (password in passwords) {
            val core = ZenyCore(url, MemorySettings())
            val connection = CoreConnection(core)
            val actor =
                runCatching {
                    runBlocking {
                        connection.login(login, password)
                        Actor(core, connection, connection.me().permissions)
                    }
                }.getOrNull()
            if (actor != null) return actor
            connection.close()
        }
        fail("o login de $loginVariable foi recusado")
    }

    private fun newGuest(cpf: String) =
        NewGuest(
            fullName = GUEST_NAME,
            documentType = "CPF",
            documentNumber = cpf,
            issuingCountry = null,
            nationality = "BR",
            birthDate = BusinessDate.parse("1990-01-15"),
        )

    private fun validCpf(): String {
        while (true) {
            val base = List(CPF_BASE_DIGITS) { Random.nextInt(DIGITS) }
            if (base.distinct().size == 1) continue
            val first = checkDigit(base, CPF_FIRST_WEIGHT)
            val second = checkDigit(base + first, CPF_SECOND_WEIGHT)
            return (base + first + second).joinToString("")
        }
    }

    private fun checkDigit(
        digits: List<Int>,
        firstWeight: Int,
    ): Int {
        val sum = digits.mapIndexed { index, digit -> digit * (firstWeight - index) }.sum()
        return (sum * DIGITS % CPF_MODULUS) % DIGITS
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
