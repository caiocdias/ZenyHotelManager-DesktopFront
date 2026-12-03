package com.zeny.desktop.app.reception

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.design.theme.ZenyTheme
import java.io.IOException
import kotlin.test.Test

/**
 * O aviso do desfazer check-in depende da leitura assíncrona dos terminais (o `AppRoot` cria a opção e chama `load()`):
 * sem TEF na estação, ele aparece quando a lista chega com terminal e não aparece quando ela vem vazia ou falha.
 */
@OptIn(ExperimentalTestApi::class)
class UndoCheckInDepositLoadTest {
    private val receipts = FakeReceiptRequestSource()

    private fun ComposeUiTest.dialog(permissions: Set<String> = setOf("billing.payments.receive")) {
        setContent {
            val scope = rememberCoroutineScope()
            val option = remember { StayDepositOptionState(permissions, receipts, false, scope) {} }
            val state =
                remember { UndoCheckInState(FakeReceptionSource(), scope, "res-1", { it.run(null) }, option) {} }
            LaunchedEffect(Unit) { option.load() }
            ZenyTheme { UndoCheckInDialog(state, "R-1") {} }
        }
        waitForIdle()
    }

    @Test
    fun warningAppearsOnceTheTerminalListArrives() =
        runComposeUiTest {
            receipts.terminals = { listOf("POS-1") }
            dialog()
            onNodeWithTag("undo-deposit-warning").assertExists()
        }

    @Test
    fun noWarningWhenTheListIsEmptyAndThereIsNoTef() =
        runComposeUiTest {
            receipts.terminals = { emptyList() }
            dialog()
            onNodeWithTag("undo-deposit-warning").assertDoesNotExist()
        }

    @Test
    fun noWarningWhenTheListReadFails() =
        runComposeUiTest {
            receipts.terminals = { throw IOException("rede") }
            dialog()
            onNodeWithTag("undo-deposit-warning").assertDoesNotExist()
        }

    @Test
    fun noWarningWithoutThePermissionEvenWithTerminals() =
        runComposeUiTest {
            receipts.terminals = { listOf("POS-1") }
            dialog(permissions = emptySet())
            onNodeWithTag("undo-deposit-warning").assertDoesNotExist()
        }
}
