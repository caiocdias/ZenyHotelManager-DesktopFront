package com.zeny.desktop.app.endofday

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
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Ataque da M7 E18 às escritas do fechamento na sessão ([EndOfDaySession]): abas que se sobrepõem, várias saídas e
 * voltas, resultado aplicado uma vez só, diálogo deixado aberto e fim da sessão com a aba fechada.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EndOfDaySessionAtaqueTest {
    private val source = FakeEndOfDaySource()

    private fun TestScope.session() = EndOfDaySession(source, backgroundScope, null)

    private fun TestScope.tab(session: EndOfDaySession): EndOfDayRunsState =
        EndOfDayRunsState(source, backgroundScope, MANAGER, null, session).also { runCurrent() }

    private fun TestScope.startClosing(state: EndOfDayRunsState) {
        state.askStart()
        runCurrent()
        state.confirmStart()
        runCurrent()
    }

    /** Na recomposição a aba nova nasce antes de a velha sair: o resultado vai para a nova. */
    @Test
    fun overlappingTabsDeliverTheResultToTheNewOne() =
        runTest {
            val session = session()
            val hold = CompletableDeferred<Unit>().also { source.heldWrites += it }
            val old = tab(session)
            startClosing(old)
            val new = tab(session)
            old.close()
            runCurrent()

            hold.complete(Unit)
            runCurrent()

            assertEquals(RUN_NEW, new.openId, "a aba nova não recebeu a execução disparada")
            assertFalse(new.writing)
            assertEquals(1, source.starts.size)
        }

    /** Sair e voltar duas vezes com a escrita em voo: um único `POST`, e a terceira aba mostra o resultado. */
    @Test
    fun resultArrivingDuringTheSecondAbsenceShowsOnTheThirdTab() =
        runTest {
            val session = session()
            val hold = CompletableDeferred<Unit>().also { source.heldWrites += it }
            val first = tab(session)
            startClosing(first)
            val intent = source.starts.single().intent
            first.close()
            val second = tab(session)
            assertTrue(second.writing, "a segunda aba não mostrou a escrita em voo")
            second.askStart()
            second.confirmStart()
            runCurrent()
            second.close()

            hold.complete(Unit)
            runCurrent()
            val third = tab(session)

            assertEquals(RUN_NEW, third.openId)
            assertFalse(third.writing)
            assertEquals(1, source.starts.size, "a volta à área reenviou o disparo")
            assertSame(intent, source.starts.single().intent)
        }

    /** O que a escrita pediu sem aba vale para a próxima aba só: a seguinte nasce sem o pedido. */
    @Test
    fun pendingResultIsAppliedOnlyOnce() =
        runTest {
            val session = session()
            val hold = CompletableDeferred<Unit>().also { source.heldWrites += it }
            val first = tab(session)
            startClosing(first)
            first.close()
            hold.complete(Unit)
            runCurrent()

            val second = tab(session)
            assertEquals(RUN_NEW, second.openId)
            second.closeDetail()
            second.close()
            val third = tab(session)

            assertNull(third.openId, "o pedido da escrita terminada foi aplicado de novo")
            assertEquals(1, source.starts.size)
        }

    /** O diálogo deixado aberto ao sair: a data avançou, a confirmação na volta não envia nada. */
    @Test
    fun confirmationLeftOpenAcrossADateChangeSendsNothing() =
        runTest {
            val session = session()
            val first = tab(session)
            first.askStart()
            runCurrent()
            assertNotNull(first.confirmation)
            first.close()
            source.businessDate = day(28)

            val second = tab(session)
            second.confirmStart()
            runCurrent()

            assertEquals(0, source.starts.size, "disparou o fechamento de uma data que já passou")
            assertNotNull(second.writeMessage, "a troca de data não foi avisada")
            assertFalse(second.writing)
        }

    /** A sessão termina com a aba fechada e a escrita em voo: a escrita é cancelada e nada chega à sessão nova. */
    @Test
    fun sessionClosedWhileAwayCancelsAndLeavesNothingBehind() =
        runTest {
            val session = session()
            val hold = CompletableDeferred<Unit>().also { source.heldWrites += it }
            val first = tab(session)
            startClosing(first)
            first.close()
            session.close()
            runCurrent()
            hold.complete(Unit)
            runCurrent()

            assertEquals(1, source.cancelledWrites)
            val next = tab(session())
            assertNull(next.openId)
            assertNull(next.writeMessage)
            assertNull(next.confirmation)
            assertFalse(next.writing)
            assertEquals(1, source.starts.size)
        }
}
