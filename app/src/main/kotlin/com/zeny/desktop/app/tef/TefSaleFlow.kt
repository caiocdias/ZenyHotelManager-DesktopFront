package com.zeny.desktop.app.tef

import com.zeny.desktop.app.folio.ReceiptRequestSource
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

/** O fim da venda TEF para a tela; bandeira e final só para mostrar ao operador, fora do `toString()` (ADR 0017). */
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

    /** A venda ficou para conferência; [canRetry] diz se "Repetir o reporte" ([TefSaleFlow.retryReport]) serve. */
    data class Held(
        val text: String,
        val canRetry: Boolean,
    ) : TefSaleOutcome
}

/** Uma venda interrompida achada na abertura do app, sem dados do cartão; [undone] diz se foi desfeita no terminal. */
data class TefInterruptedSale(
    val saleId: String,
    val amount: Money,
    val terminalId: String,
    val undone: Boolean,
) {
    override fun toString(): String = "TefInterruptedSale(saleId=$saleId, amount=$amount, undone=$undone)"
}

private const val MAX_REPORTS = 3
private val SAME_KEY_PAUSE = 1.seconds
private val NEW_KEY_PAUSE = 2.seconds

private const val CANCELLED_TEXT = "Venda cancelada antes da escolha no terminal. Nada foi cobrado."
private const val FAILED_TEXT = "O terminal não passou a venda. Nada foi cobrado."
private const val SELL_FAILED_TEXT =
    "O terminal não respondeu à venda e o app tentou desfazê-la. Peça ao gerente que confira o terminal e a conta."
private const val CONFIRM_FAILED_TEXT =
    "A venda foi registrada na conta, mas o terminal não a confirmou. Peça ao gerente que confira o terminal."
private const val UNDO_FAILED_TEXT =
    "O terminal não desfez a venda. Peça ao gerente que confira o terminal e a conta."
private const val EXHAUSTED_TEXT =
    "Não foi possível registrar a venda depois de três tentativas. Ela não foi confirmada nem desfeita: " +
        "repita o reporte ou peça ao gerente que confira a conta."
private const val JOURNAL_UNAVAILABLE_TEXT =
    "Não foi possível gravar a venda neste computador. Nada foi cobrado: peça ao suporte que confira o disco."
private const val JOURNAL_UNDONE_TEXT =
    "Não foi possível gravar a venda neste computador: ela foi desfeita no terminal. Nada foi cobrado."
private const val NOTHING_TO_RETRY_TEXT =
    "Não há reporte a repetir para esta venda. Peça ao gerente que confira a conta."

/**
 * Executa a venda TEF e a tabela de decisão ([TefDecision]) com a chave certa em cada repetição, mantendo o diário
 * ([TefJournal]) para a recuperação da venda interrompida. Criado uma vez por abertura do app, no escopo da aplicação
 * e só com a trava de instância; a fonte do servidor vem em cada chamada. Um `Mutex` garante uma venda por vez no
 * terminal, e o reporte em voo roda no escopo do flow: fechar o diálogo não o cancela.
 */
