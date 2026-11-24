package com.zeny.desktop.app.guests

import com.zeny.desktop.app.approval.ApprovalPendingException
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestDataExport
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.pdf.SaveLocationChooser
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.coroutines.CoroutineContext
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val RESTRICT = "guests.restrictions.manage"
private const val SUGGESTED = "dados-do-titular.json"
private const val WARNING =
    "O arquivo traz todos os dados pessoais do hóspede guardados no sistema, inclusive os números dos documentos e " +
        "os dados sensíveis. Guarde-o só em local protegido e entregue-o apenas ao titular."
private const val SAVE_ERROR = "Não foi possível salvar o arquivo."
private const val EXPORTED = "Dados exportados."
private const val ATTACHMENTS_SENTENCE = " O conteúdo dos anexos não vai no arquivo: abra-os na aba Anexos."
private const val PENDING = "Há outra aprovação em andamento. Conclua-a e tente de novo."
private const val PACKAGE =
    "{\"guestId\":\"x\",\"sections\":[{\"name\":\"profile\",\"data\":{\"fullName\":\"Maria\"}}]}"

/** Um despachante de teste que conta quantos blocos recebeu: diz qual despachante rodou cada passo. */
private class CountingDispatcher(
    private val inner: CoroutineDispatcher,
) : CoroutineDispatcher() {
    var dispatched = 0
        private set

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        dispatched++
        inner.dispatch(context, block)
    }
}

