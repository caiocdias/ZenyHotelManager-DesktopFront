package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.sdk.model.RoleResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RolesStateTest {
    private fun TestScope.roles(
        source: AccessSource,
        permissions: Set<String> = MANAGER_SESSION,
    ) = RolesState(source, backgroundScope, permissions).also { runCurrent() }

    private fun RolesState.role(id: String): RoleResponse = items.first { it.id.toString() == id }

    @Test
    fun listShowsActiveByDefaultAndInactiveOnDemand() =
        runTest {
            val state = roles(FakeAccessSource())
            assertEquals(listOf(ROLE_ADMIN, ROLE_MANAGER), state.visible.map { it.id.toString() })
            state.showInactive = true
            assertEquals(listOf(ROLE_ADMIN, ROLE_MANAGER, ROLE_OLD), state.visible.map { it.id.toString() })
            assertEquals("Recepção antiga (inativo)", roleLabel("Recepção antiga", active = false))
            assertEquals("Gerente", roleLabel("Gerente", active = true))
            assertEquals("Gerente", state.templateOf(state.role(ROLE_MANAGER)))
            assertNull(state.templateOf(roleOf(ROLE_NEW, "Sem modelo")))

            assertEquals(
                listOf(
                    "Administrador",
                    "Gerente",
                    "Recepcionista",
                    "Governanta",
                    "Camareira",
                    "Manutenção",
                    "Garçom",
                    "Caixa A&B",
                    "Cozinha/Bar",
                    "Comercial/Eventos",
                    "Almoxarife",
                    "Financeiro",
                ),
                RoleResponse.Template.entries.map { templateLabel(it.value) },
            )
            assertEquals("Outro (CONCIERGE)", templateLabel("CONCIERGE"))
        }

    @Test
    fun systemRoleIsReadOnly() =
        runTest {
            val source = FakeAccessSource()
            val state = roles(source)
            val admin = state.role(ROLE_ADMIN)
            assertFalse(state.canEdit(admin))
            assertFalse(state.canToggle(admin))
            assertTrue(state.canEdit(state.role(ROLE_MANAGER)))
            state.askToggle(admin)
            assertNull(state.pendingToggle)
            state.open(admin)
            runCurrent()
            val editor = assertNotNull(state.editor)
            assertTrue(editor.readOnly)
            editor.save()
            runCurrent()
            assertTrue(source.calls.isEmpty())
        }

    @Test
    fun duplicateSendsNameAndOptionalDescription() =
        runTest {
            val source = FakeAccessSource()
            val state = roles(source)
            state.askDuplicate(state.role(ROLE_MANAGER))
            assertNotNull(state.duplicating)
            state.duplicateName = "Gerente noite"
            state.duplicateDescription = "  "
            state.confirmDuplicate()
            runCurrent()

            val call = source.calls.single()
            assertEquals(
                RoleCall("duplicate", ROLE_MANAGER, name = "Gerente noite", description = null, token = null),
                call,
            )
            assertNull(state.duplicating)
            assertEquals(RolesText.DUPLICATED, state.message)
            assertEquals(2, source.listReads, "a lista é relida")

            state.askDuplicate(state.role(ROLE_MANAGER))
            state.duplicateName = "Gerente dia"
            state.duplicateDescription = "Turno do dia"
            state.confirmDuplicate()
            runCurrent()
            assertEquals("Turno do dia", source.calls.last().description)
        }

    @Test
    fun duplicateRefusalMarksTheNameAndKeepsTheDialog() =
        runTest {
            val source = FakeAccessSource()
            source.failWith = ApiError.Problem(409, "ROLE_NAME_ALREADY_IN_USE", null, emptyList())
            val state = roles(source)
            state.askDuplicate(state.role(ROLE_MANAGER))
            state.duplicateName = "Gerente"
            state.confirmDuplicate()
            runCurrent()
            assertNotNull(state.duplicating)
            assertEquals("Já existe um perfil de acesso com este nome.", state.duplicateErrors["name"])

            state.duplicateName = ""
            state.confirmDuplicate()
            runCurrent()
            assertEquals(RolesText.NAME_REQUIRED, state.duplicateErrors["name"])
            assertEquals(1, source.calls.size)
        }

    @Test
    fun duplicateIsSentOncePerClickWhileInFlight() =
        runTest {
            val source = FakeAccessSource()
            val gate = CompletableDeferred<Unit>()
            source.gate = gate
            val state = roles(source)
            state.askDuplicate(state.role(ROLE_MANAGER))
            state.duplicateName = "Cópia"
            state.confirmDuplicate()
            runCurrent()
            state.confirmDuplicate()
            runCurrent()
            assertEquals(1, source.calls.size)
            gate.complete(Unit)
            runCurrent()
            assertEquals(1, source.calls.size)
        }

    @Test
    fun deactivateAndReactivateAskConfirmationAndReload() =
        runTest {
            val source = FakeAccessSource()
            val state = roles(source)
            state.askToggle(state.role(ROLE_MANAGER))
            assertNotNull(state.pendingToggle)
            assertTrue(source.calls.isEmpty(), "nada vai antes da confirmação")
            state.confirmToggle()
            runCurrent()
            assertEquals(RoleCall("deactivate", ROLE_MANAGER, token = null), source.calls.single())
            assertEquals(RolesText.DEACTIVATED, state.message)
            assertEquals(2, source.listReads)
            assertFalse(state.role(ROLE_MANAGER).active)

            state.showInactive = true
            state.askToggle(state.role(ROLE_OLD))
            state.cancelToggle()
            assertNull(state.pendingToggle)
            state.askToggle(state.role(ROLE_OLD))
            state.confirmToggle()
            runCurrent()
            assertEquals(RoleCall("reactivate", ROLE_OLD, token = null), source.calls.last())
            assertEquals(RolesText.REACTIVATED, state.message)
            assertEquals(3, source.listReads)
        }

    @Test
    fun createdRoleClosesTheEditorAndReloadsTheList() =
        runTest {
            val source = FakeAccessSource()
            val state = roles(source)
            state.startCreate()
            runCurrent()
            val editor = assertNotNull(state.editor)
            editor.name = "Novo perfil"
            editor.save()
            runCurrent()
            assertNull(state.editor)
            assertEquals(RolesText.CREATED, state.message)
            assertTrue(state.items.any { it.id.toString() == ROLE_NEW })
        }

    @Test
    fun readOnlyWithoutManagePermission() =
        runTest {
            val source = FakeAccessSource()
            val state = roles(source, setOf(P_ROLES_READ, P_PERMISSIONS_READ))
            assertFalse(state.canManage)
            state.startCreate()
            assertNull(state.editor)
            state.askToggle(state.role(ROLE_MANAGER))
            assertNull(state.pendingToggle)
            state.askDuplicate(state.role(ROLE_MANAGER))
            assertNull(state.duplicating)
            assertFalse(state.canEdit(state.role(ROLE_MANAGER)))

            state.open(state.role(ROLE_MANAGER))
            runCurrent()
            val editor = assertNotNull(state.editor)
            assertTrue(editor.readOnly)
            editor.save()
            runCurrent()
            assertTrue(source.calls.isEmpty())
        }

    @Test
    fun listFailureOffersRetry() =
        runTest {
            val source =
                object : AccessSource by FakeAccessSource() {
                    var fail = true

                    override suspend fun roles(): List<RoleResponse> {
                        if (fail) throw ApiError.Network(IllegalStateException("x"))
                        return accessRoles()
                    }
                }
            val state = roles(source)
            assertNotNull(state.error)
            source.fail = false
            state.reload()
            runCurrent()
            assertNull(state.error)
            assertEquals(3, state.items.size)
        }
}
