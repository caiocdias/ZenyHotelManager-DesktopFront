package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private const val A_PLAN = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val A_TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val OK_CHANGE =
    """{"changed":1,"created":2,"derivedRatePlanIds":[],"matchedDates":3,"ratePlanId":"$A_PLAN","removed":0}"""

/** Ataques do testador à fachada de preços: limites, decimal exato e erro de permissão (M7 E03). */
class RatePricingFacadeAtaqueTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()
    private val bodies = CopyOnWriteArrayList<String>()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private fun core(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): ZenyCore =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine { request ->
                requests += request
                bodies += request.body.toByteArray().decodeToString()
                handler(request)
            },
        )

    private fun period(days: Long) =
        RatePeriod.Dates(
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 1, 1).plusDays(days - 1),
        )

    private fun values(
        one: String = "100.00",
        child: String? = null,
    ) = PriceValuesInput(BigDecimal(one), null, null, listOf(ChildPriceInput(0, 5, child?.let(::BigDecimal))))

    @Test
    fun periodBoundaryIs366DaysForUpdateAndRemove() =
        runTest {
            core { json(OK_CHANGE) }.use { core ->
                val facade = core.ratePricing
                facade
                    .updatePrices(
                        A_PLAN,
                        RateSelectionInput(listOf(A_TYPE), period(366), emptyList()),
                        values(),
                    ).run(null)
                facade.removePrices(A_PLAN, RateSelectionInput(listOf(A_TYPE), period(366), emptyList())).run(null)
                assertEquals(2, requests.size)
                assertFailsWith<LocalValidationException> {
                    facade.updatePrices(A_PLAN, RateSelectionInput(listOf(A_TYPE), period(367), emptyList()), values())
                }
                assertFailsWith<LocalValidationException> {
                    facade.removePrices(A_PLAN, RateSelectionInput(listOf(A_TYPE), period(367), emptyList()))
                }
                assertEquals(2, requests.size, "367 dias não chega à rede")
            }
        }

    @Test
    fun priceBoundariesAreExactlyZeroAndOneMillionIncludingChildAndExtraAdult() =
        runTest {
            core { json(OK_CHANGE) }.use { core ->
                val sel = RateSelectionInput(listOf(A_TYPE), period(1), emptyList())
                core.ratePricing.updatePrices(A_PLAN, sel, values("0.00", "1000000.00")).run(null)
                val prices =
                    Json
                        .parseToJsonElement(bodies.last())
                        .jsonObject
                        .getValue("prices")
                        .jsonObject
                assertEquals("0.00", prices.getValue("oneAdult").jsonPrimitive.content)
                assertEquals(
                    "1000000.00",
                    prices
                        .getValue("children")
                        .jsonArray[0]
                        .jsonObject
                        .getValue("amount")
                        .jsonPrimitive.content,
                )
                assertFailsWith<LocalValidationException> {
                    core.ratePricing.updatePrices(A_PLAN, sel, values("10.00", "1000000.01"))
                }
                assertFailsWith<LocalValidationException> {
                    core.ratePricing.updatePrices(A_PLAN, sel, values("10.00", "-0.01"))
                }
                assertFailsWith<LocalValidationException> {
                    core.ratePricing.updatePrices(
                        A_PLAN,
                        sel,
                        PriceValuesInput(BigDecimal("1.00"), null, BigDecimal("-1.00"), emptyList()),
                    )
                }
            }
            assertEquals(1, requests.size)
        }

    @Test
    fun amountWithMoreThanTwoDecimalsIsRefusedByTheFacadeBeforeTheNetwork() =
        runTest {
            core { json(OK_CHANGE) }.use { core ->
                val sel = RateSelectionInput(listOf(A_TYPE), period(1), emptyList())
                assertFailsWith<LocalValidationException>("3 casas não podem ir ao servidor") {
                    core.ratePricing.updatePrices(A_PLAN, sel, values("10.001"))
                }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun amountIsAlwaysSentInPlainNotationWithTwoDecimals() =
        runTest {
            core { json(OK_CHANGE) }.use { core ->
                val sel = RateSelectionInput(listOf(A_TYPE), period(1), emptyList())
                core.ratePricing.updatePrices(A_PLAN, sel, values("1E+3")).run(null)
                val sent =
                    Json
                        .parseToJsonElement(bodies.last())
                        .jsonObject
                        .getValue("prices")
                        .jsonObject
                        .getValue("oneAdult")
                        .jsonPrimitive.content
                assertTrue(sent == "1000.00" || sent == "1000", "notação científica nunca vai ao servidor: $sent")
            }
        }

    @Test
    fun forbiddenFromTheServerIsATypedProblemOnUpdateRemoveAndRestrictions() =
        runTest {
            core { problem(HttpStatusCode.Forbidden, "FORBIDDEN") }.use { core ->
                val sel = RateSelectionInput(listOf(A_TYPE), period(1), emptyList())
                val up =
                    assertFailsWith<ApiError.Problem> { core.ratePricing.updatePrices(A_PLAN, sel, values()).run(null) }
                assertEquals(403, up.status)
                val rm = assertFailsWith<ApiError.Problem> { core.ratePricing.removePrices(A_PLAN, sel).run(null) }
                assertEquals(403, rm.status)
                val rs =
                    assertFailsWith<ApiError.Problem> {
                        core.ratePricing.updateRestrictions(
                            A_PLAN,
                            sel,
                            RestrictionChangeInput(RestrictionValues(closed = true), emptySet()),
                        )
                    }
                assertEquals(403, rs.status)
            }
        }

    @Test
    fun restrictionBoundariesAreInclusive() =
        runTest {
            core {
                json(
                    """{"changed":0,"created":0,"fields":["MIN_STAY"],"general":true,"matchedDates":1,
                    "ratePlanId":"$A_PLAN","removed":0,"roomTypeIds":[]}""",
                )
            }.use { core ->
                val sel = RateSelectionInput(emptyList(), period(366), emptyList())
                val edge =
                    RestrictionValues(minStay = 365, maxStay = 365, minAdvanceDays = 730, maxAdvanceDays = 730)
                core.ratePricing.updateRestrictions(A_PLAN, sel, RestrictionChangeInput(edge, emptySet()))
                assertEquals(1, requests.size)
                assertFailsWith<LocalValidationException> {
                    core.ratePricing.updateRestrictions(
                        A_PLAN,
                        RateSelectionInput(emptyList(), period(367), emptyList()),
                        RestrictionChangeInput(edge, emptySet()),
                    )
                }
                assertFailsWith<LocalValidationException> {
                    core.ratePricing.updateRestrictions(
                        A_PLAN,
                        sel,
                        RestrictionChangeInput(RestrictionValues(minStay = 1), setOf(RestrictionField.MIN_STAY)),
                    )
                }
                assertEquals(1, requests.size)
            }
        }
}
