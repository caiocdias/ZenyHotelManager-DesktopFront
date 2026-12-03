package com.zeny.desktop.app.reception

import androidx.compose.runtime.mutableStateMapOf
import com.zeny.desktop.app.folio.CardAuthorizationSource
import com.zeny.desktop.app.folio.CardAuthorizationText
import com.zeny.desktop.app.folio.FolioWiring
import com.zeny.desktop.app.folio.TefCautionRun
import com.zeny.desktop.app.tef.TefOperationKind
import com.zeny.desktop.app.tef.TefSaleOutcome
import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val TEF = "TEF"
private const val TERMINAL_RELEASE = "TERMINAL_RELEASE"
private val MOVING = setOf("PENDING", "AUTHORIZED")

/**
 * A captura e a liberação TEF do acerto, no terminal da estação (ADR 0017): cada operação é um [TefCautionRun] da
 * E11, que segue a tabela do endpoint dela, sem tabela nova. A captura usa o pedido de recebimento que o acerto já
 * criou (o front não pede outra); a liberação, o valor da caução lido do servidor. O NSU é lido de cada vez e vive só
 * entre a leitura e a chamada ao terminal: nunca é guardado, mostrado nem logado.
 */
@Suppress("TooManyFunctions") // captura, liberação, o NSU e o ciclo de cada operação
internal class DepositSettlementTerminal(
    private val wiring: FolioWiring,
    private val scope: CoroutineScope,
    private val closed: () -> Boolean,
    private val note: (String?) -> Unit,
) {
    private val runs = mutableStateMapOf<String, TefCautionRun>()

    /** O TEF está disponível nesta estação (simulador ligado, terminal configurado e trava de instância). */
    val available: Boolean get() = wiring.tef?.station?.available == true

    /** A operação do [item] no terminal, se já foi pedida. */
    fun run(item: SettlementItem): TefCautionRun? = runs[keyOf(item)]

    /** O [item] é feito no terminal da estação (captura TEF, liberação `TERMINAL_RELEASE` do TEF). */
    fun isTerminalItem(item: SettlementItem): Boolean =
        when (item) {
            is SettlementItem.Capture -> item.mode == TEF
            is SettlementItem.Release -> item.mode == TEF && item.action == TERMINAL_RELEASE
            is SettlementItem.Suggestion -> false
        }

    /** A ação do terminal do [item] vale agora: o TEF da estação, o item pendente e feito no terminal. */
    private fun startable(item: SettlementItem): Boolean =
        available && !closed() && item.pending && isTerminalItem(item)

    /** O botão do terminal do [item]: o item vale e não há operação em curso nem registrada. */
    fun canStart(item: SettlementItem): Boolean = startable(item) && restartable(runs[keyOf(item)])

    fun capture(item: SettlementItem.Capture) {
        val desk = wiring.tef?.takeIf { startable(item) }
        val receipts = wiring.receipts
        val cards = wiring.cardAuthorizations
        if (desk == null || receipts == null || cards == null) return
        val run = start(item, TefOperationKind.CAPTURE) ?: return
        val op = run.newOperation(item.amount)
        scope.launch {
            val nsu = guarded { nsuRead(cards, item.folioId, item.cardAuthorizationRequestId) }
            if (op == null || nsu == null || closed()) {
                runs.remove(keyOf(item))
            } else {
                run.begin(op, { desk.flow.retryReport(receipts, op.operationId) }) {
                    desk.flow.runCapture(receipts, item.folioId, item.receiptRequestId, op, nsu)
                }
            }
        }
    }

    fun release(item: SettlementItem.Release) {
        val desk = wiring.tef?.takeIf { startable(item) }
        val cards = wiring.cardAuthorizations
        if (desk == null || cards == null) return
        val run = start(item, TefOperationKind.RELEASE) ?: return
        scope.launch {
            val read =
                guarded {
                    val authorization = cards.get(item.folioId, item.cardAuthorizationRequestId)
                    if (authorization.status in MOVING) {
                        nsuRead(
                            cards,
                            item.folioId,
                            item.cardAuthorizationRequestId,
                        )?.let { authorization.amount to it }
                    } else {
                        note(CardAuthorizationText.CHANGED)
                        null
                    }
                }
            val op = read?.let { run.newOperation(it.first) }
            if (read == null || op == null || closed()) {
                runs.remove(keyOf(item))
            } else {
                run.begin(op, { desk.flow.retryAuthorizationReport(cards, op.operationId) }) {
                    desk.flow.runRelease(cards, item.folioId, item.cardAuthorizationRequestId, op, read.second)
                }
            }
        }
    }

    fun close() {
        runs.values.forEach { it.close() }
    }

    /** Sem operação, ou com uma recusada ou retida sem o que repetir: cabe iniciar outra. */
    private fun restartable(run: TefCautionRun?): Boolean =
        run == null || (run.outcome != null && run.outcome !is TefSaleOutcome.Recorded && !run.canRetry)

    /** Uma operação nova do [item]; nula com outra em curso ou já registrada. Uma recusada ou retida abre outra. */
    private fun start(
        item: SettlementItem,
        kind: TefOperationKind,
    ): TefCautionRun? {
        val key = keyOf(item)
        val current = runs[key]
        val desk = wiring.tef?.takeIf { restartable(current) }
        return desk?.let {
            current?.close()
            note(null)
            TefCautionRun(it, scope, kind, onFinished = {}, onNotice = { text -> note(text) }).also { run ->
                runs[key] = run
            }
        }
    }

    /** O NSU da pré-autorização; sem ele, o texto em [note] e `null`. */
    private suspend fun nsuRead(
        cards: CardAuthorizationSource,
        folioId: String,
        authorizationId: String,
    ): String? =
        cards.authorizationNsu(folioId, authorizationId)?.takeIf { it.isNotBlank() }
            ?: run {
                note(CardAuthorizationText.NO_NSU)
                null
            }

    /** O que o [read] devolve; a falha dá o texto do catálogo (ou o do NSU) em [note] e `null`. */
    private suspend fun <T : Any> guarded(read: suspend () -> T?): T? =
        try {
            read()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiError) {
            note(e.userMessage)
            null
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            note(CardAuthorizationText.NO_NSU)
            null
        }

    private fun keyOf(item: SettlementItem): String =
        when (item) {
            is SettlementItem.Capture -> "capture:${item.receiptRequestId}"
            is SettlementItem.Release -> "release:${item.cardAuthorizationRequestId}"
            is SettlementItem.Suggestion -> "suggestion:${item.paymentId}"
        }

    override fun toString(): String = "DepositSettlementTerminal(runs=${runs.size})"
}
