package com.zeny.desktop.app.reception

import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test

private const val WARNING =
    "A caução no terminal não é liberada sozinha: libere pela seção \"Cauções integradas\" da conta."

/** O aviso do desfazer check-in cita a caução integrada só quando a opção estaria disponível. */
@OptIn(ExperimentalTestApi::class)
class UndoCheckInDepositWarningTest {
    private fun ComposeUiTest.dialog(available: Boolean) {
        setContent {
            val scope = rememberCoroutineScope()
            val option =
                StayDepositOptionState(
                    if (available) setOf("billing.payments.receive") else emptySet(),
                    null,
                    true,
                    scope,
                ) {}
            val state = UndoCheckInState(FakeReceptionSource(), scope, "res-1", { it.run(null) }, option) {}
            ZenyTheme { UndoCheckInDialog(state, "R-1") {} }
        }
        waitForIdle()
    }

    @Test
    fun warningAppearsWhenTheOptionWouldBeAvailable() =
        runComposeUiTest {
            dialog(available = true)
            onNodeWithTag("undo-deposit-warning").assertExists()
            onNodeWithText(WARNING).assertExists()
        }

    @Test
    fun withoutTheOptionTheDialogIsTheOneOfToday() =
        runComposeUiTest {
            dialog(available = false)
            onNodeWithTag("undo-deposit-warning").assertDoesNotExist()
        }
}
