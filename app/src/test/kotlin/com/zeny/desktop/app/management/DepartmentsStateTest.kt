package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DepartmentsStateTest {
    private val manage = setOf(STAFF_EMPLOYEES_READ, STAFF_EMPLOYEES_MANAGE)

    private fun TestScope.state(
        source: FakeStaffConfigSource,
        permissions: Set<String> = manage,
    ) = DepartmentsState(source, backgroundScope, permissions).also { runCurrent() }

    @Test
    fun createdDepartmentAppears() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.startCreate()
            state.name = "  Eventos externos "
            state.save()
            runCurrent()
            assertEquals(listOf("Eventos externos"), source.departmentCreates)
            assertFalse(state.formOpen)
            assertTrue(state.visible.any { it.name == "Eventos externos" })
            assertEquals(StaffConfigText.DEPARTMENT_CREATED, state.message)
        }

    @Test
    fun renamingSendsIfMatchOfTheReadVersion() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.edit(source.departments.first())
            runCurrent()
            assertEquals("Recepção", state.name)
            state.name = "Portaria"
            state.save()
            runCurrent()
            assertEquals(Triple(DEPARTMENT_RECEPTION, "\"d1\"", "Portaria"), source.departmentUpdates.single())
            assertTrue(state.visible.any { it.name == "Portaria" })
            assertEquals(StaffConfigText.DEPARTMENT_SAVED, state.message)
        }

    @Test
    fun preloadedKeyShowsPortugueseLabelReadOnly() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.edit(source.departments.first())
            runCurrent()
            assertEquals("Recepção", state.keyLabel)
            state.edit(source.departments.last())
            runCurrent()
            assertEquals("", state.keyLabel, "setor criado depois não tem chave")
            state.name = "Outro nome"
            state.save()
            runCurrent()
            assertEquals("Outro nome", source.departmentUpdates.single().third, "a chave nunca vai no corpo")
        }

    @Test
    fun unknownKeyShowsOther() {
        assertEquals("Outro (NOVA_CHAVE)", DepartmentsState.keyLabelOf("NOVA_CHAVE"))
        assertEquals("Governança", DepartmentsState.keyLabelOf("HOUSEKEEPING"))
        assertEquals("", DepartmentsState.keyLabelOf(null))
    }

    @Test
    fun duplicateNameMarksTheNameField() =
        runTest {
            val error = ApiError.Problem(409, "DEPARTMENT_NAME_ALREADY_IN_USE", null, emptyList())
            val source = FakeStaffConfigSource().apply { failWith = error }
            val state = state(source)
            state.startCreate()
            state.name = "Recepção"
            state.save()
            runCurrent()
            assertEquals(error.userMessage, state.fieldErrors["name"])
            assertEquals("Já existe um departamento com este nome.", state.fieldErrors["name"])
            assertTrue(state.formOpen)
            assertEquals("Recepção", state.name)
        }

    @Test
    fun blankOrLongNameIsRefusedLocally() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.startCreate()
            state.name = " "
            state.save()
            assertEquals(RoomRegistryText.REQUIRED, state.fieldErrors["name"])
            state.name = "x".repeat(REGISTRY_NAME_MAX + 1)
            state.save()
            assertEquals(RoomRegistryText.NAME_TOO_LONG, state.fieldErrors["name"])
            assertTrue(source.departmentCreates.isEmpty())
        }

    @Test
    fun preconditionFailedRereadsTheForm() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.edit(source.departments.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.name = "Outro"
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            state.save()
            runCurrent()
            assertEquals(1, source.departmentUpdates.size, "nada é regravado sozinho")
            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            state.edit(source.departments.first())
            runCurrent()
            assertEquals("Recepção", state.name, "o formulário relido volta ao que o servidor tem")
            assertEquals(2, source.departmentOneReads.size)
        }

    @Test
    fun doubleClickSavesOnce() =
        runTest {
            val source = FakeStaffConfigSource().apply { gate = CompletableDeferred() }
            val state = state(source)
            state.startCreate()
            state.name = "Eventos"
            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.departmentCreates.size, "um clique, uma requisição")
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.departmentCreates.size)
        }

    @Test
    fun withoutManagePermissionTheListIsReadOnlyAndHasNoDeactivation() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source, setOf(STAFF_EMPLOYEES_READ))
            assertFalse(state.canManage)
            assertFalse(state.supportsDeactivation, "setor não tem desativar")
            state.startCreate()
            state.edit(source.departments.first())
            runCurrent()
            assertFalse(state.formOpen)
            assertEquals(2, state.visible.size)
        }

    @Test
    fun forbiddenReadShowsPortugueseMessage() =
        runTest {
            val source =
                object : StaffConfigSource by FakeStaffConfigSource() {
                    override suspend fun departments() = throw ApiError.Problem(403, "FORBIDDEN", null, emptyList())
                }
            val state = DepartmentsState(source, backgroundScope, manage).also { runCurrent() }
            assertTrue(state.error != null)
            assertTrue(
                state.error
                    ?.userMessage
                    .orEmpty()
                    .isNotBlank(),
            )
        }
}
