package com.zeny.desktop.app.rooms

import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.facade.OutOfOrderFilter
import com.zeny.desktop.core.facade.ReturnHousekeeping
import com.zeny.desktop.core.realtime.RealtimeStatus
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.approval.ApprovalDialogModel
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.sdk.model.OutOfOrderResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse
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

private const val ATAQUE_TIMEOUT_MILLIS = 30_000L
private const val ATAQUE_POLL_MILLIS = 50L
private const val ATAQUE_WRITE_POLL_MILLIS = 5L
private const val ATAQUE_MANAGE = "rooms.outoforder.manage"

/** O motivo dos períodos que este ataque abre: é por ele que a limpeza os acha. Nunca é impresso. */
private const val ATAQUE_MARKER = "Ataque ao vivo dos bloqueios"
private const val ATAQUE_RESPONSIBLE = "Equipe de verificação"
private const val ATAQUE_EDITED_RESPONSIBLE = "Equipe de verificação (editada)"
private const val ATAQUE_APPROVAL_REASON = "Ataque ao vivo dos bloqueios"

/**
 * Ataques ao vivo do testador de etapa (M6 E02), no molde da `LiveOutOfOrderCheck`, com a Governanta
 * (`ZENY_LIVE_HOUSEKEEPER_*`) e o aprovador (`ZENY_LIVE_APPROVER_LOGIN`/`PIN`):
 *
 * 1. a Governanta não tem `rooms.outoforder.manage` (senão a prova da aprovação não vale) e cada escrita de um OOO
 *    agendado (abrir, editar pelo "Editar" da lista e liberar pela lista) passa pela aprovação, uma por escrita;
 * 2. o OOO aberto com a situação de retorno diferente da atual da UH, liberado pela lista, devolve a UH à escolhida;
 *    depois, um segundo período devolve a UH à situação de antes.
 *
 * Pulada sem `ZENY_LIVE_HOUSEKEEPING=1`; com ele, a falta de credencial ou de UH vaga **falha**. Credenciais e PIN só
 * do ambiente, nunca impressos; na saída, só ids, números de UH e contagens. Cada teste libera, no `finally`, o que
 * abriu (os períodos com o motivo deste ataque).
 */
class LiveOutOfOrderAtaqueCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private class Session(
        val connection: CoreConnection,
        val core: ZenyCore,
        val source: RoomsSource,
        val me: Me,
    ) {
        val user get() = SessionUser(me.userId, me.name)

        override fun toString() = "Session(${me.userId})"
    }

    private class Housekeeping(
        val session: Session,
        val ui: CoroutineDispatcher,
        val map: RoomMapState,
        val approvals: ApprovalCoordinator,
        val form: OutOfOrderFormState,
        val list: OutOfOrderListState,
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
    fun everyWriteOfAScheduledBlockGoesThroughTheApproval() =
        withHousekeeping { hk ->
            assertFalse(
                ATAQUE_MANAGE in hk.session.me.permissions,
                "a Governanta tem $ATAQUE_MANAGE: a aprovação de superior não é provada",
            )
            val today = runBlocking { hk.session.source.businessDay() }.date
            val tomorrow = BusinessDate(today.value.plusDays(1))
            val after = BusinessDate(today.value.plusDays(2))
            val room = pickVacantFree(hk.session, today, after)
            val before = room.housekeepingStatus
            releasingMine(hk, room, today) {
                fillAndSave(hk, room, tomorrow, after, ReturnHousekeeping.DIRTY)
                assertNull(runBlocking(hk.ui) { hk.form.message }, "a abertura falhou: ${hk.form.message}")
                assertEquals(1, answeredOn(hk), "a abertura não passou pela aprovação")
                val opened = mine(hk.session, room, today).single()

                // "Editar" pela lista: lê com o ETag e salva pela aprovação de rooms.out-of-order.update.
                val line = lineOf(hk, opened)
                assertEquals("Agendado", line.situation)
                assertTrue(line.canEdit, "a linha agendada não oferece \"Editar\"")
                runBlocking(hk.ui) { hk.list.edit(line.period) }
                awaitOn(hk.ui) { hk.form.canSave && hk.form.editing }
                runBlocking(hk.ui) {
                    assertEquals(DateInput.format(tomorrow), hk.form.startsOn, "não mostrou o início lido")
                    hk.form.responsible = ATAQUE_EDITED_RESPONSIBLE
                    hk.form.save()
                }
                awaitOn(hk.ui, ATAQUE_WRITE_POLL_MILLIS) { !hk.form.writing }
                assertNull(runBlocking(hk.ui) { hk.form.message }, "a edição falhou: ${hk.form.message}")
                assertFalse(runBlocking(hk.ui) { hk.form.visible }, "o formulário não fechou")
                assertEquals(2, answeredOn(hk), "a edição não passou pela aprovação")
                val edited = runBlocking { hk.session.source.outOfOrderPeriod(room.id(), opened.id.toString()) }
                assertEquals(ATAQUE_EDITED_RESPONSIBLE, edited.period.responsible, "a edição não chegou ao servidor")
                assertTrue(edited.period.version > opened.version, "a versão do período não avançou")

                releaseFromList(hk, room, edited.period)
                assertEquals(3, answeredOn(hk), "a liberação não passou pela aprovação")
                val now = runBlocking { hk.session.source.status(room.id()) }
                assertEquals(before, now.housekeepingStatus, "cancelar o agendado mudou a governança da UH")
                println("LiveOutOfOrderAtaqueCheck: UH ${room.number}: abrir, editar e liberar com 3 aprovações")
            }
        }

    @Test
    fun releaseReturnsTheRoomToTheChosenStatusNotTheCurrentOne() =
        withHousekeeping { hk ->
            val today = runBlocking { hk.session.source.businessDay() }.date
            val tomorrow = BusinessDate(today.value.plusDays(1))
            val room = pickVacantFree(hk.session, today, tomorrow)
            val original = room.housekeepingStatus
            val chosen =
                ReturnHousekeeping.entries.first { it.name != original.name && it != ReturnHousekeeping.DIRTY }
            releasingMine(hk, room, today) {
                fillAndSave(hk, room, today, tomorrow, chosen)
                assertNull(runBlocking(hk.ui) { hk.form.message }, "a abertura falhou: ${hk.form.message}")
                val opened = mine(hk.session, room, today).single()
                assertEquals(chosen.name, opened.returnStatus.name, "a situação de retorno escolhida não foi")

                releaseFromList(hk, room, opened)
                val released = runBlocking { hk.session.source.status(room.id()) }
                assertNull((released.outOfOrder as? Option.Some)?.value, "a UH seguiu bloqueada")
                assertEquals(chosen.name, released.housekeepingStatus.name, "não voltou à situação escolhida")
                println("LiveOutOfOrderAtaqueCheck: UH ${room.number}: $original → liberada em $chosen")

                // Devolve a UH à situação de antes, pelo mesmo caminho.
                if (released.housekeepingStatus != original) {
                    fillAndSave(hk, room, today, tomorrow, ReturnHousekeeping.valueOf(original.name))
                    releaseFromList(hk, room, mine(hk.session, room, today).single())
                    val restored = runBlocking { hk.session.source.status(room.id()) }
                    assertEquals(original, restored.housekeepingStatus, "a UH não voltou à situação de antes")
                }
            }
        }

    private fun answeredOn(hk: Housekeeping) = runBlocking(hk.ui) { hk.answered }

    private fun lineOf(
        hk: Housekeeping,
        period: OutOfOrderResponse,
    ): BlockLine {
        runBlocking(hk.ui) { hk.list.open() }
        awaitOn(hk.ui) { !hk.list.loading }
        assertNull(runBlocking(hk.ui) { hk.list.error }, "a lista falhou")
        return runBlocking(hk.ui) { hk.list.lines }.firstOrNull { it.period.id == period.id }
            ?: fail("a lista não mostra o período ${period.id}")
    }

    /** "Liberar" pela lista, com a confirmação; a lista refeita não traz mais a linha. */
    private fun releaseFromList(
        hk: Housekeeping,
        room: RoomStatusResponse,
        period: OutOfOrderResponse,
    ) {
        val line = lineOf(hk, period)
        assertTrue(line.canRelease, "a linha não oferece \"Liberar\"")
        val confirmation =
            runBlocking(hk.ui) {
                hk.list.release(line.period)
                hk.list.confirmation
            }
        val label = returnStatusLabel(period.returnStatus)
        assertTrue(confirmation.orEmpty().contains("UH ${room.number}"), "a confirmação não traz o número da UH")
        assertTrue(confirmation.orEmpty().contains(label), "a confirmação não traz a situação de retorno")
        runBlocking(hk.ui) { hk.list.confirmRelease() }
        awaitOn(hk.ui) { !hk.list.writing && !hk.list.loading }
        assertNull(runBlocking(hk.ui) { hk.list.message }, "a liberação falhou: ${hk.list.message}")
        assertTrue(
            runBlocking(hk.ui) { hk.list.lines }.none { it.period.id == period.id },
            "a lista refeita ainda mostra o período liberado",
        )
    }

    private fun fillAndSave(
        hk: Housekeeping,
        room: RoomStatusResponse,
        from: BusinessDate,
        to: BusinessDate,
        returnStatus: ReturnHousekeeping,
    ) {
        assertTrue(hk.form.offered, "a Governanta não recebeu \"Bloquear UH\"")
        runBlocking(hk.ui) { hk.form.openFor(room.id()) }
        awaitOn(hk.ui) { hk.form.canSave }
        runBlocking(hk.ui) {
            hk.form.startsOn = DateInput.format(from)
            hk.form.endsOn = DateInput.format(to)
            hk.form.reason = ATAQUE_MARKER
            hk.form.responsible = ATAQUE_RESPONSIBLE
            hk.form.returnStatus = returnStatus
            hk.form.save()
        }
        awaitOn(hk.ui, ATAQUE_WRITE_POLL_MILLIS) { !hk.form.writing }
        assertEquals(emptyMap(), runBlocking(hk.ui) { hk.form.fieldErrors }, "recusa nos campos")
    }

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
            checkNotNull(runBlocking(hk.ui) { hk.approve(action) }) { "a liberação de ${period.id} foi cancelada" }
            println("LiveOutOfOrderAtaqueCheck: período ${period.id} da UH ${room.number} liberado na limpeza")
        }
        check(mine(hk.session, room, today).isEmpty()) { "a UH ${room.id()} seguiu com um período do ataque" }
    }

    private fun mine(
        session: Session,
        room: RoomStatusResponse,
        today: BusinessDate,
    ): List<OutOfOrderResponse> {
        val found = mutableListOf<OutOfOrderResponse>()
        var cursor: String? = null
        do {
            val page = runBlocking { session.source.outOfOrderPage(OutOfOrderFilter(today, null, null), cursor) }
            found += page.items.filter { it.roomId == room.roomId && it.reason == ATAQUE_MARKER }
            cursor = page.nextCursor
        } while (cursor != null)
        return found
    }

    /**
     * Uma UH ativa, vaga, sem bloqueio nem período de [from] a [to] e sem alocação nesse período (as alocações pela
     * Recepcionista, `ZENY_LIVE_VIEWER_*`: a Governanta não lê reservas).
     */
    private fun pickVacantFree(
        session: Session,
        from: BusinessDate,
        to: BusinessDate,
    ): RoomStatusResponse {
        val assigned =
            withSession("ZENY_LIVE_VIEWER") { desk -> runBlocking { desk.core.reservations.assignedRoomIds(from, to) } }
        val blocked = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val page = runBlocking { session.source.outOfOrderPage(OutOfOrderFilter(from, to, null), cursor) }
            blocked += page.items.map { it.roomId.toString() }
            cursor = page.nextCursor
        } while (cursor != null)
        val room =
            runBlocking { session.source.statuses() }.lastOrNull {
                it.active && it.occupancy == Occupancy.VACANT && (it.outOfOrder as? Option.Some)?.value == null &&
                    it.id() !in assigned && it.id() !in blocked
            } ?: fail("nenhuma UH vaga, sem bloqueio e sem alocação no período no ambiente")
        println("LiveOutOfOrderAtaqueCheck: UH vaga ${room.number} (${room.id()})")
        return room
    }

    /** A Governanta com o mapa, a aprovação que responde sozinha, o formulário e a lista, numa thread só. */
    private fun withHousekeeping(block: (Housekeeping) -> Unit) =
        withSession("ZENY_LIVE_HOUSEKEEPER") { session ->
            val approverLogin = env("ZENY_LIVE_APPROVER_LOGIN")
            val approverPin = env("ZENY_LIVE_APPROVER_PIN")
            Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { ui ->
                val scope = CoroutineScope(SupervisorJob() + ui)
                try {
                    val hk =
                        runBlocking(ui) {
                            val map = RoomMapState(session.source, scope)
                            val approvals = ApprovalCoordinator(session.connection::grant, emptyFlow(), scope)
                            val approve: ApproveBlock = { approvals.run(it) }
                            lateinit var list: OutOfOrderListState
                            val form =
                                OutOfOrderFormState(
                                    session.source,
                                    scope,
                                    session.me.permissions,
                                    map::roomNumber,
                                    approve,
                                ) {
                                    list.reload()
                                }
                            list =
                                OutOfOrderListState(
                                    session.source,
                                    scope,
                                    session.me.permissions,
                                    AuthorNames(session.source, session.me.permissions, session.user),
                                    map::roomNumber,
                                    approve,
                                    form::edit,
                                    form::dismissNotice,
                                )
                            Housekeeping(session, ui, map, approvals, form, list)
                        }
                    val answering =
                        scope.launch {
                            while (isActive) {
                                if (hk.approvals.dialog?.awaitsAnswer() == true) {
                                    hk.approvals.login = approverLogin
                                    hk.approvals.pin = approverPin
                                    hk.approvals.reason = ATAQUE_APPROVAL_REASON
                                    hk.approvals.confirm()
                                    hk.answered++
                                }
                                delay(ATAQUE_POLL_MILLIS)
                            }
                        }
                    try {
                        awaitOn(ui) { !hk.map.loading && hk.map.hasRooms && hk.map.live == RealtimeStatus.Live }
                        block(hk)
                    } finally {
                        answering.cancel()
                        runBlocking(ui) {
                            hk.list.close()
                            hk.form.close()
                            hk.approvals.close()
                            hk.map.close()
                        }
                    }
                } finally {
                    scope.cancel()
                }
            }
        }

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

    private fun awaitOn(
        ui: CoroutineDispatcher,
        pollMillis: Long = ATAQUE_POLL_MILLIS,
        condition: () -> Boolean,
    ) = runBlocking {
        withTimeout(ATAQUE_TIMEOUT_MILLIS) { while (!withContext(ui) { condition() }) delay(pollMillis) }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}

private fun RoomStatusResponse.id() = roomId.toString()

private fun ApprovalDialogModel.awaitsAnswer() = !busy && message == null && pin.isEmpty()
