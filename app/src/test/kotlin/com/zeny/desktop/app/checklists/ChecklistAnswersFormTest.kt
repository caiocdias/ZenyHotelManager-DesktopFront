package com.zeny.desktop.app.checklists

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties.Selected
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.guests.samplePng
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ChecklistAnswersRejected
import com.zeny.desktop.core.facade.ChecklistCheck
import com.zeny.desktop.core.facade.PhotoUpload
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.ChecklistAnswerResponse
import com.zeny.desktop.sdk.model.ChecklistItemDto.Type
import com.zeny.desktop.sdk.model.ChecklistVersionResponse
import kotlinx.coroutines.CompletableDeferred
import java.io.IOException
import java.math.BigDecimal
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import com.zeny.desktop.sdk.model.ChecklistAnswerResponse.Check as AnswerCheck
import com.zeny.desktop.sdk.model.ChecklistAnswerResponse.ItemType as AnswerType

private val ALL_TYPES =
    version(
        "Quarto" to
            listOf(
                item("check", Type.CHECK, required = true),
                item("qty", Type.QUANTITY, unit = "un"),
                item("num", Type.NUMBER),
                item("txt", Type.TEXT),
            ),
        "Banheiro" to
            listOf(
                item("one", Type.SINGLE_CHOICE, options = listOf("a", "b")),
                item("many", Type.MULTI_CHOICE, options = listOf("x", "y")),
                item("photo", Type.PHOTO),
                item("hidden", Type.TEXT, visibleWhen = "check" to "NOT_OK"),
            ),
    )

/** O formulário de respostas na tela: os campos por tipo, os erros, a foto e a leitura. */
@OptIn(ExperimentalTestApi::class)
class ChecklistAnswersFormTest {
    private val photos = FakePhotoPort()

