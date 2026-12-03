package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardAuthorizationPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val POLL = 5_000L

private fun pageOf(vararg items: CardAuthorization) = CardAuthorizationPage(items.toList(), null)

/** A seção das cauções integradas: a leitura, a releitura de 5 s, o descarte da resposta velha e o fechamento. */
@OptIn(ExperimentalCoroutinesApi::class)
class CardAuthorizationsStateTest {
    private fun TestScope.started(
        source: FakeCardAuthorizationSource,
        available: () -> Boolean = { false },
    ) = CardAuthorizationsState(source, backgroundScope, FOLIO_ID.toString(), { null }, available).also {
        it.reread()
        runCurrent()
    }

    @Test
    fun readsTheFirstPage() =
        runTest {
            val source = FakeCardAuthorizationSource()
            source.page = { pageOf(cardAuthorizationOf()) }
            val state = started(source)
            assertEquals(listOf(AUTHORIZATION_ID), state.items.map { it.id })
            assertTrue(state.loaded)
            assertNull(state.error)
            assertEquals(1, source.pageCalls)
        }

    @Test
    fun rereadsEveryFiveSecondsWhileSomeAuthorizationIsPending() =
        runTest {
            val source = FakeCardAuthorizationSource()
            source.page = { pageOf(cardAuthorizationOf(status = "PENDING")) }
            started(source)
            assertEquals(1, source.pageCalls)
            advanceTimeBy(POLL - 1)
            runCurrent()
            assertEquals(1, source.pageCalls)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(2, source.pageCalls)
            advanceTimeBy(POLL)
            runCurrent()
            assertEquals(3, source.pageCalls)
        }

    @Test
    fun rereadsWhileTheReleaseIsPendingOrSent() =
        runTest {
            listOf("PENDING", "SENT").forEach { release ->
                val source = FakeCardAuthorizationSource()
                source.page = { pageOf(cardAuthorizationOf(releaseStatus = release)) }
                started(source)
                advanceTimeBy(POLL + 1)
                runCurrent()
                assertEquals(2, source.pageCalls, release)
            }
        }

    @Test
    fun stopsWhenEveryAuthorizationIsFinal() =
        runTest {
            val source = FakeCardAuthorizationSource()
            var answer = pageOf(cardAuthorizationOf(status = "PENDING"))
            source.page = { answer }
            val state = started(source)
            answer = pageOf(cardAuthorizationOf(status = "AUTHORIZED"), cardAuthorizationOf("x", status = "DECLINED"))
            advanceTimeBy(POLL + 1)
            runCurrent()
            assertEquals(2, source.pageCalls)
            assertFalse(state.polling)
            advanceTimeBy(POLL * 4)
            runCurrent()
            assertEquals(2, source.pageCalls)
        }

    @Test
    fun finalAuthorizationsAreNeverReread() =
        runTest {
            val source = FakeCardAuthorizationSource()
            source.page = {
                pageOf(cardAuthorizationOf(releaseStatus = "FAILED"), cardAuthorizationOf("y", status = "NOVA"))
            }
            started(source)
            advanceTimeBy(POLL * 3)
            runCurrent()
            assertEquals(1, source.pageCalls)
        }

    @Test
    fun closeStopsTheReread() =
        runTest {
            val source = FakeCardAuthorizationSource()
            source.page = { pageOf(cardAuthorizationOf(status = "PENDING")) }
            val state = started(source)
            state.close()
            advanceTimeBy(POLL * 3)
            runCurrent()
            assertEquals(1, source.pageCalls)
            state.reread()
            runCurrent()
            assertEquals(1, source.pageCalls)
        }

    @Test
    fun aFailedReadOnlySetsTheErrorAndKeepsTheLastGoodList() =
        runTest {
            val source = FakeCardAuthorizationSource()
            var fail = false
            source.page = { if (fail) throw IOException("rede") else pageOf(cardAuthorizationOf(status = "PENDING")) }
            val state = started(source)
            fail = true
            advanceTimeBy(POLL + 1)
            runCurrent()
            assertEquals("Não foi possível ler as cauções integradas.", state.error)
            assertEquals(1, state.items.size)
            fail = false
            advanceTimeBy(POLL)
            runCurrent()
            assertNull(state.error)
        }

    @Test
    fun aFailedFirstReadStopsAndRetryReadsAgain() =
        runTest {
            val source = FakeCardAuthorizationSource()
            var fail = true
            source.page = { if (fail) throw IOException("rede") else pageOf(cardAuthorizationOf()) }
            val state = started(source)
            advanceTimeBy(POLL * 3)
            runCurrent()
            assertEquals(1, source.pageCalls)
            assertTrue(state.loaded)
            fail = false
            state.reread()
            runCurrent()
            assertNull(state.error)
            assertEquals(1, state.items.size)
        }

    @Test
    fun anOldReadArrivingLateIsDiscarded() =
        runTest {
            val source = FakeCardAuthorizationSource()
            val late = CompletableDeferred<CardAuthorizationPage>()
            var first = true
            source.page = {
                if (first) {
                    first = false
                    late.await()
                } else {
                    pageOf(cardAuthorizationOf(status = "CAPTURED"))
                }
            }
            val state = started(source)
            state.reread()
            runCurrent()
            late.complete(pageOf(cardAuthorizationOf(status = "AUTHORIZED")))
            runCurrent()
            assertEquals(listOf("CAPTURED"), state.items.map { it.status })
        }

    @Test
    fun visibleOnlyWithItemsOrTheRequestAction() =
        runTest {
            var available = false
            val source = FakeCardAuthorizationSource()
            val state = started(source) { available }
            assertFalse(state.visible)
            available = true
            assertTrue(state.visible)
            available = false
            source.page = { pageOf(cardAuthorizationOf()) }
            state.reread()
            runCurrent()
            assertTrue(state.visible)
        }

    @Test
    fun validUntilFallsBackToADash() =
        runTest {
            val source = FakeCardAuthorizationSource()
            val state = started(source)
            assertEquals("—", state.validUntil(cardAuthorizationOf(validUntil = null)))
            assertTrue(state.validUntil(cardAuthorizationOf()).contains("2026"))
        }

    @Test
    fun toStringHidesCardAndTerminal() =
        runTest {
            val source = FakeCardAuthorizationSource()
            source.page = { pageOf(cardAuthorizationOf(brand = "VISA", last4 = "4242", terminal = "RECEPCAO_01")) }
            val state = started(source)
            val text = state.toString() + state.items.single()
            listOf("VISA", "4242", "RECEPCAO_01").forEach { assertFalse(text.contains(it), it) }
        }
}
