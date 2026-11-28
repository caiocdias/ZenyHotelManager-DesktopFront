package com.zeny.desktop.app.management

import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.GrantInput
import com.zeny.desktop.core.facade.LimitInput
import com.zeny.desktop.core.facade.RoleInput
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.RoleGrantResponse
import com.zeny.desktop.sdk.model.RoleResponse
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

@OptIn(ExperimentalCoroutinesApi::class)
class RoleEditorStateTest {
    private val saved = mutableListOf<Pair<RoleResponse, Boolean>>()

    private fun TestScope.editor(
        source: FakeAccessSource,
        roleId: String? = null,
        permissions: Set<String> = MANAGER_SESSION,
        approve: suspend (ApprovableAction<RoleResponse>) -> ApiResponse<RoleResponse>? = { it.run(null) },
    ) = RoleEditorState(source, backgroundScope, permissions, roleId, approve) { role, created ->
        saved += role to created
    }.also { runCurrent() }

    private fun RoleEditorState.row(code: String): PermissionRow =
        groups.flatMap { it.permissions }.first { it.code == code }

    private fun RoleEditorState.limit(
        code: String,
        key: String,
    ): LimitRow = row(code).limits.first { it.key == key }

    @Test
    fun catalogIsGroupedByModuleWithLabels() =
        runTest {
            val state = editor(FakeAccessSource())

            assertEquals(
                listOf("billing", "iam", "rates", "housekeeping", "spa"),
                state.groups.map { it.module },
            )
            assertEquals(
                listOf("Faturamento", "Usuários e acesso", "Tarifas", "Governança", "Outro (spa)"),
                state.groups.map { it.label },
            )
            val billing = state.groups.first { it.module == "billing" }
            assertEquals(
                listOf(P_POSTINGS_CREATE, P_POSTINGS_REVERSE, P_POSTINGS_ADJUST),
                billing.permissions.map { it.code },
            )
            assertEquals("Lançar na conta", billing.permissions[0].label)
            assertFalse(billing.permissions[0].sensitive)
            assertTrue(billing.permissions[1].sensitive)
            assertEquals(RolesText.SENSITIVE, "sensível")
            assertEquals("Auditoria", moduleLabel("audit"))
            assertEquals("Recepção", moduleLabel("frontdesk"))
        }

