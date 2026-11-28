package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.json
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PLAN = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val TYPE_A = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val TYPE_B = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d02"
private const val SEASON = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"

private const val CHANGE =
    """{"changed":1,"created":2,"derivedRatePlanIds":[],"matchedDates":3,"ratePlanId":"$PLAN","removed":0}"""

private const val RESTRICTION_CHANGE =
    """{"changed":1,"created":2,"fields":["MIN_STAY"],"general":true,"matchedDates":3,"ratePlanId":"$PLAN",
    "removed":0,"roomTypeIds":[]}"""

/** A fachada dos preços do plano (leitura, gravação e retirada em massa) contra o `MockEngine`. */
class RatePricingFacadeTest {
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

    private fun lastBody(): JsonObject = Json.parseToJsonElement(bodies.last()).jsonObject

    private fun JsonObject.texts(key: String): List<String> = getValue(key).jsonArray.map { it.jsonPrimitive.content }

    private val dates = RatePeriod.Dates(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))

    private val values =
        PriceValuesInput(
            oneAdult = BigDecimal("1234.50"),
            twoAdults = BigDecimal("1500.00"),
            extraAdult = null,
            children =
                listOf(
                    ChildPriceInput(0, 5, BigDecimal("100.00")),
                    ChildPriceInput(6, 12, null),
                ),
        )

    @Test
    fun bulkUpdateSendsTheSelectionAndValuesExactly() =
        runTest {
            core { json(CHANGE, HttpStatusCode.OK) }.use { core ->
                val selection = RateSelectionInput(listOf(TYPE_A, TYPE_B), dates, listOf(DayOfWeek.FRIDAY))
                val response =
                    core.ratePricing
                        .updatePrices(PLAN, selection, values)
                        .run(null)
                        .value
                assertEquals(2, response.created)
                assertEquals(HttpMethod.Post, requests.last().method)
                assertTrue(
                    requests
                        .last()
                        .url.encodedPath
                        .endsWith("/rate-plans/$PLAN/prices/bulk-update"),
                )
                assertNull(requests.last().headers["Idempotency-Key"])
                assertNull(requests.last().headers["X-Approval-Token"])
                val body = lastBody()
                assertEquals(setOf("roomTypeIds", "from", "to", "seasonId", "weekdays", "prices"), body.keys)
                assertEquals(listOf(TYPE_A, TYPE_B), body.texts("roomTypeIds"))
                assertEquals("2026-12-01", body.getValue("from").jsonPrimitive.content)
                assertEquals("2026-12-31", body.getValue("to").jsonPrimitive.content)
                assertEquals(JsonNull, body.getValue("seasonId"))
                assertEquals(listOf("FRIDAY"), body.texts("weekdays"))
                val prices = body.getValue("prices").jsonObject
                assertEquals(setOf("oneAdult", "twoAdults", "extraAdult", "children"), prices.keys)
                assertEquals("1234.50", prices.getValue("oneAdult").jsonPrimitive.content)
                assertEquals("1500.00", prices.getValue("twoAdults").jsonPrimitive.content)
                assertEquals(JsonNull, prices.getValue("extraAdult"))
                // O servidor exige `amount` em cada faixa enviada; a faixa sem valor é omitida ("sem preço").
                val children = prices.getValue("children").jsonArray.map { it.jsonObject }
                assertEquals(1, children.size)
                assertEquals(
                    0,
                    children[0]
                        .getValue("minAge")
                        .jsonPrimitive.content
                        .toInt(),
                )
                assertEquals(
                    5,
                    children[0]
                        .getValue("maxAge")
                        .jsonPrimitive.content
                        .toInt(),
                )
                assertEquals("100.00", children[0].getValue("amount").jsonPrimitive.content)
            }
        }

    @Test
    fun seasonSelectionSendsNullDatesAndAllDaysIsAnExplicitEmptyList() =
        runTest {
            core { json(CHANGE, HttpStatusCode.OK) }.use { core ->
                val selection = RateSelectionInput(listOf(TYPE_A), RatePeriod.Season(SEASON), emptyList())
                core.ratePricing.updatePrices(PLAN, selection, values.copy(children = emptyList())).run(null)
                val body = lastBody()
                assertEquals(JsonNull, body.getValue("from"))
                assertEquals(JsonNull, body.getValue("to"))
                assertEquals(SEASON, body.getValue("seasonId").jsonPrimitive.content)
                assertEquals(JsonArray(emptyList()), body.getValue("weekdays"))
                assertEquals(JsonArray(emptyList()), body.getValue("prices").jsonObject.getValue("children"))
            }
        }

    @Test
    fun bulkRemoveSendsTheSameSelectionWithoutValuesAndTheApprovalTokenOnRetry() =
        runTest {
            core { json(CHANGE, HttpStatusCode.OK) }.use { core ->
                val selection = RateSelectionInput(listOf(TYPE_A), dates, listOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY))
                val action = core.ratePricing.removePrices(PLAN, selection)
                action.run(null)
                assertTrue(
                    requests
                        .last()
                        .url.encodedPath
                        .endsWith("/rate-plans/$PLAN/prices/bulk-remove"),
                )
                assertEquals(setOf("roomTypeIds", "from", "to", "seasonId", "weekdays"), lastBody().keys)
                assertEquals(listOf("MONDAY", "SUNDAY"), lastBody().texts("weekdays"))
                val first = bodies.last()
                action.run("tok-1")
                assertEquals("tok-1", requests.last().headers["X-Approval-Token"])
                assertEquals(first, bodies.last(), "a repetição leva o mesmo corpo")
                requests.forEach { assertNull(it.headers["Idempotency-Key"]) }
            }
        }

    @Test
    fun localRefusalsNeverReachTheNetwork() =
        runTest {
            core { json(CHANGE, HttpStatusCode.OK) }.use { core ->
                val facade = core.ratePricing
                val ok = RateSelectionInput(listOf(TYPE_A), dates, emptyList())
                assertFailsWith<LocalValidationException> {
                    facade.updatePrices(PLAN, ok.copy(roomTypeIds = emptyList()), values)
                }
                assertFailsWith<LocalValidationException> {
                    facade.removePrices(PLAN, ok.copy(roomTypeIds = List(51) { TYPE_A }))
                }
                val reversed = RatePeriod.Dates(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 1))
                assertFailsWith<LocalValidationException> { facade.removePrices(PLAN, ok.copy(period = reversed)) }
                assertFailsWith<LocalValidationException> {
                    facade.updatePrices(PLAN, ok, values.copy(oneAdult = BigDecimal("-1.00")))
                }
                assertFailsWith<LocalValidationException> {
                    facade.updatePrices(PLAN, ok, values.copy(oneAdult = BigDecimal("1000000.01")))
                }
                assertFailsWith<IllegalArgumentException> { facade.removePrices("x", ok) }
                assertFailsWith<IllegalArgumentException> {
                    facade.removePrices(
                        PLAN,
                        ok.copy(roomTypeIds = listOf("y")),
                    )
                }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun pricesReadsTheMonthOfOneRoomType() =
        runTest {
            val body =
                """{"derived":false,"from":"2026-12-01","to":"2026-12-31","items":[],"pricedBy":"$PLAN",
                "ratePlanId":"$PLAN"}"""
            core { json(body, HttpStatusCode.OK) }.use { core ->
                val read = core.ratePricing.prices(PLAN, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), TYPE_A)
                assertEquals(false, read.derived)
                val url = requests.last().url
                assertEquals(HttpMethod.Get, requests.last().method)
                assertTrue(url.encodedPath.endsWith("/rate-plans/$PLAN/prices"))
                assertEquals("2026-12-01", url.parameters["from"])
                assertEquals("2026-12-31", url.parameters["to"])
                assertEquals(TYPE_A, url.parameters["roomTypeId"])
            }
        }

    private fun only(values: RestrictionValues) = RestrictionChangeInput(values, emptySet())

    @Test
    fun restrictionUpdateSendsSetAndClearExplicitly() =
        runTest {
            core { json(RESTRICTION_CHANGE, HttpStatusCode.OK) }.use { core ->
                val change =
                    RestrictionChangeInput(
                        set = RestrictionValues(closed = true, minStay = 2),
                        clear = setOf(RestrictionField.MAX_STAY),
                    )
                val general = RateSelectionInput(emptyList(), dates, listOf(DayOfWeek.FRIDAY))
                val response = core.ratePricing.updateRestrictions(PLAN, general, change)
                assertEquals(2, response.created)
                assertEquals(HttpMethod.Post, requests.last().method)
                assertTrue(
                    requests
                        .last()
                        .url.encodedPath
                        .endsWith("/rate-plans/$PLAN/restrictions/bulk-update"),
                )
                val body = lastBody()
                assertEquals(setOf("roomTypeIds", "from", "to", "seasonId", "weekdays", "set", "clear"), body.keys)
                assertEquals(0, body.getValue("roomTypeIds").jsonArray.size, "Geral do plano: lista vazia")
                assertEquals("2026-12-01", body.getValue("from").jsonPrimitive.content)
                assertEquals(JsonNull, body.getValue("seasonId"))
                assertEquals(listOf("FRIDAY"), body.getValue("weekdays").jsonArray.map { it.jsonPrimitive.content })
                val set = body.getValue("set").jsonObject
                assertEquals(true, set.getValue("closed").jsonPrimitive.boolean)
                assertEquals(2, set.getValue("minStay").jsonPrimitive.int)
                assertEquals(JsonNull, set.getValue("maxStay"), "o que não é definido vai nulo")
                assertEquals(JsonNull, set.getValue("closedToArrival"))
                assertEquals(listOf("MAX_STAY"), body.getValue("clear").jsonArray.map { it.jsonPrimitive.content })

                core.ratePricing.updateRestrictions(
                    PLAN,
                    RateSelectionInput(listOf(TYPE_A), RatePeriod.Season(PLAN), emptyList()),
                    RestrictionChangeInput(RestrictionValues(), setOf(RestrictionField.CLOSED)),
                )
                val typed = lastBody()
                assertEquals(listOf(TYPE_A), typed.getValue("roomTypeIds").jsonArray.map { it.jsonPrimitive.content })
                assertEquals(JsonNull, typed.getValue("from"))
                assertEquals(PLAN, typed.getValue("seasonId").jsonPrimitive.content)
                assertEquals(0, typed.getValue("weekdays").jsonArray.size)
            }
        }

    @Test
    fun restrictionRefusalsNeverReachTheNetwork() =
        runTest {
            core { json(RESTRICTION_CHANGE, HttpStatusCode.OK) }.use { core ->
                val facade = core.ratePricing
                val selection = RateSelectionInput(emptyList(), dates, emptyList())
                val refused =
                    listOf(
                        RestrictionChangeInput(RestrictionValues(), emptySet()),
                        only(RestrictionValues(minStay = 0)),
                        only(RestrictionValues(maxStay = 366)),
                        only(RestrictionValues(minAdvanceDays = 731)),
                        only(RestrictionValues(maxAdvanceDays = -1)),
                        only(RestrictionValues(minStay = 5, maxStay = 3)),
                        RestrictionChangeInput(RestrictionValues(closed = true), setOf(RestrictionField.CLOSED)),
                    )
                refused.forEach { change ->
                    assertFailsWith<LocalValidationException> { facade.updateRestrictions(PLAN, selection, change) }
                }
                val ok = only(RestrictionValues(closed = true))
                assertFailsWith<LocalValidationException> {
                    facade.updateRestrictions(PLAN, selection.copy(roomTypeIds = List(51) { TYPE_A }), ok)
                }
                assertFailsWith<LocalValidationException> {
                    val reversed = RatePeriod.Dates(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 1))
                    facade.updateRestrictions(PLAN, selection.copy(period = reversed), ok)
                }
                assertFailsWith<IllegalArgumentException> { facade.updateRestrictions("x", selection, ok) }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun restrictionsReadsTheMonthOfOneRoomType() =
        runTest {
            val body = """{"from":"2026-12-01","to":"2026-12-31","items":[],"ratePlanId":"$PLAN"}"""
            core { json(body, HttpStatusCode.OK) }.use { core ->
                val read =
                    core.ratePricing.restrictions(PLAN, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), TYPE_A)
                assertEquals(0, read.items.size)
                val url = requests.last().url
                assertEquals(HttpMethod.Get, requests.last().method)
                assertTrue(url.encodedPath.endsWith("/rate-plans/$PLAN/restrictions"))
                assertEquals("2026-12-01", url.parameters["from"])
                assertEquals(TYPE_A, url.parameters["roomTypeId"])
            }
        }

    @Test
    fun emptyChildBandsAreOmittedSoAServerThatRefusesNullAmountAccepts() =
        runTest {
            val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = {
                val children =
                    Json
                        .parseToJsonElement(it.body.toByteArray().decodeToString())
                        .jsonObject
                        .getValue("prices")
                        .jsonObject
                        .getValue("children")
                        .jsonArray
                if (children.any { child -> child.jsonObject.getValue("amount") == JsonNull }) {
                    json("""{"code":"VALIDATION_FAILED"}""", HttpStatusCode.BadRequest)
                } else {
                    json(CHANGE, HttpStatusCode.OK)
                }
            }
            core(handler).use { core ->
                val selection = RateSelectionInput(listOf(TYPE_A), dates, emptyList())
                val onlyEmpty =
                    values.copy(
                        children = listOf(ChildPriceInput(0, 5, null), ChildPriceInput(6, 12, null)),
                    )
                core.ratePricing.updatePrices(PLAN, selection, onlyEmpty).run(null)
                assertEquals(JsonArray(emptyList()), lastBody().getValue("prices").jsonObject.getValue("children"))
                core.ratePricing.updatePrices(PLAN, selection, values).run(null)
            }
        }
}