/** A aba Direitos do titular: a exportação, da pergunta do destino à gravação, sob a trava única do perfil. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class GuestRightsStateTest {
    private val folder: Path = createTempDirectory("direitos-estado")
    private val maria = guest(documents = listOf(GuestDocumentResponse.Type.CPF to "***.456.789-**"))
    private val id = maria.id.toString()
    private val plain = GuestVersion(maria, "\"1\"")
    private val chosen = ArrayDeque<Path?>()
    private val suggestions = mutableListOf<String>()
    private val chooser =
        SaveLocationChooser { name ->
            suggestions += name
            chosen.removeFirstOrNull()
        }
    private val direct = GuestApprovals({ it.run(null) }, { it.run(null) })
    private val viaToken =
        GuestApprovals(
            export = { action ->
                try {
                    action.run(null)
                } catch (
                    @Suppress("SwallowedException") e: ApiError.ApprovalRequired,
                ) {
                    action.run("token-1")
                }
            },
            anonymize = { it.run(null) },
        )

    @AfterTest
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun source(
        version: GuestVersion = plain,
        exported: GuestDataExport = GuestDataExport(PACKAGE.toByteArray(), false),
    ) = FakeGuestSource().apply {
        profiles[id] = version
        exportPackage = exported
    }

    private fun TestScope.tools(
        ui: CoroutineDispatcher = StandardTestDispatcher(testScheduler),
        io: CoroutineDispatcher = StandardTestDispatcher(testScheduler),
    ) = GuestFileTools({ null }, { null }, io, ui, chooser)

    private fun TestScope.profile(
        source: FakeGuestSource,
        files: GuestFileTools? = tools(),
        approvals: GuestApprovals? = direct,
        permissions: Set<String> = setOf(READ, MANAGE, RESTRICT),
    ): GuestProfileState =
        GuestProfileState(source, id, permissions, backgroundScope, files, approvals).also { runCurrent() }

    /** O clique em "Exportar os dados" e em "Continuar", com o destino já escolhido pelo seletor falso. */
    private fun TestScope.export(
        profile: GuestProfileState,
        target: Path? = folder.resolve("saida.json"),
    ) {
        chosen.addLast(target)
        profile.rights.requestExport()
        profile.rights.confirmWarning()
        runCurrent()
    }

    private fun versionWith(status: GuestResponse.Status) = GuestVersion(maria.copy(status = status), "\"1\"")

    @Test
    fun tabAndExportFollowTheProfileStatus() =
        runTest {
            for (status in listOf(GuestResponse.Status.ACTIVE, GuestResponse.Status.ANONYMIZED)) {
                val state = profile(source(versionWith(status)))
                assertTrue(GuestTab.RIGHTS in state.tabs, "aba ausente em $status")
                assertTrue(state.rights.showExport, "sem exportação em $status")
                assertNull(state.rights.mergedHint)
            }

            val merged = profile(source(versionWith(GuestResponse.Status.MERGED)))
            assertTrue(GuestTab.RIGHTS in merged.tabs)
            assertFalse(merged.rights.showExport)
            assertEquals("Faça o pedido no perfil atual.", merged.rights.mergedHint)
            assertEquals("Direitos do titular", GuestTab.RIGHTS.label)

            val withoutFiles = profile(source(), files = null)
            assertTrue(GuestTab.RIGHTS in withoutFiles.tabs)
            assertFalse(withoutFiles.rights.showExport)
        }

    @Test
    fun exportAsksForTheDestinationBeforeCallingTheServer() =
        runTest {
            val source = source()
            val state = profile(source)

            state.rights.requestExport()
            runCurrent()

            assertTrue(state.rights.warningOpen)
            assertEquals(WARNING, state.rights.warning)
            assertTrue(suggestions.isEmpty(), "abriu o seletor antes do aviso")
            assertTrue(source.exportCalls.isEmpty())
            assertFalse(state.writeBusy)

            state.rights.cancelWarning()
            runCurrent()
            assertFalse(state.rights.warningOpen)
            assertTrue(suggestions.isEmpty() && source.exportCalls.isEmpty())
            assertFalse(state.writeBusy)

            export(state, target = null)

            assertEquals(listOf(SUGGESTED), suggestions)
            assertFalse(state.rights.warningOpen)
            assertTrue(source.exportCalls.isEmpty(), "chamou o servidor sem destino")
            assertFalse(state.writeBusy, "reservou a trava sem destino")
            assertNull(state.rights.error)
            assertNull(state.rights.notice)
        }

    @Test
    fun exportWritesTheServerBytesToTheChosenPathOnly() =
        runTest {
            val source = source()
            val state = profile(source)
            val target = folder.resolve("saida.json")

            export(state, target)

            assertContentEquals(PACKAGE.toByteArray(), Files.readAllBytes(target))
            assertEquals(listOf(target), folder.listDirectoryEntries())
            assertEquals(listOf(id), source.exportCalls)
            assertEquals(EXPORTED, state.rights.notice)
            assertNull(state.rights.error)
            assertFalse(state.writeBusy)
            assertFalse(state.rights.busy)
        }

    @Test
    fun noticeMentionsTheAttachmentsWhenThePackageListsThem() =
        runTest {
            val source = source(exported = GuestDataExport(PACKAGE.toByteArray(), true))
            val state = profile(source)

            export(state)

            assertEquals(EXPORTED + ATTACHMENTS_SENTENCE, state.rights.notice)
        }

    @Test
    fun bytesAreDroppedAfterSuccessAndAfterFailure() =
        runTest {
            val state = profile(source())
            export(state)
            assertNoPackageInMemory(state.rights)

            export(state, folder.resolve("falta/saida.json"))
            assertEquals(SAVE_ERROR, state.rights.error)
            assertNoPackageInMemory(state.rights)
            assertFalse("saida" in state.rights.toString() || "Maria" in state.rights.toString())
        }

    private fun assertNoPackageInMemory(rights: GuestRightsState) {
        for (field in GuestRightsState::class.java.declaredFields) {
            field.isAccessible = true
            val value = field.get(rights)
            assertFalse(value is ByteArray || value is GuestDataExport, "o estado guarda o pacote em ${field.name}")
        }
    }

    @Test
    fun writeFailureShowsTheMessageWithoutThePathAndAllowsRetry() =
        runTest {
            val state = profile(source())
            val missing = folder.resolve("pasta-que-nao-existe").resolve("saida.json")

            export(state, missing)

            assertEquals(SAVE_ERROR, state.rights.error)
            assertFalse(missing.toString() in state.rights.error.orEmpty())
            assertFalse(state.writeBusy)
            assertNull(state.rights.notice)

            val target = folder.resolve("saida.json")
            export(state, target)

            assertNull(state.rights.error)
            assertContentEquals(PACKAGE.toByteArray(), Files.readAllBytes(target))
        }

    @Test
    fun writeFailureDeletesThePartialFileAndDropsTheBytes() {
        val target = folder.resolve("parcial.json")
        val bytes = PACKAGE.toByteArray()

        assertFailsWith<IOException> { writePackage(target, bytes) { failingAfterTheFirstByte(it) } }

        assertFalse(target.exists(), "o arquivo parcial ficou")
    }

    @Test
    fun failureBeforeOpeningKeepsAnExistingFile() {
        val target = folder.resolve("existente.json")
        Files.write(target, "meu arquivo".toByteArray())

        assertFailsWith<IOException> { writePackage(target, PACKAGE.toByteArray()) { throw IOException("negado") } }

        assertEquals("meu arquivo", Files.readString(target))
    }

    @Test
    fun readOnlyExistingFileIsKeptByTheScreenFlow() =
        runTest {
            val target = folder.resolve("somente-leitura.json")
            Files.write(target, "meu arquivo".toByteArray())
            Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("r--r--r--"))
            assumeTrue(!Files.isWritable(target), "gravável (root?)")
            val state = profile(source())

            export(state, target)

            assertEquals(SAVE_ERROR, state.rights.error)
            assertEquals("meu arquivo", Files.readString(target))
        }

    private fun failingAfterTheFirstByte(path: Path): OutputStream {
        val real = Files.newOutputStream(path)
        return object : OutputStream() {
            override fun write(b: Int) = throw IOException("disco cheio")

            override fun write(
                b: ByteArray,
                off: Int,
                len: Int,
            ) {
                real.write(b, off, 1)
                throw IOException("disco cheio")
            }

            override fun close() = real.close()
        }
    }

    @Test
    fun chooserRunsOnUiAndTheWriteOnIo() =
        runTest {
            val ui = CountingDispatcher(StandardTestDispatcher(testScheduler))
            val io = CountingDispatcher(StandardTestDispatcher(testScheduler))
            val state = profile(source(), files = tools(ui, io))

            export(state)

            assertEquals(1, ui.dispatched, "o seletor não rodou só no despachante de UI")
            assertEquals(1, io.dispatched, "a gravação não rodou só no despachante de E/S")
            assertEquals(EXPORTED, state.rights.notice)
        }

    @Test
    fun exportIsRefusedWhileEditIsOpen() =
        runTest {
            val source = source()
            val state = profile(source)
            state.startEdit()

            assertFalse(state.rights.exportEnabled)
            state.rights.requestExport()
            runCurrent()

            assertFalse(state.rights.warningOpen)
            assertEquals("Conclua ou cancele a edição dos Dados.", state.rights.error)
            assertTrue(source.exportCalls.isEmpty() && suggestions.isEmpty())
        }

    @Test
    fun editIsBlockedWhileAnExportIsInFlight() =
        runTest {
            val source = source().apply { exportGate = CompletableDeferred() }
            val state = profile(source)

            export(state)

            assertTrue(state.writeBusy && state.rights.busy)
            assertFalse(state.canEdit)
            state.startEdit()
            assertNull(state.edit)
            assertFalse(state.rights.exportEnabled)

            source.exportGate?.complete(Unit)
            runCurrent()

            assertFalse(state.writeBusy)
            assertTrue(state.canEdit)
        }

    @Test
    fun profileDoesNotDismissWhileAnExportIsInFlight() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val source = source().apply { exportGate = gate }
            val state = profile(source)

            export(state)
            assertFalse(state.canDismiss)

            gate.complete(Unit)
            runCurrent()
            assertTrue(state.canDismiss)
        }

    @Test
    fun profileDoesNotDismissWhileTheApprovalIsOpen() =
        runTest {
            val approvalGate = CompletableDeferred<Unit>()
            val approvals =
                GuestApprovals(
                    export = {
                        approvalGate.await()
                        it.run("token-1")
                    },
                    anonymize = { it.run(null) },
                )
            val state = profile(source(), approvals = approvals)

            export(state)

            assertFalse(state.canDismiss, "fechou com a aprovação aberta")
            assertTrue(state.writeBusy)

            approvalGate.complete(Unit)
            runCurrent()
            assertTrue(state.canDismiss)
        }

    @Test
    fun onlyOneProfileWriteAtATime() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val source = source().apply { exportGate = gate }
            val state = profile(source)
            val documentId = maria.documents[0].id.toString()

            export(state)
            state.documents.remove(documentId)
            state.documents.confirmRemoval()
            state.restriction.openRestrict()
            state.restriction.reason = "Motivo"
            state.restriction.confirmRestrict()
            runCurrent()

            assertTrue(source.removeCalls.isEmpty(), "retirou o documento com a exportação em voo")
            assertTrue(source.restrictCalls.isEmpty(), "restringiu com a exportação em voo")

            gate.complete(Unit)
            runCurrent()

            val other = source().apply { restrictGate = CompletableDeferred() }
            val busy = profile(other)
            busy.restriction.openRestrict()
            busy.restriction.reason = "Motivo"
            busy.restriction.confirmRestrict()
            runCurrent()
            export(busy)

            assertTrue(other.exportCalls.isEmpty(), "exportou com a restrição em voo")
            assertEquals("Aguarde a outra gravação do perfil terminar.", busy.rights.error)
            assertNull(busy.rights.notice)
        }

    @Test
    fun approvalRequiredRunsTheApprovalAndRepeatsWithTheToken() =
        runTest {
            val source = source().apply { exportNeedsApproval = true }
            val state = profile(source, approvals = viaToken)
            val target = folder.resolve("saida.json")

            export(state, target)

            assertEquals(listOf(null, "token-1"), source.exportTokens)
            assertContentEquals(PACKAGE.toByteArray(), Files.readAllBytes(target))
            assertEquals(EXPORTED, state.rights.notice)
            assertFalse(state.writeBusy)
        }

    @Test
    fun withoutApprovalsTheActionRunsWithoutApproval() =
        runTest {
            val source = source().apply { exportNeedsApproval = true }
            val state = profile(source, approvals = null)

            export(state)

            assertEquals(listOf<String?>(null), source.exportTokens)
            assertEquals("Esta ação precisa da aprovação de um superior.", state.rights.error)
            assertFalse(state.writeBusy)
        }

    @Test
    fun cancelledApprovalWritesNothing() =
        runTest {
            val source = source()
            val cancelled = GuestApprovals(export = { null }, anonymize = { null })
            val state = profile(source, approvals = cancelled)
            val target = folder.resolve("saida.json")

            export(state, target)

            assertFalse(target.exists())
            assertNull(state.rights.notice)
            assertNull(state.rights.error)
            assertFalse(state.writeBusy)
            assertFalse(state.rights.busy)
        }

    @Test
    fun pendingApprovalShowsTheMessage() =
        runTest {
            val busy = GuestApprovals(export = { throw ApprovalPendingException() }, anonymize = { null })
            val state = profile(source(), approvals = busy)
            val target = folder.resolve("saida.json")

            export(state, target)

            assertEquals(PENDING, state.rights.error)
            assertFalse(target.exists())
            assertFalse(state.writeBusy)
        }

    @Test
    fun approvalRefusalShowsTheCatalogMessage() =
        runTest {
            val source = source().apply { exportNeedsApproval = true }
            val refused =
                GuestApprovals(
                    export = { action ->
                        try {
                            action.run(null)
                        } catch (
                            @Suppress("SwallowedException") e: ApiError.ApprovalRequired,
                        ) {
                            throw ApiError.Problem(403, "APPROVAL_TOKEN_EXPIRED", null, emptyList())
                        }
                    },
                    anonymize = { null },
                )
            val state = profile(source, approvals = refused)
            val target = folder.resolve("saida.json")

            export(state, target)

            val expired = ApiError.Problem(403, "APPROVAL_TOKEN_EXPIRED", null, emptyList())
            assertEquals(expired.userMessage, state.rights.error)
            assertFalse(target.exists())
            assertFalse(state.writeBusy)
        }

    @Test
    fun exportOnAMergedProfileShowsTheCatalogMessageAndRereads() =
        runTest {
            val source = source()
            source.exportFailures.addLast(ApiError.Problem(409, "GUEST_ALREADY_MERGED", null, emptyList()))
            val state = profile(source)
            val target = folder.resolve("saida.json")
            source.profiles[id] = versionWith(GuestResponse.Status.MERGED)

            export(state, target)

            assertEquals(
                ApiError.Problem(409, "GUEST_ALREADY_MERGED", null, emptyList()).userMessage,
                state.rights.error,
            )
            assertEquals(listOf(id, id), source.profileCalls, "não releu o perfil")
            assertEquals(GuestResponse.Status.MERGED, state.version?.guest?.status)
            assertFalse(state.rights.showExport)
            assertFalse(target.exists())
            assertFalse(state.writeBusy)
        }

    @Test
    fun networkFailureShowsTheMessageAndAllowsRetry() =
        runTest {
            val source = source()
            source.exportFailures.addLast(ApiError.Network(IOException("sem rede")))
            val state = profile(source)
            val target = folder.resolve("saida.json")

            export(state, target)

            assertEquals(ApiError.Network(IOException()).userMessage, state.rights.error)
            assertFalse(target.exists())
            assertEquals(listOf(id), source.profileCalls, "releu o perfil sem necessidade")
            assertFalse(state.writeBusy)

            export(state, target)

            assertNull(state.rights.error)
            assertEquals(EXPORTED, state.rights.notice)
            assertContentEquals(PACKAGE.toByteArray(), Files.readAllBytes(target))
        }

    @Test
    fun theStateDoesNotShowTheContentInToString() =
        runTest {
            val state = profile(source())
            export(state)

            assertFalse("Maria" in state.rights.toString() || PACKAGE in state.rights.toString())
            assertEquals("GuestRightsState(busy=false, warningOpen=false)", state.rights.toString())
        }
}
