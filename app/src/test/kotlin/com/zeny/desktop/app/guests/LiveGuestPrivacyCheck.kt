package com.zeny.desktop.app.guests

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotSelected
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
import com.zeny.desktop.sdk.model.ConsentResponse
import com.zeny.desktop.sdk.model.GuestAddressDto
import de.quati.kotlin.util.Option
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.util.UUID
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

private const val WIDTH = 1280
private const val HEIGHT = 900
private const val LOAD_TIMEOUT_MILLIS = 60_000L
private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val GUEST_NAME = "Hóspede Verificação E06"
private const val STREET = "Rua Fictícia da Verificação"
private const val NUMBER = "100"
private const val DISTRICT = "Centro"
private const val CITY = "Florianópolis"
private const val IBGE = "4205407"
private const val UF = "SC"
private const val POSTAL_CODE = "88010-000"
private const val FLOOR = "Andar alto"
private const val BED = "Casal"
private const val PILLOW = "Macio"
private const val DIETARY = "Sem glúten (verificação E06)"
private const val RACE = "BROWN"
private const val RACE_LABEL = "Parda"
private const val DISABILITY = "FISICA"
private const val CPF_BASE_DIGITS = 9
private const val CPF_FIRST_WEIGHT = 10
private const val CPF_SECOND_WEIGHT = 11
private const val CPF_MODULUS = 11
private const val DIGITS = 10
private const val PROFILE_TAG = "guest-profile"

/**
 * Verificação da E06 contra um servidor real (o ambiente `zeny-front`), pelo `CoreConnection` real e pelos estados e
 * telas reais. **Escreve** no servidor: cria um hóspede fictício "Hóspede Verificação E06" com um CPF válido sorteado
 * (o contrato não apaga hóspedes, então cada rodada deixa um), marca-o VIP, concede "Restrições alimentares", edita o
 * endereço (residência BR), as preferências e a restrição alimentar, salva e relê os três com o VIP mantido; grava
 * raça/cor e deficiência e confere que a aba diz "Dados sensíveis gravados" sem nenhum valor, nem nas outras abas nem
 * na busca; revoga o consentimento e confere a revogação e a restrição vazia.
 *
 * Opt-in próprio: pulada sem `ZENY_LIVE_GUESTS=1`. Com ele, exige `ZENY_LIVE_URL`, `ZENY_LIVE_VIEWER_LOGIN` e
 * `ZENY_LIVE_VIEWER_PASSWORD`; se esse usuário não tiver `guests.profiles.manage`, as ações vão com
 * `ZENY_LIVE_ADMIN_LOGIN` e `ZENY_LIVE_ADMIN_PASSWORD` (ou `ZENY_LIVE_ADMIN_NEW_PASSWORD`). Sem `fnrh.domains.read`, a
 * deficiência vai pelo campo de código. Nada do hóspede vai para a saída além do id: as conferências são booleanas
 * (um `assertEquals` poria o valor na mensagem). As capturas ficam em `build/live/guest-privacy-*.png`, sem o CPF na
 * tela. Comando, só num subshell:
 * `(set -a; . <arquivo>; set +a; ZENY_LIVE_GUESTS=1 ./gradlew :app:test --tests '*LiveGuestPrivacyCheck' --rerun)`
 */
