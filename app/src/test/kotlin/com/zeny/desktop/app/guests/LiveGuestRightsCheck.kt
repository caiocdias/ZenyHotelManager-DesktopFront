package com.zeny.desktop.app.guests

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.zeny.desktop.app.ApprovalHost
import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.DayList
import com.zeny.desktop.core.facade.NewGuest
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.pdf.SaveLocationChooser
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.listDirectoryEntries
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val WIDTH = 1400
private const val HEIGHT = 900
private const val LOAD_TIMEOUT_MILLIS = 60_000L
private const val REHEARSAL = "ENSAIO E03"
private const val APPROVAL_REASON = "Verificação ao vivo dos direitos do titular"
private const val CONFIRMATION_WORD = "ANONIMIZAR"
private const val ACTIVE_STAY_MESSAGE = "O hóspede tem uma estadia em andamento."
private const val IN_HOUSE_PAGE = 20
private const val CPF_BASE_DIGITS = 9
private const val CPF_FIRST_WEIGHT = 10
private const val CPF_SECOND_WEIGHT = 11
private const val CPF_MODULUS = 11
private const val DIGITS = 10

/**
 * Verificação dos direitos do titular da E03 contra um servidor real (o ambiente `zeny-front`), pelo `CoreConnection`
 * real, pelo perfil real e pelo `ApprovalCoordinator` real, com a sessão da Recepção (`ZENY_LIVE_VIEWER_*`, sem
 * `guests.data.*`: o servidor pede a aprovação) e o Gerente como aprovador (`ZENY_LIVE_APPROVER_LOGIN` e
 * `ZENY_LIVE_APPROVER_PIN`). Três casos:
 * 1. exporta um hóspede do seed (o titular de uma hospedada) para um diretório temporário e confere que o arquivo
 *    existe, é um objeto JSON com `guestId` e `sections` e que nenhum outro arquivo apareceu ali; apaga o arquivo;
 * 2. anonimizar o titular de uma hospedada mostra a mensagem do catálogo e o perfil continua `ACTIVE`;
 * 3. num hóspede criado para isso ("ENSAIO E03" e um sufixo), a Recepção anonimiza pela tela: falha se o servidor não
 *    pedir a aprovação; com o Gerente aprovando, o perfil relido está `ANONYMIZED` e sem o nome; imprime
 *    `ANONIMIZADO <id>` para a conferência da trilha (`guests.guest.anonymize`).
 *
 * **Escreve**: o caso 3 anonimiza (sem volta) o hóspede fictício que criou, e os casos 1 e 2 deixam acessos e
 * tentativas na trilha do hóspede do seed. O caso 2 é seguro só se o servidor recusar a estadia ativa: se concluir, o
 * hóspede do seed fica anonimizado e a verificação falha.
 *
 * Opt-in próprio: pulada sem `ZENY_LIVE_GUESTS=1`. Com ele, exige `ZENY_LIVE_URL`, `ZENY_LIVE_VIEWER_LOGIN`,
 * `ZENY_LIVE_VIEWER_PASSWORD`, `ZENY_LIVE_APPROVER_LOGIN` e `ZENY_LIVE_APPROVER_PIN` (só do ambiente, nunca impressas).
 * Nada do hóspede vai para a saída além dos ids. Comando, só num subshell:
 * `(set -a; . <arquivo>; set +a; ZENY_LIVE_GUESTS=1 ./gradlew :app:test --tests '*LiveGuestRightsCheck' --rerun)`
 */
@OptIn(ExperimentalTestApi::class, ExperimentalPathApi::class)
class LiveGuestRightsCheck {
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

