package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.FakePspAction
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.app.stayDepositFollowUps
import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.RecordingTerminal
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefInstanceLock
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSaleOutcome
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.app.tef.TefStation
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.DayList
import com.zeny.desktop.core.facade.StayDepositMode
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.sdk.model.CheckInResponse
import com.zeny.desktop.sdk.model.StayDepositResponse
import com.zeny.desktop.sdk.model.WalkInResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.net.URI
import java.nio.file.Files
import java.time.Clock
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.prefs.Preferences
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val LIVE_TAG = "LiveStayDepositCheck"
private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1")
private const val SMART_POS_TERMINAL = "RECEPCAO_01"
private const val TEF_TERMINAL = "TEF-VERIF"
private const val CEILING_SECONDS = 150L
private const val PAUSE_MILLIS = 500L
private const val ORDER_PAUSE_MILLIS = 3_000L
private const val MIN_CENTS = 20_000
private const val CENTS_RANGE = 60_000
private const val CENTS_PER_UNIT = 100
private const val PAGE_LIMIT = 200
private const val NIGHTS = 1L
private const val CPF_BASE_DIGITS = 9
private const val CPF_MODULUS = 11
private const val CPF_FIRST_WEIGHT = 10
private const val CPF_SECOND_WEIGHT = 11
private const val DIGITS = 10
private const val MAX_SUFFIX = 100_000
private const val RECEIVE = "billing.payments.receive"
private const val NOT_ENABLED = "PAYMENT_TEF_NOT_ENABLED"

/**
 * Verificação ao vivo da caução integrada na estadia (M8 E12) contra o `zeny-front`, como a Recepcionista
 * (`ZENY_LIVE_VIEWER_*`), pelos estados reais do check-in e do walk-in, com a opção e o acompanhamento da tela:
 * (a) o check-in de uma chegada de hoje com caução Smart POS deixa a reserva `IN_HOUSE` e a caução `PENDING` na
 * conta; a ação `aprovar preautorizacao` do mock (seção 6 do `LEIA-ME` do `tools/server-env/`) a leva a `AUTHORIZED`,
 * que o acompanhamento lê; (b) o walk-in com caução TEF, aprovada no simulador, deixa a caução `AUTHORIZED` depois do
 * reporte `RECORDED`. Nada de cartão (bandeira, final, NSU, terminal) vai à saída.
 *
 * **Grava na demonstração:** o check-in de uma chegada CONFIRMED de hoje (com a UH alocada, se faltar) e uma caução
 * Smart POS; um walk-in com hóspede fictício e uma caução TEF; e, se não houver, um turno de caixa aberto (deixado
 * aberto). Só contra endereço local (a ação aprova pelo mock do notebook). Pulada sem `ZENY_LIVE_STAY_DEPOSIT=1`; com
 * ele, a falta de credencial **falha**. Comando, só num subshell: `(set -a; . <arquivo 600>; set +a;
 * ZENY_LIVE_STAY_DEPOSIT=1 timeout 1200 ./gradlew :app:test --tests '*LiveStayDepositCheck*' --rerun)`
 */
