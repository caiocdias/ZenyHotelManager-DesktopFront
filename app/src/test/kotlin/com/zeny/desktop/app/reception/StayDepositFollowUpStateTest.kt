package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.AUTHORIZATION_ID
import com.zeny.desktop.app.folio.CardAuthorizationText
import com.zeny.desktop.app.folio.FakeCardAuthorizationSource
import com.zeny.desktop.app.folio.cardAuthorizationOf
import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.RecordingTerminal
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefInstanceLock
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSaleOutcome
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.app.tef.TefStation
import com.zeny.desktop.core.facade.StayDepositMode
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val FOLLOW_FOLIO = "60000000-0000-0000-0000-0000000000f1"

/** O acompanhamento da caução pedida com o check-in: releitura do Smart POS e pré-autorização TEF. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class StayDepositFollowUpStateTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-stay-deposit")
    private val lock = checkNotNull(TefInstanceLock.acquire(dir))
    private val authorizations = FakeCardAuthorizationSource()
    private val simulator = TefSimulator(MemoryTefSimulatorStore())

    @AfterTest
    fun cleanUp() {
        lock.close()
        base.removeNode()
        dir.deleteRecursively()
    }

    private fun TestScope.desk(terminal: String? = "CAIXA_01"): TefDesk {
        val journal = MemoryTefJournal()
        val station =
            TefStation(base.node("tef${UUID.randomUUID()}"), { "true" }, lock).also { it.terminalId = terminal }
        return TefDesk(
            station,
            simulator,
            TefSaleFlow(RecordingTerminal(simulator, journal), journal, backgroundScope),
            backgroundScope,
        )
    }

    private fun TestScope.smartPos() =
        StayDepositFollowUpState(
            FOLLOW_FOLIO,
            AUTHORIZATION_ID,
            StayDepositMode.SMART_POS,
            authorizations,
            null,
            backgroundScope,
            Money.parse("150.00"),
        )

    private fun TestScope.tef(desk: TefDesk? = desk()) =
        StayDepositFollowUpState(
            FOLLOW_FOLIO,
            AUTHORIZATION_ID,
            StayDepositMode.TEF,
            authorizations,
            desk,
            backgroundScope,
            Money.parse("150.00"),
        )

    @Test
    fun smartPosReadsNowAndEveryFiveSecondsWhilePendingThenStops() =
        runTest {
            var status = "PENDING"
            authorizations.get =
                {
                    cardAuthorizationOf(
                        id = it,
                        status = status,
                        requestStatus =
                            if (status ==
                                "PENDING"
                            ) {
                                "PENDING"
                            } else {
                                null
                            },
                    )
                }
            val state = smartPos()
            state.start()
            runCurrent()
            assertEquals(1, authorizations.getCalls.size)
            assertEquals(CardAuthorizationText.situation(cardAuthorizationOf(status = "PENDING")), state.situationText)
            assertTrue(state.guidance.isNotEmpty())
            assertNull(state.tef)

            advanceTimeBy(4_999)
            runCurrent()
            assertEquals(1, authorizations.getCalls.size)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(2, authorizations.getCalls.size)

            status = "AUTHORIZED"
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(3, authorizations.getCalls.size)
            assertEquals(
                CardAuthorizationText.situation(cardAuthorizationOf(status = "AUTHORIZED")),
                state.situationText,
            )
            advanceTimeBy(30_000)
            runCurrent()
            assertEquals(3, authorizations.getCalls.size)
        }

    @Test
    fun startTwiceReadsOnce() =
        runTest {
            val state = smartPos()
            state.start()
            state.start()
            runCurrent()
            assertEquals(1, authorizations.getCalls.size)
        }

    @Test
    fun closeStopsTheRereadAndDropsTheCaution() =
        runTest {
            authorizations.get = { cardAuthorizationOf(id = it, status = "PENDING") }
            val state = smartPos()
            state.start()
            runCurrent()
            state.close()
            advanceTimeBy(30_000)
            runCurrent()
            assertEquals(1, authorizations.getCalls.size)
            assertNull(state.situationText)
        }

    @Test
    fun aFailedReadWarnsAndTriesAgain() =
        runTest {
            var fail = true
            authorizations.get = {
                if (fail) error("fora do ar")
                cardAuthorizationOf(id = it, status = "AUTHORIZED")
            }
            val state = smartPos()
            state.start()
            runCurrent()
            assertNotNull(state.notice)
            assertNull(state.situationText)
            fail = false
            advanceTimeBy(5_000)
            runCurrent()
            assertNull(state.notice)
            assertNotNull(state.situationText)
        }

    @Test
    fun tefRunsThePreAuthorizationWithTheDepositAmountAndReports() =
        runTest {
            val state = tef()
            state.start()
            runCurrent()
            val run = assertNotNull(state.tef)
            val prompt = assertNotNull(run.prompt)
            assertEquals(Money.parse("150.00"), prompt.amount)
            assertTrue(authorizations.getCalls.isEmpty())

            run.approve()
            runCurrent()

            assertIs<TefSaleOutcome.Recorded>(run.outcome)
            assertEquals(listOf(AUTHORIZATION_ID), authorizations.authorizationReportCalls.map { it.id })
        }

    @Test
    fun closingBeforeTheChoiceCancelsTheOperationAndReportsNothing() =
        runTest {
            val state = tef()
            state.start()
            runCurrent()
            assertNotNull(state.tef?.prompt)
            state.close()
            runCurrent()
            assertNull(simulator.prompt)
            assertTrue(authorizations.authorizationReportCalls.isEmpty())
        }

    @Test
    fun tefWithoutTerminalOnTheStationExplainsAndRunsNothing() =
        runTest {
            val state = tef(desk(terminal = null))
            state.start()
            runCurrent()
            assertNotNull(state.notice)
            assertNull(simulator.prompt)
        }

    @Test
    fun toStringCarriesNoCardData() =
        runTest {
            authorizations.get = { cardAuthorizationOf(id = it, status = "AUTHORIZED") }
            val state = smartPos()
            state.start()
            runCurrent()
            listOf("RECEPCAO_01", "VISA", "4242", "150").forEach { assertFalse(it in state.toString(), it) }
        }
}
