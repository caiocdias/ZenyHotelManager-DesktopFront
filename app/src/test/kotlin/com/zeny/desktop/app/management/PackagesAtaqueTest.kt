package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PackagePostingRhythm
import com.zeny.desktop.core.facade.PackagePricing
import com.zeny.desktop.sdk.model.PackageResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Ataques da E07 à aba Pacotes: 412, ADR 0014/0016, cobrança por estadia, preço. */
@OptIn(ExperimentalCoroutinesApi::class)
class PackagesAtaqueTest {
    private val manage = setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE, BILLING_CODES_READ)

    private fun TestScope.state(source: FakeRateRegistrySource) =
        PackagesState(source, backgroundScope, manage).also { runCurrent() }

    @Test
    fun staleUpdateOffersReloadAndDoesNotRewrite() =
        runTest {
            val source = FakeRateRegistrySource().apply { packageFailWith = ApiError.PreconditionFailed(null) }
            val state = state(source)
            state.edit(source.packages.first())
            runCurrent()
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            assertNotNull(state.message)
            source.packageFailWith = null
            state.save()
            runCurrent()
            assertEquals(1, source.packageUpdates.size)
        }

    @Test
    fun editResendsIncludedInRateTrueUntouched() =
        runTest {
            val source = FakeRateRegistrySource()
            source.packages = listOf(packageResponse(PACKAGE_1, "Café", includedInRate = true))
            val state = state(source)
            state.edit(source.packages.first())
            runCurrent()
            assertTrue(state.includedInRate)
            state.save()
            runCurrent()
            assertTrue(
                source.packageUpdates
                    .single()
                    .third.includedInRate,
            )
        }

    @Test
    fun perStayCannotGoBackToDailyUntilThePricingChanges() =
        runTest {
            val state = state(FakeRateRegistrySource())
            state.startCreate()
            state.choosePricing(PackagePricing.PER_STAY)
            state.choosePostingRhythm(PackagePostingRhythm.DAILY)
            assertEquals(PackagePostingRhythm.ON_ARRIVAL, state.postingRhythm)
            state.choosePricing(PackagePricing.PER_NIGHT)
            state.choosePostingRhythm(PackagePostingRhythm.DAILY)
            assertEquals(PackagePostingRhythm.DAILY, state.postingRhythm)
        }

    @Test
    fun readPerStayWithDailyIsRefusedBeforeTheNetwork() =
        runTest {
            val source = FakeRateRegistrySource()
            source.packages =
                listOf(
                    packageResponse(
                        PACKAGE_1,
                        "Café",
                        pricing = PackageResponse.Pricing.PER_STAY,
                        postingRhythm = PackageResponse.PostingRhythm.DAILY,
                    ),
                )
            val state = state(source)
            state.edit(source.packages.first())
            runCurrent()
            state.save()
            runCurrent()
            assertTrue(source.packageUpdates.isEmpty())
            assertNotNull(state.fieldErrors["postingRhythm"])
        }

    @Test
    fun badPricesAreRefusedWithoutNetwork() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            listOf("", "abc", "-1", "1,234", "1,5,5").forEach { typed ->
                state.startCreate()
                runCurrent()
                state.code = "spa"
                state.name = "Spa"
                state.price = typed
                state.chooseCode(CODE_1)
                state.save()
                runCurrent()
                assertNotNull(state.fieldErrors["price"], "'$typed' devia ser recusado")
            }
            assertTrue(source.packageCreates.isEmpty())
        }

    @Test
    fun editKeepsTheInactiveCodeOfThePackage() =
        runTest {
            val source = FakeRateRegistrySource()
            source.packages = listOf(packageResponse(PACKAGE_1, "Café", transactionCodeId = CODE_OLD))
            val state = state(source)
            state.edit(source.packages.first())
            runCurrent()
            assertTrue(state.keepsUnlistedCode)
            state.save()
            runCurrent()
            assertEquals(
                CODE_OLD,
                source.packageUpdates
                    .single()
                    .third.transactionCodeId,
            )
            assertFalse(state.fieldErrors.isNotEmpty())
        }
}
