package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.EmployeeInput
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class EmployeesStateTest {
    private val manage = setOf(STAFF_EMPLOYEES_READ, STAFF_EMPLOYEES_MANAGE, IAM_USERS_READ)

    private fun TestScope.state(
        source: FakeStaffConfigSource,
        access: FakeAccessSource? = FakeAccessSource(),
        permissions: Set<String> = manage,
    ) = EmployeesState(source, access, backgroundScope, permissions).also { runCurrent() }

    private fun EmployeesState.fillNew(
        name: String = "Alice Prado",
        phone: String = "",
    ) {
        startCreate()
        chooseDepartment(DEPARTMENT_RECEPTION)
        this.name = name
        position = "Gerente"
        this.phone = phone
    }

    @Test
    fun createdEmployeeAppearsInNameOrder() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.showInactive = true
            assertEquals(listOf("Ana Souza", "Bruno Lima"), state.visible.map { it.name })
            state.fillNew()
            state.save()
            runCurrent()
            val sent = source.employeeCreates.single()
            assertEquals(Triple(null, null, null), Triple(sent.email, sent.phone, sent.userId))
            assertEquals(StaffConfigText.EMPLOYEE_CREATED, state.message)
            assertEquals(listOf("Alice Prado", "Ana Souza", "Bruno Lima"), state.visible.map { it.name })
        }

    @Test
    fun inactiveEmployeesAreHiddenUntilAsked() =
        runTest {
            val state = state(FakeStaffConfigSource())
            assertEquals(listOf("Ana Souza"), state.visible.map { it.name })
        }

    @Test
    fun listCanBeFilteredByDepartment() =
        runTest {
            val state = state(FakeStaffConfigSource())
            state.showInactive = true
            state.chooseFilter(DEPARTMENT_CUSTOM)
            assertEquals(listOf("Bruno Lima"), state.visible.map { it.name })
            state.chooseFilter(null)
            assertEquals(2, state.visible.size)
        }

    @Test
    fun onlyActiveUsersAreOfferedForTheLink() =
        runTest {
            val state = state(FakeStaffConfigSource())
            state.startCreate()
            assertTrue(state.canChooseUser)
            assertEquals(listOf(USER_ADMIN, USER_BIA), state.users.map { it.id.toString() })
            assertNull(state.linkNote)
        }

    @Test
    fun withoutUsersReadKeepsTheReadLinkAndSaysWhy() =
        runTest {
            val source = FakeStaffConfigSource()
            val access = FakeAccessSource()
            val state = state(source, access, setOf(STAFF_EMPLOYEES_READ, STAFF_EMPLOYEES_MANAGE))
            state.edit(source.employees.first())
            runCurrent()
            assertEquals(0, access.userListReads, "sem a permissão, nem se lê")
            assertFalse(state.canChooseUser)
            assertEquals(StaffConfigText.LINK_WITHOUT_USERS_READ, state.linkNote)
            state.chooseUser(null)
            assertEquals(USER_BIA, state.linkUserId, "o vínculo lido não se desfaz sem a lista")
            state.position = "Chefe"
            state.save()
            runCurrent()
            assertEquals(
                USER_BIA,
                source.employeeUpdates
                    .single()
                    .third.userId,
            )
        }

    @Test
    fun editResendsTheReadLinkAndNoLinkSendsNull() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.edit(source.employees.first())
            runCurrent()
            assertEquals(USER_BIA, state.linkUserId)
            state.save()
            runCurrent()
            val (id, etag, sent) = source.employeeUpdates.single()
            assertEquals(Pair(EMPLOYEE_ANA, "\"e1\""), id to etag)
            assertEquals(
                Triple(USER_BIA, "ana@hotel.test", "+55 11 98765-4321"),
                Triple(sent.userId, sent.email, sent.phone),
            )
            state.edit(source.employees.first())
            runCurrent()
            state.chooseUser(null)
            state.save()
            runCurrent()
            assertNull(
                source.employeeUpdates
                    .last()
                    .third.userId,
            )
            assertEquals(StaffConfigText.EMPLOYEE_SAVED, state.message)
        }

    @Test
    fun serverRefusalsShowInPortuguese() =
        runTest {
            listOf(
                "USER_ALREADY_LINKED" to "O usuário já está vinculado a outro colaborador.",
                "USER_INACTIVE" to "O usuário está inativo.",
                "UNKNOWN_USER" to "O usuário informado não existe.",
            ).forEach { (code, text) ->
                val source = FakeStaffConfigSource().apply { failWith = ApiError.Problem(409, code, null, emptyList()) }
                val state = state(source)
                state.fillNew()
                state.save()
                runCurrent()
                assertEquals(text, state.fieldErrors["userId"], "$code marca o vínculo")
                assertTrue(state.formOpen)
            }
            val source =
                FakeStaffConfigSource().apply {
                    failWith = ApiError.Problem(400, "UNKNOWN_DEPARTMENT", null, emptyList())
                }
            val state = state(source)
            state.fillNew()
            state.save()
            runCurrent()
            assertEquals("O setor informado não existe.", state.message)
            assertTrue(state.formOpen)
        }

    @Test
    fun deactivationQuestionStatesTheRealConsequence() {
        val text = StaffConfigText.employeeDeactivateQuestion("Ana")
        assertTrue(text.contains("Ana"))
        assertTrue(text.contains("saem da escala"), text)
        assertTrue(text.contains("lançadas à mão"), text)
        assertTrue(text.contains("reativar não as traz de volta"), text)
        assertFalse(text.contains("dá para reativar depois"), text)
    }

    @Test
    fun phoneOutsideThePatternIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.fillNew(phone = "11 98765-abcd")
            state.save()
            assertEquals(StaffConfigText.PHONE_INVALID, state.fieldErrors["phone"])
            assertTrue(source.employeeCreates.isEmpty())
            state.phone = "+55 (11) 98765-4321"
            state.save()
            runCurrent()
            assertEquals("+55 (11) 98765-4321", source.employeeCreates.single().phone)
        }

    @Test
    fun requiredFieldsAreRefusedWithoutNetwork() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.startCreate()
            state.save()
            assertEquals(RoomRegistryText.REQUIRED, state.fieldErrors["name"])
            assertEquals(RoomRegistryText.REQUIRED, state.fieldErrors["position"])
            assertEquals(StaffConfigText.EMPLOYEE_DEPARTMENT_REQUIRED, state.fieldErrors["departmentId"])
            assertTrue(source.employeeCreates.isEmpty())
        }

    @Test
    fun deactivateAndReactivateRefreshTheRow() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.askToggle(source.employees.first())
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf(EMPLOYEE_ANA to false), source.employeeToggles)
            assertTrue(state.visible.isEmpty())
            assertEquals(StaffConfigText.EMPLOYEE_DEACTIVATED, state.message)
            state.showInactive = true
            state.askToggle(state.items.first { it.id.toString() == EMPLOYEE_ANA })
            state.confirmToggle()
            runCurrent()
            assertEquals(EMPLOYEE_ANA to true, source.employeeToggles.last())
            assertTrue(state.items.first { it.id.toString() == EMPLOYEE_ANA }.active)
            assertEquals(StaffConfigText.EMPLOYEE_REACTIVATED, state.message)
        }

    @Test
    fun personalDataStaysOutOfToString() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.edit(source.employees.first())
            runCurrent()
            state.name = "Maria Segredo"
            state.email = "maria@segredo.test"
            state.phone = "+55 11 90000-0000"
            val texts =
                listOf(
                    state.toString(),
                    EmployeeInput(DEPARTMENT_RECEPTION, state.name, "x", state.email, state.phone, null).toString(),
                )
            texts.forEach { text ->
                listOf("Maria Segredo", "maria@segredo.test", "+55 11 90000-0000", "Ana Souza").forEach {
                    assertFalse(text.contains(it), "$it em $text")
                }
            }
        }

    @Test
    fun preconditionFailedRereadsTheForm() =
        runTest {
            val source = FakeStaffConfigSource()
            val state = state(source)
            state.edit(source.employees.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.position = "Outro"
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            state.save()
            runCurrent()
            assertEquals(1, source.employeeUpdates.size, "nada é regravado sozinho")
            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            state.edit(source.employees.first())
            runCurrent()
            assertEquals("Recepcionista", state.position)
            assertEquals(2, source.employeeOneReads.size)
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
            assertEquals(1, source.employeeCreates.size, "um clique, uma requisição")
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.employeeCreates.size)
        }

    @Test
    fun doubleClickOnToggleSendsOnce() =
        runTest {
            val source = FakeStaffConfigSource().apply { gate = CompletableDeferred() }
            val state = state(source)
            state.askToggle(source.employees.first())
            state.confirmToggle()
            state.askToggle(source.employees.first())
            state.confirmToggle()
            runCurrent()
            assertEquals(1, source.employeeToggles.size)
            source.gate?.complete(Unit)
            runCurrent()
        }

    @Test
    fun withoutManagePermissionTheListIsReadOnly() =
        runTest {
            val state = state(FakeStaffConfigSource(), permissions = setOf(STAFF_EMPLOYEES_READ))
            assertFalse(state.canManage)
            state.startCreate()
            assertFalse(state.formOpen)
        }
}
