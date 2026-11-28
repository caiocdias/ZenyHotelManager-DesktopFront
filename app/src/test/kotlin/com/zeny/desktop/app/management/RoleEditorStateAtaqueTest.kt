package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GrantInput
import com.zeny.desktop.core.facade.LimitInput
import com.zeny.desktop.core.facade.RoleInput
import com.zeny.desktop.sdk.model.RoleGrantResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ataque do testador ao editor de concessões (M7 E05): reenvio do que a tela não tocou, permissões fora das efetivas,
 * chaves de limite, validação por unidade e marcar, desmarcar e remarcar.
 */
private const val ROLE_ATTACK = "0199d6b8-2a2e-7a3b-8c4d-5e6f7a8b9c09"

@OptIn(ExperimentalCoroutinesApi::class)
class RoleEditorStateAtaqueTest {
    private fun TestScope.editor(
        source: FakeAccessSource,
        roleId: String? = null,
        permissions: Set<String> = MANAGER_SESSION,
    ) = RoleEditorState(source, backgroundScope, permissions, roleId).also { runCurrent() }

    private fun RoleEditorState.row(code: String): PermissionRow =
        groups.flatMap { it.permissions }.first { it.code == code }

    private fun RoleEditorState.limit(
        code: String,
        key: String,
    ): LimitRow = row(code).limits.first { it.key == key }

    private fun FakeAccessSource.sentGrant(code: String): GrantInput? =
        calls
            .last()
            .input
            ?.grants
            ?.firstOrNull { it.permission == code }

    private fun TestScope.saveAndRun(state: RoleEditorState) {
        state.save()
        runCurrent()
    }

