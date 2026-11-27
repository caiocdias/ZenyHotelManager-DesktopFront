package com.zeny.desktop.app.rooms

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.sdk.model.OutOfOrderResponse.ReturnStatus
import de.quati.kotlin.util.Option
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A liberação na lista: a confirmação, a aprovação quando o servidor a pede e as falhas. */
@OptIn(ExperimentalCoroutinesApi::class)
class OutOfOrderReleaseTest {
    private fun approvalRequired() =
        ApiError.ApprovalRequired("rooms.out-of-order.release", "rooms.outoforder.manage", "room", null, null)

    private fun source() =
        FakeRoomsSource().apply {
            blocks += blockPeriod(1, roomId(1), returnStatus = ReturnStatus.CLEAN)
            blocks += blockPeriod(2, roomId(9), startsOn = "2026-11-13", endsOn = "2026-11-14")
        }

    @Test
    fun releaseAsksForConfirmation() =
        runTest {
            val source = source().apply { blockRequiresApproval = approvalRequired() }
            val approver = BlockApprover()
            val state = openBlocks(source, approver = approver)
            val reads = source.blockPageCalls.size

            state.release(state.lines[0].period)
            assertEquals(
                "Liberar o bloqueio da UH 101? Se ele estiver em vigor, a UH volta a Limpa.",
                state.confirmation,
            )
            runCurrent()
            assertEquals(0, source.blockRuns.size, "liberou antes da confirmação")

            state.confirmRelease()
            runCurrent()

            assertNull(state.confirmation)
            assertEquals(
                listOf(BlockRun("release", periodId(1), null), BlockRun("release", periodId(1), "tok")),
                source.blockRuns,
            )
            assertEquals(listOf(roomId(1) to periodId(1)), source.releaseCalls)
            assertEquals(reads + 1, source.blockPageCalls.size, "a lista não se refez")
            assertEquals("Liberado em 12/11/2026", state.lines[0].situation)
            assertFalse(state.writing)
            assertNull(state.message)

            // A UH sem número aparece só como "UH", nunca pelo id.
            state.release(state.lines[1].period)
            assertEquals("Liberar o bloqueio da UH? Se ele estiver em vigor, a UH volta a Suja.", state.confirmation)
            state.cancelRelease()
            assertNull(state.confirmation)
            runCurrent()
            assertEquals(2, source.blockRuns.size)
        }

    @Test
    fun cancelledReleaseApprovalSendsNothing() =
        runTest {
            val source = source().apply { blockRequiresApproval = approvalRequired() }
            val approver = BlockApprover(cancel = true)
            val state = openBlocks(source, approver = approver)
            val reads = source.blockPageCalls.size

            state.release(state.lines[0].period)
            state.confirmRelease()
            runCurrent()

            assertEquals(1, approver.calls)
            assertEquals(listOf(BlockRun("release", periodId(1), null)), source.blockRuns, "repetiu sem o token")
            assertNull(source.blocks[0].releasedOn.let { (it as? Option.Some)?.value })
            assertEquals(reads, source.blockPageCalls.size)
            assertNull(state.message)
            assertNull(state.confirmation)
            assertFalse(state.writing)
            assertEquals("Em vigor", state.lines[0].situation)
            assertTrue(state.lines[0].canRelease)
        }

    @Test
    fun unknownReleaseResultWarnsAndRefreshes() =
        runTest {
            val source = source().apply { blockOutcomes += ApiError.Network(IOException("caiu")) }
            val state = openBlocks(source)
            val reads = source.blockPageCalls.size

            state.release(state.lines[0].period)
            state.confirmRelease()
            runCurrent()

            assertEquals("Não foi possível confirmar a alteração.", state.message)
            assertEquals(1, source.blockRuns.size, "repetiu sozinho")
            assertEquals(reads + 1, source.blockPageCalls.size)
        }

    @Test
    fun forbiddenReleaseShowsTheCatalogMessage() =
        runTest {
            val forbidden = ApiError.Problem(403, "PERMISSION_DENIED", "Forbidden", emptyList())
            val source = source().apply { blockOutcomes += forbidden }
            val state = openBlocks(source)

            state.release(state.lines[0].period)
            state.confirmRelease()
            runCurrent()

            assertEquals("Você não tem permissão para esta ação.", state.message)
            assertEquals(forbidden.userMessage, state.message)
            assertEquals("Em vigor", state.lines[0].situation)

            // O período que sumiu mostra a mensagem e refaz a lista.
            val reads = source.blockPageCalls.size
            source.blockOutcomes += ApiError.Problem(404, "OUT_OF_ORDER_NOT_FOUND", null, emptyList())
            state.release(state.lines[0].period)
            state.confirmRelease()
            runCurrent()
            assertEquals("O bloqueio de manutenção não foi encontrado.", state.message)
            assertEquals(reads + 1, source.blockPageCalls.size)
        }

    @Test
    fun noDoubleReleaseWhileWriting() =
        runTest {
            val source = source().apply { holdBlockWrites = true }
            val state = openBlocks(source)

            state.release(state.lines[0].period)
            state.confirmRelease()
            state.confirmRelease()
            runCurrent()
            assertTrue(state.writing)
            state.release(state.lines[0].period)
            assertNull(state.confirmation, "pediu outra confirmação durante a escrita")
            state.confirmRelease()
            runCurrent()

            assertEquals(1, source.blockRuns.size)
            source.heldBlockWrites.forEach { it.complete(Unit) }
            runCurrent()
            assertFalse(state.writing)
            assertEquals(1, source.releaseCalls.size)
        }

    @Test
    fun messageIsClearedOnRefreshFilterChangeAndReopening() =
        runTest {
            val forbidden = ApiError.Problem(403, "PERMISSION_DENIED", "Forbidden", emptyList())
            val source = source()
            val state = openBlocks(source)

            fun failRelease() {
                source.blockOutcomes += forbidden
                state.release(state.lines[0].period)
                state.confirmRelease()
                runCurrent()
                assertEquals(forbidden.userMessage, state.message)
            }

            failRelease()
            state.refresh()
            assertNull(state.message, "\"Atualizar\" manteve a mensagem")
            runCurrent()

            failRelease()
            state.selectKind(BlockKind.OUT_OF_ORDER)
            assertNull(state.message, "a troca de filtro manteve a mensagem")
            runCurrent()

            failRelease()
            state.open()
            assertNull(state.message, "abrir a aba manteve a mensagem")
            runCurrent()
            assertNull(state.message)
        }
}
