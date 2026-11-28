package com.zeny.desktop.app.account

import com.zeny.desktop.core.error.ApiError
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
class MySessionsStateTest {
    private fun TestScope.opened(source: FakeMySessionsSource) =
        MySessionsState(source, backgroundScope).also {
            it.open()
            runCurrent()
        }

    private val three =
        listOf(
            sessionOf(SESSION_A, "Quarto 12", createdAt = "2026-11-20T10:00:00Z"),
            sessionOf(SESSION_B, "Balcão", current = true, createdAt = "2026-11-28T10:00:00Z"),
            sessionOf(SESSION_C, "Tablet", createdAt = "2026-11-25T10:00:00Z"),
        )

    @Test
    fun listsSessionsNewestFirstWithTheCurrentMarked() =
        runTest {
            val state = opened(FakeMySessionsSource(three))

            assertEquals(listOf("Balcão", "Tablet", "Quarto 12"), state.rows.map { it.device })
            val current = state.rows.first()
            assertEquals("Esta sessão", current.badge)
            assertFalse(current.revocable, "a corrente não tem Revogar; para encerrá-la, Sair")
            state.rows.drop(1).forEach {
                assertNull(it.badge)
                assertTrue(it.revocable)
            }
            state.requestRevoke(current)
            assertNull(state.pendingRevoke, "a corrente nunca vai a confirmação")
        }

    @Test
    fun revokeAsksConfirmationAndReloads() =
        runTest {
            val source = FakeMySessionsSource(three)
            val state = opened(source)
            val other = state.rows[1]

            state.requestRevoke(other)
            assertEquals(other, state.pendingRevoke)
            assertTrue(source.revoked.isEmpty(), "nada sai antes da confirmação")

            state.cancelRevoke()
            assertNull(state.pendingRevoke)
            assertTrue(source.revoked.isEmpty())

            state.requestRevoke(other)
            state.confirmRevoke()
            runCurrent()

            assertEquals(listOf(SESSION_C), source.revoked)
            assertNull(state.pendingRevoke)
            assertEquals(2, source.listCalls, "a lista é relida")
            assertEquals(listOf("Balcão", "Quarto 12"), state.rows.map { it.device })
            assertNull(state.message)
            assertFalse(state.revoking)
        }

    @Test
    fun revokeOfAGoneSessionShowsTheMessage() =
        runTest {
            val source = FakeMySessionsSource(three)
            val state = opened(source)
            source.revokeFailure = ApiError.Problem(404, "SESSION_NOT_FOUND", "detalhe do servidor", emptyList())
            source.sessions = three.filterNot { it.id.toString() == SESSION_C }

            state.requestRevoke(state.rows[1])
            state.confirmRevoke()
            runCurrent()

            assertEquals("A sessão não foi encontrada.", state.message)
            assertEquals(2, source.listCalls, "a lista é relida mesmo na recusa")
            assertEquals(listOf("Balcão", "Quarto 12"), state.rows.map { it.device })
            assertNull(state.pendingRevoke)
        }

    @Test
    fun datesAreShownInTheHotelZone() =
        runTest {
            val state = opened(FakeMySessionsSource(listOf(sessionOf(SESSION_A, current = true))))

            val row = state.rows.single()
            assertEquals("28/11/2026 12:30", row.created)
            assertEquals("28/11/2026 13:45", row.lastSeen)
            assertEquals("28/12/2026 12:30", row.expires)
        }

    @Test
    fun withoutTheHotelZoneDatesShowADash() =
        runTest {
            val state = opened(FakeMySessionsSource(three, zone = null))

            assertEquals("—", state.rows.first().created, "nunca o fuso da JVM")
        }

    @Test
    fun listFailureShowsTheMessageAndNoRows() =
        runTest {
            val source = FakeMySessionsSource(three)
            source.listFailure = ApiError.Problem(403, "FORBIDDEN", "d", emptyList())
            val state = opened(source)

            assertTrue(state.rows.isEmpty())
            assertEquals(false, state.message.isNullOrBlank())
            assertFalse(state.loading)
        }

    @Test
    fun closingHidesTheDialogAndForgetsThePendingRevoke() =
        runTest {
            val state = opened(FakeMySessionsSource(three))
            state.requestRevoke(state.rows[1])

            state.cancel()

            assertFalse(state.visible)
            assertNull(state.pendingRevoke)
        }
}