class TefSaleFlow(
    private val terminal: TefTerminal,
    private val journal: TefJournal,
    scope: CoroutineScope,
) {
    // Uma falha inesperada chega a quem espera o resultado, sem cancelar o escopo da aplicação.
    private val flowScope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
    private val mutex = Mutex()

    /** O reporte das vendas em `ESCALATED` nesta sessão, para repetir; só em memória, nunca no diário. */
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
    ): TefSaleOutcome =
        flowScope
            .async {
                mutex.withLock {
                    val entry =
                        TefJournalEntry(
                            sale.saleId,
                            folioId,
                            receiptRequestId,
                            sale.amount,
                            sale.terminalId,
                            TefPhase.SELLING,
                        )
                    sell(source, entry, sale)
                }
            }.await()

    /** Repete, com `Intent` nova, o reporte de uma venda que ficou em `ESCALATED` nesta sessão. */
    suspend fun retryReport(
        source: ReceiptRequestSource,
        saleId: String,
    ): TefSaleOutcome =
        flowScope
            .async {
                mutex.withLock {
                    val held = pending[saleId] ?: return@withLock TefSaleOutcome.Held(NOTHING_TO_RETRY_TEXT, false)
                    execute(held.entry, held.input, report(source, held.entry, held.input))
                }
            }.await()

    /**
     * Na abertura do app, antes do login: `SELLING` e `REPORTING` são desfeitas no terminal; `RECORDED` é confirmada,
     * nunca desfeita, sem aviso; `ESCALATED` fica para conferência até [acknowledge]. Devolve as vendas para o aviso.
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

    /** O "Conferido" do aviso: a venda em `ESCALATED` sai do diário. */
    fun acknowledge(saleId: String) {
        pending.remove(saleId)
        journal.remove(saleId)
    }

    /** Sem o diário gravado, a venda não vai ao terminal: sem ele, a recuperação não saberia dela. */
    private suspend fun sell(
        source: ReceiptRequestSource,
        entry: TefJournalEntry,
        sale: TefSale,
    ): TefSaleOutcome {
        if (!write { journal.put(entry) }) return TefSaleOutcome.Declined(JOURNAL_UNAVAILABLE_TEXT)
        val result = sellOnTerminal(sale)
        val input = result?.let { cardResultInput(sale, it) }
        return when {
            result == null -> {
                escalate(entry, SELL_FAILED_TEXT)
            }

            input == null -> {
                val text = if (result == TefSaleResult.Cancelled) CANCELLED_TEXT else FAILED_TEXT
                finish(entry, TefSaleOutcome.Declined(text))
            }

            else -> {
                reportSale(source, entry, input)
            }
        }
    }

    /**
     * Grava `REPORTING` e reporta. Se o diário não grava, nada sai para o servidor e a venda é desfeita já: com o
     * diário em `SELLING`, a recuperação a desfaria de qualquer jeito.
     */
    private suspend fun reportSale(
        source: ReceiptRequestSource,
        entry: TefJournalEntry,
        input: CardResultInput,
    ): TefSaleOutcome {
        val reporting = entry.copy(phase = TefPhase.REPORTING)
        return when {
            write { journal.put(reporting) } -> {
                execute(reporting, input, report(source, reporting, input))
            }

            !input.approved -> {
                finish(entry, TefSaleOutcome.Declined(DECLINED_TEXT))
            }

            attempt { terminal.undo(entry.saleId) } -> {
                finish(entry, TefSaleOutcome.Undone(JOURNAL_UNDONE_TEXT))
            }

            else -> {
                escalate(entry, UNDO_FAILED_TEXT)
            }
        }
    }

    /** A venda no terminal; `null` se ele lançou (resultado incerto), depois de tentar desfazê-la. */
    private suspend fun sellOnTerminal(sale: TefSale): TefSaleResult? =
        try {
            terminal.sell(sale)
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            attempt { terminal.undo(sale.saleId) }
            null
        }

    /** Reporta e repete pela tabela: a mesma `Intent` com 1 s entre as tentativas, ou uma nova com 2 s; até 3. */
    private suspend fun report(
        source: ReceiptRequestSource,
        entry: TefJournalEntry,
        input: CardResultInput,
    ): TefDecisionResult {
        var intent = Intent()
        var attempts = 0
        while (true) {
            attempts++
            val decision =
                try {
                    TefDecision.of(
                        source.reportCardResult(entry.folioId, entry.receiptRequestId, input, intent),
                        input.approved,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    TefDecision.of(e, input.approved)
                }
            val retry = decision.action == TefAction.RETRY_SAME_KEY || decision.action == TefAction.RETRY_NEW_KEY
            if (!retry) return decision
            if (attempts >= MAX_REPORTS) return TefDecisionResult(TefAction.HOLD, true, EXHAUSTED_TEXT)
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
                    escalate(entry, CONFIRM_FAILED_TEXT)
                }
            }

            decision.action == TefAction.UNDO && input.approved -> {
                if (attempt { terminal.undo(entry.saleId) }) {
                    finish(entry, TefSaleOutcome.Undone(decision.text))
                } else {
                    escalate(entry, UNDO_FAILED_TEXT)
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
        // Sem `ESCALATED` gravado, a entrada não pode ficar em `REPORTING`: a recuperação desfaria a venda.
        if (!write { journal.put(entry.copy(phase = TefPhase.ESCALATED)) }) write { journal.remove(entry.saleId) }
        return TefSaleOutcome.Held(text, canRetry)
    }
}

/** O corpo do reporte; `null` quando não há o que reportar (desistência ou terminal que não passou a venda). */
private fun cardResultInput(
    sale: TefSale,
    result: TefSaleResult,
): CardResultInput? =
    when (result) {
        is TefSaleResult.Approved -> {
            CardResultInput(
                terminalId = sale.terminalId,
                approved = true,
                amount = sale.amount,
                nsu = result.nsu,
                authorizationCode = result.authorizationCode,
                brand = result.brand,
                last4 = result.last4,
                acquirer = result.acquirer,
            )
        }

        is TefSaleResult.Declined -> {
            CardResultInput(sale.terminalId, false, sale.amount, declineCode = result.declineCode)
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

private fun TefJournalEntry.interrupted(undone: Boolean) = TefInterruptedSale(saleId, amount, terminalId, undone)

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
