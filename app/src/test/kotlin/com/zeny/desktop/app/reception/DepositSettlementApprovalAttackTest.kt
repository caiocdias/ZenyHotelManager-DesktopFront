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
import com.zeny.desktop.app.folio.paymentOf
import com.zeny.desktop.app.folio.refundRequestOf
import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.RecordingTerminal
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefInstanceLock
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.app.tef.TefStation
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.core.facade.LateCheckOutQuote
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.facade.RefundSuggestion
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private const val GRANTED_TOKEN = "token-aprovado-e13"
private val READ_ONLY = setOf("billing.folios.read")

private fun tokenRefused() = ApiError.Problem(403, "APPROVAL_TOKEN_INVALID", null, emptyList())

private fun approvalRequired() =
    ApiError.ApprovalRequired("PAYMENT_REFUND", "billing.refunds.request", "payment", null, null)

/** O que o superior responde no pedido de aprovação, como o `ApprovalCoordinator.run`. */
private enum class Supervisor { GRANTS, CANCELS, TOKEN_REFUSED }

/** O assistente com TEF na estação, a devolução pelo provedor e as permissões e o superior dados. */
private class GuardRig(
    scope: CoroutineScope,
    permissions: Set<String>,
    var supervisor: Supervisor = Supervisor.GRANTS,
) {
    private val dir = Files.createTempDirectory("zeny-settlement-guard")
    private val lock = checkNotNull(TefInstanceLock.acquire(dir))
    private val node = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val journal = MemoryTefJournal()
    private val simulator = TefSimulator(MemoryTefSimulatorStore())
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
    var asked = 0
    val state: CheckOutState

    init {
        val station = TefStation(node.node("tef"), { "true" }, lock).also { it.terminalId = "CAIXA_01" }
        val desk = TefDesk(station, simulator, TefSaleFlow(terminal, journal, scope), scope)
        val wiring =
            FolioWiring(
                FakeFolioSource().apply { byReservation = { listOf(folioOf(id = FOLIO_ID, balance = "0.00")) } },
                permissions,
                { null },
                null,
                null,
                payments = payments,
                receipts = receipts,
                cardAuthorizations = cards,
                tef = desk,
                refunds = refunds,
                approveProviderRefund = ::approve,
            )
        state = CheckOutState(source, wiring, scope, SETTLEMENT_RESERVATION) { _, _ -> }
    }

    private suspend fun approve(action: ApprovableAction<RefundRequest>): ApiResponse<RefundRequest>? =
        try {
            action.run(null)
        } catch (
            @Suppress("SwallowedException") e: ApiError.ApprovalRequired,
        ) {
            asked++
            if (supervisor == Supervisor.CANCELS) null else action.run(GRANTED_TOKEN)
        }

    val settlement: DepositSettlementState get() = checkNotNull(state.settlement)

    fun cleanUp() {
        lock.close()
        node.removeNode()
        dir.toFile().deleteRecursively()
    }
}