    @Test
    fun permissionOutsideOwnIsNotGrantable() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source)
            val reverse = state.row(P_POSTINGS_REVERSE)
            assertFalse(reverse.grantable)
            assertEquals("Você não tem esta permissão", reverse.disabledReason)
            assertNull(state.row(P_POSTINGS_CREATE).disabledReason)

            state.toggle(P_POSTINGS_REVERSE)
            assertFalse(state.row(P_POSTINGS_REVERSE).granted)
            state.name = "Caixa"
            state.save()
            runCurrent()
            assertEquals(
                emptyList(),
                source.calls
                    .single()
                    .input
                    ?.grants,
            )
        }

    @Test
    fun readGrantMissingADeclaredLimitKeyIsSentAsReadUntilItIsEdited() =
        runTest {
            val partial =
                managerRole().copy(
                    grants = listOf(grantOf(P_DISCOUNT, RoleGrantResponse.Scope.OWN, maxOf("max_percent", "12.5"))),
                )
            val source = FakeAccessSource(roles = mutableListOf(partial))
            val state = editor(source, ROLE_MANAGER)
            // A tela mostra o teto zero da chave que faltou, mas a concessão não tocada não a envia.
            assertEquals(
                listOf("12,5", "0"),
                state.row(P_DISCOUNT).limits.map { it.maxText },
            )
            state.name = "Gerente geral"
            state.save()
            runCurrent()
            assertEquals(
                listOf(GrantInput(P_DISCOUNT, "OWN", listOf(LimitInput("max_percent", "12.5", false)))),
                source.calls
                    .single()
                    .input
                    ?.grants,
            )

            // Editada (aqui, o escopo), a concessão leva todas as chaves declaradas.
            state.setScope(P_DISCOUNT, "ALL")
            state.save()
            runCurrent()
            assertEquals(
                listOf(LimitInput("max_percent", "12.5", false), LimitInput("max_nights", "0", false)),
                source.calls
                    .last()
                    .input
                    ?.grants
                    ?.single()
                    ?.limits,
            )
        }

    @Test
    fun editKeepsUntouchedGrantsScopesAndLimits() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source, ROLE_MANAGER)
            assertEquals("Gerente", state.name)
            assertTrue(state.row(P_POSTINGS_REVERSE).granted)
            assertFalse(state.row(P_POSTINGS_REVERSE).editable, "concessão fora das efetivas fica só leitura")

            state.toggle(P_POSTINGS_REVERSE)
            assertTrue(state.row(P_POSTINGS_REVERSE).granted, "não pode ser desmarcada por quem não a tem")
            state.setUnlimited(P_POSTINGS_REVERSE, "max_amount", false)
            state.setScope(P_POSTINGS_REVERSE, "OWN")
            state.name = "Gerente geral"
            state.save()
            runCurrent()

            val call = source.calls.single()
            assertEquals("update", call.kind)
            assertEquals(ROLE_MANAGER, call.id)
            assertEquals("\"read-1\"", call.etag)
            assertEquals(
                RoleInput(
                    name = "Gerente geral",
                    description = "Toda a operação",
                    grants =
                        listOf(
                            GrantInput(P_POSTINGS_REVERSE, "ALL", listOf(LimitInput("max_amount", null, true))),
                            GrantInput(
                                P_DISCOUNT,
                                "OWN",
                                listOf(LimitInput("max_percent", "12.5", false), LimitInput("max_nights", "3", false)),
                            ),
                            GrantInput(P_TASKS_EXECUTE, "OWN", emptyList()),
                        ),
                ),
                call.input,
            )
            assertEquals(RolesText.SAVED, state.message)
            assertEquals(1, saved.size)
            assertFalse(saved.single().second)
        }

    @Test
    fun theSavedResponseBecomesTheNextVersion() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source, ROLE_MANAGER)
            state.name = "Gerente A"
            state.save()
            runCurrent()
            state.name = "Gerente B"
            state.save()
            runCurrent()
            assertEquals(listOf("\"read-1\"", "\"saved-1\""), source.calls.map { it.etag })
        }

    @Test
    fun newGrantSendsEveryDeclaredLimitKey() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source)
            state.toggle(P_DISCOUNT)
            state.toggle(P_SPA)
            assertEquals("ALL", state.row(P_DISCOUNT).scope, "nasce em ALL se suportado")
            assertEquals("OWN", state.row(P_SPA).scope, "senão no primeiro escopo do catálogo")
            assertEquals("0", state.limit(P_DISCOUNT, "max_percent").maxText)
            assertEquals("%", state.limit(P_DISCOUNT, "max_percent").unitLabel)
            assertEquals("quantidade", state.limit(P_DISCOUNT, "max_nights").unitLabel)
            state.name = "Desconto"
            state.save()
            runCurrent()

            assertEquals(
                listOf(
                    GrantInput(
                        P_DISCOUNT,
                        "ALL",
                        listOf(LimitInput("max_percent", "0", false), LimitInput("max_nights", "0", false)),
                    ),
                    GrantInput(P_SPA, "OWN", emptyList()),
                ),
                source.calls
                    .single()
                    .input
                    ?.grants,
            )
            assertEquals("create", source.calls.single().kind)
            assertTrue(saved.single().second)
        }

    @Test
    fun limitValueFollowsTheUnit() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source)
            state.name = "Caixa"
            state.toggle(P_POSTINGS_ADJUST)
            state.toggle(P_DISCOUNT)
            assertEquals("R$", state.limit(P_POSTINGS_ADJUST, "max_amount").unitLabel)

            for (
            (code, key, typed) in
            listOf(
                Triple(P_POSTINGS_ADJUST, "max_amount", "10.555"),
                Triple(P_DISCOUNT, "max_percent", "100.5"),
                Triple(P_DISCOUNT, "max_nights", "1.5"),
                Triple(P_DISCOUNT, "max_nights", "abc"),
            )
            ) {
                state.setLimitMax(code, key, typed)
                state.save()
                runCurrent()
                val error = state.limit(code, key).error
                assertNotNull(error, "$typed é recusado")
                assertFalse(typed in error, "a mensagem não repete o valor")
                assertTrue(source.calls.isEmpty(), "sem rede")
                state.setLimitMax(code, key, "0")
            }

            state.setLimitMax(P_POSTINGS_ADJUST, "max_amount", "10,55")
            state.setLimitMax(P_DISCOUNT, "max_percent", "100")
            state.setUnlimited(P_DISCOUNT, "max_nights", true)
            state.save()
            runCurrent()

            assertEquals(
                listOf(
                    GrantInput(P_POSTINGS_ADJUST, "ALL", listOf(LimitInput("max_amount", "10.55", false))),
                    GrantInput(
                        P_DISCOUNT,
                        "ALL",
                        listOf(LimitInput("max_percent", "100", false), LimitInput("max_nights", null, true)),
                    ),
                ),
                source.calls
                    .single()
                    .input
                    ?.grants,
            )
        }

    @Test
    fun scopeOffersOnlyTheCatalogScopes() =
        runTest {
            val state = editor(FakeAccessSource())
            state.toggle(P_POSTINGS_CREATE)
            assertEquals(listOf(ScopeChoice("ALL", "Todos")), state.row(P_POSTINGS_CREATE).scopeChoices)
            state.setScope(P_POSTINGS_CREATE, "OWN")
            assertEquals("ALL", state.row(P_POSTINGS_CREATE).scope)
            state.toggle(P_DISCOUNT)
            assertEquals(
                listOf(ScopeChoice("OWN", "Só os próprios registros"), ScopeChoice("ALL", "Todos")),
                state.row(P_DISCOUNT).scopeChoices,
            )
            state.setScope(P_DISCOUNT, "OWN")
            assertEquals("OWN", state.row(P_DISCOUNT).scope)
        }

    @Test
    fun ownExecuteShowsTheAttendantNotice() =
        runTest {
            val state = editor(FakeAccessSource(), ROLE_MANAGER)
            val notice =
                "No escopo 'Só os próprios registros', vale no app da camareira: no desktop, as tarefas não aparecem."
            assertEquals(listOf(notice), state.row(P_TASKS_EXECUTE).notices)
            state.setScope(P_TASKS_EXECUTE, "ALL")
            assertEquals(emptyList(), state.row(P_TASKS_EXECUTE).notices)
        }

    @Test
    fun damagesManageShowsTheWarning() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source)
            assertEquals(emptyList(), state.row(P_DAMAGES).notices)
            state.toggle(P_DAMAGES)
            assertEquals(
                listOf("Esta permissão lança danos na conta do hóspede sem precisar de Lançar na conta."),
                state.row(P_DAMAGES).notices,
            )

            source.catalog = accessCatalog().filter { it.code != P_POSTINGS_CREATE }
            val withoutLabel = editor(source)
            withoutLabel.toggle(P_DAMAGES)
            assertEquals(
                listOf("Esta permissão lança danos na conta do hóspede sem precisar de billing.postings.create."),
                withoutLabel.row(P_DAMAGES).notices,
            )
        }

    @Test
    fun grantExceedingOwnShowsTheRefusal() =
        runTest {
            val source = FakeAccessSource()
            source.failWith = ApiError.Problem(403, "GRANT_EXCEEDS_OWN_PERMISSIONS", null, emptyList())
            val state = editor(source, ROLE_MANAGER)
            state.setLimitMax(P_DISCOUNT, "max_percent", "50")
            state.save()
            runCurrent()

            assertEquals("Você não pode conceder permissões que não tem.", state.message)
            assertEquals("50", state.limit(P_DISCOUNT, "max_percent").maxText, "o formulário fica")
            assertEquals("Gerente", state.name)
            assertFalse(state.saving)
            assertTrue(state.canSave)
            assertTrue(saved.isEmpty())
        }

    @Test
    fun duplicateNameMarksTheField() =
        runTest {
            val source = FakeAccessSource()
            source.failWith = ApiError.Problem(409, "ROLE_NAME_ALREADY_IN_USE", null, emptyList())
            val state = editor(source)
            state.name = "Gerente"
            state.save()
            runCurrent()
            assertEquals("Já existe um perfil de acesso com este nome.", state.fieldErrors["name"])
        }

    @Test
    fun approvalRequiredRetriesOnceWithTheToken() =
        runTest {
            val source = FakeAccessSource().apply { needsApproval = true }
            val coordinator = ApprovalCoordinator({ _, _ -> "tok" }, emptyFlow(), backgroundScope)
            val state = editor(source, ROLE_MANAGER, approve = coordinator::run)
            state.name = "Gerente geral"
            state.save()
            runCurrent()
            assertNotNull(coordinator.dialog)
            coordinator.login = "admin"
            coordinator.pin = "1234"
            coordinator.reason = "Ajuste de perfil"
            coordinator.confirm()
            runCurrent()

            assertEquals(listOf<String?>(null, "tok"), source.calls.map { it.token })
            assertEquals(setOf<String?>("\"read-1\""), source.calls.map { it.etag }.toSet())
            assertEquals(1, saved.size)
            assertFalse(state.saving)
        }

    @Test
    fun cancelledApprovalKeepsTheForm() =
        runTest {
            val source = FakeAccessSource().apply { needsApproval = true }
            val coordinator = ApprovalCoordinator({ _, _ -> "tok" }, emptyFlow(), backgroundScope)
            val state = editor(source, ROLE_MANAGER, approve = coordinator::run)
            state.name = "Gerente geral"
            state.save()
            runCurrent()
            coordinator.cancel()
            runCurrent()
            assertEquals(listOf<String?>(null), source.calls.map { it.token })
            assertEquals("Gerente geral", state.name)
            assertTrue(saved.isEmpty())
            assertFalse(state.saving)
        }

    @Test
    fun createIsSentOncePerClickWhileInFlight() =
        runTest {
            val source = FakeAccessSource()
            val gate = CompletableDeferred<Unit>()
            source.gate = gate
            val state = editor(source)
            state.name = "Novo"
            state.save()
            runCurrent()
            state.save()
            runCurrent()
            assertTrue(state.saving)
            assertFalse(state.canSave)
            assertEquals(1, source.calls.size)
            gate.complete(Unit)
            runCurrent()
            assertEquals(1, source.calls.size)
            assertEquals(1, saved.size)
            assertFalse(state.saving)
        }

    @Test
    fun preconditionFailedOffersReload() =
        runTest {
            val source = FakeAccessSource()
            source.failWith = ApiError.PreconditionFailed(null)
            val state = editor(source, ROLE_MANAGER)
            state.name = "Gerente geral"
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            assertEquals(ApiError.PreconditionFailed(null).userMessage, state.message)
            assertFalse(state.canSave)
            state.save()
            runCurrent()
            assertEquals(1, source.calls.size, "nenhuma regravação automática")

            state.reload()
            runCurrent()
            assertEquals(listOf(ROLE_MANAGER, ROLE_MANAGER), source.roleReads)
            assertEquals("Gerente", state.name, "a edição é descartada")
            assertFalse(state.staleOffered)
            assertTrue(state.canSave)
        }

    @Test
    fun responseWithoutEtagOffersReload() =
        runTest {
            val source = FakeAccessSource().apply { noEtag = true }
            val state = editor(source, ROLE_MANAGER)
            state.name = "Gerente geral"
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            assertEquals(1, saved.size, "a escrita aconteceu: a lista é relida")
        }

    @Test
    fun localValidationKeepsTheRequestOff() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source)
            state.name = "  "
            state.description = "x".repeat(501)
            state.save()
            runCurrent()
            assertEquals(RolesText.NAME_REQUIRED, state.fieldErrors["name"])
            assertEquals(RolesText.DESCRIPTION_TOO_LONG, state.fieldErrors["description"])
            state.name = "x".repeat(101)
            state.save()
            runCurrent()
            assertEquals(RolesText.NAME_TOO_LONG, state.fieldErrors["name"])
            assertTrue(source.calls.isEmpty())
        }

    @Test
    fun withoutCatalogPermissionTheEditorIsReadOnly() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source, ROLE_MANAGER, MANAGER_SESSION - P_PERMISSIONS_READ)
            assertEquals(0, source.catalogReads)
            assertEquals("Sem acesso ao catálogo de permissões", state.catalogNotice)
            assertTrue(state.readOnly)
            assertFalse(state.canSave)
            assertEquals(3, state.grantCount)
            state.name = "Outro nome"
            state.save()
            runCurrent()
            assertTrue(source.calls.isEmpty())
        }

    @Test
    fun withoutManagePermissionTheEditorIsReadOnly() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source, ROLE_MANAGER, setOf(P_ROLES_READ, P_PERMISSIONS_READ))
            assertTrue(state.readOnly)
            assertFalse(state.row(P_DISCOUNT).editable)
            state.save()
            runCurrent()
            assertTrue(source.calls.isEmpty())
        }

    @Test
    fun systemRoleOpensReadOnly() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source, ROLE_ADMIN)
            assertTrue(state.readOnly)
            state.save()
            runCurrent()
            assertTrue(source.calls.isEmpty())
        }

    @Test
    fun uncheckingAndCheckingAgainRestoresTheReadGrant() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source, ROLE_MANAGER)
            state.toggle(P_DISCOUNT)
            assertFalse(state.row(P_DISCOUNT).granted)
            state.toggle(P_DISCOUNT)
            assertEquals("12,5", state.limit(P_DISCOUNT, "max_percent").maxText)
            state.save()
            runCurrent()
            assertEquals(
                GrantInput(
                    P_DISCOUNT,
                    "OWN",
                    listOf(LimitInput("max_percent", "12.5", false), LimitInput("max_nights", "3", false)),
                ),
                source.calls
                    .single()
                    .input
                    ?.grants
                    ?.first { it.permission == P_DISCOUNT },
            )
        }
}
