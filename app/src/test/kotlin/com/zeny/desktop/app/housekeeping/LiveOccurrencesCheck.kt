package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.DamageReport
import com.zeny.desktop.core.facade.DamageRequest
import com.zeny.desktop.core.facade.LostAndFoundItem
import com.zeny.desktop.core.facade.LostAndFoundRequest
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.sdk.model.FolioResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse.Occupancy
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
import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val WAIT_MILLIS = 30_000L
private const val POLL_MILLIS = 25L
private const val REPORT = "housekeeping.occurrences.report"
private const val LF_MANAGE = "housekeeping.lostfound.manage"
private const val DM_MANAGE = "housekeeping.damages.manage"
private const val NOT_EXPIRED = "O prazo de guarda deste achado ainda não terminou."
private const val NOT_REVIEWED = "O dano precisa ser revisado antes desta ação."
private const val FINAL_AMOUNT = "12,34"
private val FINAL_VALUE = BigDecimal("12.34")

/** A porta real das ocorrências, guardando o último registro que a tela fez (o id para os passos seguintes). */
private class CapturingSource(
    private val real: OccurrencesSource,
) : OccurrencesSource by real {
    @Volatile
    var lastItem: LostAndFoundItem? = null

    @Volatile
    var lastDamage: DamageReport? = null

    override suspend fun register(input: LostAndFoundRequest): LostAndFoundItem =
        real.register(input).also { lastItem = it }

    override suspend fun registerDamage(input: DamageRequest): DamageReport =
        real.registerDamage(input).also { lastDamage = it }
}

/** Uma sessão real; nada no `toString` além do papel. */
private class LiveSession(
    val role: String,
    val core: ZenyCore,
    val connection: CoreConnection,
    val permissions: Set<String>,
) {
    val source = CapturingSource(connection.occurrencesSource())

    override fun toString() = "LiveSession($role)"
}

/**
 * Verificação ao vivo dos achados e perdidos e dos danos (M6 E11), com sessões reais sobre o `CoreConnection` e os
 * estados reais numa thread só, como na UI:
 *
 * 1. a Governanta (`ZENY_LIVE_HOUSEKEEPER_*`) registra pela tela um achado numa UH: ele entra na lista "Guardado";
 *    descartar antes do prazo mostra `HOUSEKEEPING_LOST_FOUND_NOT_EXPIRED` em pt-BR e nada muda (critério 1);
 * 2. a Recepcionista (`ZENY_LIVE_RECEPTIONIST_*`, se definida, ou `ZENY_LIVE_VIEWER_*`) devolve um achado com "a
 *    quem": a leitura dela traz o "a quem"; a da Governanta, como a fachada o devolve, só se ela gerir os achados
 *    (critério 2; o ambiente não tem um perfil só de registro, e o servidor dá `housekeeping.lostfound.manage` à
 *    Governanta);
 * 3. a Governanta registra pela tela um dano numa UH ocupada do seed (o servidor vincula a reserva hospedada); a
 *    Recepcionista o revisa com valor e código de lançamento e cobra numa conta aberta da reserva: o lançamento
 *    aparece na conta lida pela `FoliosFacade` em outra sessão da Recepcionista (critério 3);
 * 4. cobrar um dano não revisado mostra `HOUSEKEEPING_DAMAGE_NOT_REVIEWED` em pt-BR; dispensar pela tela grava o
 *    motivo, e nenhum lançamento novo aparece nas contas da reserva (critério 4).
 *
 * Os textos levam um carimbo de tempo (um registro novo por execução; não depende do achado nem do dano do seed) e
 * ficam no ambiente, com o lançamento da cobrança (o servidor não os apaga). Pulada sem o opt-in
 * `ZENY_LIVE_HOUSEKEEPING=1` (checado antes de ler qualquer credencial); com ele, a falta de credencial, de UH
 * ocupada com reserva vinculada, de conta aberta ou de código de lançamento **falha** com "rode o seed". Credenciais
 * só do ambiente, nunca impressas; na saída, só contagens e situações. Comando, só num subshell:
 * `(set -a; . <arquivo 600>; set +a; ZENY_LIVE_HOUSEKEEPING=1 ./gradlew :app:test --tests '*LiveOccurrencesCheck'
 * --rerun)`
 */
class LiveOccurrencesCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }
    private val stamp = System.currentTimeMillis().toString()

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(
            System.getenv("ZENY_LIVE_HOUSEKEEPING") == "1",
            "sem ZENY_LIVE_HOUSEKEEPING=1: verificação real pulada",
        )
    }

    @Test
    fun registeredItemIsStoredAndDiscardBeforeExpiryChangesNothing() =
        withGoverness { governess ->
            assertTrue(REPORT in governess.permissions, "a Governanta sem $REPORT")
            if (LF_MANAGE !in governess.permissions) fail("a Governanta sem $LF_MANAGE (modelo do servidor)")
            withUi { ui, scope ->
                val state = runBlocking(ui) { LostAndFoundState(governess.source, scope, governess.permissions) }
                try {
                    awaitOn(ui) { state.items != null && !state.loading }
                    val form = assertNotNull(state.register)
                    runBlocking(ui) { form.open() }
                    awaitOn(ui) { !form.loading }
                    val room = runBlocking(ui) { form.rooms.firstOrNull() } ?: fail("nenhuma UH: rode o seed")
                    runBlocking(ui) {
                        form.chooseRoom(room.id)
                        form.description = "Achado ao vivo $stamp"
                        form.submit()
                    }
                    awaitOn(ui) { !form.sending }
                    assertNull(runBlocking(ui) { form.error }, "o registro foi recusado")
                    val created = assertNotNull(governess.source.lastItem)
                    val line = runBlocking(ui) { state.items?.firstOrNull { it.id == created.id } }
                    assertEquals("Guardado", assertNotNull(line, "o achado não entrou na lista").status)

                    runBlocking(ui) { state.open(created.id) }
                    awaitOn(ui) { state.actions.isNotEmpty() || state.detailError != null }
                    assertNull(runBlocking(ui) { state.detailError }, "a leitura do achado falhou")
                    runBlocking(ui) {
                        state.startAction(LostAndFoundAction.DISCARD)
                        state.actionText = "Descarte antes do prazo, teste ao vivo $stamp"
                        state.confirm()
                    }
                    awaitOn(ui) { !state.writing && state.notice != null }
                    assertEquals(NOT_EXPIRED, runBlocking(ui) { state.notice })

                    val after = runBlocking { governess.core.lostAndFound.item(created.id) }
                    assertEquals("STORED", after.status, "o descarte recusado mudou o achado")
                    assertNull(after.disposalReason)
                    assertEquals(created.version, after.version, "a versão mudou com a recusa")
                    println("LiveOccurrencesCheck: achado registrado STORED; descarte antes do prazo recusado")
                } finally {
                    runBlocking(ui) { state.close() }
                }
            }
        }

    @Test
    fun returnRecordsToWhomAndOnlyManagersReadIt() =
        withGoverness { governess ->
            withDesk { desk ->
                if (LF_MANAGE !in desk.permissions) fail("a Recepcionista sem $LF_MANAGE (modelo do servidor)")
                val room = anyRoom(desk)
                val item =
                    runBlocking {
                        governess.core.lostAndFound.register(
                            LostAndFoundRequest(room, null, "Achado para devolver $stamp", null),
                        )
                    }
                val receiver = "Recebedor ao vivo $stamp"
                withUi { ui, scope ->
                    val state = runBlocking(ui) { LostAndFoundState(desk.source, scope, desk.permissions) }
                    try {
                        awaitOn(ui) { state.items != null && !state.loading }
                        assertTrue(
                            runBlocking(ui) { state.items.orEmpty().any { it.id == item.id } },
                            "o achado novo não está na primeira página da Recepcionista",
                        )
                        runBlocking(ui) { state.open(item.id) }
                        awaitOn(ui) { state.actions.isNotEmpty() || state.detailError != null }
                        assertNull(runBlocking(ui) { state.detailError }, "a leitura do achado falhou")
                        runBlocking(ui) {
                            state.startAction(LostAndFoundAction.RETURN)
                            state.actionText = receiver
                            state.confirm()
                        }
                        awaitOn(ui) { !state.writing }
                        assertNull(runBlocking(ui) { state.notice }, "a devolução foi recusada")
                        assertEquals("Devolvido", runBlocking(ui) { state.items?.first { it.id == item.id }?.status })
                    } finally {
                        runBlocking(ui) { state.close() }
                    }
                }
                val forDesk = runBlocking { desk.core.lostAndFound.item(item.id) }
                assertEquals("RETURNED", forDesk.status)
                assertEquals(receiver, forDesk.returnedTo, "a quem não ficou gravado para quem gere")
                val forGoverness = runBlocking { governess.core.lostAndFound.item(item.id) }
                if (LF_MANAGE in governess.permissions) {
                    assertEquals(receiver, forGoverness.returnedTo)
                } else {
                    assertNull(forGoverness.returnedTo, "o a quem chegou a quem só registra")
                }
                val seen = if (forGoverness.returnedTo == null) "oculto" else "visível"
                println("LiveOccurrencesCheck: devolvido; a quem visível à Recepcionista e $seen à Governanta")
            }
        }

    @Test
    fun damageOnAnOccupiedRoomIsReviewedChargedAndLandsOnTheFolio() =
        withGoverness { governess ->
            withDesk { desk ->
                if (DM_MANAGE !in desk.permissions) fail("a Recepcionista sem $DM_MANAGE (modelo do servidor)")
                val damage = registerOnAnOccupiedRoomByTheScreen(governess, desk)
                val reservationId = assertNotNull(damage.reservationId)
                withUi { ui, scope ->
                    val state = runBlocking(ui) { DamageReportsState(desk.source, scope, desk.permissions) }
                    try {
                        awaitOn(ui) { state.items != null && !state.loading }
                        openWithVersion(ui, state, damage.id)
                        runBlocking(ui) { state.startAction(DamageAction.REVIEW) }
                        awaitOn(ui) { !state.review.loading }
                        val code =
                            runBlocking(ui) { state.review.codes.firstOrNull() }
                                ?: fail("nenhum código de lançamento ativo CHARGE ou PENALTY: rode o seed")
                        runBlocking(ui) {
                            state.review.amount = FINAL_AMOUNT
                            state.review.chooseCode(code.id)
                            state.confirm()
                        }
                        awaitOn(ui) { !state.writing }
                        assertNull(runBlocking(ui) { state.notice }, "a revisão foi recusada")
                        assertEquals("Revisado", runBlocking(ui) { state.items?.first { it.id == damage.id }?.status })

                        awaitOn(ui) { DamageAction.CHARGE in state.actions }
                        runBlocking(ui) { state.startAction(DamageAction.CHARGE) }
                        awaitOn(ui) { !state.charge.loading }
                        val folio =
                            runBlocking(ui) { state.charge.folios.firstOrNull() }
                                ?: fail("a reserva vinculada sem conta aberta: rode o seed")
                        runBlocking(ui) { state.charge.chooseFolio(folio.id) }
                        val summary = runBlocking(ui) { state.charge.summary }
                        assertTrue(summary.any { "12,34" in it }, "a confirmação sem o valor")
                        assertTrue(summary.any { folio.label in it }, "a confirmação sem a conta")
                        runBlocking(ui) { state.confirm() }
                        awaitOn(ui) { !state.writing }
                        assertNull(runBlocking(ui) { state.notice }, "a cobrança foi recusada")
                        assertEquals("Cobrado", runBlocking(ui) { state.items?.first { it.id == damage.id }?.status })
                    } finally {
                        runBlocking(ui) { state.close() }
                    }
                }
                // Outra sessão da Recepcionista lê o dano e a conta pela `FoliosFacade`.
                withDesk { other ->
                    val charged = runBlocking { other.core.damages.damage(damage.id) }
                    assertEquals("CHARGED", charged.status)
                    assertEquals(reservationId, charged.reservationId)
                    val folioId = assertNotNull(charged.folioId, "o dano cobrado sem a conta")
                    val postingId = assertNotNull(charged.postingId, "o dano cobrado sem o lançamento")
                    val postings = runBlocking { other.core.folios.postings(folioId) }
                    val posting = postings.firstOrNull { it.id.toString() == postingId }
                    assertNotNull(posting, "o lançamento não aparece na conta lida em outra sessão")
                    assertEquals(0, BigDecimal(posting.amount).compareTo(FINAL_VALUE), "o valor lançado difere")
                    assertEquals(charged.transactionCodeId, posting.transactionCodeId.toString())
                    println("LiveOccurrencesCheck: dano revisado e cobrado; lançamento lido na conta em outra sessão")
                }
            }
        }

    @Test
    fun chargeBeforeReviewIsRefusedAndWaiveRecordsTheReasonWithoutPosting() =
        withGoverness { governess ->
            withDesk { desk ->
                if (DM_MANAGE !in desk.permissions) fail("a Recepcionista sem $DM_MANAGE (modelo do servidor)")
                val damage = registerOnAnOccupiedRoom(governess, desk, "Dano para dispensar $stamp")
                val reservationId = assertNotNull(damage.reservationId)
                val folio =
                    runBlocking { desk.core.folios.reservationFolios(reservationId) }
                        .firstOrNull { it.status == FolioResponse.Status.OPEN }
                        ?: fail("a reserva vinculada sem conta aberta: rode o seed")
                val version = assertNotNull(damage.version)
                val refusal =
                    runCatching { runBlocking { desk.core.damages.charge(damage.id, version, folio.id.toString()) } }
                        .exceptionOrNull()
                val problem = assertIs<ApiError.Problem>(refusal, "cobrar sem revisar não foi recusado")
                assertEquals("HOUSEKEEPING_DAMAGE_NOT_REVIEWED", problem.code)
                assertEquals(NOT_REVIEWED, problem.userMessage)
                val before = postingIds(desk, reservationId)

                val reason = "Dispensa ao vivo $stamp"
                withUi { ui, scope ->
                    val state = runBlocking(ui) { DamageReportsState(desk.source, scope, desk.permissions) }
                    try {
                        awaitOn(ui) { state.items != null && !state.loading }
                        openWithVersion(ui, state, damage.id)
                        runBlocking(ui) { state.startAction(DamageAction.WAIVE) }
                        assertTrue(runBlocking(ui) { OccurrenceText.RECORDED_WARNING in state.waive.warnings })
                        runBlocking(ui) {
                            state.waive.reason = reason
                            state.confirm()
                        }
                        awaitOn(ui) { !state.writing }
                        assertNull(runBlocking(ui) { state.notice }, "a dispensa foi recusada")
                        val status = runBlocking(ui) { state.items?.first { it.id == damage.id }?.status }
                        assertEquals("Dispensado", status)
                    } finally {
                        runBlocking(ui) { state.close() }
                    }
                }
                val waived = runBlocking { desk.core.damages.damage(damage.id) }
                assertEquals("WAIVED", waived.status)
                assertEquals(reason, waived.waiverReason, "o motivo não ficou gravado")
                assertNull(waived.folioId)
                assertNull(waived.postingId)
                assertEquals(before, postingIds(desk, reservationId), "a dispensa lançou na conta")
                println("LiveOccurrencesCheck: cobrança sem revisão recusada; dispensa gravada sem lançamento")
            }
        }

    /** Registra pela tela da Governanta um dano numa UH ocupada; a leitura de quem gere traz o vínculo. */
    private fun registerOnAnOccupiedRoomByTheScreen(
        governess: LiveSession,
        desk: LiveSession,
    ): DamageReport {
        val occupied = occupiedRooms(desk)
        for (room in occupied) {
            withUi { ui, scope ->
                val state = runBlocking(ui) { DamageReportsState(governess.source, scope, governess.permissions) }
                try {
                    val form = assertNotNull(state.register, "a Governanta sem $REPORT")
                    runBlocking(ui) { form.open() }
                    awaitOn(ui) { !form.loading }
                    runBlocking(ui) {
                        form.chooseRoom(room)
                        form.description = "Dano ao vivo $stamp"
                        form.cost = "10,00"
                        form.submit()
                    }
                    awaitOn(ui) { !form.sending }
                    assertNull(runBlocking(ui) { form.error }, "o registro do dano foi recusado")
                } finally {
                    runBlocking(ui) { state.close() }
                }
            }
            val created = assertNotNull(governess.source.lastDamage)
            if (DM_MANAGE !in governess.permissions) assertNull(created.reservationId, "o vínculo a quem não gere")
            val managed = runBlocking { desk.core.damages.damage(created.id) }
            if (managed.reservationId != null) return managed
        }
        fail("nenhuma UH ocupada com reserva hospedada vinculada ao dano: rode o seed")
    }

    /** Registra pela fachada um dano numa UH ocupada; devolve a leitura de quem gere (com a versão e o vínculo). */
    private fun registerOnAnOccupiedRoom(
        governess: LiveSession,
        desk: LiveSession,
        description: String,
    ): DamageReport {
        for (room in occupiedRooms(desk)) {
            val created =
                runBlocking { governess.core.damages.register(DamageRequest(room, null, description, null)) }
            val managed = runBlocking { desk.core.damages.damage(created.id) }
            if (managed.reservationId != null) return managed
        }
        fail("nenhuma UH ocupada com reserva hospedada vinculada ao dano: rode o seed")
    }

    private fun occupiedRooms(desk: LiveSession): List<String> =
        runBlocking { desk.core.rooms.statuses() }
            .filter { it.active && it.occupancy == Occupancy.OCCUPIED }
            .map { it.roomId.toString() }
            .ifEmpty { fail("nenhuma UH ocupada: rode o seed") }

    private fun anyRoom(desk: LiveSession): String =
        runBlocking { desk.core.rooms.statuses() }.firstOrNull { it.active }?.roomId?.toString()
            ?: fail("nenhuma UH: rode o seed")

    private fun postingIds(
        session: LiveSession,
        reservationId: String,
    ): Set<String> =
        runBlocking {
            session.core.folios
                .reservationFolios(reservationId)
                .flatMap { session.core.folios.postings(it.id.toString()) }
                .map { it.id.toString() }
                .toSet()
        }

    private fun openWithVersion(
        ui: CoroutineDispatcher,
        state: DamageReportsState,
        id: String,
    ) {
        runBlocking(ui) { state.refresh() }
        awaitOn(ui) { !state.loading && state.items.orEmpty().any { it.id == id } }
        runBlocking(ui) { state.open(id) }
        awaitOn(ui) { state.actions.isNotEmpty() || state.detailError != null }
        assertNull(runBlocking(ui) { state.detailError }, "a leitura do dano falhou")
    }

    private fun withGoverness(block: (LiveSession) -> Unit) =
        withSession("a Governanta", "ZENY_LIVE_HOUSEKEEPER", block)

    /** A Recepcionista: `ZENY_LIVE_RECEPTIONIST_*`, se definido, ou `ZENY_LIVE_VIEWER_*`. */
    private fun withDesk(block: (LiveSession) -> Unit) {
        val receptionist = !System.getenv("ZENY_LIVE_RECEPTIONIST_LOGIN").isNullOrEmpty()
        withSession("a Recepcionista", if (receptionist) "ZENY_LIVE_RECEPTIONIST" else "ZENY_LIVE_VIEWER", block)
    }

    /** Entra pelo `CoreConnection` real com as credenciais do [prefix] (a senha nova, se houver). */
    private fun withSession(
        role: String,
        prefix: String,
        block: (LiveSession) -> Unit,
    ) {
        val login = env("${prefix}_LOGIN")
        val passwords =
            listOf("${prefix}_NEW_PASSWORD", "${prefix}_PASSWORD")
                .mapNotNull { System.getenv(it)?.takeIf(String::isNotEmpty) }
        if (passwords.isEmpty()) fail("defina ${prefix}_PASSWORD para a verificação real")
        var session: LiveSession? = null
        for (password in passwords) {
            val core = ZenyCore(url, MemorySettings())
            val candidate = CoreConnection(core)
            if (runCatching { runBlocking { candidate.login(login, password) } }.isSuccess &&
                candidate.state.value is SessionState.Active
            ) {
                session = LiveSession(role, core, candidate, runBlocking { candidate.me() }.permissions)
                break
            }
            candidate.close()
        }
        val active = session ?: fail("o login de $role ($prefix) foi recusado")
        try {
            block(active)
            assertIs<SessionState.Active>(active.connection.state.value, "a sessão de $role caiu")
        } finally {
            runCatching { runBlocking { active.connection.logout() } }
            active.connection.close()
        }
    }

    private fun withUi(block: (CoroutineDispatcher, CoroutineScope) -> Unit) =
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
        withTimeout(WAIT_MILLIS) { while (!withContext(ui) { condition() }) delay(POLL_MILLIS) }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
