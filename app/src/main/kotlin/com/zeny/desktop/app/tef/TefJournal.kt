package com.zeny.desktop.app.tef

import com.zeny.desktop.core.types.Money
import java.util.prefs.Preferences

/** O nó de preferências do TEF da estação; o diário e a loja do simulador são filhos dele. */
const val TEF_PREFERENCES_NODE = "com/zeny/desktop/tef"

/** A fase da venda em andamento no diário, para a recuperação na abertura seguinte do app. */
enum class TefPhase { SELLING, REPORTING, RECORDED, ESCALATED }

/** Uma venda em andamento: só ids, valor, terminal e fase; nunca NSU, autorização, bandeira, final nem recusa. */
data class TefJournalEntry(
    val saleId: String,
    val folioId: String,
    val receiptRequestId: String,
    val amount: Money,
    val terminalId: String,
    val phase: TefPhase,
) {
    // O terminal da estação é dado da tela (ADR 0017), como em `TefSale`.
    override fun toString(): String =
        "TefJournalEntry(saleId=$saleId, folioId=$folioId, receiptRequestId=$receiptRequestId, amount=$amount, " +
            "phase=$phase)"
}

/** O diário local da venda TEF em andamento. */
interface TefJournal {
    fun put(entry: TefJournalEntry)

    fun remove(saleId: String)

    fun all(): List<TefJournalEntry>
}

internal const val TEF_FIELD_SEPARATOR = '|'
private const val JOURNAL_FIELDS = 5
private const val FOLIO = 0
private const val RECEIPT_REQUEST = 1
private const val AMOUNT = 2
private const val TERMINAL = 3
private const val PHASE = 4

/** O diário em `Preferences`: uma chave por venda (o `saleId`), com os campos separados por `|`. */
class PreferencesTefJournal(
    private val node: Preferences = Preferences.userRoot().node("$TEF_PREFERENCES_NODE/journal"),
) : TefJournal {
    override fun put(entry: TefJournalEntry) {
        val fields = listOf(entry.folioId, entry.receiptRequestId, entry.amount.toApi(), entry.terminalId)
        require(fields.none { TEF_FIELD_SEPARATOR in it }) { "Campo inválido no diário TEF." }
        node.put(entry.saleId, (fields + entry.phase.name).joinToString(TEF_FIELD_SEPARATOR.toString()))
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
        val fields = value.split(TEF_FIELD_SEPARATOR).takeIf { it.size == JOURNAL_FIELDS } ?: return null
        val amount = fields[AMOUNT].toMoneyOrNull()
        val phase = TefPhase.entries.firstOrNull { it.name == fields[PHASE] }
        return if (amount == null || phase == null) {
            null
        } else {
            TefJournalEntry(saleId, fields[FOLIO], fields[RECEIPT_REQUEST], amount, fields[TERMINAL], phase)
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
