package com.zeny.desktop.app.tef

import com.zeny.desktop.app.folio.CardAuthorizationSource
import com.zeny.desktop.app.folio.ReceiptRequestSource
import com.zeny.desktop.app.folio.RefundRequestSource
import com.zeny.desktop.core.facade.CardResultInput
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/** O fim da operação TEF para a tela; bandeira e final só para mostrar ao operador, fora do `toString()` (ADR 0017). */
sealed interface TefSaleOutcome {
    data class Recorded(
        val text: String,
        val brand: String?,
        val last4: String?,
    ) : TefSaleOutcome {
        override fun toString(): String = "Recorded(text=$text)"
    }

    data class Undone(
        val text: String,
    ) : TefSaleOutcome

    /** Nada foi cobrado: recusa, desistência antes da escolha ou terminal que não passou a venda. */
    data class Declined(
        val text: String,
    ) : TefSaleOutcome

    /** Ficou para conferência; [canRetry] diz se "Repetir o reporte" serve (`retryReport` ou o da caução). */
    data class Held(
        val text: String,
        val canRetry: Boolean,
    ) : TefSaleOutcome
}

/**
 * Uma operação interrompida achada na abertura do app, sem dados do cartão; [undone] diz se foi desfeita no terminal
 * e [kind] diz qual foi (venda ou operação da caução).
 */
data class TefInterruptedSale(
    val saleId: String,
    val amount: Money,
    val terminalId: String,
    val undone: Boolean,
    val kind: TefOperationKind = TefOperationKind.SALE,
) {
    override fun toString(): String = "TefInterruptedSale(saleId=$saleId, kind=$kind, amount=$amount, undone=$undone)"
}

private const val MAX_REPORTS = 3
private val SAME_KEY_PAUSE = 1.seconds
private val NEW_KEY_PAUSE = 2.seconds

/** O `outcome` da recusa; com o terminal recusando, a tabela de cada endpoint dá o texto da recusa. */
private const val DECLINED_OUTCOME = "DECLINED"

/** Os textos do flow fora da tabela de decisão, para cada operação. */
@Suppress("LongParameterList") // um texto por desfecho do flow
private class FlowTexts(
    val cancelled: String,
    val failed: String,
    val terminalFailed: String,
    val confirmFailed: String,
    val undoFailed: String,
    val exhausted: String,
    val journalUnavailable: String,
    val journalUndone: String,
    val nothingToRetry: String,
)

/** Os textos da venda, os da E03. */
private val SALE_TEXTS =
    FlowTexts(
        cancelled = "Venda cancelada antes da escolha no terminal. Nada foi cobrado.",
        failed = "O terminal não passou a venda. Nada foi cobrado.",
        terminalFailed =
            "O terminal não respondeu à venda e o app tentou desfazê-la. Peça ao gerente que confira o terminal e a " +
                "conta.",
        confirmFailed =
            "A venda foi registrada na conta, mas o terminal não a confirmou. Peça ao gerente que confira o terminal.",
        undoFailed = "O terminal não desfez a venda. Peça ao gerente que confira o terminal e a conta.",
        exhausted =
            "Não foi possível registrar a venda depois de três tentativas. Ela não foi confirmada nem desfeita: " +
                "repita o reporte ou peça ao gerente que confira a conta.",
        journalUnavailable =
            "Não foi possível gravar a venda neste computador. Nada foi cobrado: peça ao suporte que confira o disco.",
        journalUndone =
            "Não foi possível gravar a venda neste computador: ela foi desfeita no terminal. Nada foi cobrado.",
        nothingToRetry = "Não há reporte a repetir para esta venda. Peça ao gerente que confira a conta.",
    )

