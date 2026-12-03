package com.zeny.desktop.app.folio

import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.RecordingTerminal
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefInstanceLock
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSaleOutcome
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.app.tef.TefStation
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardAuthorizationPage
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
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"
private const val NO_NSU_TEXT =
    "Não foi possível ler os dados da pré-autorização. Peça ao gerente que confira a caução."

/** A correção da revisão final: repetição que registra, falha da leitura do NSU e caução que mudou. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class FolioTefAuthorizationFixTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-tef-caution")
    private val lock = checkNotNull(TefInstanceLock.acquire(dir))
    private val folios = FakeFolioSource()
    private val receipts = FakeReceiptRequestSource()
    private val authorizations = FakeCardAuthorizationSource()
    private val journal = MemoryTefJournal()
    private var rows: List<CardAuthorization> = emptyList()

    @AfterTest
    fun cleanUp() {
        lock.close()
        base.removeNode()
        dir.deleteRecursively()
    }

    private class Rig(
        val state: FolioState,
        val terminal: RecordingTerminal,
        val simulator: TefSimulator,
    )

    private fun TestScope.rig(
        tefOnStation: Boolean = true,
        items: List<CardAuthorization> = listOf(tefRow()),
    ): Rig {
        rows = items
        authorizations.page = { CardAuthorizationPage(rows, null) }
        val simulator = TefSimulator(MemoryTefSimulatorStore())
        val terminal = RecordingTerminal(simulator, journal)
        val station =
            TefStation(base.node("tef${UUID.randomUUID()}"), { "true" }, lock).also {
                it.terminalId = if (tefOnStation) "CAIXA_01" else null
            }
        val desk = TefDesk(station, simulator, TefSaleFlow(terminal, journal, backgroundScope), backgroundScope)
        val wiring =
            FolioWiring(
                folios,
                setOf(READ, RECEIVE),
                { it.run(null) },
                null,
                null,
                receipts = receipts,
                cardAuthorizations = authorizations,
                tef = desk,
            )
        val state =
            FolioState(wiring, backgroundScope, FOLIO_ID.toString()).also {
                it.start()
                runCurrent()
            }
        return Rig(state, terminal, simulator)
    }

    private fun tefRow() = cardAuthorizationOf(mode = "TEF", terminal = null)

    @Test
    fun aRetryThatEndsRecordedRereadsTheSectionAgain() =
        runTest {
            val rig = rig()
            authorizations.reportRelease = { _, _, _ -> throw ApiError.Problem(403, "FORBIDDEN", null, emptyList()) }
            rig.state.releaseCardAuthorization(AUTHORIZATION_ID)
            val form = assertNotNull(rig.state.tefAuthorizationRelease)
            form.confirm()
            runCurrent()
            rig.simulator.choose(true)
            runCurrent()
            assertTrue((form.operation.outcome as? TefSaleOutcome.Held)?.canRetry == true)
            authorizations.reportRelease = { _, _, _ -> "RECORDED" }
            val pages = authorizations.pageCalls

            form.operation.retryReport()
            runCurrent()

            assertIs<TefSaleOutcome.Recorded>(form.operation.outcome)
            assertTrue(authorizations.pageCalls > pages, "a seção não foi relida depois da repetição")
        }

    @Test
    fun aFailedNsuReadSeparatesNetworkRefusalAndMissingNsuAndNeverTouchesTheTerminal() =
        runTest {
            val rig = rig()
            val network = ApiError.Network(IllegalStateException("fora do ar"))
            val refusal = ApiError.Problem(403, "FORBIDDEN", null, emptyList())
            val cases =
                listOf<Pair<() -> String?, String>>(
                    ({ throw network }) to network.userMessage,
                    ({ throw refusal }) to refusal.userMessage,
                    ({ " " }) to NO_NSU_TEXT,
                )
            cases.forEach { (read, expected) ->
                authorizations.authorizationNsu = { read() }
                rig.state.releaseCardAuthorization(AUTHORIZATION_ID)
                val release = assertNotNull(rig.state.tefAuthorizationRelease)
                release.confirm()
                runCurrent()
                assertEquals(expected, release.message)
                rig.state.finishTefAuthorizationRelease()

                rig.state.openCardAuthorizationCapture(AUTHORIZATION_ID)
                val capture = assertNotNull(rig.state.tefAuthorizationCapture)
                capture.confirm()
                runCurrent()
                assertTrue(capture.message?.isNotBlank() == true)
                assertTrue(authorizations.captureCalls.isEmpty())
                rig.state.finishTefAuthorizationCapture()
            }
            assertTrue(rig.terminal.calls.isEmpty())
            assertNull(rig.simulator.prompt)
            assertTrue("FORBIDDEN" !in refusal.userMessage)
        }

    @Test
    fun aReleaseOnAStaleRowRereadsTheCautionAndNeverTouchesTheTerminal() =
        runTest {
            val rig = rig()
            authorizations.get = { cardAuthorizationOf(id = it, mode = "TEF", releaseStatus = "PENDING") }
            rig.state.releaseCardAuthorization(AUTHORIZATION_ID)
            val form = assertNotNull(rig.state.tefAuthorizationRelease)
            val pages = authorizations.pageCalls
            form.confirm()
            runCurrent()

            assertEquals(CardAuthorizationText.CHANGED, form.message)
            assertTrue(authorizations.nsuCalls.isEmpty())
            assertTrue(rig.terminal.calls.isEmpty())
            assertTrue(authorizations.pageCalls > pages, "a seção não foi relida")
        }
}
