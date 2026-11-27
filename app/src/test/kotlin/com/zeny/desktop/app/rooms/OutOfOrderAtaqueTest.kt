package com.zeny.desktop.app.rooms

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.OutOfOrderFilter
import com.zeny.desktop.core.facade.ReturnHousekeeping
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.OutOfOrderResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun ataqueDay(text: String) = BusinessDate(LocalDate.parse(text))

/** Ataques do testador de etapa (M6 E02) à lista de bloqueios e ao formulário: paginação, gerações e aprovação. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions") // um ataque por comportamento
class OutOfOrderAtaqueTest {
    @Test
    fun loadMoreDropsAPeriodThatThePreviousPageAlreadyShowed() =
        runTest {
            val source = FakeRoomsSource()
            source.blockPageSize = 2
            // A página 2 repete o período 1 (o servidor andou entre as páginas: o período foi editado).
            source.blocks +=
                listOf(
                    blockPeriod(1),
                    blockPeriod(2),
                    blockPeriod(1, reason = "Editado entre as páginas", version = 2),
                    blockPeriod(3),
                )
            val state = openBlocks(source)
            state.loadMore()
            runCurrent()

            assertEquals(
                listOf(periodId(1), periodId(2), periodId(3)),
                state.lines.map { it.period.id.toString() },
                "a linha repetida entrou duas vezes",
            )
            assertFalse(state.hasMore)
        }

    @Test
    fun loadMoreFollowsTheShownFilterNotTheFieldsTypedWithoutRefresh() =
        runTest {
            val source = FakeRoomsSource()
            source.blockPageSize = 1
            source.blocks += listOf(blockPeriod(1), blockPeriod(2))
            val state = openBlocks(source)
            val shown = source.blockPageCalls.single().first

            // Campos válidos editados, sem "Atualizar": "Carregar mais" continua o filtro das linhas mostradas.
            state.from = "20/11/2026"
            state.to = "25/11/2026"
            state.loadMore()
            runCurrent()

            val expected: Pair<OutOfOrderFilter, String?> = shown to "1"
            assertEquals(expected, source.blockPageCalls.last())
            assertEquals(OutOfOrderFilter(ataqueDay("2026-11-12"), null, null), shown)
            assertEquals(2, state.lines.size)

            // Campos inválidos também não contaminam o "Carregar mais".
            source.blocks += blockPeriod(3)
            state.to = "31/02/2026"
            state.loadMore()
            runCurrent()
            assertNull(state.toError, "conferiu o campo no \"Carregar mais\"")
        }

    @Test
    fun refreshDuringLoadMoreDiscardsTheOlderPage() =
        runTest {
            val source = FakeRoomsSource()
            source.blockPageSize = 1
            source.blocks += listOf(blockPeriod(1), blockPeriod(2))
            val state = openBlocks(source)

            source.holdBlockPages = true
            state.loadMore()
            runCurrent()
            source.blocks.clear()
            source.blocks += blockPeriod(5)
            state.refresh()
            runCurrent()
            // A página nova chega primeiro; a de "Carregar mais", da leitura velha, chega depois.
            source.heldBlockPages[1].complete(Unit)
            runCurrent()
            source.heldBlockPages[0].complete(Unit)
            runCurrent()

            assertEquals(listOf(periodId(5)), state.lines.map { it.period.id.toString() })
            assertFalse(state.hasMore, "o cursor da leitura velha ficou")
            assertFalse(state.loading)
        }

    @Test
    fun singleDayPeriodOfTodayIsActiveAndReleasable() =
        runTest {
            val source = FakeRoomsSource()
            source.blocks += blockPeriod(1, startsOn = "2026-11-12", endsOn = "2026-11-12")
            source.blocks += blockPeriod(2, startsOn = "2026-11-13", endsOn = "2026-11-13")
            source.blocks += blockPeriod(3, startsOn = "2026-11-11", endsOn = "2026-11-11")
            val state = openBlocks(source)

            assertEquals(listOf("Em vigor", "Agendado", "Encerrado"), state.lines.map { it.situation })
            assertEquals(listOf(true, true, false), state.lines.map { it.canRelease })
        }

    @Test
    fun confirmationNamesTheRoomAndTheChosenReturnStatus() =
        runTest {
            val source = FakeRoomsSource()
            source.blocks +=
                blockPeriod(
                    1,
                    roomId(2),
                    returnStatus = OutOfOrderResponse.ReturnStatus.INSPECTED,
                )
            val state = openBlocks(source)
            state.release(state.lines[0].period)

            val text = checkNotNull(state.confirmation)
            assertTrue(text.startsWith("Liberar o bloqueio da UH 102? Se ele estiver em vigor, a UH volta a "), text)
            assertTrue(text.endsWith("nspecionada."), text)
            assertFalse(roomId(2) in text, "o id da UH apareceu")
        }

    @Test
    fun confirmAfterCloseSendsNothing() =
        runTest {
            val source = FakeRoomsSource()
            source.blocks += blockPeriod(1)
            val state = openBlocks(source)
            state.release(state.lines[0].period)
            state.close()
            state.confirmRelease()
            runCurrent()
            assertEquals(0, source.blockRuns.size)
            assertEquals(0, source.releaseCalls.size)
        }

    @Test
    fun editGoesThroughTheApprovalOfTheUpdateAction() =
        runTest {
            val source = FakeRoomsSource()
            val period = blockPeriod(1, roomId(1))
            source.blocks += period
            source.blockRequiresApproval = approvalRequired("rooms.out-of-order.update")
            val fixture = FormFixture(source)
            with(fixture) {
                val state = form()
                state.edit(period)
                runCurrent()
                state.responsible = "  Equipe B  "
                state.returnStatus = ReturnHousekeeping.INSPECTED
                state.save()
                runCurrent()

                assertEquals(
                    listOf("update" to null, "update" to "tok"),
                    source.blockRuns.map {
                        it.operation to
                            it.token
                    },
                )
                assertEquals(1, approver.calls)
                val edit = source.updateCalls.single().second
                assertEquals("Equipe B", edit.responsible, "o responsável não foi aparado")
                assertEquals(ReturnHousekeeping.INSPECTED, edit.returnStatus)
                assertFalse(state.visible)
                assertEquals(1, done)
                assertNull(state.message)
            }
        }

    @Test
    fun cancelledEditApprovalKeepsTheFormAndTheTypedValues() =
        runTest {
            val source = FakeRoomsSource()
            val period = blockPeriod(1, roomId(1))
            source.blocks += period
            source.blockRequiresApproval = approvalRequired("rooms.out-of-order.update")
            val fixture = FormFixture(source, BlockApprover(cancel = true))
            with(fixture) {
                val state = form()
                state.edit(period)
                runCurrent()
                state.endsOn = "20/11/2026"
                state.save()
                runCurrent()

                assertEquals(1, source.blockRuns.size, "foi de novo sem aprovação")
                assertTrue(state.visible)
                assertTrue(state.editing)
                assertEquals("20/11/2026", state.endsOn, "perdeu o que foi digitado")
                assertFalse(state.writing)
                assertTrue(state.canSave)
                assertEquals(0, done)
                assertNull(state.message)
                assertEquals(1, source.blockPeriodCalls.size, "releu sem motivo")
            }
        }

    @Test
    fun inactiveRoomAndForbiddenOpenShowTheCatalogAndKeepTheForm() =
        runTest {
            listOf(
                ApiError.Problem(422, "ROOM_INACTIVE", null, emptyList()) to "A UH está inativa.",
                ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList()) to
                    "Você não tem permissão para esta ação.",
            ).forEach { (failure, text) ->
                val source = FakeRoomsSource().apply { blockOutcomes += failure }
                val fixture = FormFixture(source)
                with(fixture) {
                    val state = form()
                    state.openFor(roomId(1))
                    runCurrent()
                    state.fill()
                    state.save()
                    runCurrent()
                    assertEquals(text, state.message)
                    assertTrue(state.visible)
                    assertEquals(0, done, "refez a lista na recusa definitiva")
                    assertEquals(1, source.blockRuns.size)
                }
            }
        }

    @Test
    fun serverFieldErrorOutsideTheFormStillShowsAMessage() =
        runTest {
            val bad =
                ApiError.Problem(
                    400,
                    "VALIDATION_FAILED",
                    "Dados inválidos",
                    listOf(
                        FieldError("reason", "INVALID", "Motivo inválido."),
                        FieldError("kind", "INVALID", "Tipo inválido."),
                    ),
                )
            val source = FakeRoomsSource().apply { blockOutcomes += bad }
            val fixture = FormFixture(source)
            with(fixture) {
                val state = form()
                state.openFor(roomId(1))
                runCurrent()
                state.fill()
                state.save()
                runCurrent()
                assertEquals(mapOf("reason" to "Motivo inválido."), state.fieldErrors)
                assertEquals(bad.userMessage, state.message, "o erro do campo que o formulário não tem sumiu")
            }
        }

    @Test
    fun formDoneReloadsTheShownFilterEvenWithAValidUnappliedFilter() =
        runTest {
            val source = FakeRoomsSource()
            source.blocks += blockPeriod(1)
            val approver = BlockApprover()
            lateinit var list: OutOfOrderListState
            val numbers = mapOf(roomId(1) to "101")
            val form =
                OutOfOrderFormState(source, backgroundScope, BLOCKS_AREA, { numbers[it] }, approver::approve) {
                    list.reload()
                }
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
            list.open()
            runCurrent()
            val shown = source.blockPageCalls.last().first

            list.from = "01/12/2026"
            list.to = "05/12/2026"
            form.openFor(roomId(1))
            runCurrent()
            form.fill(starts = "13/11/2026", ends = "14/11/2026")
            form.save()
            runCurrent()

            val expected: Pair<OutOfOrderFilter, String?> = shown to null
            assertEquals(expected, source.blockPageCalls.last(), "refez a lista com o filtro digitado")
            assertEquals(2, list.lines.size)
        }
}
