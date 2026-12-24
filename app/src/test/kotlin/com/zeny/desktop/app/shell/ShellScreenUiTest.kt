package com.zeny.desktop.app.shell

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import com.zeny.desktop.app.cashier.CashierSource
import com.zeny.desktop.app.cashier.FakeCashierSource
import com.zeny.desktop.app.cashier.shiftOf
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.HotelInfo
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ShellScreenUiTest {
    private class FakeConnection(
        var me: () -> Me = { Me("u-1", "ana", "Ana Souza", setOf("rooms.status.read", "guests.profiles.read")) },
        private val cashier: CashierSource? = null,
        private val hotelName: String = "Hotel Mar Azul",
    ) : ServerConnection {
        override val state = MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false))

        override suspend fun login(
            login: String,
            password: String,
        ) = error("não usado")

        override suspend fun changePassword(
            current: String,
            new: String,
        ) = error("não usado")

        override suspend fun retryPasswordChangeRefresh() = error("não usado")

        override suspend fun logout() = error("não usado")

        override suspend fun me(): Me = me.invoke()

        override suspend fun hotel(): HotelInfo = HotelInfo(hotelName, configured = true)

        override suspend fun businessDate(): BusinessDate = BusinessDate(LocalDate.of(2026, 3, 7))

        override suspend fun grant(
            required: ApiError.ApprovalRequired,
            input: ApprovalInput,
        ): String = error("não usado")

        override fun cashierSource(): CashierSource? = cashier

        override fun close() = Unit
    }

    private val withManagement =
        Me("u-1", "ana", "Ana Souza", setOf("rooms.status.read", "guests.profiles.read", "iam.users.manage"))

    private fun ComposeUiTest.shell(
        connection: FakeConnection,
        devMode: Boolean,
        onLogout: () -> Unit = {},
        onMySessions: (() -> Unit)? = null,
        notifications: @Composable () -> Unit = {},
    ) {
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { ShellState(connection, devMode, scope) }
            ZenyTheme { ShellScreen(state, onLogout, notifications, onMySessions) }
        }
        waitForIdle()
    }

    @Test
    fun headerShowsHotelBusinessDateUserAndLogout() =
        runComposeUiTest {
            var logouts = 0
            shell(FakeConnection(), devMode = false, onLogout = { logouts++ })

            onNodeWithText("Hotel Mar Azul").assertExists()
            onNodeWithText("Data operacional: 07/03/2026").assertExists()
            onNodeWithText("Ana Souza").assertExists()
            onNodeWithText("Sair").performClick()
            assertEquals(1, logouts)
        }

    @Test
    fun shortHeaderKeepsSessionActionsInTabOrder() =
        runSkikoComposeUiTest(size = Size(1024f, 540f), density = Density(1f)) {
            var logouts = 0
            var meCalls = 0
            val operatorName = "Ana Souza da Costa e Silva ".repeat(12)
            val cashier = FakeCashierSource()
            cashier.current = { shiftOf(number = "CX-0002", cashPointName = "Bar") }
            val connection =
                FakeConnection(
                    me = {
                        meCalls++
                        Me("u-1", "ana", operatorName, setOf("billing.cashier.operate", "rooms.status.read"))
                    },
                    cashier = cashier,
                    hotelName = "Grande Hotel das Águas Cristalinas ".repeat(12),
                )
            shell(
                connection,
                devMode = false,
                onLogout = { logouts++ },
                onMySessions = {},
                notifications = { TextButton(onClick = {}) { Text("Sino de teste") } },
            )

            val date = onNodeWithText("Data operacional: 07/03/2026").assertIsDisplayed()
            val bell = onNodeWithText("Sino de teste").assertIsDisplayed()
            val sessions = onNodeWithText("Minhas sessões").assertIsDisplayed()
            val logout = onNodeWithText("Sair").assertIsDisplayed()
            onNodeWithText("Turno CX-0002 aberto · Bar").assertIsDisplayed()
            onAllNodesWithText("Sino de teste").assertCountEquals(1)
            assertTrue(date.getBoundsInRoot().bottom <= bell.getBoundsInRoot().top, "Ações abaixo do contexto")
            for (node in listOf(date, bell, sessions, logout)) {
                assertEquals(node.getUnclippedBoundsInRoot(), node.getBoundsInRoot())
            }

            val lastArea = onNodeWithTag("nav-governanca")
            lastArea.performSemanticsAction(SemanticsActions.RequestFocus)
            lastArea.assertIsFocused().performKeyInput { pressKey(Key.Tab) }
            bell.assertIsFocused().performKeyInput { pressKey(Key.Tab) }
            sessions.assertIsFocused().performKeyInput { pressKey(Key.Tab) }
            logout.assertIsFocused()
            runOnIdle { assertEquals(0, logouts) }

            logout.performKeyInput { pressKey(Key.Enter) }
            runOnIdle {
                assertEquals(1, logouts)
                assertEquals(1, meCalls)
            }
        }

    @Test
    fun wideHeaderKeepsContextAndActionsInTheSameRowAt960Dp() =
        runSkikoComposeUiTest(size = Size(1152f, 540f), density = Density(1f)) {
            // 192 dp da lateral e 960 dp disponíveis para o topo.
            shell(FakeConnection(), devMode = false, onMySessions = {})

            val date = onNodeWithText("Data operacional: 07/03/2026").assertIsDisplayed().getBoundsInRoot()
            val logout = onNodeWithText("Sair").assertIsDisplayed().getBoundsInRoot()
            assertTrue(date.right <= logout.left)
            assertTrue(date.top < logout.bottom && logout.top < date.bottom)
        }

    @Test
    fun mySessionsAppearsForAnyActiveSessionWithoutPermission() =
        runComposeUiTest {
            var opened = 0
            val noPermissions = Me("u-1", "ana", "Ana Souza", emptySet())
            shell(FakeConnection(me = { noPermissions }), devMode = false, onMySessions = { opened++ })

            onNodeWithText("Minhas sessões").assertExists()
            onNodeWithText("Sair").assertExists()
            onNodeWithText("Minhas sessões").performClick()
            assertEquals(1, opened)
        }

    @Test
    fun withoutThePortMySessionsDoesNotAppear() =
        runComposeUiTest {
            shell(FakeConnection(), devMode = false)

            onNodeWithText("Minhas sessões").assertDoesNotExist()
        }

    @Test
    fun devModeListsEveryAreaWithoutComingSoonMarks() =
        runComposeUiTest {
            shell(FakeConnection(me = { withManagement }), devMode = true)

            onNodeWithText("Gestão").assertExists()
            onNodeWithText("Gestão (em breve)").assertDoesNotExist()
            onNodeWithText("Hóspedes").assertExists()
            onNodeWithText("Governança").assertExists()
            onNodeWithText("Recepção (em breve)").assertDoesNotExist()
            onNodeWithText("Selecione uma área no menu.").assertExists()
        }

    @Test
    fun releaseShowsManagementNowThatItHasAScreen() =
        runComposeUiTest {
            shell(FakeConnection(me = { withManagement }), devMode = false)

            onNodeWithText("Gestão").assertExists()
            onNodeWithText("Hóspedes").assertExists()
            onNodeWithText("Governança").assertExists()
            onNodeWithText("Selecione uma área no menu.").assertExists()
        }

    @Test
    fun meErrorShowsMessageRetryAndKeepsLogout() =
        runSkikoComposeUiTest(size = Size(1024f, 540f), density = Density(1f)) {
            val connection = FakeConnection(me = { throw ApiError.Network(RuntimeException("sem rede")) })
            var logouts = 0
            shell(connection, devMode = false, onLogout = { logouts++ })

            onNodeWithText(ApiError.Network(RuntimeException()).userMessage).assertExists()
            onAllNodes(hasAnyAncestor(hasTestTag("scaffold-nav-scroll")) and hasClickAction()).assertCountEquals(0)
            onNodeWithText("Sair").assertIsDisplayed().performClick()
            assertEquals(1, logouts)

            connection.me = { Me("u-1", "ana", "Ana Souza", emptySet()) }
            onNodeWithText("Tentar de novo").performClick()
            waitForIdle()

            onNodeWithText("Tentar de novo").assertDoesNotExist()
            onNodeWithText("Ana Souza").assertExists()
        }

    @Test
    fun shiftTextForEachIndicator() {
        assertEquals("Turno CX-0001 aberto · Recepção", shiftText(ShiftIndicator.Open("CX-0001", "Recepção")))
        assertEquals("Sem turno aberto", shiftText(ShiftIndicator.None))
        assertEquals("Turno não verificado", shiftText(ShiftIndicator.Unknown))
        assertNull(shiftText(ShiftIndicator.Hidden))
    }

    @Test
    fun headerShowsTheShiftOfTheOperator() =
        runComposeUiTest {
            val cashier = FakeCashierSource()
            cashier.current = { shiftOf(number = "CX-0002", cashPointName = "Bar") }
            val operator = { Me("u-1", "ana", "Ana Souza", setOf("rooms.status.read", "billing.cashier.operate")) }
            shell(FakeConnection(me = operator, cashier = cashier), devMode = false)

            onNodeWithText("Turno CX-0002 aberto · Bar").assertExists()
        }

    @Test
    fun headerSaysUnverifiedWhenTheShiftReadFails() =
        runComposeUiTest {
            val cashier = FakeCashierSource()
            cashier.current = { throw ApiError.Network(RuntimeException("sem rede")) }
            val operator = { Me("u-1", "ana", "Ana Souza", setOf("rooms.status.read", "billing.cashier.operate")) }
            shell(FakeConnection(me = operator, cashier = cashier), devMode = false)

            onNodeWithText("Turno não verificado").assertExists()
            onNodeWithText("Governança").assertExists()
            onNodeWithText("Tentar de novo").assertDoesNotExist()
        }

    @Test
    fun headerHidesTheShiftWithoutOperate() =
        runComposeUiTest {
            val cashier = FakeCashierSource()
            cashier.current = { shiftOf() }
            shell(FakeConnection(cashier = cashier), devMode = false)

            onNodeWithText("Turno", substring = true).assertDoesNotExist()
            assertEquals(0, cashier.currentCalls)
        }
}
