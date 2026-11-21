package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.NewGuest
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.util.UUID
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

private const val WIDTH = 1280
private const val HEIGHT = 900
private const val LOAD_TIMEOUT_MILLIS = 60_000L
private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val REVEAL = "guests.documents.reveal"
private const val GUEST_NAME = "Hóspede Verificação E01"
private const val GENDER_DESCRIPTION = "Descrição fictícia da verificação E01"
private const val CPF_BASE_DIGITS = 9
private const val CPF_FIRST_WEIGHT = 10
private const val CPF_SECOND_WEIGHT = 11
private const val CPF_MODULUS = 11
private const val DIGITS = 10
private const val PROFILE_TAG = "guest-profile"

/**
 * Verificação do perfil do hóspede contra um servidor real (o ambiente `zeny-front`), pelo `CoreConnection` real e
 * pelos estados e telas reais. **Escreve** no servidor (cria um hóspede fictício "Hóspede Verificação E01" com um CPF
 * válido sorteado na rodada e grava o gênero dele; o contrato não apaga hóspedes, então cada rodada deixa um), por isso
 * tem opt-in próprio: pulada sem `ZENY_LIVE_GUESTS=1`. Com ele, exige `ZENY_LIVE_URL`, `ZENY_LIVE_VIEWER_LOGIN` e
 * `ZENY_LIVE_VIEWER_PASSWORD`; se esse usuário não tiver `guests.profiles.manage` ou `guests.documents.reveal`, essas
 * ações vão com `ZENY_LIVE_ADMIN_LOGIN` e `ZENY_LIVE_ADMIN_PASSWORD` (ou `ZENY_LIVE_ADMIN_NEW_PASSWORD`). As
 * credenciais e o número do documento nunca são impressos, e nenhuma captura é feita com o número na tela. Imprime o
 * id do hóspede e do documento, para conferir a trilha em `GET /api/v1/audit-entries`, e grava as capturas em
 * `build/live/guest-*.png`. Comando, só num subshell:
 * `(set -a; . <arquivo>; set +a; ZENY_LIVE_GUESTS=1 ./gradlew :app:test --tests '*LiveGuestProfileCheck' --rerun)`
 */
