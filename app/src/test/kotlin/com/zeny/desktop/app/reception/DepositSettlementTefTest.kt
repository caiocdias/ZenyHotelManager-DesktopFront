package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.AUTHORIZATION_ID
import com.zeny.desktop.app.folio.CAPTURE_RECEIPT_ID
import com.zeny.desktop.app.folio.cardAuthorizationOf
import com.zeny.desktop.app.folio.cardRequestOf
import com.zeny.desktop.app.tef.TefSaleOutcome
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ONLY_TERMINAL = "A captura (ou liberação) é feita no terminal TEF de uma estação configurada."
private const val NO_NSU = "Não foi possível ler os dados da pré-autorização. Peça ao gerente que confira a caução."

/** A captura e a liberação TEF do acerto, no terminal da estação, reportadas pelas tabelas da E11. */
@OptIn(ExperimentalCoroutinesApi::class)
class DepositSettlementTefTest {
    private var rig: SettlementRig? = null

    @AfterTest
    fun cleanUp() {
        rig?.cleanUp()
    }

    private fun TestScope.settled(
        tefOnStation: Boolean = true,
        capture: Boolean = true,
        release: Boolean = true,
    ): SettlementRig {
        val r = SettlementRig(backgroundScope, tefOnStation).also { rig = it }
        r.source.settle = {
            settlementOf(listOfNotNull(TEF_CAPTURE.takeIf { capture }), listOfNotNull(TEF_RELEASE.takeIf { release }))
        }
        r.state.reload()
        runCurrent()
        r.settlement.settle()
        runCurrent()
        return r
    }

    private fun SettlementRig.capture() =
        settlement.lines
            .single()
            .items
            .filterIsInstance<SettlementItem.Capture>()
            .single()

    private fun SettlementRig.release() =
        settlement.lines
            .single()
            .items
            .filterIsInstance<SettlementItem.Release>()
            .single()

    @Test
    fun captureOnTheTerminalReadsTheNsuRunsTheTerminalAndReportsTheCaptureRequest() =
        runTest {
            val r = settled(release = false)
            r.settlement.captureOnTerminal(r.capture())
            r.settlement.captureOnTerminal(r.capture())
            runCurrent()
            assertNotNull(r.simulator.prompt)
            r.simulator.choose(true)
            runCurrent()

            assertEquals(listOf(AUTHORIZATION_ID), r.cards.nsuCalls)
            assertEquals(listOf("123456"), r.terminal.authorizationNsus)
            assertEquals(1, r.terminal.calls.count { it.startsWith("capture:") })
            assertEquals(
                CAPTURE_RECEIPT_ID,
                r.receipts.reportCalls
                    .single()
                    .receiptRequestId,
            )
            assertTrue(r.cards.captureCalls.isEmpty(), "o acerto já pediu a captura; o front não pede outra")
            assertIs<TefSaleOutcome.Recorded>(r.settlement.terminalRun(r.capture())?.outcome)

            r.receipts.get =
                {
                    cardRequestOf(
                        id = CAPTURE_RECEIPT_ID,
                        mode = "TEF",
                        status = "RECORDED",
                        chargeStatus = "SUCCEEDED",
                    )
                }
            advanceTimeBy(5_000)
            runCurrent()
            assertFalse(r.capture().pending)
            assertTrue(r.settlement.done)
        }

    @Test
    fun releaseOnTheTerminalRunsTheTerminalAndReportsTheReleaseResult() =
        runTest {
            val r = settled(capture = false)
            r.settlement.releaseOnTerminal(r.release())
            runCurrent()
            assertNotNull(r.simulator.prompt)
            r.simulator.choose(true)
            runCurrent()

            assertEquals(1, r.terminal.calls.count { it.startsWith("release:") })
            assertEquals(1, r.cards.releaseReportCalls.size)
            assertTrue(r.cards.releaseCalls.isEmpty(), "a liberação TEF não usa o endpoint do Smart POS")
            r.cards.get = { cardAuthorizationOf(id = it, mode = "TEF", status = "RELEASED") }
            advanceTimeBy(5_000)
            runCurrent()
            assertTrue(r.settlement.done)
        }

    @Test
    fun withoutTheNsuNothingTouchesTheTerminalAndTheNoteSaysWhy() =
        runTest {
            val r = settled()
            r.cards.authorizationNsu = { null }
            r.settlement.captureOnTerminal(r.capture())
            runCurrent()
            assertEquals(NO_NSU, r.settlement.note)
            r.settlement.releaseOnTerminal(r.release())
            runCurrent()
            assertEquals(NO_NSU, r.settlement.note)
            assertTrue(r.terminal.calls.isEmpty())
            assertNull(r.simulator.prompt)
        }

    @Test
    fun withoutTheTefOnTheStationNothingCallsTheTerminalAndConcludeIsBlockedWithTheText() =
        runTest {
            val r = settled(tefOnStation = false)
            r.settlement.captureOnTerminal(r.capture())
            r.settlement.releaseOnTerminal(r.release())
            runCurrent()

            assertTrue(r.terminal.calls.isEmpty())
            assertNull(r.simulator.prompt)
            assertTrue(r.cards.nsuCalls.isEmpty())
            assertEquals(ONLY_TERMINAL, r.settlement.blockedReason)
            assertFalse(r.state.canConclude)
        }

    @Test
    fun aDeclinedCaptureCanBeStartedAgainAfterTheRequestFails() =
        runTest {
            val r = settled(release = false)
            r.receipts.reportCardResult = { "DECLINED" }
            r.settlement.captureOnTerminal(r.capture())
            runCurrent()
            r.simulator.choose(false)
            runCurrent()
            assertIs<TefSaleOutcome.Declined>(r.settlement.terminalRun(r.capture())?.outcome)

            r.settlement.captureOnTerminal(r.capture())
            runCurrent()
            assertNotNull(r.simulator.prompt)
            assertEquals(2, r.terminal.calls.count { it.startsWith("capture:") })
        }

    @Test
    fun theTerminalRunNeverShowsTheNsuInToString() =
        runTest {
            val r = settled(release = false)
            r.settlement.captureOnTerminal(r.capture())
            runCurrent()
            val run = assertNotNull(r.settlement.terminalRun(r.capture()))
            assertFalse("123456" in run.toString())
            assertFalse("123456" in r.settlement.toString())
        }
}
