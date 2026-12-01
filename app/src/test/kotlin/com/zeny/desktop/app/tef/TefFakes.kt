package com.zeny.desktop.app.tef

import com.zeny.desktop.core.facade.CardMethod
import com.zeny.desktop.core.types.Money
import java.util.prefs.Preferences

const val FOLIO_ID = "60000000-0000-0000-0000-000000000001"
const val RECEIPT_REQUEST_ID = "50000000-0000-0000-0000-0000000000a1"
const val TERMINAL_ID = "CAIXA_01"

fun tefSale(
    saleId: String = "40000000-0000-0000-0000-000000000001",
    amount: String = "150.00",
) = TefSale(saleId, Money.parse(amount), CardMethod.CREDIT, TERMINAL_ID)

/** O diário em memória dos testes. */
class MemoryTefJournal : TefJournal {
    private val entries = linkedMapOf<String, TefJournalEntry>()

    override fun put(entry: TefJournalEntry) {
        entries[entry.saleId] = entry
    }

    override fun remove(saleId: String) {
        entries.remove(saleId)
    }

    override fun all(): List<TefJournalEntry> = entries.values.toList()
}

/** A loja do simulador em memória dos testes. */
class MemoryTefSimulatorStore : TefSimulatorStore {
    private val sales = linkedMapOf<String, TefSimulatorSale>()

    override fun put(sale: TefSimulatorSale) {
        sales[sale.saleId] = sale
    }

    override fun remove(saleId: String) {
        sales.remove(saleId)
    }

    override fun all(): List<TefSimulatorSale> = sales.values.toList()
}

/**
 * O terminal que registra cada chamada (`sell:<id>`, `confirm:<id>`, `undo:<id>`) e a fase do diário naquele momento,
 * e repassa ao [delegate]; as falhas são programáveis.
 */
class RecordingTerminal(
    private val delegate: TefTerminal,
    private val journal: TefJournal? = null,
) : TefTerminal {
    val calls = mutableListOf<String>()
    val phaseAt = mutableMapOf<String, TefPhase?>()
    var sellOverride: (suspend (TefSale) -> TefSaleResult)? = null
    var failConfirm = false
    var failUndo = false

    val confirms get() = calls.filter { it.startsWith("confirm:") }
    val undos get() = calls.filter { it.startsWith("undo:") }

    private fun record(call: String) {
        calls += call
        phaseAt[call] = journal?.all()?.firstOrNull { it.saleId == call.substringAfter(':') }?.phase
    }

    override suspend fun sell(sale: TefSale): TefSaleResult {
        record("sell:${sale.saleId}")
        return sellOverride?.invoke(sale) ?: delegate.sell(sale)
    }

    override suspend fun confirm(saleId: String) {
        record("confirm:$saleId")
        if (failConfirm) error("terminal fora do ar")
        delegate.confirm(saleId)
    }

    override suspend fun undo(saleId: String) {
        record("undo:$saleId")
        if (failUndo) error("terminal fora do ar")
        delegate.undo(saleId)
    }
}

/** Todas as chaves e valores do nó e dos filhos, para procurar vazamentos. */
fun Preferences.dump(): String =
    keys().joinToString(" ") { "$it=${get(it, "")}" } + " " + childrenNames().joinToString(" ") { node(it).dump() }
