package com.zeny.desktop.app.checklists

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.app.rooms.userNamesOf
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ExecutionStatus
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse.Status
import java.io.IOException
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals

/** A aba "Relatórios" na área: o filtro, as três partes, os vazios, as falhas e a aba "Execuções" na frente. */
@OptIn(ExperimentalTestApi::class)
class ChecklistReportsScreenTest {
    private val source = FakeChecklistsSource()
    private val photos = FakePhotoPort()

    private fun ComposeUiTest.screen(permissions: Set<String> = REPORTER) {
        setContent {
            val scope = rememberCoroutineScope()
            val authors = remember { AuthorNames(source, permissions, ME) }
            val list = remember { ChecklistListState(source, scope, permissions, authors) }
            val execution =
                remember {
                    ChecklistExecutionState(
                        source,
                        scope,
                        permissions,
                        ME,
                        authors,
                        photos,
                        list::refresh,
                        EmptyCoroutineContext,
                    )
                }
            val reports = remember { ChecklistReportsState(source, scope, permissions, authors) }
            LaunchedEffect(list) { list.open() }
            DisposableEffect(list, execution, reports) {
                onDispose {
                    list.close()
                    execution.close()
                    reports.close()
                }
            }
            ZenyTheme { ChecklistsScreen(list, execution, reports) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    /** Um controle da aba "Relatórios", que fica numa área com rolagem. */
    private fun ComposeUiTest.clickInReports(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.type(
        tag: String,
        text: String,
    ) {
        onNodeWithTag(tag).performTextClearance()
        onNodeWithTag(tag).performTextInput(text)
        waitForIdle()
    }

    private fun ComposeUiTest.count(tag: String): Int = onAllNodesWithTag(tag).fetchSemanticsNodes().size

    @Test
    fun executionsComeFirstAndReportsShowTheRows() =
        runComposeUiTest {
            source.executions += execution(1, Status.PENDING, executor = null)
            source.rooms += listOf(room(1, "101"), room(2, "102"))
            source.names = userNamesOf(OTHER_ID to "Bruno Lima")
            source.complianceRows += listOf(compliance(rate = "12.5"), compliance(2, "Arrumação", rate = null))
            source.failedRows += failed(notOk = 3, rate = "75")
            source.historyPageSize = 1
            source.history[roomId(1)] = listOf(entry(1, executor = OTHER_ID), entry(2, ExecutionStatus.PENDING, null))
            screen()

            onNodeWithTag("checklists-tab-executions").assertIsSelected()
            onNodeWithTag("checklist-row-0").assertExists()
            assertEquals(0, source.complianceRequests.size, "a aba Relatórios leu antes de ser aberta")

            click("checklists-tab-reports")
            onNodeWithTag("reports-from").assertTextContains("29/10/2026")
            onNodeWithTag("reports-to").assertTextContains("27/11/2026")
            onNodeWithText(ChecklistText.COMPLIANCE).assertExists()
            onNodeWithTag("compliance-row-0").assertTextContains(SECRET_MODEL, substring = true)
            onNodeWithTag("compliance-row-0").assertTextContains("12,5%", substring = true)
            onNodeWithTag("compliance-bar-0").assertRangeInfoEquals(ProgressBarRangeInfo(0.125f, 0f..1f))
            onNodeWithTag("compliance-row-1").assertTextContains("—", substring = true)
            onNodeWithTag("compliance-bar-1").assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f))
            onNodeWithTag("failed-row-0").assertTextContains(SECRET_ITEM, substring = true)
            onNodeWithTag("failed-row-0").assertTextContains("75%", substring = true)

            onNodeWithText(ChecklistText.CHOOSE_ROOM).performScrollTo().assertExists()
            onNodeWithTag("history-room").performScrollTo().assertExists()
            clickInReports("history-room-0")
            onNodeWithTag("history-row-0").assertTextContains("Bruno Lima", substring = true)
            onNodeWithTag("history-row-0").assertTextContains("Concluída", substring = true)
            clickInReports("history-more")
            onNodeWithTag("history-row-1").assertTextContains("Sem executor", substring = true)
            assertEquals(0, count("history-more"))

            click("checklists-tab-executions")
            onNodeWithTag("checklist-row-0").assertExists()
        }

    @Test
    fun withoutReportsReadThereIsNoTab() =
        runComposeUiTest {
            source.executions += execution(1, Status.PENDING, executor = null)
            screen(HOUSEKEEPER)

            assertEquals(0, count("checklists-tab-reports"))
            assertEquals(0, count("checklists-tab-executions"))
            onNodeWithTag("checklist-row-0").assertExists()
            assertEquals(0, source.complianceRequests.size)
        }

    @Test
    fun emptyStatesAndPeriodErrors() =
        runComposeUiTest {
            source.rooms += room(1)
            screen()
            click("checklists-tab-reports")

            onNodeWithTag("compliance-empty").assertExists()
            onNodeWithText(ChecklistText.NO_COMPLETED).assertExists()
            onNodeWithTag("failed-empty").assertExists()
            onNodeWithText(ChecklistText.NO_FAILED).assertExists()
            clickInReports("history-room-0")
            onNodeWithTag("history-empty").performScrollTo().assertExists()
            onNodeWithText(ChecklistText.NO_ROOM_HISTORY).assertExists()
            val reads = source.complianceRequests.size

            type("reports-from", "31/02/2026")
            clickInReports("reports-apply")
            onNodeWithTag("error-from").assertTextContains("Data inválida. Use dd/mm/aaaa.")
            type("reports-from", "20/11/2026")
            type("reports-to", "01/11/2026")
            clickInReports("reports-apply")
            assertEquals(0, count("error-from"))
            onNodeWithTag("error-to").assertTextContains("\"Até\" não pode ser antes de \"De\".")
            assertEquals(reads, source.complianceRequests.size, "o período recusado foi à rede")

            source.complianceError = ApiError.Problem(400, "CHECKLIST_REPORT_PERIOD_INVALID", null, emptyList())
            type("reports-to", "25/11/2026")
            clickInReports("reports-apply")
            onNodeWithTag("reports-message").assertTextContains("O período do relatório de checklists está inválido.")
        }

    @Test
    fun eachReportFailsWithItsOwnRetry() =
        runComposeUiTest {
            source.complianceError = ApiError.Problem(403, "FORBIDDEN", null, emptyList())
            source.failedRows += failed()
            screen()
            click("checklists-tab-reports")

            onNodeWithText(ApiError.Problem(403, "FORBIDDEN", null, emptyList()).userMessage).assertExists()
            onNodeWithTag("failed-row-0").assertExists()
            source.complianceError = null
            source.complianceRows += compliance()
            onNodeWithText(ChecklistText.RETRY).performClick()
            waitForIdle()
            onNodeWithTag("compliance-row-0").assertExists()
        }

    @Test
    fun withoutRoomsReadTheHistoryShowsTheNotice() =
        runComposeUiTest {
            source.rooms += room(1)
            screen(REPORTER - ROOMS_READ)
            click("checklists-tab-reports")

            onNodeWithText(ChecklistText.NO_ROOMS_ACCESS).performScrollTo().assertExists()
            assertEquals(0, count("history-room-0"))
            assertEquals(0, source.roomCalls)
        }

    @Test
    fun roomsFailureOffersTheRetry() =
        runComposeUiTest {
            source.roomsError = IOException("caiu")
            source.rooms += room(1)
            screen()
            click("checklists-tab-reports")

            source.roomsError = null
            onNodeWithText(ChecklistText.RETRY).performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag("history-room-0").performScrollTo().assertExists()
        }
}
