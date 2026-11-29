package com.zeny.desktop.design.export

import com.zeny.desktop.design.pdf.SaveLocationChooser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

@Suppress("InjectDispatcher") // o "Salvar como…" do teste roda no Unconfined e a escrita no pool de E/S real
class FileExportTest {
    private val folder: Path = Files.createTempDirectory("file-export-test")

    private fun export(chooser: SaveLocationChooser) = FileExport(chooser, Dispatchers.Unconfined, Dispatchers.IO)

    private fun names() = Files.list(folder).use { stream -> stream.map { it.fileName.toString() }.toList() }

    @Test
    fun savedFileHasTheServerBytes() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 65, 59, 66, 10)
        val allBytes = ByteArray(256) { it.toByte() }
        for ((name, data) in listOf("a.csv" to bom, "b.xlsx" to allBytes)) {
            val target = folder.resolve(name)
            var suggested: String? = null
            val result =
                runBlocking {
                    export {
                        suggested = it
                        target
                    }.save(data, name)
                }
            assertEquals(ExportSaveResult.Saved(folder.toString()), result)
            assertEquals(name, suggested)
            assertContentEquals(data, Files.readAllBytes(target))
        }
    }

    @Test
    fun cancelWritesNothing() {
        val result = runBlocking { export { null }.save(byteArrayOf(1), "a.csv") }
        assertEquals(ExportSaveResult.Cancelled, result)
        assertEquals(emptyList(), names())
    }

    @Test
    fun noOtherFileInTheFolder() {
        runBlocking { export { folder.resolve("x.csv") }.save(byteArrayOf(1, 2, 3), "x.csv") }
        assertEquals(listOf("x.csv"), names())
    }

    @Test
    fun writeFailureIsFailedWithoutDetails() {
        val missing = folder.resolve("nao-existe").resolve("x.csv")
        val result = runBlocking { export { missing }.save(byteArrayOf(1), "x.csv") }
        val failed = assertIs<ExportSaveResult.Failed>(result)
        assertEquals("Não foi possível salvar o arquivo.", failed.message)
        assertNull(Files.list(folder).use { it.findAny().orElse(null) })
    }
}
