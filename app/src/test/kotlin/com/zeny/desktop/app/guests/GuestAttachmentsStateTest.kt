package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AttachmentContent
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.pdf.OpenFileChooser
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.awt.HeadlessException
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val ATTACH_READ = "guests.attachments.read"
private const val ATTACH_MANAGE = "guests.attachments.manage"
private const val PHOTO = "guests.id-document-photo"
private const val MINOR = "guests.minor-authorization-photo"
private const val PDF = "guests.document-pdf"
private const val TEN_MEGABYTES = 10L * 1024 * 1024
private val ALL = setOf(READ, MANAGE, ATTACH_READ, ATTACH_MANAGE)

/** O seletor falso: devolve os caminhos preparados, na ordem, e guarda as extensões pedidas. */
private class FakeOpenChooser : OpenFileChooser {
    val requests = mutableListOf<Set<String>>()
    val answers = ArrayDeque<Path?>()

    /** A falha do próximo pedido (uma vez), no lugar da resposta. */
    var failure: Exception? = null

    override fun choose(extensions: Set<String>): Path? {
        requests += extensions
        failure?.let {
            failure = null
            throw it
        }
        return answers.removeFirstOrNull()
    }
}

/** Guarda o que lhe é despachado até [release]: o teste vê o que foi para o despachante de E/S. */
private class HeldDispatcher : CoroutineDispatcher() {
    val held = ArrayDeque<Runnable>()

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        held += block
    }

    fun release() {
        while (held.isNotEmpty()) held.removeFirst().run()
    }
}

