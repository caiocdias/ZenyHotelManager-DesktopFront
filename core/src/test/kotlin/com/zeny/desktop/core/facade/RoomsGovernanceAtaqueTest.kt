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
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

private const val ROOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val ROOM_B = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val USER_A = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
private const val USER_B = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e02"
private const val USER_C = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e03"

/** Ataques do testador à governança no `core` (M6 E01): `428`, `limit`, cursor em branco e a leitura dos nomes. */
class RoomsGovernanceAtaqueTest {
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
    ) = """{"active":true,"changedAt":"2026-11-12T10:00:00Z","housekeepingStatus":"CLEAN",
        "inspectionPending":false,"number":"$number","occupancy":"VACANT","readyForCheckIn":true,
        "roomId":"$id","roomTypeId":"$TYPE","serviceFlag":"NONE","version":3}"""

    private fun roomType(code: String) =
        """{"active":true,"code":"$code","createdAt":"2026-11-12T10:00:00Z","displayOrder":1,"featureIds":[],
        "id":"$TYPE","maxAdults":2,"maxChildren":1,"name":"Tipo $code","standardAdults":2,"standardChildren":0,
        "updatedAt":"2026-11-12T10:00:00Z"}"""

    private fun user(
        id: String,
        name: String,
    ) = """{"active":true,"administrator":false,"createdAt":"2026-11-12T10:00:00Z","hasPin":false,"id":"$id",
        "login":"l-${id.takeLast(2)}","name":"$name","passwordChangeRequired":false,"roles":[],
        "updatedAt":"2026-11-12T10:00:00Z"}"""

    private val current =
        RoomStatusVersion(Json.decodeFromString<RoomStatusResponse>(status(ROOM, "101")), "\"room-3\"")

    @Test
    fun preconditionRequiredWithBodyIsATyped428Problem() =
        runTest {
            core { problem(HttpStatusCode.PreconditionRequired, "PRECONDITION_REQUIRED") }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> {
                        core.rooms.changeHousekeeping(current, HousekeepingTransition.MARK_DIRTY, false)
                    }
                assertEquals(428, error.status)
                assertEquals("PRECONDITION_REQUIRED", error.code)
            }
            assertEquals(1, requests.size, "o 428 foi repetido sozinho")
        }

    @Test
    fun preconditionRequiredWithoutBodyIsUnexpected428() =
        runTest {
            core { respond("", HttpStatusCode.PreconditionRequired) }.use { core ->
                val error =
                    assertFailsWith<ApiError.Unexpected> {
                        core.rooms.changeHousekeeping(current, HousekeepingTransition.MARK_DIRTY, false)
                    }
                assertEquals(428, error.status)
            }
            assertEquals(1, requests.size, "o 428 foi repetido sozinho")
        }

    @Test
    fun historyPageLimitOutOfTheContractRangeComesBackTyped() =
        runTest {
            core { request ->
                val limit = request.url.parameters["limit"]?.toIntOrNull()
                if (limit == null || limit !in 1..200) {
                    problem(HttpStatusCode.BadRequest, "VALIDATION_ERROR")
                } else {
                    json("""{"items":[]}""")
                }
            }.use { core ->
                for (limit in listOf(0, 201, -1)) {
                    val error = assertFailsWith<ApiError.Problem> { core.rooms.historyPage(ROOM, null, limit) }
                    assertEquals(400, error.status)
                }
                assertNull(core.rooms.historyPage(ROOM, null, 200).nextCursor)
                assertNull(core.rooms.historyPage(ROOM, null, 1).nextCursor)
            }
            assertEquals(listOf("0", "201", "-1", "200", "1"), requests.map { it.url.parameters["limit"] })
        }

    @Test
    fun blankCursorEndsStatusesAndRoomTypes() =
        runTest {
            core { request ->
                when {
                    request.url.encodedPath.endsWith("/rooms/status") && request.url.parameters["cursor"] == null -> {
                        json("""{"items":[${status(ROOM, "101")},${status(ROOM_B, "102")}],"nextCursor":"   "}""")
                    }

                    request.url.encodedPath.endsWith("/room-types") && request.url.parameters["cursor"] == null -> {
                        json("""{"items":[${roomType("STD")}],"nextCursor":""}""")
                    }

                    else -> {
                        problem(HttpStatusCode.BadRequest, "INVALID_CURSOR")
                    }
                }
            }.use { core ->
                assertEquals(listOf("101", "102"), core.rooms.statuses().map { it.number })
                assertEquals(listOf("STD"), core.rooms.roomTypes().map { it.code })
            }
            assertEquals(2, requests.size, "cursor em branco foi seguido como página seguinte")
        }

    @Test
    fun userNamesSkipsEmptyPagesAndToleratesARepeatedId() =
        runTest {
            core { request ->
                when (request.url.parameters["cursor"]) {
                    null -> json("""{"items":[${user(USER_A, "Ana Souza")}],"nextCursor":"p2"}""")
                    "p2" -> json("""{"items":[],"nextCursor":"p3"}""")
                    "p3" -> json("""{"items":[${user(USER_A, "Ana Souza")},${user(USER_B, "Bia Lima")}]}""")
                    else -> problem(HttpStatusCode.BadRequest, "INVALID_CURSOR")
                }
            }.use { core ->
                val names = core.account.userNames()
                assertEquals("Ana Souza", names.nameOf(USER_A))
                assertEquals("Bia Lima", names.nameOf(USER_B))
                assertNull(names.nameOf(USER_C))
                assertEquals("UserNames(count=2)", names.toString(), "o id repetido contou duas vezes")
            }
            assertEquals(listOf(null, "p2", "p3"), requests.map { it.url.parameters["cursor"] })
            assertEquals(listOf("200", "200", "200"), requests.map { it.url.parameters["limit"] })
        }

    @Test
    fun userNamesWithAnEmptyListIsEmptyAndStopsOnABlankCursor() =
        runTest {
            core { request ->
                when (request.url.parameters["cursor"]) {
                    null -> json("""{"items":[],"nextCursor":"  "}""")
                    else -> problem(HttpStatusCode.BadRequest, "INVALID_CURSOR")
                }
            }.use { core ->
                val names = core.account.userNames()
                assertNull(names.nameOf(USER_A))
                assertEquals("UserNames(count=0)", names.toString())
            }
            assertEquals(1, requests.size)
        }
}
