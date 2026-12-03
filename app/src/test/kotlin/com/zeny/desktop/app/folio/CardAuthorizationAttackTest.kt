package com.zeny.desktop.app.folio

import com.zeny.desktop.app.cashier.LateAnswer
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardAuthorizationPage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val POLL = 5_000L
private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"

private fun pageOf(vararg items: CardAuthorization) = CardAuthorizationPage(items.toList(), null)

/**
 * Ataque à caução integrada: um laço de releitura só, resposta velha que falha tarde, fechamento da conta com a
 * liberação em voo e o valor enviado na captura e no pedido (o que foi digitado, sem arredondar nem limitar).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CardAuthorizationAttackTest {
    private val source = FakeCardAuthorizationSource()
    private val receipts = FakeReceiptRequestSource()

    private fun TestScope.section() =
        CardAuthorizationsState(source, backgroundScope, FOLIO_ID.toString(), { null }, { false }).also {
            it.reread()
            runCurrent()
        }

    private fun TestScope.capture(amount: String) =
        CardAuthorizationCaptureState(
            source,
            receipts,
            backgroundScope,
            FOLIO_ID.toString(),
            cardAuthorizationOf(amount = amount),
            null,
            {},
            {},
            {},
            {},
        )

    private fun TestScope.folio(): FolioState {
        source.page = { pageOf(cardAuthorizationOf()) }
        val wiring =
            FolioWiring(
                FakeFolioSource(),
                setOf(READ, RECEIVE),
                { it.run(null) },
                null,
                null,
                receipts = receipts,
                cardAuthorizations = source,
            )
        return FolioState(wiring, backgroundScope, FOLIO_ID.toString()).also {
            it.start()
            runCurrent()
        }
    }

    @Test
    fun aRereadDuringTheFiveSecondWaitLeavesASingleReadLoop() =
        runTest {
            source.page = { pageOf(cardAuthorizationOf(status = "PENDING")) }
            val state = section()
            assertEquals(1, source.pageCalls)
            advanceTimeBy(POLL / 2)
            runCurrent()
            state.reread()
            runCurrent()
            assertEquals(2, source.pageCalls)
            // O laço antigo venceria em 5 s; só o novo (2,5 s depois) pode ler.
            advanceTimeBy(POLL / 2 + 1)
            runCurrent()
            assertEquals(2, source.pageCalls, "o laço de antes da releitura imediata ainda lê")
            advanceTimeBy(POLL / 2)
            runCurrent()
            assertEquals(3, source.pageCalls)
            advanceTimeBy(POLL * 2)
            runCurrent()
            assertEquals(5, source.pageCalls, "uma leitura a cada 5 s, não duas")
        }

    @Test
    fun anOldReadThatFailsLateDoesNotShowAnErrorOverTheNewList() =
        runTest {
            val old = LateAnswer<CardAuthorizationPage>()
            source.page = { old.await() }
            val state = section()
            assertTrue(old.asked)
            source.page = { pageOf(cardAuthorizationOf(status = "CAPTURED")) }
            state.reread()
            runCurrent()
            old.fail(IOException("sem rede"))
            runCurrent()
            assertNull(state.error)
            assertEquals("CAPTURED", state.items.single().status)
        }

    @Test
    fun closingTheFolioWithTheReleaseInFlightDropsTheLateAnswerAndReadsNoMore() =
        runTest {
            val state = folio()
            val late = LateAnswer<CardAuthorization>()
            source.release = { _, _ -> late.await() }
            state.releaseCardAuthorization(AUTHORIZATION_ID)
            state.cardAuthorizationRelease?.confirm()
            runCurrent()
            assertTrue(late.asked)
            state.close()
            val reads = source.pageCalls
            late.answer(cardAuthorizationOf(releaseStatus = "SENT"))
            runCurrent()
            advanceTimeBy(POLL * 3)
            runCurrent()
            assertEquals(reads, source.pageCalls, "a conta fechada não relê a seção")
            assertEquals(1, source.releaseCalls.size)
            assertNull(
                state.cardAuthorizations
                    ?.items
                    ?.single()
                    ?.releaseStatus,
                "a resposta que chegou depois de fechar não troca a linha",
            )
        }

    @Test
    fun theCapturePrefillWithThousandsSendsExactlyTheAuthorizedAmount() =
        runTest {
            listOf("1000.50", "1000000.00", "0.01").forEach { authorized ->
                val state = capture(authorized)
                assertTrue(state.canConfirm, "[$authorized] o valor preenchido vale: ${state.amount}")
                state.confirm()
                runCurrent()
            }
            assertEquals(listOf("1000.50", "1000000.00", "0.01"), source.captureCalls.map { it.amount.toApi() })
        }

    @Test
    fun theTypedCaptureAmountIsSentAsTypedWithoutRounding() =
        runTest {
            listOf("1.000,50" to "1000.50", "92,05" to "92.05", "0,1" to "0.10", "R$ 7" to "7.00").forEach {
                val state = capture("5000.00")
                state.amount = it.first
                state.confirm()
                runCurrent()
            }
            assertEquals(listOf("1000.50", "92.05", "0.10", "7.00"), source.captureCalls.map { it.amount.toApi() })
        }

    @Test
    fun aCaptureAboveTheAuthorizedValueIsNeverClampedSilently() =
        runTest {
            val state = capture("500.00")
            state.amount = "600,00"
            state.confirm()
            runCurrent()
            // A conferência é do servidor (422 CARD_CAPTURE_EXCEEDS_AUTHORIZED): sai o valor digitado, sem corte.
            assertEquals(listOf("600.00"), source.captureCalls.map { it.amount.toApi() })
        }

    @Test
    fun theTypedRequestAmountIsSentAsTypedWithoutRounding() =
        runTest {
            listOf("1.000,50" to "1000.50", "92,05" to "92.05", "1.000.000,00" to "1000000.00").forEach {
                val state =
                    CardAuthorizationRequestState(
                        source,
                        receipts,
                        backgroundScope,
                        FOLIO_ID.toString(),
                        listOf("RECEPCAO_01"),
                        {},
                        {},
                    )
                state.amount = it.first
                state.confirm()
                runCurrent()
                state.close()
            }
            assertEquals(
                listOf("1000.50", "92.05", "1000000.00"),
                source.requestCalls.map { it.input.amount.toApi() },
            )
            assertTrue(source.requestCalls.all { it.input.terminal == "RECEPCAO_01" })
        }
}
