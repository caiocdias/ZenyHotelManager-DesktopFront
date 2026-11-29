package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.json
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val BLOCK = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val TYPE_A = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val PLAN = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c03"
private const val GUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c04"
private const val COMPANY = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c05"
private const val BOOKING = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c07"
private const val COMPANY_GUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c08"
private const val FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c06"
private const val VERSION = "\"3\""
private const val STAMP = "2026-11-12T10:00:00Z"

/** A fachada dos bloqueios de grupo contra o `MockEngine`. */
class RoomBlocksFacadeTest {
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

    private val block =
        """{"allocations":[{"date":"2026-12-10","pickedUp":1,"quantity":5,"rate":"250.00","released":0,
        "remaining":4,"roomTypeId":"$TYPE_A"}],"code":"GRP-0001","createdAt":"$STAMP","cutoffDate":"2026-12-05",
        "folioId":"$FOLIO","holderGuestId":"$GUEST","id":"$BLOCK","name":"Casamento","ratePlanId":"$PLAN",
        "status":"ACTIVE","totalPickedUp":1,"totalQuantity":5,"version":3}"""

    private fun lastBody(): JsonObject = Json.parseToJsonElement(bodies.last()).jsonObject

    private val allocation =
        BlockAllocationInput(TYPE_A, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 12), 5, BigDecimal("250.00"))

    @Test
    fun listSendsStatusCursorAndLimitAndReturnsTheNextCursor() =
        runTest {
            core { json("""{"items":[$block],"nextCursor":"abc"}""") }.use { core ->
                val page = core.roomBlocks.blocks("ACTIVE", "c0", 20)
                assertEquals(
                    BLOCK,
                    page.items
                        .single()
                        .id
                        .toString(),
                )
                assertEquals("abc", page.nextCursor)
                core.roomBlocks.blocks(null, null, 20)
            }
            val first = requests.first().url
            assertEquals("/api/v1/room-blocks", first.encodedPath)
            assertEquals(listOf("ACTIVE", "c0", "20"), listOf("status", "cursor", "limit").map { first.parameters[it] })
            assertNull(requests.last().url.parameters["status"])
        }

    @Test
    fun unknownStatusFilterIsRefusedBeforeTheNetwork() =
        runTest {
            core { json("""{"items":[]}""") }.use { core ->
                assertFailsWith<IllegalArgumentException> { core.roomBlocks.blocks("OTHER", null, 20) }
            }
            assertEquals(0, requests.size)
        }

    @Test
    fun readReturnsTheEtagAndRequiresIt() =
        runTest {
            core { json(block, HttpStatusCode.OK, HttpHeaders.ETag to VERSION) }.use { core ->
                assertEquals(VERSION, core.roomBlocks.block(BLOCK).etag)
            }
            core { json(block) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.roomBlocks.block(BLOCK) }
                assertFailsWith<IllegalArgumentException> { core.roomBlocks.block("x") }
            }
        }

    @Test
    fun createSendsIdempotencyKeyAndEveryField() =
        runTest {
            val input = RoomBlockInput("Casamento", GUEST, null, PLAN, LocalDate.of(2026, 12, 5), listOf(allocation))
            val intent = Intent()
            core { json(block, HttpStatusCode.Created) }.use { core ->
                assertEquals(
                    BLOCK,
                    core.roomBlocks
                        .create(input, intent)
                        .id
                        .toString(),
                )
            }
            val request = requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/room-blocks", request.url.encodedPath)
            assertEquals(intent.key, request.headers["Idempotency-Key"])
            val body = lastBody()
            assertEquals("Casamento", body["name"]?.jsonPrimitive?.content)
            assertEquals(GUEST, body["holderGuestId"]?.jsonPrimitive?.content)
            assertTrue("holderCompanyId" in body)
            assertEquals(PLAN, body["ratePlanId"]?.jsonPrimitive?.content)
            assertEquals("2026-12-05", body["cutoffDate"]?.jsonPrimitive?.content)
            val sent = body["allocations"]!!.jsonArray.single().jsonObject
            assertEquals(
                listOf(TYPE_A, "2026-12-10", "2026-12-12", "5", "250.00"),
                listOf("roomTypeId", "from", "to", "quantity", "rate").map { sent[it]!!.jsonPrimitive.content },
            )
        }

    @Test
    fun createWithCompanyHolderSendsTheCompanyAndRetrySendsTheSameKey() =
        runTest {
            val input = RoomBlockInput("Feira", null, COMPANY, PLAN, LocalDate.of(2026, 12, 5), listOf(allocation))
            val intent = Intent()
            core { json(block, HttpStatusCode.Created) }.use { core ->
                core.roomBlocks.create(input, intent)
                core.roomBlocks.create(input, intent)
            }
            assertEquals(COMPANY, lastBody()["holderCompanyId"]?.jsonPrimitive?.content)
            assertEquals(requests[0].headers["Idempotency-Key"], requests[1].headers["Idempotency-Key"])
        }

    @Test
    fun changeSendsIfMatch() =
        runTest {
            val input = RoomBlockChangeInput("Casamento 2", LocalDate.of(2026, 12, 6), listOf(allocation))
            core { json(block, HttpStatusCode.OK, HttpHeaders.ETag to "\"4\"") }.use { core ->
                assertEquals("\"4\"", core.roomBlocks.change(BLOCK, input, VERSION).etag)
                assertFailsWith<IllegalArgumentException> { core.roomBlocks.change(BLOCK, input, " ") }
            }
            val request = requests.single()
            assertEquals(HttpMethod.Put, request.method)
            assertEquals("/api/v1/room-blocks/$BLOCK", request.url.encodedPath)
            assertEquals(VERSION, request.headers["If-Match"])
            assertEquals("Casamento 2", lastBody()["name"]?.jsonPrimitive?.content)
            assertEquals("2026-12-06", lastBody()["cutoffDate"]?.jsonPrimitive?.content)
            assertEquals(1, lastBody()["allocations"]!!.jsonArray.size)
        }

    @Test
    fun problemCodesBecomeApiErrors() =
        runTest {
            core { json("""{"code":"ROOM_TYPE_UNAVAILABLE","detail":"x"}""", HttpStatusCode.Conflict) }.use { core ->
                val input = RoomBlockInput("A", GUEST, null, PLAN, LocalDate.of(2026, 12, 5), listOf(allocation))
                val error = assertFailsWith<ApiError.Problem> { core.roomBlocks.create(input, Intent()) }
                assertEquals("ROOM_TYPE_UNAVAILABLE", error.code)
            }
        }

    private val booking =
        """{"channel":"DIRECT","code":"B-77","createdAt":"$STAMP","holderGuestId":"$GUEST","id":"$BOOKING",
        "origin":"PHONE","reservations":[],"restrictionAlerts":[],"version":1}"""

    private val stay =
        BlockReservationInput(
            TYPE_A,
            LocalDate.of(2026, 12, 10),
            LocalDate.of(2026, 12, 12),
            2,
            listOf(4, 9),
            "Andar alto",
            GUEST,
        )

    @Test
    fun pickUpSendsIdempotencyKeyAndEveryField() =
        runTest {
            val intent = Intent()
            core { json(booking, HttpStatusCode.Created) }.use { core ->
                val made = core.roomBlocks.pickUp(BLOCK, BlockPickUpInput(COMPANY_GUEST, "PHONE", stay), intent)
                assertEquals("B-77", made.code)
            }
            val request = requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/room-blocks/$BLOCK/pick-up", request.url.encodedPath)
            assertEquals(intent.key, request.headers["Idempotency-Key"])
            val body = lastBody()
            assertEquals(COMPANY_GUEST, body["holderGuestId"]?.jsonPrimitive?.content)
            assertEquals("PHONE", body["origin"]?.jsonPrimitive?.content)
            val sent = body["reservation"]!!.jsonObject
            assertEquals(
                listOf(TYPE_A, "2026-12-10", "2026-12-12", "2", "Andar alto", "EVENT"),
                listOf("roomTypeId", "arrival", "departure", "adults", "specialRequests", "segment").map {
                    sent[it]!!.jsonPrimitive.content
                },
            )
            assertEquals(listOf("4", "9"), sent["childAges"]!!.jsonArray.map { it.jsonPrimitive.content })
            val guest = sent["guests"]!!.jsonArray.single().jsonObject
            assertEquals(GUEST, guest["guestId"]?.jsonPrimitive?.content)
            assertEquals("true", guest["primary"]?.jsonPrimitive?.content)
        }

    @Test
    fun pickUpWithoutHolderOrGuestSendsExplicitNullAndEmptyGuests() =
        runTest {
            val bare = stay.copy(guestId = null, specialRequests = null)
            core { json(booking, HttpStatusCode.Created) }.use { core ->
                core.roomBlocks.pickUp(BLOCK, BlockPickUpInput(null, "FRONT_DESK", bare), Intent())
            }
            val body = lastBody()
            assertTrue("holderGuestId" in body)
            assertNull(body["holderGuestId"]?.jsonPrimitive?.contentOrNull)
            val sent = body["reservation"]!!.jsonObject
            assertEquals(0, sent["guests"]!!.jsonArray.size)
            assertNull(sent["specialRequests"]?.jsonPrimitive?.contentOrNull)
        }

    @Test
    fun roomingListSendsEveryReservation() =
        runTest {
            val intent = Intent()
            val second = stay.copy(guestId = null, adults = 1, childAges = emptyList())
            core { json(booking, HttpStatusCode.Created) }.use { core ->
                core.roomBlocks.roomingList(BLOCK, RoomingListInput(null, "EMAIL", listOf(stay, second)), intent)
                assertFailsWith<IllegalArgumentException> {
                    core.roomBlocks.roomingList(BLOCK, RoomingListInput(null, "EMAIL", emptyList()), intent)
                }
                assertFailsWith<IllegalArgumentException> {
                    core.roomBlocks.roomingList(BLOCK, RoomingListInput(null, "NOPE", listOf(stay)), intent)
                }
            }
            val request = requests.single()
            assertEquals("/api/v1/room-blocks/$BLOCK/rooming-list", request.url.encodedPath)
            assertEquals(intent.key, request.headers["Idempotency-Key"])
            val body = lastBody()
            assertEquals("EMAIL", body["origin"]?.jsonPrimitive?.content)
            val sent = body["reservations"]!!.jsonArray.map { it.jsonObject }
            assertEquals(listOf("2", "1"), sent.map { it["adults"]!!.jsonPrimitive.content })
            assertEquals(listOf(1, 0), sent.map { it["guests"]!!.jsonArray.size })
            assertEquals(listOf("EVENT", "EVENT"), sent.map { it["segment"]!!.jsonPrimitive.content })
        }
}
