package com.zeny.desktop.app.checklists

import com.zeny.desktop.app.guests.samplePng
import com.zeny.desktop.core.facade.PhotoUpload
import com.zeny.desktop.design.pdf.OpenFileChooser
import kotlinx.coroutines.test.runTest
import java.nio.file.Path
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** A foto ligada à casca: a escolha pelo seletor com a leitura segura, e o envio e o download pela porta da área. */
class ChecklistsSourceTest {
    private val folder: Path = createTempDirectory("checklist-porta")

    @AfterTest
    @OptIn(ExperimentalPathApi::class)
    fun tearDown() {
        folder.deleteRecursively()
    }

    @Test
    fun photoPortPicksSendsAndDownloadsThroughTheArea() =
        runTest {
            val png = samplePng()
            val path = folder.resolve("foto.png").also { it.writeBytes(png) }
            val source = FakeChecklistsSource()
            val chooser = OpenFileChooser { path }
            val port = photoPortOf(source, chooser, EmptyCoroutineContext, EmptyCoroutineContext)

            val picked = assertIs<PhotoPick.Picked>(port.pick())
            val fileId = port.upload(PhotoUpload(png, "png"), "client-1")

            assertContentEquals(png, picked.photo.bytes)
            assertEquals(listOf("client-1"), source.uploads)
            assertContentEquals(png, port.download(fileId))
            assertEquals(listOf(fileId), source.downloads)
        }
}
