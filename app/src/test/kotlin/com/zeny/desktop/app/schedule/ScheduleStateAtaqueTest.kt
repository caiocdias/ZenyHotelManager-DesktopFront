package com.zeny.desktop.app.schedule

import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.Department
import com.zeny.desktop.core.facade.ScheduleEntry
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ataques ao estado da "Escala": releitura dos setores, leitura superada, ordem dos nomes e dos setores. */
@OptIn(ExperimentalCoroutinesApi::class)
class ScheduleStateAtaqueTest {
    private val source = FakeScheduleSource()

    private fun TestScope.schedule(
        permissions: Set<String> = HOUSEKEEPER,
        from: ScheduleSource = source,
    ): ScheduleState = ScheduleState(from, backgroundScope, permissions).also { runCurrent() }

    @Test
    fun departmentNamesAreReadAgainAfterAFailureAndThenKept() =
        runTest {
            source.departmentsFailure = IOException("setores fora do ar")
            source.entries[date(27)] = listOf(scheduled(1, "Bruna Costa"))
            source.entries[date(28)] = listOf(scheduled(2, "Marta Lima", on = date(28)))
            source.entries[date(29)] = listOf(scheduled(3, "Lia Reis", on = date(29)))
            val state = schedule()

            assertNull(state.error, "a falha dos setores derrubou a escala")
            assertEquals(listOf("Setor"), state.departments.map { it.name })

            source.departmentsFailure = null
            state.next()
            runCurrent()
            assertEquals(2, source.departmentRequests, "não releu os setores depois da falha")
            assertEquals(listOf("Governança"), state.departments.map { it.name })

            state.next()
            runCurrent()
            assertEquals(2, source.departmentRequests, "releu os setores já lidos")
            assertEquals(listOf("Governança"), state.departments.map { it.name })
        }

    @Test
    fun supersededReadDoesNotEndTheLoadingOfTheNewDate() =
        runTest {
            source.holds[date(27)] = CompletableDeferred()
            source.holds[date(28)] = CompletableDeferred()
            source.entries[date(28)] = listOf(scheduled(1, "Marta Lima", on = date(28)))
            val state = schedule()
            assertTrue(state.loading)

            state.next()
            runCurrent()

            assertEquals(date(28), state.date)
            assertTrue(state.loading, "o fim da leitura superada (27) apagou o carregamento da 28")
            assertFalse(state.empty)

            source.holds.getValue(date(28)).complete(Unit)
            runCurrent()
            assertFalse(state.loading)
            assertEquals(
                listOf("Marta Lima"),
                state.departments
                    .single()
                    .shifts
                    .single()
                    .people
                    .map { it.name },
            )
        }

    @Test
    fun lateResponseOrFailureOfASupersededDateIsDroppedEvenWhenTheSourceIgnoresCancel() =
        runTest {
            val stubborn = StubbornSource()
            val state = schedule(from = stubborn)
            assertEquals(date(27), state.date)

            state.next()
            runCurrent()
            stubborn.answer(date(28), listOf(scheduled(2, "Marta Lima", on = date(28))))
            runCurrent()
            assertEquals(
                listOf("Marta Lima"),
                state.departments
                    .single()
                    .shifts
                    .single()
                    .people
                    .map { it.name },
            )

            stubborn.answer(date(27), listOf(scheduled(1, "Velha Resposta")))
            runCurrent()
            assertEquals(date(28), state.date)
            assertEquals(
                listOf("Marta Lima"),
                state.departments
                    .single()
                    .shifts
                    .single()
                    .people
                    .map { it.name },
            )

            state.next()
            runCurrent()
            state.next()
            runCurrent()
            stubborn.answer(date(30), emptyList())
            runCurrent()
            stubborn.fail(date(29), IOException("tarde demais"))
            runCurrent()
            assertEquals(date(30), state.date)
            assertNull(state.error, "a falha da data superada apareceu na data nova")
            assertTrue(state.empty)
        }

    @Test
    fun peopleAreSortedByPortugueseCollationNotByCodePoint() =
        runTest {
            source.entries[date(27)] =
                listOf(
                    scheduled(1, "Bruno Alves"),
                    scheduled(2, "Álvaro Dias"),
                    scheduled(3, "ana Lima"),
                    scheduled(4, "Érica Nunes"),
                )
            val state = schedule()

            assertEquals(
                listOf("Álvaro Dias", "ana Lima", "Bruno Alves", "Érica Nunes"),
                state.departments
                    .single()
                    .shifts
                    .single()
                    .people
                    .map { it.name },
            )
        }

    @Test
    fun departmentsFollowTheServerOrderAndUnknownOnesComeLast() =
        runTest {
            val unknown = Department("0190f000-0000-7000-8000-000000000009", "Fora da lista")
            source.entries[date(27)] =
                listOf(
                    scheduled(1, "Zeca Lopes", department = unknown),
                    scheduled(2, "Rita Paz", department = RECEPTION),
                    scheduled(3, "Bruna Costa", department = HOUSEKEEPING),
                )
            val state = schedule()

            assertEquals(listOf("Governança", "Recepção", "Setor"), state.departments.map { it.name })
        }

