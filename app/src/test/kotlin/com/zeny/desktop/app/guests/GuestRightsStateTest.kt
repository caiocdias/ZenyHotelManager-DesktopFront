package com.zeny.desktop.app.guests

import com.zeny.desktop.app.approval.ApprovalPendingException
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AttachmentContent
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
import java.nio.file.FileSystems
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
import kotlin.test.assertNotNull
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
private const val WORD = "ANONIMIZAR"
private const val ANONYMIZED_NOTICE = "Perfil anonimizado."
private const val UNKNOWN_RESULT = "Não foi possível confirmar a anonimização."
private const val FIRST_STEP =
    "A anonimização não tem volta. Saem o nome, os contatos, o endereço, a data de nascimento, o gênero, os " +
        "documentos, os anexos, as preferências, as observações, as restrições alimentares, os dados sensíveis, o " +
        "vínculo com a empresa e a inclusão na lista de restrição. Ficam os consentimentos, a nacionalidade, o país, " +
        "a UF, o município e a marca VIP. Vale também para os perfis unificados a este."
private const val ACTIVE_STAY = "O hóspede tem uma estadia em andamento."
private const val REVEAL = "guests.documents.reveal"
private const val ATTACH_READ = "guests.attachments.read"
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
@Suppress("LargeClass") // um teste por regra: a exportação e a anonimização, sob a mesma trava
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

            assertTrue(profile(source()).rights.showAnonymize)
            assertTrue(profile(source(), files = null).rights.showAnonymize)
            assertFalse(profile(source(versionWith(GuestResponse.Status.ANONYMIZED))).rights.showAnonymize)
            assertFalse(merged.rights.showAnonymize)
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
            assumeTrue("posix" in FileSystems.getDefault().supportedFileAttributeViews(), "sem POSIX")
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
    fun exportApprovalRequiredRunsTheApprovalAndRepeatsWithTheToken() =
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

    /** O clique em "Anonimizar o perfil", em "Continuar", a palavra e "Anonimizar definitivamente". */
    private fun TestScope.anonymize(
        profile: GuestProfileState,
        word: String = WORD,
    ) {
        profile.rights.requestAnonymize()
        profile.rights.continueAnonymize()
        profile.rights.confirmationWord = word
        profile.rights.confirmAnonymize()
        runCurrent()
    }

    private val anonymizeViaToken =
        GuestApprovals(
            export = { it.run(null) },
            anonymize = { action ->
                try {
                    action.run(null)
                } catch (
                    @Suppress("SwallowedException") e: ApiError.ApprovalRequired,
                ) {
                    action.run("token-1")
                }
            },
        )

    @Test
    fun anonymizeNeedsBothConfirmations() =
        runTest {
            val source = source()
            val state = profile(source)
            val rights = state.rights

            assertEquals(AnonymizeStep.NONE, rights.anonymizeStep)
            assertEquals(FIRST_STEP, rights.anonymizeWarning)
            rights.continueAnonymize()
            assertEquals(AnonymizeStep.NONE, rights.anonymizeStep, "pulou o primeiro passo")

            rights.requestAnonymize()
            assertEquals(AnonymizeStep.FIRST, rights.anonymizeStep)
            assertFalse(rights.canConfirmAnonymize)
            rights.confirmationWord = WORD
            rights.confirmAnonymize()
            runCurrent()
            assertTrue(source.anonymizeCalls.isEmpty(), "anonimizou sem o segundo passo")

            rights.continueAnonymize()
            assertEquals(AnonymizeStep.SECOND, rights.anonymizeStep)
            assertTrue(source.anonymizeCalls.isEmpty())
            assertFalse(state.writeBusy)
        }

    @Test
    fun onlyTheExactWordEnablesTheFinalButton() =
        runTest {
            val source = source()
            val state = profile(source)
            state.rights.requestAnonymize()
            state.rights.continueAnonymize()

            for (typed in listOf("", "anonimizar", " ANONIMIZAR ", "ANONIMIZAR.", "ANONIMIZA", "ANONIMIZAR ")) {
                state.rights.confirmationWord = typed
                assertFalse(state.rights.canConfirmAnonymize, "habilitou com '$typed'")
                state.rights.confirmAnonymize()
                runCurrent()
            }
            assertTrue(source.anonymizeCalls.isEmpty())

            state.rights.confirmationWord = WORD
            assertTrue(state.rights.canConfirmAnonymize)
        }

    @Test
    fun cancellingOrClosingAtAnyStepDoesNotCallTheServerAndClearsTheWord() =
        runTest {
            val source = source()
            val state = profile(source)
            val rights = state.rights

            rights.requestAnonymize()
            rights.cancelAnonymize()
            assertEquals(AnonymizeStep.NONE, rights.anonymizeStep)

            rights.requestAnonymize()
            rights.continueAnonymize()
            rights.confirmationWord = WORD
            rights.cancelAnonymize()
            assertEquals(AnonymizeStep.NONE, rights.anonymizeStep)
            assertEquals("", rights.confirmationWord)

            rights.requestAnonymize()
            rights.continueAnonymize()
            rights.confirmationWord = WORD
            rights.close()
            assertEquals(AnonymizeStep.NONE, rights.anonymizeStep)
            assertEquals("", rights.confirmationWord)

            rights.confirmAnonymize()
            runCurrent()
            assertTrue(source.anonymizeCalls.isEmpty())
            assertFalse(state.writeBusy)
        }

    @Test
    fun stepsCloseWhenTheReloadedProfileIsNotActive() =
        runTest {
            val source = source()
            val state = profile(source)
            state.rights.requestAnonymize()
            state.rights.continueAnonymize()
            state.rights.confirmationWord = WORD

            source.profiles[id] = versionWith(GuestResponse.Status.MERGED)
            state.reload()
            runCurrent()

            assertEquals(AnonymizeStep.NONE, state.rights.anonymizeStep)
            assertFalse(state.rights.canConfirmAnonymize)
            assertFalse(state.rights.showAnonymize)
            state.rights.confirmAnonymize()
            runCurrent()
            assertTrue(source.anonymizeCalls.isEmpty())
        }

    @Test
    fun anonymizeReplacesTheVersionAndShowsTheAnonymizedProfile() =
        runTest {
            val source = source()
            val state = profile(source)
            assertTrue(state.canEdit)

            anonymize(state)

            assertEquals(listOf(id), source.anonymizeCalls)
            assertEquals(GuestResponse.Status.ANONYMIZED, state.version?.guest?.status)
            assertEquals("\"2\"", state.version?.etag)
            assertEquals(listOf(id), source.profileCalls, "releu o perfil com o ETag da resposta")
            assertEquals(ANONYMIZED_NOTICE, state.rights.notice)
            assertNull(state.rights.error)
            assertEquals(GuestText.ANONYMIZED, state.statusNotice)
            assertFalse(state.canEdit)
            assertFalse(state.rights.showAnonymize)
            assertTrue(state.rights.showExport)
            assertEquals(AnonymizeStep.NONE, state.rights.anonymizeStep)
            assertEquals("", state.rights.confirmationWord)
            assertTrue(state.saved, "a busca de quem abriu o perfil não será refeita")
            assertFalse(state.writeBusy)
            assertFalse(state.rights.anonymizing)
        }

    @Test
    fun anonymizeWithoutEtagRereadsTheProfile() =
        runTest {
            val source = source().apply { anonymizeWithoutEtag = true }
            val state = profile(source)

            anonymize(state)

            assertEquals(listOf(id, id), source.profileCalls)
            assertEquals(GuestResponse.Status.ANONYMIZED, state.version?.guest?.status)
            assertEquals("\"2\"", state.version?.etag)
            assertEquals(ANONYMIZED_NOTICE, state.rights.notice)
            assertFalse(state.writeBusy)
        }

    @Test
    fun everythingShownIsClearedAsInAReload() =
        runTest {
            val source = source()
            val stored = attachment(maria.id)
            source.attachmentLists[id] = mutableListOf(stored)
            source.contents[stored.fileId.toString()] = AttachmentContent(samplePng(), "image/png")
            source.numbers[maria.documents[0].id.toString()] = "12345678901"
            val state = profile(source, permissions = setOf(READ, MANAGE, RESTRICT, REVEAL, ATTACH_READ))
            state.selectTab(GuestTab.ATTACHMENTS)
            runCurrent()
            state.attachments.openAttachment(stored.fileId.toString())
            state.documents.reveal(maria.documents[0].id.toString())
            state.sensitive.chooseRaceColor(GuestText.RACE_COLORS[1])
            runCurrent()
            state.restriction.openRestrict()
            state.restriction.reason = "Motivo"
            runCurrent()
            assertNotNull(state.documents.revealed)
            assertNotNull(state.attachments.viewer)
            assertEquals(1, state.attachments.items.size)
            val consentReads = source.consentCalls.size
            val attachmentReads = source.attachmentCalls.size

            anonymize(state)

            assertNull(state.documents.revealed)
            assertEquals("", state.sensitive.raceColor)
            assertNull(state.attachments.viewer)
            assertTrue(state.attachments.items.isEmpty(), "a lista de anexos não foi relida")
            assertTrue(source.attachmentCalls.size > attachmentReads)
            assertTrue(source.consentCalls.size > consentReads, "os consentimentos não foram relidos")
            assertFalse(state.restriction.formOpen)
            assertEquals("", state.restriction.reason)
            assertNull(state.notice)
        }

    @Test
    fun activeStayShowsTheCatalogMessageAndChangesNothing() =
        runTest {
            val source = source()
            source.anonymizeFailures.addLast(ApiError.Problem(409, "GUEST_HAS_ACTIVE_STAY", null, emptyList()))
            val state = profile(source)

            anonymize(state)

            assertEquals(ACTIVE_STAY, state.rights.error)
            assertNull(state.rights.notice)
            assertEquals(plain, state.version)
            assertEquals(listOf(id), source.profileCalls, "releu o perfil sem necessidade")
            assertFalse(state.saved)
            assertFalse(state.writeBusy)
            assertEquals(AnonymizeStep.NONE, state.rights.anonymizeStep)
            assertTrue(state.rights.showAnonymize, "a ação some depois da recusa")
        }

    @Test
    fun approvalRequiredRunsTheApprovalAndRepeatsWithTheToken() =
        runTest {
            val source = source().apply { anonymizeNeedsApproval = true }
            val state = profile(source, approvals = anonymizeViaToken)

            anonymize(state)

            assertEquals(listOf(null, "token-1"), source.anonymizeTokens)
            assertEquals(GuestResponse.Status.ANONYMIZED, state.version?.guest?.status)
            assertEquals(ANONYMIZED_NOTICE, state.rights.notice)
            assertFalse(state.writeBusy)
        }

    @Test
    fun withoutApprovalsTheAnonymizationRunsWithoutApproval() =
        runTest {
            val source = source().apply { anonymizeNeedsApproval = true }
            val state = profile(source, approvals = null)

            anonymize(state)

            assertEquals(listOf<String?>(null), source.anonymizeTokens)
            assertEquals("Esta ação precisa da aprovação de um superior.", state.rights.error)
            assertEquals(plain, state.version)
            assertFalse(state.writeBusy)
        }

    @Test
    fun cancelledApprovalDoesNotAnonymizeAndReleasesTheLock() =
        runTest {
            val source = source().apply { anonymizeNeedsApproval = true }
            val cancelled = GuestApprovals(export = { null }, anonymize = { null })
            val state = profile(source, approvals = cancelled)

            anonymize(state)

            assertNull(state.rights.notice)
            assertNull(state.rights.error)
            assertEquals(plain, state.version)
            assertFalse(state.writeBusy)
            assertFalse(state.rights.anonymizing)
            assertFalse(state.saved)
            assertTrue(state.canEdit)
        }

    @Test
    fun pendingApprovalShowsTheMessageForTheAnonymization() =
        runTest {
            val busy = GuestApprovals(export = { null }, anonymize = { throw ApprovalPendingException() })
            val state = profile(source(), approvals = busy)

            anonymize(state)

            assertEquals(PENDING, state.rights.error)
            assertEquals(plain, state.version)
            assertFalse(state.writeBusy)
        }

    @Test
    fun anonymizeIsRefusedWhileEditIsOpen() =
        runTest {
            val source = source()
            val state = profile(source)
            state.startEdit()

            assertFalse(state.rights.anonymizeEnabled)
            state.rights.requestAnonymize()
            assertEquals(AnonymizeStep.NONE, state.rights.anonymizeStep)
            assertEquals("Conclua ou cancele a edição dos Dados.", state.rights.error)

            state.cancelEdit()
            state.rights.requestAnonymize()
            state.rights.continueAnonymize()
            state.rights.confirmationWord = WORD
            state.startEdit()
            state.rights.confirmAnonymize()
            runCurrent()

            assertTrue(source.anonymizeCalls.isEmpty(), "anonimizou com a edição aberta")
            assertEquals("Conclua ou cancele a edição dos Dados.", state.rights.error)
        }

    @Test
    fun editIsBlockedWhileAnonymizeIsInFlight() =
        runTest {
            val source = source().apply { anonymizeGate = CompletableDeferred() }
            val state = profile(source)

            anonymize(state)

            assertTrue(state.writeBusy && state.rights.anonymizing)
            assertFalse(state.canEdit)
            state.startEdit()
            assertNull(state.edit)
            assertFalse(state.rights.anonymizeEnabled)

            source.anonymizeGate?.complete(Unit)
            runCurrent()

            assertFalse(state.writeBusy)
            assertFalse(state.rights.anonymizing)
        }

    @Test
    fun profileDoesNotDismissWhileAnonymizeIsInFlight() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val source = source().apply { anonymizeGate = gate }
            val state = profile(source)

            anonymize(state)
            assertFalse(state.canDismiss)
            state.reload()
            assertEquals(listOf(id), source.profileCalls, "releu com a anonimização em voo")

            gate.complete(Unit)
            runCurrent()
            assertTrue(state.canDismiss)

            val approvalGate = CompletableDeferred<Unit>()
            val approvals =
                GuestApprovals(
                    export = { it.run(null) },
                    anonymize = {
                        approvalGate.await()
                        it.run("token-1")
                    },
                )
            val other = profile(source(), approvals = approvals)

            anonymize(other)

            assertFalse(other.canDismiss, "fechou com a aprovação aberta")
            assertTrue(other.writeBusy)

            approvalGate.complete(Unit)
            runCurrent()
            assertTrue(other.canDismiss)
        }

    @Test
    fun exportAndAnonymizeExcludeEachOther() =
        runTest {
            val source = source().apply { exportGate = CompletableDeferred() }
            val state = profile(source)

            export(state)
            assertTrue(state.rights.busy)
            assertFalse(state.rights.anonymizeEnabled)
            state.rights.requestAnonymize()
            assertEquals(AnonymizeStep.NONE, state.rights.anonymizeStep)
            assertEquals("Aguarde a outra gravação do perfil terminar.", state.rights.error)
            assertTrue(source.anonymizeCalls.isEmpty())

            val other = source().apply { anonymizeGate = CompletableDeferred() }
            val anonymizing = profile(other)

            anonymize(anonymizing)
            assertTrue(anonymizing.rights.anonymizing)
            assertFalse(anonymizing.rights.exportEnabled)
            export(anonymizing)
            assertTrue(other.exportCalls.isEmpty(), "exportou com a anonimização em voo")
            assertFalse(anonymizing.rights.warningOpen, "abriu o aviso com a anonimização em voo")
        }

    @Test
    fun unknownResultRereadsTheProfile() =
        runTest {
            val source = source()
            source.anonymizeFailures.addLast(ApiError.Network(IOException("caiu")))
            val state = profile(source)
            val gate = CompletableDeferred<Unit>()

            source.profiles[id] = versionWith(GuestResponse.Status.ANONYMIZED)
            source.profileGates.addLast(gate)
            anonymize(state)

            assertEquals(UNKNOWN_RESULT, state.rights.error)
            assertNull(state.rights.notice)
            assertTrue(state.writeBusy, "soltou a trava antes de reler")
            assertFalse(state.canDismiss)

            gate.complete(Unit)
            runCurrent()

            assertEquals(listOf(id, id), source.profileCalls)
            assertEquals(GuestResponse.Status.ANONYMIZED, state.version?.guest?.status)
            assertFalse(state.writeBusy)
            assertEquals(1, source.anonymizeCalls.size, "repetiu sozinha")
        }

    @Test
    fun serverErrorIsAnUnknownResultAndRereadsBeforeReleasingTheLock() =
        runTest {
            val source = source()
            source.anonymizeFailures.addLast(ApiError.Problem(503, "UNAVAILABLE", null, emptyList()))
            val state = profile(source)
            val gate = CompletableDeferred<Unit>()
            source.profileGates.addLast(gate)

            anonymize(state)

            assertEquals(UNKNOWN_RESULT, state.rights.error)
            assertTrue(state.writeBusy, "soltou a trava antes de reler")

            gate.complete(Unit)
            runCurrent()

            assertEquals(listOf(id, id), source.profileCalls)
            assertFalse(state.writeBusy)
            assertEquals(1, source.anonymizeCalls.size)
        }

    @Test
    fun unknownResultWithAFailedRereadAsksToReopen() =
        runTest {
            val source = source()
            source.anonymizeFailures.addLast(ApiError.Network(IOException("caiu")))
            val state = profile(source)
            source.profileFailure = ApiError.Network(IOException("caiu"))

            anonymize(state)

            assertEquals(UNKNOWN_RESULT, state.rights.error)
            assertEquals(GuestText.REREAD_FAILED, state.notice)
            assertFalse(state.writeBusy)
        }

    @Test
    fun conflictRereadsTheProfile() =
        runTest {
            for (code in listOf("GUEST_ANONYMIZED", "GUEST_ALREADY_MERGED")) {
                val source = source()
                source.anonymizeFailures.addLast(ApiError.Problem(409, code, null, emptyList()))
                val state = profile(source)
                val status =
                    if (code == "GUEST_ANONYMIZED") GuestResponse.Status.ANONYMIZED else GuestResponse.Status.MERGED
                source.profiles[id] = versionWith(status)

                anonymize(state)

                if (status == GuestResponse.Status.ANONYMIZED) {
                    assertNull(state.rights.error, "o erro ficou sobre um perfil anonimizado")
                    assertEquals(ANONYMIZED_NOTICE, state.rights.notice)
                } else {
                    assertEquals(ApiError.Problem(409, code, null, emptyList()).userMessage, state.rights.error)
                }
                assertEquals(listOf(id, id), source.profileCalls, "não releu o perfil em $code")
                assertEquals(status, state.version?.guest?.status)
                assertFalse(state.rights.showAnonymize)
                assertFalse(state.writeBusy)
            }
        }
}
