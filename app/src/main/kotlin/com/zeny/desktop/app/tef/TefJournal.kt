package com.zeny.desktop.app.tef

import com.zeny.desktop.core.types.Money
import java.util.prefs.Preferences

/** O nó de preferências do TEF da estação; o diário e a loja do simulador são filhos dele. */
const val TEF_PREFERENCES_NODE = "com/zeny/desktop/tef"

/** A fase da operação em andamento no diário, para a recuperação na abertura seguinte do app. */
enum class TefPhase { SELLING, REPORTING, RECORDED, ESCALATED }

/**
 * Uma operação em andamento: só ids, valor, terminal, fase e tipo; nunca NSU (nem o da pré-autorização), autorização,
 * bandeira, final nem recusa. [saleId] é o id da operação no terminal; [targetId] é o pedido de recebimento (venda e
 * captura), a caução (pré-autorização e liberação) ou o pedido de devolução (estorno) que recebe o reporte.
 */
data class TefJournalEntry(
    val saleId: String,
    val folioId: String,
    val targetId: String,
    val amount: Money,
    val terminalId: String,
    val phase: TefPhase,
    val kind: TefOperationKind = TefOperationKind.SALE,
) {
    // O terminal da estação é dado da tela (ADR 0017), como em `TefSale`.
    override fun toString(): String =
        "TefJournalEntry(saleId=$saleId, kind=$kind, folioId=$folioId, targetId=$targetId, amount=$amount, " +
            "phase=$phase)"
}

/** O diário local da operação TEF em andamento. */
interface TefJournal {
    fun put(entry: TefJournalEntry)

    fun remove(saleId: String)

    fun all(): List<TefJournalEntry>
}

internal const val TEF_FIELD_SEPARATOR = '|'
private const val E03_JOURNAL_FIELDS = 5
private const val JOURNAL_FIELDS = 6
private const val FOLIO = 0
private const val TARGET = 1
private const val AMOUNT = 2
private const val TERMINAL = 3
private const val PHASE = 4
private const val KIND = 5

/**
 * O diário em `Preferences`: uma chave por operação (o `saleId`), com os campos separados por `|` e o tipo por último.
 * O registro de 5 campos da E03, sem o tipo, é lido como venda.
 */
class PreferencesTefJournal(
    private val node: Preferences = Preferences.userRoot().node("$TEF_PREFERENCES_NODE/journal"),
) : TefJournal {
    override fun put(entry: TefJournalEntry) {
        val fields = listOf(entry.folioId, entry.targetId, entry.amount.toApi(), entry.terminalId)
        require(fields.none { TEF_FIELD_SEPARATOR in it }) { "Campo inválido no diário TEF." }
        val value = fields + entry.phase.name + entry.kind.name
        node.put(entry.saleId, value.joinToString(TEF_FIELD_SEPARATOR.toString()))
        node.flush()
    }

    override fun remove(saleId: String) {
        node.remove(saleId)
        node.flush()
    }

    /** As entradas legíveis; uma entrada que não se lê fica de fora (não há o que fazer com ela no terminal). */
    override fun all(): List<TefJournalEntry> =
        node.keys().mapNotNull { key ->
            node.get(key, null)?.let { parse(key, it) }
        }

    private fun parse(
        saleId: String,
        value: String,
    ): TefJournalEntry? {
        val fields =
            value.split(TEF_FIELD_SEPARATOR).takeIf { it.size == E03_JOURNAL_FIELDS || it.size == JOURNAL_FIELDS }
                ?: return null
        val amount = fields[AMOUNT].toMoneyOrNull()
        val phase = TefPhase.entries.firstOrNull { it.name == fields[PHASE] }
        val kind =
            fields.getOrNull(KIND).let { name ->
                if (name == null) TefOperationKind.SALE else TefOperationKind.entries.firstOrNull { it.name == name }
            }
        return if (amount == null || phase == null || kind == null) {
            null
        } else {
            TefJournalEntry(saleId, fields[FOLIO], fields[TARGET], amount, fields[TERMINAL], phase, kind)
        }
    }
}

internal fun String.toMoneyOrNull(): Money? =
    try {
        Money.parse(this)
    } catch (
        @Suppress("SwallowedException") e: IllegalArgumentException,
    ) {
        null
    }
