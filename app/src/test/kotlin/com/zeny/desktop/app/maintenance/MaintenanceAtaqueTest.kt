package com.zeny.desktop.app.maintenance

import com.zeny.desktop.app.guests.GuestFileTools
import com.zeny.desktop.app.guests.samplePng
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.design.pdf.OpenFileChooser
import kotlinx.coroutines.CompletableDeferred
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private class OneChooser : OpenFileChooser {
    val answers = ArrayDeque<Path?>()

    override fun choose(extensions: Set<String>): Path? = answers.removeFirstOrNull()
}

/**
 * Ataque do testador de etapa (M6 E12) à área Manutenção: o anexo escolhido enquanto a ordem relê, o `412` depois da
 * aprovação do cancelamento e o texto livre digitado fora de todo `toString`. Só dados fictícios.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MaintenanceAtaqueTest {
    private val source = FakeMaintenanceSource()
    private val chooser = OneChooser()
    private val folder: Path = createTempDirectory("anexos-os-ataque")

    @AfterTest
    fun tearDown() {
        folder.toFile().deleteRecursively()
    }

    private fun TestScope.detail(
        status: String = "OPEN",
        approve: ApproveWorkOrder = { it.run(null) },
    ): WorkOrderDetailState {
        source.orders[WO_A] = versionOf(workOrder(status = status))
        val dispatcher = StandardTestDispatcher(testScheduler)
        val tools = GuestFileTools(chooser, { null }, dispatcher, dispatcher)
        return WorkOrderDetailState(
            source,
            backgroundScope,
            MT_MANAGER,
            WO_A,
            WorkOrderLabels(),
            AuthorNames(source, MT_MANAGER, null),
            approve,
            tools,
        ) {}.also { runCurrent() }
    }

    @Test
    fun fileChosenWhileTheOrderRereadsIsSentOrReportedNeverSilentlyDropped() =
        runTest {
            val state = detail()
            val attachments = state.attachments
            chooser.answers.addLast(folder.resolve("foto.png").also { it.writeBytes(samplePng()) })
            assertTrue(attachments.canAttach)

            // "Anexar arquivo" e, antes de o arquivo ser lido, a ordem relê (por exemplo, um 412 de outra escrita).
            attachments.upload()
            val reread = CompletableDeferred<Unit>()
            source.gates["workOrder"] = reread
            state.reload()
            runCurrent()
            reread.complete(Unit)
            runCurrent()

            assertNotNull(state.version, "a releitura terminou")
            val reported = attachments.error != null || state.notice != null
            assertTrue(
                source.uploads.size == 1 || reported,
                "o arquivo escolhido sumiu sem envio nem aviso (uploads=${source.uploads.size}, " +
                    "canRetry=${attachments.canRetry})",
            )
        }

    @Test
    fun staleAfterTheApprovedCancelRereadsAndKeepsTheReason() =
        runTest {
            var approvals = 0
            val state =
                detail { action ->
                    approvals++
                    action.run("tok-gerente")
                }
            state.perform(WorkOrderAction.CANCEL)
            state.cancelReason = REASON
            source.fail("cancel:$REASON", ApiError.PreconditionFailed(null))
            state.confirm()
            runCurrent()

            assertEquals(1, approvals)
            assertEquals(MaintenanceText.STALE, state.notice)
            assertEquals(REASON, state.cancelReason, "o motivo digitado se perdeu no 412")
            assertEquals("OPEN", state.version?.order?.status, "a ordem não foi relida")
            assertEquals(listOf("cancel:$REASON:v1"), source.writes, "a escrita repetiu sozinha")
        }

    @Test
    fun typedFreeTextNeverAppearsInAnyToStringOfTheArea() =
        runTest {
            val secret = "SIGILO"
            val state = detail(status = "IN_PROGRESS")
            state.holdReason = "Motivo $secret"
            state.cancelReason = "Cancelar $secret"
            state.completionNotes = "Notas $secret"
            state.noteText = "Observação $secret"
            state.laborCost = "12,50"
            state.perform(WorkOrderAction.COMPLETE)
            val edit = assertNotNull(state.edit)
            edit.open()
            edit.description = "Descrição $secret"
            edit.thirdPartyName = "Terceiro $secret"
            val list =
                WorkOrdersState(source, backgroundScope, MT_MANAGER, AuthorNames(source, MT_MANAGER, null)) {
                    it.run(null)
                }
            runCurrent()
            list.form?.let { form ->
                form.open()
                form.description = "Abertura $secret"
            }

            val texts =
                listOf(
                    state.toString(),
                    state.view.toString(),
                    state.view?.notes.toString(),
                    edit.toString(),
                    state.block.toString(),
                    state.attachments.toString(),
                    list.toString(),
                    list.form.toString(),
                    list.items.toString(),
                    state.version.toString(),
                )
            for (text in texts) {
                assertFalse(text.contains(secret), "texto livre no toString: $text")
                assertFalse(text.contains(LEAK), "descrição lida no toString: $text")
            }
        }
}
