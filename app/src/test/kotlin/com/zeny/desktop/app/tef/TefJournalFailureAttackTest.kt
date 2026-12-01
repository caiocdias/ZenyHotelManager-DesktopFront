package com.zeny.desktop.app.tef

import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.util.prefs.BackingStoreException
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** Ataque do testador: o diário falha ao gravar a fase `RECORDED` depois de o servidor gravar a venda. */
@OptIn(ExperimentalCoroutinesApi::class)
class TefJournalFailureAttackTest {
    private val journal = MemoryTefJournal()
    private val store = MemoryTefSimulatorStore()

    /** O diário que falha (como um `flush` de `Preferences` com o disco cheio) só ao gravar a fase `RECORDED`. */
    private val failingOnRecorded =
        object : TefJournal by journal {
            override fun put(entry: TefJournalEntry) {
                if (entry.phase == TefPhase.RECORDED) throw IllegalStateException(BackingStoreException("disco cheio"))
                journal.put(entry)
            }
        }

    @Test
    fun aJournalFailureAfterRecordedNeverLeadsToAnUndoOnTheNextOpening() =
        runTest {
            val simulator = TefSimulator(store, Random(3))
            val flow = TefSaleFlow(RecordingTerminal(simulator, journal), failingOnRecorded, backgroundScope)
            val source = FakeReceiptRequestSource().apply { reportCardResult = { "RECORDED" } }
            val outcome = async { runCatching { flow.run(source, FOLIO_ID, RECEIPT_REQUEST_ID, tefSale()) } }
            runCurrent()
            simulator.choose(true)
            outcome.await()

            val reopened = RecordingTerminal(TefSimulator(store), journal)
            TefSaleFlow(reopened, journal, backgroundScope).recover()

            assertTrue(
                reopened.undos.isEmpty(),
                "o servidor respondeu RECORDED; desfazer deixa pagamento sem cobrança: ${reopened.calls}",
            )
        }
}
