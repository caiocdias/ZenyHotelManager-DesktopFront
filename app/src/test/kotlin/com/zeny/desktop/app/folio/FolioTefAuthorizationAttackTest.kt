package com.zeny.desktop.app.folio

import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.RecordingTerminal
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefInstanceLock
import com.zeny.desktop.app.tef.TefPhase
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.app.tef.TefStation
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardAuthorizationPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ATTACK_NO_NSU_TEXT =
    "Não foi possível ler os dados da pré-autorização. Peça ao gerente que confira a caução."

/**
 * Ataque do testador à caução TEF na conta (M8 E11): o diálogo fechado antes da escolha e durante o reporte, e a
 * leitura do NSU que falha.
 */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class FolioTefAuthorizationAttackTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-tef-caution-attack")
    private val lock = checkNotNull(TefInstanceLock.acquire(dir))
    private val folios = FakeFolioSource()
    private val receipts = FakeReceiptRequestSource()
    private val authorizations = FakeCardAuthorizationSource()
    private val journal = MemoryTefJournal()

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

    private fun TestScope.rig(): Rig {
        val rows: List<CardAuthorization> =
            listOf(cardAuthorizationOf(mode = "TEF", status = "AUTHORIZED", terminal = null))
        authorizations.page = { CardAuthorizationPage(rows, null) }
        val simulator = TefSimulator(MemoryTefSimulatorStore())
        val terminal = RecordingTerminal(simulator, journal)
        val station =
            TefStation(base.node("tef${UUID.randomUUID()}"), { "true" }, lock).also { it.terminalId = "CAIXA_01" }
        val desk = TefDesk(station, simulator, TefSaleFlow(terminal, journal, backgroundScope), backgroundScope)
        val wiring =
            FolioWiring(
                folios,
                setOf("billing.folios.read", "billing.payments.receive"),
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

    @Test
    fun aReleaseClosedBeforeTheChoiceIsCancelledAndNeverReported() =
        runTest {
            val rig = rig()
            rig.state.releaseCardAuthorization(AUTHORIZATION_ID)
            assertNotNull(rig.state.tefAuthorizationRelease).confirm()
            runCurrent()
            assertNotNull(rig.simulator.prompt, "o simulador não recebeu a liberação")

            rig.state.finishTefAuthorizationRelease()
            runCurrent()

            assertNull(rig.simulator.prompt, "a liberação ficou à espera no simulador depois de fechar")
            assertTrue(authorizations.releaseReportCalls.isEmpty())
            assertTrue(rig.terminal.confirms.isEmpty() && rig.terminal.undos.isEmpty())
            assertTrue(journal.all().isEmpty(), "${journal.all()}")
        }

    @Test
    fun aReleaseClosedDuringTheReportIsConfirmedByALateRecordedAndRereadsTheSection() =
        runTest {
            val rig = rig()
            val answer = CompletableDeferred<String>()
            authorizations.reportRelease = { _, _, _ -> answer.await() }
            rig.state.releaseCardAuthorization(AUTHORIZATION_ID)
            assertNotNull(rig.state.tefAuthorizationRelease).confirm()
            runCurrent()
            rig.simulator.choose(true)
            runCurrent()
            assertEquals(1, authorizations.releaseReportCalls.size)

            rig.state.finishTefAuthorizationRelease()
            runCurrent()
            assertNull(rig.state.tefAuthorizationRelease)
            val pages = authorizations.pageCalls

            answer.complete("RECORDED")
            runCurrent()

            assertEquals(1, rig.terminal.confirms.size, "o RECORDED tardio não confirmou no terminal")
            assertTrue(rig.terminal.undos.isEmpty())
            assertTrue(authorizations.pageCalls > pages, "o RECORDED tardio não releu a seção")
            assertTrue(journal.all().isEmpty())
        }

    @Test
    fun aCaptureClosedDuringTheReportWithALateForbiddenIsHeldNotUndoneAndNoticed() =
        runTest {
            val rig = rig()
            val answer = CompletableDeferred<String>()
            receipts.reportCardResult = { answer.await() }
            rig.state.openCardAuthorizationCapture(AUTHORIZATION_ID)
            val form = assertNotNull(rig.state.tefAuthorizationCapture)
            form.amount = "100,00"
            form.confirm()
            runCurrent()
            rig.simulator.choose(true)
            runCurrent()

            rig.state.finishTefAuthorizationCapture()
            runCurrent()
            answer.completeExceptionally(ApiError.Problem(403, "FORBIDDEN", null, emptyList()))
            runCurrent()

            assertTrue(rig.terminal.undos.isEmpty(), "o 403 tardio desfez a captura")
            assertTrue(rig.terminal.confirms.isEmpty(), "o 403 tardio confirmou a captura")
            assertEquals(listOf(TefPhase.ESCALATED), journal.all().map { it.phase })
            assertNotNull(rig.state.notice, "o 403 depois de fechar não avisou o painel")
        }

    @Test
    fun aFailedNsuReadOnReleaseNeverTouchesTheTerminal() =
        runTest {
            val rig = rig()
            val network = ApiError.Network(IOException("rede"))
            authorizations.authorizationNsu = { throw network }
            rig.state.releaseCardAuthorization(AUTHORIZATION_ID)
            val release = assertNotNull(rig.state.tefAuthorizationRelease)
            release.confirm()
            runCurrent()

            assertEquals(network.userMessage, release.message, "a rede fora não é o NSU ausente")
            assertNull(rig.simulator.prompt)
            assertTrue(rig.terminal.calls.isEmpty())
            assertTrue(authorizations.releaseReportCalls.isEmpty())
        }

    @Test
    fun aFailedNsuReadOnCaptureRequestsNothingNorTouchesTheTerminal() =
        runTest {
            val rig = rig()
            authorizations.authorizationNsu = { throw ApiError.Network(IOException("rede")) }
            rig.state.openCardAuthorizationCapture(AUTHORIZATION_ID)
            val capture = assertNotNull(rig.state.tefAuthorizationCapture)
            capture.confirm()
            runCurrent()

            assertTrue(authorizations.captureCalls.isEmpty(), "a captura foi pedida sem o NSU")
            assertNull(rig.simulator.prompt)
            assertTrue(rig.terminal.calls.isEmpty())
            assertNotNull(capture.message)
        }

    @Test
    fun aBlankNsuIsTreatedAsMissing() =
        runTest {
            val rig = rig()
            authorizations.authorizationNsu = { "  " }
            rig.state.releaseCardAuthorization(AUTHORIZATION_ID)
            val release = assertNotNull(rig.state.tefAuthorizationRelease)
            release.confirm()
            runCurrent()

            assertEquals(ATTACK_NO_NSU_TEXT, release.message)
            assertTrue(rig.terminal.calls.isEmpty())
        }
}
