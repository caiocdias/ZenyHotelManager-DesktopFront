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
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CashPointsStateTest {
    private val manage = setOf(BILLING_CASHPOINTS_MANAGE)

    private fun TestScope.state(
        source: FakeFinanceRegistrySource,
        permissions: Set<String> = manage,
    ) = CashPointsState(source, backgroundScope, permissions).also { runCurrent() }

    @Test
    fun createStartsWithBlindCloseOnAndSendsItExplicitlyOnce() =
        runTest {
            val source = FakeFinanceRegistrySource().apply { gate = CompletableDeferred() }
            val state = state(source)
            state.startCreate()
            assertTrue(state.blindClose, "o padrão do servidor é o fechamento cego")
            state.name = "  Piscina "
            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.cashPointCreates.size, "um clique, uma requisição")
            source.gate?.complete(Unit)
            runCurrent()
            val sent = source.cashPointCreates.single()
            assertEquals("Piscina", sent.name)
            assertTrue(sent.blindClose)
            assertFalse(state.formOpen)
            assertTrue(state.visible.any { it.name == "Piscina" })
            assertEquals(FinanceText.CASH_POINT_CREATED, state.message)
        }

    @Test
    fun editShowsTheReadBlindCloseAndResendsItWhenUntouched() =
        runTest {
            val source = FakeFinanceRegistrySource()
            source.cashPoints[0] = cashPointResponse(blindClose = false)
            val state = state(source)
            state.edit(source.cashPoints.first())
            runCurrent()
            assertFalse(state.blindClose)
            state.name = "Recepção 2"
            state.save()
            runCurrent()
            val (id, etag, input) = source.cashPointUpdates.single()
            assertEquals(CASH_POINT_1, id)
            assertEquals("\"cp1\"", etag)
            assertEquals("Recepção 2", input.name)
            assertFalse(input.blindClose, "o fechamento cego lido volta, sem virar o padrão")
        }

    @Test
    fun deactivateAndReactivateRefreshTheRow() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = state(source)
            state.askToggle(source.cashPoints.first())
            assertTrue(source.toggles.isEmpty(), "pede a confirmação antes")
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf("deactivate:$CASH_POINT_1"), source.toggles)
            assertEquals(FinanceText.CASH_POINT_DEACTIVATED, state.message)
            assertTrue(state.visible.none { it.id.toString() == CASH_POINT_1 })

            state.showInactive = true
            assertFalse(state.items.first { it.id.toString() == CASH_POINT_1 }.active)
            state.askToggle(state.items.first { it.id.toString() == CASH_POINT_OLD })
            state.confirmToggle()
            runCurrent()
            assertEquals("reactivate:$CASH_POINT_OLD", source.toggles.last())
            assertTrue(state.items.first { it.id.toString() == CASH_POINT_OLD }.active)
            assertEquals(FinanceText.CASH_POINT_REACTIVATED, state.message)
        }

    @Test
    fun duplicateNameMarksTheNameField() =
        runTest {
            val error = ApiError.Problem(409, "CASH_POINT_NAME_ALREADY_IN_USE", null, emptyList())
            val source = FakeFinanceRegistrySource().apply { failWith = error }
            val state = state(source)
            state.startCreate()
            state.name = "Recepção"
            state.save()
            runCurrent()
            assertEquals(error.userMessage, state.fieldErrors["name"])
            assertTrue(state.formOpen)
            assertEquals("Recepção", state.name)
        }

    @Test
    fun preconditionFailedRereadsTheForm() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = state(source)
            state.edit(source.cashPoints.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.name = "Outro"
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            state.save()
            runCurrent()
            assertEquals(1, source.cashPointUpdates.size, "nada é regravado sozinho")

            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            assertFalse(state.formOpen)
            state.edit(source.cashPoints.first())
            runCurrent()
            assertEquals("Recepção", state.name, "o formulário relido volta ao que o servidor tem")
            assertEquals(2, source.cashPointOneReads.size)
        }

    @Test
    fun blankOrLongNameIsRefusedLocally() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = state(source)
            state.startCreate()
            state.name = " "
            state.save()
            assertEquals(RoomRegistryText.REQUIRED, state.fieldErrors["name"])
            state.name = "x".repeat(REGISTRY_NAME_MAX + 1)
            state.save()
            assertEquals(RoomRegistryText.NAME_TOO_LONG, state.fieldErrors["name"])
            assertTrue(source.cashPointCreates.isEmpty())
        }

    @Test
    fun withoutManagePermissionTheListIsReadOnly() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = state(source, setOf(BILLING_SHIFTS_READ))
            assertFalse(state.canManage)
            state.startCreate()
            state.edit(source.cashPoints.first())
            state.askToggle(source.cashPoints.first())
            runCurrent()
            assertFalse(state.formOpen)
            assertNull(state.pendingToggle)
            assertTrue(source.cashPointOneReads.isEmpty())
            assertEquals(2, state.items.size)
        }
}
