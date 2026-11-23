package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.sun.net.httpserver.HttpServer
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.AttachmentContent
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.pdf.SaveLocationChooser
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions
import java.time.Instant
import java.util.UUID
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.streams.asSequence
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val ATTACH_READ = "guests.attachments.read"
private const val LOAD_TIMEOUT_MILLIS = 30_000L
private const val CLOCK_SLACK_SECONDS = 2L

/**
 * O anexo aberto e salvo não deixa cópia fora do destino escolhido (no molde do `GuestDocumentsDiskTest`): abre um
 * PNG e um PDF reais pelo diálogo do perfil, com o download pelo `core` real contra um servidor local (a URL assinada
 * com `token`), e os salva. Durante tudo, o `tmpdir` isolado da partida (`app/build.gradle.kts`) fica sem permissão de
 * escrita (um temporário de passagem faria a abertura falhar) e o `user.home` aponta para uma pasta isolada. Depois,
 * os únicos arquivos novos nas pastas isoladas e no diretório de trabalho são os dois destinos, e nem a saída nem os
 * arquivos escritos trazem o nome do hóspede, o `token` ou a `url`.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class GuestAttachmentsDiskTest {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private val token = "segredo-${UUID.randomUUID()}"
    private val maria = guest(fullName = "Maria Sentinela ${UUID.randomUUID()}")
    private val guestId = maria.id.toString()
    private val png = samplePng()
    private val pdf = samplePdf()
    private val photo = attachment(maria.id, "guests.id-document-photo", png.size.toLong(), "image/png")
    private val document = attachment(maria.id, "guests.document-pdf", pdf.size.toLong(), "application/pdf")
    private val targets = ArrayDeque<Path?>()

    @Test
    @OptIn(ExperimentalPathApi::class)
    fun openingAndSavingWriteOnlyTheChosenPath() {
        assumeTrue("posix" in FileSystems.getDefault().supportedFileAttributeViews(), "sem permissões POSIX")
        val tmp = Paths.get(System.getProperty("java.io.tmpdir"))
        val prefs = Paths.get(System.getProperty("java.util.prefs.userRoot"))
        for (root in listOf(tmp, prefs)) assertTrue(root.toString().contains("app/build/tmp"), "fora: $root")
        val home = Files.createDirectories(tmp.parent.resolve("test-home-${UUID.randomUUID()}"))
        val chosen = Files.createDirectories(home.resolve("Documentos"))
        val pngTarget = chosen.resolve("foto-${UUID.randomUUID()}.png")
        val pdfTarget = chosen.resolve("documento-${UUID.randomUUID()}.pdf")
        targets.addLast(pngTarget)
        targets.addLast(pdfTarget)
        val server = server()
        val url = "http://127.0.0.1:${server.address.port}"
        val roots = listOf(home, tmp, prefs, Paths.get("").toAbsolutePath())
        val captured = ByteArrayOutputStream()
        val (out, err) = System.out to System.err
        val realHome = System.getProperty("user.home")
        val tmpPermissions = Files.getPosixFilePermissions(tmp)
        val started = Instant.now().minusSeconds(CLOCK_SLACK_SECONDS)
        lateinit var before: Set<Path>
        try {
            CoreConnection(ZenyCore(checkNotNull(ServerUrl.parse(url)), MemorySettings())).use { connection ->
                val source = source(checkNotNull(connection.guestSource()))
                runComposeUiTest {
                    var open by mutableStateOf(true)
                    setContent {
                        ZenyTheme {
                            if (open) GuestProfileDialog(source, guestId, setOf(READ, ATTACH_READ), files = tools()) {}
                        }
                    }
                    // Com a tela de pé (o Skiko já carregado da pasta real), a partir daqui nada pode tocar o disco.
                    waitForIdle()
                    System.setOut(PrintStream(captured, true))
                    System.setErr(PrintStream(captured, true))
                    System.setProperty("user.home", home.toString())
                    before = files(roots)
                    Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("r-xr-xr-x"))
                    assertFalse(Files.isWritable(tmp), "o tmpdir continua gravável")

                    openAndSave()
                    open = false
                    waitForIdle()
                }
            }
        } finally {
            Files.setPosixFilePermissions(tmp, tmpPermissions)
            System.setProperty("user.home", realHome)
            System.setOut(out)
            System.setErr(err)
            server.stop(0)
        }

        try {
            val targets = listOf(pngTarget, pdfTarget)
            val secrets = listOf(token, url, maria.fullName) + targets.map { it.fileName.toString() }
            val output = captured.toString(Charsets.UTF_8)
            for (secret in secrets) assertFalse(secret in output, "segredo na saída")
            assertOnlyTheChosenFiles(roots, before, started, targets, secrets)
        } finally {
            home.deleteRecursively()
        }
    }

    /** Só os [targets] são novos, com os bytes certos, e nada escrito desde [started] traz um dos [secrets]. */
    private fun assertOnlyTheChosenFiles(
        roots: List<Path>,
        before: Set<Path>,
        started: Instant,
        targets: List<Path>,
        secrets: List<String>,
    ) {
        val created = files(roots) - before
        assertEquals(targets.toSet(), created, "arquivo novo fora do destino escolhido")
        assertContentEquals(png, Files.readAllBytes(targets[0]))
        assertContentEquals(pdf, Files.readAllBytes(targets[1]))
        val since = FileTime.from(started)
        val written = files(roots).filter { it !in created && Files.getLastModifiedTime(it) >= since }
        for (file in written) {
            val text = String(Files.readAllBytes(file), Charsets.ISO_8859_1)
            for (secret in secrets) assertFalse(secret in text, "segredo em $file")
        }
    }

    private fun ComposeUiTest.openAndSave() {
        click("guest-tab-attachments")
        click("guest-attachment-open-${photo.fileId}")
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-attachment-image") }
        press("guest-attachment-save")
        press("guest-attachment-save-notice-confirm")
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-attachment-status") }
        press("guest-attachment-close")

        click("guest-attachment-open-${document.fileId}")
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("pdf-page") }
        press("pdf-save")
        press("pdf-save-notice-confirm")
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("pdf-status") }
        press("pdf-close")
    }

    /** O perfil e a lista pelo falso; o download pelo `core` real (URL assinada e conteúdo pelo servidor local). */
    private fun source(real: GuestSource): GuestSource {
        val fake =
            FakeGuestSource().apply {
                profiles[guestId] = GuestVersion(maria, "\"1\"")
                attachmentLists[guestId] = mutableListOf(photo, document)
            }
        return object : GuestSource by fake {
            override suspend fun downloadAttachment(fileId: String): AttachmentContent = real.downloadAttachment(fileId)
        }
    }

    private fun tools(): GuestFileTools {
        val saver = SaveLocationChooser { targets.removeFirstOrNull() }
        return GuestFileTools({ null }, saver, UnconfinedTestDispatcher(), UnconfinedTestDispatcher())
    }

    /** O servidor local: a URL assinada do próprio servidor, com o `token`, e o conteúdo que só sai com ele. */
    private fun server(): HttpServer {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/api/v1/files/") { exchange ->
            val path = exchange.requestURI.path
            val id = path.removePrefix("/api/v1/files/").substringBefore('/')
            val (bytes, type) =
                when {
                    path.endsWith("/download-url") -> {
                        val signed = "http://127.0.0.1:${server.address.port}/api/v1/files/$id/content?token=$token"
                        "{\"url\":\"$signed\",\"expiresAt\":\"2026-11-23T12:05:00Z\"}".toByteArray() to
                            "application/json"
                    }

                    path.endsWith("/content") && exchange.requestURI.rawQuery == "token=$token" -> {
                        if (id == photo.fileId.toString()) png to "image/png" else pdf to "application/pdf"
                    }

                    else -> {
                        ByteArray(0) to "text/plain"
                    }
                }
            exchange.responseHeaders.add("Content-Type", type)
            val found = bytes.isNotEmpty()
            exchange.sendResponseHeaders(if (found) 200 else 404, if (found) bytes.size.toLong() else -1L)
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        return server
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

    private fun files(roots: List<Path>): Set<Path> =
        roots
            .filter(Files::isDirectory)
            .flatMap { root ->
                Files.walk(root).use { paths -> paths.asSequence().filter(Files::isRegularFile).toList() }
            }.map { it.toAbsolutePath().normalize() }
            .toSet()
}
