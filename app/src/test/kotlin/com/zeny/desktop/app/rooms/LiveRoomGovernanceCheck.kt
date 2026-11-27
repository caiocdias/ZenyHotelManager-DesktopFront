package com.zeny.desktop.app.rooms

import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.FoundOccupancy
import com.zeny.desktop.core.facade.HousekeepingTransition
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.realtime.RealtimeStatus
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.sdk.model.RoomStatusChangeResponse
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.TimeSource

private const val LOAD_TIMEOUT_MILLIS = 30_000L
private const val CHANGE_TIMEOUT_MILLIS = 30_000L
private const val POLL_MILLIS = 50L
private const val WRITE_POLL_MILLIS = 5L
private const val LIMIT_MILLIS = 2_000L
private const val MAX_RESTORE_STEPS = 3
private const val FORBIDDEN = "Você não tem permissão para esta ação."
private val HOTEL_TIME = Regex("\\d{2}/\\d{2}/\\d{4} \\d{2}:\\d{2}")

/**
 * Verificação ao vivo da governança, com duas sessões reais sobre o `CoreConnection`: a Governanta
 * (`ZENY_LIVE_HOUSEKEEPER_*`) e a Recepcionista (`ZENY_LIVE_VIEWER_*`). Os state holders reais correm numa thread
 * só, como na UI, e são lidos nela.
 *
 * 1. a mudança de governança da Governanta chega ao mapa da Recepcionista em até 2 s;
 * 2. as ações da Recepcionista não oferecem transição nem a ocupação encontrada, e a transição chamada direto recebe
 *    o `403` com a mensagem do catálogo;
 * 3. o histórico mostra a mudança com o nome da Governanta, a origem "Manual" e a hora no fuso do hotel;
 * 4. a observação "Vaga" numa UH que a recepção tem ocupada aparece nas divergências.
 *
 * Cada teste desfaz o que fez (a governança volta à original; a observação coerente tira a divergência, e as
 * observações ficam gravadas, porque o servidor só acrescenta). Pulada sem o opt-in `ZENY_LIVE_HOUSEKEEPING=1`;
 * com ele, a falta de credencial ou de UH ocupada **falha**. Credenciais só do ambiente, nunca impressas; na saída,
 * só ids e números de UH. Comando, só num subshell: `(set -a; . <arquivo>; set +a; ZENY_LIVE_HOUSEKEEPING=1
 * ./gradlew :app:test --tests '*LiveRoomGovernanceCheck' --rerun)`
 */
class LiveRoomGovernanceCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    /** Uma sessão real: a porta do mapa e o `me` dela (o nome nunca é impresso). */
    private class Session(
        val source: RoomsSource,
        val me: Me,
    ) {
        val user get() = SessionUser(me.userId, me.name)

        override fun toString() = "Session(${me.userId})"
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
    fun housekeeperChangeReachesTheDeskMapWithinTwoSeconds() =
        withSession("ZENY_LIVE_HOUSEKEEPER") { housekeeper ->
            withSession("ZENY_LIVE_VIEWER") { desk ->
                withUi { ui, scope ->
                    val map = runBlocking(ui) { RoomMapState(desk.source, scope) }
                    try {
                        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { map.isLoadedLive() }
                        assertNull(runBlocking(ui) { map.error }, "o mapa da Recepcionista falhou")
                        val room = pickVacant(housekeeper)
                        restoringHousekeeping(housekeeper, room) {
                            val actions = openActions(ui, scope, housekeeper, room)
                            val (version, receivedAt) = change(ui, actions)
                            awaitOn(ui, CHANGE_TIMEOUT_MILLIS) {
                                val tile = map.floors.flatMap { it.second }.firstOrNull { it.roomId == room.id() }
                                (tile?.version ?: -1) >= version
                            }
                            val elapsed = receivedAt.elapsedNow().inWholeMilliseconds
                            println("LiveRoomGovernanceCheck: mapa da Recepcionista em $elapsed ms (versão $version)")
                            assertTrue(elapsed <= LIMIT_MILLIS, "o mapa levou $elapsed ms (limite $LIMIT_MILLIS ms)")
                        }
                    } finally {
                        runBlocking(ui) { map.close() }
                    }
                }
            }
        }

    @Test
    fun deskHasNoTransitionNorObservationAndTheServerRefuses() =
        withSession("ZENY_LIVE_HOUSEKEEPER") { housekeeper ->
            withSession("ZENY_LIVE_VIEWER") { desk ->
                withUi { ui, scope ->
                    val room = pickVacant(housekeeper)
                    restoringHousekeeping(housekeeper, room) {
                        val actions = openActions(ui, scope, desk, room)
                        runBlocking(ui) {
                            assertEquals(emptyList(), actions.transitions, "a Recepcionista recebeu transições")
                            assertFalse(actions.canObserve, "a Recepcionista recebeu a ocupação encontrada")
                        }
                        runBlocking(ui) { actions.change(forward(room)) }
                        awaitOn(ui, CHANGE_TIMEOUT_MILLIS) { actions.message != null && actions.enabled }
                        assertEquals(FORBIDDEN, runBlocking(ui) { actions.message })
                        val after = runBlocking { housekeeper.source.status(room.id()) }
                        assertEquals(room.version, after.version, "a transição recusada mudou a UH")
                        println("LiveRoomGovernanceCheck: transição da Recepcionista recusada na UH ${room.number}")
                    }
                }
            }
        }

    @Test
    fun historyShowsTheHousekeeperChangeWithHerNameManualAndHotelTime() =
        withSession("ZENY_LIVE_HOUSEKEEPER") { housekeeper ->
            withUi { ui, scope ->
                val room = pickVacant(housekeeper)
                restoringHousekeeping(housekeeper, room) {
                    val actions = openActions(ui, scope, housekeeper, room)
                    val (version, _) = change(ui, actions)
                    val raw =
                        runBlocking { housekeeper.source.historyPage(room.id(), null) }.items.firstOrNull {
                            it.version == version && it.field == RoomStatusChangeResponse.Field.HOUSEKEEPING_STATUS
                        } ?: fail("a mudança da versão $version não está na primeira página do histórico")
                    val zone = runBlocking { housekeeper.source.businessDay() }.zone ?: fail("o hotel não tem fuso")
                    val authors = AuthorNames(housekeeper.source, housekeeper.me.permissions, housekeeper.user)
                    val history = runBlocking(ui) { RoomHistoryState(housekeeper.source, scope, room.id(), authors) }
                    try {
                        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { !history.loading }
                        assertNull(runBlocking(ui) { history.error }, "o histórico falhou")
                        val line =
                            runBlocking(ui) { history.lines }.firstOrNull { it.id == raw.id.toString() }
                                ?: fail("o histórico não mostra a mudança da versão $version")
                        assertEquals("Situação da governança", line.field)
                        assertEquals("Manual", line.origin)
                        assertTrue(line.author == housekeeper.me.name, "o autor não é o nome da Governanta")
                        assertTrue(HOTEL_TIME.matches(line.at), "hora fora do formato: ${line.at}")
                        assertEquals(ReceptionText.instant(raw.changedAt, zone), line.at, "a hora não é a do hotel")
                        println("LiveRoomGovernanceCheck: histórico da UH ${room.number} mostra a versão $version")
                    } finally {
                        runBlocking(ui) { history.close() }
                    }
                }
            }
        }

    @Test
    fun vacantObservationOnAnOccupiedRoomShowsInDiscrepancies() =
        withSession("ZENY_LIVE_HOUSEKEEPER") { housekeeper ->
            withUi { ui, scope ->
                // Uma UH já em divergência não provaria nada: a linha poderia ser de uma observação anterior.
                val before = runBlocking { housekeeper.source.discrepancies() }.map { it.roomId }.toSet()
                val room =
                    runBlocking { housekeeper.source.statuses() }.firstOrNull {
                        it.active && it.occupancy == Occupancy.OCCUPIED && it.unblocked() && it.roomId !in before
                    } ?: fail("nenhuma UH ocupada fora das divergências: o seed deixa hospedados; semeie de novo")
                println("LiveRoomGovernanceCheck: UH ocupada ${room.number} (${room.id()})")
                val authors = AuthorNames(housekeeper.source, housekeeper.me.permissions, housekeeper.user)
                restoringAfter({ undoObservation(housekeeper, room) }) {
                    val actions = openActions(ui, scope, housekeeper, room)
                    runBlocking(ui) {
                        actions.occupancy = FoundOccupancy.VACANT
                        actions.record()
                    }
                    awaitOn(ui, CHANGE_TIMEOUT_MILLIS) { actions.message != null && actions.enabled }
                    assertEquals(OBSERVATION_RECORDED, runBlocking(ui) { actions.message })
                    val discrepancies = runBlocking(ui) { RoomDiscrepanciesState(housekeeper.source, scope, authors) }
                    try {
                        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { !discrepancies.loading }
                        assertNull(runBlocking(ui) { discrepancies.error }, "as divergências falharam")
                        val line =
                            runBlocking(ui) { discrepancies.lines }.firstOrNull { it.roomId == room.id() }
                                ?: fail("a UH ${room.number} não aparece nas divergências")
                        assertEquals("Ocupada na recepção, vaga na governança", line.kind)
                        assertEquals("Vaga", line.observed)
                        assertTrue(line.author == housekeeper.me.name, "o autor não é o nome da Governanta")
                        assertTrue(HOTEL_TIME.matches(line.at), "hora fora do formato: ${line.at}")
                        println("LiveRoomGovernanceCheck: UH ${room.number} nas divergências")
                    } finally {
                        runBlocking(ui) { discrepancies.close() }
                    }
                }
            }
        }

    /** A observação coerente (ocupada, sem contar) tira a divergência; as observações ficam gravadas. */
    private fun undoObservation(
        session: Session,
        room: RoomStatusResponse,
    ) {
        runBlocking { session.source.recordObservation(room.id(), FoundOccupancy.OCCUPIED, null) }
        val left = runBlocking { session.source.discrepancies() }.any { it.roomId == room.roomId }
        check(!left) { "a UH ${room.number} (${room.id()}) seguiu nas divergências depois de desfeita" }
    }

    /** As ações da UH na sessão [session], com a leitura com `ETag` já de volta. */
    private fun openActions(
        ui: CoroutineDispatcher,
        scope: CoroutineScope,
        session: Session,
        room: RoomStatusResponse,
    ): RoomActionsState {
        val actions = runBlocking(ui) { RoomActionsState(session.source, scope, room.id(), session.me.permissions) }
        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { actions.enabled || actions.retryOffered }
        assertNotNull(runBlocking(ui) { actions.version }, "a leitura da UH falhou: ${actions.message}")
        return actions
    }

    /**
     * Muda a governança pelo estado das ações e devolve a versão nova e quando ela chegou (sondada a cada 5 ms na
     * thread do estado).
     */
    private fun change(
        ui: CoroutineDispatcher,
        actions: RoomActionsState,
    ): Pair<Long, TimeSource.Monotonic.ValueTimeMark> {
        val before = runBlocking(ui) { checkNotNull(actions.version).status }
        runBlocking(ui) { actions.change(forward(before)) }
        val version =
            runBlocking {
                withTimeout(CHANGE_TIMEOUT_MILLIS) {
                    var seen: Long
                    do {
                        seen = withContext(ui) { actions.version?.status?.version ?: 0 }
                        if (seen <= before.version) delay(WRITE_POLL_MILLIS)
                    } while (seen <= before.version && withContext(ui) { actions.message == null })
                    seen
                }
            }
        val receivedAt = TimeSource.Monotonic.markNow()
        assertNull(runBlocking(ui) { actions.message }, "a mudança da Governanta falhou: ${actions.message}")
        assertTrue(version > before.version, "a mudança não devolveu versão nova")
        return version to receivedAt
    }

    private fun pickVacant(session: Session): RoomStatusResponse {
        val free =
            runBlocking { session.source.statuses() }.filter {
                it.active && it.occupancy == Occupancy.VACANT && it.unblocked()
            }
        val room =
            free.firstOrNull { it.housekeepingStatus == HousekeepingStatus.DIRTY } ?: free.firstOrNull()
                ?: fail("nenhuma UH vaga e sem bloqueio no ambiente")
        println("LiveRoomGovernanceCheck: UH ${room.number} (${room.id()})")
        return room
    }

    /** Roda [block] e volta a governança da [room] à original, também quando [block] falha. */
    private fun restoringHousekeeping(
        session: Session,
        room: RoomStatusResponse,
        block: () -> Unit,
    ) = restoringAfter({ restore(session, room) }, block)

    /**
     * Roda [block] e depois [restore], também quando [block] falha; a falha da restauração vai para os `suppressed` da
     * falha de [block], sem escondê-la.
     */
    private fun restoringAfter(
        restore: () -> Unit,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (
            @Suppress("TooGenericExceptionCaught") failure: Throwable,
        ) {
            runCatching(restore).exceptionOrNull()?.let(failure::addSuppressed)
            throw failure
        }
        restore()
    }

    private fun restore(
        session: Session,
        original: RoomStatusResponse,
    ) {
        val target = original.housekeepingStatus to original.inspectionPending
        try {
            repeat(MAX_RESTORE_STEPS) {
                val current = runBlocking { session.source.statusVersion(original.id()) }
                val (transition, inspection) = stepTowards(current.status, target) ?: return
                runBlocking { session.source.changeHousekeeping(current, transition, inspection) }
            }
            val now = runBlocking { session.source.status(original.id()) }
            check(now.housekeepingStatus to now.inspectionPending == target) { "governança não voltou" }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            println("LiveRoomGovernanceCheck: UH ${original.id()} ficou alterada; era $target")
            throw e
        }
    }

    /** Entra pelo `CoreConnection` real com as credenciais do [prefix]; a sessão tem de seguir ativa no fim. */
    private fun <T> withSession(
        prefix: String,
        block: (Session) -> T,
    ): T {
        val connection = CoreConnection(ZenyCore(url, MemorySettings()))
        try {
            runBlocking { connection.login(env("${prefix}_LOGIN"), env("${prefix}_PASSWORD")) }
            val result = block(Session(connection.roomsSource(), runBlocking { connection.me() }))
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
        condition: () -> Boolean,
    ) = runBlocking {
        withTimeout(timeoutMillis) { while (!withContext(ui) { condition() }) delay(POLL_MILLIS) }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}

private fun RoomStatusResponse.id() = roomId.toString()

/** Sem bloqueio em vigor: o contrato traz o `outOfOrder` ausente ou nulo. */
private fun RoomStatusResponse.unblocked() = (outOfOrder as? Option.Some)?.value == null

private fun RoomMapState.isLoadedLive() = !loading && hasRooms && live == RealtimeStatus.Live

/** O passo da SPEC §8.4 que muda a situação: Suja → Limpa; o resto → Suja. */
private fun forward(status: RoomStatusResponse): HousekeepingTransition =
    if (status.housekeepingStatus == HousekeepingStatus.DIRTY) {
        HousekeepingTransition.MARK_CLEAN
    } else {
        HousekeepingTransition.MARK_DIRTY
    }

/** O próximo passo de [current] rumo a [target] (no máximo dois pela SPEC §8.4); `null` já chegou. */
private fun stepTowards(
    current: RoomStatusResponse,
    target: Pair<HousekeepingStatus, Boolean>,
): Pair<HousekeepingTransition, Boolean>? {
    val (status, pending) = target
    return when {
        current.housekeepingStatus == status && current.inspectionPending == pending -> {
            null
        }

        status == HousekeepingStatus.DIRTY -> {
            HousekeepingTransition.MARK_DIRTY to false
        }

        current.housekeepingStatus == HousekeepingStatus.DIRTY && status == HousekeepingStatus.CLEAN -> {
            HousekeepingTransition.MARK_CLEAN to pending
        }

        current.housekeepingStatus == HousekeepingStatus.DIRTY -> {
            HousekeepingTransition.MARK_CLEAN to false
        }

        status == HousekeepingStatus.INSPECTED -> {
            HousekeepingTransition.MARK_INSPECTED to false
        }

        else -> {
            HousekeepingTransition.MARK_DIRTY to false
        }
    }
}