    private class Screen {
        lateinit var approvals: ApprovalCoordinator
    }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_GUESTS") == "1", "sem ZENY_LIVE_GUESTS=1: verificação real pulada")
    }

    @Test
    fun exportWritesOnlyTheChosenFileWithTheServerPackage() =
        withReceptionist { actor ->
            val guestId = inHouseHolder(actor)
            println("LiveGuestRightsCheck: exportação do hóspede do seed $guestId")
            val folder = createTempDirectory("e03-exportacao")
            try {
                val target = folder.resolve("dados-do-titular.json")
                withScreen(actor, guestId, files(target)) { screen ->
                    click("guest-tab-rights")
                    click("guest-export")
                    click("guest-export-continue")
                    approveWhenAsked(screen, "guest-rights-notice", "guest-rights-error")
                    assertTrue(exists("guest-rights-notice"), "a exportação pela tela não concluiu")
                }
                assertTrue(Files.exists(target), "o arquivo exportado não existe")
                val root = Json.parseToJsonElement(Files.readString(target)).jsonObject
                assertTrue("guestId" in root && "sections" in root, "o pacote não traz guestId e sections")
                assertEquals(guestId, root.guestId(), "o pacote é de outro hóspede")
                assertEquals(listOf(target), folder.listDirectoryEntries(), "apareceu outro arquivo no destino")
                Files.delete(target)
                assertTrue(folder.listDirectoryEntries().isEmpty())
                println("LiveGuestRightsCheck: pacote de $guestId gravado só no destino escolhido e apagado")
            } finally {
                folder.deleteRecursively()
            }
        }

    @Test
    fun anonymizeWithAnActiveStayShowsTheCatalogMessageAndKeepsTheProfile() =
        withReceptionist { actor ->
            val guestId = inHouseHolder(actor)
            println("LiveGuestRightsCheck: anonimização recusada, hóspede do seed $guestId")
            withScreen(actor, guestId, files = null) { screen ->
                click("guest-tab-rights")
                confirmAnonymization(screen, expectApproval = true)
                assertTrue(
                    exists("guest-rights-notice").not() && exists("guest-rights-error"),
                    "o servidor não recusou a anonimização com estadia ativa",
                )
                onNodeWithTag("guest-rights-error").assertTextContains(ACTIVE_STAY_MESSAGE)
            }
            val after = runBlocking { actor.core.guests.profile(guestId) }.guest
            assertEquals(GuestResponse.Status.ACTIVE, after.status, "o perfil deixou de ser ACTIVE")
            println("LiveGuestRightsCheck: $guestId continua ACTIVE")
        }

    @Test
    fun receptionistAnonymizesAFreshGuestOnlyWithTheManagerApproval() =
        withReceptionist { actor ->
            val name = "$REHEARSAL ${UUID.randomUUID().toString().take(8)}"
            val guestId =
                runBlocking {
                    actor.core.guests
                        .create(NewGuest(name, "CPF", randomCpf(), null, "BR", BIRTH))
                        .id
                        .toString()
                }
            println("LiveGuestRightsCheck: hóspede do ensaio $guestId")
            withScreen(actor, guestId, files = null) { screen ->
                click("guest-tab-rights")
                val asked = confirmAnonymization(screen, expectApproval = true)
                assertTrue(asked, "o servidor não pediu a aprovação (APPROVAL_REQUIRED não visto)")
                assertTrue(exists("guest-rights-notice"), "a anonimização pela tela não concluiu")
            }
            val after = runBlocking { actor.core.guests.profile(guestId) }.guest
            assertEquals(GuestResponse.Status.ANONYMIZED, after.status, "o perfil lido não está ANONYMIZED")
            assertTrue(!after.fullName.contains(name), "o perfil lido ainda traz o nome")
            println("ANONIMIZADO $guestId")
        }

    private fun JsonObject.guestId(): String? = (get("guestId") as? JsonPrimitive)?.content

    /** O titular da primeira hospedada do dia: um hóspede do seed com estadia em andamento. */
    private fun inHouseHolder(actor: Actor): String {
        val reception = assertNotNull(actor.connection.receptionSource(), "a conexão não tem recepção")
        return runBlocking {
            val today = reception.businessDay().date
            reception
                .dayPage(DayList.IN_HOUSE, today, null, IN_HOUSE_PAGE)
                .items
                .firstOrNull()
                ?.holderGuestId
                ?.toString()
        } ?: fail("NEED_SEED: sem hospedada no seed; rode o demo-seed")
    }

    @Suppress("InjectDispatcher") // a verificação ao vivo monta as peças de arquivo à mão, sem injeção
    private fun files(target: Path) =
        GuestFileTools(
            open = { null },
            save = { null },
            io = Dispatchers.IO,
            ui = Dispatchers.Unconfined,
            saveExport = SaveLocationChooser { target },
        )

    /** Os dois passos e a palavra; devolve se a aprovação foi pedida (e dada pelo Gerente). */
    private fun DesktopComposeUiTest.confirmAnonymization(
        screen: Screen,
        expectApproval: Boolean,
    ): Boolean {
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-anonymize") }
        click("guest-anonymize")
        click("guest-anonymize-continue")
        onNodeWithTag("guest-anonymize-word").performTextInput(CONFIRMATION_WORD)
        waitForIdle()
        click("guest-anonymize-confirm")
        val asked = approveWhenAsked(screen, "guest-rights-notice", "guest-rights-error")
        assertEquals(expectApproval, asked, "o pedido de aprovação (esperado: $expectApproval)")
        return asked
    }

    /** Espera a aprovação ser pedida (e a dá pelo Gerente) ou o fim da ação; devolve se foi pedida. */
    private fun DesktopComposeUiTest.approveWhenAsked(
        screen: Screen,
        vararg done: String,
    ): Boolean {
        val approvals = screen.approvals
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) {
            approvals.pending != null || done.any { exists(it) }
        }
        val asked = approvals.pending != null
        if (asked) {
            val login = env("ZENY_LIVE_APPROVER_LOGIN")
            val pin = env("ZENY_LIVE_APPROVER_PIN")
            runOnUiThread {
                approvals.login = login
                approvals.pin = pin
                approvals.reason = APPROVAL_REASON
                approvals.confirm()
            }
        }
        waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { done.any { exists(it) } }
        return asked
    }

    private fun withScreen(
        actor: Actor,
        guestId: String,
        files: GuestFileTools?,
        block: DesktopComposeUiTest.(Screen) -> Unit,
    ) {
        val screen = Screen()
        runDesktopComposeUiTest(WIDTH, HEIGHT) {
            setContent {
                val scope = rememberCoroutineScope()
                screen.approvals = remember { ApprovalCoordinator(actor.connection::grant, emptyFlow(), scope) }
                val approvals =
                    remember(screen.approvals) {
                        GuestApprovals(
                            export = { screen.approvals.run(it) },
                            anonymize = { screen.approvals.run(it) },
                        )
                    }
                ZenyTheme {
                    GuestProfileDialog(
                        actor.source,
                        guestId,
                        actor.permissions,
                        files = files,
                        approvals = approvals,
                    ) {}
                    ApprovalHost(screen.approvals)
                }
            }
            try {
                waitForIdle()
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("guest-tab-rights") }
                block(screen)
            } finally {
                screen.approvals.close()
            }
        }
    }

    private fun withReceptionist(block: (Actor) -> Unit) {
        val actor = login("ZENY_LIVE_VIEWER_LOGIN", "ZENY_LIVE_VIEWER_PASSWORD")
        env(
            "ZENY_LIVE_APPROVER_PIN",
        ).let { require(it.all(Char::isDigit)) { "ZENY_LIVE_APPROVER_PIN deve ser numérico" } }
        try {
            block(actor)
        } finally {
            runCatching { runBlocking { actor.connection.logout() } }
            actor.connection.close()
        }
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollToIfPossible().performClick()
        waitForIdle()
    }

    private fun SemanticsNodeInteraction.performScrollToIfPossible(): SemanticsNodeInteraction =
        runCatching { performScrollTo() }.getOrDefault(this)

    private fun DesktopComposeUiTest.exists(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun login(
        loginVariable: String,
        passwordVariable: String,
    ): Actor {
        val url = ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida")
        val core = ZenyCore(url, MemorySettings())
        val connection = CoreConnection(core)
        val actor =
            runCatching {
                runBlocking {
                    connection.login(env(loginVariable), env(passwordVariable))
                    Actor(core, connection, connection.me().permissions)
                }
            }.getOrNull()
        if (actor == null) {
            connection.close()
            fail("o login de $loginVariable foi recusado")
        }
        return actor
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
