package com.zeny.desktop.app.rooms

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.facade.ReturnHousekeeping
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.OutOfOrderResponse.ReturnStatus
import kotlin.test.Test
import kotlin.test.assertEquals

/** O formulário do bloqueio na Governança: "Bloquear UH" no painel e "Editar" na lista. */
@OptIn(ExperimentalTestApi::class)
class OutOfOrderFormScreenTest {
    /** A área como o `HousekeepingArea` a monta: o mapa, a lista e o formulário, que refaz a lista ao terminar. */
    private fun ComposeUiTest.area(
        source: FakeRoomsSource,
        permissions: Set<String> = BLOCKS_AREA,
    ) {
        setContent {
            val scope = rememberCoroutineScope()
            val map = remember { RoomMapState(source, scope) }
            val authors = remember { AuthorNames(source, permissions, BLOCKS_ME) }
            val list = remember { arrayOfNulls<OutOfOrderListState>(1) }
            val form =
                remember {
                    OutOfOrderFormState(source, scope, permissions, map::roomNumber, BlockApprover()::approve) {
                        list[0]?.reload()
                    }
                }
            val blocks =
                remember {
                    val approve: ApproveBlock = BlockApprover()::approve
                    OutOfOrderListState(
                        source,
                        scope,
                        permissions,
                        authors,
                        map::roomNumber,
                        approve,
                        form::edit,
                        form::dismissNotice,
                    ).also { list[0] = it }
                }
            DisposableEffect(form) { onDispose { form.close() } }
            DisposableEffect(blocks) { onDispose { blocks.close() } }
            ZenyTheme { HousekeepingTabs(map, source, "s-1", permissions, authors, blocks, form) }
        }
        waitForIdle()
        source.emit(RealtimeEvent.Ready)
        waitForIdle()
    }

    private fun FakeRoomsSource.withRooms() = apply { put(roomStatus(roomId(1), "101"), roomStatus(roomId(2), "102")) }

