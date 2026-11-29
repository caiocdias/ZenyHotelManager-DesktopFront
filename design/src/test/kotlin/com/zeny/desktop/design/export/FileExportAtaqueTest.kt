package com.zeny.desktop.design.export

import com.zeny.desktop.design.pdf.SaveLocationChooser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Ataques do testador ao `FileExport` (M6 E13): dois "Salvar como…" ao mesmo tempo, falhas e sobrescrita. */
@Suppress("InjectDispatcher") // o diálogo e a escrita rodam no pool de E/S real, para haver concorrência de fato
class FileExportAtaqueTest {
    private val folder: Path = Files.createTempDirectory("file-export-ataque")

    private fun names() = Files.list(folder).use { s -> s.map { it.fileName.toString() }.sorted().toList() }

    @Test
    fun twoSimultaneousSavesDoNotMix() {
        val firstOpen = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val dialogsOpen = AtomicInteger()
        val maxOpen = AtomicInteger()

        fun chooser(
            name: String,
            hold: Boolean,
        ) = SaveLocationChooser {
            maxOpen.accumulateAndGet(dialogsOpen.incrementAndGet(), ::maxOf)
            if (hold) {
                firstOpen.countDown()
                releaseFirst.await(10, TimeUnit.SECONDS)
            }
            dialogsOpen.decrementAndGet()
            folder.resolve(name)
        }
        val a = ByteArray(4096) { 1 }
        val b = ByteArray(8192) { 2 }
        val (ra, rb) =
            runBlocking(Dispatchers.IO) {
                withTimeout(20_000) {
                    val first =
                        async {
                            FileExport(
                                chooser("a.csv", hold = true),
                                Dispatchers.IO,
                                Dispatchers.IO,
                            ).save(a, "a.csv")
                        }
                    firstOpen.await(10, TimeUnit.SECONDS)
                    val second =
                        async {
                            FileExport(
                                chooser("b.xlsx", hold = false),
                                Dispatchers.IO,
                                Dispatchers.IO,
                            ).save(b, "b.xlsx")
                        }
                    delay(200)
                    releaseFirst.countDown()
                    first.await() to second.await()
                }
            }

        assertEquals(1, maxOpen.get(), "dois diálogos abertos ao mesmo tempo")
        assertIs<ExportSaveResult.Saved>(ra)
        assertIs<ExportSaveResult.Saved>(rb)
        assertEquals(listOf("a.csv", "b.xlsx"), names())
        assertContentEquals(a, Files.readAllBytes(folder.resolve("a.csv")))
        assertContentEquals(b, Files.readAllBytes(folder.resolve("b.xlsx")))
    }

    @Test
    fun chooserFailureIsFailedWithoutDetailsAndWritesNothing() {
        val result =
            runBlocking {
                FileExport(
                    { throw IllegalStateException("/home/maria/segredo.csv") },
                    Dispatchers.Unconfined,
                    Dispatchers.Unconfined,
                ).save(byteArrayOf(1), "a.csv")
            }
        val failed = assertIs<ExportSaveResult.Failed>(result)
        assertFalse("segredo" in failed.message || "maria" in failed.message)
        assertFalse("segredo" in failed.toString())
        assertTrue(names().isEmpty())
    }

    @Test
    fun overwritingAnExistingFileLeavesExactlyTheNewBytes() {
        val target = folder.resolve("x.csv")
        Files.write(target, ByteArray(1000) { 9 })
        val data = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 65)
        val result =
            runBlocking { FileExport({ target }, Dispatchers.Unconfined, Dispatchers.Unconfined).save(data, "x.csv") }

        assertEquals(ExportSaveResult.Saved(folder.toString()), result)
        assertContentEquals(data, Files.readAllBytes(target))
        assertEquals(listOf("x.csv"), names())
    }

    @Test
    fun aFailedSaveDoesNotBlockTheNextOne() {
        val missing = folder.resolve("nao-existe").resolve("x.csv")
        val export = FileExport({ missing }, Dispatchers.Unconfined, Dispatchers.Unconfined)
        assertIs<ExportSaveResult.Failed>(runBlocking { export.save(byteArrayOf(1), "x.csv") })
        val ok =
            runBlocking {
                withTimeout(5_000) {
                    FileExport({
                        folder.resolve("y.csv")
                    }, Dispatchers.Unconfined, Dispatchers.Unconfined).save(byteArrayOf(2), "y.csv")
                }
            }

        assertIs<ExportSaveResult.Saved>(ok)
        assertEquals(listOf("y.csv"), names())
    }
}
