package com.zeny.desktop.app.reservations

import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.zeny.desktop.app.reception.ArrivalTimeText
import com.zeny.desktop.app.reception.ReservationDetailState
import com.zeny.desktop.app.reception.ReservationDetailView
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.BookingInput
import com.zeny.desktop.core.facade.ReservationChangeInput
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.ReservationResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val WIDTH = 800
private const val HEIGHT = 600
private const val LOAD_TIMEOUT_MILLIS = 60_000L

// Dentro da temporada alta do seed (dias 30 a 59 a partir da data operacional), fora das datas da LiveBookingFlowCheck.
private const val FIRST_ARRIVAL_DAYS = 45L
private const val LAST_ARRIVAL_DAYS = 58L
private const val ADULTS = 1
private const val STD = "STD"
private const val BALCAO = "BALCAO"
private const val CONFIRMED = "CONFIRMED"
private const val FRONT_DESK = "FRONT_DESK"
private const val LEISURE = "LEISURE"
private const val REHEARSAL = "ENSAIO E05"
private const val REHEARSAL_CHANGED = "ENSAIO E05 hora prevista"
private const val EXPECTED_ARRIVAL = "14:30:00"
private const val AVAILABILITY_READ = "reservations.availability.read"
private const val G1_CPF_BASE = "202600101"
private const val CPF_FIRST_WEIGHT = 10
private const val CPF_MODULUS = 11
private const val NO_OFFER = "NEED_SEED: sem unidade do STD/BALCAO em nenhum dia da janela do ensaio; recrie a demo"
private const val NO_G1 = "NEED_SEED: o hóspede G1 do seed não foi achado pelo CPF fictício; rode o demo-seed"

/**
 * Verificação da hora prevista de chegada da M0 E05 (ADR 0016) contra um servidor real (o ambiente `zeny-front`), com a
 * Recepcionista, pelas fachadas do `core` e pelo `ReservationChangeState` real, ligado à mesma fonte que o
 * `ServerConnection` monta (`CoreConnection.reservationChangeSource()`):
 * 1. cria a própria reserva (STD/BALCAO, uma diária futura, titular G1) por `core.bookings.createBooking`, para não
 *    consumir dado do seed;
 * 2. grava a hora prevista "14:30:00" por `core.bookings.changeReservation`, com `expectedArrivalTime` explícito no
 *    input (só aqui: a tela não edita a hora);
 * 3. abre a alteração pelo `ReservationChangeState` e muda só os pedidos especiais (sem datas, tarifa nem total);
 * 4. relê a reserva: a hora continua "14:30:00", os pedidos especiais são os novos e as datas, o tipo, o plano e o
 *    total não mudaram.
 *
 * **Escreve na demo e não desfaz:** cada execução deixa uma reserva futura do G1 com os pedidos especiais começando por
 * "ENSAIO E05", que a limpeza da `LiveReservationLifecycleCheck` ("ENSAIO E0") cancela.
 *
 * Pulada sem o opt-in `ZENY_LIVE_BOOKING=1`; com ele, exige `ZENY_LIVE_URL`, `ZENY_LIVE_VIEWER_LOGIN` e
 * `ZENY_LIVE_VIEWER_PASSWORD` (só do ambiente, nunca impressas). Comando, só num subshell:
 * `(set -a; . <arquivo>; set +a; ZENY_LIVE_BOOKING=1 ./gradlew :app:test --tests '*LiveExpectedArrivalCheck*' --rerun
 * --max-workers=2)`
 */
