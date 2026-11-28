package com.zeny.desktop.app.management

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
class UserSessionsStateTest {
    private fun TestScope.sessions(
        source: AccessSource,
        permissions: Set<String> = MANAGER_SESSION,
    ) = UserSessionsState(source, backgroundScope, permissions, USER_BIA, "Bia Souza").also { runCurrent() }

    @Test
    fun userSessionsNeedSessionsManage() =
        runTest {
            val source = FakeAccessSource()
            val users = UsersState(source, backgroundScope, setOf(P_USERS_READ, P_USERS_MANAGE)).also { runCurrent() }
            assertFalse(users.canSeeSessions)
            users.openSessions(users.items.first())
            assertNull(users.sessions)
            assertEquals(0, source.sessionReads)

            val denied = sessions(source, setOf(P_USERS_READ))
            assertFalse(denied.canManage)
            assertEquals(0, source.sessionReads)
            assertTrue(denied.items.isEmpty())
            denied.askRevoke(sessionOf(SESSION_OTHER, "Notebook"))
            assertNull(denied.pendingRevoke)

            val allowed = UsersState(source, backgroundScope, MANAGER_SESSION).also { runCurrent() }
            allowed.openSessions(allowed.items.first())
            runCurrent()
            assertEquals(2, allowed.sessions?.items?.size)
        }

    @Test
    fun listShowsTheCurrentSessionWithoutRevokeAndRevokesAfterConfirmation() =
        runTest {
            val source = FakeAccessSource()
            val state = sessions(source)
            val here = state.items.first { it.current }
            val other = state.items.first { !it.current }
            assertEquals("Recepção 1", state.deviceOf(here))
            assertEquals("Esta sessão", UsersText.THIS_SESSION)
            assertTrue(state.createdOf(other).startsWith("27/11/2026"))
            assertFalse(state.canRevoke(here))
            state.askRevoke(here)
            assertNull(state.pendingRevoke)

            state.askRevoke(other)
            assertEquals(other, state.pendingRevoke)
            assertEquals(emptyList(), source.revoked)
            state.cancelRevoke()
            state.confirmRevoke()
            runCurrent()
            assertEquals(emptyList(), source.revoked)

            state.askRevoke(other)
            state.confirmRevoke()
            runCurrent()
            assertEquals(listOf(USER_BIA to SESSION_OTHER), source.revoked)
            assertEquals(listOf(SESSION_HERE), state.items.map { it.id.toString() })
            assertEquals(UsersText.REVOKED, state.message)
        }

    @Test
    fun sessionsComeNewestFirst() =
        runTest {
            val source = FakeAccessSource()
            source.sessions[0] = source.sessions[0].copy(createdAt = "2026-11-20T10:00:00Z")
            source.sessions[1] = source.sessions[1].copy(createdAt = "2026-11-27T10:00:00Z")
            val state = sessions(source)
            assertEquals(listOf(SESSION_OTHER, SESSION_HERE), state.items.map { it.id.toString() })
        }

    @Test
    fun revokeRefusedShowsTheCatalogMessage() =
        runTest {
            val source = FakeAccessSource()
            val state = sessions(source)
            state.askRevoke(state.items.first { !it.current })
            source.failWith = ApiError.Problem(403, "ADMINISTRATOR_REQUIRED", null, emptyList())
            state.confirmRevoke()
            runCurrent()
            assertEquals("Esta ação exige um administrador.", state.message)
            assertEquals(2, state.items.size)
            assertFalse(state.busy)
        }
}