/** Os textos de uma operação da caução: [name] sem artigo (todas femininas) e o que fica no cartão sem ela ([safe]). */
private fun cautionTexts(
    name: String,
    safe: String,
): FlowTexts {
    val ask = "Peça ao gerente que confira"
    return FlowTexts(
        cancelled = "A $name foi cancelada antes da escolha no terminal. $safe",
        failed = "O terminal não passou a $name. $safe",
        terminalFailed = "O terminal não respondeu à $name e o app tentou desfazê-la. $ask o terminal e a conta.",
        confirmFailed = "A $name foi registrada na conta, mas o terminal não a confirmou. $ask o terminal.",
        undoFailed = "O terminal não desfez a $name. $ask o terminal e a conta.",
        exhausted =
            "Não foi possível registrar a $name depois de três tentativas. Ela não foi confirmada nem desfeita: " +
                "repita o reporte ou peça ao gerente que confira a conta.",
        journalUnavailable =
            "Não foi possível gravar a $name neste computador. $safe Peça ao suporte que confira o disco.",
        journalUndone = "Não foi possível gravar a $name neste computador: ela foi desfeita no terminal. $safe",
        nothingToRetry = "Não há reporte a repetir para esta $name. $ask a conta.",
    )
}

private val PRE_AUTHORIZATION_TEXTS = cautionTexts("caução", "Nada foi bloqueado no cartão.")
private val CAPTURE_TEXTS = cautionTexts("captura da caução", "Nada foi cobrado.")
private val RELEASE_TEXTS = cautionTexts("liberação da caução", "A caução continua no cartão.")

/** Os textos do estorno da venda (masculino, fora de [cautionTexts]). */
private val REFUND_TEXTS =
    FlowTexts(
        cancelled = "Estorno cancelado antes da escolha no terminal. Nada foi devolvido.",
        failed = "O terminal não passou o estorno. Nada foi devolvido.",
        terminalFailed =
            "O terminal não respondeu ao estorno e o app tentou desfazê-lo. Peça ao gerente que confira o terminal e " +
                "a conta.",
        confirmFailed =
            "O estorno foi registrado, mas o terminal não o confirmou. Peça ao gerente que confira o terminal.",
        undoFailed = "O terminal não desfez o estorno. Peça ao gerente que confira o terminal e a conta.",
        exhausted =
            "Não foi possível registrar o estorno depois de três tentativas. Ele não foi confirmado nem desfeito: " +
                "repita o reporte antes do prazo ou peça ao gerente que confira a conta.",
        journalUnavailable =
            "Não foi possível gravar o estorno neste computador. Nada foi devolvido: peça ao suporte que confira o " +
                "disco.",
        journalUndone =
            "Não foi possível gravar o estorno neste computador: ele foi desfeito no terminal. Nada foi devolvido.",
        nothingToRetry = "Não há reporte a repetir para este estorno. Peça ao gerente que confira a conta.",
    )

private fun TefOperationKind.texts(): FlowTexts =
    when (this) {
        TefOperationKind.SALE -> SALE_TEXTS
        TefOperationKind.PRE_AUTHORIZATION -> PRE_AUTHORIZATION_TEXTS
        TefOperationKind.CAPTURE -> CAPTURE_TEXTS
        TefOperationKind.RELEASE -> RELEASE_TEXTS
        TefOperationKind.REFUND -> REFUND_TEXTS
    }

/** As operações reportadas no `card-result` do pedido de recebimento ([TefSaleFlow.retryReport]). */
private val RECEIPT_REQUEST_KINDS = setOf(TefOperationKind.SALE, TefOperationKind.CAPTURE)

/** As operações reportadas nos endpoints da caução ([TefSaleFlow.retryAuthorizationReport]). */
private val AUTHORIZATION_KINDS = setOf(TefOperationKind.PRE_AUTHORIZATION, TefOperationKind.RELEASE)

/** Um reporte ao endpoint da operação; devolve o `outcome` como veio. */
private typealias Report = suspend (CardResultInput, Intent) -> String

