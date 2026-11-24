package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AttachmentContent
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.design.pdf.SaveLocationChooser
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.IOException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val RESTRICT = "guests.restrictions.manage"
private const val REVEAL = "guests.documents.reveal"
private const val ATTACH_READ = "guests.attachments.read"
private const val WORD = "ANONIMIZAR"
private const val SAVE_ERROR = "Não foi possível salvar o arquivo."

/** Um despachante de E/S que segura os blocos até o teste soltá-los (a gravação "em voo"). */
private class HeldIoDispatcher : CoroutineDispatcher() {
    private val held = ArrayDeque<Pair<kotlin.coroutines.CoroutineContext, Runnable>>()

    override fun dispatch(
        context: kotlin.coroutines.CoroutineContext,
        block: Runnable,
    ) {
        held.addLast(context to block)
    }

    fun release() {
        while (held.isNotEmpty()) held.removeFirst().second.run()
    }
}

/** Ataque da etapa E03: fechamento, cancelamento e destinos ruins da exportação; releitura e erros da anonimização. */
@Suppress("LargeClass") // um teste por lacuna apontada nas revisões
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
class GuestRightsAtaqueTest {
    private val folder: Path = createTempDirectory("direitos-ataque")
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

    @AfterTest
    fun tearDown() {
        folder.toFile().walkBottomUp().forEach { it.setWritable(true) }
        folder.deleteRecursively()
    }

    private fun source() = FakeGuestSource().apply { profiles[id] = plain }

    private fun TestScope.tools(
        chooser: SaveLocationChooser = this@GuestRightsAtaqueTest.chooser,
        io: CoroutineDispatcher = StandardTestDispatcher(testScheduler),
    ) = GuestFileTools({ null }, { null }, io, StandardTestDispatcher(testScheduler), chooser)

    private fun TestScope.profile(
        source: FakeGuestSource,
        files: GuestFileTools? = tools(),
        approvals: GuestApprovals? = direct,
        scope: CoroutineScope = backgroundScope,
        permissions: Set<String> = setOf(READ, MANAGE, RESTRICT),
    ): GuestProfileState = GuestProfileState(source, id, permissions, scope, files, approvals).also { runCurrent() }

    private fun TestScope.export(
        profile: GuestProfileState,
        target: Path? = folder.resolve("saida.json"),
    ) {
        chosen.addLast(target)
        profile.rights.requestExport()
        profile.rights.confirmWarning()
        runCurrent()
    }

    private fun TestScope.anonymize(profile: GuestProfileState) {
        profile.rights.requestAnonymize()
        profile.rights.continueAnonymize()
        profile.rights.confirmationWord = WORD
        profile.rights.confirmAnonymize()
        runCurrent()
    }

    private fun anonymizedVersion() = GuestVersion(maria.copy(status = GuestResponse.Status.ANONYMIZED), "\"9\"")

    // ---- Task 3: resultado desconhecido ou 409 em que a releitura volta ANONYMIZED ----

    private fun TestScope.unknownThenAnonymized(failure: ApiError): Pair<GuestProfileState, FakeGuestSource> {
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
        assertNotNull(state.documents.revealed)
        assertNotNull(state.attachments.viewer)
        source.anonymizeFailures.addLast(failure)
        // o servidor anonimizou de fato: a releitura traz o perfil ANONYMIZED e os anexos apagados
        source.profiles[id] = anonymizedVersion()
        source.attachmentLists[id]?.clear()
        anonymize(state)
        return state to source
    }

    @Test
    fun unknownResultThatTurnedOutAnonymizedClearsTheScreenAsInSuccess() =
        runTest {
            val (state, _) = unknownThenAnonymized(ApiError.Network(IOException("caiu")))

            assertEquals(GuestResponse.Status.ANONYMIZED, state.version?.guest?.status)
            assertNull(state.documents.revealed, "documento revelado ficou na tela de um perfil anonimizado")
            assertEquals("", state.sensitive.raceColor, "escolha sensível ficou")
            assertNull(state.attachments.viewer, "visualizador de anexo ficou aberto")
            assertTrue(state.attachments.items.isEmpty(), "lista de anexos velha ficou")
        }