@OptIn(ExperimentalTestApi::class)
class LiveExpectedArrivalCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_BOOKING") == "1", "sem ZENY_LIVE_BOOKING=1: verificação real pulada")
    }

    @Test
    fun changeKeepsTheExpectedArrivalTimeItDoesNotEdit() =
        withViewer { core, connection ->
            val id = createRehearsal(core)
            val timed = recordExpectedArrival(core, id)
            val permissions = runBlocking { connection.me().permissions }
            runDesktopComposeUiTest(WIDTH, HEIGHT) {
                lateinit var scope: CoroutineScope
                setContent { scope = rememberCoroutineScope() }
                waitForIdle()
                changeReservation(connection, scope, id, AVAILABILITY_READ in permissions) { change ->
                    assertTrue(change.specialRequests == REHEARSAL, "a leitura sem os pedidos especiais da criação")
                    change.specialRequests = REHEARSAL_CHANGED
                    assertTrue(change.specialRequests == REHEARSAL_CHANGED, "a troca dos pedidos foi ignorada")
                }
            }
            val after = runBlocking { core.reservations.reservation(id) }.reservation
            assertEquals(
                Option.Some(EXPECTED_ARRIVAL),
                after.expectedArrivalTime,
                "a hora prevista da ${after.code} mudou com a alteração que não a edita",
            )
            assertEquals(Option.Some(REHEARSAL_CHANGED), after.specialRequests, "os pedidos especiais relidos")
            assertSameStay(timed, after)
            println(
                "LiveExpectedArrivalCheck: reserva ${after.code}: hora prevista $EXPECTED_ARRIVAL gravada, mantida " +
                    "na alteração dos pedidos especiais pelo ReservationChangeState; total ${after.total} igual",
            )
        }

    /**
     * M6 E14, pelos estados reais: cria a reserva com a hora `14:30` na criação, lê `14:30` no detalhe, altera os
     * pedidos especiais mantendo a hora, retira a hora e lê "Não informada", e confere a linha do histórico.
     */
    @Test
    fun arrivalTimeIsCreatedShownKeptRetiredAndInTheHistory() =
        withViewer { core, connection ->
            val id = createRehearsal(core, "14:30")
            val created = runBlocking { core.reservations.reservation(id) }.reservation
            assertEquals("14:30", ArrivalTimeText.display((created.expectedArrivalTime as? Option.Some)?.value))
            val canQuote = AVAILABILITY_READ in runBlocking { connection.me().permissions }
            runDesktopComposeUiTest(WIDTH, HEIGHT) {
                lateinit var scope: CoroutineScope
                setContent { scope = rememberCoroutineScope() }
                waitForIdle()
                assertEquals("14:30", readDetail(connection, scope, id).arrivalTime, "o detalhe com a hora")
                changeReservation(connection, scope, id, canQuote) { change ->
                    assertEquals("14:30", change.arrivalTime, "a alteração abre com a hora lida")
                    change.specialRequests = REHEARSAL_CHANGED
                }
                assertEquals("14:30", readDetail(connection, scope, id).arrivalTime, "a hora mantida na alteração")
                changeReservation(connection, scope, id, canQuote) { it.retireArrivalTime() }
                val view = readDetail(connection, scope, id)
                assertEquals(ArrivalTimeText.NOT_INFORMED, view.arrivalTime, "o detalhe sem a hora")
                val lines = view.history.map { it.detail }
                assertTrue(
                    lines.any { it.contains("Hora prevista de chegada: 14:30 → —") },
                    "sem a linha da retirada no histórico: $lines",
                )
                assertTrue(lines.none { it.contains("expectedArrivalTime") }, "o campo cru apareceu no histórico")
            }
            val after = runBlocking { core.reservations.reservation(id) }.reservation
            assertNull((after.expectedArrivalTime as? Option.Some)?.value, "a hora retirada ainda volta na leitura")
            println("LiveExpectedArrivalCheck: reserva ${after.code}: hora 14:30 criada, lida, mantida e retirada")
        }

    private fun ComposeUiTest.readDetail(
        connection: CoreConnection,
        scope: CoroutineScope,
        id: String,
    ): ReservationDetailView {
        val source = assertNotNull(connection.receptionSource(), "a conexão não tem a recepção")
        val detail = runOnUiThread { ReservationDetailState(source, scope).also { it.open(id) } }
        waitUntil("o detalhe da reserva", LOAD_TIMEOUT_MILLIS) {
            !detail.loading && (detail.view != null || detail.error != null)
        }
        return assertNotNull(detail.view, "o detalhe da reserva falhou: ${detail.error}")
    }

    /** Passo 1: uma diária STD/BALCAO futura em nome do G1, pela fachada; devolve o id da reserva. */
    private fun createRehearsal(
        core: ZenyCore,
        arrivalTime: String? = null,
    ): String =
        runBlocking {
            val holder =
                core.guests
                    .searchByDocument("CPF", g1Cpf(), null)
                    .singleOrNull()
                    ?.id
                    ?.toString() ?: fail(NO_G1)
            val today = core.hotel.businessDate()
            // Percorre a janela em ordem (sem sorteio): só é NEED_SEED se nenhum dia dela tiver unidade.
            val (arrival, offer) =
                (FIRST_ARRIVAL_DAYS..LAST_ARRIVAL_DAYS).firstNotNullOfOrNull { days ->
                    val day = BusinessDate(today.value.plusDays(days))
                    core.reservations
                        .quoteStay(day, BusinessDate(day.value.plusDays(1)), ADULTS, emptyList())
                        .offers
                        .firstOrNull { it.roomTypeCode == STD && it.ratePlanCode == BALCAO && it.availableUnits > 0 }
                        ?.let { day to it }
                } ?: fail(
                    "$NO_OFFER (${BusinessDate(today.value.plusDays(FIRST_ARRIVAL_DAYS)).toApi()} a " +
                        "${BusinessDate(today.value.plusDays(LAST_ARRIVAL_DAYS)).toApi()})",
                )
            val departure = BusinessDate(arrival.value.plusDays(1))
            val input =
                BookingInput(
                    holderGuestId = holder,
                    origin = FRONT_DESK,
                    arrival = arrival,
                    departure = departure,
                    adults = ADULTS,
                    childAges = emptyList(),
                    roomTypeId = offer.roomTypeId.toString(),
                    ratePlanId = offer.ratePlanId.toString(),
                    segment = LEISURE,
                    specialRequests = REHEARSAL,
                    nightlyRates = emptyList(),
                    expectedArrivalTime = arrivalTime,
                )
            val created =
                core.bookings
                    .createBooking(input, Intent())
                    .run(null)
                    .value.reservations
                    .single()
            assertEquals(CONFIRMED, created.status, "a reserva de ensaio nasceu ${created.status}")
            assertEquals(
                arrivalTime,
                ArrivalTimeText.display((created.expectedArrivalTime as? Option.Some)?.value),
                "a hora prevista da reserva de ensaio ${created.code} ao nascer",
            )
            created.id.toString()
        }

    /** Passo 2: grava a hora prevista com o `expectedArrivalTime` explícito; devolve a reserva relida com ela. */
    private fun recordExpectedArrival(
        core: ZenyCore,
        id: String,
    ): ReservationResponse =
        runBlocking {
            val version = core.reservations.reservationVersion(id)
            val read = version.reservation.reservation
            val input =
                ReservationChangeInput(
                    arrival = BusinessDate.parse(read.arrival),
                    departure = BusinessDate.parse(read.departure),
                    adults = read.adults,
                    childAges = read.childAges,
                    roomTypeId = read.roomTypeId.toString(),
                    ratePlanId = read.ratePlanId.toString(),
                    segment = read.segment,
                    specialRequests = (read.specialRequests as? Option.Some)?.value,
                    nightlyRates = emptyList(),
                    expectedArrivalTime = EXPECTED_ARRIVAL,
                )
            core.bookings.changeReservation(id, input, version.etag).run(null)
            val timed = core.reservations.reservation(id).reservation
            assertEquals(
                Option.Some(EXPECTED_ARRIVAL),
                timed.expectedArrivalTime,
                "a hora prevista gravada pela fachada não voltou na leitura da ${timed.code}",
            )
            timed
        }

    /** Passo 3: o `ReservationChangeState` real lê a reserva, aplica [edit] na thread da UI e confirma. */
    private fun ComposeUiTest.changeReservation(
        connection: CoreConnection,
        scope: CoroutineScope,
        id: String,
        canQuote: Boolean,
        edit: (ReservationChangeState) -> Unit,
    ) {
        // Anulável, não `lateinit`: se o construtor ou o `start()` lançar, o `finally` não esconde o erro original.
        var opened: ReservationChangeState? = null
        try {
            val change =
                runOnUiThread {
                    ReservationChangeState(
                        source = connection.reservationChangeSource(),
                        scope = scope,
                        reservationId = id,
                        canQuote = canQuote,
                        approve = { it.run(null) },
                        onChanged = {},
                    ).also {
                        opened = it
                        it.start()
                    }
                }
            waitUntil("a leitura da reserva para alterar", LOAD_TIMEOUT_MILLIS) {
                !change.loading && (change.code != null || change.error != null)
            }
            assertNull(change.error, "a leitura da reserva para alterar falhou: ${change.error}")
            runOnUiThread { edit(change) }
            runOnUiThread { change.confirm() }
            waitUntil("a alteração da reserva ${change.code}", LOAD_TIMEOUT_MILLIS) {
                !change.busy &&
                    !change.loading &&
                    (change.done != null || change.notice != null || change.error != null || change.validation != null)
            }
            assertNull(change.validation, "a alteração foi barrada no cliente: ${change.validation}")
            assertNull(change.error, "a alteração foi recusada: ${change.error}; campos: ${change.fieldErrors}")
            assertNull(change.notice, "a alteração recebeu 412: ${change.notice}")
            assertNotNull(change.done, "a alteração não concluiu")
        } finally {
            opened?.let { runOnUiThread { it.close() } }
        }
    }

    private fun withViewer(block: (ZenyCore, CoreConnection) -> Unit) {
        val url = ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida")
        val core = ZenyCore(url, MemorySettings())
        val connection = CoreConnection(core)
        try {
            runBlocking { connection.login(env("ZENY_LIVE_VIEWER_LOGIN"), env("ZENY_LIVE_VIEWER_PASSWORD")) }
            block(core, connection)
            assertIs<SessionState.Active>(connection.state.value, "a sessão da Recepcionista caiu")
        } finally {
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}

/** Passo 4: a estadia, o tipo, o plano, o segmento e o total relidos são os de antes da alteração. */
private fun assertSameStay(
    before: ReservationResponse,
    after: ReservationResponse,
) {
    assertEquals(before.arrival, after.arrival, "a chegada da ${after.code} mudou")
    assertEquals(before.departure, after.departure, "a saída da ${after.code} mudou")
    assertEquals(before.adults, after.adults, "os adultos da ${after.code} mudaram")
    assertEquals(before.roomTypeId, after.roomTypeId, "o tipo da ${after.code} mudou")
    assertEquals(before.ratePlanId, after.ratePlanId, "o plano da ${after.code} mudou")
    assertEquals(before.segment, after.segment, "o segmento da ${after.code} mudou")
    assertEquals(0, before.total.toBigDecimal().compareTo(after.total.toBigDecimal()), "o total da ${after.code}")
}

/** O CPF fictício do G1: a base mais os dois dígitos verificadores, a mesma regra de `FictitiousDocuments`. */
private fun g1Cpf(): String {
    fun digit(
        base: String,
        firstWeight: Int,
    ): Int {
        val sum = base.mapIndexed { i, c -> (c - '0') * (firstWeight - i) }.sum()
        return (sum % CPF_MODULUS).let { if (it < 2) 0 else CPF_MODULUS - it }
    }
    val d1 = digit(G1_CPF_BASE, CPF_FIRST_WEIGHT)
    val d2 = digit(G1_CPF_BASE + d1, CPF_FIRST_WEIGHT + 1)
    return "$G1_CPF_BASE$d1$d2"
}