/**
 * Ataque do testador à E13: a autorização nas entradas novas do acerto (sem `billing.payments.receive`) e a devolução
 * sugerida que pede aprovação de superior (cancelada, recusada e concedida).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DepositSettlementApprovalAttackTest {
    private var rig: GuardRig? = null

    @AfterTest
    fun cleanUp() {
        rig?.cleanUp()
    }

    private fun TestScope.opened(
        permissions: Set<String> = SETTLEMENT_PERMISSIONS,
        supervisor: Supervisor = Supervisor.GRANTS,
    ): GuardRig {
        val r = GuardRig(backgroundScope, permissions, supervisor).also { rig = it }
        r.state.reload()
        runCurrent()
        return r
    }

    /** O acerto com a sugestão de R$ 20,00 e o diálogo da devolução aberto com o motivo digitado. */
    private fun TestScope.refundAsked(supervisor: Supervisor): GuardRig {
        val r = opened(supervisor = supervisor)
        r.payments.payments = {
            listOf(
                paymentOf(
                    id = Uuid.parse(SETTLEMENT_PAYMENT),
                    method = "PIX",
                    amount = "100.00",
                    refundable = "100.00",
                ),
            )
        }
        r.source.settle = {
            settlementOf(suggestions = listOf(RefundSuggestion(SETTLEMENT_PAYMENT, Money.parse("20.00"))))
        }
        r.settlement.settle()
        runCurrent()
        r.refunds.request = { _, token ->
            when {
                token == null -> throw approvalRequired()
                r.supervisor == Supervisor.TOKEN_REFUSED -> throw tokenRefused()
                else -> refundRequestOf(paymentId = SETTLEMENT_PAYMENT, amount = "20.00", status = "RECORDED")
            }
        }
        val dialog = assertNotNull(r.settlement.refund(suggestionOf(r)))
        dialog.reason = "Hóspede pagou a mais"
        dialog.confirm()
        runCurrent()
        return r
    }

    private fun suggestionOf(r: GuardRig) =
        r.settlement.lines
            .single()
            .items
            .filterIsInstance<SettlementItem.Suggestion>()
            .single()

    @Test
    fun withoutReceivePermissionTheStepAsksTheReceiverAndNothingWrites() =
        runTest {
            val r = opened(permissions = READ_ONLY)
            val settlement = r.settlement
            assertEquals("Peça a quem recebe pagamentos para acertar a caução.", settlement.blockedReason)
            settlement.settle()
            settlement.retryWithPostedFee()
            runCurrent()
            assertTrue(r.source.settleCalls.isEmpty(), "nenhum acerto")
            assertTrue(settlement.lines.isEmpty())
            assertFalse(r.state.canConclude)
            r.state.conclude()
            runCurrent()
            assertTrue(r.source.calls.isEmpty(), "nenhum check-out")
        }

    @Test
    fun withoutReceivePermissionNoTerminalOperationStartsEvenForAPendingTefItem() =
        runTest {
            val r = opened(permissions = READ_ONLY)
            val capture =
                SettlementItem.Capture(
                    AUTHORIZATION_ID,
                    CAPTURE_RECEIPT_ID,
                    SETTLEMENT_FOLIO,
                    "TEF",
                    Money.parse("300.00"),
                    "Captura no terminal",
                    pending = true,
                )
            val release =
                SettlementItem.Release(AUTHORIZATION_ID, SETTLEMENT_FOLIO, "TEF", "TERMINAL_RELEASE", "Liberação", true)
            assertFalse(r.settlement.canActOnTerminal(capture), "sem a permissão, o botão do terminal não vale")
            r.settlement.captureOnTerminal(capture)
            r.settlement.releaseOnTerminal(release)
            runCurrent()
            assertTrue(r.cards.nsuCalls.isEmpty(), "o NSU não é lido")
            assertTrue(r.receipts.reportCalls.isEmpty(), "nada é reportado")
            assertNull(r.settlement.terminalRun(capture))
        }

    @Test
    fun withoutReceivePermissionNoRefundDialogOpens() =
        runTest {
            val r = opened(permissions = READ_ONLY)
            val suggestion =
                SettlementItem.Suggestion(SETTLEMENT_FOLIO, SETTLEMENT_PAYMENT, Money.parse("20.00"), "Devolução")
            assertNull(r.settlement.refund(suggestion))
            assertNull(r.settlement.refundDialog)
            assertTrue(r.refunds.requestCalls.isEmpty())
        }

    @Test
    fun aCancelledApprovalCreatesNoRefundAndLeavesTheSettlementAsItWas() =
        runTest {
            val r = refundAsked(Supervisor.CANCELS)
            assertEquals(1, r.asked)
            assertEquals(listOf<String?>(null), r.refunds.approvalTokens, "só a tentativa sem token")
            val dialog = assertNotNull(r.settlement.refundDialog)
            assertEquals("Aprovação cancelada. A devolução não foi pedida.", dialog.message)
            assertFalse(dialog.requested)
            r.settlement.closeRefund()
            assertEquals(1, r.source.settleCalls.size, "o acerto não é relido")
            assertFalse(r.settlement.canSettle, "a sugestão não pedida não oferece \"Acertar de novo\"")
            assertEquals(DepositSettlementText.suggestion(Money.parse("20.00")), suggestionOf(r).text)
            assertTrue(r.settlement.done)
        }

    @Test
    fun aRefusedApprovalTokenCreatesNoRefundAndDoesNotRereadTheSettlement() =
        runTest {
            val r = refundAsked(Supervisor.TOKEN_REFUSED)
            assertEquals(listOf(null, GRANTED_TOKEN), r.refunds.approvalTokens)
            val dialog = assertNotNull(r.settlement.refundDialog)
            assertFalse(dialog.requested, "nenhum pedido de devolução criado")
            assertNotNull(dialog.message)
            r.settlement.closeRefund()
            advanceTimeBy(15_000)
            runCurrent()
            assertEquals(1, r.source.settleCalls.size, "o acerto não é relido")
            assertFalse(r.settlement.canSettle, "a recusa não oferece \"Acertar de novo\"")
            assertEquals(DepositSettlementText.suggestion(Money.parse("20.00")), suggestionOf(r).text)
        }

    @Test
    fun aGrantedApprovalSendsTheTokenAndARecordedRefundRereadsTheSettlementWithANewKey() =
        runTest {
            val r = refundAsked(Supervisor.GRANTS)
            assertEquals(listOf(null, GRANTED_TOKEN), r.refunds.approvalTokens)
            assertEquals(
                Money.parse("20.00"),
                r.refunds.requestCalls
                    .single()
                    .input.amount,
            )
            runCurrent()
            assertEquals(2, r.source.settleCalls.size, "a devolução RECORDED relê o acerto")
            val keys = r.source.settleCalls.map { it.intent.key }
            assertEquals(2, keys.distinct().size)
        }
}
