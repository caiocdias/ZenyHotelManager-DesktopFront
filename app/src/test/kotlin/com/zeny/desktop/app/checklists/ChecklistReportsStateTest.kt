package com.zeny.desktop.app.checklists

import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.app.rooms.userNamesOf
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ExecutionStatus
import com.zeny.desktop.core.facade.FailedItem
import com.zeny.desktop.core.facade.LocationHistoryEntry
import com.zeny.desktop.core.facade.ReportPeriod
import com.zeny.desktop.core.facade.TemplateCompliance
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal const val REPORTS_READ = "checklists.reports.read"
internal const val ROOMS_READ = "rooms.status.read"

/** A Gerente nos relatórios: lê os relatórios, as UHs e os nomes. */
internal val REPORTER = setOf(EXECUTIONS_READ, REPORTS_READ, ROOMS_READ, USERS_READ)

internal const val SECRET_MODEL = "Vistoria sigilosa"
internal const val SECRET_ITEM = "Cama arrumada"

internal fun roomId(n: Int): String = "0190f000-0000-7000-8000-" + n.toString().padStart(12, '0')

internal fun room(
    n: Int,
    number: String = "10$n",
): RoomChoice = RoomChoice(roomId(n), number)

internal fun day(
    month: Int,
    day: Int,
): BusinessDate = BusinessDate(LocalDate.of(2026, month, day))

@Suppress("LongParameterList") // as contagens do contrato, que os testes variam
internal fun compliance(
    n: Int = 1,
    name: String = SECRET_MODEL,
    executions: Long = 3,
    ok: Long = 6,
    notOk: Long = 2,
    notApplicable: Long = 1,
    evaluated: Long = 8,
    rate: String? = "75",
): TemplateCompliance =
    TemplateCompliance(templateId(n), name, executions, ok, notOk, notApplicable, evaluated, rate?.let(::BigDecimal))

internal fun failed(
    key: String = "bed",
    label: String = SECRET_ITEM,
    notOk: Long = 3,
    evaluated: Long = 4,
    rate: String = "75",
): FailedItem =
    FailedItem(templateId(1), SECRET_MODEL, key, label, evaluated - notOk, notOk, 0, evaluated, BigDecimal(rate))

internal fun entry(
    n: Int,
    status: ExecutionStatus = ExecutionStatus.COMPLETED,
    executor: String? = ME_ID,
    referenceAt: String = "2026-11-27T13:00:00Z",
    rate: String? = "50",
): LocationHistoryEntry =
    LocationHistoryEntry(
        executionId(n),
        SECRET_MODEL,
        status,
        executor,
        referenceAt,
        1,
        1,
        0,
        2,
        rate?.let(::BigDecimal),
    )