/**
 * Executa a operação TEF (venda, pré-autorização, captura, liberação ou estorno) e a tabela de decisão do endpoint dela
 * ([tefDecisionFor]) com a chave certa em cada repetição, mantendo o diário ([TefJournal]) para a recuperação da
 * operação interrompida. Criado uma vez por abertura do app, no escopo da aplicação e só com a trava de instância; a
 * fonte do servidor vem em cada chamada. Um `Mutex` garante uma operação por vez no terminal, qualquer que seja o tipo,
 * e o reporte em voo roda no escopo do flow: fechar o diálogo não o cancela.
 */
@Suppress("TooManyFunctions") // as cinco operações, as três repetições, a recuperação e o ciclo de cada uma
class TefSaleFlow(
    private val terminal: TefTerminal,
    private val journal: TefJournal,
    scope: CoroutineScope,
) {
    // Uma falha inesperada chega a quem espera o resultado, sem cancelar o escopo da aplicação.
    private val flowScope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
    private val mutex = Mutex()

    /** O reporte das operações em `ESCALATED` nesta sessão, para repetir; só em memória, nunca no diário. */
    private val pending = ConcurrentHashMap<String, Pending>()

    private class Pending(
        val entry: TefJournalEntry,
        val input: CardResultInput,
    )

    suspend fun run(
        source: ReceiptRequestSource,
        folioId: String,
        receiptRequestId: String,
        sale: TefSale,
    ): TefSaleOutcome {
        val op = TefOperation(sale.saleId, TefOperationKind.SALE, sale.amount, sale.terminalId)
        return operate(entryOf(op, folioId, receiptRequestId), source::reportFor) { terminal.sell(sale) }
    }

    /** A pré-autorização da caução [authorizationId], reportada no `card-result` da caução. */
    suspend fun runPreAuthorization(
        source: CardAuthorizationSource,
        folioId: String,
        authorizationId: String,
        op: TefOperation,
    ): TefSaleOutcome {
        require(op.kind == TefOperationKind.PRE_AUTHORIZATION) { "Operação TEF de outro tipo." }
        return operate(entryOf(op, folioId, authorizationId), source::reportFor) { terminal.preAuthorize(op) }
    }

    /** A captura da caução pelo NSU da pré-autorização, reportada no `card-result` do pedido de recebimento dela. */
    suspend fun runCapture(
        source: ReceiptRequestSource,
        folioId: String,
        receiptRequestId: String,
        op: TefOperation,
        authorizationNsu: String,
    ): TefSaleOutcome {
        require(op.kind == TefOperationKind.CAPTURE) { "Operação TEF de outro tipo." }
        return operate(entryOf(op, folioId, receiptRequestId), source::reportFor) {
            terminal.capture(op, authorizationNsu)
        }
    }

    /** A liberação da caução [authorizationId] pelo NSU da pré-autorização, reportada no `release-result`. */
    suspend fun runRelease(
        source: CardAuthorizationSource,
        folioId: String,
        authorizationId: String,
        op: TefOperation,
        authorizationNsu: String,
    ): TefSaleOutcome {
        require(op.kind == TefOperationKind.RELEASE) { "Operação TEF de outro tipo." }
        return operate(entryOf(op, folioId, authorizationId), source::reportFor) {
            terminal.release(op, authorizationNsu)
        }
    }

    /**
     * O estorno da venda de NSU [saleNsu] no terminal, reportado no `card-result` do pedido de devolução
     * [refundRequestId] com o NSU **do estorno** (o da venda nunca vai no reporte).
     */
    suspend fun runRefund(
        source: RefundRequestSource,
        folioId: String,
        refundRequestId: String,
        op: TefOperation,
        saleNsu: String,
    ): TefSaleOutcome {
        require(op.kind == TefOperationKind.REFUND) { "Operação TEF de outro tipo." }
        return operate(entryOf(op, folioId, refundRequestId), source::reportFor) { terminal.refund(op, saleNsu) }
    }

    /** Repete, com `Intent` nova, o reporte de um estorno que ficou em `ESCALATED` nesta sessão. */
    suspend fun retryRefundReport(
        source: RefundRequestSource,
        operationId: String,
    ): TefSaleOutcome = retry(operationId, setOf(TefOperationKind.REFUND), TefOperationKind.REFUND, source::reportFor)

    /**
     * Repete, com `Intent` nova, o reporte de uma venda ou captura que ficou em `ESCALATED` nesta sessão. Outro tipo
     * não se repete aqui: um `404` do pedido de recebimento desfaria, pela tabela da venda, uma operação da caução.
     */
    suspend fun retryReport(
        source: ReceiptRequestSource,
        saleId: String,
    ): TefSaleOutcome = retry(saleId, RECEIPT_REQUEST_KINDS, TefOperationKind.SALE, source::reportFor)

    /** Repete, com `Intent` nova, o reporte de uma pré-autorização ou liberação em `ESCALATED` nesta sessão. */
    suspend fun retryAuthorizationReport(
        source: CardAuthorizationSource,
        operationId: String,
    ): TefSaleOutcome = retry(operationId, AUTHORIZATION_KINDS, TefOperationKind.PRE_AUTHORIZATION, source::reportFor)

    /**
     * Na abertura do app, antes do login, para qualquer operação: `SELLING` e `REPORTING` são desfeitas no terminal;
     * `RECORDED` é confirmada, nunca desfeita, sem aviso; `ESCALATED` fica para conferência até [acknowledge]. Devolve
     * as operações para o aviso.
     */
    suspend fun recover(): List<TefInterruptedSale> =
        mutex.withLock {
            journal.all().mapNotNull { entry ->
                when (entry.phase) {
                    TefPhase.SELLING, TefPhase.REPORTING -> {
                        if (attempt { terminal.undo(entry.saleId) }) {
                            write { journal.remove(entry.saleId) }
                            entry.interrupted(undone = true)
                        } else {
                            write { journal.put(entry.copy(phase = TefPhase.ESCALATED)) }
                            entry.interrupted(undone = false)
                        }
                    }

                    TefPhase.RECORDED -> {
                        if (attempt { terminal.confirm(entry.saleId) }) {
                            write { journal.remove(entry.saleId) }
                            null
                        } else {
                            write { journal.put(entry.copy(phase = TefPhase.ESCALATED)) }
                            entry.interrupted(undone = false)
                        }
                    }

                    TefPhase.ESCALATED -> {
                        entry.interrupted(undone = false)
                    }
                }
            }
        }

    /** O "Conferido" do aviso: a operação em `ESCALATED` sai do diário. */
    fun acknowledge(saleId: String) {
        pending.remove(saleId)
        journal.remove(saleId)
    }

    private suspend fun operate(
        entry: TefJournalEntry,
        reportFor: (TefJournalEntry) -> Report,
        onTerminal: suspend () -> TefSaleResult,
    ): TefSaleOutcome =
        flowScope
            .async {
                mutex.withLock { start(entry, reportFor(entry), onTerminal) }
            }.await()

    private suspend fun retry(
        operationId: String,
        kinds: Set<TefOperationKind>,
        fallback: TefOperationKind,
        reportFor: (TefJournalEntry) -> Report,
    ): TefSaleOutcome =
        flowScope
            .async {
                mutex.withLock {
                    val held = pending[operationId]
                    if (held == null || held.entry.kind !in kinds) {
                        val kind = held?.entry?.kind ?: fallback
                        return@withLock TefSaleOutcome.Held(kind.texts().nothingToRetry, false)
                    }
                    execute(held.entry, held.input, report(held.entry, held.input, reportFor(held.entry)))
                }
            }.await()

    /** Sem o diário gravado, a operação não vai ao terminal: sem ele, a recuperação não saberia dela. */
    private suspend fun start(
        entry: TefJournalEntry,
        report: Report,
        onTerminal: suspend () -> TefSaleResult,
    ): TefSaleOutcome {
        val texts = entry.kind.texts()
        if (!write { journal.put(entry) }) return TefSaleOutcome.Declined(texts.journalUnavailable)
        val result = operateOnTerminal(entry.saleId, onTerminal)
        val input = result?.let { cardResultInput(entry, it) }
        return when {
            result == null -> {
                escalate(entry, texts.terminalFailed)
            }

            input == null -> {
                val text = if (result == TefSaleResult.Cancelled) texts.cancelled else texts.failed
                finish(entry, TefSaleOutcome.Declined(text))
            }

            else -> {
                reportOperation(entry, input, report)
            }
        }
    }

    /**
     * Grava `REPORTING` e reporta. Se o diário não grava, nada sai para o servidor e a operação é desfeita já: com o
     * diário em `SELLING`, a recuperação a desfaria de qualquer jeito.
     */
    private suspend fun reportOperation(
        entry: TefJournalEntry,
        input: CardResultInput,
        report: Report,
    ): TefSaleOutcome {
        val reporting = entry.copy(phase = TefPhase.REPORTING)
        return when {
            write { journal.put(reporting) } -> {
                execute(reporting, input, report(reporting, input, report))
            }

            !input.approved -> {
                val declined = tefDecisionFor(entry.kind).of(DECLINED_OUTCOME, approved = false)
                finish(entry, TefSaleOutcome.Declined(declined.text))
            }

            attempt { terminal.undo(entry.saleId) } -> {
                finish(entry, TefSaleOutcome.Undone(entry.kind.texts().journalUndone))
            }

            else -> {
                escalate(entry, entry.kind.texts().undoFailed)
            }
        }
    }

    /** A operação no terminal; `null` se ele lançou (resultado incerto), depois de tentar desfazê-la. */
    private suspend fun operateOnTerminal(
        operationId: String,
        onTerminal: suspend () -> TefSaleResult,
    ): TefSaleResult? =
        try {
            onTerminal()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            attempt { terminal.undo(operationId) }
            null
        }

    /**
     * Reporta e repete pela tabela do endpoint da operação: a mesma `Intent` com 1 s entre as tentativas, ou uma nova
     * com 2 s; até 3.
     */
    private suspend fun report(
        entry: TefJournalEntry,
        input: CardResultInput,
        report: Report,
    ): TefDecisionResult {
        val table = tefDecisionFor(entry.kind)
        var intent = Intent()
        var attempts = 0
        while (true) {
            attempts++
            val decision =
                try {
                    table.of(report(input, intent), input.approved)
                } catch (e: CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    table.of(e, input.approved)
                }
            val retry = decision.action == TefAction.RETRY_SAME_KEY || decision.action == TefAction.RETRY_NEW_KEY
            if (!retry) return decision
            if (attempts >= MAX_REPORTS) return TefDecisionResult(TefAction.HOLD, true, entry.kind.texts().exhausted)
            if (decision.action == TefAction.RETRY_SAME_KEY) {
                delay(SAME_KEY_PAUSE)
            } else {
                delay(NEW_KEY_PAUSE)
                intent = Intent()
            }
        }
    }

    /** Confirma no terminal só com `CONFIRM` (depois de gravar `RECORDED`), desfaz só com `UNDO`. */
    private suspend fun execute(
        entry: TefJournalEntry,
        input: CardResultInput,
        decision: TefDecisionResult,
    ): TefSaleOutcome =
        when {
            decision.action == TefAction.CONFIRM && input.approved -> {
                // O servidor gravou: confirma no terminal mesmo se o diário não gravar a fase (desfazer seria pior).
                write { journal.put(entry.copy(phase = TefPhase.RECORDED)) }
                if (attempt { terminal.confirm(entry.saleId) }) {
                    finish(entry, TefSaleOutcome.Recorded(decision.text, input.brand, input.last4))
                } else {
                    escalate(entry, entry.kind.texts().confirmFailed)
                }
            }

            decision.action == TefAction.UNDO && input.approved -> {
                if (attempt { terminal.undo(entry.saleId) }) {
                    finish(entry, TefSaleOutcome.Undone(decision.text))
                } else {
                    escalate(entry, entry.kind.texts().undoFailed)
                }
            }

            decision.action == TefAction.HOLD && !decision.escalate -> {
                finish(entry, TefSaleOutcome.Declined(decision.text))
            }

            else -> {
                pending[entry.saleId] = Pending(entry, input)
                escalate(entry, decision.text, canRetry = true)
            }
        }

    private fun finish(
        entry: TefJournalEntry,
        outcome: TefSaleOutcome,
    ): TefSaleOutcome {
        pending.remove(entry.saleId)
        write { journal.remove(entry.saleId) }
        return outcome
    }

    private fun escalate(
        entry: TefJournalEntry,
        text: String,
        canRetry: Boolean = false,
    ): TefSaleOutcome {
        if (!canRetry) pending.remove(entry.saleId)
        // Sem `ESCALATED` gravado, a entrada não pode ficar em `REPORTING`: a recuperação desfaria a operação.
        if (!write { journal.put(entry.copy(phase = TefPhase.ESCALATED)) }) write { journal.remove(entry.saleId) }
        return TefSaleOutcome.Held(text, canRetry)
    }
}