    @Test
    fun grantOutsideOwnPermissionsIgnoresEveryEditAttemptAndGoesAsRead() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source, ROLE_MANAGER)

            state.toggle(P_POSTINGS_REVERSE)
            state.toggle(P_POSTINGS_REVERSE)
            state.setScope(P_POSTINGS_REVERSE, "OWN")
            state.setUnlimited(P_POSTINGS_REVERSE, "max_amount", false)
            state.setLimitMax(P_POSTINGS_REVERSE, "max_amount", "1")
            saveAndRun(state)

            assertEquals(
                GrantInput(P_POSTINGS_REVERSE, "ALL", listOf(LimitInput("max_amount", null, true))),
                source.sentGrant(P_POSTINGS_REVERSE),
            )
        }

    @Test
    fun permissionOutsideOwnCannotBeCheckedOnANewRole() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source)
            state.name = "Caixa"

            state.toggle(P_POSTINGS_REVERSE)
            saveAndRun(state)

            assertEquals(
                emptyList(),
                source.calls
                    .single()
                    .input
                    ?.grants,
            )
        }

    @Test
    fun scopeChangeOnAReadGrantKeepsItsLimitsAsRead() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source, ROLE_MANAGER)

            state.setScope(P_DISCOUNT, "ALL")
            saveAndRun(state)

            assertEquals(
                GrantInput(
                    P_DISCOUNT,
                    "ALL",
                    listOf(LimitInput("max_percent", "12.5", false), LimitInput("max_nights", "3", false)),
                ),
                source.sentGrant(P_DISCOUNT),
            )
        }

    @Test
    fun scopeOutsideTheCatalogIsIgnored() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source, ROLE_MANAGER)

            state.setScope(P_DISCOUNT, "TEAM")
            state.setScope(P_SPA, "ALL")
            saveAndRun(state)

            assertEquals("OWN", source.sentGrant(P_DISCOUNT)?.scope)
        }

    @Test
    fun readGrantMissingADeclaredKeyGoesAsReadUntilEditedAndThenWithTheKeyAtZero() =
        runTest {
            val partial =
                roleOf(
                    ROLE_ATTACK,
                    "Parcial",
                    grants =
                        listOf(
                            grantOf(P_DISCOUNT, RoleGrantResponse.Scope.ALL, unlimitedOf("max_percent")),
                        ),
                )
            val source = FakeAccessSource(roles = (accessRoles() + partial).toMutableList())
            val state = editor(source, ROLE_ATTACK)
            assertEquals("0", state.limit(P_DISCOUNT, "max_nights").maxText, "a chave ausente aparece como teto 0")

            // Não tocada: vai exatamente como lida, sem a chave ausente (o servidor compara por igualdade, ADR 0016).
            state.name = "Parcial 2"
            saveAndRun(state)
            assertEquals(
                GrantInput(P_DISCOUNT, "ALL", listOf(LimitInput("max_percent", null, true))),
                source.sentGrant(P_DISCOUNT),
            )

            // Editada só a chave ausente: ela vai com o valor digitado e a lida, como foi lida.
            state.setLimitMax(P_DISCOUNT, "max_nights", "5")
            saveAndRun(state)
            assertEquals(
                listOf(LimitInput("max_percent", null, true), LimitInput("max_nights", "5", false)),
                source.sentGrant(P_DISCOUNT)?.limits,
            )

            // Num editor novo, editada a chave lida: a ausente é completada com teto 0.
            val other = FakeAccessSource(roles = (accessRoles() + partial).toMutableList())
            val edited = editor(other, ROLE_ATTACK)
            edited.setUnlimited(P_DISCOUNT, "max_percent", false)
            edited.setLimitMax(P_DISCOUNT, "max_percent", "20")
            saveAndRun(edited)
            assertEquals(
                listOf(LimitInput("max_percent", "20", false), LimitInput("max_nights", "0", false)),
                other.sentGrant(P_DISCOUNT)?.limits,
            )
        }

    @Test
    fun readLimitKeyUnknownToTheCatalogIsKeptAsRead() =
        runTest {
            val legacy =
                roleOf(
                    ROLE_ATTACK,
                    "Legado",
                    grants =
                        listOf(
                            grantOf(
                                P_DISCOUNT,
                                RoleGrantResponse.Scope.OWN,
                                maxOf("max_percent", "5"),
                                maxOf("max_nights", "2"),
                                maxOf("legacy_key", "7.25"),
                            ),
                        ),
                )
            val source = FakeAccessSource(roles = (accessRoles() + legacy).toMutableList())
            val state = editor(source, ROLE_ATTACK)

            state.name = "Legado 2"
            saveAndRun(state)

            assertEquals(
                listOf(
                    LimitInput("max_percent", "5", false),
                    LimitInput("max_nights", "2", false),
                    LimitInput("legacy_key", "7.25", false),
                ),
                source.sentGrant(P_DISCOUNT)?.limits,
            )
        }

    @Test
    fun grantOfAPermissionOutsideTheCatalogIsKeptAndCannotBeRemoved() =
        runTest {
            val orphan =
                roleOf(
                    ROLE_ATTACK,
                    "Com órfã",
                    grants =
                        listOf(
                            grantOf("frontdesk.legacy.thing", RoleGrantResponse.Scope.OWN, maxOf("max_x", "9")),
                        ),
                )
            val source = FakeAccessSource(roles = (accessRoles() + orphan).toMutableList())
            val state = editor(source, ROLE_ATTACK, MANAGER_SESSION + "frontdesk.legacy.thing")

            state.toggle("frontdesk.legacy.thing")
            state.setScope("frontdesk.legacy.thing", "ALL")
            state.setLimitMax("frontdesk.legacy.thing", "max_x", "1")
            saveAndRun(state)

            assertEquals(
                GrantInput("frontdesk.legacy.thing", "OWN", listOf(LimitInput("max_x", "9", false))),
                source.sentGrant("frontdesk.legacy.thing"),
            )
        }

    @Test
    fun newGrantUncheckedAndCheckedAgainStartsOverAtZero() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source)
            state.name = "Caixa"

            state.toggle(P_DISCOUNT)
            state.setLimitMax(P_DISCOUNT, "max_percent", "30")
            state.setUnlimited(P_DISCOUNT, "max_nights", true)
            state.toggle(P_DISCOUNT)
            state.toggle(P_DISCOUNT)
            saveAndRun(state)

            assertEquals(
                GrantInput(
                    P_DISCOUNT,
                    "ALL",
                    listOf(LimitInput("max_percent", "0", false), LimitInput("max_nights", "0", false)),
                ),
                source.sentGrant(P_DISCOUNT),
            )
        }

    @Test
    fun uncheckedGrantWithAnInvalidLimitDoesNotBlockTheSave() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source, ROLE_MANAGER)

            state.setLimitMax(P_DISCOUNT, "max_percent", "abc")
            state.save()
            runCurrent()
            assertTrue(source.calls.isEmpty())
            assertNotNull(state.limit(P_DISCOUNT, "max_percent").error)

            state.toggle(P_DISCOUNT)
            saveAndRun(state)

            assertNull(source.sentGrant(P_DISCOUNT), "a concessão desmarcada não vai")
            assertEquals(1, source.calls.size)
        }

    @Test
    fun turningUnlimitedOffOnAReadUnlimitedLimitNeedsAValueBeforeTheNetwork() =
        runTest {
            val partial =
                roleOf(
                    ROLE_ATTACK,
                    "Sem teto",
                    grants =
                        listOf(
                            grantOf(
                                P_DISCOUNT,
                                RoleGrantResponse.Scope.ALL,
                                unlimitedOf("max_percent"),
                                maxOf("max_nights", "3"),
                            ),
                        ),
                )
            val source = FakeAccessSource(roles = (accessRoles() + partial).toMutableList())
            val state = editor(source, ROLE_ATTACK)

            state.setUnlimited(P_DISCOUNT, "max_percent", false)
            saveAndRun(state)
            assertTrue(source.calls.isEmpty(), "teto vazio não vai à rede")
            assertNotNull(state.limit(P_DISCOUNT, "max_percent").error)

            state.setLimitMax(P_DISCOUNT, "max_percent", "15,25")
            saveAndRun(state)
            assertEquals(
                listOf(LimitInput("max_percent", "15.25", false), LimitInput("max_nights", "3", false)),
                source.sentGrant(P_DISCOUNT)?.limits,
            )
        }

    @Test
    fun limitValuesAtTheEdgesOfEachUnit() =
        runTest {
            val accepted =
                listOf(
                    "100" to "100",
                    "100,0000" to "100.0000",
                    "0" to "0",
                    "99.9999" to "99.9999",
                )
            for ((typed, sent) in accepted) {
                val source = FakeAccessSource()
                val state = editor(source, ROLE_MANAGER)
                state.setLimitMax(P_DISCOUNT, "max_percent", typed)
                saveAndRun(state)
                assertEquals(
                    sent,
                    source
                        .sentGrant(P_DISCOUNT)
                        ?.limits
                        ?.first()
                        ?.max,
                    "PERCENT '$typed'",
                )
            }
            val refused =
                listOf("100.0001", "12.34567", "-1", "1e2", "12.", ".5", "1 000", "123456789012345")
            for (typed in refused) {
                val source = FakeAccessSource()
                val state = editor(source, ROLE_MANAGER)
                state.setLimitMax(P_DISCOUNT, "max_percent", typed)
                saveAndRun(state)
                assertTrue(source.calls.isEmpty(), "PERCENT '$typed' foi à rede")
                val error = assertNotNull(state.limit(P_DISCOUNT, "max_percent").error)
                assertTrue(typed !in error, "a mensagem repete o valor")
            }
            val quantity = FakeAccessSource()
            val nights = editor(quantity, ROLE_MANAGER)
            nights.setLimitMax(P_DISCOUNT, "max_nights", "99999999999999")
            saveAndRun(nights)
            assertEquals(
                "99999999999999",
                quantity
                    .sentGrant(P_DISCOUNT)
                    ?.limits
                    ?.last()
                    ?.max,
            )
        }

    @Test
    fun moneyLimitAcceptsTwoDecimalsWithCommaAndRefusesThree() =
        runTest {
            val adjust =
                roleOf(
                    ROLE_ATTACK,
                    "Ajuste",
                    grants = listOf(grantOf(P_POSTINGS_ADJUST, RoleGrantResponse.Scope.ALL, maxOf("max_amount", "50"))),
                )
            val source = FakeAccessSource(roles = (accessRoles() + adjust).toMutableList())
            val state = editor(source, ROLE_ATTACK)

            state.setLimitMax(P_POSTINGS_ADJUST, "max_amount", "1500,005")
            saveAndRun(state)
            assertTrue(source.calls.isEmpty())

            state.setLimitMax(P_POSTINGS_ADJUST, "max_amount", "1500,50")
            saveAndRun(state)
            assertEquals(
                GrantInput(P_POSTINGS_ADJUST, "ALL", listOf(LimitInput("max_amount", "1500.50", false))),
                source.sentGrant(P_POSTINGS_ADJUST),
            )
        }

    @Test
    fun refusedGrantKeepsTheEditsAndTheNextSaveResendsThem() =
        runTest {
            val source = FakeAccessSource()
            source.failWith = ApiError.Problem(403, "GRANT_EXCEEDS_OWN_PERMISSIONS", null, emptyList())
            val state = editor(source, ROLE_MANAGER)

            state.setScope(P_DISCOUNT, "ALL")
            state.setUnlimited(P_DISCOUNT, "max_nights", true)
            saveAndRun(state)
            assertEquals("Você não pode conceder permissões que não tem.", state.message)

            saveAndRun(state)

            assertEquals(2, source.calls.size)
            assertEquals(source.calls[0].input, source.calls[1].input, "o segundo envio mudou o que foi editado")
            assertEquals("\"read-1\"", source.calls[1].etag, "a recusa não muda a versão")
            assertEquals(
                GrantInput(
                    P_DISCOUNT,
                    "ALL",
                    listOf(LimitInput("max_percent", "12.5", false), LimitInput("max_nights", null, true)),
                ),
                source.sentGrant(P_DISCOUNT),
            )
        }

    @Test
    fun editsWhileSavingAreIgnored() =
        runTest {
            val source = FakeAccessSource()
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            source.gate = gate
            val state = editor(source, ROLE_MANAGER)

            state.save()
            runCurrent()
            state.toggle(P_DISCOUNT)
            state.setScope(P_TASKS_EXECUTE, "ALL")
            state.setLimitMax(P_DISCOUNT, "max_percent", "1")
            state.save()
            gate.complete(Unit)
            runCurrent()

            assertEquals(1, source.calls.size)
            assertTrue(state.row(P_DISCOUNT).granted)
            assertEquals("OWN", state.row(P_TASKS_EXECUTE).scope)
            assertEquals("12,5", state.limit(P_DISCOUNT, "max_percent").maxText)
        }

    @Test
    fun saveSendsTheWholeRoleInputShapeOnAnUntouchedEdit() =
        runTest {
            val source = FakeAccessSource()
            val state = editor(source, ROLE_MANAGER)

            saveAndRun(state)

            val sent = assertNotNull(source.calls.single().input)
            assertEquals(managerRole().grants.map { it.permission }, sent.grants.map { it.permission })
            assertEquals(RoleInput("Gerente", "Toda a operação", sent.grants), sent)
            assertEquals(managerRole().grants.map { it.scope.value }, sent.grants.map { it.scope })
        }
}
