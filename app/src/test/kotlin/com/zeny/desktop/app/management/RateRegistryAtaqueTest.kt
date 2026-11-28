package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.DerivationInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.RatePlanResponse
import com.zeny.desktop.sdk.model.SeasonResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** O ataque da etapa M7 E02: conversão pt-BR da derivação, concorrência e composição do diálogo. */
@OptIn(ExperimentalCoroutinesApi::class)
class RateRegistryAtaqueTest {
    private val manage = setOf(RATES_PLANS_READ, RATES_PRICES_MANAGE)

    private fun TestScope.state(
        source: FakeRateRegistrySource,
        approve: suspend (ApprovableAction<RatePlanResponse>) -> ApiResponse<RatePlanResponse>? = { it.run(null) },
        adopted: MutableList<RegistryVersion<RatePlanResponse>> = mutableListOf(),
    ) = RatePlanDerivationState(
        source,
        backgroundScope,
        manage,
        RegistryVersion(source.plans[1], "\"read-1\""),
        { source.plans },
        approve,
        { adopted += it },
    ).also { runCurrent() }

    @Test
    fun percentRefusesStrangeTypedInputs() {
        listOf(
            "1,2,3",
            "--5",
            "+-5",
            "1e3",
            "5,",
            ",5",
            "- 5",
            "1 000",
            "1.000",
            "1000",
            "1,23456",
            "−5",
            "０５",
            "5%",
            "0x10",
            "NaN",
            " ",
        ).forEach { assertNull(DerivationNumbers.percent(it), "percentual '$it' deveria ser recusado") }
        assertNull(DerivationNumbers.percent("-100,0001"))
        assertNull(DerivationNumbers.percent("-100"))
        assertNull(DerivationNumbers.percent("-150"))
    }

    @Test
    fun percentAcceptsBoundariesAndKeepsTheExactDecimal() {
        assertEquals("-99.9999", DerivationNumbers.percent("-99,9999"))
        assertEquals("999.9999", DerivationNumbers.percent("999,9999"))
        assertEquals("0.1", DerivationNumbers.percent("0,1"))
        assertEquals("5", DerivationNumbers.percent("+5"))
        assertEquals("12.3400", DerivationNumbers.percent(" 12,3400 "))
        assertEquals("0", DerivationNumbers.percent("0"))
    }

    @Test
    fun amountRefusesStrangeTypedInputs() {
        listOf(
            "1,2,3",
            "--5",
            "1e3",
            "5,",
            ",5",
            "- 5",
            "1 000,00",
            "1.00",
            "1.0000",
            "1.000.00",
            "1..000",
            "1,000.00",
            ".500",
            "R$ 5",
            "−5",
            " ",
        ).forEach { assertNull(DerivationNumbers.amount(it), "valor '$it' deveria ser recusado") }
        assertNull(DerivationNumbers.amount("1000000,01"))
        assertNull(DerivationNumbers.amount("-1000000,01"))
        assertNull(DerivationNumbers.amount("1.000.001"))
    }

    @Test
    fun amountAcceptsBoundariesSignAndThousandSeparator() {
        assertEquals("1000000", DerivationNumbers.amount("1000000"))
        assertEquals("-1000000.00", DerivationNumbers.amount("-1000000,00"))
        assertEquals("1000.5", DerivationNumbers.amount("1.000,5"))
        assertEquals("1000", DerivationNumbers.amount("1.000"))
        assertEquals("0.01", DerivationNumbers.amount("0,01"))
        assertEquals("20.00", DerivationNumbers.amount(" +20,00 "))
    }

    @Test
    fun staleDerivationNeverReusesTheOldEtagAndReloadGivesTheFreshOne() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            source.derivationFailWith = ApiError.PreconditionFailed(null)
            state.type = DerivationType.PERCENT
            state.baseId = PLAN_1
            state.valueText = "10"
            state.submit()
            runCurrent()
            assertTrue(state.staleOffered)