@OptIn(ExperimentalTestApi::class)
class LiveGuestProfileCheck {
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

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_GUESTS") == "1", "sem ZENY_LIVE_GUESTS=1: verificação real pulada")
    }

    @Test
    @Suppress("LongMethod") // um roteiro só: criar, buscar, ver o mascarado, revelar, ocultar e gravar o gênero
    fun profileFlowAgainstTheServer() {
        val opened = mutableListOf<Actor>()
        try {
            val viewer = login("ZENY_LIVE_VIEWER_LOGIN", listOf("ZENY_LIVE_VIEWER_PASSWORD")).also { opened += it }
            assertTrue(READ in viewer.permissions, "o usuário de leitura não tem $READ")
            val admin by lazy {
                login("ZENY_LIVE_ADMIN_LOGIN", listOf("ZENY_LIVE_ADMIN_PASSWORD", "ZENY_LIVE_ADMIN_NEW_PASSWORD"))
                    .also { opened += it }
            }
            val revealer = if (REVEAL in viewer.permissions) viewer else admin
            val manager = if (MANAGE in viewer.permissions) viewer else admin
            assertTrue(REVEAL in revealer.permissions, "nenhum usuário da verificação tem $REVEAL")
            assertTrue(MANAGE in manager.permissions, "nenhum usuário da verificação tem $MANAGE")

            val cpf = validCpf()
            val created = runBlocking { manager.core.guests.create(newGuest(cpf)) }
            val guestId = created.id.toString()
            val documentId =
                created.documents
                    .single()
                    .id
                    .toString()
            println(
                "LiveGuestProfileCheck: hóspede $guestId, documento $documentId (confira GET /api/v1/audit-entries)",
            )

            var actor by mutableStateOf(viewer)
            var search: GuestSearchState? = null
            runDesktopComposeUiTest(WIDTH, HEIGHT) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { GuestSearchState(viewer.source, viewer.permissions, scope) }
                    search = state
                    ZenyTheme { GuestsScreen(state, actor.source, actor.permissions) }
                }
                waitForIdle()
                val state = checkNotNull(search)

                // Por nome: a lista paginada até achar o hóspede da rodada.
                runOnUiThread {
                    state.name = GUEST_NAME
                    state.searchByName()
                }
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) {
                    val idle = !state.searching
                    val found = state.results.any { it.id == guestId }
                    // Cada rodada deixa um hóspede com o mesmo nome: a página seguinte, até o desta.
                    if (idle && !found && state.hasMore) runOnUiThread { state.loadMore() }
                    found || (idle && !state.hasMore) || state.error != null
                }
                assertTrue(state.results.any { it.id == guestId }, "a busca por nome não achou o hóspede da rodada")

                // Por documento: só ele.
                runOnUiThread {
                    state.documentType = "CPF"
                    state.documentNumber = cpf
                    state.searchByDocument()
                }
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { !state.searching && state.searched }
                assertEquals(listOf(guestId), state.results.map { it.id }, "a busca por documento")
                // O campo da busca ainda mostra o CPF digitado: sai da tela antes de qualquer conferência ou captura.
                runOnUiThread { state.documentNumber = "" }
                waitForIdle()
                assertNoNumberOnScreen(cpf)

                // O perfil com o usuário de leitura: só o mascarado.
                openProfile(guestId)
                click("guest-tab-documents")
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-document-$documentId") }
                capture("guest-masked", cpf)
                click("guest-close")

                // Revelar, com quem pode: o número na tela, e fora dela ao trocar de aba.
                actor = revealer
                waitForIdle()
                openProfile(guestId)
                click("guest-tab-documents")
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-reveal-$documentId") }
                assertTrue(
                    onAllNodesWithText(GuestText.REVEAL_AUDITED).fetchSemanticsNodes().isNotEmpty(),
                    "sem o aviso da trilha de auditoria",
                )
                click("guest-reveal-$documentId")
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-revealed-$documentId") }
                // Comparação booleana: um assertEquals poria o número na mensagem de falha.
                assertTrue(digitsOn("guest-revealed-$documentId") == cpf, "o número revelado não é o do documento")
                click("guest-tab-data")
                click("guest-tab-documents")
                assertFalse(exists("guest-revealed-$documentId"), "o número voltou depois de trocar de aba")
                capture("guest-after-reveal", cpf)
                click("guest-close")

                // O gênero OTHER com descrição, com quem pode editar, e a releitura.
                actor = manager
                waitForIdle()
                openProfile(guestId)
                click("guest-edit")
                onNodeWithTag("guest-gender-OTHER").performScrollTo().performClick()
                waitForIdle()
                onNodeWithTag("field-genderDescription").performScrollTo().performTextReplacement(GENDER_DESCRIPTION)
                click("guest-save")
                waitUntil(
                    timeoutMillis = LOAD_TIMEOUT_MILLIS,
                ) { exists("guest-notice") || exists("guest-edit-message") }
                assertTrue(exists("guest-notice"), "o perfil não foi salvo")
                capture("guest-gender", cpf)
                click("guest-close")
            }
            val reread = runBlocking { manager.source.profile(guestId) }.guest
            assertEquals(GuestResponse.Gender.OTHER, (reread.gender as? Option.Some)?.value)
            assertEquals(GENDER_DESCRIPTION, (reread.genderDescription as? Option.Some)?.value)
            println("LiveGuestProfileCheck: gênero OTHER com descrição gravado e relido; capturas em build/live/")
        } finally {
            opened.forEach { actor ->
                runCatching { runBlocking { actor.connection.logout() } }
                actor.connection.close()
            }
        }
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

    private fun DesktopComposeUiTest.openProfile(guestId: String) {
        val row = onAllNodesWithTag("guest-row-$guestId").fetchSemanticsNodes()
        if (row.isEmpty()) fail("o hóspede da rodada não está na lista")
        onNodeWithTag("guest-row-$guestId").performClick()
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-tab-documents") }
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollToIfPossible().performClick()
        waitForIdle()
    }

    private fun SemanticsNodeInteraction.performScrollToIfPossible(): SemanticsNodeInteraction =
        runCatching { performScrollTo() }.getOrDefault(this)

    private fun DesktopComposeUiTest.exists(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.digitsOn(tag: String): String =
        onNodeWithTag(tag)
            .fetchSemanticsNode()
            .config
            .let { config ->
                config.getOrElse(SemanticsProperties.Text) { emptyList() }
            }.joinToString("") { it.text }
            .filter(Char::isDigit)

    /** Nenhum texto da tela tem o número (só dígitos ou com a máscara de CPF). */
    private fun DesktopComposeUiTest.assertNoNumberOnScreen(cpf: String) {
        val formatted = "${cpf.substring(0, 3)}.${cpf.substring(3, 6)}.${cpf.substring(6, 9)}-${cpf.substring(9)}"
        val found =
            onAllNodesWithText(cpf, substring = true).fetchSemanticsNodes().isNotEmpty() ||
                onAllNodesWithText(formatted, substring = true).fetchSemanticsNodes().isNotEmpty()
        assertFalse(found, "o número completo apareceu na tela")
    }

    /**
     * Grava a tela em `build/live/[name].png`, só depois de conferir que o número não está nela. O diálogo do perfil é
     * uma raiz própria (como no `LiveCheckOutCheck`): com ele aberto, captura a raiz que o contém; sem ele, a primeira
     * raiz com área.
     */
    private fun DesktopComposeUiTest.capture(
        name: String,
        cpf: String,
    ) {
        assertNoNumberOnScreen(cpf)
        val file = File("build/live/$name.png")
        file.parentFile.mkdirs()
        val roots = onAllNodes(isRoot(), useUnmergedTree = true)
        val nodes = roots.fetchSemanticsNodes()
        val sized = nodes.indices.filter { nodes[it].size.width > 0 && nodes[it].size.height > 0 }
        val chosen = sized.firstOrNull { nodes[it].hasTag(PROFILE_TAG) } ?: sized.firstOrNull()
        checkNotNull(chosen) { "nenhuma raiz com tamanho para capturar" }
        ImageIO.write(roots[chosen].captureToImage().toAwtImage(), "png", file)
    }

    private fun SemanticsNode.hasTag(tag: String): Boolean =
        config.getOrNull(SemanticsProperties.TestTag) == tag || children.any { it.hasTag(tag) }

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
