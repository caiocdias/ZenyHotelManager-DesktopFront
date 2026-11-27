package com.zeny.desktop.app.rooms

import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

private const val USERS_READ = "iam.users.read"
private val READ_ONLY = setOf("rooms.status.read")
private val MANAGER = setOf("rooms.status.read", USERS_READ)

@OptIn(ExperimentalCoroutinesApi::class)
class AuthorNamesTest {
    private val me = SessionUser(userId(1), "Ana Souza")
    private val other = userId(2)

    @Test
    fun authorFollowsTheRule() =
        runTest {
            val source = FakeRoomsSource().apply { names = userNamesOf(other to "Bruno Lima", me.id to "Ana (lista)") }

            val manager = AuthorNames(source, MANAGER, me)
            assertEquals("Sistema", manager.authorOf(null))
            assertEquals("Ana Souza", manager.authorOf(me.id), "o próprio usuário leva o nome que a casca leu")
            assertEquals("Bruno Lima", manager.authorOf(other))
            assertEquals("Outro usuário", manager.authorOf(userId(3)), "id fora da lista")

            val desk = AuthorNames(FakeRoomsSource().apply { names = source.names }, READ_ONLY, me)
            assertEquals("Sistema", desk.authorOf(null))
            assertEquals("Ana Souza", desk.authorOf(me.id))
            assertEquals("Outro usuário", desk.authorOf(other), "sem iam.users.read")

            val failing = FakeRoomsSource().apply { userNamesError = ApiError.Network(RuntimeException("sem rede")) }
            assertEquals("Outro usuário", AuthorNames(failing, MANAGER, me).authorOf(other), "leitura falhou")

            val noUser = AuthorNames(FakeRoomsSource(), READ_ONLY, null)
            assertEquals("Outro usuário", noUser.authorOf(me.id), "sem usuário da casca, ninguém é o próprio")
        }

    @Test
    fun userNamesIsReadOnceAndOnlyWithThePermission() =
        runTest {
            val desk = FakeRoomsSource()
            val withoutPermission = AuthorNames(desk, READ_ONLY, me)
            repeat(3) { withoutPermission.authorOf(other) }
            assertEquals(0, desk.userNamesCalls, "leu /users sem iam.users.read")

            val source = FakeRoomsSource().apply { names = userNamesOf(other to "Bruno Lima") }
            val authors = AuthorNames(source, MANAGER, me)
            assertEquals(0, source.userNamesCalls, "leu antes da primeira necessidade")
            authors.authorOf(null)
            authors.authorOf(me.id)
            assertEquals(0, source.userNamesCalls, "o sistema e o próprio usuário não precisam da lista")

            // O histórico e as divergências pedem ao mesmo tempo: uma leitura só, compartilhada.
            source.holdUserNames = true
            val history = async { authors.authorOf(other) }
            val discrepancies = async { authors.authorOf(other) }
            runCurrent()
            source.heldUserNames.forEach { it.complete(Unit) }
            assertEquals("Bruno Lima", history.await())
            assertEquals("Bruno Lima", discrepancies.await())
            authors.authorOf(userId(3))
            assertEquals(1, source.userNamesCalls)

            val failing = FakeRoomsSource().apply { userNamesError = ApiError.Network(RuntimeException("sem rede")) }
            val failed = AuthorNames(failing, MANAGER, me)
            repeat(5) { assertEquals("Outro usuário", failed.authorOf(other)) }
            assertEquals(1, failing.userNamesCalls, "a falha foi repetida a cada linha")

            val text = authors.toString()
            assertFalse("Bruno" in text || "Ana" in text, "nome no toString: $text")
        }

    /** Qualquer porta com os nomes serve (os checklists usam a deles), e o mapa de UHs é uma delas. */
    @Test
    fun anyUserNamesSourceServes() =
        runTest {
            val names = userNamesOf(other to "Bruno Lima")
            val minimal = UserNamesSource { names }
            val rooms: UserNamesSource = FakeRoomsSource().apply { this.names = names }

            assertEquals("Bruno Lima", AuthorNames(minimal, MANAGER, me).authorOf(other))
            assertEquals("Bruno Lima", AuthorNames(rooms, MANAGER, me).authorOf(other))
        }
}
