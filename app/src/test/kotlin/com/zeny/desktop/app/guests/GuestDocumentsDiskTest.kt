package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.FileTime
import java.time.Instant
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.random.Random
import kotlin.streams.asSequence
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val REVEAL = "guests.documents.reveal"
private const val NUMBER_DIGITS = 11
private const val CLOCK_SLACK_SECONDS = 2L

/**
 * O número revelado não chega ao disco nem à saída (no molde do `TokenLeakTest` do `core`): revela, oculta, troca de
 * aba e fecha o perfil pelo diálogo real, com stdout e stderr capturados; depois, nem a saída nem os arquivos das
 * preferências e do `tmpdir` isolados (`app/build.gradle.kts`), nem os do diretório de trabalho escritos durante o
 * teste, contêm o número. O número é sorteado por execução: nenhum artefato antigo o contém.
 */
@OptIn(ExperimentalTestApi::class)
class GuestDocumentsDiskTest {
    private val number = (1..NUMBER_DIGITS).joinToString("") { Random.nextInt(0, 10).toString() }
    private val sentinel = "sentinela-${UUID.randomUUID()}"
    private val node: Preferences = Preferences.userRoot().node("zeny-test-${UUID.randomUUID()}")
    private val maria = guest(documents = listOf(GuestDocumentResponse.Type.CPF to "***.***.***-**"))
    private val documentId =
        maria.documents
            .single()
            .id
            .toString()

    @AfterTest
    fun tearDown() {
        node.removeNode()
        Preferences.userRoot().flush()
    }

    @Test
    fun revealedNumberIsNeverWrittenToDiskNorLog() {
        val started = Instant.now().minusSeconds(CLOCK_SLACK_SECONDS)
        // A varredura precisa enxergar as preferências: a sentinela prova que ela leu o nó gravado.
        node.put("sentinel", sentinel)
        node.flush()
        val source =
            FakeGuestSource().apply {
                profiles[maria.id.toString()] = GuestVersion(maria, "\"1\"")
                numbers[documentId] = number
            }
        val captured = ByteArrayOutputStream()
        val (out, err) = System.out to System.err
        System.setOut(PrintStream(captured, true))
        System.setErr(PrintStream(captured, true))
        try {
            runComposeUiTest { revealHideAndClose(source) }
        } finally {
            System.setOut(out)
            System.setErr(err)
        }
        Preferences.userRoot().flush()

        assertFalse(number in captured.toString(Charsets.UTF_8), "número na saída")
        assertNoNumberOnDisk(started)
    }

    private fun ComposeUiTest.revealHideAndClose(source: FakeGuestSource) {
        var open by mutableStateOf(true)
        setContent {
            ZenyTheme {
                if (open) GuestProfileDialog(source, maria.id.toString(), setOf(READ, REVEAL)) { open = false }
            }
        }
        waitForIdle()
        click("guest-tab-documents")
        click("guest-reveal-$documentId")
        onNodeWithText(number, substring = true).assertExists()
        click("guest-hide-$documentId")
        click("guest-reveal-$documentId")
        click("guest-tab-data")
        click("guest-tab-documents")
        click("guest-reveal-$documentId")
        onNodeWithText(number, substring = true).assertExists()
        click("guest-close")
        onNodeWithText(number, substring = true).assertDoesNotExist()
        assertFalse(open)
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    /** Os arquivos das preferências e do `tmpdir` isolados, e os do diretório de trabalho escritos desde [since]. */
    private fun assertNoNumberOnDisk(since: Instant) {
        val isolated = listOf("java.util.prefs.userRoot", "java.io.tmpdir").map { Paths.get(System.getProperty(it)) }
        for (root in isolated) assertTrue(root.toString().contains("app/build/tmp"), "fora do isolamento: $root")
        val written =
            regularFiles(Paths.get("").toAbsolutePath()).filter {
                Files.getLastModifiedTime(it) >= FileTime.from(since)
            }
        val files = (isolated.flatMap(::regularFiles) + written).distinct()
        val texts = files.associateWith { String(Files.readAllBytes(it), Charsets.ISO_8859_1) }
        assertTrue(texts.values.any { sentinel in it }, "preferências não encontradas em $isolated")
        for ((file, text) in texts) assertFalse(number in text, "número em $file")
    }

    private fun regularFiles(root: Path): List<Path> =
        if (Files.isDirectory(root)) {
            Files.walk(root).use { paths -> paths.asSequence().filter(Files::isRegularFile).toList() }
        } else {
            emptyList()
        }
}