/** A aba Anexos: a lista, o envio de um arquivo do disco, a retirada com confirmação e a trava única do perfil. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass") // um teste por critério do envio, da retirada e da trava
class GuestAttachmentsStateTest {
    private val folder: Path = createTempDirectory("anexos")
    private val chooser = FakeOpenChooser()
    private val active = GuestVersion(guest(), "\"1\"")
    private val guestId = active.guest.id.toString()

    @AfterTest
    fun tearDown() {
        @OptIn(kotlin.io.path.ExperimentalPathApi::class)
        folder.deleteRecursively()
    }

    private fun posix(): Boolean = "posix" in FileSystems.getDefault().supportedFileAttributeViews()

    private fun file(
        name: String,
        bytes: ByteArray = byteArrayOf(1, 2, 3),
    ): Path = folder.resolve(name).also { it.writeBytes(bytes) }

    private fun TestScope.tools(io: CoroutineDispatcher = StandardTestDispatcher(testScheduler)) =
        GuestFileTools(chooser, { null }, io, StandardTestDispatcher(testScheduler))

    private fun TestScope.profile(
        source: FakeGuestSource,
        version: GuestVersion = active,
        permissions: Set<String> = ALL,
        files: GuestFileTools? = tools(),
    ): GuestProfileState {
        source.profiles[version.guest.id.toString()] = version
        return GuestProfileState(source, version.guest.id.toString(), permissions, backgroundScope, files).also {
            runCurrent()
            it.selectTab(GuestTab.ATTACHMENTS)
            runCurrent()
        }
    }

    /** Escolhe a finalidade, aperta "Enviar arquivo" e o seletor devolve [path]. */
    private fun TestScope.send(
        state: GuestProfileState,
        path: Path?,
        purpose: String = PHOTO,
    ) {
        state.attachments.uploadPurpose = purpose
        chooser.answers += path
        state.attachments.upload()
        runCurrent()
    }

    @Test
    fun tabExistsOnlyWithAttachmentsRead() =
        runTest {
            val source = FakeGuestSource()
            val without = profile(source, permissions = setOf(READ, MANAGE))

            assertFalse(GuestTab.ATTACHMENTS in without.tabs)
            assertEquals(GuestTab.DATA, without.tab, "a aba sem a permissão foi aberta")
            assertTrue(source.attachmentCalls.isEmpty())

            val with = profile(FakeGuestSource(), permissions = setOf(READ, ATTACH_READ))
            assertEquals(GuestTab.entries, with.tabs)
            assertEquals("Anexos", GuestTab.ATTACHMENTS.label)
        }

    @Test
    fun listLoadsOnFirstOpenAndOnReloadWithLabelSizeAndInstant() =
        runTest {
            val source = FakeGuestSource()
            source.profiles[guestId] = active
            source.attachmentLists[guestId] =
                mutableListOf(
                    attachment(active.guest.id, PHOTO, 1536),
                    attachment(active.guest.id, MINOR, 2_621_440),
                    attachment(active.guest.id, PDF, 512),
                    attachment(active.guest.id, "hotel.logo", 0),
                )
            val state = GuestProfileState(source, guestId, ALL, backgroundScope, tools())
            runCurrent()
            assertTrue(source.attachmentCalls.isEmpty(), "a lista foi lida antes de abrir a aba")

            state.selectTab(GuestTab.ATTACHMENTS)
            runCurrent()
            state.selectTab(GuestTab.DATA)
            state.selectTab(GuestTab.ATTACHMENTS)
            runCurrent()

            assertEquals(listOf(guestId), source.attachmentCalls, "a lista só é lida na primeira abertura")
            assertEquals(
                listOf(
                    "Foto de documento · 1,5 KB · 20/11/2026 10:00",
                    "Foto de autorização de menor · 2,5 MB · 20/11/2026 10:00",
                    "Documento em PDF · 512 bytes · 20/11/2026 10:00",
                    "Outro (hotel.logo) · 0 bytes · 20/11/2026 10:00",
                ),
                state.attachments.items.map(state.attachments::line),
            )

            state.reload()
            runCurrent()

            assertEquals(2, source.attachmentCalls.size, "a releitura do perfil não releu a lista")
        }

    @Test
    fun reloadOnAnotherTabRereadsTheListWhenTheTabOpensAgain() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)
            state.selectTab(GuestTab.DATA)

            state.reload()
            runCurrent()
            state.selectTab(GuestTab.ATTACHMENTS)
            runCurrent()

            assertEquals(2, source.attachmentCalls.size)
        }

    @Test
    fun loadFailureShowsTheCatalogMessage() =
        runTest {
            val source = FakeGuestSource()
            source.attachmentsFailure = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val state = profile(source)

            assertEquals("Você não tem permissão para esta ação.", state.attachments.loadError)
        }

    @Test
    fun withoutManageThereIsNoUploadNorRemove() =
        runTest {
            val source = FakeGuestSource()
            source.attachmentLists[guestId] = mutableListOf(attachment(active.guest.id))
            val state = profile(source, permissions = setOf(READ, MANAGE, ATTACH_READ))

            assertFalse(state.attachments.canUpload)
            assertFalse(state.attachments.canRemove)
            state.attachments.remove(
                state.attachments.items
                    .single()
                    .fileId
                    .toString(),
            )
            assertNull(state.attachments.pendingRemoval)
        }

    @Test
    fun removeIsOfferedOnAMergedProfile() =
        runTest {
            val source = FakeGuestSource()
            val merged = GuestVersion(guest(status = GuestResponse.Status.MERGED), "\"1\"")
            val id = merged.guest.id.toString()
            source.attachmentLists[id] = mutableListOf(attachment(merged.guest.id))
            val state = profile(source, merged)

            assertFalse(state.attachments.canUpload, "envio oferecido num perfil unificado")
            assertTrue(state.attachments.canRemove)

            val fileId =
                state.attachments.items
                    .single()
                    .fileId
                    .toString()
            state.attachments.remove(fileId)
            state.attachments.confirmRemoval()
            runCurrent()

            assertEquals(listOf(id to fileId), source.removeAttachmentCalls)
        }

    @Test
    fun withoutFileToolsThereIsNoUpload() =
        runTest {
            val state = profile(FakeGuestSource(), files = null)

            assertFalse(state.attachments.canUpload)
            assertTrue(state.attachments.canRemove)
        }

    @Test
    fun uploadSendsTheChosenFileAndRereadsTheList() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)
            val bytes = byteArrayOf(9, 8, 7, 6)

            send(state, file("Documento.JPG", bytes))

            assertEquals(listOf(setOf("jpg", "jpeg", "png")), chooser.requests)
            val call = source.uploadCalls.single()
            assertEquals(guestId, call.guestId)
            assertEquals(PHOTO, call.purpose)
            assertEquals("jpg", call.extension)
            assertContentEquals(bytes, call.bytes)
            assertEquals(2, source.attachmentCalls.size, "a lista não foi relida")
            assertEquals(1, state.attachments.items.size)
            assertEquals("Arquivo enviado.", state.attachments.notice)
            assertFalse(state.writeBusy)
            assertFalse(state.attachments.busy)
            assertEquals(1, source.profileCalls.size, "o envio releu o perfil")
        }

    @Test
    fun pdfPurposeAsksOnlyForPdf() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)

            send(state, file("termo.pdf"), PDF)

            assertEquals(listOf(setOf("pdf")), chooser.requests)
            assertEquals("pdf", source.uploadCalls.single().extension)
        }

    @Test
    fun uploadNeedsAPurposeAndIgnoresAnUnknownOne() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)

            state.attachments.uploadPurpose = "hotel.logo"
            assertNull(state.attachments.uploadPurpose)
            state.attachments.upload()
            runCurrent()

            assertTrue(chooser.requests.isEmpty())
            assertEquals("Escolha a finalidade do arquivo.", state.attachments.error)
            assertFalse(state.writeBusy)
        }

    @Test
    fun cancelledChooserSendsNothingAndReleasesTheLock() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)

            send(state, null)

            assertTrue(source.uploadCalls.isEmpty())
            assertFalse(state.writeBusy)
            assertNull(state.attachments.error)
        }

    @Test
    fun fileOverTenMegabytesIsRefusedWithoutReading() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)
            val big = folder.resolve("grande.png")
            RandomAccessFile(big.toFile(), "rw").use { it.setLength(TEN_MEGABYTES + 1) }
            // Sem permissão de leitura: se o arquivo fosse lido, a recusa seria "ilegível", não o tamanho.
            assumeTrue(posix(), "sistema de arquivos sem permissões POSIX")
            Files.setPosixFilePermissions(big, PosixFilePermissions.fromString("-w-------"))
            assumeFalse(Files.isReadable(big), "o arquivo continua legível (root?): a prova não vale")

            send(state, big)

            assertTrue(source.uploadCalls.isEmpty())
            assertEquals("O arquivo passa de 10 MB.", state.attachments.error)
            assertFalse(state.attachments.canRetry)
            assertFalse(state.writeBusy)
        }

    @Test
    fun fileOfExactlyTenMegabytesIsSent() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)
            val limit = folder.resolve("limite.png")
            RandomAccessFile(limit.toFile(), "rw").use { it.setLength(TEN_MEGABYTES) }

            send(state, limit)

            assertEquals(
                TEN_MEGABYTES,
                source.uploadCalls
                    .single()
                    .bytes.size
                    .toLong(),
            )
        }

    @Test
    fun extensionThatDoesNotMatchThePurposeIsRefused() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)

            send(state, file("termo.pdf"), PHOTO)
            assertEquals("Para esta finalidade, escolha um arquivo JPG, JPEG ou PNG.", state.attachments.error)

            send(state, file("foto.png"), PDF)
            assertEquals("Para esta finalidade, escolha um arquivo PDF.", state.attachments.error)

            send(state, file("foto.png.exe"), PHOTO)
            send(state, file(".png"), PHOTO)

            assertTrue(source.uploadCalls.isEmpty())
            assertFalse(state.writeBusy)
        }

    @Test
    fun emptyFileIsRefused() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)

            send(state, file("vazio.png", ByteArray(0)))

            assertTrue(source.uploadCalls.isEmpty())
            assertEquals("O arquivo está vazio.", state.attachments.error)
        }

    @Test
    fun fileThatIsNotRegularIsRefusedAsUnreadable() =
        runTest {
            assumeTrue(posix(), "sistema sem FIFO POSIX")
            val source = FakeGuestSource()
            val state = profile(source)
            val directory = Files.createDirectory(folder.resolve("pasta.png"))
            val link = Files.createSymbolicLink(folder.resolve("atalho.png"), file("real.png"))
            val fifo = folder.resolve("fila.png")
            val made =
                try {
                    ProcessBuilder("mkfifo", fifo.toString()).start()
                } catch (_: IOException) {
                    null
                }
            assumeTrue(made != null && made.waitFor(10, TimeUnit.SECONDS) && made.exitValue() == 0, "sem mkfifo")
            val missing = folder.resolve("sumiu.png")

            listOf(directory, link, fifo, missing).forEach {
                send(state, it)
                assertEquals("Não foi possível ler o arquivo escolhido.", state.attachments.error, "$it")
            }

            assertTrue(source.uploadCalls.isEmpty())
            assertFalse(state.writeBusy)
        }

    @Test
    fun chooserOrPathFailureIsShownAsUnreadable() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)

            listOf(
                HeadlessException(),
                InvalidPathException("x\u0000", "nulo"),
                UnsupportedOperationException(),
            ).forEach {
                chooser.failure = it
                send(state, file("foto.png"))

                assertEquals("Não foi possível ler o arquivo escolhido.", state.attachments.error, "$it")
                assertFalse(state.writeBusy)
                assertFalse(state.attachments.busy)
            }
            assertTrue(source.uploadCalls.isEmpty())
        }

    @Test
    fun removalSaysToWaitWhenAnotherWriteStartsBeforeTheConfirmation() =
        runTest {
            val source = FakeGuestSource()
            source.attachmentLists[guestId] = mutableListOf(attachment(active.guest.id))
            val state = profile(source)
            val item = state.attachments.items.single()

            state.attachments.remove(item.fileId.toString())
            source.writeGate = CompletableDeferred()
            state.documents.draftNumber = "12345678900"
            state.documents.add()
            runCurrent()
            state.attachments.confirmRemoval()
            runCurrent()

            assertTrue(source.removeAttachmentCalls.isEmpty())
            assertEquals(item, state.attachments.pendingRemoval, "a confirmação sumiu sem retirar")
            assertEquals("Aguarde a outra gravação do perfil terminar.", state.attachments.manageHint)

            source.writeGate?.complete(Unit)
            runCurrent()
            state.attachments.confirmRemoval()
            runCurrent()

            assertEquals(listOf(guestId to item.fileId.toString()), source.removeAttachmentCalls)
            assertNull(state.attachments.pendingRemoval)
        }

    @Test
    fun removalInFlightIsNotAnUpload() =
        runTest {
            val source = FakeGuestSource()
            source.attachmentLists[guestId] = mutableListOf(attachment(active.guest.id))
            source.attachmentGate = CompletableDeferred()
            val state = profile(source)

            state.attachments.remove(
                state.attachments.items
                    .single()
                    .fileId
                    .toString(),
            )
            state.attachments.confirmRemoval()
            runCurrent()

            assertTrue(state.attachments.busy)
            assertFalse(state.attachments.uploading)
            source.attachmentGate?.complete(Unit)
            runCurrent()

            source.attachmentGate = CompletableDeferred()
            send(state, file("foto.png"))
            assertTrue(state.attachments.uploading)
            source.attachmentGate?.complete(Unit)
            runCurrent()
            assertFalse(state.attachments.uploading)
        }

    @Test
    fun sizeIsReadableAtTheEdges() {
        assertEquals("0 bytes", GuestText.size(0))
        assertEquals("1 byte", GuestText.size(1))
        assertEquals("1023 bytes", GuestText.size(1023))
        assertEquals("1,0 KB", GuestText.size(1024))
        assertEquals("1,0 MB", GuestText.size(1_048_575))
        assertEquals("1,0 MB", GuestText.size(1_048_576))
    }

    @Test
    fun readingRunsOnTheIoDispatcher() =
        runTest {
            val source = FakeGuestSource()
            val io = HeldDispatcher()
            val state = profile(source, files = tools(io))
            // O arquivo só passa a existir depois que a leitura foi para o despachante de E/S: lido antes, é recusado.
            val later = folder.resolve("depois.png")

            send(state, later)

            assertEquals(1, chooser.requests.size)
            assertEquals(1, io.held.size, "a leitura não foi para o despachante de E/S")
            assertTrue(source.uploadCalls.isEmpty())
            assertTrue(state.writeBusy)

            later.writeBytes(byteArrayOf(1, 2, 3))
            io.release()
            runCurrent()

            assertNull(state.attachments.error)
            assertEquals(1, source.uploadCalls.size)
            assertFalse(state.writeBusy)
        }

    @Test
    fun attachmentWriteIsRefusedWhileEditIsOpen() =
        runTest {
            val source = FakeGuestSource()
            source.attachmentLists[guestId] = mutableListOf(attachment(active.guest.id))
            val state = profile(source)
            state.startEdit()

            assertFalse(state.attachments.canUpload)
            assertFalse(state.attachments.canRemove)
            assertEquals("Conclua ou cancele a edição dos Dados.", state.attachments.manageHint)
            send(state, file("foto.png"))
            state.attachments.remove(
                state.attachments.items
                    .single()
                    .fileId
                    .toString(),
            )
            state.attachments.confirmRemoval()
            runCurrent()

            assertTrue(chooser.requests.isEmpty())
            assertTrue(source.uploadCalls.isEmpty())
            assertTrue(source.removeAttachmentCalls.isEmpty())
        }

    @Test
    fun editIsBlockedWhileAnUploadIsInFlight() =
        runTest {
            val source = FakeGuestSource()
            source.attachmentGate = CompletableDeferred()
            val state = profile(source)

            send(state, file("foto.png"))

            assertTrue(state.writeBusy)
            assertTrue(state.attachments.busy)
            assertFalse(state.canEdit)
            state.startEdit()
            assertNull(state.edit)
            assertFalse(state.canDismiss, "o perfil fecha com o envio em voo")
            state.reload()
            assertEquals(1, source.profileCalls.size, "o perfil foi relido com o envio em voo")
            assertNull(state.attachments.manageHint, "a própria escrita mostra o aviso de outra")

            source.attachmentGate?.complete(Unit)
            runCurrent()

            assertTrue(state.canEdit)
            assertTrue(state.canDismiss)
        }

    @Test
    fun profileDoesNotCloseWhileARemovalIsInFlight() =
        runTest {
            val source = FakeGuestSource()
            source.attachmentLists[guestId] = mutableListOf(attachment(active.guest.id))
            source.attachmentGate = CompletableDeferred()
            val state = profile(source)
            val fileId =
                state.attachments.items
                    .single()
                    .fileId
                    .toString()

            state.attachments.remove(fileId)
            state.attachments.confirmRemoval()
            runCurrent()

            assertTrue(state.writeBusy)
            assertFalse(state.canDismiss)
            source.attachmentGate?.complete(Unit)
            runCurrent()
            assertTrue(state.canDismiss)
        }

    @Test
    fun onlyOneProfileWriteAtATime() =
        runTest {
            val source = FakeGuestSource()
            source.attachmentLists[guestId] = mutableListOf(attachment(active.guest.id))
            source.attachmentGate = CompletableDeferred()
            val state = profile(source)
            state.selectTab(GuestTab.SENSITIVE)
            runCurrent()
            state.selectTab(GuestTab.ATTACHMENTS)

            send(state, file("foto.png"))
            assertTrue(state.writeBusy)

            state.documents.draftNumber = "12345678900"
            state.documents.add()
            state.consents.grantPurpose = "MARKETING"
            state.consents.grantSource = "PHONE"
            state.consents.grant()
            state.selectTab(GuestTab.SENSITIVE)
            runCurrent()
            state.sensitive.chooseRaceColor("BROWN")
            state.sensitive.save()
            state.selectTab(GuestTab.ATTACHMENTS)
            state.attachments.remove(
                state.attachments.items
                    .first()
                    .fileId
                    .toString(),
            )
            state.attachments.confirmRemoval()
            runCurrent()

            assertTrue(source.addCalls.isEmpty())
            assertTrue(source.grantCalls.isEmpty())
            assertTrue(source.sensitiveCalls.isEmpty())
            assertTrue(source.removeAttachmentCalls.isEmpty())
            assertEquals(1, source.uploadCalls.size)
            source.attachmentGate?.complete(Unit)
            runCurrent()

            // E o inverso: com a escrita de documento em voo, o anexo espera.
            source.writeGate = CompletableDeferred()
            state.documents.draftNumber = "12345678900"
            state.documents.add()
            runCurrent()
            assertTrue(state.writeBusy)
            assertFalse(state.attachments.canUpload)
            assertFalse(state.attachments.canRemove)
            assertEquals("Aguarde a outra gravação do perfil terminar.", state.attachments.manageHint)
            send(state, file("outra.png"))
            assertEquals(1, source.uploadCalls.size)
            source.writeGate?.complete(Unit)
            runCurrent()
            assertFalse(state.writeBusy)
        }

    @Test
    fun retryAfterAttachFailureReusesTheSameIntent() =
        runTest {
            val source = FakeGuestSource()
            source.uploadFailure = ApiError.Problem(422, "GUEST_ATTACHMENT_INVALID", null, emptyList())
            val state = profile(source)

            send(state, file("foto.png"))

            assertEquals("O anexo do hóspede é inválido.", state.attachments.error)
            assertTrue(state.attachments.canRetry)
            assertFalse(state.writeBusy)
            assertNull(state.attachments.notice)

            state.attachments.retry()
            runCurrent()

            assertEquals(2, source.uploadCalls.size)
            assertEquals(source.uploadCalls[0].clientFileId, source.uploadCalls[1].clientFileId)
            assertContentEquals(source.uploadCalls[0].bytes, source.uploadCalls[1].bytes)
            assertEquals(1, chooser.requests.size, "a nova tentativa abriu o seletor")
            assertEquals(1, state.attachments.items.size)
            assertEquals("Arquivo enviado.", state.attachments.notice)
            assertNull(state.attachments.error)
            assertFalse(state.attachments.canRetry)
        }

    @Test
    fun openingKeepsTheFailedUploadReasonWhileRetryIsOffered() =
        runTest {
            val source = FakeGuestSource()
            val stored = attachment(active.guest.id)
            source.attachmentLists[guestId] = mutableListOf(stored)
            source.contents[stored.fileId.toString()] = AttachmentContent(samplePng(), "image/png")
            source.uploadFailure = ApiError.Problem(422, "GUEST_ATTACHMENT_INVALID", null, emptyList())
            val state = profile(source)
            send(state, file("foto.png"))
            assertTrue(state.attachments.canRetry)

            state.attachments.openAttachment(stored.fileId.toString())
            runCurrent()

            assertNotNull(state.attachments.viewer)
            assertEquals("O anexo do hóspede é inválido.", state.attachments.error, "abrir apagou o porquê da falha")
            assertTrue(state.attachments.canRetry)

            state.attachments.closeViewer()
            source.downloadFailure = ApiError.Problem(403, "DOWNLOAD_URL_EXPIRED", "expirou", emptyList())
            state.attachments.openAttachment(stored.fileId.toString())
            runCurrent()

            assertEquals("O link de download expirou. Peça um novo.", state.attachments.error)
        }

    @Test
    fun networkFailureKeepsTheIntentForTheRetry() =
        runTest {
            val source = FakeGuestSource()
            source.uploadFailure = ApiError.Network(java.io.IOException("caiu"))
            val state = profile(source)

            send(state, file("foto.png"))

            assertNotNull(state.attachments.error)
            assertTrue(state.attachments.canRetry)
        }

    @Test
    fun intentEndsOnSuccessOnAnotherFileAndOnClose() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)
            val same = file("foto.png")

            // Sucesso: a intenção termina; o mesmo arquivo, retirado e enviado de novo, usa intenção nova.
            send(state, same)
            assertFalse(state.attachments.hasPendingUpload)
            val sent = state.attachments.items.single()
            state.attachments.remove(sent.fileId.toString())
            state.attachments.confirmRemoval()
            runCurrent()
            send(state, same)
            assertNotEquals(source.uploadCalls[0].clientFileId, source.uploadCalls[1].clientFileId)

            // Outro arquivo depois de uma falha: intenção nova.
            source.uploadFailure = ApiError.Problem(422, "GUEST_ATTACHMENT_INVALID", null, emptyList())
            send(state, file("outra.png"))
            assertTrue(state.attachments.hasPendingUpload)
            send(state, file("terceira.png"))
            assertEquals(4, source.uploadCalls.size)
            assertNotEquals(source.uploadCalls[2].clientFileId, source.uploadCalls[3].clientFileId)

            // Trocar a finalidade descarta a intenção e os bytes.
            source.uploadFailure = ApiError.Problem(422, "GUEST_ATTACHMENT_INVALID", null, emptyList())
            send(state, file("quarta.png"))
            assertTrue(state.attachments.canRetry)
            state.attachments.uploadPurpose = MINOR
            assertFalse(state.attachments.hasPendingUpload)
            assertFalse(state.attachments.canRetry)
            state.attachments.retry()
            runCurrent()
            assertEquals(5, source.uploadCalls.size)

            // Um arquivo recusado depois de uma falha também descarta a intenção anterior.
            source.uploadFailure = ApiError.Problem(422, "GUEST_ATTACHMENT_INVALID", null, emptyList())
            send(state, file("quinta.png"))
            assertTrue(state.attachments.hasPendingUpload)
            send(state, file("vazio.png", ByteArray(0)))
            assertFalse(state.attachments.hasPendingUpload)

            // Fechar o perfil descarta a intenção e os bytes.
            source.uploadFailure = ApiError.Problem(422, "GUEST_ATTACHMENT_INVALID", null, emptyList())
            send(state, file("sexta.png"))
            assertTrue(state.attachments.hasPendingUpload)
            state.close()
            assertFalse(state.attachments.hasPendingUpload)
            state.attachments.retry()
            runCurrent()
            assertEquals(7, source.uploadCalls.size)
        }

    @Test
    fun removeAsksForConfirmationAndRereadsTheList() =
        runTest {
            val source = FakeGuestSource()
            source.attachmentLists[guestId] = mutableListOf(attachment(active.guest.id), attachment(active.guest.id))
            val state = profile(source)
            val fileId =
                state.attachments.items[0]
                    .fileId
                    .toString()

            state.attachments.remove(fileId)
            runCurrent()
            assertTrue(source.removeAttachmentCalls.isEmpty(), "retirou sem confirmação")
            assertEquals(
                fileId,
                state.attachments.pendingRemoval
                    ?.fileId
                    ?.toString(),
            )
            assertEquals(
                "Retirar o anexo? O arquivo é apagado e não pode ser recuperado.",
                GuestText.ATTACHMENT_REMOVE_CONFIRM,
            )

            state.attachments.cancelRemoval()
            assertNull(state.attachments.pendingRemoval)
            runCurrent()
            assertTrue(source.removeAttachmentCalls.isEmpty())

            state.attachments.remove(fileId)
            state.attachments.confirmRemoval()
            runCurrent()

            assertEquals(listOf(guestId to fileId), source.removeAttachmentCalls)
            assertEquals(2, source.attachmentCalls.size, "a lista não foi relida")
            assertEquals(1, state.attachments.items.size)
            assertFalse(state.writeBusy)
            assertEquals(1, source.profileCalls.size, "a retirada releu o perfil")
        }

    @Test
    fun removeFailureShowsTheCatalogMessageAndReleasesTheLock() =
        runTest {
            val source = FakeGuestSource()
            source.attachmentLists[guestId] = mutableListOf(attachment(active.guest.id))
            source.removeAttachmentFailure = ApiError.Problem(404, "GUEST_ATTACHMENT_NOT_FOUND", null, emptyList())
            val state = profile(source)

            state.attachments.remove(
                state.attachments.items
                    .single()
                    .fileId
                    .toString(),
            )
            state.attachments.confirmRemoval()
            runCurrent()

            assertEquals("O anexo do hóspede não foi encontrado.", state.attachments.error)
            assertFalse(state.writeBusy)
            assertFalse(state.attachments.busy)
        }

    @Test
    fun toStringHidesTheFileAndTheBytes() =
        runTest {
            val source = FakeGuestSource()
            source.uploadFailure = ApiError.Problem(422, "GUEST_ATTACHMENT_INVALID", null, emptyList())
            val state = profile(source)

            send(state, file("Maria-RG.png"))

            val shown = "${state.attachments} ${state.attachments.hasPendingUpload}"
            assertFalse("Maria" in shown)
            assertFalse(source.uploadCalls.single().clientFileId in shown)
        }
}