    @Test
    fun conflictThatTurnedOutAnonymizedClearsTheScreenAsInSuccess() =
        runTest {
            val failure = ApiError.Problem(409, "GUEST_ANONYMIZED", null, emptyList())
            val (state, _) = unknownThenAnonymized(failure)

            assertEquals(GuestResponse.Status.ANONYMIZED, state.version?.guest?.status)
            assertNull(state.documents.revealed, "documento revelado ficou na tela de um perfil anonimizado")
            assertEquals("", state.sensitive.raceColor)
            assertNull(state.attachments.viewer)
            assertTrue(state.attachments.items.isEmpty())
        }

    @Test
    fun unknownResultThatTurnedOutAnonymizedRefreshesTheOpenersSearchOnClose() =
        runTest {
            val (state, _) = unknownThenAnonymized(ApiError.Network(IOException("caiu")))

            assertEquals(GuestResponse.Status.ANONYMIZED, state.version?.guest?.status)
            assertTrue(state.saved, "a busca de quem abriu o perfil mostra o nome antigo (onClosedAfterSave)")
        }

    // ---- Task 3: erros tipados na anonimização ----

    @Test
    fun preconditionFailedAndSessionEndedReleaseTheLockWithoutRepeating() =
        runTest {
            val failures = listOf(ApiError.PreconditionFailed(null), ApiError.SessionEnded("AUTH_EXPIRED"))
            for (failure in failures) {
                val source = source()
                source.anonymizeFailures.addLast(failure)
                val state = profile(source)

                anonymize(state)

                assertEquals(failure.userMessage, state.rights.error, "$failure")
                assertFalse(state.writeBusy, "$failure: trava presa")
                assertFalse(state.rights.anonymizing, "$failure")
                assertEquals(1, source.anonymizeCalls.size, "$failure: repetiu sozinha")
                assertEquals(1, source.anonymizeTokens.size, "$failure")
                assertNull(state.rights.notice)
                assertEquals(GuestResponse.Status.ACTIVE, state.version?.guest?.status)
                assertEquals("\"1\"", state.version?.etag)
            }
        }

    @Test
    fun doubleConfirmClickCallsTheServerOnce() =
        runTest {
            val source = source().apply { anonymizeGate = CompletableDeferred() }
            val state = profile(source)

            state.rights.requestAnonymize()
            state.rights.continueAnonymize()
            state.rights.confirmationWord = WORD
            state.rights.confirmAnonymize()
            state.rights.confirmAnonymize()
            runCurrent()

            assertEquals(1, source.anonymizeCalls.size)
        }

    @Test
    fun closingWithTheAnonymizeCallInFlightReleasesTheLock() =
        runTest {
            val source = source().apply { anonymizeGate = CompletableDeferred() }
            val state = profile(source)
            anonymize(state)
            assertTrue(state.writeBusy)

            state.close()
            runCurrent()

            assertFalse(state.writeBusy, "trava presa depois de fechar com a chamada em voo")
            assertFalse(state.rights.anonymizing)
        }

    @Test
    fun closingWithTheAnonymizeApprovalOpenReleasesTheLock() =
        runTest {
            val approvalGate = CompletableDeferred<Unit>()
            val approvals =
                GuestApprovals(
                    export = { it.run(null) },
                    anonymize = {
                        approvalGate.await()
                        it.run("token-1")
                    },
                )
            val source = source()
            val state = profile(source, approvals = approvals)
            anonymize(state)
            assertTrue(state.writeBusy)

            state.close()
            runCurrent()

            assertFalse(state.writeBusy, "trava presa depois de fechar com a aprovação aberta")
            assertTrue(source.anonymizeTokens.isEmpty(), "chamou o servidor depois de fechado")
        }

    @Test
    fun cancellingTheScopeWithTheAnonymizeInFlightReleasesTheLockAndKeepsTheVersion() =
        runTest {
            val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
            val source = source().apply { anonymizeGate = CompletableDeferred() }
            val state = profile(source, scope = scope)
            anonymize(state)

            scope.cancel()
            runCurrent()

            assertFalse(state.writeBusy)
            assertEquals("\"1\"", state.version?.etag)
        }

    // ---- Task 2: fechar o perfil, cancelar e destinos ruins na exportação ----

