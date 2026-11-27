package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.DamageReport
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.theme.ZenyTheme
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A tela da aba "Danos": as linhas, o detalhe, o registro, a revisão, a cobrança, a dispensa, as recusas e a falha. */
@OptIn(ExperimentalTestApi::class)
class DamageReportsScreenTest {
    private val source = FakeOccurrencesSource()

    private fun ComposeUiTest.screen(permissions: Set<String> = DM_MANAGER) {
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { DamageReportsState(source, scope, permissions) }
            DisposableEffect(state) { onDispose { state.close() } }
            ZenyTheme { DamageReportsScreen(state) }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.click(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun listed(vararg damages: DamageReport) {
        source.damagePages[null] = Page(damages.map { it.copy(version = null) }, null)
        damages.forEach { source.damagesById[it.id] = it.copy(version = it.version ?: 1) }
    }

    @Test
    fun rowsAndDetail() =
        runComposeUiTest {
            listed(dmReport(), dmReport(DAMAGE_B, room = null, area = LOBBY, status = "WAIVED", reason = WAIVER))
            screen()

            onNodeWithTag("dm-item-0").assertTextContains("UH 101", substring = true)
            onNodeWithTag("dm-item-0").assertTextContains("Registrado", substring = true)
            onNodeWithTag("dm-item-0").assertTextContains("Ocorrido em 20/11/2026 10:00", substring = true)
            onNodeWithTag("dm-item-1").assertTextContains("Lobby", substring = true)
            onNodeWithTag("dm-item-1").assertTextContains("Dispensado", substring = true)
            assertFailsWith<AssertionError>("descrição na linha") {
                onNodeWithTag("dm-item-0").assertTextContains(MIRROR, substring = true)
            }

            click("dm-item-0")
            onNodeWithTag("dm-detail").assertTextContains("${OccurrenceText.DESCRIPTION}: $MIRROR", substring = true)
            onNodeWithTag("dm-detail").assertTextContains("Custo estimado: R$ 120,00", substring = true)
            onNodeWithTag("dm-detail").assertTextContains("Reserva $RESERVATION_CODE", substring = true)
            click("dm-detail-close")
            onNodeWithTag("dm-detail").assertDoesNotExist()

            click("dm-item-1")
            onNodeWithTag("dm-detail").assertTextContains("Motivo: $WAIVER", substring = true)
            onNodeWithTag("dm-review").assertDoesNotExist()
        }

    @Test
    fun registerADamageInARoom() =
        runComposeUiTest {
            screen()
            onNodeWithTag("dm-empty").assertTextContains("Nenhum dano.")

            click("dm-register")
            onNodeWithTag("dm-register-room").assertExists()
            onNodeWithTag("dm-register-area").assertExists()
            onNodeWithTag("dm-register-submit").assertIsNotEnabled()
            click("dm-register-room-0")
            onNodeWithTag("dm-register-description").performTextInput(MIRROR)
            onNodeWithTag("dm-register-cost").performTextInput("80,00")
            onNodeWithText("Não escreva dado do hóspede (nome, documento, contato).").assertExists()
            click("dm-register-submit")

            val sent = source.damageRegisters.single()
            assertEquals(ROOM_101, sent.roomId)
            assertEquals(money("80.00"), sent.estimatedCost)
            onNodeWithTag("dm-register-submit").assertDoesNotExist()
            onNodeWithTag("dm-item-0").assertTextContains("Registrado", substring = true)
        }

    @Test
    fun reviewChargeAndWaive() =
        runComposeUiTest {
            listed(dmReport(version = 1), dmReport(DAMAGE_B, version = 1))
            screen()

            click("dm-item-0")
            click("dm-review")
            onNodeWithTag("dm-review-unlink").assertExists()
            onNodeWithTag("dm-review-amount").performTextReplacement("150,00")
            click("dm-review-code-0")
            click("dm-review-submit")
            assertEquals("review $DAMAGE_A v=1", source.damageWrites.last())
            assertEquals(RESERVATION_ID, source.reviews.last().reservationId)
            onNodeWithTag("dm-item-0").assertTextContains("Revisado", substring = true)

            click("dm-charge")
            onNodeWithTag("dm-charge-confirm").assertIsNotEnabled()
            click("dm-charge-folio-0")
            onNodeWithText("Conta: Conta F-0001 · Reserva").assertExists()
            onNodeWithText("O lançamento vai à conta escolhida.").assertExists()
            click("dm-charge-confirm")
            assertEquals("charge $DAMAGE_A v=2 folio=$DAMAGE_FOLIO", source.damageWrites.last())
            onNodeWithTag("dm-item-0").assertTextContains("Cobrado", substring = true)
            onNodeWithTag("dm-charge").assertDoesNotExist()

            click("dm-detail-close")
            click("dm-item-1")
            click("dm-waive")
            onNodeWithText("O texto fica gravado no registro.").assertExists()
            onNodeWithText("Não escreva dado do hóspede (nome, documento, contato).").assertExists()
            onNodeWithTag("dm-waive-reason").performTextInput(WAIVER)
            click("dm-waive-submit")
            assertEquals("waive $DAMAGE_B v=1", source.damageWrites.last())
            onNodeWithTag("dm-item-1").assertTextContains("Dispensado", substring = true)
        }

    @Test
    fun withoutReservationOnlyWaives() =
        runComposeUiTest {
            listed(dmReport(status = "REVIEWED", final = money("90.00"), reservation = null, version = 2))
            screen()

            click("dm-item-0")
            onNodeWithTag("dm-detail").assertTextContains(OccurrenceText.ONLY_WAIVE, substring = true)
            onNodeWithTag("dm-charge").assertDoesNotExist()
            onNodeWithTag("dm-waive").assertExists()
            click("dm-review")
            onNodeWithTag("dm-review-unlink").assertDoesNotExist()
        }

    @Test
    fun governessSeesNoManagement() =
        runComposeUiTest {
            source.showsLink = false
            listed(dmReport(version = 1))
            screen(DM_GOVERNESS)

            click("dm-item-0")
            onNodeWithTag("dm-detail").assertExists()
            assertFailsWith<AssertionError>("vínculo para quem não gere") {
                onNodeWithTag("dm-detail").assertTextContains("Reserva", substring = true)
            }
            listOf("dm-review", "dm-charge", "dm-waive").forEach { onNodeWithTag(it).assertDoesNotExist() }
            onNodeWithTag("dm-register").assertExists()
        }

    @Test
    fun refusalsFailureAndMore() =
        runComposeUiTest {
            source.damagePages[null] = Page(listOf(dmReport()), "c2")
            source.damagePages["c2"] = Page(listOf(dmReport(DAMAGE_B, status = "CHARGED")), null)
            source.damagesById[DAMAGE_A] = dmReport(version = 1)
            screen()

            click("dm-more")
            onNodeWithTag("dm-item-1").assertTextContains("Cobrado", substring = true)
            onNodeWithTag("dm-more").assertDoesNotExist()

            click("dm-item-0")
            source.damageFailure = IOException("caiu")
            click("dm-waive")
            onNodeWithTag("dm-waive-reason").performTextInput(WAIVER)
            click("dm-waive-submit")
            onNodeWithTag("dm-error").assertTextContains(OccurrenceText.UNKNOWN_OUTCOME)
            onNodeWithTag("dm-waive-submit").assertDoesNotExist()

            source.damageFailure = ApiError.Problem(409, "CONCURRENT_UPDATE", null, emptyList())
            click("dm-waive")
            onNodeWithTag("dm-waive-reason").performTextInput(WAIVER)
            click("dm-waive-submit")
            onNodeWithTag("dm-error").assertTextContains("Outra operação mexeu neste registro", substring = true)
            assertEquals(2, source.damageWrites.size, "sem repetição automática")

            click("dm-refresh")
            assertEquals(listOf(null, "c2", null, null), source.damageListRequests, "a carga, mais, a do aviso e a sua")
        }
}
