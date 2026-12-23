package com.zeny.desktop.design.layout

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import com.zeny.desktop.design.theme.ZenyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NavStateAttackTest {
    @Test
    fun emptyItemsGiveEmptyState() {
        assertTrue(navState(emptyList(), "x").isEmpty())
    }

    @Test
    fun idMatchIsCaseSensitive() {
        val items = listOf(NavItem("a", "A"), NavItem("A", "Maiúsculo"))
        assertEquals(listOf(true, false), navState(items, "a").map { it.second })
    }

    @Test
    fun emptyStringSelectedMatchesOnlyAnEmptyId() {
        val items = listOf(NavItem("a", "A"), NavItem("", "Vazio"))
        assertEquals(listOf(false, true), navState(items, "").map { it.second })
    }
}

@OptIn(ExperimentalTestApi::class)
class AppScaffoldUiTest {
    private val items = listOf(NavItem("rooms", "Quartos"), NavItem("guests", "Hóspedes"))
    private val allAreas =
        listOf(
            NavItem("recepcao", "Recepção"),
            NavItem("reservas", "Reservas"),
            NavItem("contas", "Contas e caixa"),
            NavItem("hospedes", "Hóspedes"),
            NavItem("governanca", "Governança"),
            NavItem("checklists", "Checklists"),
            NavItem("escala", "Escala"),
            NavItem("fechamento", "Fechamento do dia"),
            NavItem("manutencao", "Manutenção"),
            NavItem("relatorios", "Relatórios"),
            NavItem("gestao", "Gestão"),
        )

    @Test
    fun clickingNavItemCallsOnSelectWithItsIdOnce() =
        runComposeUiTest {
            val picked = mutableListOf<String>()
            setContent {
                ZenyTheme { AppScaffold(items, "rooms", { picked += it }) { Text("conteúdo") } }
            }
            onNodeWithTag("nav-guests").performClick()
            waitForIdle()
            assertEquals(listOf("guests"), picked)
            onNodeWithText("conteúdo").assertExists()
        }

    @Test
    fun selectedItemIsMarkedSelectedAndOthersAreNot() =
        runComposeUiTest {
            setContent { ZenyTheme { AppScaffold(items, "guests", {}) { Text("c") } } }
            onNodeWithTag("nav-guests").assertIsSelected()
            onNodeWithTag("nav-rooms").assertIsNotSelected()
        }

    @Test
    fun topBarIsRendered() =
        runComposeUiTest {
            setContent { ZenyTheme { AppScaffold(items, null, {}, topBar = { Text("barra") }) { Text("c") } } }
            onNodeWithText("barra").assertExists()
        }

    @Test
    fun shortSidebarScrollsIndependentlyToLastArea() =
        runSkikoComposeUiTest(size = Size(1024f, 400f), density = Density(1f)) {
            val picked = mutableListOf<String>()
            showAllAreas { picked += it }

            val topBar = onNodeWithText("topo").assertIsDisplayed()
            val content = onNodeWithText("conteúdo").assertIsDisplayed()
            val topBarBounds = topBar.getBoundsInRoot()
            val contentBounds = content.getBoundsInRoot()
            val management = onNodeWithTag("nav-gestao").assertIsNotDisplayed()
            allAreas.forEach { onNodeWithTag("nav-${it.id}").assertIsNotSelected() }

            management.performScrollTo().assertIsDisplayed().assertIsNotSelected()
            assertEquals(management.getUnclippedBoundsInRoot(), management.getBoundsInRoot())
            onNodeWithTag("scaffold-nav-scroll").assert(hasScrollAction())
            assertEquals(topBarBounds, topBar.getBoundsInRoot())
            assertEquals(contentBounds, content.getBoundsInRoot())
            runOnIdle { assertTrue(picked.isEmpty()) }

            management.performClick().assertIsSelected()
            runOnIdle { assertEquals(listOf("gestao"), picked) }
        }

    @Test
    fun shortSidebarFollowsKeyboardFocusToLastArea() =
        runSkikoComposeUiTest(size = Size(1024f, 400f), density = Density(1f)) {
            val picked = mutableListOf<String>()
            showAllAreas { picked += it }

            val management = onNodeWithTag("nav-gestao").assertIsNotDisplayed()
            onNodeWithTag("nav-recepcao").performSemanticsAction(SemanticsActions.RequestFocus)
            for (area in allAreas.dropLast(1)) {
                onNodeWithTag("nav-${area.id}").assertIsFocused().performKeyInput { pressKey(Key.Tab) }
            }

            management.assertIsFocused().assertIsDisplayed().assertIsNotSelected()
            assertEquals(management.getUnclippedBoundsInRoot(), management.getBoundsInRoot())
            runOnIdle { assertTrue(picked.isEmpty()) }

            management.performKeyInput { pressKey(Key.Enter) }
            management.assertIsSelected()
            runOnIdle { assertEquals(listOf("gestao"), picked) }
        }

    private fun ComposeUiTest.showAllAreas(onSelect: (String) -> Unit) {
        setContent {
            var selected by remember { mutableStateOf("area-ausente") }
            ZenyTheme {
                AppScaffold(
                    items = allAreas,
                    selected = selected,
                    onSelect = {
                        selected = it
                        onSelect(it)
                    },
                    topBar = { Text("topo") },
                ) {
                    Text("conteúdo")
                }
            }
        }
    }
}
