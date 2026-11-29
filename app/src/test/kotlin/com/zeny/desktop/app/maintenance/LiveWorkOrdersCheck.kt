package com.zeny.desktop.app.maintenance

import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.app.guests.GuestFileTools
import com.zeny.desktop.app.guests.samplePdf
import com.zeny.desktop.app.guests.samplePng
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.app.rooms.RoomDisplayStatus
import com.zeny.desktop.app.rooms.RoomMapState
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.facade.OutOfOrderFilter
import com.zeny.desktop.core.facade.WorkOrderCompletion
import com.zeny.desktop.core.facade.WorkOrderFilter
import com.zeny.desktop.core.facade.WorkOrderStatus
import com.zeny.desktop.core.realtime.RealtimeStatus
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.approval.ApprovalDialogModel
import com.zeny.desktop.design.pdf.OpenFileChooser
import com.zeny.desktop.sdk.model.RoomStatusResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse.Occupancy
import com.zeny.desktop.sdk.model.WorkOrderResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import java.math.BigDecimal
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeBytes
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.TimeSource

private const val TIMEOUT_MILLIS = 30_000L
private const val POLL_MILLIS = 20L
private const val LIMIT_MILLIS = 2_000L

/** A descrição das ordens que a verificação abre: é por ela que a limpeza as acha. Nunca contém dado de hóspede. */
private const val MARKER = "Verificação ao vivo das ordens de serviço"
private const val LIVE_REASON = "Verificação ao vivo das ordens de serviço"
private val NUMBER = Regex("""^OS-\d{4}-\d{6}$""")
private val LIVE_STATUSES = listOf(WorkOrderStatus.OPEN, WorkOrderStatus.IN_PROGRESS, WorkOrderStatus.ON_HOLD)

/**
 * Verificação ao vivo das ordens de serviço da manutenção (M6 E12), pelos state holders reais sobre o `CoreConnection`:
 * a Recepcionista (`ZENY_LIVE_RECEPTIONIST_*`, ou `ZENY_LIVE_VIEWER_*`) abre uma OS numa UH vaga e livre e não tem
 * nenhuma ação de gestão; o administrador (`ZENY_LIVE_ADMIN_*`), como gestor, inicia, pausa, retoma, vê o `412` da
 * versão velha, bloqueia a UH em OOO (com a aprovação de `ZENY_LIVE_APPROVER_*`, se pedida) e a Governanta
 * (`ZENY_LIVE_HOUSEKEEPER_*`), com o mapa, vê o OOO em até 2 s; a troca de local com o bloqueio, o PNG e o PDF
 * anexados, o arquivo já vinculado numa segunda OS, a OS de área recusando o bloqueio, a conclusão com custos (a UH
 * volta Suja e sem OOO) e a ação sobre a OS concluída são conferidos pelas mensagens do catálogo.
 *
 * O `finally` conclui a OS de UH que ficou com bloqueio (concluir libera o OOO sem aprovação) e cancela as demais que
 * ficaram abertas (as com a descrição desta verificação). Os anexos enviados ficam nas OS (o servidor não os apaga).
 * Pulada sem `ZENY_LIVE_WORK_ORDERS=1`; com ele, a falta de credencial ou de UH vaga **falha**. Credenciais e PIN só do
 * ambiente, nunca impressos; na saída, só números de OS, de UH e contagens. Comando, só num subshell:
 * `(set -a; . <arquivo>; set +a; ZENY_LIVE_WORK_ORDERS=1 ./gradlew :app:test --tests '*LiveWorkOrdersCheck' --rerun)`
 */
class LiveWorkOrdersCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private class Session(
        val connection: CoreConnection,
        val core: ZenyCore,
        val me: Me,
    ) {
        val user get() = SessionUser(me.userId, me.name)

        override fun toString() = "Session(${me.userId})"
    }

    private class Chooser : OpenFileChooser {
        val answers = ArrayDeque<Path>()

        override fun choose(extensions: Set<String>): Path? = answers.removeFirstOrNull()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(
            System.getenv("ZENY_LIVE_WORK_ORDERS") == "1",
            "sem ZENY_LIVE_WORK_ORDERS=1: verificação real pulada",
        )
    }

    @Test
    fun workOrderLifecycleOnTheRealServer() =
        withSession("a Recepcionista", receptionPrefix()) { desk ->
            withSession("o administrador", "ZENY_LIVE_ADMIN") { admin ->
                withSession("a Governanta", "ZENY_LIVE_HOUSEKEEPER") { housekeeper ->
                    withUi { ui, scope -> run(ui, scope, desk, admin, housekeeper) }
                }
            }
        }

    @Suppress("LongMethod", "CyclomaticComplexMethod") // um roteiro só, na ordem do critério de aceite
    private fun run(
        ui: CoroutineDispatcher,
        scope: CoroutineScope,
        desk: Session,
        admin: Session,
        housekeeper: Session,
    ) {
        val folder = createTempDirectory("os-live")
        val chooser = Chooser()

        @Suppress("InjectDispatcher") // a verificação ao vivo lê e grava arquivo de verdade, fora do relógio virtual
        val io = Dispatchers.IO
        val tools = GuestFileTools(chooser, { null }, io, ui)
        val adminSource = checkNotNull(admin.connection.maintenanceSource())
        val approvals = runBlocking(ui) { ApprovalCoordinator(admin.connection::grant, emptyFlow(), scope) }
        val approve: ApproveWorkOrder = { approvals.run(it) }
        val answering = answerApprovals(scope, approvals)
        var failed: Throwable? = null
        var pendingProblem: IllegalStateException? = null
        val map = runBlocking(ui) { RoomMapState(checkNotNull(housekeeper.connection.roomsSource()), scope) }
        try {
            assertTrue(MT_MANAGE in admin.me.permissions, "o administrador não gere a manutenção")
            awaitOn(ui) { !map.loading && map.hasRooms && map.live == RealtimeStatus.Live }
            val room = pickVacantFree(admin)
            val roomId = room.roomId.toString()
            println("LiveWorkOrdersCheck: UH vaga ${room.number} ($roomId)")

            // 1. A Recepcionista abre a OS e não tem ação de gestão.
            val number = openAsReceptionist(ui, scope, desk, roomId)
            println("LiveWorkOrdersCheck: OS $number aberta pela Recepcionista")

            // 2. O gestor age: iniciar, pausar (duas sessões, 412), retomar.
            val authors = AuthorNames(adminSource, admin.me.permissions, admin.user)
            val orders =
                runBlocking(ui) { WorkOrdersState(adminSource, scope, admin.me.permissions, authors, tools, approve) }
            val id = openedId(ui, orders, number)
            val first = detailOf(ui, orders, id)
            act(ui, first, WorkOrderAction.START)
            assertEquals("IN_PROGRESS", status(ui, first))
            val second =
                detailOf(ui, WorkOrdersState(adminSource, scope, admin.me.permissions, authors, tools, approve), id)
            act(ui, first, WorkOrderAction.HOLD) { first.holdReason = LIVE_REASON }
            assertEquals("ON_HOLD", status(ui, first))
            act(ui, second, WorkOrderAction.HOLD) { second.holdReason = LIVE_REASON }
            assertEquals(MaintenanceText.STALE, runBlocking(ui) { second.notice }, "a versão velha não deu 412")
            awaitOn(ui) { second.version?.order?.status == "ON_HOLD" }
            println("LiveWorkOrdersCheck: versão velha deu 412 e a tela releu")
            act(ui, first, WorkOrderAction.RESUME)
            assertEquals("IN_PROGRESS", status(ui, first))

            // 3. Bloqueia a UH em OOO; a Governanta vê no mapa em até 2 s.
            val block = checkNotNull(first.block)
            assertTrue(runBlocking(ui) { block.offered }, "\"Bloquear UH\" não aparece")
            runBlocking(ui) { block.open() }
            awaitOn(ui) { block.startsOn.isNotEmpty() }
            runBlocking(ui) { block.confirm() }
            val confirmedAt = TimeSource.Monotonic.markNow()
            awaitOn(ui) { !first.writing }
            assertNull(runBlocking(ui) { first.notice }, "o bloqueio falhou: ${first.notice}")
            awaitOn(ui) { map.tileOf(roomId)?.status == RoomDisplayStatus.OUT_OF_ORDER }
            val elapsed = confirmedAt.elapsedNow().inWholeMilliseconds
            println("LiveWorkOrdersCheck: UH ${room.number} fora de ordem no mapa em $elapsed ms")
            assertTrue(elapsed <= LIMIT_MILLIS, "o mapa levou $elapsed ms (limite $LIMIT_MILLIS ms)")

            // 4. Trocar o local com o bloqueio vigente é recusado.
            val area = runBlocking { adminSource.areas() }.firstOrNull { it.active } ?: fail("nenhuma área comum ativa")
            val edit = checkNotNull(first.edit)
            runBlocking(ui) {
                edit.open()
                edit.chooseArea(area.id)
                edit.submit()
            }
            awaitOn(ui) { !first.writing }
            assertEquals(
                "O local desta ordem de serviço não pode mais ser trocado.",
                runBlocking(ui) { first.notice },
            )
            runBlocking(ui) { edit.cancel() }

            // 5. Anexa um PNG e um PDF; a segunda OS recusa o arquivo da primeira.
            val attachments = first.attachments
            chooser.answers.addLast(folder.resolve("foto.png").also { it.writeBytes(samplePng()) })
            chooser.answers.addLast(folder.resolve("laudo.pdf").also { it.writeBytes(samplePdf()) })
            repeat(2) {
                runBlocking(ui) { attachments.upload() }
                awaitOn(ui) { !first.writing && !attachments.choosing }
                assertNull(runBlocking(ui) { first.notice }, "o envio falhou: ${first.notice}")
            }
            val labels = runBlocking(ui) { attachments.items.map { it.label } }
            assertEquals(listOf(MaintenanceText.PHOTO, MaintenanceText.DOCUMENT), labels)
            runBlocking(ui) { attachments.openAttachment(attachments.items.first().id) }
            awaitOn(ui) { attachments.viewer != null || attachments.error != null }
            assertNull(runBlocking(ui) { attachments.error }, "abrir o anexo falhou")
            runBlocking(ui) { attachments.closeViewer() }
            val pdfId = runBlocking(ui) { attachments.items[1].id }
            val pdf = runBlocking { adminSource.download(pdfId) }
            assertTrue(pdf.bytes.isNotEmpty() && pdf.bytes.decodeToString(0, 4) == "%PDF", "o PDF baixado não é um PDF")
            println(
                "LiveWorkOrdersCheck: PNG e PDF anexados; PDF baixado (${pdf.bytes.size} bytes)",
            )

            val areaOrder = openAreaOrder(ui, orders, area.id)
            // Uma lista só abre um detalhe por vez: a da OS de área é outra, para não fechar a da OS de UH.
            val areaDetail =
                detailOf(
                    ui,
                    WorkOrdersState(adminSource, scope, admin.me.permissions, authors, tools, approve),
                    areaOrder,
                )
            val fileId = runBlocking(ui) { attachments.items.first().id }
            runBlocking(ui) { areaDetail.send({ adminSource.link(it, fileId) }) }
            awaitOn(ui) { !areaDetail.writing }
            assertEquals("Este arquivo já está vinculado a outro registro.", runBlocking(ui) { areaDetail.notice })
            val areaBlock = checkNotNull(areaDetail.block)
            runBlocking(ui) { areaBlock.open() }
            awaitOn(ui) { areaBlock.startsOn.isNotEmpty() }
            runBlocking(ui) { areaBlock.confirm() }
            awaitOn(ui) { !areaDetail.writing }
            assertEquals(
                "O bloqueio só vale para uma UH, não para uma área comum.",
                runBlocking(ui) { areaDetail.notice },
            )
            println("LiveWorkOrdersCheck: arquivo já vinculado e OS de área recusadas")

            // 6. Conclui com custos: DONE, a UH volta Suja e sem OOO; agir de novo é recusado.
            act(ui, first, WorkOrderAction.COMPLETE) {
                first.completionNotes = "Verificação ao vivo"
                first.laborCost = "12,5"
                first.partsCost = "1.234,56"
                first.thirdPartyCost = "0"
            }
            assertNull(runBlocking(ui) { first.notice }, "a conclusão falhou: ${first.notice}")
            assertEquals("DONE", status(ui, first))
            assertTrue(runBlocking(ui) { first.actions.isEmpty() })
            awaitOn(ui) { map.tileOf(roomId)?.let { it.status != RoomDisplayStatus.OUT_OF_ORDER } == true }
            awaitOn(ui) { map.tileOf(roomId)?.housekeeping == RoomDisplayStatus.DIRTY }
            val after = runBlocking { checkNotNull(admin.connection.roomsSource()).status(roomId) }
            assertNull((after.outOfOrder as? Option.Some)?.value, "a UH seguiu bloqueada")
            runBlocking(ui) { first.send({ adminSource.start(it) }) }
            awaitOn(ui) { !first.writing }
            assertEquals(
                "Esta ação não vale para a situação atual da ordem de serviço.",
                runBlocking(ui) { first.notice },
            )
            println("LiveWorkOrdersCheck: OS $number concluída, UH ${room.number} Suja e sem OOO")
            runBlocking(ui) { orders.close() }
        } catch (
            @Suppress("TooGenericExceptionCaught") failure: Throwable,
        ) {
            failed = failure
            throw failure
        } finally {
            val left = runCatching { cleanUp(admin, approve) }
            val problem =
                left.exceptionOrNull()?.let { IllegalStateException("a limpeza falhou: ${it::class.simpleName}") }
                    ?: left.getOrNull()?.takeIf { it.isNotEmpty() }?.let {
                        IllegalStateException("sobraram OS vivas ou com OOO da verificação: $it")
                    }
            if (problem != null) failed?.addSuppressed(problem)
            if (problem != null && failed == null) pendingProblem = problem
            answering.cancel()
            runBlocking(ui) {
                approvals.close()
                map.close()
            }
            folder.toFile().deleteRecursively()
        }
        pendingProblem?.let { throw it }
    }

    /** A Recepcionista abre a OS na UH [roomId]; devolve o número, já conferido. */
    private fun openAsReceptionist(
        ui: CoroutineDispatcher,
        scope: CoroutineScope,
        desk: Session,
        roomId: String,
    ): String {
        val source = checkNotNull(desk.connection.maintenanceSource())
        val permissions = desk.me.permissions
        val state =
            runBlocking(ui) {
                WorkOrdersState(
                    source,
                    scope,
                    permissions,
                    AuthorNames(source, permissions, desk.user),
                ) { it.run(null) }
            }
        try {
            val form = checkNotNull(state.form)
            runBlocking(ui) {
                form.open()
                form.chooseRoom(roomId)
                form.category = com.zeny.desktop.core.facade.WorkOrderCategory.PLUMBING
                form.description = MARKER
                form.submit()
            }
            awaitOn(ui) { !form.sending }
            assertNull(runBlocking(ui) { form.error }, "a abertura falhou: ${form.error}")
            awaitOn(ui) { state.items?.isNotEmpty() == true }
            val line = runBlocking(ui) { state.items.orEmpty().first { it.statusLabel == "Aberta" } }
            assertTrue(NUMBER.matches(line.number), "número fora do formato: ${line.number}")
            assertEquals("OPEN", line.status)
            runBlocking(ui) { state.open(line.id) }
            val detail = checkNotNull(runBlocking(ui) { state.detail })
            awaitOn(ui) { detail.version != null }
            assertTrue(runBlocking(ui) { detail.actions.isEmpty() }, "a Recepcionista recebeu ações de gestão")
            assertNull(detail.edit)
            assertNull(detail.block)
            return line.number
        } finally {
            runBlocking(ui) { state.close() }
        }
    }

    /** O id da OS [number] na lista do gestor (relida até aparecer). */
    private fun openedId(
        ui: CoroutineDispatcher,
        orders: WorkOrdersState,
        number: String,
    ): String {
        awaitOn(ui) { !orders.loading && orders.items.orEmpty().any { it.number == number } }
        return runBlocking(ui) {
            orders.items
                .orEmpty()
                .first { it.number == number }
                .id
        }
    }

    /** Abre uma OS de área pelo formulário do gestor e devolve o id dela. */
    private fun openAreaOrder(
        ui: CoroutineDispatcher,
        orders: WorkOrdersState,
        areaId: String,
    ): String {
        val form = checkNotNull(orders.form)
        runBlocking(ui) {
            form.open()
            form.chooseArea(areaId)
            form.category = com.zeny.desktop.core.facade.WorkOrderCategory.OTHER
            form.description = MARKER
            form.submit()
        }
        awaitOn(ui) { !form.sending }
        assertNull(runBlocking(ui) { form.error }, "a abertura da OS de área falhou: ${form.error}")
        return runBlocking(ui) {
            orders.items
                .orEmpty()
                .first()
                .id
        }
    }

    private fun detailOf(
        ui: CoroutineDispatcher,
        orders: WorkOrdersState,
        id: String,
    ): WorkOrderDetailState {
        runBlocking(ui) { orders.open(id) }
        val detail = checkNotNull(runBlocking(ui) { orders.detail })
        awaitOn(ui) { detail.version != null || detail.error != null }
        assertNull(runBlocking(ui) { detail.error }, "a leitura da OS falhou")
        return detail
    }

    /** [action] no [detail]: preenche o painel com [fill], confirma e espera a escrita terminar. */
    private fun act(
        ui: CoroutineDispatcher,
        detail: WorkOrderDetailState,
        action: WorkOrderAction,
        fill: () -> Unit = {},
    ) {
        runBlocking(ui) {
            detail.perform(action)
            fill()
            if (detail.panel != null) detail.confirm()
        }
        awaitOn(ui) { !detail.writing }
    }

    private fun status(
        ui: CoroutineDispatcher,
        detail: WorkOrderDetailState,
    ): String? = runBlocking(ui) { detail.version?.order?.status }

    /**
     * Conclui a OS de UH que ficou com bloqueio (iniciando ou retomando antes: concluir só vale em andamento) e cancela
     * as demais com a descrição desta verificação, ainda vivas; cada OS na sua tentativa, para uma falha não deixar as
     * outras abertas. Devolve os números que seguem vivos depois disso (OS aberta ou com OOO).
     */
    private fun cleanUp(
        admin: Session,
        approve: ApproveWorkOrder,
    ): List<String> {
        val source = checkNotNull(admin.connection.maintenanceSource())
        liveOrders(source).forEach { order ->
            runCatching {
                val blocked = (order.outOfOrderId as? Option.Some)?.value != null
                if (blocked) {
                    complete(source, order.id.toString())
                } else {
                    val current = runBlocking { source.workOrder(order.id.toString()) }
                    checkNotNull(
                        runBlocking { approve(source.cancel(current, LIVE_REASON)) },
                    ) { "cancelamento recusado" }
                }
                println("LiveWorkOrdersCheck: OS ${order.number} encerrada na limpeza")
            }.exceptionOrNull()?.let {
                println("LiveWorkOrdersCheck: OS ${order.number}: limpeza falhou (${it::class.simpleName})")
            }
        }
        return liveOrders(source).map { it.number }
    }

    private fun complete(
        source: MaintenanceSource,
        id: String,
    ) {
        var current = runBlocking { source.workOrder(id) }
        when (current.order.status) {
            "OPEN" -> current = runBlocking { source.start(current) }
            "ON_HOLD" -> current = runBlocking { source.resume(current) }
        }
        val zero = Money(BigDecimal.ZERO.setScale(2))
        runBlocking { source.complete(current, WorkOrderCompletion(null, zero, zero, zero)) }
    }

    /** As OS vivas (aberta, em andamento, em espera) com a descrição desta verificação, todas as páginas. */
    private fun liveOrders(source: MaintenanceSource): List<WorkOrderResponse> =
        LIVE_STATUSES.flatMap { status ->
            val found = mutableListOf<WorkOrderResponse>()
            var cursor: String? = null
            do {
                val page = runBlocking { source.page(WorkOrderFilter(status, null, null, null, null), cursor, 50) }
                found += page.items.filter { it.description == MARKER }
                cursor = page.nextCursor
            } while (cursor != null)
            found
        }

    /** Uma UH ativa, vaga, sem bloqueio nem alocação de hoje a amanhã. */
    private fun pickVacantFree(session: Session): RoomStatusResponse {
        val rooms = checkNotNull(session.connection.roomsSource())
        val today = runBlocking { rooms.businessDay() }.date
        val tomorrow =
            com.zeny.desktop.core.types
                .BusinessDate(today.value.plusDays(1))
        val assigned = runBlocking { session.core.reservations.assignedRoomIds(today, tomorrow) }
        val blocked = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val page = runBlocking { rooms.outOfOrderPage(OutOfOrderFilter(today, tomorrow, null), cursor) }
            blocked += page.items.map { it.roomId.toString() }
            cursor = page.nextCursor
        } while (cursor != null)
        return runBlocking { rooms.statuses() }.firstOrNull {
            it.active && it.occupancy == Occupancy.VACANT && (it.outOfOrder as? Option.Some)?.value == null &&
                it.roomId.toString() !in assigned && it.roomId.toString() !in blocked
        } ?: fail("nenhuma UH vaga, sem bloqueio e sem alocação de hoje a amanhã no ambiente")
    }

    /** Responde ao diálogo de aprovação uma vez por pedido, com o login e o PIN do aprovador. */
    private fun answerApprovals(
        scope: CoroutineScope,
        approvals: ApprovalCoordinator,
    ) = scope.launch {
        val login = env("ZENY_LIVE_APPROVER_LOGIN")
        val pin = env("ZENY_LIVE_APPROVER_PIN")
        while (isActive) {
            if (approvals.dialog?.awaitsAnswer() == true) {
                approvals.login = login
                approvals.pin = pin
                approvals.reason = LIVE_REASON
                approvals.confirm()
            }
            delay(POLL_MILLIS)
        }
    }

    private fun receptionPrefix(): String =
        if (System
                .getenv(
                    "ZENY_LIVE_RECEPTIONIST_LOGIN",
                ).isNullOrEmpty()
        ) {
            "ZENY_LIVE_VIEWER"
        } else {
            "ZENY_LIVE_RECEPTIONIST"
        }

    /** Entra pelo `CoreConnection` real com as credenciais do [prefix] (a senha nova primeiro, se houver). */
    private fun <T> withSession(
        role: String,
        prefix: String,
        block: (Session) -> T,
    ): T {
        val login = env("${prefix}_LOGIN")
        val passwords =
            listOf(
                "${prefix}_NEW_PASSWORD",
                "${prefix}_PASSWORD",
            ).mapNotNull { System.getenv(it)?.takeIf(String::isNotEmpty) }
        if (passwords.isEmpty()) fail("defina ${prefix}_PASSWORD para a verificação real")
        for (password in passwords) {
            val core = ZenyCore(url, MemorySettings())
            val connection = CoreConnection(core)
            var opened = false
            try {
                if (runCatching { runBlocking { connection.login(login, password) } }.isSuccess &&
                    connection.state.value is SessionState.Active
                ) {
                    opened = true
                    val result = block(Session(connection, core, runBlocking { connection.me() }))
                    assertIs<SessionState.Active>(connection.state.value, "a sessão de $role caiu")
                    return result
                }
            } finally {
                if (opened) runCatching { runBlocking { connection.logout() } }
                connection.close()
            }
        }
        fail("o login de $role ($prefix) foi recusado")
    }

    private fun <T> withUi(block: (CoroutineDispatcher, CoroutineScope) -> T): T =
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { ui ->
            val scope = CoroutineScope(SupervisorJob() + ui)
            try {
                block(ui, scope)
            } finally {
                scope.cancel()
            }
        }

    private fun awaitOn(
        ui: CoroutineDispatcher,
        condition: () -> Boolean,
    ) = runBlocking {
        withTimeout(TIMEOUT_MILLIS) { while (!withContext(ui) { condition() }) delay(POLL_MILLIS) }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}

private fun RoomMapState.tileOf(roomId: String) = floors.flatMap { it.second }.firstOrNull { it.roomId == roomId }

/** O diálogo aberto, sem pedido em voo, sem recusa e sem PIN digitado. */
private fun ApprovalDialogModel.awaitsAnswer() = !busy && message == null && pin.isEmpty()
