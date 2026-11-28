package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PackagePostingRhythm
import com.zeny.desktop.core.facade.PackagePricing
import com.zeny.desktop.sdk.model.PackageResponse
import com.zeny.desktop.sdk.model.TransactionCodeResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PackagesStateTest {
    private val manage = setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE, BILLING_CODES_READ)

    private fun TestScope.state(
        source: FakeRateRegistrySource,
        permissions: Set<String> = manage,
    ) = PackagesState(source, backgroundScope, permissions).also { runCurrent() }

    private fun PackagesState.fillNew() {
        startCreate()
        code = "spa"
        name = "Spa"
        price = "35,5"
        chooseCode(CODE_1)
    }

    private fun problem(
        status: Int,
        code: String,
    ) = ApiError.Problem(status, code, null, emptyList())

    @Test
    fun onlyActiveChargeCodesAreOffered() =
        runTest {
            val source = FakeRateRegistrySource()
            source.codes =
                listOf(
                    transactionCodeResponse(CODE_1, "FRIGO", "Frigobar"),
                    transactionCodeResponse(CODE_OLD, "ANTIGO", "Antigo", active = false),
                    transactionCodeResponse(CODE_TAX, "ISS", "Imposto", kind = TransactionCodeResponse.Kind.TAX),
                )
            val state = state(source)
            state.startCreate()
            runCurrent()
            assertEquals(listOf(CODE_1), state.codeChoices.map { it.id.toString() })
            assertTrue(source.codeCalls.all { it }, "só os ativos são pedidos")
            assertNull(state.codesWarning)
        }

    @Test
    fun createSendsEveryFieldWithOneSubmitAndKeepsIncludedExplicit() =
        runTest {
            val source = FakeRateRegistrySource().apply { packageGate = CompletableDeferred() }
            val state = state(source)
            state.fillNew()
            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.packageCreates.size, "um clique, uma requisição")
            source.packageGate?.complete(Unit)
            runCurrent()

            val sent = source.packageCreates.single()
            assertEquals("SPA", sent.code)
            assertEquals("Spa", sent.name)
            assertEquals(BigDecimal("35.50"), sent.price)
            assertEquals(PackagePricing.PER_NIGHT, sent.pricing)
            assertEquals(PackagePostingRhythm.DAILY, sent.postingRhythm)
            assertFalse(sent.includedInRate)
            assertEquals(CODE_1, sent.transactionCodeId)
            assertFalse(state.formOpen)
        }

    @Test
    fun unknownPricingAndRhythmShowOtherAndRefuseToSave() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.fillNew()

            state.fillChoices("PER_WEEK", "WEEKLY")

            assertEquals("Outro (PER_WEEK)", state.unknownPricingLabel)
            assertEquals("Outro (WEEKLY)", state.unknownRhythmLabel)
            state.choosePricing(PackagePricing.PER_NIGHT)
            state.choosePostingRhythm(PackagePostingRhythm.DAILY)
            assertEquals("Outro (PER_WEEK)", state.unknownPricingLabel, "o valor lido não se troca")
            state.save()
            runCurrent()
            assertTrue(source.packageCreates.isEmpty())
            assertNotNull(state.fieldErrors["pricing"])
            assertNotNull(state.fieldErrors["postingRhythm"])
        }

    @Test
    fun perStayForcesOnArrival() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.fillNew()
            state.choosePricing(PackagePricing.PER_STAY)
            assertEquals(PackagePostingRhythm.ON_ARRIVAL, state.postingRhythm)
            state.choosePostingRhythm(PackagePostingRhythm.DAILY)
            assertEquals(PackagePostingRhythm.ON_ARRIVAL, state.postingRhythm, "por estadia só na chegada")
            state.save()
            runCurrent()
            assertEquals(PackagePostingRhythm.ON_ARRIVAL, source.packageCreates.single().postingRhythm)

            state.startCreate()
            state.choosePricing(PackagePricing.PER_NIGHT)
            state.choosePostingRhythm(PackagePostingRhythm.DAILY)
            assertEquals(PackagePostingRhythm.DAILY, state.postingRhythm)
        }

    @Test
    fun invalidMoneyIsRefusedInTheFieldWithoutNetwork() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.fillNew()
            for (typed in listOf("", "abc", "1,234", "-5")) {
                state.price = typed
                state.save()
                runCurrent()
                assertNotNull(state.fieldErrors["price"], "'$typed' é recusado")
            }
            state.price = "35,50"
            state.code = "a b"
            state.save()
            assertNotNull(state.fieldErrors["code"])
            assertNull(state.fieldErrors["price"])
            assertEquals(0, source.packageCreates.size)
        }

    @Test
    fun updateSendsIfMatchAndTheReadValues() =
        runTest {
            val source = FakeRateRegistrySource()
            source.packages =
                listOf(
                    packageResponse(
                        PACKAGE_1,
                        "Café",
                        price = "35.00",
                        includedInRate = false,
                        postingRhythm = PackageResponse.PostingRhythm.ON_ARRIVAL,
                        pricing = PackageResponse.Pricing.PER_STAY,
                    ),
                )
            val state = state(source)
            state.edit(source.packages.first())
            runCurrent()
            assertEquals("35,00", state.price)
            assertEquals(PackagePricing.PER_STAY, state.pricing)
            state.name = "Café completo"
            state.save()
            runCurrent()
            val (id, etag, sent) = source.packageUpdates.single()
            assertEquals(PACKAGE_1, id)
            assertEquals("\"k1\"", etag)
            assertEquals(CODE_1, sent.transactionCodeId)
            assertFalse(sent.includedInRate)
            assertEquals(PackagePostingRhythm.ON_ARRIVAL, sent.postingRhythm)
        }

    @Test
    fun duplicateCodeMarksTheCodeField() =
        runTest {
            val source =
                FakeRateRegistrySource().apply { packageFailWith = problem(409, "PACKAGE_CODE_ALREADY_IN_USE") }
            val state = state(source)
            state.fillNew()
            state.save()
            runCurrent()
            assertEquals("Já existe um pacote com este código.", state.fieldErrors["code"])
            assertTrue(state.formOpen)
        }

    @Test
    fun packageInUseRefusalShowsInPortuguese() =
        runTest {
            val source = FakeRateRegistrySource().apply { packageFailWith = problem(422, "PACKAGE_IN_USE") }
            val state = state(source)
            state.askToggle(source.packages.first())
            state.confirmToggle()
            runCurrent()
            assertEquals("O pacote está em uso.", state.message)
            assertEquals(listOf(PACKAGE_1), source.packageToggles)
        }

    @Test
    fun withoutCodesReadShowsWhyCodesAreMissing() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source, setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE))
            assertEquals(PackagesText.NO_CODES_PERMISSION, state.codesWarning)
            assertTrue(source.codeCalls.isEmpty(), "sem permissão, nem tenta")
            assertEquals(2, state.items.size, "a lista de pacotes segue")
            assertNull(state.error)

            val denied = FakeRateRegistrySource().apply { codesFailWith = problem(403, "FORBIDDEN") }
            val other = state(denied)
            assertEquals(PackagesText.NO_CODES_PERMISSION, other.codesWarning)
            assertNull(other.error)
        }
}
