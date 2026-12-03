package com.zeny.desktop.app.management

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.CompletableDeferred
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A tela da simulação do expurgo: botão desabilitado durante a leitura, nada cru na tela, corte no fuso do hotel. */
@OptIn(ExperimentalTestApi::class)
class PurgeSimulationScreenEdgeTest {
    @Test
    fun simulateAgainIsDisabledWhileReadingAndTwoClicksMakeOneMoreRead() =
        runComposeUiTest {
            val source = FakePurgeSimulationSource()
            setContent { ZenyTheme { PurgeSimulationSection(source, "s-1") } }
            waitForIdle()
            val gate = CompletableDeferred<Unit>()
            source.gate = gate
            onNodeWithTag("purge-again").performClick()
            waitForIdle()
            onNodeWithTag("purge-again").assertIsNotEnabled()
            onNodeWithTag("purge-again").performClick()
            waitForIdle()
            assertEquals(2, source.reads)
            gate.complete(Unit)
            waitForIdle()
            onNodeWithTag("purge-again").assertIsEnabled()
            assertEquals(2, source.reads)
        }

    @Test
    fun noTextOnScreenHasJsonFieldNamesOrRawMode() =
        runComposeUiTest {
            val source = FakePurgeSimulationSource(purgeSimulation(mode = "SIMULATE"))
            setContent { ZenyTheme { PurgeSimulationSection(source, "s-1") } }
            waitForIdle()
            val texts =
                onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
                    .fetchSemanticsNodes()
                    .flatMap { node ->
                        node.config
                            .getOrNull(SemanticsProperties.Text)
                            .orEmpty()
                            .map { it.text }
                    }
            assertTrue(texts.size >= SHOWN_TEXTS, texts.toString())
            val raw =
                listOf(
                    "{",
                    "}",
                    "configuredMode",
                    "asOf",
                    "retentionDays",
                    "fnrhHoldCapDays",
                    "notDue",
                    "wouldPurge",
                    "heldInHouse",
                    "heldFnrh",
                    "SIMULATE",
                    "T13:15",
                )
            texts.forEach { text -> raw.forEach { assertTrue(it !in text, "\"$it\" em \"$text\"") } }
        }

    @Test
    fun cutoffWithOffsetIsShownInTheHotelZone() =
        runComposeUiTest {
            val source =
                FakePurgeSimulationSource(
                    purgeSimulation(asOf = "2026-12-02T10:15:30.123456-03:00"),
                    zone = ZoneId.of("America/Manaus"),
                )
            setContent { ZenyTheme { PurgeSimulationSection(source, "s-1") } }
            waitForIdle()
            onNodeWithText("Instante de corte").assertExists()
            onNodeWithText("02/12/2026 09:15").assertExists()
        }

    private companion object {
        /** Título, aviso, nota, quatro linhas (rótulo e valor), seis contagens (rótulo e explicação) e o botão. */
        const val SHOWN_TEXTS = 24
    }
}
