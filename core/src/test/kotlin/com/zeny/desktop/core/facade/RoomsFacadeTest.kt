package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import com.zeny.desktop.sdk.model.RoomStatusResponse
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

private const val ROOM_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val ROOM_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val ROOM_3 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c03"
private const val TYPE_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val TYPE_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d02"

/** A fachada das UHs contra o `MockEngine`, pelo `ZenyCore` real. */
class RoomsFacadeTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()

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
                handler(request)
            },
        )

    private fun status(
        id: String,
        number: String,
        housekeeping: String = "CLEAN",
    ) = """{"active":true,"changedAt":"2026-11-12T10:00:00Z","housekeepingStatus":"$housekeeping",
        "inspectionPending":false,"number":"$number","occupancy":"VACANT","readyForCheckIn":true,
        "roomId":"$id","roomTypeId":"$TYPE_1","serviceFlag":"NONE","version":3}"""

    private fun roomType(
        id: String,
        code: String,
    ) = """{"active":true,"code":"$code","createdAt":"2026-11-12T10:00:00Z","displayOrder":1,"featureIds":[],
        "id":"$id","maxAdults":2,"maxChildren":1,"name":"Tipo $code","standardAdults":2,"standardChildren":0,
        "updatedAt":"2026-11-12T10:00:00Z"}"""

    private fun room(id: String) =
        """{"active":true,"createdAt":"2026-11-12T10:00:00Z","featureIds":[],"id":"$id","number":"101",
        "roomTypeId":"$TYPE_1","updatedAt":"2026-11-12T10:00:00Z"}"""

    private fun page(
        items: List<String>,
        next: String?,
    ) = """{"items":[${items.joinToString(",")}]${next?.let { ""","nextCursor":"$it"""" }.orEmpty()}}"""

    @Test
    fun statusesReadAllPages() =
        runTest {
            core { request ->
                when (request.url.parameters["cursor"]) {
                    null -> json(page(listOf(status(ROOM_1, "101"), status(ROOM_2, "102")), "p2"))
                    "p2" -> json(page(listOf(status(ROOM_3, "103")), null))
                    else -> problem(HttpStatusCode.BadRequest, "INVALID_CURSOR")
                }
            }.use { core ->
                val statuses = core.rooms.statuses()
                assertEquals(listOf("101", "102", "103"), statuses.map { it.number })
                assertEquals(listOf(ROOM_1, ROOM_2, ROOM_3), statuses.map { it.roomId.toString() })
            }
            assertEquals(listOf("/api/v1/rooms/status", "/api/v1/rooms/status"), requests.map { it.url.encodedPath })
            assertEquals(listOf(null, "p2"), requests.map { it.url.parameters["cursor"] })
        }

    @Test
    fun roomTypesReadAllPages() =
        runTest {
            core { request ->
                when (request.url.parameters["cursor"]) {
                    null -> json(page(listOf(roomType(TYPE_1, "STD")), "p2"))
                    "p2" -> json(page(listOf(roomType(TYPE_2, "LUX")), null))
                    else -> problem(HttpStatusCode.BadRequest, "INVALID_CURSOR")
                }
            }.use { core ->
                assertEquals(listOf("STD", "LUX"), core.rooms.roomTypes().map { it.code })
            }
            assertEquals(listOf("/api/v1/room-types", "/api/v1/room-types"), requests.map { it.url.encodedPath })
            assertEquals(listOf(null, "p2"), requests.map { it.url.parameters["cursor"] })
        }

    @Test
    fun roomAndStatusById() =
        runTest {
            core { request ->
                when (request.url.encodedPath) {
                    "/api/v1/rooms/$ROOM_1" -> json(room(ROOM_1))
                    "/api/v1/rooms/$ROOM_1/status" -> json(status(ROOM_1, "101", "DIRTY"))
                    else -> problem(HttpStatusCode.NotFound, "ROOM_NOT_FOUND")
                }
            }.use { core ->
                val room = core.rooms.room(ROOM_1)
                assertEquals(ROOM_1, room.id.toString())
                val status = core.rooms.status(ROOM_1)
                assertEquals(RoomStatusResponse.HousekeepingStatus.DIRTY, status.housekeepingStatus)
                assertEquals(2, requests.size)
                // Um id que não é UUID nem sai para a rede.
                for (id in listOf("", "101", "../rooms", "$ROOM_1/status")) {
                    assertFailsWith<IllegalArgumentException>("id $id") { core.rooms.room(id) }
                    assertFailsWith<IllegalArgumentException>("id $id") { core.rooms.status(id) }
                }
                assertEquals(2, requests.size)
            }
        }

    @Test
    fun problemsAreApiErrors() =
        runTest {
            core { request ->
                when (request.url.encodedPath) {
                    "/api/v1/rooms/status" -> problem(HttpStatusCode.Forbidden, "PERMISSION_DENIED")
                    else -> problem(HttpStatusCode.NotFound, "ROOM_NOT_FOUND")
                }
            }.use { core ->
                val forbidden = assertFailsWith<ApiError.Problem> { core.rooms.statuses() }
                assertEquals(403, forbidden.status)
                assertEquals("PERMISSION_DENIED", forbidden.code)
                val missing = assertFailsWith<ApiError.Problem> { core.rooms.room(ROOM_2) }
                assertEquals(404, missing.status)
                assertEquals("ROOM_NOT_FOUND", missing.code)
                assertEquals("ROOM_NOT_FOUND", assertFailsWith<ApiError.Problem> { core.rooms.status(ROOM_2) }.code)
                assertEquals("ROOM_NOT_FOUND", assertFailsWith<ApiError.Problem> { core.rooms.roomTypes() }.code)
            }
        }

    @Test
    fun incompatibleEnumIsIncompatibleResponse() =
        runTest {
            core { json(page(listOf(status(ROOM_1, "101", "QUARANTINE")), null)) }.use { core ->
                val error = assertFailsWith<ApiError.IncompatibleResponse> { core.rooms.statuses() }
                // A causa não ecoa o corpo da resposta.
                assertNull(generateSequence(error as Throwable) { it.cause }.firstOrNull { "QUARANTINE" in "$it" })
            }
        }

    // ---- Governança (M6 E01) ----

    private val etag = "\"room-7\""

    private fun statusBody(housekeeping: String = "CLEAN") = status(ROOM_1, "101", housekeeping)

    private fun requestBody(index: Int): JsonObject =
        Json.parseToJsonElement(runBlocking { requests[index].body.toByteArray().decodeToString() }).jsonObject

    @Test
    fun statusVersionReturnsTheEtag() =
        runTest {
            core { json(statusBody(), HttpStatusCode.OK, "ETag" to etag) }.use { core ->
                val version = core.rooms.statusVersion(ROOM_1)
                assertEquals(etag, version.etag)
                assertEquals("101", version.status.number)
                assertFalse(version.toString().contains("101"))
            }
            assertEquals("/api/v1/rooms/$ROOM_1/status", requests.single().url.encodedPath)
            core { json(statusBody()) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.rooms.statusVersion(ROOM_1) }
            }
            core { json(statusBody(), HttpStatusCode.OK, "ETag" to " ") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.rooms.statusVersion(ROOM_1) }
            }
            core { problem(HttpStatusCode.NotFound, "ROOM_NOT_FOUND") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.rooms.statusVersion(ROOM_1) }
                assertEquals("ROOM_NOT_FOUND", error.code)
                assertFailsWith<IllegalArgumentException> { core.rooms.statusVersion("101") }
            }
        }

    @Test
    fun changeHousekeepingSendsIfMatchAndExplicitFields() =
        runTest {
            core { json(statusBody("DIRTY"), HttpStatusCode.OK, "ETag" to "\"room-8\"") }.use { core ->
                val current = RoomStatusVersion(Json.decodeFromString(statusBody()), etag)
                val done = core.rooms.changeHousekeeping(current, HousekeepingTransition.MARK_CLEAN, true)
                assertEquals("\"room-8\"", done.etag)
                core.rooms.changeHousekeeping(current, HousekeepingTransition.MARK_CLEAN, false)
                core.rooms.changeHousekeeping(current, HousekeepingTransition.MARK_DIRTY, true)
                core.rooms.changeHousekeeping(current, HousekeepingTransition.MARK_INSPECTED, true)
                core.rooms.changeHousekeeping(current, HousekeepingTransition.REJECT_INSPECTION, true)
            }
            requests.forEach {
                assertEquals("/api/v1/rooms/$ROOM_1/housekeeping-status", it.url.encodedPath)
                assertEquals(etag, it.headers["If-Match"])
                assertFalse(it.headers.contains("Idempotency-Key"))
            }
            val expected =
                listOf(
                    "MARK_CLEAN" to true,
                    "MARK_CLEAN" to false,
                    "MARK_DIRTY" to false,
                    "MARK_INSPECTED" to false,
                    "REJECT_INSPECTION" to false,
                )
            val sent =
                expected.indices.map {
                    val body = requestBody(it)
                    body["transition"]!!.jsonPrimitive.content to body["requiresInspection"]!!.jsonPrimitive.boolean
                }
            assertEquals(expected, sent)
        }

    @Test
    fun changeHousekeepingErrorsAreTyped() =
        runTest {
            val current = RoomStatusVersion(Json.decodeFromString(statusBody()), etag)
            core { problem(HttpStatusCode.PreconditionFailed, "PRECONDITION_FAILED") }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> {
                    core.rooms.changeHousekeeping(current, HousekeepingTransition.MARK_DIRTY, false)
                }
            }
            core { problem(HttpStatusCode.UnprocessableEntity, "HOUSEKEEPING_TRANSITION_NOT_ALLOWED") }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> {
                        core.rooms.changeHousekeeping(current, HousekeepingTransition.MARK_INSPECTED, false)
                    }
                assertEquals("HOUSEKEEPING_TRANSITION_NOT_ALLOWED", error.code)
            }
            core { json(statusBody()) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> {
                    core.rooms.changeHousekeeping(current, HousekeepingTransition.MARK_DIRTY, false)
                }
            }
        }

    @Test
    fun changeHousekeepingRefusesABlankEtagBeforeTheNetwork() =
        runTest {
            val read: RoomStatusResponse = Json.decodeFromString(statusBody())
            core { json(statusBody(), HttpStatusCode.OK, "ETag" to etag) }.use { core ->
                for (blank in listOf("", " ")) {
                    assertFailsWith<LocalValidationException> {
                        val current = RoomStatusVersion(read, blank)
                        core.rooms.changeHousekeeping(current, HousekeepingTransition.MARK_DIRTY, false)
                    }
                }
            }
            assertEquals(0, requests.size)
        }

    private val observation =
        """{"id":"$ROOM_2","observedAt":"2026-11-12T10:00:00Z","observedBy":"$ROOM_3","occupancy":"OCCUPIED",
        "roomId":"$ROOM_1"}"""

    @Test
    fun recordObservationSendsTheGuestCount() =
        runTest {
            core { json(observation, HttpStatusCode.Created) }.use { core ->
                core.rooms.recordObservation(ROOM_1, FoundOccupancy.OCCUPIED, 3)
                core.rooms.recordObservation(ROOM_1, FoundOccupancy.OCCUPIED, null)
                core.rooms.recordObservation(ROOM_1, FoundOccupancy.VACANT, null)
                core.rooms.recordObservation(ROOM_1, FoundOccupancy.OCCUPIED, 1)
                core.rooms.recordObservation(ROOM_1, FoundOccupancy.OCCUPIED, 40)
            }
            requests.forEach {
                assertEquals("/api/v1/rooms/$ROOM_1/housekeeping-observations", it.url.encodedPath)
                assertFalse(it.headers.contains("If-Match"))
                assertFalse(it.headers.contains("Idempotency-Key"))
            }
            assertEquals(JsonPrimitive(3), requestBody(0)["guestCount"])
            assertEquals("OCCUPIED", requestBody(0)["occupancy"]!!.jsonPrimitive.content)
            assertFalse(requestBody(1).containsKey("guestCount"))
            assertEquals("VACANT", requestBody(2)["occupancy"]!!.jsonPrimitive.content)
            assertFalse(requestBody(2).containsKey("guestCount"))
            assertEquals(JsonPrimitive(1), requestBody(3)["guestCount"])
            assertEquals(JsonPrimitive(40), requestBody(4)["guestCount"])
        }

    @Test
    fun recordObservationRefusesBadCountsBeforeTheNetwork() =
        runTest {
            core { json(observation, HttpStatusCode.Created) }.use { core ->
                // 0 fica fora da checagem de eco: o "0" de "1 a 40" na mensagem fixa o contém.
                for (count in listOf(41, -7, 123456)) {
                    val error =
                        assertFailsWith<LocalValidationException> {
                            core.rooms.recordObservation(ROOM_1, FoundOccupancy.OCCUPIED, count)
                        }
                    assertFalse(error.message.orEmpty().contains(count.toString()), "mensagem ecoou o valor")
                }
                assertFailsWith<LocalValidationException> {
                    core.rooms.recordObservation(ROOM_1, FoundOccupancy.OCCUPIED, 0)
                }
                assertFailsWith<LocalValidationException> {
                    core.rooms.recordObservation(ROOM_1, FoundOccupancy.VACANT, 2)
                }
                assertFailsWith<IllegalArgumentException> {
                    core.rooms.recordObservation("101", FoundOccupancy.OCCUPIED, 2)
                }
            }
            assertEquals(0, requests.size)
        }

    @Test
    fun recordObservationErrorsAreTyped() =
        runTest {
            core { problem(HttpStatusCode.BadRequest, "GUEST_COUNT_INVALID") }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> {
                        core.rooms.recordObservation(ROOM_1, FoundOccupancy.OCCUPIED, 2)
                    }
                assertEquals("GUEST_COUNT_INVALID", error.code)
            }
            core { problem(HttpStatusCode.UnprocessableEntity, "ROOM_INACTIVE") }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> {
                        core.rooms.recordObservation(ROOM_1, FoundOccupancy.VACANT, null)
                    }
                assertEquals("ROOM_INACTIVE", error.code)
            }
        }

    @Test
    fun setServiceFlagSendsTheFlag() =
        runTest {
            core { json(statusBody(), HttpStatusCode.OK, "ETag" to "\"room-9\"") }.use { core ->
                assertEquals("\"room-9\"", core.rooms.setServiceFlag(ROOM_1, RoomServiceFlag.DO_NOT_DISTURB).etag)
                core.rooms.setServiceFlag(ROOM_1, RoomServiceFlag.MAKE_UP_ROOM)
                core.rooms.setServiceFlag(ROOM_1, RoomServiceFlag.NONE)
            }
            assertEquals(
                listOf("DO_NOT_DISTURB", "MAKE_UP_ROOM", "NONE"),
                requests.indices.map { requestBody(it)["flag"]!!.jsonPrimitive.content },
            )
            requests.forEach {
                assertEquals("/api/v1/rooms/$ROOM_1/service-flag", it.url.encodedPath)
                assertFalse(it.headers.contains("If-Match"))
                assertFalse(it.headers.contains("Idempotency-Key"))
            }
            core { json(statusBody()) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> {
                    core.rooms.setServiceFlag(ROOM_1, RoomServiceFlag.NONE)
                }
            }
            core { problem(HttpStatusCode.UnprocessableEntity, "ROOM_NOT_OCCUPIED") }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> { core.rooms.setServiceFlag(ROOM_1, RoomServiceFlag.NONE) }
                assertEquals("ROOM_NOT_OCCUPIED", error.code)
                assertFailsWith<IllegalArgumentException> { core.rooms.setServiceFlag("x", RoomServiceFlag.NONE) }
            }
        }

    private fun change(id: String) =
        """{"changedAt":"2026-11-12T10:00:00Z","changedBy":null,"field":"SERVICE_FLAG","from":"NONE","id":"$id",
        "source":"MANUAL","to":"DO_NOT_DISTURB","version":4}"""

    @Test
    fun historyPageReadsTheCursor() =
        runTest {
            core { request ->
                when (request.url.parameters["cursor"]) {
                    null -> json(page(listOf(change(ROOM_2)), "p2"))
                    else -> json("""{"items":[${change(ROOM_3)}],"nextCursor":"  "}""")
                }
            }.use { core ->
                val first = core.rooms.historyPage(ROOM_1, null)
                assertEquals("p2", first.nextCursor)
                assertEquals(listOf(ROOM_2), first.items.map { it.id.toString() })
                val second = core.rooms.historyPage(ROOM_1, "p2", 10)
                assertNull(second.nextCursor)
                assertFailsWith<IllegalArgumentException> { core.rooms.historyPage("x", null) }
            }
            assertEquals("/api/v1/rooms/$ROOM_1/status-history", requests[0].url.encodedPath)
            assertEquals("50", requests[0].url.parameters["limit"])
            assertEquals("10", requests[1].url.parameters["limit"])
            assertEquals("p2", requests[1].url.parameters["cursor"])
        }

    private fun discrepancy(
        roomId: String,
        number: String,
    ) = """{"frontDeskOccupancy":"OCCUPIED","kind":"OCCUPIED_BUT_FOUND_VACANT","number":"$number",
        "observationId":"$ROOM_3","observedAt":"2026-11-12T10:00:00Z","observedBy":"$ROOM_2",
        "observedOccupancy":"VACANT","roomId":"$roomId"}"""

    @Test
    fun discrepanciesReadsEveryPage() =
        runTest {
            core { request ->
                when (request.url.parameters["cursor"]) {
                    null -> json(page(listOf(discrepancy(ROOM_1, "101"), discrepancy(ROOM_2, "102")), "p2"))
                    "p2" -> json(page(listOf(discrepancy(ROOM_3, "103")), null))
                    else -> problem(HttpStatusCode.BadRequest, "INVALID_CURSOR")
                }
            }.use { core ->
                assertEquals(listOf("101", "102", "103"), core.rooms.discrepancies().map { it.number })
            }
            assertEquals(listOf(null, "p2"), requests.map { it.url.parameters["cursor"] })
            assertEquals("/api/v1/rooms/discrepancies", requests[0].url.encodedPath)
        }
}
