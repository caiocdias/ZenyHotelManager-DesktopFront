package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ShiftsStateTest {
    private val manage = setOf(STAFF_EMPLOYEES_READ, STAFF_EMPLOYEES_MANAGE)

    private fun TestScope.state(
        source: FakeStaffConfigSource,
        permissions: Set<String> = manage,
    ) = ShiftsState(source, backgroundScope, permissions).also { runCurrent() }

    private fun ShiftsState.fillNew(
        name: String = "Tarde",
        start: String = "14:00",
        end: String = "22:00",
    ) {
        startCreate()
        chooseDepartment(DEPARTMENT_RECEPTION)
        this.name = name
        this.start = start
        this.end = end
    }

    @Test
    fun createSendsDepartmentNameAndTimes() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.fillNew(name = "  Tarde ")
            state.save()
            runCurrent()
            assertEquals(
                ShiftInputProbe(DEPARTMENT_RECEPTION, "Tarde", LocalTime.of(14, 0), LocalTime.of(22, 0)),
                source.shiftCreates.single().let { ShiftInputProbe(it.departmentId, it.name, it.start, it.end) },
            )
            assertFalse(state.formOpen)
            assertEquals(StaffConfigText.SHIFT_CREATED, state.message)
        }

    private data class ShiftInputProbe(
        val department: String,
        val name: String,
        val start: LocalTime,
        val end: LocalTime,
    )

    @Test
    fun equalStartAndEndIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.fillNew(start = "08:00", end = "08:00")
            state.save()
            assertEquals(StaffConfigText.TIMES_EQUAL, state.fieldErrors["end"])
            assertTrue(source.shiftCreates.isEmpty())
        }

    @Test
    fun timeWithSecondsOrMalformedIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.fillNew(start = "08:00:00", end = "8h")
            state.save()
            assertEquals(HotelSettingsText.INVALID_TIME, state.fieldErrors["start"])
            assertEquals(HotelSettingsText.INVALID_TIME, state.fieldErrors["end"])
            assertTrue(source.shiftCreates.isEmpty())
        }

    @Test
    fun crossesMidnightComesFromTheServer() =
        runTest {
            val source = FakeStaffConfigSource().apply { createdCrossesMidnight = true }
            val state = state(source)
            state.fillNew(name = "Madrugada", start = "22:00", end = "06:00")
            state.save()
            runCurrent()
            assertEquals(1, source.shiftCreates.size, "fim antes do início é aceito")
            val created = state.items.first { it.name == "Madrugada" }
            assertTrue(state.summaryOf(created).contains(StaffConfigText.CROSSES_MIDNIGHT))
            // o front não calcula: com o servidor dizendo que não atravessa, o aviso não aparece
            val plain = state.items.first { it.name == "Manhã" }
            assertFalse(state.summaryOf(plain).contains(StaffConfigText.CROSSES_MIDNIGHT))
            assertTrue(state.summaryOf(plain).contains("06:00"))
        }

    @Test
    fun departmentIsReadOnlyWhenEditing() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.startCreate()
            assertTrue(state.departmentEditable)
            state.edit(source.shifts.last())
            runCurrent()
            assertFalse(state.departmentEditable)
            assertEquals(DEPARTMENT_CUSTOM, state.departmentId)
            state.chooseDepartment(DEPARTMENT_RECEPTION)
            assertEquals(DEPARTMENT_CUSTOM, state.departmentId)
            state.name = "Noite longa"
            state.start = "20:00"
            state.save()
            runCurrent()
            val (id, etag, sent) = source.shiftUpdates.single()
            assertEquals(SHIFT_NIGHT, id)
            assertEquals("\"s1\"", etag)
            assertEquals(
                ShiftProbe("Noite longa", LocalTime.of(20, 0), LocalTime.of(7, 0)),
                ShiftProbe(sent.name, sent.start, sent.end),
            )
            assertEquals(StaffConfigText.SHIFT_SAVED, state.message)
        }

    private data class ShiftProbe(
        val name: String,
        val start: LocalTime,
        val end: LocalTime,
    )

    @Test
    fun editShowsTimesWithoutSeconds() =
        runTest {
            val source = FakeStaffConfigSource()
            source.shifts[0] = shiftResponse(start = "06:00:00", end = "14:00:00")
            val state = state(source)
            state.edit(source.shifts.first())
            runCurrent()
            assertEquals("06:00", state.start)
            assertEquals("14:00", state.end)
        }

    @Test
    fun noDepartmentChosenIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.startCreate()
            state.name = "Tarde"
            state.start = "14:00"
            state.end = "22:00"
            state.save()
            assertEquals(StaffConfigText.DEPARTMENT_REQUIRED, state.fieldErrors["departmentId"])
            assertTrue(source.shiftCreates.isEmpty())
        }

    @Test
    fun duplicateNameMarksTheNameField() =
        runTest {
            val error = ApiError.Problem(409, "SHIFT_NAME_ALREADY_IN_USE", null, emptyList())
            val source = FakeStaffConfigSource().apply { failWith = error }
            val state = state(source)
            state.fillNew(name = "Manhã")
            state.save()
            runCurrent()
            assertEquals("Já existe um turno com este nome.", state.fieldErrors["name"])
            assertTrue(state.formOpen)
            assertEquals("Manhã", state.name)
        }

    @Test
    fun serverRefusalsShowInPortuguese() =
        runTest {
            listOf(
                "SHIFT_TIMES_INVALID" to "Os horários do turno estão inválidos.",
                "UNKNOWN_DEPARTMENT" to "O setor informado não existe.",
            ).forEach { (code, text) ->
                val source = FakeStaffConfigSource().apply { failWith = ApiError.Problem(400, code, null, emptyList()) }
                val state = state(source)
                state.fillNew()
                state.save()
                runCurrent()
                assertEquals(text, state.message, code)
                assertTrue(state.formOpen)
            }
        }

    @Test
    fun preconditionFailedRereadsTheForm() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.edit(source.shifts.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.name = "Outro"
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            state.save()
            runCurrent()
            assertEquals(1, source.shiftUpdates.size, "nada é regravado sozinho")
            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            state.edit(source.shifts.first())
            runCurrent()
            assertEquals("Manhã", state.name)
            assertEquals(2, source.shiftOneReads.size)
        }

    @Test
    fun doubleClickSavesOnce() =
        runTest {
            val source = FakeStaffConfigSource().apply { gate = CompletableDeferred() }
            val state = state(source)
            state.fillNew()
            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.shiftCreates.size, "um clique, uma requisição")
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.shiftCreates.size)
        }

    @Test
    fun listIsGroupedByDepartmentAndNamesTheDepartment() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            assertEquals(listOf("Manhã", "Noite"), state.visible.map { it.name })
            assertEquals("Lavanderia", state.departmentNameOf(state.visible.last()))
            assertEquals("Recepção", state.departmentNameOf(state.visible.first()))
        }

    @Test
    fun refreshChoicesPicksUpANewDepartment() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            source.departments += departmentResponse(DEPARTMENT_NEW, "Eventos externos", key = null)
            state.refreshChoices()
            runCurrent()
            assertTrue(state.departments.any { it.id.toString() == DEPARTMENT_NEW })
        }

    @Test
    fun withoutManagePermissionTheListIsReadOnly() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source, setOf(STAFF_EMPLOYEES_READ))
            assertFalse(state.canManage)
            assertFalse(state.supportsDeactivation)
            state.startCreate()
            assertFalse(state.formOpen)
        }
}
