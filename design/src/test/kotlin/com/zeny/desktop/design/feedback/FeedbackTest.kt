package com.zeny.desktop.design.feedback

import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.error.ProblemMapper
import com.zeny.desktop.core.types.ExtensibleEnumLabels
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@OptIn(ExperimentalCoroutinesApi::class)
class FeedbackTest {
    private val labels = ExtensibleEnumLabels(mapOf("DIRTY" to "Suja"))
    private val tones = mapOf("DIRTY" to StatusTone.WARNING)

    @Test
    fun chipShowsLabelOrOutro() {
        assertEquals(ChipModel("Suja", StatusTone.WARNING), chipModel("DIRTY", labels, tones))
        assertEquals(
            ChipModel("Outro (TELEPATHY)", StatusTone.NEUTRAL),
            chipModel("TELEPATHY", labels, tones),
        )
    }

    @Test
    fun errorMessageNeverEchoesCause() {
        val message = errorMessage(ApiError.Network(IOException("boom")))
        assertEquals("Não foi possível falar com o servidor. Confira o endereço e a rede.", message)
        assertFalse(message.contains("boom"))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun stateChangeExposesSafeMessageAndRetry() =
        runComposeUiTest {
            val cause = "causa-interna-sentinela"
            val error = ApiError.Network(IOException(cause))
            val emptyMessage = "Nenhuma reserva encontrada."
            val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
            val withoutFocus = SemanticsMatcher.keyNotDefined(SemanticsProperties.Focused)
            val progress = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
            var state by mutableStateOf(State.LOADING)
            var retries = 0

            setContent {
                ZenyTheme {
                    when (state) {
                        State.LOADING -> LoadingState()
                        State.EMPTY -> EmptyState(emptyMessage)
                        State.ERROR -> ErrorState(error, onRetry = { retries++ })
                    }
                }
            }

            onNodeWithText("Carregando…").assertIsDisplayed().assert(polite and withoutFocus)
            onNode(progress).assertExists()

            runOnIdle { state = State.EMPTY }
            onNodeWithText(emptyMessage).assertIsDisplayed().assert(polite and withoutFocus)
            onNodeWithText("Carregando…").assertDoesNotExist()
            onNode(progress).assertDoesNotExist()
            onNodeWithText("Tentar de novo").assertDoesNotExist()

            runOnIdle { state = State.LOADING }
            onNodeWithText("Carregando…").assertIsDisplayed()
            runOnIdle { state = State.ERROR }
            onNodeWithText(error.userMessage).assertIsDisplayed().assert(polite and withoutFocus)
            onNodeWithText("Carregando…").assertDoesNotExist()
            onNodeWithText(cause, substring = true, useUnmergedTree = true).assertDoesNotExist()
            onAllNodes(polite, useUnmergedTree = true).assertCountEquals(1)

            val retry = onNodeWithText("Tentar de novo")
            retry.assertIsDisplayed().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
            runOnIdle { assertEquals(0, retries) }
            retry.performClick()
            runOnIdle { assertEquals(1, retries) }
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun problemDetailStaysOutsideLiveRegionAndRetryIsManual() =
        runComposeUiTest {
            val sentinel = "Pessoa Sentinela T05"
            val detail = "O hóspede fictício $sentinel está na reserva de teste."
            val fallback = ErrorCatalog.GENERIC_MESSAGE
            val catalogMessage = "O registro não foi encontrado."
            var errorContent by mutableStateOf<(@Composable () -> Unit)?>(null)
            var retries = 0
            val onRetry: () -> Unit = { retries++ }

            setContent { ZenyTheme { errorContent?.invoke() ?: LoadingState() } }

            fun verifyError(
                announcement: String,
                visibleMessage: String,
                content: @Composable () -> Unit,
            ) {
                runOnIdle {
                    errorContent = null
                    retries = 0
                }
                onNodeWithText("Carregando…").assertIsDisplayed()
                runOnIdle { errorContent = content }
                assertErrorAnnouncement(announcement, visibleMessage, sentinel)

                runOnIdle { assertEquals(0, retries) }
                onNodeWithText("Tentar de novo").performClick()
                runOnIdle { assertEquals(1, retries) }
            }

            val unknownProblems =
                listOf(
                    ProblemMapper.fromBody(500, """{"detail":"$detail"}"""),
                    ProblemMapper.fromBody(500, """{"code":"T05_EXEMPLO_NAO_CATALOGADO","detail":"$detail"}"""),
                )
            for (error in unknownProblems) {
                assertEquals(detail, error.userMessage)
                verifyError(fallback, detail) { ErrorState(error, onRetry) }
                verifyError(fallback, detail) { ErrorState(error.userMessage, onRetry) }
            }

            val catalogedError = ProblemMapper.fromBody(404, """{"code":"NOT_FOUND","detail":"$detail"}""")
            verifyError(catalogMessage, catalogMessage) { ErrorState(catalogedError, onRetry) }
        }

    @OptIn(ExperimentalTestApi::class)
    private fun ComposeUiTest.assertErrorAnnouncement(
        announcement: String,
        visibleMessage: String,
        sentinel: String,
    ) {
        val liveRegion = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)
        val insideLiveRegion = liveRegion or hasAnyAncestor(liveRegion)
        val sentinelContent = hasText(sentinel, substring = true) or hasContentDescription(sentinel, substring = true)
        onAllNodes(liveRegion, useUnmergedTree = true).assertCountEquals(1)
        onNode(insideLiveRegion and sentinelContent, useUnmergedTree = true).assertDoesNotExist()

        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        val withoutFocus = SemanticsMatcher.keyNotDefined(SemanticsProperties.Focused)
        onNodeWithText(announcement, useUnmergedTree = true).assertIsDisplayed().assert(polite and withoutFocus)
        if (visibleMessage == announcement) {
            onNode(sentinelContent, useUnmergedTree = true).assertDoesNotExist()
        } else {
            onNodeWithText(visibleMessage, useUnmergedTree = true)
                .assertIsDisplayed()
                .assert(!insideLiveRegion and hasParent(hasAnyChild(liveRegion)))
        }
        onNodeWithText("Tentar de novo", useUnmergedTree = true).assertIsDisplayed().assert(!insideLiveRegion)
    }

    @Test
    fun toastQueueKeepsOrder() =
        runTest {
            val state = ToastState()
            launch { state.show("primeiro", StatusTone.SUCCESS) }
            launch { state.show("segundo", StatusTone.DANGER) }
            runCurrent()

            val first = state.hostState.currentSnackbarData!!
            assertEquals("primeiro" to StatusTone.SUCCESS, first.visuals.toToast())
            first.dismiss()
            runCurrent()

            val second = state.hostState.currentSnackbarData!!
            assertEquals("segundo" to StatusTone.DANGER, second.visuals.toToast())
            second.dismiss()
            runCurrent()
        }

    private fun SnackbarVisuals.toToast(): Pair<String, StatusTone> = message to (this as ToastVisuals).tone

    private enum class State {
        LOADING,
        EMPTY,
        ERROR,
    }
}