/** A aba "Relatórios": o período comum, os dois relatórios, o histórico da UH escolhida e as falhas. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChecklistReportsStateTest {
    private val source = FakeChecklistsSource()

    private val defaultPeriod = ReportPeriod(day(10, 29), day(11, 27))

    private fun TestScope.reports(
        permissions: Set<String> = REPORTER,
        open: Boolean = true,
    ): ChecklistReportsState =
        ChecklistReportsState(source, backgroundScope, permissions, AuthorNames(source, permissions, ME)).also {
            if (open) it.open()
            runCurrent()
        }

    private fun TestScope.applyPeriod(
        state: ChecklistReportsState,
        from: String,
        to: String,
    ) {
        state.from = from
        state.to = to
        state.apply()
        runCurrent()
    }

    @Test
    fun tabIsOfferedOnlyWithReportsRead() =
        runTest {
            source.rooms += room(1)
            val hidden = reports(REPORTER - REPORTS_READ)
            assertFalse(hidden.offered)
            hidden.apply()
            runCurrent()
            assertTrue(source.complianceRequests.isEmpty() && source.failedRequests.isEmpty(), "leu sem a permissão")
            assertEquals(0, source.roomCalls)

            val state = reports()
            assertTrue(state.offered)
            assertEquals(listOf(defaultPeriod), source.complianceRequests, "a aba não leu a conformidade ao abrir")
            assertEquals(listOf(defaultPeriod), source.failedRequests)
            assertTrue(source.historyRequests.isEmpty(), "o histórico foi lido antes de escolher a UH")
            assertEquals(listOf(room(1)), state.rooms)

            applyPeriod(state, "01/11/2026", "20/11/2026")
            val applied = ReportPeriod(day(11, 1), day(11, 20))
            assertEquals(applied, source.complianceRequests.last(), "o Aplicar não releu")
            assertEquals(applied, source.failedRequests.last())
            assertTrue(source.historyRequests.isEmpty())

            state.selectRoom(0)
            runCurrent()
            val expected: Triple<String, ReportPeriod, String?> = Triple(roomId(1), applied, null)
            assertEquals(listOf(expected), source.historyRequests)
            assertEquals(room(1), state.room)

            applyPeriod(state, "02/11/2026", "20/11/2026")
            assertEquals(ReportPeriod(day(11, 2), day(11, 20)), source.historyRequests.last().second)
        }

    @Test
    fun defaultPeriodIsTheLastThirtyDays() =
        runTest {
            val state = reports()

            assertEquals("29/10/2026", state.from)
            assertEquals("27/11/2026", state.to)
            assertEquals(1, source.businessDayCalls)
            assertEquals(listOf(defaultPeriod), source.complianceRequests)

            state.open()
            runCurrent()
            assertEquals(1, source.businessDayCalls, "a data operacional foi lida de novo")
            assertEquals(listOf(defaultPeriod, defaultPeriod), source.complianceRequests, "a aba reaberta não releu")
        }

    @Test
    fun emptyAndInvertedPeriodsAreHandled() =
        runTest {
            source.rooms += room(1)
            val state = reports()
            assertTrue(state.compliance.empty)
            assertTrue(state.failed.empty)
            assertEquals("Nenhuma execução concluída no período.", ChecklistText.NO_COMPLETED)
            assertEquals("Nenhum item reprovado no período.", ChecklistText.NO_FAILED)
            state.selectRoom(0)
            runCurrent()
            assertTrue(state.history.empty)
            assertEquals("Nenhuma execução nesta UH no período.", ChecklistText.NO_ROOM_HISTORY)
            val reads = source.complianceRequests.size + source.failedRequests.size + source.historyRequests.size

            applyPeriod(state, "20/11/2026", "01/11/2026")
            assertEquals("\"Até\" não pode ser antes de \"De\".", state.toError)
            assertNull(state.fromError)

            applyPeriod(state, "31/02/2026", "1/11/2026")
            assertEquals("Data inválida. Use dd/mm/aaaa.", state.fromError)
            assertEquals("Data inválida. Use dd/mm/aaaa.", state.toError)
            assertEquals(
                reads,
                source.complianceRequests.size + source.failedRequests.size + source.historyRequests.size,
                "o período recusado foi à rede",
            )

            applyPeriod(state, "", "")
            assertNull(state.fromError)
            assertNull(state.toError)
            assertEquals(ReportPeriod(null, null), source.complianceRequests.last(), "em branco não filtra")

            source.complianceError = ApiError.Problem(400, "CHECKLIST_REPORT_PERIOD_INVALID", null, emptyList())
            applyPeriod(state, "01/11/2026", "20/11/2026")
            assertEquals("O período do relatório de checklists está inválido.", state.message)
            assertNull(state.compliance.error, "o período recusado pelo servidor virou erro do relatório")
            source.complianceError = null
            applyPeriod(state, "01/11/2026", "20/11/2026")
            assertNull(state.message)
        }

    @Test
    fun ratesAreShownWithOneDecimalAndTheBar() =
        runTest {
            val shown =
                listOf("12.5", "100", "0", "0.0", "12.3456", "12.25", "99.96", "7.04").map {
                    ChecklistText.rate(BigDecimal(it))
                }
            assertEquals(listOf("12,5%", "100%", "0%", "0%", "12,3%", "12,3%", "100%", "7%"), shown)
            assertEquals("—", ChecklistText.rate(null))
            assertEquals(0.125f, ChecklistText.bar(BigDecimal("12.5")))
            assertEquals(1f, ChecklistText.bar(BigDecimal("100")))
            assertEquals(0f, ChecklistText.bar(BigDecimal("0")))
            assertEquals(0f, ChecklistText.bar(null), "a nula tem a barra vazia")
            assertEquals(1f, ChecklistText.bar(BigDecimal("150")))
            assertEquals(0f, ChecklistText.bar(BigDecimal("-5")))

            source.complianceRows += listOf(compliance(1, rate = "12.5"), compliance(2, rate = null))
            val state = reports()
            val (rated, unrated) = state.compliance.lines
            assertEquals("12,5%", rated.rate)
            assertEquals(0.125f, rated.bar)
            assertEquals("—", unrated.rate)
            assertEquals(0f, unrated.bar)
        }

    @Test
    fun staleReportResponsesAreDiscarded() =
        runTest {
            source.rooms += listOf(room(1), room(2))
            source.complianceOf = { listOf(compliance(executions = if (it.from == day(11, 1)) 1 else 2)) }
            source.failedOf = { listOf(failed(notOk = if (it.from == day(11, 1)) 1 else 2)) }
            source.history[roomId(1)] = listOf(entry(1))
            source.history[roomId(2)] = listOf(entry(2))
            val state = reports()

            source.nextCompliance = CompletableDeferred()
            source.nextFailed = CompletableDeferred()
            val lateCompliance = source.nextCompliance
            val lateFailed = source.nextFailed
            applyPeriod(state, "01/11/2026", "20/11/2026")
            applyPeriod(state, "02/11/2026", "20/11/2026")
            lateCompliance?.complete(Unit)
            lateFailed?.complete(Unit)
            runCurrent()
            assertEquals(listOf("2"), state.compliance.lines.map { it.executions }, "a resposta velha venceu")
            assertEquals(listOf("2"), state.failed.lines.map { it.failures })
            assertFalse(state.compliance.loading)

            source.nextHistory = CompletableDeferred()
            val lateHistory = source.nextHistory
            state.selectRoom(0)
            runCurrent()
            state.selectRoom(1)
            runCurrent()
            lateHistory?.complete(Unit)
            runCurrent()
            assertEquals(listOf(executionId(2)), state.history.lines.map { it.executionId })
            assertEquals(room(2), state.room)
        }

    @Test
    fun historyPagesWithoutRepeating() =
        runTest {
            source.rooms += room(1)
            source.historyPageSize = 2
            source.history[roomId(1)] = listOf(entry(1), entry(2), entry(2), entry(3), entry(4))
            val state = reports()
            state.selectRoom(0)
            runCurrent()
            assertEquals(listOf(executionId(1), executionId(2)), state.history.lines.map { it.executionId })
            assertTrue(state.historyHasMore)

            state.loadMoreHistory()
            runCurrent()
            state.loadMoreHistory()
            runCurrent()

            assertEquals((1..4).map(::executionId), state.history.lines.map { it.executionId }, "linha repetida")
            assertFalse(state.historyHasMore)
            assertEquals(listOf(null, "2", "4"), source.historyRequests.map { it.third })
            assertTrue(source.historyRequests.all { it.first == roomId(1) && it.second == defaultPeriod })

            state.from = "01/11/2026"
            state.loadMoreHistory()
            runCurrent()
            assertEquals(3, source.historyRequests.size, "sem cursor, leu de novo")
        }

    @Test
    fun historyShowsTheExecutorThroughAuthorNames() =
        runTest {
            source.rooms += room(1)
            source.names = userNamesOf(OTHER_ID to "Bruno Lima")
            source.history[roomId(1)] =
                listOf(
                    entry(1, executor = ME_ID),
                    entry(2, ExecutionStatus.IN_PROGRESS, executor = OTHER_ID, rate = null),
                    entry(3, ExecutionStatus.PENDING, executor = null, rate = null),
                )
            val state = reports()
            state.selectRoom(0)
            runCurrent()

            val lines = state.history.lines
            assertEquals(listOf("Ana Souza", "Bruno Lima", "Sem executor"), lines.map { it.executor })
            assertEquals(listOf("Concluída", "Em andamento", "Pendente"), lines.map { it.situation })
            assertEquals("27/11/2026 10:00", lines[0].date, "a data no fuso do hotel")
            assertEquals(SECRET_MODEL, lines[0].template)

            val withoutNames = reports(REPORTER - USERS_READ)
            withoutNames.selectRoom(0)
            runCurrent()
            assertEquals(
                listOf("Ana Souza", "Outro usuário", "Sem executor"),
                withoutNames.history.lines.map { it.executor },
            )
        }

    @Test
    fun numbersAreTheApis() =
        runTest {
            source.rooms += room(1)
            // Contagens que não fecham entre si: a tela mostra as do servidor, sem recalcular.
            source.complianceRows += compliance(executions = 7, ok = 3, notOk = 1, notApplicable = 9, rate = "33.3")
            source.failedRows += failed(notOk = 4, evaluated = 99, rate = "80")
            source.history[roomId(1)] = listOf(entry(1, rate = "12.5"))
            val state = reports()
            state.selectRoom(0)
            runCurrent()

            val row = state.compliance.lines.single()
            assertEquals(SECRET_MODEL, row.template)
            assertEquals(
                listOf("7", "3", "1", "9", "33,3%"),
                listOf(row.executions, row.ok, row.notOk, row.notApplicable, row.rate),
            )
            val item = state.failed.lines.single()
            assertEquals(
                listOf(SECRET_ITEM, SECRET_MODEL, "4", "80%"),
                listOf(item.item, item.template, item.failures, item.rate),
            )
            val history = state.history.lines.single()
            assertEquals("12,5%", history.rate)
        }

    @Test
    fun roomsWithoutPermissionShowTheNotice() =
        runTest {
            source.rooms += room(1)
            val state = reports(REPORTER - ROOMS_READ)

            assertFalse(state.canChooseRoom)
            assertEquals(0, source.roomCalls, "leu as UHs sem a permissão")
            assertTrue(state.rooms.isEmpty())
            assertEquals("Sem acesso à lista de UHs.", ChecklistText.NO_ROOMS_ACCESS)
            assertEquals("Escolha uma UH.", ChecklistText.CHOOSE_ROOM)
            state.selectRoom(0)
            runCurrent()
            assertTrue(source.historyRequests.isEmpty())

            source.roomsError = IOException("caiu")
            val failing = reports()
            assertNotNull(failing.roomsError)
            source.roomsError = null
            failing.retryRooms()
            runCurrent()
            assertNull(failing.roomsError)
            assertEquals(listOf(room(1)), failing.rooms)
        }

    @Test
    fun forbiddenShowsTheCatalogMessage() =
        runTest {
            val forbidden = ApiError.Problem(403, "FORBIDDEN", null, emptyList())
            source.complianceError = forbidden
            source.failedRows += failed()
            val state = reports()

            val error = assertNotNull(state.compliance.error)
            assertEquals(forbidden.userMessage, error.userMessage)
            assertFalse("FORBIDDEN" in error.userMessage)
            assertNull(state.message)
            assertEquals(1, state.failed.lines.size, "a falha de um relatório derrubou o outro")
        }

    @Test
    fun eachReportRetriesOnItsOwn() =
        runTest {
            source.rooms += room(1)
            source.history[roomId(1)] = listOf(entry(1))
            source.complianceError = IOException("caiu")
            source.failedError = IOException("caiu")
            source.historyError = IOException("caiu")
            val state = reports()
            state.selectRoom(0)
            runCurrent()
            assertNotNull(state.compliance.error)
            assertNotNull(state.failed.error)
            assertNotNull(state.history.error)
            source.complianceError = null
            source.failedError = null
            source.historyError = null
            source.complianceRows += compliance()

            state.retryCompliance()
            runCurrent()
            assertNull(state.compliance.error)
            assertEquals(1, state.compliance.lines.size)
            assertNotNull(state.failed.error, "o Tentar de novo de um releu o outro")
            assertEquals(2, source.complianceRequests.size)
            assertEquals(1, source.failedRequests.size)

            state.retryFailed()
            state.retryHistory()
            runCurrent()
            assertNull(state.failed.error)
            assertNull(state.history.error)
            assertEquals(1, state.history.lines.size)

            source.businessDayError = IOException("caiu")
            val unstarted = reports()
            assertNotNull(unstarted.compliance.error, "sem a data operacional, nada a mostrar")
            source.businessDayError = null
            unstarted.retryFailed()
            runCurrent()
            assertNull(unstarted.failed.error)
            assertEquals("29/10/2026", unstarted.from)
        }

    @Test
    fun toStringHasNoData() =
        runTest {
            source.rooms += room(1)
            source.complianceRows += compliance()
            source.failedRows += failed()
            source.history[roomId(1)] = listOf(entry(1))
            source.names = userNamesOf(ME_ID to "Ana Souza")
            val state = reports()
            state.selectRoom(0)
            runCurrent()

            val texts =
                listOf(state, state.compliance, state.failed, state.history) +
                    state.compliance.lines + state.failed.lines + state.history.lines
            for (text in texts.map { it.toString() }) {
                for (secret in listOf(SECRET_MODEL, SECRET_ITEM, "Ana Souza", roomId(1), executionId(1))) {
                    assertFalse(secret in text, "$secret em $text")
                }
            }
        }
}
