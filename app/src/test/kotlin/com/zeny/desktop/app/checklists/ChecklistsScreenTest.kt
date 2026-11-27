package com.zeny.desktop.app.checklists

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.guests.samplePng
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PhotoUpload
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse.Status
import com.zeny.desktop.sdk.model.ChecklistItemDto.Type
import kotlinx.coroutines.CompletableDeferred
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import com.zeny.desktop.sdk.model.ChecklistAnswerResponse.Check as AnswerCheck
import com.zeny.desktop.sdk.model.ChecklistAnswerResponse.ItemType as AnswerType

private val SCREEN_VERSION = versionOf(item("ok", Type.CHECK, required = true), item("photo", Type.PHOTO))

/** A área na tela: a lista com os filtros e as ações, o diálogo "Nova execução" e a execução aberta. */
@OptIn(ExperimentalTestApi::class)
class ChecklistsScreenTest {
    private val source = FakeChecklistsSource()
    private val photos = FakePhotoPort()

    private fun ComposeUiTest.screen(permissions: Set<String> = HOUSEKEEPER) {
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
            LaunchedEffect(list) { list.open() }
            DisposableEffect(list, execution) {
                onDispose {
                    list.close()
                    execution.close()
                }
            }
            ZenyTheme { ChecklistsScreen(list, execution) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    /** Um campo do formulário, que fica numa área com rolagem. */
    private fun ComposeUiTest.clickInForm(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.count(tag: String): Int = onAllNodesWithTag(tag).fetchSemanticsNodes().size

    @Test
    fun theListShowsFiltersRowsAndActions() =
        runComposeUiTest {
            source.templates += template(1, "Vistoria da UH")
            source.pageSize = 1
            source.put(detail(execution(1, Status.PENDING, executor = null), SCREEN_VERSION))
            source.put(detail(execution(2, Status.IN_PROGRESS), SCREEN_VERSION))
            source.put(detail(execution(3, Status.IN_PROGRESS), SCREEN_VERSION))
            screen()

            onNodeWithTag("checklists-filter-PENDING").assertIsSelected()
            onNodeWithTag("checklist-row-0").assertTextContains("Vistoria da UH", substring = true)
            onNodeWithTag("checklist-row-0").assertTextContains("Pendente", substring = true)
            onNodeWithTag("checklist-row-0").assertTextContains("Sem executor", substring = true)
            onNodeWithTag("checklist-assume-0").assertExists()
            assertEquals(0, count("checklist-open-0"), "a pendente oferece Abrir")
            onNodeWithTag("checklist-new").assertExists()
            onNodeWithText("Pendentes").assertExists()
            onNodeWithText("Em andamento").assertExists()
            onNodeWithText("Concluídas").assertExists()

            click("checklists-filter-IN_PROGRESS")
            onNodeWithTag("checklist-row-0").assertTextContains("Executor: Ana Souza", substring = true)
            onNodeWithTag("checklist-open-0").assertExists()
            assertEquals(0, count("checklist-assume-0"))
            click("checklists-more")
            onNodeWithTag("checklist-row-1").assertExists()
            assertEquals(0, count("checklists-more"))

            click("checklists-filter-COMPLETED")
            onNodeWithTag("checklists-empty").assertExists()
            onNodeWithText("Nenhuma execução.").assertExists()
            val reads = source.executionRequests.size
            click("checklists-refresh")
            assertEquals(reads + 1, source.executionRequests.size, "Atualizar não releu")
        }

    @Test
    fun withoutTemplatesReadThereIsNoNewExecution() =
        runComposeUiTest {
            screen(HOUSEKEEPER - TEMPLATES_READ)

            assertEquals(0, count("checklist-new"))
        }

    @Test
    fun newExecutionStartsAnswersAndCompletes() =
        runComposeUiTest {
            source.templates += listOf(template(1, "Vistoria da UH"), template(2, "Rascunho", published = null))
            source.started = detail(execution(1), SCREEN_VERSION)
            photos.stored[PHOTO_ID] = samplePng()
            photos.picks += PhotoPick.Picked(PhotoUpload(samplePng(), "png"))
            screen()

            click("checklist-new")
            onNodeWithText("Modelo").assertExists()
            assertEquals(0, count("checklist-template-1"), "modelo sem versão publicada oferecido")
            onNodeWithTag("checklist-start").assertIsNotEnabled()
            click("checklist-template-0")
            click("checklist-start")

            onNodeWithTag("checklist-save").assertExists()
            clickInForm("checklist-check-ok-OK")
            clickInForm("checklist-photo-photo")
            click("checklist-complete")

            assertEquals(listOf(executionId(1)), source.completes)
            onNodeWithTag("checklist-execution-message").assertTextContains(ChecklistText.COMPLETED)
            onNodeWithTag("checklist-situation").assertTextContains("Concluída")
            assertEquals(0, count("checklist-save"), "a concluída oferece Salvar")
            assertEquals(0, count("checklist-complete"))
            onNodeWithTag("checklist-photo-image-photo").performScrollTo().assertExists()
        }

    @Test
    fun aTakenRoutineShowsTheMessage() =
        runComposeUiTest {
            source.put(detail(execution(1, Status.PENDING, executor = null), null))
            source.assumeError = ApiError.Problem(409, "CHECKLIST_EXECUTION_ALREADY_STARTED", null, emptyList())
            screen()

            click("checklist-assume-0")

            onNodeWithTag("checklist-execution-message").assertTextContains(ChecklistText.TAKEN)
        }

    @Test
    fun theCompletedOpensReadOnly() =
        runComposeUiTest {
            photos.stored[PHOTO_ID] = samplePng()
            source.put(
                detail(
                    execution(1, Status.COMPLETED),
                    SCREEN_VERSION,
                    listOf(
                        answer("ok", AnswerType.CHECK, check = AnswerCheck.NOT_OK),
                        answer("photo", AnswerType.PHOTO, photoFileId = PHOTO_ID),
                    ),
                ),
            )
            screen()
            click("checklists-filter-COMPLETED")

            click("checklist-open-0")

            onNodeWithTag("checklist-answer-ok").assertTextContains("Não OK")
            onNodeWithTag("checklist-photo-image-photo").performScrollTo().assertExists()
            assertEquals(0, count("checklist-save"))
            click("checklist-back")
            onNodeWithTag("checklist-row-0").assertExists()
        }

    /** Com a gravação em voo, o formulário fica só para leitura: nada digitado no intervalo se perde. */
    @Test
    fun theFormIsReadOnlyWhileSaving() =
        runComposeUiTest {
            source.put(detail(execution(1, Status.IN_PROGRESS), SCREEN_VERSION))
            screen()
            click("checklists-filter-IN_PROGRESS")
            click("checklist-open-0")
            clickInForm("checklist-check-ok-OK")
            source.nextReplace = CompletableDeferred()
            val saving = source.nextReplace

            click("checklist-save")

            assertEquals(0, count("checklist-note-ok"), "o formulário seguiu editável com a gravação em voo")
            assertEquals(0, count("checklist-check-ok-OK"))
            saving?.complete(Unit)
            waitForIdle()
            onNodeWithTag("checklist-note-ok").performScrollTo().assertExists()
            onNodeWithTag("checklist-execution-message").assertTextContains(ChecklistText.SAVED)
        }
}