    private fun ComposeUiTest.openPanel(id: String = roomId(1)) {
        onNodeWithTag("room-tile-$id").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.type(
        tag: String,
        text: String,
    ) {
        onNodeWithTag(tag).performTextClearance()
        onNodeWithTag(tag).performTextInput(text)
    }

    private fun ComposeUiTest.inForm(text: String) =
        onNode(hasText(text) and hasAnyAncestor(hasTestTag("block-form"))).assertExists()

    private fun ComposeUiTest.save() {
        onNodeWithTag("block-save").assert(hasText("Salvar")).performClick()
        waitForIdle()
    }

    @Test
    fun blockIsOfferedOnlyToWhoCanOpenSomeKind() =
        runComposeUiTest {
            val source = FakeRoomsSource().withRooms()
            area(source, setOf("rooms.status.read"))
            openPanel()
            onNodeWithTag("room-detail").assertExists()
            onNodeWithTag("room-block").assertDoesNotExist()
        }

    @Test
    fun blockFromThePanelChecksTheFieldsAndOpens() =
        runComposeUiTest {
            val source = FakeRoomsSource().withRooms()
            area(source)
            openPanel()

            onNodeWithTag("room-block").assert(hasText("Bloquear UH")).performScrollTo().performClick()
            waitForIdle()

            inForm("Novo bloqueio")
            inForm("UH 101")
            onNodeWithTag("block-kind-OUT_OF_ORDER").assert(hasText("Fora de ordem")).assertIsSelected()
            onNodeWithTag("block-kind-OUT_OF_SERVICE").assertDoesNotExist()
            onNodeWithTag("block-starts-on").assert(hasText("12/11/2026"))
            onNodeWithTag("block-return-DIRTY").assert(hasText("Suja")).assertIsSelected()
            onNodeWithTag("block-return-CLEAN").assert(hasText("Limpa")).assertIsNotSelected()
            onNodeWithTag("block-return-INSPECTED").assert(hasText("Inspecionada"))

            save()
            onNodeWithTag("error-endsOn").assert(hasText("Informe o fim."))
            onNodeWithTag("error-reason").assert(hasText("Informe o motivo."))
            onNodeWithTag("error-responsible").assert(hasText("Informe o responsável."))
            onNodeWithTag("error-startsOn").assertDoesNotExist()
            assertEquals(0, source.openCalls.size)

            type("block-starts-on", "13/11/2026")
            type("block-ends-on", "12/11/2026")
            onNodeWithTag("block-reason").performTextInput("Vazamento no banheiro")
            onNodeWithTag("block-responsible").performTextInput("Carlos Lima")
            save()
            onNodeWithTag("error-endsOn").assert(hasText("O fim não pode ser antes do início."))
            assertEquals(0, source.openCalls.size)

            type("block-ends-on", "14/11/2026")
            onNodeWithTag("block-return-CLEAN").performClick()
            save()

            onNodeWithTag("block-form").assertDoesNotExist()
            val (room, input) = source.openCalls.single()
            assertEquals(roomId(1), room)
            assertEquals(BlockKind.OUT_OF_ORDER, input.kind)
            assertEquals("2026-11-13", input.startsOn.toApi())
            assertEquals("2026-11-14", input.endsOn.toApi())
            assertEquals(ReturnHousekeeping.CLEAN, input.returnStatus)
        }

    @Test
    fun outOfServiceKindNeedsItsPermission() =
        runComposeUiTest {
            val source = FakeRoomsSource().withRooms()
            area(source, BLOCKS_AREA + OOS_MANAGE)
            openPanel()
            onNodeWithTag("room-block").performScrollTo().performClick()
            waitForIdle()

            onNodeWithTag("block-kind-OUT_OF_SERVICE").assert(hasText("Fora de serviço")).performClick()
            waitForIdle()
            onNodeWithTag("block-kind-OUT_OF_SERVICE").assertIsSelected()
            onNodeWithTag("block-cancel").assert(hasText("Cancelar")).performClick()
            waitForIdle()
            onNodeWithTag("block-form").assertDoesNotExist()
            assertEquals(0, source.openCalls.size)
        }

    @Test
    fun refusalShowsTheMessageAndFieldErrorsInTheForm() =
        runComposeUiTest {
            val source = FakeRoomsSource().withRooms()
            source.blockOutcomes += ApiError.Problem(422, "OUT_OF_ORDER_ROOM_OCCUPIED", null, emptyList())
            val error = FieldError("startsOn", "Past", "Início no passado.")
            source.blockOutcomes += ApiError.Problem(400, "VALIDATION_FAILED", null, listOf(error))
            area(source)
            openPanel()
            onNodeWithTag("room-block").performScrollTo().performClick()
            waitForIdle()
            type("block-ends-on", "14/11/2026")
            onNodeWithTag("block-reason").performTextInput("Vazamento")
            onNodeWithTag("block-responsible").performTextInput("Carlos Lima")

            save()
            onNodeWithTag("block-form-message").assert(hasText("A UH está ocupada e não pode ser bloqueada."))
            onNodeWithTag("block-form").assertExists()

            save()
            onNodeWithTag("error-startsOn").assert(hasText("Início no passado."))
            onNodeWithTag("block-form-message").assertDoesNotExist()
            onNodeWithTag("block-save").assertIsEnabled()
        }

    @Test
    fun editFromTheListOpensTheFormWithTheReadData() =
        runComposeUiTest {
            val source = FakeRoomsSource().withRooms()
            val listed = blockPeriod(1, roomId(2), returnStatus = ReturnStatus.INSPECTED)
            source.blocks += listed
            area(source)
            onNodeWithTag("housekeeping-tab-blocks").performClick()
            waitForIdle()
            // Outra sessão mudou o motivo depois da leitura da lista: o formulário mostra a leitura dele.
            source.blocks[0] = listed.copy(reason = "Troca do box", version = 2)

            onNodeWithTag("block-edit-0").performClick()
            waitForIdle()

            inForm("Editar bloqueio")
            inForm("UH 102")
            onNodeWithTag("block-kind-OUT_OF_ORDER").assertIsSelected()
            onNodeWithTag("block-starts-on").assert(hasText("12/11/2026"))
            onNodeWithTag("block-ends-on").assert(hasText("14/11/2026"))
            onNodeWithTag("block-reason").assert(hasText("Troca do box"))
            onNodeWithTag("block-responsible").assert(hasText("Carlos Lima"))
            onNodeWithTag("block-return-INSPECTED").assertIsSelected()

            type("block-ends-on", "15/11/2026")
            save()
            onNodeWithTag("block-form").assertDoesNotExist()
            assertEquals(
                "\"ooo-2\"",
                source.updateCalls
                    .single()
                    .first.etag,
            )
            onNodeWithTag("block-row-0").assert(hasText("12/11/2026 a 15/11/2026"))
        }

    @Test
    fun releasedWhileEditingClosesTheFormWithTheMessage() =
        runComposeUiTest {
            val source = FakeRoomsSource().withRooms()
            source.blocks += blockPeriod(1, roomId(1))
            source.blockOutcomes += ApiError.Problem(422, "OUT_OF_ORDER_RELEASED", null, emptyList())
            area(source)
            onNodeWithTag("housekeeping-tab-blocks").performClick()
            waitForIdle()
            val reads = source.blockPageCalls.size

            onNodeWithTag("block-edit-0").performClick()
            waitForIdle()
            save()

            onNodeWithTag("block-form").assertDoesNotExist()
            onNodeWithTag("block-form-message").assert(hasText("O bloqueio de manutenção já foi liberado."))
            assertEquals(reads + 1, source.blockPageCalls.size, "a lista não se refez")
        }

    @Test
    fun failedEditReadOffersRetryAndTheNoticeLeavesOnRefresh() =
        runComposeUiTest {
            val source = FakeRoomsSource().withRooms()
            source.blocks += blockPeriod(1, roomId(1))
            area(source)
            onNodeWithTag("housekeeping-tab-blocks").performClick()
            waitForIdle()

            source.blockPeriodError = ApiError.Problem(503, null, null, emptyList())
            onNodeWithTag("block-edit-0").performClick()
            waitForIdle()
            onNodeWithTag("block-save").assertIsNotEnabled()
            source.blockPeriodError = null
            onNodeWithTag("block-form-retry").assert(hasText("Tentar de novo")).performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag("block-form-retry").assertDoesNotExist()
            onNodeWithTag("block-reason").assert(hasText("Vazamento no banheiro"))
            onNodeWithTag("block-save").assertIsEnabled()

            // Fechado com o aviso, "Atualizar" o tira.
            source.blockOutcomes += ApiError.Problem(404, "OUT_OF_ORDER_NOT_FOUND", null, emptyList())
            save()
            onNodeWithTag("block-form-message").assert(hasText("O bloqueio de manutenção não foi encontrado."))
            onNodeWithTag("blocks-refresh").performClick()
            waitForIdle()
            onNodeWithTag("block-form-message").assertDoesNotExist()
        }
}
