package com.zeny.desktop.app.rooms

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.facade.OutOfOrderFilter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

private const val RELEASED_TEXT = "O bloqueio de manutenção já foi liberado."

/** O formulário e a lista ligados como no `HousekeepingArea`: o fim do formulário refaz a lista, que tira o aviso. */
private class Area(
    val form: OutOfOrderFormState,
    val list: OutOfOrderListState,
)

@OptIn(ExperimentalCoroutinesApi::class)
private fun TestScope.area(source: FakeRoomsSource): Area {
    val numbers = mapOf(roomId(1) to "101", roomId(2) to "102")
    val approver = BlockApprover()
    lateinit var list: OutOfOrderListState
    val form =
        OutOfOrderFormState(source, backgroundScope, BLOCKS_AREA, { numbers[it] }, approver::approve) { list.reload() }
    list =
        OutOfOrderListState(
            source,
            backgroundScope,
            BLOCKS_AREA,
            AuthorNames(source, BLOCKS_AREA, BLOCKS_ME),
            { numbers[it] },
            approver::approve,
            form::edit,
            form::dismissNotice,
        )
    return Area(form, list)
}

/** Fecha o formulário de edição da primeira linha com o `422 OUT_OF_ORDER_RELEASED`: fica o aviso. */
@OptIn(ExperimentalCoroutinesApi::class)
private fun TestScope.closeWithTheReleasedNotice(
    source: FakeRoomsSource,
    area: Area,
) {
    area.list.edit(area.list.lines[0].period)
    runCurrent()
    source.blockOutcomes += ApiError.Problem(422, "OUT_OF_ORDER_RELEASED", null, emptyList())
    area.form.save()
    runCurrent()
    assertFalse(area.form.visible)
    assertEquals(RELEASED_TEXT, area.form.message)
}

@OptIn(ExperimentalCoroutinesApi::class)
class OutOfOrderFormListTest {
    private fun source() =
        FakeRoomsSource().apply {
            blocks += blockPeriod(1, roomId(1))
            blocks += blockPeriod(2, roomId(2))
        }

    @Test
    fun formNoticeLeavesOnRefreshFilterReopeningAndRelease() =
        runTest {
            val source = source()
            val area = area(source)
            area.list.open()
            runCurrent()

            closeWithTheReleasedNotice(source, area)
            area.list.refresh()
            assertNull(area.form.message, "\"Atualizar\" manteve o aviso")
            runCurrent()

            closeWithTheReleasedNotice(source, area)
            area.list.selectKind(BlockKind.OUT_OF_ORDER)
            assertNull(area.form.message, "a troca de filtro manteve o aviso")
            runCurrent()

            closeWithTheReleasedNotice(source, area)
            area.list.open()
            assertNull(area.form.message, "abrir a aba manteve o aviso")
            runCurrent()

            closeWithTheReleasedNotice(source, area)
            area.list.release(area.list.lines[1].period)
            area.list.confirmRelease()
            runCurrent()
            assertNull(area.list.message)
            assertNull(area.form.message, "a liberação concluída manteve o aviso")
        }

    @Test
    fun noticeInsideTheOpenFormStays() =
        runTest {
            val source = source()
            source.blockOutcomes += ApiError.Problem(409, "OUT_OF_ORDER_OVERLAP", null, emptyList())
            val area = area(source)
            area.list.open()
            runCurrent()
            area.form.openFor(roomId(1))
            runCurrent()
            area.form.fill()
            area.form.save()
            runCurrent()
            val overlap = area.form.message
            area.form.dismissNotice()
            assertEquals(overlap, area.form.message, "tirou a mensagem do formulário aberto")
        }

    @Test
    fun formDoneReloadsWithTheShownFilter() =
        runTest {
            val source = source()
            val area = area(source)

            // A aba nunca aberta: o fim do formulário não lê em segundo plano.
            area.form.openFor(roomId(1))
            runCurrent()
            area.form.fill()
            area.form.save()
            runCurrent()
            assertFalse(area.form.visible)
            assertEquals(0, source.blockPageCalls.size, "leu a lista sem a aba aberta")

            area.list.open()
            runCurrent()
            val shown = source.blockPageCalls.last().first
            // Digitado sem "Atualizar": o fim do formulário segue o filtro das linhas mostradas.
            area.list.to = "31/02/2026"
            area.form.openFor(roomId(2))
            runCurrent()
            area.form.fill()
            area.form.save()
            runCurrent()

            val expected: Pair<OutOfOrderFilter, String?> = shown to null
            assertEquals(expected, source.blockPageCalls.last())
            assertNull(area.list.toError, "conferiu o filtro digitado")
            assertEquals(4, area.list.lines.size)
        }
}
