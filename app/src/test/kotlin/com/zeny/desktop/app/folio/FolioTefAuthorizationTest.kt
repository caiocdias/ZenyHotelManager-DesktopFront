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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"
private const val NO_NSU_TEXT =
    "Não foi possível ler os dados da pré-autorização. Peça ao gerente que confira a caução."

/** A caução TEF na conta: pedido, captura e liberação pelo terminal do simulador, e as linhas TEF da seção. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
@Suppress("TooManyFunctions") // um teste por regra do brief
class FolioTefAuthorizationTest {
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

    private fun tefRow(
        status: String = "AUTHORIZED",
        captureReceiptRequestId: String? = null,
        releaseStatus: String? = null,
    ) = cardAuthorizationOf(
        mode = "TEF",
        status = status,
        terminal = null,
        captureReceiptRequestId = captureReceiptRequestId,
        releaseStatus = releaseStatus,
    )

    private fun TestScope.approve(rig: Rig) {
        runCurrent()
        assertNotNull(rig.simulator.prompt, "o simulador não recebeu a operação")
        rig.simulator.choose(true)
        runCurrent()
    }

    @Test
    fun anApprovedRequestIsReportedConfirmedAndRereadsTheSection() =
        runTest {
            val rig = rig(items = emptyList())
            rig.state.startTefAuthorization()
            val form = assertNotNull(rig.state.tefAuthorizationRequest)
            form.amount = "300,00"
            form.confirm()
            val pages = authorizations.pageCalls
            approve(rig)

            assertEquals(1, authorizations.tefRequestCalls.size)
            assertEquals(1, authorizations.authorizationReportCalls.size)
            assertEquals(1, rig.terminal.confirms.size)
            assertIs<TefSaleOutcome.Recorded>(form.operation.outcome)
            assertTrue(authorizations.pageCalls > pages, "a seção não foi relida")
        }

    @Test
    fun aRefusedRequestShowsTheCatalogTextAndNeverTouchesTheTerminal() =
        runTest {
            val rig = rig(items = emptyList())
            authorizations.requestTef =
                { _, _ -> throw ApiError.Problem(422, "PAYMENT_TEF_NOT_ENABLED", null, emptyList()) }
            rig.state.startTefAuthorization()
            val form = assertNotNull(rig.state.tefAuthorizationRequest)
            form.amount = "300,00"
            form.confirm()
            runCurrent()

            val message = assertNotNull(form.message)
            assertFalse("PAYMENT_TEF_NOT_ENABLED" in message)
            assertNull(rig.simulator.prompt)
            assertTrue(rig.terminal.calls.isEmpty())
        }

    @Test
    fun aDoubleClickOnTheRequestCallsTheServerOnce() =
        runTest {
            val rig = rig(items = emptyList())
            rig.state.startTefAuthorization()
            val form = assertNotNull(rig.state.tefAuthorizationRequest)
            form.amount = "300,00"
            form.confirm()
            form.confirm()
            approve(rig)

            assertEquals(1, authorizations.tefRequestCalls.size)
            assertEquals(1, rig.terminal.calls.count { it.startsWith("preAuthorize:") })
        }

    @Test
    fun captureReadsTheNsuThenRequestsThenRunsTheTerminalWithTheReturnedRequest() =
        runTest {
            val rig = rig()
            rig.state.openCardAuthorizationCapture(AUTHORIZATION_ID)
            val form = assertNotNull(rig.state.tefAuthorizationCapture)
            assertNull(rig.state.cardAuthorizationCapture)
            form.amount = "200,00"
            form.confirm()
            form.confirm()
            approve(rig)

            assertEquals(listOf(AUTHORIZATION_ID), authorizations.nsuCalls)
            assertEquals(1, authorizations.captureCalls.size)
            assertEquals(listOf(NSU_DEFAULT), rig.terminal.authorizationNsus)
            val report = receipts.reportCalls.single()
            assertEquals(CAPTURE_RECEIPT_ID, report.receiptRequestId)
            assertEquals(1, rig.terminal.confirms.size)
        }

    @Test
    fun aRefusedCaptureNeverTouchesTheTerminal() =
        runTest {
            val rig = rig()
            authorizations.capture =
                { _, _, _ -> throw ApiError.Problem(422, "CASHIER_SHIFT_REQUIRED", null, emptyList()) }
            rig.state.openCardAuthorizationCapture(AUTHORIZATION_ID)
            val form = assertNotNull(rig.state.tefAuthorizationCapture)
            form.confirm()
            runCurrent()

            assertNotNull(form.message)
            assertNull(rig.simulator.prompt)
            assertTrue(rig.terminal.calls.isEmpty())
        }

    @Test
    fun withoutTheNsuCaptureAndReleaseDoNotTouchTheTerminalAndSayWhy() =
        runTest {
            val rig = rig()
            authorizations.authorizationNsu = { null }
            rig.state.openCardAuthorizationCapture(AUTHORIZATION_ID)
            val capture = assertNotNull(rig.state.tefAuthorizationCapture)
            capture.confirm()
            runCurrent()
            assertEquals(NO_NSU_TEXT, capture.message)
            assertTrue(authorizations.captureCalls.isEmpty(), "a captura foi pedida ao servidor sem o NSU")
            assertNull(rig.simulator.prompt)
            rig.state.finishTefAuthorizationCapture()

            rig.state.releaseCardAuthorization(AUTHORIZATION_ID)
            val release = assertNotNull(rig.state.tefAuthorizationRelease)
            release.confirm()
            runCurrent()
            assertEquals(NO_NSU_TEXT, release.message)
            assertNull(rig.simulator.prompt)
            assertTrue(rig.terminal.calls.isEmpty())
        }

    @Test
    fun releaseAsksThenRunsTheTerminalOnceAndReportsTheRelease() =
        runTest {
            val rig = rig()
            rig.state.releaseCardAuthorization(AUTHORIZATION_ID)
            val form = assertNotNull(rig.state.tefAuthorizationRelease)
            assertNull(rig.state.cardAuthorizationRelease)
            assertTrue("R$" in form.text, form.text)
            form.confirm()
            form.confirm()
            approve(rig)

            assertEquals(listOf(AUTHORIZATION_ID), authorizations.nsuCalls)
            assertEquals(1, authorizations.releaseReportCalls.size)
            assertEquals(1, rig.terminal.confirms.size)
            assertTrue(authorizations.releaseCalls.isEmpty(), "a liberação TEF não usa o endpoint do Smart POS")
        }

    @Test
    fun aCaptureDeclinedAtTheTerminalGivesBackCaptureAndReleaseWhenTheRequestFailed() =
        runTest {
            val rig = rig()
            receipts.get = { cardRequestOf(id = it, mode = "TEF", chargeStatus = "FAILED") }
            rig.state.openCardAuthorizationCapture(AUTHORIZATION_ID)
            val form = assertNotNull(rig.state.tefAuthorizationCapture)
            form.confirm()
            runCurrent()
            rows = listOf(tefRow(captureReceiptRequestId = CAPTURE_RECEIPT_ID))
            rig.simulator.choose(false)
            runCurrent()
            rig.state.finishTefAuthorizationCapture()
            runCurrent()

            val item = rows.single()
            assertTrue(rig.state.canCaptureCardAuthorization(item))
            assertTrue(rig.state.canReleaseCardAuthorization(item))
        }

    @Test
    fun aPendingCaptureRequestHasNoButtonsAndSaysItExpiresByItself() =
        runTest {
            val item = tefRow(captureReceiptRequestId = CAPTURE_RECEIPT_ID)
            receipts.get = { cardRequestOf(id = it, mode = "TEF", chargeStatus = "PENDING") }
            val rig = rig(items = listOf(item))

            assertFalse(rig.state.canCaptureCardAuthorization(item))
            assertFalse(rig.state.canReleaseCardAuthorization(item))
            val guidance = CardAuthorizationText.guidance(item, "PENDING")
            assertTrue(guidance.any { it.startsWith("Captura no terminal TEF sem confirmação.") }, "$guidance")
        }

    @Test
    fun anExpiredCaptureRequestGivesBackBothButtons() =
        runTest {
            val item = tefRow(captureReceiptRequestId = CAPTURE_RECEIPT_ID)
            receipts.get = { cardRequestOf(id = it, mode = "TEF", chargeStatus = "EXPIRED") }
            val rig = rig(items = listOf(item))

            assertTrue(rig.state.canCaptureCardAuthorization(item))
            assertTrue(rig.state.canReleaseCardAuthorization(item))
        }

    @Test
    fun anUnknownChargeStatusOrAFailedReadHasNoButtons() =
        runTest {
            val item = tefRow(captureReceiptRequestId = CAPTURE_RECEIPT_ID)
            receipts.get = { cardRequestOf(id = it, mode = "TEF", chargeStatus = "ALIEN") }
            val unknown = rig(items = listOf(item))
            assertFalse(unknown.state.canCaptureCardAuthorization(item))
            assertFalse(unknown.state.canReleaseCardAuthorization(item))

            receipts.get = { throw ApiError.Network(IllegalStateException("fora do ar")) }
            val failed = rig(items = listOf(item))
            assertFalse(failed.state.canCaptureCardAuthorization(item))
            assertFalse(failed.state.canReleaseCardAuthorization(item))
        }

    @Test
    fun withoutTheTefOnTheStationTheTefRowsHaveNoActionsAndSayWhere() =
        runTest {
            val rig = rig(tefOnStation = false)
            val item = tefRow()

            assertFalse(rig.state.canRequestTef)
            assertFalse(rig.state.canCaptureCardAuthorization(item))
            assertFalse(rig.state.canReleaseCardAuthorization(item))
            assertTrue(rig.state.canCaptureCardAuthorization(cardAuthorizationOf()), "Smart POS não muda")
            assertNotNull(rig.state.cardAuthorizationHint(item))
            assertNull(rig.state.cardAuthorizationHint(cardAuthorizationOf()))
        }

    @Test
    fun theSmartPosRuleIsUnchangedByAPendingCaptureOnATefRow() =
        runTest {
            val rig = rig()
            assertFalse(
                rig.state.canCaptureCardAuthorization(
                    cardAuthorizationOf(captureReceiptRequestId = CAPTURE_RECEIPT_ID),
                ),
            )
        }

    private companion object {
        const val NSU_DEFAULT = "123456"
    }
}
