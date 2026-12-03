package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.AUTHORIZATION_ID
import com.zeny.desktop.app.folio.CAPTURE_RECEIPT_ID
import com.zeny.desktop.app.folio.FOLIO_ID
import com.zeny.desktop.app.folio.FakeCardAuthorizationSource
import com.zeny.desktop.app.folio.FakeFolioSource
import com.zeny.desktop.app.folio.FakePaymentSource
import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.app.folio.FakeRefundRequestSource
import com.zeny.desktop.app.folio.FolioWiring
import com.zeny.desktop.app.folio.cardAuthorizationOf
import com.zeny.desktop.app.folio.folioOf
import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.RecordingTerminal
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefInstanceLock
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.app.tef.TefStation
import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.core.facade.DepositSettlementResult
import com.zeny.desktop.core.facade.LateCheckOutQuote
import com.zeny.desktop.core.facade.RefundSuggestion
import com.zeny.desktop.core.facade.SettlementCapture
import com.zeny.desktop.core.facade.SettlementFolio
import com.zeny.desktop.core.facade.SettlementRelease
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CoroutineScope
import java.nio.file.Files
import java.util.UUID
import java.util.prefs.Preferences

internal const val SETTLEMENT_RESERVATION = "20000000-0000-0000-0000-0000000000e1"
internal const val SETTLEMENT_PAYMENT = "70000000-0000-0000-0000-0000000000d1"
internal val SETTLEMENT_FOLIO = FOLIO_ID.toString()
internal val SETTLEMENT_PERMISSIONS = setOf("billing.folios.read", "billing.payments.receive")

internal fun settlementOf(
    captures: List<SettlementCapture> = emptyList(),
    releases: List<SettlementRelease> = emptyList(),
    suggestions: List<RefundSuggestion> = emptyList(),
) = DepositSettlementResult.Settled(
    listOf(
        SettlementFolio(
            SETTLEMENT_FOLIO,
            "F-0001",
            Money.parse("0.00"),
            captures,
            releases,
            suggestions,
            Money.parse("0.00"),
        ),
    ),
    latePosted = false,
)

internal val TEF_CAPTURE = SettlementCapture(AUTHORIZATION_ID, CAPTURE_RECEIPT_ID, "TEF", Money.parse("300.00"))
internal val TEF_RELEASE = SettlementRelease(AUTHORIZATION_ID, "TEF", "TERMINAL_RELEASE")

/** O assistente de check-out com a detecção ligada e, opcionalmente, o TEF da estação e a devolução pelo provedor. */
internal class SettlementRig(
    scope: CoroutineScope,
    tefOnStation: Boolean = true,
    withRefunds: Boolean = true,
) {
    private val dir = Files.createTempDirectory("zeny-settlement-tef")
    private val lock = checkNotNull(TefInstanceLock.acquire(dir))
    private val node = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val journal = MemoryTefJournal()
    val simulator = TefSimulator(MemoryTefSimulatorStore())
    val terminal = RecordingTerminal(simulator, journal)
    val source = FakeCheckOutSource().apply { quote = { LateCheckOutQuote("14:00", Money.parse("80.00")) } }
    val cards =
        FakeCardAuthorizationSource().apply {
            page = { CardAuthorizationPage(listOf(cardAuthorizationOf(mode = "TEF")), null) }
            get = { cardAuthorizationOf(id = it, mode = "TEF") }
        }
    val receipts = FakeReceiptRequestSource()
    val payments = FakePaymentSource()
    val refunds = FakeRefundRequestSource()
    val approvals = mutableListOf<String>()
    val closings = mutableListOf<Pair<String?, Boolean>>()
    val wiring: FolioWiring
    val state: CheckOutState

    init {
        val station =
            TefStation(
                node.node("tef"),
                { "true" },
                lock,
            ).also { it.terminalId = if (tefOnStation) "CAIXA_01" else null }
        val desk = TefDesk(station, simulator, TefSaleFlow(terminal, journal, scope), scope)
        wiring =
            FolioWiring(
                FakeFolioSource().apply { byReservation = { listOf(folioOf(id = FOLIO_ID, balance = "0.00")) } },
                SETTLEMENT_PERMISSIONS,
                { null },
                null,
                null,
                payments = payments,
                receipts = receipts,
                cardAuthorizations = cards,
                tef = desk,
                refunds = refunds.takeIf { withRefunds },
                approveProviderRefund = {
                    approvals += "asked"
                    it.run(null)
                },
            )
        state =
            CheckOutState(source, wiring, scope, SETTLEMENT_RESERVATION) { notice, reload ->
                closings +=
                    notice to reload
            }
    }

    val settlement: DepositSettlementState get() = checkNotNull(state.settlement)

    fun cleanUp() {
        lock.close()
        node.removeNode()
        dir.toFile().deleteRecursively()
    }
}
