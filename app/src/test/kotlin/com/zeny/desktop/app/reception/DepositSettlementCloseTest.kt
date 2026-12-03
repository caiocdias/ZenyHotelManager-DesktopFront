package com.zeny.desktop.app.reception

import com.zeny.desktop.core.facade.DepositSettlementResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** O acerto em voo ou incerto segura o "Fechar" e o Esc do assistente, e o fechamento depois dele relê o painel. */
@OptIn(ExperimentalCoroutinesApi::class)
class DepositSettlementCloseTest {
    private var rig: SettlementRig? = null

    @AfterTest
    fun cleanUp() {
        rig?.cleanUp()
    }

    @Test
    fun theSettlementInFlightHoldsCloseAndEscape() =
        runTest {
            val r = SettlementRig(backgroundScope).also { rig = it }
            val answer = CompletableDeferred<DepositSettlementResult>()
            r.source.settle = { answer.await() }
            r.state.reload()
            runCurrent()
            assertTrue(r.state.closesOnEscape)
            r.settlement.settle()
            runCurrent()

            assertTrue(r.state.busy, "o acerto em voo deixa o assistente ocupado")
            assertFalse(r.state.closesOnEscape, "o Esc não cancela o acerto em voo")

            answer.complete(settlementOf())
            runCurrent()
            assertFalse(r.state.busy)
            assertTrue(r.state.closesOnEscape)
        }

    @Test
    fun closingWithTheSettlementUnconfirmedReloadsThePanel() =
        runTest {
            val r = SettlementRig(backgroundScope).also { rig = it }
            r.source.settle = { throw IOException("rede") }
            r.state.reload()
            runCurrent()
            r.settlement.settle()
            runCurrent()
            assertTrue(r.settlement.unconfirmed)
            assertFalse(r.state.closesOnEscape, "o resultado desconhecido não fecha pelo Esc")

            r.state.close()

            assertEquals(listOf(true), r.closings.map { it.second }, "o acerto incerto relê o painel")
        }
}
