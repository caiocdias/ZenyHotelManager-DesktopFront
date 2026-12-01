package com.zeny.desktop.app.tef

import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ataques do testador à abertura do TEF: só a propriedade `true` o liga, e a segunda instância não mexe no diário. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class TefDeskAttackTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-tef-desk")

    @AfterTest
    fun cleanUp() {
        base.removeNode()
        dir.deleteRecursively()
    }

    private fun entry(phase: TefPhase) =
        TefJournalEntry("venda-1", FOLIO_ID, RECEIPT_REQUEST_ID, Money.parse("80.00"), TERMINAL_ID, phase)

    @Test
    fun onlyThePropertyExactlyTrueOpensTheTef() =
        runTest {
            listOf(null, "", "1", "TRUE", "yes", " true").forEach { value ->
                assertNull(openTefDesk(backgroundScope, { value }, dir, base), "propriedade \"$value\" ligou o TEF")
            }
            openTefDesk(backgroundScope, { if (it == TEF_SIMULATOR_PROPERTY) "true" else null }, dir, base).use {
                assertNotNull(it)
            }
        }

    @Test
    fun aSecondInstanceWithoutTheLockNeitherRecoversNorOffersTheTef() =
        runTest {
            val journal = PreferencesTefJournal(base.node("journal"))
            journal.put(entry(TefPhase.REPORTING))
            val first = checkNotNull(TefInstanceLock.acquire(dir))
            try {
                val second = assertNotNull(openTefDesk(backgroundScope, { "true" }, dir, base))
                second.station.terminalId = "CAIXA_02"

                second.recoverOnce()
                runCurrent()

                assertFalse(second.station.available)
                assertTrue(second.notices.isEmpty())
                assertEquals(listOf(TefPhase.REPORTING), journal.all().map { it.phase }, "a outra instância desfez")
                second.close()
            } finally {
                first.close()
            }
        }

    @Test
    fun theInstanceWithTheLockRecoversOnceOnly() =
        runTest {
            val journal = PreferencesTefJournal(base.node("journal"))
            journal.put(entry(TefPhase.ESCALATED))
            val desk = assertNotNull(openTefDesk(backgroundScope, { "true" }, dir, base))
            desk.use {
                it.recoverOnce()
                runCurrent()
                assertEquals(1, it.notices.size)
                it.dismiss(it.notices.single())
                it.recoverOnce()
                runCurrent()

                assertTrue(it.notices.isEmpty(), "a recuperação rodou de novo na mesma abertura")
                assertTrue(journal.all().isEmpty())
            }
        }
}
