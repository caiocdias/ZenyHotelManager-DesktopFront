package com.zeny.desktop.app.rooms

import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.facade.OutOfOrderFilter
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.OutOfOrderResponse
import com.zeny.desktop.sdk.model.OutOfOrderResponse.Kind
import de.quati.kotlin.util.Option
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal const val OOO_READ = "rooms.outoforder.read"
internal const val OOS_MANAGE = "rooms.outofservice.manage"

internal val BLOCKS_AREA = setOf("rooms.status.read", OOO_READ)

internal val BLOCKS_ME = SessionUser(userId(1), "Ana Souza")

/** Imita o `ApprovalCoordinator`: tenta sem token e, no `APPROVAL_REQUIRED`, repete com token ou cancela (`null`). */
internal class BlockApprover(
    var cancel: Boolean = false,
) {
    var calls = 0

    suspend fun approve(action: ApprovableAction<OutOfOrderResponse>): ApiResponse<OutOfOrderResponse>? {
        calls++
        return try {
            action.run(null)
        } catch (_: ApiError.ApprovalRequired) {
            if (cancel) null else action.run("tok")
        }
    }
}

/** O estado da lista no `backgroundScope`, com os números das UHs 1 a 3 e a aba já aberta. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun TestScope.openBlocks(
    source: FakeRoomsSource,
    permissions: Set<String> = BLOCKS_AREA,
    approver: BlockApprover = BlockApprover(),
    numbers: Map<String, String> = mapOf(roomId(1) to "101", roomId(2) to "102", roomId(3) to "103"),
    onEdit: (OutOfOrderResponse) -> Unit = {},
): OutOfOrderListState =
    OutOfOrderListState(
        source,
        backgroundScope,
        permissions,
        AuthorNames(source, permissions, BLOCKS_ME),
        { numbers[it] },
        approver::approve,
        onEdit,
    ).also {
        it.open()
        runCurrent()
    }

private fun day(text: String) = BusinessDate(LocalDate.parse(text))

@OptIn(ExperimentalCoroutinesApi::class)
class OutOfOrderListStateTest {
    @Test
    fun tabIsOfferedOnlyWithOutOfOrderRead() =
        runTest {
            val source = FakeRoomsSource()
            source.blocks += blockPeriod(1)

            val without = openBlocks(source, setOf("rooms.status.read"))
            assertFalse(without.offered)
            assertEquals(0, source.blockPageCalls.size, "leu sem rooms.outoforder.read")
            assertEquals(emptyList(), without.lines)

            val state =
                OutOfOrderListState(
                    source,
                    backgroundScope,
                    BLOCKS_AREA,
                    AuthorNames(source, BLOCKS_AREA, BLOCKS_ME),
                    { null },
                    BlockApprover()::approve,
                )
            runCurrent()
            assertTrue(state.offered)
            assertEquals(0, source.blockPageCalls.size, "leu antes de a aba abrir")

            state.open()
            runCurrent()
            assertEquals(1, source.blockPageCalls.size)

            state.refresh()
            runCurrent()
            assertEquals(2, source.blockPageCalls.size)

            // Abrir a aba de novo relê.
            state.open()
            runCurrent()
            assertEquals(3, source.blockPageCalls.size)
        }

    @Test
    fun startsFromTheBusinessDayWithoutEndAndAllKinds() =
        runTest {
            val source = FakeRoomsSource()
            val state = openBlocks(source)

            assertEquals("12/11/2026", state.from)
            assertEquals("", state.to)
            assertNull(state.kind)
            val first: Pair<OutOfOrderFilter, String?> = OutOfOrderFilter(day("2026-11-12"), null, null) to null
            assertEquals(listOf(first), source.blockPageCalls.toList())
        }

    @Test
    fun linesShowRoomKindPeriodReasonResponsibleSituationAndAuthor() =
        runTest {
            val source = FakeRoomsSource()
            source.names = userNamesOf(userId(7) to "Bruno Reis")
            source.blocks +=
                listOf(
                    blockPeriod(1, roomId(1), startsOn = "2026-11-10", endsOn = "2026-11-12", openedBy = userId(1)),
                    blockPeriod(2, roomId(2), Kind.OUT_OF_SERVICE, "2026-11-13", "2026-11-15", openedBy = userId(7)),
                    blockPeriod(3, roomId(3), startsOn = "2026-11-08", endsOn = "2026-11-20")
                        .copy(releasedOn = Option.Some("2026-11-11")),
                    blockPeriod(4, roomId(1), startsOn = "2026-11-01", endsOn = "2026-11-11"),
                    blockPeriod(5, roomId(9), reason = "Pintura", responsible = "Equipe B"),
                )

            val state = openBlocks(source, BLOCKS_AREA + "iam.users.read")
            val lines = state.lines

            assertEquals(listOf("UH 101", "UH 102", "UH 103", "UH 101", "UH"), lines.map { it.room })
            assertEquals(
                listOf("Fora de ordem", "Fora de serviço", "Fora de ordem", "Fora de ordem", "Fora de ordem"),
                lines.map { it.kind },
            )
            assertEquals("10/11/2026 a 12/11/2026", lines[0].dates)
            assertEquals("13/11/2026 a 15/11/2026", lines[1].dates)
            assertEquals(listOf("Vazamento no banheiro", "Pintura"), listOf(lines[0].reason, lines[4].reason))
            assertEquals(listOf("Carlos Lima", "Equipe B"), listOf(lines[0].responsible, lines[4].responsible))
            assertEquals(
                listOf("Em vigor", "Agendado", "Liberado em 11/11/2026", "Encerrado", "Em vigor"),
                lines.map { it.situation },
            )
            assertEquals(
                listOf("Ana Souza", "Bruno Reis", "Sistema", "Sistema", "Sistema"),
                lines.map { it.author },
            )
            assertFalse(lines.any { roomId(9) in it.room }, "o id da UH apareceu")
            assertFalse(lines.any { "Vazamento" in it.toString() || "Carlos" in it.toString() })
            assertFalse("Vazamento" in state.toString() || "Carlos" in state.toString())
            assertFalse(state.empty)
            assertNull(state.error)
        }

    @Test
    fun actionsFollowTheSituationAndThePermissions() =
        runTest {
            val source = FakeRoomsSource()
            source.blocks +=
                listOf(
                    blockPeriod(1, startsOn = "2026-11-10", endsOn = "2026-11-14"),
                    blockPeriod(2, startsOn = "2026-11-13", endsOn = "2026-11-14"),
                    blockPeriod(3, startsOn = "2026-11-08", endsOn = "2026-11-14", releasedOn = "2026-11-11"),
                    blockPeriod(4, startsOn = "2026-11-01", endsOn = "2026-11-11"),
                    blockPeriod(5, kind = Kind.OUT_OF_SERVICE),
                )
            val edited = mutableListOf<OutOfOrderResponse>()

            val reader = openBlocks(source, onEdit = { edited += it })
            assertEquals(listOf(true, true, false, false, false), reader.lines.map { it.canEdit })
            assertEquals(listOf(true, true, false, false, false), reader.lines.map { it.canRelease })

            val manager = openBlocks(source, BLOCKS_AREA + OOS_MANAGE, onEdit = { edited += it })
            assertEquals(listOf(true, true, false, false, true), manager.lines.map { it.canEdit })
            assertEquals(listOf(true, true, false, false, true), manager.lines.map { it.canRelease })

            reader.edit(source.blocks[0])
            reader.edit(source.blocks[2])
            reader.edit(source.blocks[4])
            manager.edit(source.blocks[4])
            assertEquals(listOf(periodId(1), periodId(5)), edited.map { it.id.toString() })

            // Fora das ações oferecidas, "Liberar" não pede confirmação nem envia.
            reader.release(source.blocks[3])
            reader.release(source.blocks[4])
            assertNull(reader.confirmation)
            assertEquals(0, source.blockRuns.size)
        }

    @Test
    fun filtersAreCheckedAndStaleResponsesDiscarded() =
        runTest {
            val source = FakeRoomsSource()
            source.blockPageSize = 2
            source.blocks += (1..3).map { blockPeriod(it) }
            val state = openBlocks(source)
            assertEquals(2, state.lines.size)
            assertTrue(state.hasMore)

            // "Carregar mais" segue o filtro das linhas mostradas e não repete linhas.
            state.loadMore()
            runCurrent()
            assertEquals(listOf(periodId(1), periodId(2), periodId(3)), state.lines.map { it.period.id.toString() })
            assertFalse(state.hasMore)
            assertEquals("2", source.blockPageCalls.last().second)

            // Data inválida e intervalo invertido ficam no campo, sem ir à rede.
            val calls = source.blockPageCalls.size
            state.from = "31/02/2026"
            state.refresh()
            assertEquals("Data inválida. Use dd/mm/aaaa.", state.fromError)
            state.from = "20/11/2026"
            state.to = "19/11/2026"
            state.refresh()
            assertNull(state.fromError)
            assertEquals(TO_BEFORE_FROM, state.toError)
            state.to = "2026-11-30"
            state.refresh()
            assertEquals("Data inválida. Use dd/mm/aaaa.", state.toError)
            runCurrent()
            assertEquals(calls, source.blockPageCalls.size)
            assertEquals(3, state.lines.size)

            // O filtro válido vai inteiro.
            state.to = "25/11/2026"
            state.selectKind(BlockKind.OUT_OF_SERVICE)
            runCurrent()
            assertNull(state.toError)
            assertEquals(
                OutOfOrderFilter(day("2026-11-20"), day("2026-11-25"), BlockKind.OUT_OF_SERVICE) to null,
                source.blockPageCalls.last(),
            )

            // A resposta de um filtro antigo, que chega depois da do novo, é descartada.
            source.holdBlockPages = true
            source.blocks.clear()
            source.blocks += blockPeriod(7)
            state.selectKind(BlockKind.OUT_OF_ORDER)
            runCurrent()
            source.blocks.clear()
            source.blocks += blockPeriod(8)
            state.selectKind(null)
            runCurrent()
            source.heldBlockPages[1].complete(Unit)
            runCurrent()
            source.heldBlockPages[0].complete(Unit)
            runCurrent()
            assertEquals(listOf(periodId(8)), state.lines.map { it.period.id.toString() })
            assertFalse(state.loading)
        }

    @Test
    fun workOrderPeriodIsListedAndReleasable() =
        runTest {
            val source = FakeRoomsSource()
            source.blocks += blockPeriod(1, reason = "OS 12", responsible = "Equipe de manutenção", openedBy = null)
            val approver = BlockApprover()
            val state = openBlocks(source, approver = approver)

            val line = state.lines.single()
            assertEquals("OS 12", line.reason)
            assertEquals("Sistema", line.author)
            assertEquals("Em vigor", line.situation)
            assertTrue(line.canRelease)

            state.release(line.period)
            state.confirmRelease()
            runCurrent()

            assertEquals(listOf(BlockRun("release", periodId(1), null)), source.blockRuns)
            assertEquals("Liberado em 12/11/2026", state.lines.single().situation)
        }

    @Test
    fun emptyShowsTheNoticeAndFailureOffersRetry() =
        runTest {
            val source = FakeRoomsSource()
            val state = openBlocks(source)
            assertTrue(state.empty)

            source.blockPageError = incompatibleResponse()
            state.refresh()
            runCurrent()
            assertFalse(state.empty)
            assertTrue(state.error is ApiError.IncompatibleResponse)

            source.blockPageError = null
            source.blocks += blockPeriod(1)
            state.refresh()
            runCurrent()
            assertNull(state.error)
            assertEquals(1, state.lines.size)
        }

    @Test
    fun badDateFromTheServerIsAnIncompatibleResponse() =
        runTest {
            val source = FakeRoomsSource()
            source.blocks += blockPeriod(1, startsOn = "12/11/2026")
            val state = openBlocks(source)

            assertTrue(state.error is ApiError.IncompatibleResponse)
            assertEquals(emptyList(), state.lines)
            val cause = state.error?.cause?.message
            assertFalse("12/11/2026" in cause.orEmpty())
        }

    @Test
    fun businessDayFailureShowsTheErrorAndRetryReadsAgain() =
        runTest {
            val source = FakeRoomsSource()
            source.businessDayError = ApiError.Network(RuntimeException("sem rede"))
            val state = openBlocks(source)
            assertTrue(state.error is ApiError.Network)
            assertEquals(0, source.blockPageCalls.size)

            source.businessDayError = null
            state.refresh()
            runCurrent()
            assertNull(state.error)
            assertEquals("12/11/2026", state.from)
            assertEquals(1, source.blockPageCalls.size)
        }

    @Test
    fun closeCancelsTheReadInFlight() =
        runTest {
            val source = FakeRoomsSource()
            source.holdBlockPages = true
            val state = openBlocks(source)
            state.close()
            source.blocks += blockPeriod(1)
            source.heldBlockPages.forEach { it.complete(Unit) }
            runCurrent()

            assertEquals(emptyList(), state.lines)
            state.refresh()
            runCurrent()
            assertEquals(1, source.blockPageCalls.size)
        }
}
