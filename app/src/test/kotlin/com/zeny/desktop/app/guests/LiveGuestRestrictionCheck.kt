package com.zeny.desktop.app.guests

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.zeny.desktop.app.reception.GuestPickerPanel
import com.zeny.desktop.app.reception.GuestPickerState
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.NewGuest
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import de.quati.kotlin.util.Option
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.util.UUID
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val WIDTH = 1400
private const val HEIGHT = 900
private const val LOAD_TIMEOUT_MILLIS = 60_000L
private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val RESTRICTIONS_MANAGE = "guests.restrictions.manage"
private const val REHEARSAL = "ENSAIO E08"
private const val REASON = "Ensaio E08 da lista de restrição"
private const val CPF_BASE_DIGITS = 9
private const val CPF_FIRST_WEIGHT = 10
private const val CPF_SECOND_WEIGHT = 11
private const val CPF_MODULUS = 11
private const val DIGITS = 10

/**
 * Verificação da lista de restrição da E08 contra um servidor real (o ambiente `zeny-front`), pelo `CoreConnection`
 * real, pelo perfil real e pelo seletor de hóspede da recepção real. Num hóspede criado para isso ("ENSAIO E08" e um
 * sufixo da rodada), como gerente: inclui na lista com motivo pela tela do perfil e vê o aviso; a busca por nome do
 * seletor da recepção devolve o hóspede com o aviso; retira da lista pela tela e vê o aviso sumir, no perfil e no
 * seletor.
 *
 * **Escreve e não desfaz o cadastro**: cada rodada deixa no servidor um hóspede fictício "ENSAIO E08", fora da lista.
 *
 * Opt-in próprio: pulada sem `ZENY_LIVE_GUESTS=1`. Com ele, exige `ZENY_LIVE_URL`, `ZENY_LIVE_VIEWER_LOGIN` e
 * `ZENY_LIVE_VIEWER_PASSWORD`; se esse usuário não tiver `guests.profiles.read`, `guests.profiles.manage` e
 * `guests.restrictions.manage`, a verificação vai com `ZENY_LIVE_ADMIN_LOGIN` e `ZENY_LIVE_ADMIN_PASSWORD` (ou
 * `ZENY_LIVE_ADMIN_NEW_PASSWORD`). Nada do hóspede vai para a saída além dos ids: as conferências de dado são
 * booleanas e as mensagens de falha são fixas. Comando, só num subshell:
 * `(set -a; . <arquivo>; set +a; ZENY_LIVE_GUESTS=1 ./gradlew :app:test --tests '*LiveGuestRestrictionCheck' --rerun)`
 */
