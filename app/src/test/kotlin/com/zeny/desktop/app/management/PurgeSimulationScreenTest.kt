package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.design.theme.ZenyTheme
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class PurgeSimulationScreenTest {
    @Test
    fun showsTheFixedTextsAndTheSixCountsWithoutRawFields() =
        runComposeUiTest {
            val source = FakePurgeSimulationSource()
            setContent { ZenyTheme { PurgeSimulationSection(source, "s-1") } }
            waitForIdle()
            listOf(
                "Simulação do expurgo dos dados sensíveis da FNRH",
                "Esta consulta só conta: nenhum dado é apagado. Cada simulação fica registrada na trilha de auditoria.",
                "Ligar ou mudar o modo é configuração do servidor.",
                "Simulação — o job só conta, sem apagar",
                "30 dias depois do último check-out ou da gravação do dado",
                "45 dias a mais para uma submissão da FNRH com falha",
                "02/12/2026 10:15",
                "No prazo: 11",
                "Titulares ainda dentro do prazo.",
                "A expurgar: 22",
                "Titulares cujos dados sensíveis seriam apagados agora (inclui os que passaram do teto).",
                "A expurgar depois do teto: 33",
                "Incluídos em \"A expurgar\": a FNRH ainda está pendente, mas o teto passou.",
                "Retidos por estadia: 44",
                "Prazo vencido, mas com estadia em curso.",
                "Retidos pela FNRH pendente: 55",
                "Submissão da FNRH pendente; não há teto.",
                "Retidos pela FNRH com falha: 66",
                "Submissão da FNRH com falha; retidos até o teto.",
                "Simular de novo",
            ).forEach { onNodeWithText(it).assertExists() }
            assertEquals(1, source.reads)
        }

    @Test
    fun unknownModeAndZerosAreShown() =
        runComposeUiTest {
            val source = FakePurgeSimulationSource(purgeSimulation("ARCHIVE", counts = List(6) { 0 }))
            setContent { ZenyTheme { PurgeSimulationSection(source, "s-1") } }
            waitForIdle()
            onNodeWithText("Outro (ARCHIVE)").assertExists()
            onNodeWithText("No prazo: 0").assertExists()
            onNodeWithText("Retidos pela FNRH com falha: 0").assertExists()
        }

    @Test
    fun simulateAgainReadsAgain() =
        runComposeUiTest {
            val source = FakePurgeSimulationSource()
            setContent { ZenyTheme { PurgeSimulationSection(source, "s-1") } }
            waitForIdle()
            onNodeWithTag("purge-again").performClick()
            waitForIdle()
            assertEquals(2, source.reads)
        }

    @Test
    fun forbiddenHasNoRetryButton() =
        runComposeUiTest {
            val denied = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val source = FakePurgeSimulationSource(failure = denied)
            setContent { ZenyTheme { PurgeSimulationSection(source, "s-1") } }
            waitForIdle()
            onNodeWithText(denied.userMessage).assertExists()
            onNodeWithText("Tentar de novo").assertDoesNotExist()
        }

    @Test
    fun networkFailureRetryReads() =
        runComposeUiTest {
            val source = FakePurgeSimulationSource(failure = IOException("sem rede"))
            setContent { ZenyTheme { PurgeSimulationSection(source, "s-1") } }
            waitForIdle()
            source.failure = null
            onNodeWithText("Tentar de novo").performClick()
            waitForIdle()
            assertEquals(2, source.reads)
            onNodeWithText("No prazo: 11").assertExists()
            onNodeWithText("Tentar de novo").assertDoesNotExist()
        }
}
