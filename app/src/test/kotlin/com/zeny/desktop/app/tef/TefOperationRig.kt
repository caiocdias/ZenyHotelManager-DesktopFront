package com.zeny.desktop.app.tef

import com.zeny.desktop.app.folio.AUTHORIZATION_ID
import com.zeny.desktop.app.folio.CAPTURE_RECEIPT_ID
import com.zeny.desktop.app.folio.FakeCardAuthorizationSource
import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.app.folio.FakeRefundRequestSource
import com.zeny.desktop.app.folio.REFUND_REQUEST_ID
import com.zeny.desktop.core.facade.CardMethod
import com.zeny.desktop.core.facade.CardResultInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlin.random.Random

/** O NSU da pré-autorização que a tela leu do servidor e passa ao terminal na captura e na liberação. */
const val AUTHORIZATION_NSU = "48151623"

/** O NSU da venda original que a tela leu do pagamento e passa ao terminal no estorno. */
const val SALE_NSU = "27182818"

/** As três operações da caução. */
val cautionKinds = listOf(TefOperationKind.PRE_AUTHORIZATION, TefOperationKind.CAPTURE, TefOperationKind.RELEASE)

/** Um reporte que chegou a um endpoint: o alvo (pedido ou caução), o corpo, a chave e o diário naquele momento. */
class TefReport(
    val endpoint: String,
    val targetId: String,
    val input: CardResultInput,
    val key: String,
    val journalAt: List<TefJournalEntry>,
)

/**
 * O que um teste de operação TEF precisa: a operação [op] do tipo [kind], o diário, a loja, o simulador, o terminal
 * que registra e as fontes falsas; [start] dispara a operação pelo método do `TefSaleFlow` do tipo, e [respond]
 * programa o endpoint do tipo.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TefOperationRig(
    val kind: TefOperationKind,
    private val test: TestScope,
    val journal: TefJournal = MemoryTefJournal(),
    val store: TefSimulatorStore = MemoryTefSimulatorStore(),
    seed: Int = 17,
    operationId: String = "40000000-0000-0000-0000-0000000000${kind.ordinal}1",
) {
    val simulator = TefSimulator(store, Random(seed))
    val terminal = RecordingTerminal(simulator, journal)
    val authorizations = FakeCardAuthorizationSource()
    val receipts = FakeReceiptRequestSource()
    val refunds = FakeRefundRequestSource()
    val op = tefOperation(kind, operationId)
    val reports = mutableListOf<TefReport>()

    val keys get() = reports.map { it.key }

    /** O alvo do reporte: o pedido de recebimento (venda, captura) ou a caução (pré-autorização, liberação). */
    val targetId: String
        get() =
            when (kind) {
                TefOperationKind.SALE -> RECEIPT_REQUEST_ID
                TefOperationKind.CAPTURE -> CAPTURE_RECEIPT_ID
                TefOperationKind.REFUND -> REFUND_REQUEST_ID
                else -> AUTHORIZATION_ID
            }

    /** O endpoint que recebe o reporte do tipo. */
    val endpoint: String
        get() =
            when (kind) {
                TefOperationKind.SALE, TefOperationKind.CAPTURE -> "card-result do pedido"
                TefOperationKind.PRE_AUTHORIZATION -> "card-result da caução"
                TefOperationKind.RELEASE -> "release-result"
                TefOperationKind.REFUND -> "card-result da devolução"
            }

    init {
        respond("RECORDED")
    }

    fun flow(scope: CoroutineScope = test.backgroundScope) = TefSaleFlow(terminal, journal, scope)

    /** Responde aos reportes na ordem: `String` é o `outcome`, `Throwable` é lançado; o último se repete. */
    fun respond(vararg answers: Any) {
        var count = 0
        val answer: (String, String, CardResultInput, String) -> String = { endpoint, target, input, key ->
            reports += TefReport(endpoint, target, input, key, journal.all())
            when (val next = answers[minOf(count++, answers.size - 1)]) {
                is Throwable -> throw next
                else -> next as String
            }
        }
        receipts.reportCardResult = { answer("card-result do pedido", it.receiptRequestId, it.input, it.intent.key) }
        authorizations.reportAuthorization = { id, input, intent ->
            answer("card-result da caução", id, input, intent.key)
        }
        authorizations.reportRelease = { id, input, intent -> answer("release-result", id, input, intent.key) }
        refunds.report = { input, intent -> answer("card-result da devolução", REFUND_REQUEST_ID, input, intent.key) }
    }

    /** Dispara a operação pelo método do tipo, no mesmo `TefSaleFlow` ou noutro. */
    fun start(
        flow: TefSaleFlow,
        caller: CoroutineScope = test,
    ): Deferred<TefSaleOutcome> =
        caller.async {
            when (kind) {
                TefOperationKind.SALE -> {
                    val sale = TefSale(op.operationId, op.amount, CardMethod.CREDIT, op.terminalId)
                    flow.run(receipts, FOLIO_ID, RECEIPT_REQUEST_ID, sale)
                }

                TefOperationKind.PRE_AUTHORIZATION -> {
                    flow.runPreAuthorization(authorizations, FOLIO_ID, AUTHORIZATION_ID, op)
                }

                TefOperationKind.CAPTURE -> {
                    flow.runCapture(receipts, FOLIO_ID, CAPTURE_RECEIPT_ID, op, AUTHORIZATION_NSU)
                }

                TefOperationKind.RELEASE -> {
                    flow.runRelease(authorizations, FOLIO_ID, AUTHORIZATION_ID, op, AUTHORIZATION_NSU)
                }

                TefOperationKind.REFUND -> {
                    flow.runRefund(refunds, FOLIO_ID, REFUND_REQUEST_ID, op, SALE_NSU)
                }
            }
        }

    /** A operação escolhida no simulador ("Aprovar" ou "Recusar") e o fim dela. */
    suspend fun chosen(
        flow: TefSaleFlow,
        approve: Boolean = true,
    ): TefSaleOutcome {
        val outcome = start(flow)
        test.runCurrent()
        simulator.choose(approve)
        return outcome.await()
    }

    /** "Repetir o reporte" pelo método da família do tipo. */
    suspend fun retry(flow: TefSaleFlow): TefSaleOutcome =
        when (kind) {
            TefOperationKind.SALE, TefOperationKind.CAPTURE -> flow.retryReport(receipts, op.operationId)
            TefOperationKind.REFUND -> flow.retryRefundReport(refunds, op.operationId)
            else -> flow.retryAuthorizationReport(authorizations, op.operationId)
        }

    /** Todos os reportes que chegaram às fontes, em qualquer endpoint. */
    val sourceReportCount: Int
        get() =
            receipts.reportCalls.size + authorizations.authorizationReportCalls.size +
                authorizations.releaseReportCalls.size + refunds.reportCalls.size
}
