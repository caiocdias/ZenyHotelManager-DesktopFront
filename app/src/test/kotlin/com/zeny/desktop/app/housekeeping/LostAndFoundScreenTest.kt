package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.theme.ZenyTheme
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A tela da aba "Achados": o filtro, as linhas, o detalhe, o registro, as ações, as recusas, o vazio e a falha. */
@OptIn(ExperimentalTestApi::class)
class LostAndFoundScreenTest {
    private val source = FakeOccurrencesSource()

    private fun ComposeUiTest.screen(permissions: Set<String> = LF_MANAGER) {
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { LostAndFoundState(source, scope, permissions) }
            DisposableEffect(state) { onDispose { state.close() } }
            ZenyTheme { LostAndFoundScreen(state) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun listed(vararg items: com.zeny.desktop.core.facade.LostAndFoundItem) {
        source.pages[null to null] = Page(items.map { it.copy(version = null) }, null)
        items.forEach { source.byId[it.id] = it.copy(version = it.version ?: 1) }
    }

    @Test
    fun rowsFilterAndDetail() =
        runComposeUiTest {
            listed(lfItem(expired = true), lfItem(ITEM_B, room = null, area = LOBBY, status = "DONATED"))
            source.pages[true to null] = Page(listOf(lfItem(ITEM_B, expired = true)), null)
            screen()

            onNodeWithTag("lf-item-0").assertTextContains("UH 101", substring = true)
            onNodeWithTag("lf-item-0").assertTextContains("Guardado", substring = true)
            onNodeWithTag("lf-item-0").assertTextContains("Prazo de guarda vencido", substring = true)
            onNodeWithTag("lf-item-0").assertTextContains("Achado em 20/11/2026 10:00", substring = true)
            onNodeWithTag("lf-item-1").assertTextContains("Lobby", substring = true)
            onNodeWithTag("lf-item-1").assertTextContains("Doado", substring = true)
            assertFailsWith<AssertionError>("descrição na linha") {
                onNodeWithTag("lf-item-0").assertTextContains(WATCH, substring = true)
            }

            click("lf-item-0")
            onNodeWithTag("lf-detail").assertTextContains("${OccurrenceText.DESCRIPTION}: $WATCH", substring = true)
            onNodeWithTag("lf-detail").assertTextContains("Local de guarda: $LOCKER", substring = true)
            click("lf-detail-close")
            onNodeWithTag("lf-detail").assertDoesNotExist()

            onNodeWithTag("lf-filter").assertExists()
            click("lf-filter-1")
            onNodeWithTag("lf-item-1").assertDoesNotExist()
            onNodeWithTag("lf-item-0").assertTextContains("UH 101", substring = true)
            assertEquals(listOf<Pair<Boolean?, String?>>(null to null, true to null), source.listRequests)
        }

    @Test
    fun registerAnItemInARoom() =
        runComposeUiTest {
            screen()
            onNodeWithTag("lf-empty").assertTextContains("Nenhum achado.")

            click("lf-register")
            onNodeWithTag("lf-register-room").assertExists()
            onNodeWithTag("lf-register-area").assertExists()
            onNodeWithTag("lf-register-submit").assertIsNotEnabled()
            click("lf-register-room-0")
            onNodeWithTag("lf-register-description").performTextInput(WATCH)
            onNodeWithTag("lf-register-storage").performTextInput(LOCKER)
            onAllNodesWithText("Não escreva dado do hóspede (nome, documento, contato).").assertCountEquals(2)
            click("lf-register-submit")

            assertEquals(ROOM_101, source.registers.single().roomId)
            onNodeWithTag("lf-register-submit").assertDoesNotExist()
            onNodeWithTag("lf-item-0").assertTextContains("Guardado", substring = true)
            onNodeWithTag("lf-item-0").assertTextContains("UH 101", substring = true)
        }

    @Test
    fun managerActions() =
        runComposeUiTest {
            listed(lfItem(version = 2), lfItem(ITEM_B, expired = false, version = 1))
            screen()

            click("lf-item-0")
            click("lf-storage")
            onNodeWithTag("lf-storage-place").performTextInput("Cofre")
            click("lf-confirm")
            assertEquals("storage $ITEM_A v=2", source.writes.last())
            onNodeWithTag("lf-detail").assertTextContains("Local de guarda: Cofre", substring = true)

            click("lf-return")
            onNodeWithText("Registre só o nome de quem recebeu o item.").assertExists()
            onNodeWithTag("lf-return-to").performTextInput(RECEIVER)
            click("lf-confirm")
            assertEquals("return $ITEM_A v=3", source.writes.last())
            onNodeWithTag("lf-item-0").assertTextContains("Devolvido", substring = true)
            onNodeWithTag("lf-detail").assertTextContains("Devolvido a: $RECEIVER", substring = true)
            onNodeWithTag("lf-return").assertDoesNotExist()

            click("lf-item-1")
            click("lf-discard")
            onNodeWithText("O texto fica gravado no registro.").assertExists()
            onNodeWithTag("lf-reason").performTextInput(DISPOSAL)
            click("lf-confirm")
            onNodeWithTag("lf-error").assertTextContains("O prazo de guarda deste achado ainda não terminou.")
            click("lf-donate")
            onNodeWithTag("lf-reason").assertExists()
            onNodeWithText("O texto fica gravado no registro.").assertExists()
        }

    @Test
    fun reporterSeesNoActions() =
        runComposeUiTest {
            listed(lfItem(status = "RETURNED", returnedTo = RECEIVER, version = 1))
            screen(LF_REPORTER)

            click("lf-item-0")
            onNodeWithTag("lf-detail").assertExists()
            listOf("lf-storage", "lf-return", "lf-discard", "lf-donate").forEach {
                onNodeWithTag(it).assertDoesNotExist()
            }
            assertFailsWith<AssertionError>("a quem para quem não gere") {
                onNodeWithTag("lf-detail").assertTextContains(RECEIVER, substring = true)
            }
            onNodeWithTag("lf-register").assertExists()
        }

    @Test
    fun moreRefreshAndRetry() =
        runComposeUiTest {
            source.pages[null to null] = Page(listOf(lfItem(ITEM_A)), "c2")
            source.pages[null to "c2"] = Page(listOf(lfItem(ITEM_B)), null)
            source.byId[ITEM_A] = lfItem(ITEM_A, version = 1)
            screen()

            click("lf-more")
            onNodeWithTag("lf-item-1").assertExists()
            onNodeWithTag("lf-more").assertDoesNotExist()

            source.itemsFailure = ApiError.Network(IOException("fora"))
            click("lf-refresh")
            onNodeWithTag("lf-retry").assertExists()
            source.itemsFailure = null
            click("lf-retry")
            onNodeWithTag("lf-retry").assertDoesNotExist()
            onNodeWithTag("lf-item-0").assertExists()

            source.itemFailure = ApiError.Network(IOException("fora"))
            click("lf-item-0")
            onNodeWithTag("lf-detail-retry").assertExists()
            source.itemFailure = null
            click("lf-detail-retry")
            onNodeWithTag("lf-detail-retry").assertDoesNotExist()
            onNodeWithTag("lf-storage").assertExists()
        }
}
