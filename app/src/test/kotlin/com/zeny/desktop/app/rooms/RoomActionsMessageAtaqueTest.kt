package com.zeny.desktop.app.rooms

import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val GOVERNESS =
    setOf("rooms.status.read", "rooms.status.manage", "rooms.status.observe", "rooms.status.flag", "iam.users.read")
private const val NETWORK = "Não foi possível falar com o servidor. Confira o endereço e a rede."

/**
 * Ataques do testador à mensagem do painel e ao dado pessoal nas divergências (M6 E01). A falha da leitura com
 * `ETag` mostra a mensagem com "Tentar de novo"; quando o próprio tempo real refaz a leitura e ela dá certo, a
 * mensagem da falha não pode ficar ao lado das ações já habilitadas.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RoomActionsMessageAtaqueTest {
    private val a = roomId(1)

    @Test
    fun readFailureMessageGoesAwayWhenTheRealtimeRereadSucceeds() =
        runTest {
            val source = FakeRoomsSource().apply { put(roomStatus(a, "101", version = 1)) }
            source.statusVersionError = ApiError.Network(RuntimeException("sem rede"))
            val state = RoomActionsState(source, backgroundScope, a, GOVERNESS)
            runCurrent()
            assertEquals(NETWORK, state.message)
            assertTrue(state.retryOffered)

            // A rede voltou; o mapa avança e o estado relê sozinho, com sucesso.
            source.statusVersionError = null
            source.put(roomStatus(a, "101", version = 2))
            state.onStatus(roomStatus(a, "101", version = 2))
            runCurrent()

            assertTrue(state.enabled, "a releitura automática não habilitou as ações")
            assertFalse(state.retryOffered)
            assertNull(state.message, "a mensagem da falha ficou ao lado das ações habilitadas")
        }

    @Test
    fun discrepancyLinesAndStateHideTheObserverName() =
        runTest {
            val observer = userId(7)
            val source = FakeRoomsSource().apply { names = userNamesOf(observer to "Bruno Lima") }
            source.discrepancyList += discrepancy(a, "101", observedBy = observer)
            val authors = AuthorNames(source, GOVERNESS, SessionUser(userId(1), "Ana Souza"))
            val state = RoomDiscrepanciesState(source, backgroundScope, authors)
            runCurrent()

            val line = state.lines.single()
            assertEquals("Bruno Lima", line.author)
            val texts = listOf(line.toString(), state.toString(), authors.toString())
            for (text in texts) {
                assertFalse("Bruno" in text || "Ana" in text || observer in text, "nome ou id no toString: $text")
            }
            assertFalse(observer in line.author || observer in line.observed || observer in line.frontDesk)
        }
}