/** A entrada do diário da operação [op] em `SELLING`; [targetId] é quem recebe o reporte. */
private fun entryOf(
    op: TefOperation,
    folioId: String,
    targetId: String,
) = TefJournalEntry(op.operationId, folioId, targetId, op.amount, op.terminalId, TefPhase.SELLING, op.kind)

/** O reporte da venda e da captura: o `card-result` do pedido de recebimento. */
private fun ReceiptRequestSource.reportFor(entry: TefJournalEntry): Report =
    { input, intent -> reportCardResult(entry.folioId, entry.targetId, input, intent) }

/** O reporte do estorno: o `card-result` do pedido de devolução. */
private fun RefundRequestSource.reportFor(entry: TefJournalEntry): Report =
    { input, intent -> reportCardResult(entry.folioId, entry.targetId, input, intent) }

/** O reporte da pré-autorização (`card-result` da caução) e da liberação (`release-result`). */
private fun CardAuthorizationSource.reportFor(entry: TefJournalEntry): Report =
    if (entry.kind == TefOperationKind.RELEASE) {
        { input, intent -> reportReleaseResult(entry.folioId, entry.targetId, input, intent) }
    } else {
        { input, intent -> reportAuthorizationResult(entry.folioId, entry.targetId, input, intent) }
    }

