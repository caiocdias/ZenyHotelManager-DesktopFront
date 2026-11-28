package com.zeny.desktop.app.management

import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.sdk.model.UserResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val GOOD_PASSWORD = "Provisoria#2026"
private const val GOOD_PIN = "482913"

@OptIn(ExperimentalCoroutinesApi::class)
class UserFormStateTest {
    private val saved = mutableListOf<Pair<UserResponse, Boolean>>()

    private fun TestScope.form(
        source: AccessSource,
        userId: String? = null,
        permissions: Set<String> = MANAGER_SESSION,
        approve: UserApprove = { it.run(null) },
    ) = UserFormState(source, backgroundScope, permissions, userId, approve) { user, created ->
        saved += user to created
    }.also { runCurrent() }

    private fun UserFormState.secrets() = listOf(password, passwordConfirm, pin, pinConfirm)

    private fun UserFormState.fillValid() {
        login = "carla.dias"
        name = "Carla Dias"
        password = GOOD_PASSWORD
        passwordConfirm = GOOD_PASSWORD
    }

    @Test
    fun invalidLoginPasswordOrPinIsALocalError() =
        runTest {
            val source = FakeAccessSource()
            val state = form(source)
            state.fillValid()

            state.login = "ab"
            state.create()
            assertEquals(UsersText.LOGIN_INVALID, state.fieldErrors["login"])
            state.login = "carla dias"
            state.create()
            assertEquals(UsersText.LOGIN_INVALID, state.fieldErrors["login"])

            state.login = "carla.dias"
            state.password = "onzeletras1"
            state.passwordConfirm = "onzeletras1"
            state.create()
            assertEquals(UsersText.PASSWORD_INVALID, state.fieldErrors["password"])
            assertFalse(state.fieldErrors.values.any { "onzeletras1" in it })

            state.password = GOOD_PASSWORD
            state.passwordConfirm = "Outra#Senha2026"
            state.create()
            assertEquals(UsersText.PASSWORD_MISMATCH, state.fieldErrors["password"])

            state.passwordConfirm = GOOD_PASSWORD
            state.pin = "12a4"
            state.pinConfirm = "12a4"
            state.create()
            assertEquals(UsersText.PIN_INVALID, state.fieldErrors["pin"])
            assertFalse(state.fieldErrors.values.any { "12a4" in it || GOOD_PASSWORD in it })

            state.pin = "1234"
            state.pinConfirm = "4321"
            state.create()
            assertEquals(UsersText.PIN_MISMATCH, state.fieldErrors["pin"])

            state.name = "  "
            state.create()
            assertEquals(UsersText.NAME_REQUIRED, state.fieldErrors["name"])
            runCurrent()
            assertEquals(emptyList(), source.userCalls)
        }

    @Test
    fun duplicateLoginMarksTheField() =
        runTest {
            val source = FakeAccessSource()
            val state = form(source)
            state.fillValid()
            source.failWith = ApiError.Problem(409, "LOGIN_ALREADY_IN_USE", null, emptyList())
            state.create()
            runCurrent()
            assertEquals("Já existe um usuário com este login.", state.fieldErrors["login"])
            assertEquals("carla.dias", state.login)
            assertEquals("", state.password)
            assertFalse(state.saving)
        }

    @Test
    fun rolesKeepTheReadInactiveRoles() =
        runTest {
            val source = FakeAccessSource()
            val state = form(source, USER_BIA)
            // Bia tem "Gerente" e o inativo "Recepção antiga"; o inativo aparece, marcado, com "(inativo)".
            assertEquals(
                listOf(
                    RoleChoice(ROLE_ADMIN, "Administrador", false),
                    RoleChoice(ROLE_MANAGER, "Gerente", true),
                    RoleChoice(ROLE_OLD, "Recepção antiga (inativo)", true),
                ),
                state.roleChoices,
            )
            state.toggleRole(ROLE_ADMIN)
            state.saveRoles()
            runCurrent()
            val call = source.userCalls.single()
            assertEquals(setOf(ROLE_ADMIN, ROLE_MANAGER, ROLE_OLD), call.roleIds?.toSet())
            assertEquals("\"uread-1\"", call.etag)

            // O ETag da resposta vira a versão da escrita seguinte, inclusive a do nome.
            state.name = "Bia Souza Lima"
            state.saveName()
            runCurrent()
            assertEquals("\"usaved-1\"", source.userCalls.last().etag)
            assertEquals("Bia Souza Lima", source.userCalls.last().name)
            assertEquals(listOf(false, false), saved.map { it.second })
            state.saveRoles()
            runCurrent()
            assertEquals("\"usaved-2\"", source.userCalls.last().etag)
        }

    @Test
    fun withoutRolesReadTheRolesAreReadOnly() =
        runTest {
            val source = FakeAccessSource()
            val state = form(source, USER_BIA, permissions = setOf(P_USERS_READ, P_USERS_MANAGE))
            assertEquals(0, source.listReads)
            assertTrue(state.rolesReadOnly)
            assertEquals(listOf(ROLE_MANAGER, ROLE_OLD), state.roleChoices.map { it.id })
            state.toggleRole(ROLE_MANAGER)
            state.saveRoles()
            runCurrent()
            assertTrue(state.roleChoices.all { it.selected })
            assertEquals(emptyList(), source.userCalls)
            // O nome ainda se edita.
            state.name = "Bia"
            state.saveName()
            runCurrent()
            assertEquals("name", source.userCalls.single().kind)
        }

