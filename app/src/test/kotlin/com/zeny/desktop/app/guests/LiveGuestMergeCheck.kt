package com.zeny.desktop.app.guests

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.BookingInput
import com.zeny.desktop.core.facade.GuestPreferencesInput
import com.zeny.desktop.core.facade.GuestProfileEdit
import com.zeny.desktop.core.facade.NewGuest
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.DuplicateCandidateResponse
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.util.UUID
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

private const val WIDTH = 1400
private const val HEIGHT = 900
private const val LOAD_TIMEOUT_MILLIS = 60_000L
private const val MAX_PAGES = 50
private const val HANDOVER_TIMEOUT_MILLIS = 30_000L
private const val HANDOVER_INTERVAL_MILLIS = 500L
private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val MERGE = "guests.profiles.merge"

// O par do demo-seed (`DemoCatalog.duplicatePair`): o sobrevivente pelo CPF fictício fixo, o absorvido pelo passaporte.
private const val SEED_SURVIVOR_CPF_BASE = "202600201"
private const val SEED_PASSPORT = "ZD2026001"
private const val PASSPORT_COUNTRY = "PT"
private const val SURVIVOR_NAME = "Hóspede Verificação E02"
private const val ABSORBED_NAME = "Hospede Verificacao E02"
private const val REHEARSAL = "ENSAIO E02"
private const val FIRST_ARRIVAL_DAYS = 40L
private const val LAST_ARRIVAL_DAYS = 57L
private const val PASSPORT_DIGITS = 8
private const val CPF_BASE_DIGITS = 9
private const val CPF_FIRST_WEIGHT = 10
private const val CPF_SECOND_WEIGHT = 11
private const val CPF_MODULUS = 11
private const val DIGITS = 10
private const val LOADING = "Carregando…"

/**
 * Verificação da mesclagem da E02 contra um servidor real (o ambiente `zeny-front`), pelo `CoreConnection` real, pelas
 * fachadas do `core` e pelo diálogo "Duplicados" real. Duas conferências:
 * - **o par do seed**: acha o sobrevivente do `demo-seed` pelo CPF fictício fixo e o absorvido pelo passaporte e
 *   confere, sem mesclar, que os candidatos do sobrevivente (`guestId`) trazem o absorvido com o motivo `EMAIL`; rode o
 *   `demo-seed` antes, e não mescle esse par na demo;
 * - **a mesclagem**: cria um par próprio com a mesma receita (CPF sorteado e passaporte sorteado, com um e-mail único
 *   da rodada) e uma reserva futura no que será absorvido, acha o par em "Duplicados" (paginando), mescla pela tela,
 *   confere o absorvido `MERGED` com `mergedInto` = sobrevivente e relê a reserva até o titular ser o sobrevivente, com
 *   prazo de 30 s (a passagem é assíncrona, pelo outbox).
 *
 * **Escreve e não desfaz**: cada rodada deixa no servidor dois hóspedes fictícios ("Hóspede Verificação E02"), um deles
 * `MERGED` — a mesclagem é irreversível — e uma reserva futura com o pedido especial "ENSAIO E02".
 *
 * Opt-in próprio: pulada sem `ZENY_LIVE_GUESTS=1`. Com ele, exige `ZENY_LIVE_URL`, `ZENY_LIVE_VIEWER_LOGIN` e
 * `ZENY_LIVE_VIEWER_PASSWORD`; se esse usuário não tiver `guests.profiles.merge` e `guests.profiles.manage`, a
 * mesclagem vai com `ZENY_LIVE_ADMIN_LOGIN` e `ZENY_LIVE_ADMIN_PASSWORD` (ou `ZENY_LIVE_ADMIN_NEW_PASSWORD`). Nada do
 * hóspede vai para a saída além dos ids: as conferências de dado são booleanas. Comando, só num subshell:
 * `(set -a; . <arquivo>; set +a; ZENY_LIVE_GUESTS=1 ./gradlew :app:test --tests '*LiveGuestMergeCheck' --rerun)`
 */