    @Test
    fun shiftsStartingAtTheSameHourAreOrderedByNameAndKeptApart() =
        runTest {
            val early = shift(4, "Arrumação", "07:00", "11:00")
            source.entries[date(27)] =
                listOf(
                    scheduled(1, "Bruna Costa", shift = MORNING),
                    scheduled(2, "Lia Reis", shift = early),
                    scheduled(3, "Ana Prado", shift = AFTERNOON),
                )
            val state = schedule()

            assertEquals(
                listOf("Arrumação · 07:00–11:00", "Manhã · 07:00–15:00", "Tarde · 15:00–23:00"),
                state.departments
                    .single()
                    .shifts
                    .map { it.title },
            )
        }

    @Test
    fun blankOrInvalidTypedDateKeepsTheShownDateAndBoard() =
        runTest {
            source.entries[date(27)] = listOf(scheduled(1, "Bruna Costa"))
            val state = schedule()

            state.setDate("   ")
            runCurrent()
            assertEquals("Informe a data.", state.dateError)
            state.setDate("29/13/2026")
            runCurrent()

            assertTrue(state.dateError != null)
            assertEquals(date(27), state.date)
            assertEquals(listOf(date(27)), source.scheduleRequests, "a data ilegível foi à rede")
            assertEquals(
                listOf("Bruna Costa"),
                state.departments
                    .single()
                    .shifts
                    .single()
                    .people
                    .map { it.name },
            )

            state.next()
            runCurrent()
            assertNull(state.dateError, "o erro do campo ficou depois de trocar a data pelo botão")
            assertEquals("28/11/2026", state.dateText)
        }

    @Test
    fun closedStateIgnoresEveryCommand() =
        runTest {
            val state = schedule()
            state.close()

            state.next()
            state.previous()
            state.today()
            state.retry()
            state.setDate("01/12/2026")
            runCurrent()

            assertEquals(1, source.dayRequests)
            assertEquals(listOf(date(27)), source.scheduleRequests)
            assertEquals(date(27), state.date)
        }

    @Test
    fun todayInFlightThenTypedDateKeepsTheTypedDateWhenTheDayArrivesLate() =
        runTest {
            val gated = GatedDaySource()
            gated.entries[BusinessDate(LocalDate.of(2026, 12, 5))] = listOf(scheduled(1, "Digitada Dias"))
            val state = schedule(from = gated)
            state.setDate("30/11/2026")
            runCurrent()

            gated.dayGate = CompletableDeferred()
            state.today()
            runCurrent()
            state.setDate("05/12/2026")
            runCurrent()
            gated.dayGate?.complete(Unit)
            runCurrent()

            val typed = BusinessDate(LocalDate.of(2026, 12, 5))
            assertEquals(typed, state.date, "o \"Hoje\" atrasado sobrescreveu a data digitada")
            assertEquals("05/12/2026", state.dateText)
            assertEquals(typed, gated.scheduleRequests.last())
            assertEquals(
                listOf("Digitada Dias"),
                state.departments
                    .single()
                    .shifts
                    .single()
                    .people
                    .map { it.name },
            )
            assertFalse(state.loading)
        }

    @Test
    fun todayInFlightThenNextMovesFromTheShownDateAndTheLateDayIsDropped() =
        runTest {
            val gated = GatedDaySource()
            val state = schedule(from = gated)
            state.setDate("30/11/2026")
            runCurrent()

            gated.dayGate = CompletableDeferred()
            state.today()
            runCurrent()
            state.next()
            runCurrent()
            gated.dayGate?.complete(Unit)
            runCurrent()

            // Sem a data operacional ainda, "Próximo dia" parte da data mostrada (30/11), e não de hoje.
            val shown = BusinessDate(LocalDate.of(2026, 12, 1))
            assertEquals(shown, state.date, "o \"Hoje\" atrasado sobrescreveu a data do \"Próximo dia\"")
            assertEquals("01/12/2026", state.dateText)
            assertEquals(shown, gated.scheduleRequests.last())
            assertFalse(state.loading)
            assertNull(state.error)
        }

    /** O dia do hotel que ignora o cancelamento: com [dayGate], só responde quando o teste libera. */
    private class GatedDaySource : ScheduleSource {
        var dayGate: CompletableDeferred<Unit>? = null
        val entries = mutableMapOf<BusinessDate, List<ScheduleEntry>>()
        val scheduleRequests = mutableListOf<BusinessDate>()

        override suspend fun scheduleOf(date: BusinessDate): List<ScheduleEntry> {
            scheduleRequests += date
            return entries[date].orEmpty()
        }

        override suspend fun departments(): List<Department> = listOf(HOUSEKEEPING)

        override suspend fun businessDay(): BusinessDay {
            dayGate?.let { gate -> withContext(NonCancellable) { gate.await() } }
            return FakeScheduleSource().day
        }
    }

    /** Uma porta que ignora o cancelamento da leitura da escala: só responde quando o teste manda. */
    private class StubbornSource : ScheduleSource {
        private val pending = mutableMapOf<BusinessDate, CompletableDeferred<Result<List<ScheduleEntry>>>>()

        private fun slot(date: BusinessDate) = pending.getOrPut(date) { CompletableDeferred() }

        fun answer(
            date: BusinessDate,
            entries: List<ScheduleEntry>,
        ) {
            slot(date).complete(Result.success(entries))
        }

        fun fail(
            date: BusinessDate,
            error: Exception,
        ) {
            slot(date).complete(Result.failure(error))
        }

        override suspend fun scheduleOf(date: BusinessDate): List<ScheduleEntry> =
            withContext(NonCancellable) { slot(date).await() }.getOrThrow()

        override suspend fun departments(): List<Department> = listOf(HOUSEKEEPING)

        override suspend fun businessDay(): BusinessDay = FakeScheduleSource().day
    }
}