    private fun ComposeUiTest.form(
        version: ChecklistVersionResponse = ALL_TYPES,
        answers: List<ChecklistAnswerResponse> = emptyList(),
        readOnly: Boolean = false,
    ): ChecklistAnswersState {
        val holder = arrayOfNulls<ChecklistAnswersState>(1)
        setContent {
            val scope = rememberCoroutineScope()
            val state =
                remember { ChecklistAnswersState(version, answers, photos, scope, EmptyCoroutineContext) }
            holder[0] = state
            DisposableEffect(state) { onDispose { state.close() } }
            ZenyTheme {
                Box(Modifier.verticalScroll(rememberScrollState())) { ChecklistAnswersForm(state, readOnly) }
            }
        }
        waitForIdle()
        return checkNotNull(holder[0])
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.type(
        tag: String,
        text: String,
    ) {
        onNodeWithTag(tag).performScrollTo().performTextInput(text)
        waitForIdle()
    }

    private fun ComposeUiTest.absent(tag: String) {
        assertEquals(0, onAllNodesWithTag(tag).fetchSemanticsNodes().size, "$tag na tela")
    }

    @Test
    fun everyTypeIsEditedByItsTags() =
        runComposeUiTest {
            val state = form()

            click("checklist-check-check-NOT_OK")
            type("checklist-number-qty", "2,5")
            type("checklist-number-num", "-1")
            type("checklist-text-txt", "Cortina")
            click("checklist-choice-one-b")
            click("checklist-choice-many-y")
            type("checklist-note-check", "Lâmpada")

            onNodeWithTag("checklist-check-check-NOT_OK").assertIsSelected()
            onNodeWithTag("checklist-choice-one-b").assertIsSelected()
            assertEquals(ChecklistCheck.NOT_OK, state.item("check").check)
            assertEquals(BigDecimal("2.5"), state.answers().first { it.itemKey == "qty" }.quantity)
            assertEquals(BigDecimal("-1"), state.answers().first { it.itemKey == "num" }.number)
            assertEquals("Cortina", state.item("txt").input)
            assertEquals("b", state.item("one").choice)
            assertEquals(listOf("y"), state.item("many").choices)
            assertEquals("Lâmpada", state.item("check").note)
            onNodeWithTag("checklist-item-hidden").assertExists()
            onNodeWithText("Quarto").assertExists()
            onNodeWithText("Banheiro").assertExists()
        }

    @Test
    fun hiddenItemsAreNotShown() =
        runComposeUiTest {
            form()

            absent("checklist-item-hidden")
            absent("checklist-text-hidden")
            click("checklist-check-check-NOT_OK")
            onNodeWithTag("checklist-item-hidden").assertExists()
        }

    @Test
    fun errorsGoUnderTheirItemsAndTheRestToTheMessage() =
        runComposeUiTest {
            val state = form()

            type("checklist-number-qty", "1e3")
            onNodeWithTag("error-qty").assertTextContains(ChecklistText.QUANTITY_INVALID)

            runOnIdle { state.validate() }
            waitForIdle()
            onNodeWithTag("error-check").assertTextContains(ChecklistText.REQUIRED)

            runOnIdle {
                state.showRejected(
                    ChecklistAnswersRejected(mapOf("txt" to "Texto longo."), listOf("Recusado.")),
                )
            }
            waitForIdle()
            onNodeWithTag("error-txt").assertTextContains("Texto longo.")
            onNodeWithTag("checklist-form-message").assertTextContains("Recusado.")
        }

    @Test
    fun noteShowsTheGuestDataWarning() =
        runComposeUiTest {
            form()

            type("checklist-note-txt", "abc")

            val inTxt = hasAnyAncestor(hasTestTag("checklist-item-txt"))
            onNode(hasText(ChecklistText.NOTE_WARNING) and inTxt, useUnmergedTree = true).assertExists()
            onNode(hasText("3/500") and inTxt, useUnmergedTree = true).assertExists()
            val warnings = onAllNodes(hasText(ChecklistText.NOTE_WARNING), useUnmergedTree = true)
            assertEquals(7, warnings.fetchSemanticsNodes().size, "um aviso por item visível")
        }

    @Test
    fun photoIsChosenRetriedAndRemoved() =
        runComposeUiTest {
            photos.stored[PHOTO_ID] = samplePng()
            val failing = CompletableDeferred<String>()
            photos.nextUpload = failing
            photos.picks += PhotoPick.Picked(PhotoUpload(samplePng(), "png"))
            val state = form()
            onNodeWithTag("checklist-photo-photo").assertTextContains(ChecklistText.CHOOSE_PHOTO)

            click("checklist-photo-photo")

            onNodeWithTag("checklist-photo-photo").assertIsNotEnabled()
            failing.completeExceptionally(ApiError.Network(IOException("rede caiu")))
            waitForIdle()
            onNodeWithTag("error-photo").assertExists()

            photos.nextUpload = CompletableDeferred(PHOTO_ID)
            click("checklist-photo-retry-photo")

            assertEquals(PHOTO_ID, state.item("photo").photoFileId)
            absent("checklist-photo-retry-photo")
            onNodeWithTag("checklist-photo-image-photo").assertExists()
            onNodeWithTag("checklist-photo-photo").assertTextContains(ChecklistText.CHANGE_PHOTO)

            click("checklist-photo-remove-photo")

            assertNull(state.item("photo").photoFileId)
            absent("checklist-photo-image-photo")
            absent("checklist-photo-remove-photo")
        }

    @Test
    fun photoMissingFromTheDeviceIsWarnedInTheItem() =
        runComposeUiTest {
            form(answers = listOf(answer("photo", AnswerType.PHOTO, photoMissing = true)))

            onNodeWithTag("checklist-item-photo").performScrollTo()
            onNodeWithText(ChecklistText.PHOTO_MISSING, useUnmergedTree = true).assertExists()
            onNodeWithText(ChecklistText.PHOTO_MISSING_LOST_ON_SAVE, useUnmergedTree = true).assertExists()
        }

    @Test
    fun readOnlyHasNoEditableFieldsAndShowsThePhoto() =
        runComposeUiTest {
            photos.stored[PHOTO_ID] = samplePng()
            form(
                answers =
                    listOf(
                        answer("check", AnswerType.CHECK, check = AnswerCheck.NOT_OK, note = "Lâmpada"),
                        answer("qty", AnswerType.QUANTITY, quantity = 2.5),
                        answer("one", AnswerType.SINGLE_CHOICE, choice = "b"),
                        answer("many", AnswerType.MULTI_CHOICE, choices = listOf("x", "y")),
                        answer("hidden", AnswerType.TEXT, text = "Mancha"),
                        answer("photo", AnswerType.PHOTO, photoFileId = PHOTO_ID),
                    ),
                readOnly = true,
            )

            val editable = hasSetTextAction() or (hasClickAction() and SemanticsMatcher.keyIsDefined(Selected))
            assertEquals(0, onAllNodes(editable).fetchSemanticsNodes().size, "campo editável na leitura")
            for (key in listOf("check", "qty", "num", "txt", "one", "many", "photo")) {
                onNodeWithTag("checklist-item-$key").assertExists()
                absent("checklist-number-$key")
                absent("checklist-text-$key")
                absent("checklist-note-$key")
                absent("checklist-photo-$key")
                absent("checklist-photo-remove-$key")
            }
            absent("checklist-check-check-OK")
            absent("checklist-choice-one-a")
            onNodeWithTag("checklist-answer-check").assertTextContains("Não OK")
            onNodeWithTag("checklist-answer-qty").assertTextContains("2,5 un")
            onNodeWithTag("checklist-answer-one").assertTextContains("Opção b")
            onNodeWithTag("checklist-answer-many").assertTextContains("Opção x, Opção y")
            onNodeWithTag("checklist-answer-num").assertTextContains(ChecklistText.NO_ANSWER)
            onNodeWithText("Lâmpada", substring = true, useUnmergedTree = true).assertExists()
            onNodeWithTag("checklist-item-hidden").assertExists()
            onNodeWithTag("checklist-photo-image-photo").performScrollTo().assertExists()
            assertEquals(listOf(PHOTO_ID), photos.downloads)
            assertEquals(0, onAllNodes(hasTestTag("checklist-form-message")).fetchSemanticsNodes().size)
        }

    /** Um valor de escolha fora das opções do modelo nunca aparece cru: na leitura, é "Sem resposta". */
    @Test
    fun aChoiceWithoutLabelIsShownAsNoAnswer() =
        runComposeUiTest {
            form(
                answers =
                    listOf(
                        answer("one", AnswerType.SINGLE_CHOICE, choice = "valor-cru"),
                        answer("many", AnswerType.MULTI_CHOICE, choices = listOf("outro-cru")),
                    ),
                readOnly = true,
            )

            onNodeWithTag("checklist-answer-one").assertTextContains(ChecklistText.NO_ANSWER)
            onNodeWithTag("checklist-answer-many").assertTextContains(ChecklistText.NO_ANSWER)
            onNodeWithText("valor-cru", substring = true, useUnmergedTree = true).assertDoesNotExist()
            onNodeWithText("outro-cru", substring = true, useUnmergedTree = true).assertDoesNotExist()
        }
}
