package com.zeny.desktop.app.schedule

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ScheduleKind
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A área "Escala": a data operacional, o agrupamento por setor e turno, as ausências, a troca de data e as falhas. */
@OptIn(ExperimentalCoroutinesApi::class)
class ScheduleStateTest {
    private val source = FakeScheduleSource()

    private fun TestScope.schedule(permissions: Set<String> = HOUSEKEEPER): ScheduleState =
        ScheduleState(source, backgroundScope, permissions).also { runCurrent() }

    private fun ScheduleState.titles(department: Int = 0) = departments[department].shifts.map { it.title }

    private fun ScheduleState.people(
        department: Int,
        shift: Int,
    ) = departments[department].shifts[shift].people.map { it.name to it.mark }

    @Test
    fun startsOnTheBusinessDate() =
        runTest {
            source.entries[date(27)] = listOf(scheduled(1, "Bruna Costa"))

            val state = schedule()

            assertEquals(1, source.dayRequests)
            assertEquals(listOf(date(27)), source.scheduleRequests)
            assertEquals(date(27), state.date)
            assertEquals("27/11/2026", state.dateText)
            assertNull(state.dateError)
            assertFalse(state.loading)
            assertEquals(listOf("Governança"), state.departments.map { it.name })
        }

    @Test
    fun groupsByDepartmentAndShift() =
        runTest {
            source.entries[date(27)] =
                listOf(
                    scheduled(1, "Paula Reis", shift = AFTERNOON),
                    scheduled(2, "Carla Dias", department = RECEPTION),
                    scheduled(3, "Marta Lima"),
                    scheduled(4, "Ângela Souza"),
                    scheduled(5, "Bruna Costa", kind = ScheduleKind.DAY_OFF, shift = null),
                    scheduled(6, "Alice Rocha", kind = ScheduleKind.VACATION, shift = null),
                    scheduled(7, "Diana Melo", kind = ScheduleKind.ABSENCE, shift = null),
                )

            val state = schedule()

            // Os setores na ordem do servidor (Governança antes de Recepção), não na ordem das entradas.
            assertEquals(listOf("Governança", "Recepção"), state.departments.map { it.name })
            assertEquals(listOf("Manhã · 07:00–15:00", "Tarde · 15:00–23:00"), state.titles())
            assertEquals(listOf("Ângela Souza" to null, "Marta Lima" to null), state.people(0, 0))
            assertEquals(listOf("Paula Reis" to null), state.people(0, 1))
            assertEquals(
                listOf("Alice Rocha" to "Férias", "Bruna Costa" to "Folga", "Diana Melo" to "Falta"),
                state.departments[0].absences.map { it.name to it.kind },
            )
            assertEquals(listOf("Carla Dias" to null), state.people(1, 0))
            assertTrue(state.departments[1].absences.isEmpty())
            assertFalse(state.empty)
        }

    @Test
    fun overnightShiftAndSwapAreGroupedRight() =
        runTest {
            source.entries[date(27)] =
                listOf(
                    scheduled(1, "Paula Reis", shift = NIGHT),
                    scheduled(2, "Marta Lima", kind = ScheduleKind.SWAP, shift = NIGHT),
                    scheduled(3, "Bruna Costa"),
                )

            val state = schedule()

            // A noite começa às 22:00: vem depois da manhã, mesmo terminando às 06:00 do dia seguinte.
            assertEquals(
                listOf("Manhã · 07:00–15:00", "Noite · 22:00–06:00 (até o dia seguinte)"),
                state.titles(),
            )
            assertEquals(listOf("Marta Lima" to "Troca", "Paula Reis" to null), state.people(0, 1))
            assertTrue(state.departments[0].absences.isEmpty(), "a troca não é ausência")
        }

    @Test
    fun dateIsParsedAndStaleResponsesDiscarded() =
        runTest {
            source.entries[date(28)] = listOf(scheduled(1, "Antiga Resposta"))
            source.entries[date(29)] = listOf(scheduled(2, "Resposta Atual"))
            val state = schedule()

            for (typed in listOf("31/02/2026", "31/02", "amanhã")) {
                state.setDate(typed)
                runCurrent()
                assertEquals(typed, state.dateText)
                assertNotNull(state.dateError, "aceitou [$typed]")
            }
            assertEquals(listOf(date(27)), source.scheduleRequests, "data ilegível foi à rede")
            assertEquals(date(27), state.date)

            val slow = CompletableDeferred<Unit>()
            source.holds[date(28)] = slow
            state.next()
            runCurrent()
            assertNull(state.dateError, "a data válida não limpou o aviso")
            state.next()
            runCurrent()
            slow.complete(Unit)
            runCurrent()

            assertEquals(listOf(date(27), date(28), date(29)), source.scheduleRequests)
            assertEquals(date(29), state.date)
            assertEquals("29/11/2026", state.dateText)
            assertEquals(listOf("Resposta Atual" to null), state.people(0, 0))
        }

