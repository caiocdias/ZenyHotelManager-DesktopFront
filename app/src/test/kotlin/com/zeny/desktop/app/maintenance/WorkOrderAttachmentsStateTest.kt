package com.zeny.desktop.app.maintenance

import com.zeny.desktop.app.guests.GuestAttachmentViewer
import com.zeny.desktop.app.guests.GuestFileTools
import com.zeny.desktop.app.guests.samplePdf
import com.zeny.desktop.app.guests.samplePng
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AttachmentContent
import com.zeny.desktop.core.facade.WorkOrderFilePurpose
import com.zeny.desktop.design.pdf.OpenFileChooser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class Chooser : OpenFileChooser {
    val requests = mutableListOf<Set<String>>()
    val answers = ArrayDeque<Path?>()

    override fun choose(extensions: Set<String>): Path? {
        requests += extensions
        return answers.removeFirstOrNull()
    }
}

/** Os anexos: foto e PDF escolhidos no disco, a finalidade pela extensão, retirar, abrir em memória. */
@OptIn(ExperimentalCoroutinesApi::class)
class WorkOrderAttachmentsStateTest {
    private val source = FakeMaintenanceSource()
    private val chooser = Chooser()
    private val folder: Path = createTempDirectory("anexos-os")

    @AfterTest
    fun tearDown() {
        @OptIn(kotlin.io.path.ExperimentalPathApi::class)
        folder.toFile().deleteRecursively()
    }

    private fun file(
        name: String,
        bytes: ByteArray = byteArrayOf(1, 2, 3),
    ): Path = folder.resolve(name).also { it.writeBytes(bytes) }

    private fun TestScope.detail(
        permissions: Set<String> = MT_MANAGER,
        withFiles: Boolean = true,
    ): WorkOrderDetailState {
        source.orders[WO_A] = versionOf()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val tools = GuestFileTools(chooser, { null }, dispatcher, dispatcher).takeIf { withFiles }
        return WorkOrderDetailState(
            source,
            backgroundScope,
            permissions,
            WO_A,
            WorkOrderLabels(),
            AuthorNames(source, permissions, null),
            { it.run(null) },
            tools,
        ) {}.also { runCurrent() }
    }

    @Test
    fun photoAndPdfAreSentWithThePurposeOfTheExtension() =
        runTest {
            val state = detail()
            val attachments = checkNotNull(state.attachments)
            chooser.answers.addLast(file("foto.PNG", samplePng()))
            attachments.upload()
            runCurrent()
            chooser.answers.addLast(file("laudo.pdf", samplePdf()))
            attachments.upload()
            runCurrent()

            assertEquals(
                listOf(WorkOrderFilePurpose.PHOTO, WorkOrderFilePurpose.DOCUMENT),
                source.uploads.map { it.purpose },
            )
            assertEquals("png", source.uploads.first().extension)
            assertEquals(setOf("jpg", "jpeg", "png", "pdf"), chooser.requests.first())
            assertEquals(2, attachments.items.size)
            assertEquals(
                2,
                state.version
                    ?.order
                    ?.attachments
                    ?.size,
            )
            assertNotEquals(source.uploadIntents[0], source.uploadIntents[1])
        }

    @Test
    fun badFilesAreRefusedBeforeTheNetwork() =
        runTest {
            val attachments = checkNotNull(detail().attachments)
            chooser.answers.addLast(file("nota.txt"))
            attachments.upload()
            runCurrent()
            assertEquals(MaintenanceText.ATTACH_EXTENSION, attachments.error)
            chooser.answers.addLast(file("vazio.png", ByteArray(0)))
            attachments.upload()
            runCurrent()
            assertEquals(MaintenanceText.ATTACH_EMPTY, attachments.error)
            chooser.answers.addLast(null)
            attachments.upload()
            runCurrent()
            assertTrue(source.uploads.isEmpty())
        }

    @Test
    fun failedUploadKeepsTheIntentForRetry() =
        runTest {
            val state = detail()
            val attachments = checkNotNull(state.attachments)
            source.fail("upload", ApiError.Network(java.io.IOException("x")))
            chooser.answers.addLast(file("foto.png", samplePng()))
            attachments.upload()
            runCurrent()
            assertTrue(attachments.canRetry)
            assertNotNull(state.notice)

            attachments.retry()
            runCurrent()

            assertFalse(attachments.canRetry)
            assertEquals(2, source.uploads.size)
            assertEquals(source.uploadIntents[0], source.uploadIntents[1])
            assertEquals(1, attachments.items.size)
        }

    @Test
    fun removeNeedsConfirmationAndThenDetaches() =
        runTest {
            val state = detail()
            val attachments = checkNotNull(state.attachments)
            chooser.answers.addLast(file("foto.png", samplePng()))
            attachments.upload()
            runCurrent()
            val id = attachments.items.single().id

            attachments.remove(id)
            assertTrue(source.detached.isEmpty())
            assertNotNull(attachments.pendingRemoval)
            attachments.cancelRemoval()
            attachments.remove(id)
            attachments.confirmRemoval()
            runCurrent()

            assertEquals(listOf(id), source.detached)
            assertTrue(attachments.items.isEmpty())
            assertNull(attachments.pendingRemoval)
        }

    @Test
    fun alreadyAttachedFileShowsTheCatalogMessage() =
        runTest {
            val state = detail()
            source.fail("link", ApiError.Problem(409, "FILE_ALREADY_ATTACHED", null, emptyList()))
            state.send({ source.link(it, MT_FILE) })
            runCurrent()

            assertEquals("Este arquivo já está vinculado a outro registro.", state.notice)
        }

    @Test
    fun openDownloadsInMemoryAndCloseDropsIt() =
        runTest {
            val state = detail()
            val attachments = checkNotNull(state.attachments)
            chooser.answers.addLast(file("foto.png", samplePng()))
            attachments.upload()
            runCurrent()
            source.downloadContent = AttachmentContent(samplePng(), "image/png")

            attachments.openAttachment(attachments.items.single().id)
            runCurrent()

            val viewer = assertIs<GuestAttachmentViewer.Picture>(attachments.viewer)
            assertNotNull(viewer.image)
            attachments.closeViewer()
            assertNull(attachments.viewer)
        }

    @Test
    fun onlyManagersWithFileToolsCanAttach() =
        runTest {
            assertFalse(checkNotNull(detail(MT_RECEPTION).attachments).canAttach)
            val noTools = checkNotNull(detail(withFiles = false).attachments)
            assertFalse(noTools.canAttach)
            assertTrue(checkNotNull(detail().attachments).canAttach)
        }

    @Test
    fun finalOrdersTakeNeitherAttachmentsNorNotes() =
        runTest {
            source.orders[WO_A] = versionOf(workOrder(status = "DONE"))
            val dispatcher = StandardTestDispatcher(testScheduler)
            val state =
                WorkOrderDetailState(
                    source,
                    backgroundScope,
                    MT_MANAGER,
                    WO_A,
                    WorkOrderLabels(),
                    AuthorNames(source, MT_MANAGER, null),
                    { it.run(null) },
                    GuestFileTools(chooser, { null }, dispatcher, dispatcher),
                ) {}.also { runCurrent() }

            assertFalse(state.attachments.canAttach)
            assertFalse(state.attachments.canRemove)
            assertFalse(state.canNote)
        }
}