@OptIn(ExperimentalTestApi::class)
class LiveGuestRestrictionCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    /** Um usuário logado: o `core`, a conexão real e as permissões efetivas do `me`. */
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
    @Suppress("LongMethod") // um roteiro só: criar, incluir, ver o aviso no perfil e no seletor, retirar e conferir
    fun restrictionThroughTheProfileShowsInThePickerAndLiftingClearsIt() {
        val opened = mutableListOf<Actor>()
        try {
            val viewer = login("ZENY_LIVE_VIEWER_LOGIN", listOf("ZENY_LIVE_VIEWER_PASSWORD")).also { opened += it }
            val needed = listOf(READ, MANAGE, RESTRICTIONS_MANAGE)
            val actor =
                if (needed.all { it in viewer.permissions }) {
                    viewer
                } else {
                    login("ZENY_LIVE_ADMIN_LOGIN", listOf("ZENY_LIVE_ADMIN_PASSWORD", "ZENY_LIVE_ADMIN_NEW_PASSWORD"))
                        .also { opened += it }
                }
            needed.forEach { assertTrue(it in actor.permissions, "nenhum usuário da verificação tem $it") }

            val name = "$REHEARSAL ${UUID.randomUUID().toString().take(8)}"
            val guestId =
                runBlocking {
                    actor.core.guests
                        .create(NewGuest(name, "CPF", randomCpf(), null, "BR", BIRTH))
                        .id
                        .toString()
                }
            println("LiveGuestRestrictionCheck: hóspede $guestId")

            runDesktopComposeUiTest(WIDTH, HEIGHT) {
                setContent {
                    ZenyTheme { GuestProfileDialog(actor.source, guestId, actor.permissions) {} }
                }
                waitForIdle()
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-restrict") }
                assertTrue(!exists("guest-restriction-notice"), "o hóspede novo já está na lista")
                click("guest-restrict")
                onNodeWithTag("guest-restriction-reason").performTextInput(REASON)
                click("guest-restriction-confirm")
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) {
                    exists("guest-restriction-notice") || exists("guest-restriction-error")
                }
                assertTrue(exists("guest-restriction-notice"), "a inclusão pela tela não concluiu")
            }

            val listed = runBlocking { actor.core.guests.profile(guestId) }.guest
            val reason = (listed.restriction as? Option.Some)?.value?.reason
            assertEquals(REASON, reason, "o perfil lido não traz o motivo gravado")
            println("LiveGuestRestrictionCheck: $guestId na lista de restrição")

            pickerShowsTheNotice(actor, name, expected = true)

            runDesktopComposeUiTest(WIDTH, HEIGHT) {
                setContent {
                    ZenyTheme { GuestProfileDialog(actor.source, guestId, actor.permissions) {} }
                }
                waitForIdle()
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-restriction-notice") }
                click("guest-restriction-lift")
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-restriction-lift-confirm") }
                click("guest-restriction-lift-confirm")
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) {
                    !exists("guest-restriction-notice") || exists("guest-restriction-error")
                }
                assertTrue(!exists("guest-restriction-notice"), "a retirada pela tela não concluiu")
            }

            val cleared = runBlocking { actor.core.guests.profile(guestId) }.guest
            assertNull((cleared.restriction as? Option.Some)?.value, "o perfil lido ainda traz a restrição")
            println("LiveGuestRestrictionCheck: $guestId fora da lista de restrição")

            pickerShowsTheNotice(actor, name, expected = false)
        } finally {
            closeAll(opened)
        }
    }

    /** A busca por nome do seletor da recepção devolve o hóspede da rodada, com o aviso só quando [expected]. */
    private fun pickerShowsTheNotice(
        actor: Actor,
        name: String,
        expected: Boolean,
    ) {
        val reception = assertNotNull(actor.connection.receptionSource(), "a conexão não tem recepção")
        runDesktopComposeUiTest(WIDTH, HEIGHT) {
            setContent {
                val scope = rememberCoroutineScope()
                val state =
                    remember { GuestPickerState(reception, scope, canSearch = true, canCreate = false) {} }
                ZenyTheme { GuestPickerPanel(state) }
            }
            waitForIdle()
            onNodeWithTag("guest-query").performTextInput(name)
            click("guest-search")
            waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-result-0") || exists("guest-error") }
            assertTrue(exists("guest-result-0"), "a busca do seletor não devolveu o hóspede da rodada")
            assertEquals(expected, exists("guest-restricted-0"), "o aviso do seletor (esperado: $expected)")
        }
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollToIfPossible().performClick()
        waitForIdle()
    }

    private fun SemanticsNodeInteraction.performScrollToIfPossible(): SemanticsNodeInteraction =
        runCatching { performScrollTo() }.getOrDefault(this)

    private fun DesktopComposeUiTest.exists(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun closeAll(opened: List<Actor>) {
        opened.forEach { actor ->
            runCatching { runBlocking { actor.connection.logout() } }
            actor.connection.close()
        }
    }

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

    private fun randomCpf(): String {
        while (true) {
            val base = List(CPF_BASE_DIGITS) { Random.nextInt(DIGITS) }
            if (base.distinct().size == 1) continue
            return cpfOf(base.joinToString(""))
        }
    }

    /** O CPF com os dígitos verificadores da [base] de 9 dígitos (o mesmo cálculo do `FictitiousDocuments` do seed). */
    private fun cpfOf(base: String): String {
        val digits = base.map { it - '0' }
        val first = checkDigit(digits, CPF_FIRST_WEIGHT)
        val second = checkDigit(digits + first, CPF_SECOND_WEIGHT)
        return base + first + second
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

    private companion object {
        val BIRTH: BusinessDate = BusinessDate.parse("1975-06-15")
    }
}
