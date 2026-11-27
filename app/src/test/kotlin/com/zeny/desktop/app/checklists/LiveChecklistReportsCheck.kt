package com.zeny.desktop.app.checklists

import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.AttachmentIntent
import com.zeny.desktop.core.facade.ChecklistAnswer
import com.zeny.desktop.core.facade.ChecklistCheck
import com.zeny.desktop.core.facade.ChecklistCompletion
import com.zeny.desktop.core.facade.ExecutionStatus
import com.zeny.desktop.core.facade.FailedItem
import com.zeny.desktop.core.facade.LocationHistoryEntry
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.facade.PhotoUpload
import com.zeny.desktop.core.facade.ReportPeriod
import com.zeny.desktop.core.facade.TemplateCompliance
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse.Status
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
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val REPORTS_TIMEOUT_MILLIS = 30_000L
private const val REPORTS_POLL_MILLIS = 50L
private const val SEED_TEMPLATE = "Vistoria da UH"
private const val BED_KEY = "bed"
private const val DAMAGE_KEY = "damage_note"
private const val PHOTO_KEY = "photo"
private const val REPORTS_PHOTO_SIDE = 16
private const val MAX_HISTORY_PAGES = 40
private const val PERIOD_DAYS_BEFORE = 29L
private const val YEARS_BACK = 1L

/**
 * Verificação ao vivo dos relatórios de checklist (E04), com a sessão real da Governanta (`ZENY_LIVE_HOUSEKEEPER_*`)
 * sobre o `CoreConnection` e o `ChecklistReportsState` real, numa thread só, como na UI.
 *
 * 1. a Governanta conclui duas avulsas do modelo "Vistoria da UH" (do seed) com a UH como sujeito
 *    (`ChecklistsFacade.start(templateId, roomId)`): uma com `bed = NOT_OK` e a descrição do dano, outra com
 *    `bed = OK`;
 * 2. pela aba, no período que cobre hoje, a conformidade do modelo, os itens mais reprovados e o histórico da UH
 *    mostram exatamente os números que a fachada lê direto da API no mesmo período; a conformidade do modelo e o
 *    `bed` crescem exatamente pelas duas conclusões, e o histórico traz as duas, concluídas, com o executor pelo nome
 *    (critério 1);
 * 3. um período de um ano atrás mostra os três estados vazios (critério 2).
 *
 * Pulada sem o opt-in `ZENY_LIVE_HOUSEKEEPING=1`; com ele, a falta de credencial, do modelo publicado ou de UH
 * **falha**. Credenciais só do ambiente, nunca impressas; na saída, só ids e contagens. As execuções abertas são
 * concluídas também na falha. Comando, só num subshell: `(set -a; . <arquivo>; set +a; ZENY_LIVE_HOUSEKEEPING=1
 * ./gradlew :app:test --tests '*LiveChecklistReportsCheck' --rerun)`
 */
class LiveChecklistReportsCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private class Session(
        val core: ZenyCore,
        val source: ChecklistsSource,
        val me: Me,
        val ui: CoroutineDispatcher,
        val scope: CoroutineScope,
    )

    /** O que a fachada lê direto da API num período, para comparar com a tela. */
    private class Direct(
        val compliance: List<TemplateCompliance>,
        val failed: List<FailedItem>,
        val history: List<LocationHistoryEntry>,
    )

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(
            System.getenv("ZENY_LIVE_HOUSEKEEPING") == "1",
            "sem ZENY_LIVE_HOUSEKEEPING=1: verificação real pulada",
        )
    }

    @Test
    fun reportsShowTheApiNumbersAfterTwoRoomExecutions() =
        withSession { session ->
            val templateId = seedTemplateId(session)
            val room = runBlocking { session.source.rooms() }.firstOrNull() ?: fail("nenhuma UH ativa no ambiente")
            val period = currentPeriod(session)
            val before = direct(session, room, period)

            val failedId = completeOnTheRoom(session, templateId, room, bedOk = false)
            val okId = completeOnTheRoom(session, templateId, room, bedOk = true)

            val state = openedReports(session)
            applyOn(session, state, period)
            val index = runBlocking(session.ui) { state.rooms }.indexOfFirst { it.id == room.id }
            assertTrue(index >= 0, "a UH escolhida não está entre as da aba")
            runBlocking(session.ui) { state.selectRoom(index) }
            awaitOn(session.ui) { !state.history.loading }
            loadAllHistory(session, state)
            val after = direct(session, room, period)
            try {
                assertScreenIsTheApi(session, state, after)
                assertGrowthOfTwo(templateId, before, after)
                val mine =
                    runBlocking(session.ui) { state.history.lines }
                        .filter { it.executionId == failedId || it.executionId == okId }
                assertEquals(2, mine.size, "o histórico da UH não traz as duas avulsas uma vez cada")
                mine.forEach {
                    assertEquals(ChecklistText.situation(ExecutionStatus.COMPLETED), it.situation)
                    assertEquals(session.me.name, it.executor, "o executor não é o nome da Governanta")
                }
                assertEquals("0%", mine.single { it.executionId == failedId }.rate, "a avulsa reprovada não é 0%")
                assertEquals("100%", mine.single { it.executionId == okId }.rate, "a avulsa aprovada não é 100%")
                println(
                    "LiveChecklistReportsCheck: avulsas $failedId e $okId na UH ${room.id}; " +
                        "${after.compliance.size} modelos, ${after.failed.size} itens, " +
                        "${after.history.size} no histórico",
                )
            } finally {
                runBlocking(session.ui) { state.close() }
            }
        }

    @Test
    fun aPeriodWithoutExecutionsShowsTheEmptyStates() =
        withSession { session ->
            val room = runBlocking { session.source.rooms() }.firstOrNull() ?: fail("nenhuma UH ativa no ambiente")
            val today = today(session)
            val old =
                ReportPeriod(
                    BusinessDate(today.minusYears(YEARS_BACK).minusDays(PERIOD_DAYS_BEFORE)),
                    BusinessDate(today.minusYears(YEARS_BACK)),
                )
            val state = openedReports(session)
            try {
                runBlocking(session.ui) { state.selectRoom(state.rooms.indexOfFirst { it.id == room.id }) }
                awaitOn(session.ui) { !state.history.loading }
                applyOn(session, state, old)
                awaitOn(session.ui) { !state.history.loading }
                val direct = direct(session, room, old)
                assertTrue(direct.compliance.isEmpty(), "a API tem execuções concluídas há um ano: o período não serve")
                assertTrue(runBlocking(session.ui) { state.compliance.empty }, "a conformidade não mostra o vazio")
                assertTrue(runBlocking(session.ui) { state.failed.empty }, "os itens reprovados não mostram o vazio")
                assertTrue(runBlocking(session.ui) { state.history.empty }, "o histórico da UH não mostra o vazio")
                assertNull(runBlocking(session.ui) { state.message }, "o período antigo foi recusado")
                println("LiveChecklistReportsCheck: período ${old.from}..${old.to} vazio nos três relatórios")
            } finally {
                runBlocking(session.ui) { state.close() }
            }
        }

    private fun assertScreenIsTheApi(
        session: Session,
        state: ChecklistReportsState,
        api: Direct,
    ) = runBlocking(session.ui) {
        assertNull(state.compliance.error, "a conformidade falhou")
        assertNull(state.failed.error, "os itens reprovados falharam")
        assertNull(state.history.error, "o histórico falhou")
        assertEquals(
            api.compliance.map {
                listOf(it.templateName, "${it.executions}", "${it.ok}", "${it.notOk}", "${it.notApplicable}") +
                    ChecklistText.rate(it.rate)
            },
            state.compliance.lines.map {
                listOf(
                    it.template,
                    it.executions,
                    it.ok,
                    it.notOk,
                    it.notApplicable,
                    it.rate,
                )
            },
            "a conformidade na tela não é a da API",
        )
        assertEquals(
            api.failed.map { listOf(it.itemLabel, it.templateName, "${it.notOk}", ChecklistText.rate(it.failureRate)) },
            state.failed.lines.map { listOf(it.item, it.template, it.failures, it.rate) },
            "os itens reprovados na tela não são os da API",
        )
        assertEquals(
            api.history.map {
                listOf(it.executionId, it.templateName, ChecklistText.situation(it.status), ChecklistText.rate(it.rate))
            },
            state.history.lines.map { listOf(it.executionId, it.template, it.situation, it.rate) },
            "o histórico na tela não é o da API",
        )
    }

    /** As duas conclusões, uma reprovando a cama e outra aprovando: +2 execuções, +1 OK, +1 NÃO OK no modelo. */
    private fun assertGrowthOfTwo(
        templateId: String,
        before: Direct,
        after: Direct,
    ) {
        fun counts(rows: List<TemplateCompliance>) =
            rows.singleOrNull { it.templateId == templateId }?.let {
                listOf(it.executions, it.ok, it.notOk, it.notApplicable, it.evaluated)
            } ?: listOf(0L, 0L, 0L, 0L, 0L)
        assertEquals(
            counts(before.compliance).zip(listOf(2L, 1L, 1L, 0L, 2L)) { a, b -> a + b },
            counts(after.compliance),
            "a conformidade do modelo não cresceu exatamente pelas duas conclusões",
        )

        fun bedFailures(rows: List<FailedItem>) =
            rows.singleOrNull { it.templateId == templateId && it.itemKey == BED_KEY }?.notOk ?: 0L
        assertEquals(bedFailures(before.failed) + 1, bedFailures(after.failed), "o bed não ganhou a reprovação")
    }

    /** Inicia a avulsa com a UH como sujeito, responde, conclui e devolve o id; a aberta é concluída na falha. */
    private fun completeOnTheRoom(
        session: Session,
        templateId: String,
        room: RoomChoice,
        bedOk: Boolean,
    ): String =
        runBlocking {
            val started = session.core.checklists.start(templateId, room.id)
            val id =
                started.detail.execution.id
                    .toString()
            try {
                val photo =
                    session.source.uploadPhoto(
                        PhotoUpload(reportPhoto(), "png"),
                        AttachmentIntent().clientFileId,
                    )
                val answers =
                    if (bedOk) {
                        listOf(ChecklistAnswer(BED_KEY, check = ChecklistCheck.OK))
                    } else {
                        listOf(
                            ChecklistAnswer(BED_KEY, check = ChecklistCheck.NOT_OK),
                            ChecklistAnswer(DAMAGE_KEY, text = "Mancha no lençol (verificação ao vivo)"),
                        )
                    } + ChecklistAnswer(PHOTO_KEY, photoFileId = photo)
                session.source.replaceAnswers(started, answers)
                val outcome = session.source.complete(id)
                assertIs<ChecklistCompletion.Completed>(outcome, "a avulsa $id não concluiu")
            } finally {
                completeLeftover(session, id)
            }
            println("LiveChecklistReportsCheck: avulsa $id concluída na UH (bed ${if (bedOk) "OK" else "NOT_OK"})")
            id
        }

    /** Se a [id] seguiu em andamento (falha no meio), conclui com a cama OK e a foto, para não acumular. */
    private suspend fun completeLeftover(
        session: Session,
        id: String,
    ) {
        val current = runCatching { session.source.execution(id) }.getOrNull() ?: return
        if (current.detail.execution.status == Status.COMPLETED) return
        runCatching {
            val fileId = session.source.uploadPhoto(PhotoUpload(reportPhoto(), "png"), AttachmentIntent().clientFileId)
            session.source.replaceAnswers(
                current,
                listOf(
                    ChecklistAnswer(BED_KEY, check = ChecklistCheck.OK),
                    ChecklistAnswer(PHOTO_KEY, photoFileId = fileId),
                ),
            )
            session.source.complete(id)
            println("LiveChecklistReportsCheck: execução $id concluída na limpeza")
        }
    }

    private fun seedTemplateId(session: Session): String =
        runBlocking { session.source.activeTemplates() }
            .firstOrNull { it.name == SEED_TEMPLATE }
            ?.id
            ?.toString() ?: fail("o modelo \"$SEED_TEMPLATE\" publicado não está no ambiente: rode o seed")

    /** A data de hoje no fuso do hotel, ou a operacional se ela estiver adiante (o dia pode não ter sido fechado). */
    private fun today(session: Session): LocalDate {
        val day = runBlocking { session.source.businessDay() }
        val calendar = day.zone?.let { LocalDate.now(it) } ?: day.date.value
        return maxOf(calendar, day.date.value)
    }

    /** Os 30 dias que terminam hoje: as conclusões de agora entram no período, mesmo com o dia ainda aberto. */
    private fun currentPeriod(session: Session): ReportPeriod {
        val today = today(session)
        return ReportPeriod(BusinessDate(today.minusDays(PERIOD_DAYS_BEFORE)), BusinessDate(today))
    }

    private fun direct(
        session: Session,
        room: RoomChoice,
        period: ReportPeriod,
    ): Direct =
        runBlocking {
            val reports = session.core.checklistReports
            val history = mutableListOf<LocationHistoryEntry>()
            var cursor: String? = null
            var pages = 0
            do {
                val page = reports.locationHistory(room.id, period, cursor)
                history += page.items
                cursor = page.nextCursor
                pages++
            } while (cursor != null && pages < MAX_HISTORY_PAGES)
            Direct(reports.compliance(period), reports.failedItems(period), history)
        }

    /** A aba aberta pela primeira vez (período padrão) e as UHs lidas. */
    private fun openedReports(session: Session): ChecklistReportsState {
        val state =
            runBlocking(session.ui) {
                val user = SessionUser(session.me.userId, session.me.name)
                val authors = AuthorNames(session.source, session.me.permissions, user)
                ChecklistReportsState(session.source, session.scope, session.me.permissions, authors)
            }
        assertTrue(state.offered, "a Governanta não tem checklists.reports.read")
        assertTrue(state.canChooseRoom, "a Governanta não tem rooms.status.read")
        runBlocking(session.ui) { state.open() }
        awaitOn(session.ui) {
            !state.compliance.loading && !state.failed.loading && !state.roomsLoading
        }
        assertNull(runBlocking(session.ui) { state.roomsError }, "a leitura das UHs falhou")
        return state
    }

    /** Digita o [period] em "De" e "Até" e aplica; espera os relatórios. */
    private fun applyOn(
        session: Session,
        state: ChecklistReportsState,
        period: ReportPeriod,
    ) {
        runBlocking(session.ui) {
            state.from = DateInput.format(checkNotNull(period.from))
            state.to = DateInput.format(checkNotNull(period.to))
            state.apply()
            assertNull(state.fromError, "o De foi recusado")
            assertNull(state.toError, "o Até foi recusado")
        }
        awaitOn(session.ui) { !state.compliance.loading && !state.failed.loading && !state.history.loading }
    }

    private fun loadAllHistory(
        session: Session,
        state: ChecklistReportsState,
    ) {
        var pages = 1
        while (runBlocking(session.ui) { state.historyHasMore } && pages < MAX_HISTORY_PAGES) {
            runBlocking(session.ui) { state.loadMoreHistory() }
            awaitOn(session.ui) { !state.history.loading }
            pages++
        }
    }

    private fun withSession(block: (Session) -> Unit) {
        val core = ZenyCore(url, MemorySettings())
        val connection = CoreConnection(core)
        try {
            runBlocking {
                connection.login(env("ZENY_LIVE_HOUSEKEEPER_LOGIN"), env("ZENY_LIVE_HOUSEKEEPER_PASSWORD"))
            }
            val me = runBlocking { connection.me() }
            Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { ui ->
                val scope = CoroutineScope(SupervisorJob() + ui)
                try {
                    block(Session(core, connection.checklistsSource(), me, ui, scope))
                } finally {
                    scope.cancel()
                }
            }
            assertIs<SessionState.Active>(connection.state.value, "a sessão da Governanta caiu")
        } finally {
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    private fun awaitOn(
        ui: CoroutineDispatcher,
        condition: () -> Boolean,
    ) = runBlocking {
        withTimeout(REPORTS_TIMEOUT_MILLIS) { while (!withContext(ui) { condition() }) delay(REPORTS_POLL_MILLIS) }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}

/** Um PNG pequeno, gerado em memória, para a foto obrigatória do modelo do seed. */
private fun reportPhoto(): ByteArray {
    val image = BufferedImage(REPORTS_PHOTO_SIDE, REPORTS_PHOTO_SIDE, BufferedImage.TYPE_INT_RGB)
    for (x in 0 until REPORTS_PHOTO_SIDE) for (y in 0 until REPORTS_PHOTO_SIDE) image.setRGB(x, y, (x * 8) shl 8 or y)
    return ByteArrayOutputStream().use { out ->
        check(ImageIO.write(image, "png", out)) { "sem codificador PNG" }
        out.toByteArray()
    }
}