    @Test
    fun closingWithTheChooserOpenNeitherTakesTheLockNorCallsTheServer() =
        runTest {
            val source = source()
            lateinit var state: GuestProfileState
            val closing =
                SaveLocationChooser {
                    state.close()
                    folder.resolve("saida.json")
                }
            state = profile(source, files = tools(chooser = closing))

            state.rights.requestExport()
            state.rights.confirmWarning()
            runCurrent()

            assertTrue(source.exportCalls.isEmpty(), "chamou o servidor depois de fechado")
            assertFalse(state.writeBusy, "reservou a trava depois de fechado")
            assertTrue(folder.listDirectoryEntries().isEmpty())
        }

    @Test
    fun closingWhileTheExportCallIsInFlightReleasesTheLockAndWritesNothing() =
        runTest {
            val source = source().apply { exportGate = CompletableDeferred() }
            val state = profile(source)
            export(state)
            assertTrue(state.writeBusy)

            state.close()
            runCurrent()

            assertFalse(state.writeBusy, "trava presa")
            assertFalse(state.rights.busy)
            assertTrue(folder.listDirectoryEntries().isEmpty(), "gravou depois de fechado")
        }

    @Test
    fun closingDuringTheWriteReleasesTheLockAndShowsNothingAfterwards() =
        runTest {
            val held = HeldIoDispatcher()
            val source = source()
            val state = profile(source, files = tools(io = held))

            export(state)
            assertEquals(1, source.exportCalls.size)
            assertTrue(state.writeBusy, "a gravação ainda não rodou")

            state.close()
            runCurrent()
            held.release()
            runCurrent()

            assertFalse(state.writeBusy, "trava presa depois de fechar durante a gravação")
            assertNull(state.rights.notice)
        }

    @Test
    fun cancellingTheScopeWithTheExportInFlightReleasesTheLockAndWritesNothing() =
        runTest {
            val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
            val source = source().apply { exportGate = CompletableDeferred() }
            val state = profile(source, scope = scope)
            export(state)
            assertTrue(state.writeBusy)

            scope.cancel()
            runCurrent()

            assertFalse(state.writeBusy)
            assertTrue(folder.listDirectoryEntries().isEmpty())
        }

    @Test
    fun aDirectoryAsDestinationShowsTheSaveErrorAndKeepsTheDirectory() =
        runTest {
            val target = folder.resolve("pasta")
            Files.createDirectory(target)
            Files.write(target.resolve("dentro.txt"), "meu".toByteArray())
            val state = profile(source())

            export(state, target)

            assertEquals(SAVE_ERROR, state.rights.error)
            assertFalse(target.toString() in state.rights.error.orEmpty())
            assertTrue(target.isDirectory(), "apagou o diretório escolhido como destino")
            assertEquals("meu", Files.readString(target.resolve("dentro.txt")))
            assertFalse(state.writeBusy)
            assertNull(state.rights.notice)
        }

    @Test
    fun aParentWithoutWritePermissionShowsTheSaveErrorAndLeavesNothing() =
        runTest {
            assumeTrue("posix" in FileSystems.getDefault().supportedFileAttributeViews(), "sem POSIX")
            val parent = folder.resolve("sem-permissao")
            Files.createDirectory(parent)
            Files.setPosixFilePermissions(parent, PosixFilePermissions.fromString("r-xr-xr-x"))
            assumeTrue(!Files.isWritable(parent), "gravável (root?)")
            val state = profile(source())

            export(state, parent.resolve("saida.json"))

            assertEquals(SAVE_ERROR, state.rights.error)
            assertTrue(parent.listDirectoryEntries().isEmpty())
            assertFalse(state.writeBusy)
        }

    @Test
    fun secondClicksWithTheWarningOpenDoNotExportTwice() =
        runTest {
            val source = source()
            val state = profile(source)
            chosen.addLast(folder.resolve("a.json"))
            chosen.addLast(folder.resolve("b.json"))

            state.rights.requestExport()
            state.rights.requestExport()
            state.rights.confirmWarning()
            state.rights.confirmWarning()
            runCurrent()

            assertEquals(1, suggestions.size, "abriu o seletor duas vezes")
            assertEquals(1, source.exportCalls.size, "exportou duas vezes")
            assertEquals(listOf("a.json"), folder.listDirectoryEntries().map { it.fileName.toString() })
        }
}
