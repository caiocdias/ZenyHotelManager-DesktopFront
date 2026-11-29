package com.zeny.desktop.app.maintenance

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test

/** A tela da área "Manutenção": a lista, o detalhe e os campos de texto livre. */
@OptIn(ExperimentalTestApi::class)
class MaintenanceScreenTest {
    private val source = FakeMaintenanceSource()

    private fun ComposeUiTest.screen(permissions: Set<String>) {
        source.pages[null] = Page(listOf(workOrder(status = "IN_PROGRESS")), null)
        source.orders[WO_A] = versionOf(workOrder(status = "IN_PROGRESS"))
        setContent {
            val scope = rememberCoroutineScope()
            val state =
                remember {
                    WorkOrdersState(source, scope, permissions, AuthorNames(source, permissions, null)) { it.run(null) }
                }
            DisposableEffect(state) { onDispose { state.close() } }
            ZenyTheme { MaintenanceScreen(state) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun receptionistSeesNoManagementButtons() =
        runComposeUiTest {
            screen(MT_RECEPTION)

            onNodeWithTag("mt-new").assertExists()
            onNodeWithTag("mt-item-0").assertTextContains("OS-2026-000001", substring = true)
            onNodeWithTag("mt-item-0").assertTextContains("Em andamento", substring = true)
            click("mt-item-0")
            onNodeWithTag("mt-detail").assertExists()
            listOf("START", "HOLD", "RESUME", "COMPLETE", "CANCEL").forEach {
                onNodeWithTag("mt-action-$it").assertDoesNotExist()
            }
            onNodeWithTag("mt-note-text").assertExists()
        }

    @Test
    fun managerSeesTheActionsOfTheSituation() =
        runComposeUiTest {
            screen(MT_MANAGER)
            click("mt-item-0")

            onNodeWithTag("mt-action-HOLD").assertExists()
            onNodeWithTag("mt-action-COMPLETE").assertExists()
            onNodeWithTag("mt-action-START").assertDoesNotExist()
        }

    @Test
    fun freeTextFieldsWarnAboutGuestData() =
        runComposeUiTest {
            screen(MT_MANAGER)
            val warning = MaintenanceText.NO_GUEST_DATA

            click("mt-new")
            onNodeWithTag("mt-new-description-warning", useUnmergedTree = true).assertTextContains(warning)
            click("mt-new-cancel")

            click("mt-item-0")
            onNodeWithTag("mt-note-text-warning", useUnmergedTree = true).assertTextContains(warning)
            click("mt-action-HOLD")
            onNodeWithTag("mt-hold-reason-warning", useUnmergedTree = true).assertTextContains(warning)
            click("mt-action-COMPLETE")
            onNodeWithTag("mt-complete-notes-warning", useUnmergedTree = true).assertTextContains(warning)
            click("mt-action-CANCEL")
            onNodeWithTag("mt-cancel-reason-warning", useUnmergedTree = true).assertTextContains(warning)
        }

    @Test
    fun managerSeesEditBlockAndAttachmentsAndTheirWarnings() =
        runComposeUiTest {
            screen(MT_MANAGER)
            click("mt-item-0")

            onNodeWithTag("mt-attachments").assertExists()
            onNodeWithTag("mt-block-open").assertExists()
            click("mt-edit-open")
            onNodeWithTag("mt-edit-description-warning", useUnmergedTree = true)
                .assertTextContains(MaintenanceText.NO_GUEST_DATA)
            onNodeWithTag("mt-edit-third-party-warning", useUnmergedTree = true)
                .assertTextContains(MaintenanceText.NO_GUEST_DATA)
            click("mt-edit-cancel")
            click("mt-block-open")
            onNodeWithTag("mt-block-summary").assertTextContains("UH", substring = true)
        }

    @Test
    fun receptionistSeesNoEditNorBlock() =
        runComposeUiTest {
            screen(MT_RECEPTION)
            click("mt-item-0")

            onNodeWithTag("mt-edit-open").assertDoesNotExist()
            onNodeWithTag("mt-block-open").assertDoesNotExist()
            onNodeWithTag("mt-attach").assertDoesNotExist()
        }
}