@OptIn(ExperimentalTestApi::class)
class LiveGuestPrivacyCheck {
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
    fun privacyFlowAgainstTheServer() {
        val opened = mutableListOf<Actor>()
        try {
            val viewer = login("ZENY_LIVE_VIEWER_LOGIN", listOf("ZENY_LIVE_VIEWER_PASSWORD")).also { opened += it }
            val manager =
                if (MANAGE in viewer.permissions) {
                    viewer
                } else {
                    login("ZENY_LIVE_ADMIN_LOGIN", listOf("ZENY_LIVE_ADMIN_PASSWORD", "ZENY_LIVE_ADMIN_NEW_PASSWORD"))
                        .also { opened += it }
                }
            assertTrue(READ in manager.permissions && MANAGE in manager.permissions, "sem $READ e $MANAGE")

            val cpf = validCpf()
            val guestId = runBlocking { manager.core.guests.create(newGuest(cpf)) }.id.toString()
            println("LiveGuestPrivacyCheck: hóspede $guestId")

            runDesktopComposeUiTest(WIDTH, HEIGHT) {
                var search: GuestSearchState? = null
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { GuestSearchState(manager.source, manager.permissions, scope) }
                    search = state
                    ZenyTheme { GuestsScreen(state, manager.source, manager.permissions) }
                }
                waitForIdle()
                val state = checkNotNull(search)
                findByDocument(state, cpf, guestId)

                markVipAndEditTheComplementaryData(guestId, cpf)
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { !state.searching && state.results.any { it.vip } }
                assertTrue(state.results.single().vip, "a linha da busca não mostra o VIP depois de salvar")
                assertComplementaryDataReread(manager, guestId)

                recordSensitiveData(guestId, cpf)
                revokeDietaryConsent(manager, guestId, cpf)
            }

            val reread = runBlocking { manager.source.profile(guestId) }.guest
            assertTrue(reread.vip, "o VIP se perdeu")
            assertTrue(reread.hasSensitiveData, "os dados sensíveis não ficaram gravados")
            assertTrue(reread.dietaryRestrictions.valueOrNull() == null, "a restrição ficou depois da revogação")
            val dietaryConsents =
                runBlocking { manager.source.consents(guestId) }
                    .filter { it.purpose == ConsentResponse.Purpose.DIETARY_RESTRICTIONS }
            val revoked = dietaryConsents.isNotEmpty() && dietaryConsents.none { it.active }
            assertTrue(revoked, "o consentimento segue ativo")
            println("LiveGuestPrivacyCheck: E06 conferida no hóspede $guestId; capturas em build/live/")
        } finally {
            opened.forEach { actor ->
                runCatching { runBlocking { actor.connection.logout() } }
                actor.connection.close()
            }
        }
    }

    /** Busca por documento, só ele na lista, e tira o CPF do campo antes de qualquer conferência ou captura. */
    private fun DesktopComposeUiTest.findByDocument(
        state: GuestSearchState,
        cpf: String,
        guestId: String,
    ) {
        runOnUiThread {
            state.documentType = "CPF"
            state.documentNumber = cpf
            state.searchByDocument()
        }
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { !state.searching && (state.searched || state.error != null) }
        assertTrue(state.results.map { it.id } == listOf(guestId), "a busca por documento não achou só o hóspede")
        runOnUiThread { state.documentNumber = "" }
        waitForIdle()
        assertNoNumberOnScreen(cpf)
    }

    /** VIP, o consentimento das restrições alimentares, o endereço, as preferências e a restrição, salvos. */
    private fun DesktopComposeUiTest.markVipAndEditTheComplementaryData(
        guestId: String,
        cpf: String,
    ) {
        openProfile(guestId)
        startEdit()
        click("guest-vip")
        save()

        click("guest-tab-consents")
        click("guest-consent-purpose-DIETARY_RESTRICTIONS")
        click("guest-consent-source-IN_PERSON")
        click("guest-consent-grant")
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) {
            onAllNodesWithText("Restrições alimentares: ativo", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        click("guest-tab-data")
        startEdit()
        // A restrição destrava quando a lista de consentimentos chega com o ativo.
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("field-dietaryRestrictions") }
        type("field-residenceCountry", "BR")
        type("field-address.street", STREET)
        type("field-address.number", NUMBER)
        type("field-address.district", DISTRICT)
        type("field-address.city", CITY)
        type("field-address.ibgeCityCode", IBGE)
        click("guest-state-$UF")
        type("field-address.postalCode", POSTAL_CODE)
        type("field-preferences.floor", FLOOR)
        type("field-preferences.bed", BED)
        type("field-preferences.pillow", PILLOW)
        type("field-dietaryRestrictions", DIETARY)
        save()
        capture("guest-privacy-data", cpf)
        click("guest-close")
    }

    private fun assertComplementaryDataReread(
        manager: Actor,
        guestId: String,
    ) {
        val guest = runBlocking { manager.source.profile(guestId) }.guest
        val address = (guest.address as? Option.Some)?.value
        assertTrue(guest.vip, "o VIP se perdeu ao salvar o endereço")
        assertTrue(
            address != null && address.street == STREET && address.number == NUMBER && address.district == DISTRICT &&
                address.city == CITY && address.ibgeCityCode == IBGE && address.state == GuestAddressDto.State.SC &&
                address.postalCode.filter(Char::isDigit) == POSTAL_CODE.filter(Char::isDigit),
            "o endereço relido não é o salvo",
        )
        val preferences = guest.preferences
        assertTrue(
            preferences.floor.valueOrNull() == FLOOR && preferences.bed.valueOrNull() == BED &&
                preferences.pillow.valueOrNull() == PILLOW,
            "as preferências relidas não são as salvas",
        )
        assertTrue(guest.dietaryRestrictions.valueOrNull() == DIETARY, "a restrição relida não é a salva")
    }

    /** Raça/cor e deficiência gravadas; a aba diz só que há dados, e nenhuma tela mostra o valor. */
    private fun DesktopComposeUiTest.recordSensitiveData(
        guestId: String,
        cpf: String,
    ) {
        openProfile(guestId)
        click("guest-tab-sensitive")
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) {
            exists("guest-disability-$DISABILITY") || exists("guest-disability-code")
        }
        click("guest-race-$RACE")
        val disabilityLabel: String?
        if (exists("guest-disability-$DISABILITY")) {
            disabilityLabel = textOf("guest-disability-$DISABILITY")
            click("guest-disability-$DISABILITY")
        } else {
            disabilityLabel = null
            type("guest-disability-code", DISABILITY)
        }
        click("guest-sensitive-save")
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) {
            exists("guest-sensitive-notice") || exists("guest-sensitive-error") || exists("guest-disability-error")
        }
        assertTrue(exists("guest-sensitive-notice"), "os dados sensíveis não foram gravados")
        assertTrue(
            onAllNodesWithText(GuestText.SENSITIVE_RECORDED).fetchSemanticsNodes().isNotEmpty(),
            "a aba não diz que há dados gravados",
        )
        onNodeWithTag("guest-race-$RACE").assertIsNotSelected()
        if (disabilityLabel != null) onNodeWithTag("guest-disability-$DISABILITY").assertIsNotSelected()
        assertTrue(onAllNodesWithText(DISABILITY, substring = true).fetchSemanticsNodes().isEmpty(), "o código ficou")
        capture("guest-privacy-sensitive", cpf)

        val hidden = listOfNotNull(RACE, RACE_LABEL, DISABILITY, disabilityLabel)
        listOf("guest-tab-data", "guest-tab-documents", "guest-tab-consents").forEach {
            click(it)
            assertNowhere(hidden)
        }
        click("guest-close")
        assertNowhere(hidden)
    }

    /** Revoga "Restrições alimentares": a lista mostra a revogação e a aba Dados, a restrição vazia. */
    private fun DesktopComposeUiTest.revokeDietaryConsent(
        manager: Actor,
        guestId: String,
        cpf: String,
    ) {
        val consentId =
            runBlocking { manager.source.consents(guestId) }
                .first { it.active && it.purpose == ConsentResponse.Purpose.DIETARY_RESTRICTIONS }
                .id
                .toString()
        openProfile(guestId)
        click("guest-tab-consents")
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-consent-revoke-$consentId") }
        click("guest-consent-revoke-$consentId")
        assertTrue(exists("guest-consent-revoke-warning"), "sem o aviso de que revogar apaga a restrição")
        click("guest-consent-revoke-source-IN_PERSON")
        click("guest-consent-revoke-confirm")
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) {
            onAllNodesWithText("Restrições alimentares: revogado", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        click("guest-tab-data")
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) {
            onAllNodesWithText("Restrição alimentar: ${GuestText.NOT_FILLED}").fetchSemanticsNodes().isNotEmpty()
        }
        capture("guest-privacy-revoked", cpf)
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-edit") }
        click("guest-close")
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
        if (!exists("guest-row-$guestId")) fail("o hóspede da rodada não está na lista")
        onNodeWithTag("guest-row-$guestId").performClick()
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-tab-documents") }
    }

    /** "Editar", assim que nenhuma escrita do perfil estiver em voo. */
    private fun DesktopComposeUiTest.startEdit() {
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-edit") }
        click("guest-edit")
    }

    private fun DesktopComposeUiTest.save() {
        click("guest-save")
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-notice") || exists("guest-edit-message") }
        assertTrue(exists("guest-notice"), "o perfil não foi salvo")
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollToIfPossible().performClick()
        waitForIdle()
    }

    private fun DesktopComposeUiTest.type(
        tag: String,
        text: String,
    ) {
        onNodeWithTag(tag).performScrollToIfPossible().performTextReplacement(text)
        waitForIdle()
    }

    private fun SemanticsNodeInteraction.performScrollToIfPossible(): SemanticsNodeInteraction =
        runCatching { performScrollTo() }.getOrDefault(this)

    private fun DesktopComposeUiTest.exists(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.textOf(tag: String): String =
        onNodeWithTag(tag)
            .fetchSemanticsNode()
            .config
            .getOrElse(SemanticsProperties.Text) { emptyList() }
            .joinToString("") { it.text }

    /** Nenhum texto da tela tem algum de [texts]; a mensagem de falha não diz qual. */
    private fun DesktopComposeUiTest.assertNowhere(texts: List<String>) {
        val found =
            texts.any {
                onAllNodesWithText(it, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        assertFalse(found, "um dado sensível gravado apareceu na tela")
    }

    /** Nenhum texto da tela tem o número (só dígitos ou com a máscara de CPF). */
    private fun DesktopComposeUiTest.assertNoNumberOnScreen(cpf: String) {
        val formatted = "${cpf.substring(0, 3)}.${cpf.substring(3, 6)}.${cpf.substring(6, 9)}-${cpf.substring(9)}"
        val found =
            onAllNodesWithText(cpf, substring = true).fetchSemanticsNodes().isNotEmpty() ||
                onAllNodesWithText(formatted, substring = true).fetchSemanticsNodes().isNotEmpty()
        assertFalse(found, "o número completo apareceu na tela")
    }

    /** Grava a tela em `build/live/[name].png`, só sem o CPF nela; com o perfil aberto, a raiz que o contém. */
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

private fun <T> Option<T?>.valueOrNull(): T? = (this as? Option.Some)?.value