    @Test
    fun roleExceedingOwnShowsTheRefusal() =
        runTest {
            val source = FakeAccessSource()
            val state = form(source, USER_BIA)
            state.toggleRole(ROLE_ADMIN)
            source.failWith = ApiError.Problem(403, "GRANT_EXCEEDS_OWN_PERMISSIONS", null, emptyList())
            state.saveRoles()
            runCurrent()
            assertEquals("Você não pode conceder permissões que não tem.", state.message)
            assertTrue(state.roleChoices.first { it.id == ROLE_ADMIN }.selected)
            assertFalse(state.staleOffered)

            source.failWith = ApiError.Problem(403, "ADMINISTRATOR_REQUIRED", null, emptyList())
            state.saveRoles()
            runCurrent()
            assertEquals("Esta ação exige um administrador.", state.message)
        }

    @Test
    fun preconditionFailedOffersReload() =
        runTest {
            val source = FakeAccessSource()
            val state = form(source, USER_BIA)
            state.name = "Outro nome"
            source.failWith = ApiError.PreconditionFailed(null)
            state.saveName()
            runCurrent()
            assertTrue(state.staleOffered)
            assertEquals("Alguém alterou este registro. Recarregue e tente de novo.", state.message)
            assertFalse(state.canSave)
            state.saveName()
            runCurrent()
            assertEquals(1, source.userCalls.size)

            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            assertEquals("Bia Souza", state.name)
            assertEquals(2, source.userReads.size)
            state.saveName()
            runCurrent()
            assertEquals("\"uread-2\"", source.userCalls.last().etag)
        }

    @Test
    fun responseWithoutEtagOffersReload() =
        runTest {
            val source = FakeAccessSource().apply { noEtag = true }
            val state = form(source, USER_BIA)
            state.name = "Bia Lima"
            state.saveName()
            runCurrent()
            assertTrue(state.staleOffered)
            assertEquals(1, saved.size)
        }

    @Test
    fun approvalRequiredRetriesOnceWithTheToken() =
        runTest {
            val source = FakeAccessSource().apply { needsApproval = true }
            val coordinator = ApprovalCoordinator({ _, _ -> "tok" }, emptyFlow(), backgroundScope)
            val state = form(source, approve = { coordinator.run(it) })
            state.fillValid()
            state.create()
            runCurrent()
            assertNotNull(coordinator.dialog)
            coordinator.login = "admin"
            coordinator.pin = "1234"
            coordinator.reason = "Novo funcionário"
            coordinator.confirm()
            runCurrent()
            assertEquals(listOf<String?>(null, "tok"), source.userCalls.map { it.token })
            assertEquals(listOf(true), saved.map { it.second })
            assertFalse(state.saving)
        }

    @Test
    fun cancelledApprovalKeepsTheFormButNotTheSecrets() =
        runTest {
            val source = FakeAccessSource().apply { needsApproval = true }
            val coordinator = ApprovalCoordinator({ _, _ -> "tok" }, emptyFlow(), backgroundScope)
            val state = form(source, approve = { coordinator.run(it) })
            state.fillValid()
            state.create()
            runCurrent()
            coordinator.cancel()
            runCurrent()
            assertEquals(listOf<String?>(null), source.userCalls.map { it.token })
            assertEquals("carla.dias", state.login)
            assertEquals(listOf("", "", "", ""), state.secrets())
            assertTrue(saved.isEmpty())
            assertFalse(state.saving)
        }

    @Test
    fun createIsSentOncePerClickWhileInFlight() =
        runTest {
            val source = FakeAccessSource()
            val gate = CompletableDeferred<Unit>()
            source.gate = gate
            val state = form(source)
            state.fillValid()
            state.create()
            state.create()
            runCurrent()
            assertTrue(state.saving)
            assertEquals(1, source.userCalls.size)
            gate.complete(Unit)
            runCurrent()
            assertEquals(1, source.userCalls.size)
            assertFalse(state.saving)
            assertEquals(listOf(true), saved.map { it.second })
        }

    @Test
    fun readOnlyWithoutManagePermission() =
        runTest {
            val source = FakeAccessSource()
            val state = form(source, USER_BIA, permissions = setOf(P_USERS_READ, P_ROLES_READ))
            assertTrue(state.readOnly)
            assertFalse(state.canSave)
            state.toggleRole(ROLE_ADMIN)
            state.saveName()
            state.saveRoles()
            runCurrent()
            assertEquals(emptyList(), source.userCalls)
            assertFalse(state.roleChoices.first { it.id == ROLE_ADMIN }.selected)

            val creating = form(source, permissions = setOf(P_USERS_READ))
            creating.fillValid()
            creating.create()
            runCurrent()
            assertEquals(emptyList(), source.userCalls)
        }

    @Test
    fun secretFieldsAreClearedAfterRefusalAndClose() =
        runTest {
            val source = FakeAccessSource()
            val state = form(source)
            state.fillValid()
            state.pin = GOOD_PIN
            state.pinConfirm = GOOD_PIN
            source.failWith = ApiError.Problem(403, "ADMINISTRATOR_REQUIRED", null, emptyList())
            state.create()
            runCurrent()
            assertEquals(listOf("", "", "", ""), state.secrets())
            assertEquals("carla.dias", state.login)
            assertEquals("Esta ação exige um administrador.", state.message)

            state.password = GOOD_PASSWORD
            state.pin = GOOD_PIN
            state.close()
            assertEquals(listOf("", "", "", ""), state.secrets())

            // Reabrir (um formulário novo) nunca vem pré-preenchido.
            val reopened = form(source)
            assertEquals(listOf("", "", "", ""), reopened.secrets())
            assertNull(source.userCalls.single().id)
        }
}
