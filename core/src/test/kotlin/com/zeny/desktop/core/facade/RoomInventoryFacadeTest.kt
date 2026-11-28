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
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

private const val TYPE_A = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"
private const val TYPE_B = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b02"

/** A fachada do inventário por tipo de UH contra o `MockEngine`. */
class RoomInventoryFacadeTest {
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

    @Test
    fun inventorySendsTypeAndPeriod() =
        runTest {
            val day =
                """{"available":-1,"blocked":2,"date":"2026-12-01","outOfOrder":1,"overbookingLimit":3,
                "roomTypeId":"$TYPE_A","sold":9,"total":10}"""
            core { json("""{"items":[$day]}""") }.use { core ->
                val read = core.roomInventory.inventory(TYPE_A, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7))
                assertEquals(-1, read.items.single().available)
            }
            val url = requests.single().url
            assertEquals(HttpMethod.Get, requests.single().method)
            assertEquals("/api/v1/room-type-inventory", url.encodedPath)
            assertEquals(TYPE_A, url.parameters["roomTypeId"])
            assertEquals("2026-12-01", url.parameters["from"])
            assertEquals("2026-12-07", url.parameters["to"])
        }

    @Test
    fun overbookingLimitSendsEveryFieldExplicitly() =
        runTest {
            core { json("""{"changedRows":4,"from":"2026-12-01","matchedDates":2,"to":"2026-12-07"}""") }.use { core ->
                val input =
                    OverbookingLimitInput(
                        listOf(TYPE_A, TYPE_B),
                        LocalDate.of(2026, 12, 1),
                        LocalDate.of(2026, 12, 7),
                        0,
                        emptySet(),
                    )
                val changed = core.roomInventory.setOverbookingLimit(input)
                assertEquals(4, changed.changedRows)
                assertEquals(setOf("roomTypeIds", "from", "to", "limit", "weekdays"), lastBody().keys)
                assertEquals(JsonArray(emptyList()), lastBody().getValue("weekdays"), "vazia vai [], não omitida")
                assertEquals("0", lastBody().getValue("limit").jsonPrimitive.content)
                assertEquals(
                    listOf(TYPE_A, TYPE_B),
                    lastBody().getValue("roomTypeIds").jsonArray.map { it.jsonPrimitive.content },
                )
                core.roomInventory.setOverbookingLimit(
                    input.copy(limit = 5, weekdays = setOf(DayOfWeek.SATURDAY, DayOfWeek.MONDAY)),
                )
                assertEquals(
                    listOf("MONDAY", "SATURDAY"),
                    lastBody().getValue("weekdays").jsonArray.map { it.jsonPrimitive.content },
                )
            }
            assertEquals(HttpMethod.Post, requests.first().method)
            assertEquals("/api/v1/room-type-inventory/overbooking-limit", requests.first().url.encodedPath)
            requests.forEach { assertNull(it.headers["Idempotency-Key"]) }
        }

    @Test
    fun recountSendsPeriod() =
        runTest {
            core { json("""{"changedRows":3,"from":"2026-12-01","roomTypes":2,"to":"2026-12-31"}""") }.use { core ->
                val result = core.roomInventory.recount(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))
                assertEquals(2, result.roomTypes)
                assertEquals("2026-12-01", lastBody().getValue("from").jsonPrimitive.content)
                assertEquals("2026-12-31", lastBody().getValue("to").jsonPrimitive.content)
                core.roomInventory.recount(null, null)
                assertFalse("from" in lastBody() || "to" in lastBody(), "sem período, o servidor usa o dele")
            }
            assertEquals("/api/v1/room-type-inventory/recount", requests.first().url.encodedPath)
        }

    @Test
    fun problemCodesBecomeApiErrors() =
        runTest {
            val code = "INVENTORY_PERIOD_IN_PAST"
            core { json("""{"code":"$code","detail":"x"}""", HttpStatusCode.UnprocessableEntity) }.use { core ->
                val from = LocalDate.of(2020, 1, 1)
                val error = assertFailsWith<ApiError.Problem> { core.roomInventory.recount(from, from) }
                assertEquals(422, error.status)
                assertEquals(code, error.code)
            }
            core { problem(HttpStatusCode.Forbidden, "PERMISSION_DENIED") }.use { core ->
                val from = LocalDate.of(2026, 12, 1)
                assertEquals(
                    403,
                    assertFailsWith<ApiError.Problem> { core.roomInventory.inventory(TYPE_A, from, from) }.status,
                )
            }
            core { json("""{"code":"UNKNOWN_ROOM_TYPE","detail":"x"}""", HttpStatusCode.BadRequest) }.use { core ->
                val from = LocalDate.of(2026, 12, 1)
                assertEquals(
                    "UNKNOWN_ROOM_TYPE",
                    assertFailsWith<ApiError.Problem> {
                        core.roomInventory.inventory(TYPE_A, from, from)
                    }.code,
                )
            }
        }
}