/**
 * O corpo do reporte, com o valor e o terminal da operação e o que o terminal devolveu (o NSU é o da operação, nunca o
 * da pré-autorização); `null` quando não há o que reportar (desistência ou terminal que não passou a operação).
 */
private fun cardResultInput(
    entry: TefJournalEntry,
    result: TefSaleResult,
): CardResultInput? =
    when (result) {
        is TefSaleResult.Approved -> {
            CardResultInput(
                terminalId = entry.terminalId,
                approved = true,
                amount = entry.amount,
                nsu = result.nsu,
                authorizationCode = result.authorizationCode,
                brand = result.brand,
                last4 = result.last4,
                acquirer = result.acquirer,
            )
        }

        is TefSaleResult.Declined -> {
            CardResultInput(entry.terminalId, false, entry.amount, declineCode = result.declineCode)
        }

        TefSaleResult.Cancelled, is TefSaleResult.Failed -> {
            null
        }
    }

/** Uma chamada ao terminal; `false` se ela lançou (o terminal não confirmou nem desfez). */
private suspend fun attempt(call: suspend () -> Unit): Boolean =
    try {
        call()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
    ) {
        false
    }

private fun TefJournalEntry.interrupted(undone: Boolean) = TefInterruptedSale(saleId, amount, terminalId, undone, kind)

/** Uma gravação no diário; `false` se ela lançou (disco cheio, sem permissão). */
private fun write(change: () -> Unit): Boolean =
    try {
        change()
        true
    } catch (
        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
    ) {
        false
    }