@OptIn(ExperimentalPathApi::class)
@Suppress("TooManyFunctions")
class LiveStayDepositCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_STAY_DEPOSIT") == "1", "sem ZENY_LIVE_STAY_DEPOSIT=1: pulada")
        assumeTrue(
            runCatching { URI(url.value).host }.getOrNull() in LOCAL_HOSTS,
            "ZENY_LIVE_URL não é local (localhost/127.0.0.1): pulada, a ação do operador é a do notebook",
        )
    }

    @Test
    @Suppress("LongMethod") // um roteiro só: preparação, fluxo e as afirmações
    fun checkInWithASmartPosDepositLeavesItPendingThenAuthorized() {
        val connection = login()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val source = connection.receptionSource()
            val authorizations = checkNotNull(connection.cardAuthorizationSource()) { "a conexão não tem cauções" }
            val permissions = runBlocking { connection.me() }.permissions
            assertTrue(RECEIVE in permissions, "a Recepcionista do seed não tem $RECEIVE")
            openShift(connection)
            val seed = arrivalReadyToCheckIn(source)
            val option = option(connection, permissions, tef = false, scope)
            awaitUntil("a opção Smart POS") { option.available && StayDepositMode.SMART_POS in option.modes }
            val amount = randomAmount()
            option.enabled = true
            option.mode = StayDepositMode.SMART_POS
            if (SMART_POS_TERMINAL in option.terminals) option.terminal = SMART_POS_TERMINAL
            option.amount = amount.display
            assertNotNull(option.input(), "a opção não montou a caução")

            var response: CheckInResponse? = null
            val state =
                CheckInState(
                    source,
                    scope,
                    seed,
                    permissions,
                    { action -> action.run(null).also { response = it.value } },
                    Clock.systemUTC()::instant,
                    option,
                    stayDepositFollowUps(authorizations, null, scope),
                ) {}
            try {
                state.start()
                awaitUntil("o check-in pronto para confirmar") { state.canConfirm }
                state.confirm()
                awaitUntil("o check-in") { state.done != null || state.error != null }
                assertNull(state.error, "o check-in falhou: ${state.error}")
                val deposit = requestedDeposit(response?.deposit)
                val folioId = deposit.folioId.toString()
                val requestId = checkNotNull((deposit.cardAuthorizationRequestId as? Option.Some)?.value).toString()
                val follow = assertNotNull(state.followUp, "o check-in não abriu o acompanhamento")
                assertEquals("IN_HOUSE", runBlocking { source.reservation(seed.reservationId) }.reservation.status)
                val pending = runBlocking { authorizations.get(folioId, requestId) }
                assertEquals("PENDING", pending.status, "a caução logo depois do check-in")
                assertEquals(Money.parse(amount.api), pending.amount)
                assertTrue(runBlocking { authorizations.page(folioId, null) }.items.any { it.id == requestId })
                println("$LIVE_TAG: (a) reserva IN_HOUSE e a caução de ${amount.api} PENDING na conta")

                val orderId = awaitListed("ORD", amount.api)
                FakePspAction.decide("aprovar", "preautorizacao", orderId)
                awaitUntil("a caução AUTHORIZED na conta") {
                    runBlocking { authorizations.get(folioId, requestId) }.status == "AUTHORIZED"
                }
                awaitUntil("o acompanhamento ler a caução") { follow.situationText == "Autorizada" }
                println("$LIVE_TAG: (a) depois de \"aprovar preautorizacao\" a caução fica AUTHORIZED e a tela a lê")
            } finally {
                state.close()
            }
        } finally {
            scope.cancel()
            close(connection)
        }
    }

    @Test
    @Suppress("LongMethod") // um roteiro só: preparação, fluxo e as afirmações
    fun walkInWithATefDepositEndsAuthorizedAfterTheRecordedReport() {
        val connection = login()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val dir = Files.createTempDirectory("zeny-live-stay-deposit")
        val prefs = Preferences.userRoot().node("com/zeny/desktop-live-${UUID.randomUUID()}")
        val lock = checkNotNull(TefInstanceLock.acquire(dir)) { "a trava da estação não abriu" }
        try {
            val source = connection.receptionSource()
            val authorizations = checkNotNull(connection.cardAuthorizationSource()) { "a conexão não tem cauções" }
            val permissions = runBlocking { connection.me() }.permissions
            assertTrue(RECEIVE in permissions, "a Recepcionista do seed não tem $RECEIVE")
            openShift(connection)
            val simulator = TefSimulator(MemoryTefSimulatorStore())
            val journal = MemoryTefJournal()
            val station = TefStation(prefs, { "true" }, lock).also { it.terminalId = TEF_TERMINAL }
            val flow = TefSaleFlow(RecordingTerminal(simulator, journal), journal, scope)
            val desk = TefDesk(station, simulator, flow, scope)
            val option = option(connection, permissions, tef = station.available, scope)
            awaitUntil("a opção TEF") { option.available && StayDepositMode.TEF in option.modes }
            val amount = randomAmount()
            option.enabled = true
            option.mode = StayDepositMode.TEF
            option.amount = amount.display

            var response: WalkInResponse? = null
            val state =
                WalkInState(
                    source,
                    scope,
                    permissions,
                    { action -> action.run(null).also { response = it.value } },
                    option,
                    stayDepositFollowUps(authorizations, desk, scope),
                ) { }
            try {
                prepareWalkIn(state)
                awaitUntil("o walk-in pronto para concluir") { state.canConfirm }
                state.confirm()
                awaitUntil("o walk-in") { state.done != null || state.error != null }
                if (state.error != null && state.error?.contains(NOT_ENABLED) == true) {
                    fail("H7: falta habilitar o TEF no hotel ($NOT_ENABLED)")
                }
                assertNull(state.error, "o walk-in falhou: ${state.error}")
                val deposit = requestedDeposit(response?.deposit)
                val folioId = deposit.folioId.toString()
                val requestId = checkNotNull((deposit.cardAuthorizationRequestId as? Option.Some)?.value).toString()
                val follow = assertNotNull(state.followUp, "o walk-in não abriu o acompanhamento")
                val run = assertNotNull(follow.tef, "o acompanhamento TEF não tem a operação")
                awaitUntil("o simulador receber a pré-autorização") { run.prompt != null }
                assertEquals(Money.parse(amount.api), assertNotNull(run.prompt).amount)
                run.approve()
                awaitUntil("o reporte da pré-autorização") { run.outcome != null }
                assertIs<TefSaleOutcome.Recorded>(run.outcome, "o desfecho da pré-autorização")
                val read = runBlocking { authorizations.get(folioId, requestId) }
                assertEquals("AUTHORIZED", read.status, "a caução TEF depois do reporte")
                assertEquals("TEF", read.mode)
                println("$LIVE_TAG: (b) walk-in com caução TEF de ${amount.api}: reporte RECORDED, caução AUTHORIZED")
            } finally {
                state.close()
            }
        } finally {
            scope.cancel()
            lock.close()
            prefs.removeNode()
            dir.deleteRecursively()
            close(connection)
        }
    }

    private fun requestedDeposit(option: Option<StayDepositResponse?>?): StayDepositResponse =
        assertNotNull((option as? Option.Some)?.value, "a resposta não trouxe a caução pedida")

    private fun option(
        connection: CoreConnection,
        permissions: Set<String>,
        tef: Boolean,
        scope: CoroutineScope,
    ) = StayDepositOptionState(permissions, connection.receiptRequestSource(), tef, scope) {}.also { it.load() }

    /** Uma chegada CONFIRMED de hoje com UH pronta (alocando uma sugerida, se faltar), como seed do check-in. */
    private fun arrivalReadyToCheckIn(source: ReceptionSource): CheckInSeed =
        runBlocking {
            val date = source.businessDay().date
            val ready =
                source
                    .roomStatuses()
                    .filter { it.readyForCheckIn }
                    .map { it.roomId.toString() }
                    .toSet()
            var cursor: String? = null
            do {
                val page = source.dayPage(DayList.ARRIVALS, date, cursor, PAGE_LIMIT)
                for (item in page.items) {
                    seedWithReadyRoom(source, item.id.toString(), ready)?.let { return@runBlocking it }
                }
                cursor = page.nextCursor
            } while (cursor != null)
            fail("NEED_SEED: sem chegada CONFIRMED de hoje com UH pronta; rode o demo-seed")
        }

    /** A chegada [id] com UH pronta (alocando uma sugerida, se faltar); `null` se não estiver CONFIRMED ou sem UH. */
    private suspend fun seedWithReadyRoom(
        source: ReceptionSource,
        id: String,
        ready: Set<String>,
    ): CheckInSeed? {
        val seed = source.reservation(id).toCheckInSeed()
        val room = seed.roomId
        return when {
            seed.status != "CONFIRMED" -> {
                null
            }

            room != null -> {
                seed.takeIf { room in ready }
            }

            else -> {
                source
                    .roomSuggestions(id)
                    .firstOrNull { !it.outOfService && it.roomId.toString() in ready }
                    ?.let {
                        source.assignRoom(id, it.roomId.toString(), null)
                        source.reservation(id).toCheckInSeed()
                    }
            }
        }
    }

    /** A estadia de uma noite, a primeira oferta com UH, a UH e um hóspede fictício, como a tela. */
    private fun prepareWalkIn(state: WalkInState) {
        state.start()
        awaitUntil("a data de hoje") { state.arrival != null }
        val arrival = checkNotNull(state.arrival)
        state.departureText = DateInput.format(BusinessDate(arrival.value.plusDays(NIGHTS)))
        state.adults = 1
        state.quote()
        awaitUntil("a cotação") {
            !state.quoting && (state.offers.isNotEmpty() || state.noOffers || state.error != null)
        }
        assertNull(state.error, "a cotação falhou: ${state.error}")
        var chosen: WalkInRoom? = null
        for (offer in state.offers) {
            state.chooseOffer(offer)
            awaitUntil("as UHs da oferta") { !state.loadingRooms }
            chosen = state.rooms.firstOrNull()
            if (chosen != null) break
        }
        state.chooseRoom(chosen ?: fail("NEED_SEED: nenhuma oferta com UH livre para o walk-in"))
        createGuest(state.picker)
        awaitUntil("o hóspede criado") {
            !state.picker.creating && (state.primary != null || state.picker.createError != null)
        }
        assertNull(state.picker.createError, "o cadastro falhou: ${state.picker.createError}")
    }

    private fun createGuest(picker: GuestPickerState) {
        fun set(
            field: String,
            value: String,
        ) = picker.form.fields
            .first { it.name == field }
            .onChange(value)
        set("fullName", "Hóspede Teste Verificação ${Random.nextInt(MAX_SUFFIX)}")
        set("documentType", "CPF")
        set("documentNumber", validCpf())
        set("nationality", "BR")
        set("birthDate", "15/06/1990")
        picker.create()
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

    /** O valor de 200,00 a 799,99, como o servidor o diz (`api`) e como o campo o recebe (`display`). */
    private class Amount(
        val api: String,
        val display: String,
    )

    private fun randomAmount(): Amount {
        val cents = MIN_CENTS + Random.nextInt(CENTS_RANGE)
        val whole = cents / CENTS_PER_UNIT
        val fraction = (cents % CENTS_PER_UNIT).toString().padStart(2, '0')
        return Amount("$whole.$fraction", "$whole,$fraction")
    }

    /** Relê [read] até ser verdadeiro, no teto de [CEILING_SECONDS] s; falha dizendo o que esperava. */
    private fun awaitUntil(
        what: String,
        read: () -> Boolean,
    ) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        while (!read()) {
            if (System.nanoTime() >= end) fail("$what: não aconteceu em ${CEILING_SECONDS}s")
            Thread.sleep(PAUSE_MILLIS)
        }
    }

    /** O id (com o prefixo [prefix]) da order pendente com este valor, assim que o servidor a enviar ao mock. */
    private fun awaitListed(
        prefix: String,
        amount: String,
    ): String {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var listed = ""
        while (System.nanoTime() < end) {
            listed = FakePspAction.run("listar").second
            val line =
                listed.lines().firstOrNull {
                    it.trim().startsWith(prefix) && Regex("""\bvalor ${Regex.escape(amount)}\b""").containsMatchIn(it)
                }
            if (line != null) return line.trim().substringBefore(' ')
            Thread.sleep(ORDER_PAUSE_MILLIS)
        }
        fail("o pedido $prefix de $amount não chegou ao mock em ${CEILING_SECONDS}s; a ação lista:\n$listed")
    }

    private fun openShift(connection: CoreConnection) {
        val cashier = checkNotNull(connection.cashierSource()) { "a conexão não tem caixa" }
        if (runBlocking { cashier.currentShift() } != null) return
        val point =
            runBlocking { cashier.cashPoints() }.firstOrNull { it.name == "Recepção" }
                ?: fail("NEED_SEED: sem o ponto de caixa \"Recepção\" ativo; rode o demo-seed")
        val shift = runBlocking { cashier.openShift(point.id.toString(), Money.parse("0.00"), Intent()) }
        println("$LIVE_TAG: turno ${shift.number} aberto com fundo zero")
    }

    private fun login(): CoreConnection {
        val connection = CoreConnection(ZenyCore(url, MemorySettings()))
        val refused =
            runCatching {
                runBlocking { connection.login(env("ZENY_LIVE_VIEWER_LOGIN"), env("ZENY_LIVE_VIEWER_PASSWORD")) }
            }.exceptionOrNull()
        if (connection.state.value is SessionState.Active) return connection
        connection.close()
        fail("o login da Recepcionista foi recusado (${refused?.javaClass?.simpleName}: ${refused?.message})")
    }

    private fun close(connection: CoreConnection) {
        runCatching { runBlocking { connection.logout() } }
        connection.close()
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
