package com.zeny.desktop.app.guests

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.facade.GuestDataExport
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.pdf.SaveLocationChooser
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.ByteArrayOutputStream
import java.io.PrintStream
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
private const val CLOCK_SLACK_SECONDS = 2L

/**
 * A exportação dos dados do titular só escreve no destino escolhido (critério 1 da etapa, no molde do
 * `GuestAttachmentsDiskTest`): durante a exportação, o `tmpdir` isolado da partida fica sem permissão de escrita (um
 * temporário de passagem faria a gravação falhar) e o `user.home` aponta para uma pasta isolada. Depois, o único
 * arquivo novo nas pastas isoladas e no diretório de trabalho é o destino, com exatamente os bytes do pacote, e nem a
 * saída nem os outros arquivos escritos trazem o conteúdo do pacote nem o caminho.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class GuestRightsDiskTest {
    private val sentinel = "Sentinela-${UUID.randomUUID()}"
    private val maria = guest(fullName = "Maria $sentinel")
    private val guestId = maria.id.toString()
    private val pack =
        (
            "{\"guestId\":\"$guestId\",\"sections\":" +
                "[{\"name\":\"profile\",\"data\":{\"note\":\"$sentinel\"}}]}"
        ).toByteArray()
    private val targets = ArrayDeque<Path?>()

    @Test
    fun exportWritesOnlyTheChosenPath() {
        assumeTrue("posix" in FileSystems.getDefault().supportedFileAttributeViews(), "sem permissões POSIX")
        val tmp = Paths.get(System.getProperty("java.io.tmpdir"))
        val prefs = Paths.get(System.getProperty("java.util.prefs.userRoot"))
        for (root in listOf(tmp, prefs)) assertTrue(root.toString().contains("app/build/tmp"), "fora: $root")
        val home = Files.createDirectories(tmp.parent.resolve("test-home-${UUID.randomUUID()}"))
        val chosen = Files.createDirectories(home.resolve("Documentos"))
        val target = chosen.resolve("titular-${UUID.randomUUID()}.json")
        targets.addLast(target)
        val roots = listOf(home, tmp, prefs, Paths.get("").toAbsolutePath())
        val captured = ByteArrayOutputStream()
        val (out, err) = System.out to System.err
        val realHome = System.getProperty("user.home")
        val tmpPermissions = Files.getPosixFilePermissions(tmp)
        val started = Instant.now().minusSeconds(CLOCK_SLACK_SECONDS)
        lateinit var before: Set<Path>
        try {
            val source =
                FakeGuestSource().apply {
                    profiles[guestId] = GuestVersion(maria, "\"1\"")
                    exportPackage = GuestDataExport(pack, hasAttachments = true)
                }
            runComposeUiTest {
                setContent {
                    ZenyTheme {
                        GuestProfileDialog(source, guestId, setOf(READ), files = tools(), approvals = approvals()) {}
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

                exportThroughTheScreen()
                assertEquals(listOf(guestId), source.exportCalls)
            }
        } finally {
            Files.setPosixFilePermissions(tmp, tmpPermissions)
            System.setProperty("user.home", realHome)
            System.setOut(out)
            System.setErr(err)
        }

        try {
            val secrets = listOf(sentinel, guestId, target.fileName.toString())
            val output = captured.toString(Charsets.UTF_8)
            for (secret in secrets) assertFalse(secret in output, "dado do pacote na saída")
            val created = files(roots) - before
            assertEquals(setOf(target.toAbsolutePath().normalize()), created, "arquivo novo fora do destino escolhido")
            assertContentEquals(pack, Files.readAllBytes(target))
            val since = FileTime.from(started)
            for (file in files(roots).filter { it !in created && Files.getLastModifiedTime(it) >= since }) {
                val text = String(Files.readAllBytes(file), Charsets.ISO_8859_1)
                for (secret in secrets) assertFalse(secret in text, "dado do pacote em $file")
            }
        } finally {
            home.deleteRecursively()
        }
    }

    private fun ComposeUiTest.exportThroughTheScreen() {
        click("guest-tab-rights")
        click("guest-export")
        press("guest-export-continue")
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-rights-notice") }
        assertFalse(exists("guest-rights-error"))
    }

    private fun approvals() = GuestApprovals({ it.run(null) }, { it.run(null) })

    private fun tools(): GuestFileTools {
        val saver = SaveLocationChooser { targets.removeFirstOrNull() }
        return GuestFileTools({ null }, saver, UnconfinedTestDispatcher(), UnconfinedTestDispatcher(), saver)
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

    private companion object {
        const val LOAD_TIMEOUT_MILLIS = 30_000L
    }
}
