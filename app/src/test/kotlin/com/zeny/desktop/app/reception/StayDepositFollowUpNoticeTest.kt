package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.AUTHORIZATION_ID
import com.zeny.desktop.app.folio.FakeCardAuthorizationSource
import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.RecordingTerminal
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefInstanceLock
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.app.tef.TefStation
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.StayDepositMode
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** O aviso de fechar com o simulador à espera e o recado do reporte que chega com o diálogo fechado. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class StayDepositFollowUpNoticeTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-stay-deposit-notice")
    private val lock = checkNotNull(TefInstanceLock.acquire(dir))
    private val authorizations = FakeCardAuthorizationSource()
    private val simulator = TefSimulator(MemoryTefSimulatorStore())
    private val notices = mutableListOf<String>()

    @AfterTest
    fun cleanUp() {
        lock.close()
        base.removeNode()
        dir.deleteRecursively()
    }

    private fun TestScope.tef(): StayDepositFollowUpState {
        val journal = MemoryTefJournal()
        val station =
            TefStation(base.node("tef${UUID.randomUUID()}"), { "true" }, lock).also { it.terminalId = "CAIXA_01" }
        val desk =
            TefDesk(
                station,
                simulator,
                TefSaleFlow(RecordingTerminal(simulator, journal), journal, backgroundScope),
                backgroundScope,
            )
        return StayDepositFollowUpState(
            "60000000-0000-0000-0000-0000000000f1",
            AUTHORIZATION_ID,
            StayDepositMode.TEF,
            authorizations,
            desk,
            backgroundScope,
            Money.parse("150.00"),
            notices::add,
        ).also {
            it.start()
            runCurrent()
        }
    }

    @Test
    fun closingWithTheSimulatorWaitingWarnsThatTheCautionIsCancelled() =
        runTest {
            val state = tef()
            val warning = assertNotNull(state.closeWarning)
            assertTrue("Caução TEF" in warning, warning)
            assertTrue("cancela" in warning, warning)

            assertNotNull(state.tef).approve()
            runCurrent()

            assertNull(state.closeWarning)
        }

    @Test
    fun aHeldReportArrivingWithTheDialogClosedGoesToTheReceptionNotice() =
        runTest {
            val gate = CompletableDeferred<String>()
            authorizations.reportAuthorization = { _, _, _ -> gate.await() }
            val state = tef()
            assertNotNull(state.tef).approve()
            runCurrent()
            state.close()
            assertTrue(notices.isEmpty())

            gate.completeExceptionally(ApiError.Problem(409, "CARD_REPORT_CONFLICT", null, emptyList()))
            runCurrent()

            val text = notices.single()
            assertTrue("não foi desfeita" in text, text)
            assertFalse("CARD_REPORT_CONFLICT" in text)
            assertEquals(null, state.closeWarning)
        }
}