@OptIn(ExperimentalTestApi::class)
class LiveGuestMergeCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    /** Um usuário logado: o `core`, a fonte de hóspedes da conexão real e as permissões efetivas do `me`. */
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
    fun seedPairIsAmongTheCandidatesOfItsSurvivor() {
        val opened = mutableListOf<Actor>()
        try {
            val viewer = login("ZENY_LIVE_VIEWER_LOGIN", listOf("ZENY_LIVE_VIEWER_PASSWORD")).also { opened += it }
            assertTrue(READ in viewer.permissions, "o usuário de leitura não tem $READ")
            val guests = viewer.core.guests
            val survivors = runBlocking { guests.searchByDocument("CPF", cpfOf(SEED_SURVIVOR_CPF_BASE), null) }
            val survivor = survivors.singleOrNull()?.id?.toString() ?: fail(NEED_SEED)
            // Mesclado, o absorvido some das buscas e o passaporte passa ao sobrevivente.
            val absorbed =
                runBlocking { guests.searchByDocument("PASSPORT", SEED_PASSPORT, PASSPORT_COUNTRY) }
                    .singleOrNull()
                    ?.id
                    ?.toString()
                    ?.takeIf { it != survivor } ?: fail(PAIR_GONE)
            val candidate =
                candidateOf(viewer, survivor, absorbed)
                    ?: fail("o absorvido $absorbed não está entre os candidatos do sobrevivente $survivor")
            assertTrue(
                DuplicateCandidateResponse.ReasonsItem.EMAIL in candidate.reasons,
                "o par do seed não veio com o motivo EMAIL",
            )
            println("LiveGuestMergeCheck: par do seed $survivor (fica) e $absorbed (absorvido) nos candidatos, EMAIL")
        } finally {
            closeAll(opened)
        }
    }

    @Test
    @Suppress("LongMethod") // um roteiro só: criar o par e a reserva, mesclar pela tela, conferir o perfil e a reserva
    fun mergeThroughTheScreenHandsTheReservationToTheSurvivor() {
        val opened = mutableListOf<Actor>()
        try {
            val viewer = login("ZENY_LIVE_VIEWER_LOGIN", listOf("ZENY_LIVE_VIEWER_PASSWORD")).also { opened += it }
            val merger =
                if (MERGE in viewer.permissions && MANAGE in viewer.permissions) {
                    viewer
                } else {
                    login("ZENY_LIVE_ADMIN_LOGIN", listOf("ZENY_LIVE_ADMIN_PASSWORD", "ZENY_LIVE_ADMIN_NEW_PASSWORD"))
                        .also { opened += it }
                }
            listOf(READ, MANAGE, MERGE).forEach {
                assertTrue(it in merger.permissions, "nenhum usuário da verificação tem $it")
            }

            val email = "verificacao.e02.${UUID.randomUUID().toString().take(8)}@demo.zeny.invalid"
            val survivor =
                createWithEmail(merger, NewGuest(SURVIVOR_NAME, "CPF", randomCpf(), null, "BR", BIRTH), email)
            val passport = "VE" + List(PASSPORT_DIGITS) { Random.nextInt(DIGITS) }.joinToString("")
            val absorbed =
                createWithEmail(
                    merger,
                    NewGuest(ABSORBED_NAME, "PASSPORT", passport, PASSPORT_COUNTRY, PASSPORT_COUNTRY, BIRTH),
                    email,
                )
            val reservationId = reserveFor(merger, absorbed)
            println("LiveGuestMergeCheck: par $survivor (fica) e $absorbed (absorvido); reserva $reservationId")

            runDesktopComposeUiTest(WIDTH, HEIGHT) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val search = remember { GuestSearchState(merger.source, merger.permissions, scope) }
                    ZenyTheme { GuestsScreen(search, merger.source, merger.permissions) }
                }
                waitForIdle()
                click("guest-duplicates-open")
                val key = findPair(survivor, absorbed)
                click("duplicate-compare-$key")
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("duplicate-swap") }
                // A coluna do sobrevivente da rodada é a da sua posição no par; o diálogo começa com o primeiro.
                val survivorTag =
                    if (key.startsWith(survivor)) "duplicate-survivor-first" else "duplicate-survivor-second"
                if (!exists(survivorTag)) click("duplicate-swap")
                assertTrue(exists(survivorTag), "o perfil que fica não é o sobrevivente da rodada")
                click("duplicate-merge")
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) { exists("duplicate-merge-confirm") }
                click("duplicate-merge-confirm")
                waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) {
                    exists("duplicates-notice") || exists("duplicates-message")
                }
                assertTrue(
                    onAllNodesWithText(GuestText.MERGED_OK).fetchSemanticsNodes().isNotEmpty(),
                    "a mesclagem pela tela não concluiu",
                )
                click("guest-duplicates-close")
            }

            val merged = runBlocking { merger.core.guests.profile(absorbed) }.guest
            assertEquals(GuestResponse.Status.MERGED, merged.status, "o absorvido não ficou MERGED")
            assertEquals(survivor, (merged.mergedInto as? Option.Some)?.value?.toString(), "o mergedInto do absorvido")
            println("LiveGuestMergeCheck: $absorbed MERGED com mergedInto $survivor")

            val holder = awaitHolder(merger, reservationId, survivor)
            println("LiveGuestMergeCheck: reserva $reservationId passou a $holder")
        } finally {
            closeAll(opened)
        }
    }

    /** Os candidatos do sobrevivente (filtro `guestId`), todas as páginas, até o par com o absorvido. */
    private fun candidateOf(
        actor: Actor,
        survivor: String,
        absorbed: String,
    ): DuplicateCandidateResponse? {
        val ids = setOf(survivor, absorbed)
        var cursor: String? = null
        var pages = 0
        var found: DuplicateCandidateResponse? = null
        do {
            val page = runBlocking { actor.core.guestCuration.duplicateCandidates(cursor, guestId = survivor) }
            found = page.items.firstOrNull { setOf(it.first.id.toString(), it.second.id.toString()) == ids }
            cursor = page.nextCursor
            pages++
        } while (found == null && cursor != null && pages < MAX_PAGES)
        return found
    }

    /** Cria pelo cadastro mínimo e grava o e-mail pela edição do perfil (o cadastro mínimo não leva e-mail). */
    private fun createWithEmail(
        actor: Actor,
        guest: NewGuest,
        email: String,
    ): String =
        runBlocking {
            val id =
                actor.core.guests
                    .create(guest)
                    .id
                    .toString()
            val current = actor.core.guests.profile(id)
            val edit =
                GuestProfileEdit(
                    fullName = guest.fullName,
                    socialName = null,
                    email = email,
                    phone = null,
                    birthDate = guest.birthDate,
                    nationality = guest.nationality,
                    residenceCountry = null,
                    gender = null,
                    genderDescription = null,
                    notes = null,
                    vip = false,
                    address = null,
                    preferences = GuestPreferencesInput(null, null, null),
                    dietaryRestrictions = null,
                    companyId = null,
                )
            actor.core.guests.update(current, edit)
            id
        }

    /** Uma diária futura, na oferta com mais unidades livres, em nome do [holder]; devolve o id da reserva. */
    private fun reserveFor(
        actor: Actor,
        holder: String,
    ): String =
        runBlocking {
            val today = actor.core.hotel.businessDate()
            val arrival = BusinessDate(today.value.plusDays(Random.nextLong(FIRST_ARRIVAL_DAYS, LAST_ARRIVAL_DAYS + 1)))
            val departure = BusinessDate(arrival.value.plusDays(1))
            val quote = actor.core.reservations.quoteStay(arrival, departure, 1, emptyList())
            val offer =
                quote.offers.filter { it.availableUnits > 0 }.maxByOrNull { it.availableUnits }
                    ?: fail("NEED_SEED: sem oferta em ${arrival.toApi()}; recrie a demo")
            val input =
                BookingInput(
                    holderGuestId = holder,
                    origin = "FRONT_DESK",
                    arrival = arrival,
                    departure = departure,
                    adults = 1,
                    childAges = emptyList(),
                    roomTypeId = offer.roomTypeId.toString(),
                    ratePlanId = offer.ratePlanId.toString(),
                    segment = "LEISURE",
                    specialRequests = REHEARSAL,
                    nightlyRates = emptyList(),
                )
            actor.core.bookings
                .createBooking(input, Intent())
                .run(null)
                .value.reservations
                .single()
                .id
                .toString()
        }

    /**
     * Relê a reserva até o titular ser o [survivor], com prazo: a passagem das reservas é assíncrona (o evento
     * `GuestsMerged` sai pelo outbox). Devolve o titular lido; no fim do prazo, falha com o último titular visto.
     */
    private fun awaitHolder(
        actor: Actor,
        reservationId: String,
        survivor: String,
    ): String {
        val deadline = System.nanoTime() + HANDOVER_TIMEOUT_MILLIS * NANOS_PER_MILLI
        while (true) {
            val holder = runBlocking { actor.core.reservations.reservation(reservationId) }.holderGuestId.toString()
            if (holder == survivor) return holder
            if (System.nanoTime() > deadline) {
                fail(
                    "a reserva $reservationId não passou ao sobrevivente $survivor em $HANDOVER_TIMEOUT_MILLIS ms " +
                        "(o titular ainda é $holder)",
                )
            }
            Thread.sleep(HANDOVER_INTERVAL_MILLIS)
        }
    }

    /** Pagina "Duplicados" ("Carregar mais") até a linha do par; devolve a chave da linha (`<primeiro>-<segundo>`). */
    private fun DesktopComposeUiTest.findPair(
        survivor: String,
        absorbed: String,
    ): String {
        val keys = listOf("$survivor-$absorbed", "$absorbed-$survivor")

        fun found() = keys.firstOrNull { key -> exists("duplicate-compare-$key") }
        repeat(MAX_PAGES) {
            waitUntil(timeoutMillis = LOAD_TIMEOUT_MILLIS) {
                found() != null || moreEnabled() || (!exists("duplicates-more") && listSettled())
            }
            found()?.let { key -> return key }
            if (!moreEnabled()) fail("o par da rodada não está em Duplicados")
            click("duplicates-more")
        }
        fail("o par da rodada não apareceu em $MAX_PAGES páginas de Duplicados")
    }

    private fun DesktopComposeUiTest.moreEnabled() =
        onAllNodes(hasTestTag("duplicates-more") and isEnabled()).fetchSemanticsNodes().isNotEmpty()

    /** A primeira página chegou: há linhas, ou o aviso de lista vazia, e nada carregando. */
    private fun DesktopComposeUiTest.listSettled(): Boolean {
        val rows =
            SemanticsMatcher("linha de par") {
                it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("duplicate-pair-") == true
            }
        val loading = onAllNodesWithText(LOADING).fetchSemanticsNodes().isNotEmpty()
        val empty = onAllNodesWithText(GuestText.NO_DUPLICATES).fetchSemanticsNodes().isNotEmpty()
        return !loading && (onAllNodes(rows).fetchSemanticsNodes().isNotEmpty() || empty)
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
        const val NANOS_PER_MILLI = 1_000_000L
        const val NEED_SEED = "NEED_SEED: o par de duplicados do demo-seed não foi achado; rode o demo-seed"
        const val PAIR_GONE = "NEED_SEED: o par do seed já foi mesclado ou não foi semeado; recrie a demo"
        val BIRTH: BusinessDate = BusinessDate.parse("1975-06-15")
    }
}
