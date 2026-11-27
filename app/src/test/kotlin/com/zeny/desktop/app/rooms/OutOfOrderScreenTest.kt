package com.zeny.desktop.app.rooms

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.OutOfOrderResponse
import com.zeny.desktop.sdk.model.OutOfOrderResponse.Kind
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

/** A aba "Bloqueios" da Governança: a lista com os filtros, "Editar", "Liberar" e a confirmação. */
@OptIn(ExperimentalTestApi::class)
class OutOfOrderScreenTest {
    private fun ComposeUiTest.area(
        source: FakeRoomsSource,
        permissions: Set<String> = BLOCKS_AREA,
        onEdit: (OutOfOrderResponse) -> Unit = {},
    ) {
        setContent {
            val scope = rememberCoroutineScope()
            val map = remember { RoomMapState(source, scope) }
            val authors = remember { AuthorNames(source, permissions, BLOCKS_ME) }
            val blocks =
                remember {
                    OutOfOrderListState(
                        source,
                        scope,
                        permissions,
                        authors,
                        map::roomNumber,
                        BlockApprover()::approve,
                        onEdit,
                    )
                }
            DisposableEffect(blocks) { onDispose { blocks.close() } }
            ZenyTheme { HousekeepingTabs(map, source, "s-1", permissions, authors, blocks) }
        }
        waitForIdle()
        source.emit(RealtimeEvent.Ready)
        waitForIdle()
    }

    private fun FakeRoomsSource.withRooms() = apply { put(roomStatus(roomId(1), "101"), roomStatus(roomId(2), "102")) }

    private fun ComposeUiTest.openBlocksTab() {
        onNodeWithTag("housekeeping-tab-blocks").assert(hasText("Bloqueios")).performClick()
        waitForIdle()
    }

    @Test
    fun tabListsTheBlocksWhenOpened() =
        runComposeUiTest {
            val source = FakeRoomsSource().withRooms()
            source.blocks += blockPeriod(1, roomId(1), openedBy = BLOCKS_ME.id)
            source.blocks += blockPeriod(2, roomId(2), Kind.OUT_OF_SERVICE, "2026-11-13", "2026-11-15")
            area(source)

            assertEquals(0, source.blockPageCalls.size, "leu os bloqueios sem abrir a aba")
            openBlocksTab()
            onNodeWithTag("housekeeping-tab-blocks").assertIsSelected()
            assertEquals(1, source.blockPageCalls.size)

            onNodeWithTag("block-filter-from").assert(hasText("12/11/2026"))
            onNodeWithTag("block-filter-kind-ALL").assert(hasText("Todos")).assertIsSelected()
            onNodeWithTag("block-filter-kind-OUT_OF_ORDER").assert(hasText("Fora de ordem"))
            onNodeWithTag("block-filter-kind-OUT_OF_SERVICE").assert(hasText("Fora de serviço"))
            onNodeWithTag("block-row-0")
                .assert(hasText("UH 101"))
                .assert(hasText("Fora de ordem"))
                .assert(hasText("12/11/2026 a 14/11/2026"))
                .assert(hasText("Vazamento no banheiro"))
                .assert(hasText("Carlos Lima"))
                .assert(hasText("Em vigor"))
                .assert(hasText("Aberto por Ana Souza"))
            onNodeWithTag("block-row-1").assert(hasText("UH 102")).assert(hasText("Agendado"))
            onNodeWithTag("block-edit-0").assertExists()
            onNodeWithTag("block-release-0").assertExists()
            onNodeWithTag("block-edit-1").assertDoesNotExist()
            onNodeWithTag("block-release-1").assertDoesNotExist()
            onNodeWithTag("blocks-more").assertDoesNotExist()

            // Voltar à aba relê.
            onNodeWithTag("housekeeping-tab-map").performClick()
            waitForIdle()
            openBlocksTab()
            assertEquals(2, source.blockPageCalls.size)
        }

    @Test
    fun tabNeedsOutOfOrderRead() =
        runComposeUiTest {
            area(FakeRoomsSource(), setOf("rooms.status.read"))
            onNodeWithTag("housekeeping-tab-map").assertExists()
            onNodeWithTag("housekeeping-tab-blocks").assertDoesNotExist()
        }