    @Test
    fun changingTheDateReloads() =
        runTest {
            source.entries[date(26)] = listOf(scheduled(1, "Ontem Lima"))
            source.entries[date(28)] = listOf(scheduled(2, "Amanhã Reis"))
            source.entries[date(27)] = listOf(scheduled(3, "Hoje Costa"))
            val state = schedule()

            state.previous()
            runCurrent()
            assertEquals("26/11/2026", state.dateText)
            assertEquals(listOf("Ontem Lima" to null), state.people(0, 0))

            state.next()
            state.next()
            runCurrent()
            assertEquals(date(28), state.date)
            assertEquals(listOf("Amanhã Reis" to null), state.people(0, 0))

            state.today()
            runCurrent()
            assertEquals(2, source.dayRequests)
            assertEquals("27/11/2026", state.dateText)
            assertEquals(listOf("Hoje Costa" to null), state.people(0, 0))

            val december3 = BusinessDate.parse("2026-12-03")
            source.entries[december3] = listOf(scheduled(4, "Dezembro Dias"))
            state.setDate("03/12/2026")
            runCurrent()
            assertEquals(december3, state.date)
            assertEquals(listOf("Dezembro Dias" to null), state.people(0, 0))
        }

    @Test
    fun withoutEmployeesReadDepartmentsAreGeneric() =
        runTest {
            source.entries[date(27)] =
                listOf(
                    scheduled(1, "Marta Lima", shift = NIGHT),
                    scheduled(2, "Marta Lima", department = RECEPTION, kind = ScheduleKind.DAY_OFF, shift = null),
                )

            val state = schedule(MAID)

            assertEquals(0, source.departmentRequests, "leu os setores sem staff.employees.read")
            assertEquals(listOf("Setor", "Setor"), state.departments.map { it.name })
            assertEquals(listOf("Noite · 22:00–06:00 (até o dia seguinte)"), state.titles())
            assertEquals(listOf("Marta Lima" to "Folga"), state.departments[1].absences.map { it.name to it.kind })

            source.departmentsFailure = ApiError.Problem(403, "FORBIDDEN", null, emptyList())
            val failing = schedule(HOUSEKEEPER)
            assertNull(failing.error, "a falha dos setores derrubou a escala")
            assertEquals(listOf("Setor", "Setor"), failing.departments.map { it.name })
        }

    @Test
    fun emptyScheduleSaysSo() =
        runTest {
            val state = schedule()

            assertTrue(state.empty)
            assertEquals("Ninguém escalado nesta data.", ScheduleText.EMPTY)
        }

    @Test
    fun failureOffersRetry() =
        runTest {
            val forbidden = ApiError.Problem(403, "FORBIDDEN", null, emptyList())
            source.scheduleFailure = forbidden
            source.entries[date(27)] = listOf(scheduled(1, "Bruna Costa"))
            val state = schedule()

            assertEquals(forbidden.userMessage, state.error?.userMessage)
            assertFalse(state.empty)

            source.scheduleFailure = null
            state.retry()
            runCurrent()
            assertNull(state.error)
            assertEquals(listOf("Bruna Costa" to null), state.people(0, 0))
        }

    @Test
    fun businessDayFailureRetriesFromTheStart() =
        runTest {
            source.dayFailure = ApiError.Network(IOException("fora do ar"))
            val state = schedule()

            assertNotNull(state.error)
            assertNull(state.date)
            assertTrue(source.scheduleRequests.isEmpty())

            source.dayFailure = null
            state.retry()
            runCurrent()
            assertEquals(date(27), state.date)
            assertEquals(listOf(date(27)), source.scheduleRequests)
        }

    @Test
    fun unknownShapeIsIncompatible() =
        runTest {
            source.entries[date(27)] = listOf(scheduled(1, "Bruna Costa", shift = null))

            val state = schedule()

            assertTrue(state.error is ApiError.IncompatibleResponse, "turno sem o turno não é resposta válida")
        }

    @Test
    fun closeDiscardsTheLateResponse() =
        runTest {
            val slow = CompletableDeferred<Unit>()
            source.holds[date(27)] = slow
            source.entries[date(27)] = listOf(scheduled(1, "Bruna Costa"))
            val state = schedule()

            state.close()
            slow.complete(Unit)
            runCurrent()
            state.next()
            runCurrent()

            assertTrue(state.departments.isEmpty())
            assertEquals(listOf(date(27)), source.scheduleRequests)
        }

    @Test
    fun toStringHasNoNames() =
        runTest {
            source.entries[date(27)] =
                listOf(
                    scheduled(1, "Bruna Costa"),
                    scheduled(2, "Marta Lima", kind = ScheduleKind.VACATION, shift = null),
                )
            val state = schedule()

            val printed =
                listOf(state.toString(), state.departments.toString()) +
                    state.departments.flatMap { d -> d.absences.map { it.toString() } } +
                    state.departments.flatMap { d -> d.shifts.flatMap { s -> s.people.map { it.toString() } } }
            printed.forEach {
                assertFalse("Bruna" in it || "Marta" in it, "nome no toString: $it")
            }
        }
}