            source.derivationFailWith = null
            state.submit()
            state.askRemove()
            state.confirmRemove()
            runCurrent()
            assertEquals(1, source.derivationCalls.size, "com 412 nada é regravado, nem retirado")

            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            state.baseId = PLAN_1
            state.valueText = "10"
            state.submit()
            runCurrent()
            assertEquals("\"p1\"", source.derivationCalls.last().etag, "depois de recarregar vai o ETag novo")
        }

    @Test
    fun staleOnRemoveOffersReloadAndKeepsThePlanDerived() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.baseId = PLAN_1
            state.valueText = "10"
            state.submit()
            runCurrent()
            assertTrue(state.hasDerivation)
            source.derivationFailWith = ApiError.PreconditionFailed(null)
            state.askRemove()
            state.confirmRemove()
            runCurrent()
            assertTrue(state.staleOffered)
            assertTrue(state.hasDerivation)
            assertEquals(ApiError.PreconditionFailed(null).userMessage, state.message)
        }

    @Test
    fun doubleSubmitAndDoubleConfirmRemoveWhileInFlightSendOneRequest() =
        runTest {
            val source = FakeRateRegistrySource()
            val gate = CompletableDeferred<Unit>()
            val state =
                state(source, approve = {
                    gate.await()
                    it.run(null)
                })
            state.baseId = PLAN_1
            state.valueText = "10"
            state.submit()
            state.submit()
            state.reload()
            runCurrent()
            assertTrue(state.busy)
            assertTrue(source.planOneReads.isEmpty(), "recarregar durante o envio não relê")
            gate.complete(Unit)
            runCurrent()
            assertEquals(1, source.derivationCalls.size, "dois envios, uma requisição")
            state.askRemove()
            state.confirmRemove()
            state.confirmRemove()
            runCurrent()
            assertEquals(2, source.derivationCalls.size, "retirar manda uma só requisição")
        }

    @Test
    fun amountSendsExactDecimalWithNegativeSignAndPerRoom() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.type = DerivationType.AMOUNT
            state.baseId = PLAN_1
            state.valueText = "-1.234,50"
            state.perPerson = false
            state.submit()
            runCurrent()
            assertEquals(DerivationInput.Amount(PLAN_1, "-1234.50", false), source.derivationCalls.single().input)
        }

    @Test
    fun changingTypeKeepsTheTypedValueValidatedByTheCurrentType() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.type = DerivationType.PERCENT
            state.baseId = PLAN_1
            state.valueText = "1.000,50"
            state.submit()
            runCurrent()
            assertTrue(source.derivationCalls.isEmpty(), "1.000,50 não é percentual válido")
            assertEquals(RateRegistryText.INVALID_PERCENT, state.fieldErrors["value"])
        }

    @Test
    fun editingSeasonAThenOpeningBInFlightSavesWithBsVersionOnly() =
        runTest {
            val source = FakeRateRegistrySource()
            val gate = CompletableDeferred<Unit>()
            val slow =
                object : RateRegistrySource by source {
                    override suspend fun season(id: String): RegistryVersion<SeasonResponse> {
                        if (id == SEASON_1) gate.await()
                        return source.season(id)
                    }
                }
            val state = SeasonsState(slow, backgroundScope, manage).also { runCurrent() }
            val a = source.seasons[0]
            val b = source.seasons[1]
            state.edit(a)
            runCurrent()
            state.edit(b)
            runCurrent()
            gate.complete(Unit)
            runCurrent()
            assertEquals("Baixa", state.name, "a leitura atrasada de A não sobrescreve B")
            state.save()
            runCurrent()
            val update = source.seasonUpdates.single()
            assertEquals(SEASON_2, update.first)
            assertEquals("\"s1\"", update.second, "o ETag é o da leitura de B, não o da leitura atrasada de A")
        }

    @Test
    fun seasonOfExactly366DaysInLeapAndNonLeapYearsAndOneDayPeriod() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = SeasonsState(source, backgroundScope, manage).also { runCurrent() }
            state.startCreate()
            state.name = "Bissexto"
            state.startsOn = "01/01/2028"
            state.endsOn = "31/12/2028"
            state.save()
            runCurrent()
            assertEquals(1, source.seasonCreates.size, "2028 inteiro tem 366 dias")
            state.startCreate()
            state.name = "Um dia"
            state.startsOn = "29/02/2028"
            state.endsOn = "29/02/2028"
            state.save()
            runCurrent()
            assertEquals(2, source.seasonCreates.size)
            state.startCreate()
            state.name = "Longa"
            state.startsOn = "01/01/2028"
            state.endsOn = "01/01/2029"
            state.save()
            runCurrent()
            assertEquals(2, source.seasonCreates.size, "367 dias recusados")
            state.startCreate()
            state.name = "Inexistente"
            state.startsOn = "29/02/2027"
            state.endsOn = "01/03/2027"
            state.save()
            runCurrent()
            assertEquals(2, source.seasonCreates.size, "29/02 de ano comum não é data")
            assertEquals(RateRegistryText.INVALID_DATE, state.fieldErrors["startsOn"])
        }

    @OptIn(ExperimentalTestApi::class)
    @Suppress("InjectDispatcher") // o escopo do teste de tela roda no Unconfined, sem relógio virtual
    private fun dialogState(
        source: FakeRateRegistrySource,
        permissions: Set<String> = manage,
    ) = RatePlanDerivationState(
        source,
        CoroutineScope(Dispatchers.Unconfined),
        permissions,
        RegistryVersion(source.plans[1], "\"read-1\""),
        { source.plans },
        { it.run(null) },
        {},
    )

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun dialogTypingAndClickingSaveSendsTheTypedPercent() =
        runComposeUiTest {
            val source = FakeRateRegistrySource()
            val state = dialogState(source)
            setContent { ZenyTheme { RatePlanDerivationDialog(state) {} } }
            onNodeWithTag("derivation-base-$PLAN_1").performClick()
            onNodeWithTag("derivation-value").performTextReplacement("-12,5")
            onNodeWithTag("derivation-submit").assertIsEnabled().performClick()
            waitForIdle()
            assertEquals(DerivationInput.Percent(PLAN_1, "-12.5"), source.derivationCalls.single().input)
            onNodeWithTag("derivation-remove").assertExists()
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun dialogShowsPerPersonChipsOnlyForAmountAndHidesWritesWithoutPermission() =
        runComposeUiTest {
            val source = FakeRateRegistrySource()
            val state = dialogState(source)
            setContent { ZenyTheme { RatePlanDerivationDialog(state) {} } }
            onNodeWithTag("derivation-per-true").assertDoesNotExist()
            onNodeWithTag("derivation-type-AMOUNT").performClick()
            waitForIdle()
            onNodeWithTag("derivation-per-true").assertExists()
            onNodeWithTag("derivation-per-false").assertExists()
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun dialogWithoutPricesManageHasNoSaveNorRemove() =
        runComposeUiTest {
            val source = FakeRateRegistrySource()
            val state = dialogState(source, setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE))
            setContent { ZenyTheme { RatePlanDerivationDialog(state) {} } }
            onNodeWithTag("derivation-submit").assertDoesNotExist()
            onNodeWithTag("derivation-remove").assertDoesNotExist()
            onNodeWithTag("derivation-close").assertIsEnabled()
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun dialogOn412ReplacesSaveWithReloadAndLocksTheForm() =
        runComposeUiTest {
            val source = FakeRateRegistrySource().apply { derivationFailWith = ApiError.PreconditionFailed(null) }
            val state = dialogState(source)
            setContent { ZenyTheme { RatePlanDerivationDialog(state) {} } }
            onNodeWithTag("derivation-base-$PLAN_1").performClick()
            onNodeWithTag("derivation-value").performTextReplacement("10")
            onNodeWithTag("derivation-submit").performClick()
            waitForIdle()
            onNodeWithTag("derivation-submit").assertDoesNotExist()
            onNodeWithTag("derivation-reload").assertIsEnabled()
            onNodeWithTag("derivation-type-PERCENT").assertIsNotEnabled()
            onNodeWithTag("derivation-message").assertExists()
        }
}
