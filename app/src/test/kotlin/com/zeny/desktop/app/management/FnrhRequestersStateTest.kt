package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val MANAGER = setOf(FNRH_SETTINGS_MANAGE)

/** A aba "Solicitantes": o CPF por usuário, mascarado na lista e digitado só ao definir. */
@OptIn(ExperimentalCoroutinesApi::class)
class FnrhRequestersStateTest {
    private fun TestScope.state(
        source: FakeFnrhSource,
        permissions: Set<String> = MANAGER,
    ) = FnrhRequestersState(source, backgroundScope, permissions).also { runCurrent() }

    @Test
    fun listJoinsTheMaskedCpfToTheUserName() =
        runTest {
            val state = state(FakeFnrhSource())
            assertEquals(
                listOf(
                    FnrhRequesterRow(FNRH_USER_BIA, "Bia", "***.***.***-25"),
                    FnrhRequesterRow(FNRH_USER_GONE, "Usuário removido", "***.***.***-77"),
                ),
                state.rows,
            )
            assertEquals(listOf(FNRH_USER_BIA), state.users.map { it.id })
        }

    @Test
    fun namesUnavailableWithoutUsersReadIsNotShownAsRemoved() =
        runTest {
            val source = FakeFnrhSource()
            source.namesFailure = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val state = state(source)
            assertEquals(
                listOf("Usuário (nome indisponível)", "Usuário (nome indisponível)"),
                state.rows.map { it.name },
            )
        }

    @Test
    fun setRequesterSendsDigitsAndClearsTheField() =
        runTest {
            val source = FakeFnrhSource(requesters = emptyList())
            val state = state(source)
            state.selectedUser = FNRH_USER_BIA
            state.cpf = "529.982.247-25"
            state.set()
            runCurrent()
            assertEquals(listOf(FNRH_USER_BIA to "52998224725"), source.setRequesters)
            assertEquals("", state.cpf)
            assertEquals(listOf(FNRH_USER_BIA), state.rows.map { it.userId })
            assertEquals(FnrhText.REQUESTER_SAVED, state.message)
        }

    @Test
    fun invalidCpfIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.selectedUser = FNRH_USER_BIA
            state.cpf = "111.111.111-11"
            state.set()
            runCurrent()
            assertNotNull(state.fieldErrors["cpf"])
            assertTrue(source.setRequesters.isEmpty())
            state.cpf = "123"
            state.set()
            runCurrent()
            assertNotNull(state.fieldErrors["cpf"])
            assertEquals(FnrhText.INVALID_CPF, state.fieldErrors["cpf"])
            assertTrue(source.setRequesters.isEmpty())
            state.cpf = "52998224725"
            state.selectedUser = null
            state.set()
            assertNotNull(state.fieldErrors["userId"])
            assertTrue(source.setRequesters.isEmpty())
        }

    @Test
    fun serverFormatRefusalMarksTheFieldAndClearsTheCpf() =
        runTest {
            val source = FakeFnrhSource()
            source.requesterFailure =
                ApiError.Problem(
                    400,
                    "VALIDATION_FAILED",
                    null,
                    listOf(FieldError("cpf", "INVALID_FORMAT", "CPF inválido.")),
                )
            val state = state(source)
            state.selectedUser = FNRH_USER_BIA
            state.cpf = "52998224725"
            state.set()
            runCurrent()
            assertEquals("CPF inválido.", state.fieldErrors["cpf"])
            assertEquals("", state.cpf)
        }

    @Test
    fun deactivateAsksConfirmationAndRereads() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.requestDeactivate(FNRH_USER_BIA)
            assertEquals(FNRH_USER_BIA, state.pendingDeactivation)
            assertTrue(source.deactivations.isEmpty())
            state.cancelDeactivation()
            assertNull(state.pendingDeactivation)
            assertTrue(source.deactivations.isEmpty())
            state.requestDeactivate(FNRH_USER_BIA)
            state.confirmDeactivation()
            runCurrent()
            assertEquals(listOf(FNRH_USER_BIA), source.deactivations)
            assertEquals(listOf(FNRH_USER_GONE), state.rows.map { it.userId })
            assertTrue("apaga o CPF deste usuário" in FnrhText.DEACTIVATE_WARNING)
        }

    @Test
    fun deactivateNotFoundShowsTheMessageAndRereads() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            val gone = ApiError.Problem(404, "FNRH_REQUESTER_NOT_FOUND", null, emptyList())
            source.requesterFailure = gone
            state.requestDeactivate(FNRH_USER_BIA)
            state.confirmDeactivation()
            runCurrent()
            assertEquals("O solicitante não foi encontrado na FNRH.", state.message)
            source.requesterFailure = null
            source.requesters = emptyList()
            state.reload()
            runCurrent()
            assertTrue(state.rows.isEmpty())
        }

    @Test
    fun withoutManageNothingIsSent() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source, emptySet())
            state.selectedUser = FNRH_USER_BIA
            state.cpf = "52998224725"
            state.set()
            state.requestDeactivate(FNRH_USER_BIA)
            runCurrent()
            assertTrue(source.setRequesters.isEmpty())
            assertNull(state.pendingDeactivation)
        }
}
