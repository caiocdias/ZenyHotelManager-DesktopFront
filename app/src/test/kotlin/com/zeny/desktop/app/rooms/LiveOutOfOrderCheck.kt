package com.zeny.desktop.app.rooms

import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.facade.OutOfOrderFilter
import com.zeny.desktop.core.realtime.RealtimeStatus
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.approval.ApprovalDialogModel
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.sdk.model.OutOfOrderResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse.HousekeepingStatus
import com.zeny.desktop.sdk.model.RoomStatusResponse.Occupancy
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.TimeSource

private const val LOAD_TIMEOUT_MILLIS = 30_000L
private const val CHANGE_TIMEOUT_MILLIS = 30_000L
private const val AVAILABILITY_TIMEOUT_MILLIS = 30_000L
private const val POLL_MILLIS = 50L
private const val WRITE_POLL_MILLIS = 5L
private const val MANAGE = "rooms.outoforder.manage"
private const val AVAILABILITY_POLL_MILLIS = 500L
private const val LIMIT_MILLIS = 2_000L

/** O motivo dos períodos que a verificação abre: é por ele que a limpeza os acha. Nunca é impresso. */
private const val MARKER = "Verificação ao vivo dos bloqueios"
private const val RESPONSIBLE = "Equipe de verificação"
private const val APPROVAL_REASON = "Verificação ao vivo dos bloqueios"
private const val OCCUPIED = "A UH está ocupada e não pode ser bloqueada."

/**
 * Verificação ao vivo dos bloqueios (E02), com duas sessões reais sobre o `CoreConnection`: a Governanta
 * (`ZENY_LIVE_HOUSEKEEPER_*`), que faz todas as escritas pelos state holders reais e por um `ApprovalCoordinator` que
 * responde com o login e o PIN do aprovador (`ZENY_LIVE_APPROVER_LOGIN`/`PIN`), e a Recepcionista
 * (`ZENY_LIVE_VIEWER_*`), que vê o mapa e lê a disponibilidade. Os estados correm numa thread só, como na UI.
 *
 * 1. o OOO de hoje a amanhã numa UH vaga e sem alocação aparece no mapa da Recepcionista em até 2 s e no painel da
 *    Governanta, e a disponibilidade do tipo da UH cai 1 em cada dia (sondada com prazo);
 * 2. o OOO de hoje numa UH ocupada, depois da aprovação, mostra a mensagem do `422 OUT_OF_ORDER_ROOM_OCCUPIED` e não
 *    cria nada;
 * 3. o OOO liberado pela lista devolve a UH (o mapa perde a sobreposição; a governança é a de retorno), sai da lista e
 *    devolve a disponibilidade.
 *
 * Os testes são independentes: cada um abre o que usa e libera, no `finally`, o que abriu (os períodos com o motivo
 * desta verificação). Pulada sem o opt-in `ZENY_LIVE_HOUSEKEEPING=1`; com ele, a falta de credencial, de UH vaga ou
 * de UH ocupada **falha**. Credenciais e PIN só do ambiente, nunca impressos; na saída, só ids, números de UH e
 * contagens. Comando, só num subshell: `(set -a; . <arquivo>; set +a; ZENY_LIVE_HOUSEKEEPING=1 ./gradlew :app:test
 * --tests '*LiveOutOfOrderCheck' --rerun)`
 */
class LiveOutOfOrderCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    /** Uma sessão real: a conexão, a porta do mapa, o `core` e o `me` dela (o nome nunca é impresso). */
    private class Session(
        val connection: CoreConnection,
        val core: ZenyCore,
        val source: RoomsSource,
        val me: Me,
    ) {
        val user get() = SessionUser(me.userId, me.name)

        override fun toString() = "Session(${me.userId})"
    }

    /** O que a Governanta usa: o mapa (com o painel), o formulário e a aprovação que responde sozinha. */
    private class Housekeeping(
        val session: Session,
        val ui: CoroutineDispatcher,
        val scope: CoroutineScope,
        val map: RoomMapState,
        val approvals: ApprovalCoordinator,
        val form: OutOfOrderFormState,
    ) {
        val approve: ApproveBlock = { approvals.run(it) }

        /** Quantos pedidos de aprovação a resposta automática atendeu (lido na thread do estado). */
        var answered = 0
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(
            System.getenv("ZENY_LIVE_HOUSEKEEPING") == "1",
            "sem ZENY_LIVE_HOUSEKEEPING=1: verificação real pulada",
        )
    }

    @Test
    fun openedBlockReachesTheDeskMapThePanelAndTheAvailability() =
        withSession("ZENY_LIVE_HOUSEKEEPER") { housekeeper ->
            withSession("ZENY_LIVE_VIEWER") { desk ->
                withHousekeeping(housekeeper) { hk ->
                    val desktopMap = runBlocking(hk.ui) { RoomMapState(desk.source, hk.scope) }
                    try {
                        awaitOn(hk.ui, LOAD_TIMEOUT_MILLIS) { desktopMap.isLoadedLive() }
                        val (today, tomorrow) = todayAndTomorrow(housekeeper)
                        val room = pickVacantFree(housekeeper, desk, today, tomorrow)
                        releasingMine(hk, room, today) {
                            val before = availableOf(desk, room, today, tomorrow)
                            runBlocking(hk.ui) { hk.map.select(room.id()) }
                            awaitOn(hk.ui, LOAD_TIMEOUT_MILLIS) {
                                hk.map.selected
                                    ?.status
                                    ?.roomId == room.roomId
                            }

                            val savedAt = open(hk, room, today, tomorrow)
                            awaitOn(hk.ui, CHANGE_TIMEOUT_MILLIS) {
                                desktopMap.tileOf(room)?.status == RoomDisplayStatus.OUT_OF_ORDER
                            }
                            val elapsed = savedAt.elapsedNow().inWholeMilliseconds
                            println("LiveOutOfOrderCheck: UH ${room.number} fora de ordem no mapa em $elapsed ms")
                            assertTrue(elapsed <= LIMIT_MILLIS, "o mapa levou $elapsed ms (limite $LIMIT_MILLIS ms)")

                            awaitOn(hk.ui, CHANGE_TIMEOUT_MILLIS) {
                                hk.map.selected
                                    ?.status
                                    ?.overlay() != null
                            }
                            val overlay =
                                checkNotNull(
                                    runBlocking(hk.ui) {
                                        hk.map.selected
                                            ?.status
                                            ?.overlay()
                                    },
                                )
                            assertEquals(today.toApi(), overlay.startsOn, "o painel não mostra o início")
                            assertEquals(tomorrow.toApi(), overlay.endsOn, "o painel não mostra o fim")
                            assertEquals("Fora de ordem", outOfOrderKindLabel(overlay.kind))

                            val expected = before.map { it - 1 }
                            awaitAvailability(desk, room, today, tomorrow, expected)
                            println("LiveOutOfOrderCheck: disponibilidade da UH ${room.number}: $before → $expected")
                        }
                    } finally {
                        runBlocking(hk.ui) { desktopMap.close() }
                    }
                }
            }
        }

    @Test
    fun occupiedRoomShowsTheMessageAndCreatesNothing() =
        withSession("ZENY_LIVE_HOUSEKEEPER") { housekeeper ->
            withHousekeeping(housekeeper) { hk ->
                val (today, _) = todayAndTomorrow(housekeeper)
                val room =
                    runBlocking { housekeeper.source.statuses() }.firstOrNull {
                        it.active && it.occupancy == Occupancy.OCCUPIED && it.unblocked()
                    } ?: fail("nenhuma UH ocupada e sem bloqueio: o seed deixa hospedados; semeie de novo")
                println("LiveOutOfOrderCheck: UH ocupada ${room.number} (${room.id()})")
                releasingMine(hk, room, today) {
                    fillAndSave(hk, room, today, today)
                    assertEquals(OCCUPIED, runBlocking(hk.ui) { hk.form.message })
                    if (MANAGE !in housekeeper.me.permissions) {
                        assertEquals(1, runBlocking(hk.ui) { hk.answered }, "a recusa não veio depois da aprovação")
                    }
                    assertTrue(runBlocking(hk.ui) { hk.form.visible }, "o formulário fechou")
                    assertEquals(0, mine(housekeeper, room, today).size, "a abertura recusada criou um período")
                    println("LiveOutOfOrderCheck: abertura na UH ${room.number} recusada (ocupada), nada criado")
                }
            }
        }

    @Test
    fun releasedFromTheListGivesTheRoomAndTheAvailabilityBack() =
        withSession("ZENY_LIVE_HOUSEKEEPER") { housekeeper ->
            withSession("ZENY_LIVE_VIEWER") { desk ->
                withHousekeeping(housekeeper) { hk ->
                    val desktopMap = runBlocking(hk.ui) { RoomMapState(desk.source, hk.scope) }
                    val authors = AuthorNames(housekeeper.source, housekeeper.me.permissions, housekeeper.user)
                    val list =
                        runBlocking(hk.ui) {
                            OutOfOrderListState(
                                housekeeper.source,
                                hk.scope,
                                housekeeper.me.permissions,
                                authors,
                                hk.map::roomNumber,
                                hk.approve,
                                hk.form::edit,
                            )
                        }
                    try {
                        awaitOn(hk.ui, LOAD_TIMEOUT_MILLIS) { desktopMap.isLoadedLive() }
                        val (today, tomorrow) = todayAndTomorrow(housekeeper)
                        val room = pickVacantFree(housekeeper, desk, today, tomorrow)
                        releasingMine(hk, room, today) {
                            val before = availableOf(desk, room, today, tomorrow)
                            open(hk, room, today, tomorrow)
                            awaitAvailability(desk, room, today, tomorrow, before.map { it - 1 })
                            awaitOn(hk.ui, CHANGE_TIMEOUT_MILLIS) {
                                desktopMap.tileOf(room)?.status == RoomDisplayStatus.OUT_OF_ORDER
                            }

                            releaseFromList(hk, list, room, mine(housekeeper, room, today).single())

                            awaitOn(hk.ui, CHANGE_TIMEOUT_MILLIS) {
                                desktopMap.tileOf(room)?.let { it.status != RoomDisplayStatus.OUT_OF_ORDER } == true
                            }
                            val after = runBlocking { housekeeper.source.status(room.id()) }
                            assertNull((after.outOfOrder as? Option.Some)?.value, "a UH seguiu bloqueada")
                            assertEquals(HousekeepingStatus.DIRTY, after.housekeepingStatus, "não voltou a Suja")
                            awaitAvailability(desk, room, today, tomorrow, before)
                            println("LiveOutOfOrderCheck: UH ${room.number} liberada; disponibilidade $before")
                        }
                    } finally {
                        runBlocking(hk.ui) {
                            list.close()
                            desktopMap.close()
                        }
                    }
                }
            }
        }

    /** "Liberar" da linha do [period] na lista, com a confirmação; a lista refeita não traz mais a linha. */
    private fun releaseFromList(
        hk: Housekeeping,
        list: OutOfOrderListState,
        room: RoomStatusResponse,
        period: OutOfOrderResponse,
    ) {
        runBlocking(hk.ui) { list.open() }
        awaitOn(hk.ui, LOAD_TIMEOUT_MILLIS) { !list.loading }
        assertNull(runBlocking(hk.ui) { list.error }, "a lista falhou")
        val line =
            runBlocking(hk.ui) { list.lines }.firstOrNull { it.period.id == period.id }
                ?: fail("a lista não mostra o período aberto na UH ${room.number}")
        assertTrue(line.canRelease, "a linha não oferece \"Liberar\"")
        runBlocking(hk.ui) {
            list.release(line.period)
            list.confirmRelease()
        }
        awaitOn(hk.ui, CHANGE_TIMEOUT_MILLIS) { !list.writing && !list.loading }
        assertNull(runBlocking(hk.ui) { list.message }, "a liberação falhou: ${list.message}")
        assertTrue(
            runBlocking(hk.ui) { list.lines }.none { it.period.id == period.id },
            "a lista refeita ainda mostra o período liberado",
        )
    }

    /** Abre o OOO de [from] a [to] pelo formulário; devolve quando o formulário fechou com sucesso. */
    private fun open(
        hk: Housekeeping,
        room: RoomStatusResponse,
        from: BusinessDate,
        to: BusinessDate,
    ): TimeSource.Monotonic.ValueTimeMark {
        fillAndSave(hk, room, from, to)
        val savedAt = TimeSource.Monotonic.markNow()
        assertNull(runBlocking(hk.ui) { hk.form.message }, "a abertura falhou: ${hk.form.message}")
        assertFalse(runBlocking(hk.ui) { hk.form.visible }, "o formulário não fechou")
        println("LiveOutOfOrderCheck: OOO aberto na UH ${room.number} (${room.id()})")
        return savedAt
    }

    /** "Bloquear UH" na [room], com o período de [from] a [to]; espera a escrita (e a aprovação) terminar. */
    private fun fillAndSave(
        hk: Housekeeping,
        room: RoomStatusResponse,
        from: BusinessDate,
        to: BusinessDate,
    ) {
        assertTrue(hk.form.offered, "a Governanta não recebeu \"Bloquear UH\"")
        runBlocking(hk.ui) { hk.form.openFor(room.id()) }
        awaitOn(hk.ui, LOAD_TIMEOUT_MILLIS) { hk.form.canSave }
        runBlocking(hk.ui) {
            assertEquals(DateInput.format(from), hk.form.startsOn, "\"Início\" não é a data operacional")
            hk.form.endsOn = DateInput.format(to)
            hk.form.reason = MARKER
            hk.form.responsible = RESPONSIBLE
            hk.form.save()
        }
        awaitOn(hk.ui, CHANGE_TIMEOUT_MILLIS, WRITE_POLL_MILLIS) { !hk.form.writing }
        assertEquals(emptyMap(), runBlocking(hk.ui) { hk.form.fieldErrors }, "recusa nos campos")
    }

    /**
     * Roda [block] e libera, também quando ele falha, os períodos desta verificação na [room]; a falha da limpeza vai
     * para os `suppressed` da falha de [block], sem escondê-la.
     */
    private fun releasingMine(
        hk: Housekeeping,
        room: RoomStatusResponse,
        today: BusinessDate,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (
            @Suppress("TooGenericExceptionCaught") failure: Throwable,
        ) {
            runCatching { releaseMine(hk, room, today) }.exceptionOrNull()?.let(failure::addSuppressed)
            throw failure
        }
        releaseMine(hk, room, today)
    }

    private fun releaseMine(
        hk: Housekeeping,
        room: RoomStatusResponse,
        today: BusinessDate,
    ) {
        mine(hk.session, room, today).forEach { period ->
            val action = hk.session.source.releaseOutOfOrder(room.id(), period.id.toString())
            val response = runBlocking(hk.ui) { hk.approve(action) }
            checkNotNull(response) { "a liberação do período ${period.id} foi cancelada" }
            println("LiveOutOfOrderCheck: período ${period.id} da UH ${room.number} liberado na limpeza")
        }
        check(mine(hk.session, room, today).isEmpty()) { "a UH ${room.id()} seguiu com um período da verificação" }
    }

    /** Os períodos desta verificação na [room] que bloqueiam algum dia a partir de [today], todas as páginas. */
    private fun mine(
        session: Session,
        room: RoomStatusResponse,
        today: BusinessDate,
    ): List<OutOfOrderResponse> {
        val found = mutableListOf<OutOfOrderResponse>()
        var cursor: String? = null
        do {
            val page = runBlocking { session.source.outOfOrderPage(OutOfOrderFilter(today, null, null), cursor) }
            found += page.items.filter { it.roomId == room.roomId && it.reason == MARKER }
            cursor = page.nextCursor
        } while (cursor != null)
        return found
    }

    private fun todayAndTomorrow(session: Session): Pair<BusinessDate, BusinessDate> {
        val today = runBlocking { session.source.businessDay() }.date
        return today to BusinessDate(today.value.plusDays(1))
    }

    /** Uma UH ativa, vaga, sem bloqueio nem período de [from] a [to] e sem alocação nesse período. */
    private fun pickVacantFree(
        housekeeper: Session,
        desk: Session,
        from: BusinessDate,
        to: BusinessDate,
    ): RoomStatusResponse {
        val assigned = runBlocking { desk.core.reservations.assignedRoomIds(from, to) }
        val blocked = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val page = runBlocking { housekeeper.source.outOfOrderPage(OutOfOrderFilter(from, to, null), cursor) }
            blocked += page.items.map { it.roomId.toString() }
            cursor = page.nextCursor
        } while (cursor != null)
        val room =
            runBlocking { housekeeper.source.statuses() }.firstOrNull {
                it.active && it.occupancy == Occupancy.VACANT && it.unblocked() && it.id() !in assigned &&
                    it.id() !in blocked
            } ?: fail("nenhuma UH vaga, sem bloqueio e sem alocação de hoje a amanhã no ambiente")
        println("LiveOutOfOrderCheck: UH vaga ${room.number} (${room.id()})")
        return room
    }

    /** O `available` do tipo da [room] em cada dia de [from] a [to], na ordem dos dias. */
    private fun availableOf(
        desk: Session,
        room: RoomStatusResponse,
        from: BusinessDate,
        to: BusinessDate,
    ): List<Int> {
        val calendar = runBlocking { desk.core.reservations.availability(from, to) }
        val type =
            calendar.roomTypes.firstOrNull { it.roomTypeId == room.roomTypeId }
                ?: fail("a disponibilidade não traz o tipo da UH ${room.number}")
        return type.days.sortedBy { it.date }.map { it.available }
    }

    /** O recálculo da disponibilidade vem depois do commit: sonda até [expected], com prazo. */
    private fun awaitAvailability(
        desk: Session,
        room: RoomStatusResponse,
        from: BusinessDate,
        to: BusinessDate,
        expected: List<Int>,
    ) {
        var seen = availableOf(desk, room, from, to)
        val deadline = TimeSource.Monotonic.markNow()
        while (seen != expected && deadline.elapsedNow().inWholeMilliseconds < AVAILABILITY_TIMEOUT_MILLIS) {
            runBlocking { delay(AVAILABILITY_POLL_MILLIS) }
            seen = availableOf(desk, room, from, to)
        }
        assertEquals(expected, seen, "a disponibilidade do tipo da UH ${room.number} não chegou ao esperado")
    }

    /**
     * O mapa (para os números e o painel), a aprovação que responde com o login e o PIN do aprovador e o formulário
     * da [session], numa thread só; fecha tudo no fim.
     */
    private fun withHousekeeping(
        session: Session,
        block: (Housekeeping) -> Unit,
    ) {
        val approverLogin = env("ZENY_LIVE_APPROVER_LOGIN")
        val approverPin = env("ZENY_LIVE_APPROVER_PIN")
        withUi { ui, scope ->
            val hk =
                runBlocking(ui) {
                    val map = RoomMapState(session.source, scope)
                    val approvals = ApprovalCoordinator(session.connection::grant, emptyFlow(), scope)
                    val approve: ApproveBlock = { approvals.run(it) }
                    val form =
                        OutOfOrderFormState(session.source, scope, session.me.permissions, map::roomNumber, approve) {}
                    Housekeeping(session, ui, scope, map, approvals, form)
                }
            // Responde ao diálogo uma vez por pedido; com a recusa do PIN, para (cada tentativa conta para o bloqueio).
            val answering =
                scope.launch {
                    while (isActive) {
                        if (hk.approvals.dialog?.awaitsAnswer() == true) {
                            hk.approvals.login = approverLogin
                            hk.approvals.pin = approverPin
                            hk.approvals.reason = APPROVAL_REASON
                            hk.approvals.confirm()
                            hk.answered++
                        }
                        delay(POLL_MILLIS)
                    }
                }
            try {
                awaitOn(ui, LOAD_TIMEOUT_MILLIS) { hk.map.isLoadedLive() }
                block(hk)
            } finally {
                answering.cancel()
                runBlocking(ui) {
                    hk.form.close()
                    hk.approvals.close()
                    hk.map.close()
                }
            }
        }
    }

    /** Entra pelo `CoreConnection` real com as credenciais do [prefix]; a sessão tem de seguir ativa no fim. */
    private fun <T> withSession(
        prefix: String,
        block: (Session) -> T,
    ): T {
        val core = ZenyCore(url, MemorySettings())
        val connection = CoreConnection(core)
        try {
            runBlocking { connection.login(env("${prefix}_LOGIN"), env("${prefix}_PASSWORD")) }
            val result = block(Session(connection, core, connection.roomsSource(), runBlocking { connection.me() }))
            assertIs<SessionState.Active>(connection.state.value, "a sessão de $prefix caiu")
            return result
        } finally {
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    /** Uma thread só para os estados, como a da UI, e o escopo deles. */
    private fun withUi(block: (CoroutineDispatcher, CoroutineScope) -> Unit) =
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { ui ->
            val scope = CoroutineScope(SupervisorJob() + ui)
            try {
                block(ui, scope)
            } finally {
                scope.cancel()
            }
        }

    /** Espera [condition], lida na thread do estado, por até [timeoutMillis]. */
    private fun awaitOn(
        ui: CoroutineDispatcher,
        timeoutMillis: Long,
        pollMillis: Long = POLL_MILLIS,
        condition: () -> Boolean,
    ) = runBlocking {
        withTimeout(timeoutMillis) { while (!withContext(ui) { condition() }) delay(pollMillis) }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}

private fun RoomStatusResponse.id() = roomId.toString()

/** O bloqueio em vigor, ou `null`: o contrato traz o `outOfOrder` ausente ou nulo. */
private fun RoomStatusResponse.overlay() = (outOfOrder as? Option.Some)?.value

private fun RoomStatusResponse.unblocked() = overlay() == null

private fun RoomMapState.isLoadedLive() = !loading && hasRooms && live == RealtimeStatus.Live

private fun RoomMapState.tileOf(room: RoomStatusResponse) =
    floors.flatMap { it.second }.firstOrNull { it.roomId == room.id() }

/** O diálogo aberto, sem pedido em voo, sem recusa e sem PIN digitado. */
private fun ApprovalDialogModel.awaitsAnswer() = !busy && message == null && pin.isEmpty()