    @Test
    fun filtersMoreAndRefresh() =
        runComposeUiTest {
            val source = FakeRoomsSource().withRooms()
            source.blockPageSize = 1
            source.blocks += listOf(blockPeriod(1), blockPeriod(2))
            area(source)
            openBlocksTab()

            onNodeWithTag("blocks-more").assert(hasText("Carregar mais")).performClick()
            waitForIdle()
            onNodeWithTag("block-row-1").assertExists()
            onNodeWithTag("blocks-more").assertDoesNotExist()

            onNodeWithTag("block-filter-to").performTextInput("11/11/2026")
            onNodeWithTag("blocks-refresh").assert(hasText("Atualizar")).performClick()
            waitForIdle()
            onNodeWithTag("error-to").assert(hasText(TO_BEFORE_FROM))
            val calls = source.blockPageCalls.size

            onNodeWithTag("block-filter-from").performTextClearance()
            onNodeWithTag("block-filter-from").performTextInput("31/02/2026")
            onNodeWithTag("blocks-refresh").performClick()
            waitForIdle()
            onNodeWithTag("error-from").assert(hasText("Data inválida. Use dd/mm/aaaa."))
            assertEquals(calls, source.blockPageCalls.size)

            onNodeWithTag("block-filter-from").performTextClearance()
            onNodeWithTag("block-filter-from").performTextInput("01/11/2026")
            onNodeWithTag("block-filter-kind-OUT_OF_SERVICE").performClick()
            waitForIdle()
            onNodeWithTag("error-from").assertDoesNotExist()
            onNodeWithTag("error-to").assertDoesNotExist()
            onNodeWithTag("block-filter-kind-OUT_OF_SERVICE").assertIsSelected()
            assertEquals(
                BlockKind.OUT_OF_SERVICE,
                source.blockPageCalls
                    .last()
                    .first.kind,
            )
        }

    @Test
    fun releaseConfirmsAndShowsTheResult() =
        runComposeUiTest {
            val source = FakeRoomsSource().withRooms()
            source.blocks += blockPeriod(1, roomId(1))
            source.blockOutcomes += ApiError.Network(IOException("caiu"))
            area(source)
            openBlocksTab()

            onNodeWithTag("block-release-0").assert(hasText("Liberar")).performClick()
            waitForIdle()
            onNodeWithText("Liberar o bloqueio da UH 101? Se ele estiver em vigor, a UH volta a Suja.").assertExists()
            assertEquals(0, source.blockRuns.size)
            onNodeWithTag("block-release-confirm").performClick()
            waitForIdle()

            assertEquals(1, source.blockRuns.size)
            onNodeWithTag("blocks-message").assert(hasText("Não foi possível confirmar a alteração."))
            onNodeWithTag("block-release-confirm").assertDoesNotExist()

            onNodeWithTag("block-release-0").performClick()
            waitForIdle()
            onNodeWithTag("block-release-confirm").performClick()
            waitForIdle()
            onNodeWithTag("block-row-0").assert(hasText("Liberado em 12/11/2026"))
            onNodeWithTag("block-release-0").assertDoesNotExist()
        }

    @Test
    fun editCallsTheEditor() =
        runComposeUiTest {
            val source = FakeRoomsSource().withRooms()
            source.blocks += blockPeriod(1, roomId(1))
            val edited = mutableListOf<OutOfOrderResponse>()
            area(source, onEdit = { edited += it })
            openBlocksTab()

            onNodeWithTag("block-edit-0").assert(hasText("Editar")).performClick()
            waitForIdle()
            assertEquals(listOf(periodId(1)), edited.map { it.id.toString() })
        }

    @Test
    fun emptyAndFailure() =
        runComposeUiTest {
            val source = FakeRoomsSource().withRooms()
            source.blockPageError = incompatibleResponse()
            area(source)
            openBlocksTab()

            onNodeWithText("Tentar de novo").assertExists()
            onNodeWithText(incompatibleResponse().userMessage).assertExists()
            source.blockPageError = null
            onNodeWithText("Tentar de novo").performClick()
            waitForIdle()
            onNodeWithTag("blocks-empty").assertExists()
            onNodeWithText("Nenhum bloqueio no período.").assertExists()
        }
}
