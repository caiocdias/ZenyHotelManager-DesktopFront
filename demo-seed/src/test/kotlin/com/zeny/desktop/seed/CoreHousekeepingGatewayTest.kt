package com.zeny.desktop.seed

import com.zeny.desktop.seed.sdk.SERVER_A
import com.zeny.desktop.seed.sdk.SeedCore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals

private const val TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b21"
private const val OTHER_TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b22"
private const val ROOM_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b11"
private const val ROOM_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b12"
private const val ROOM_3 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b13"
private const val AREA = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b14"

/** As avulsas do seed sobre `seed.core.housekeeping`, com o `MockEngine`. */
class CoreHousekeepingGatewayTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()

    private fun task(
        n: Int,
        room: String?,
        type: String,
        source: String,
    ) = """{"id":"0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a0$n","date":"2026-11-27",
        "roomId":${room?.let { "\"$it\"" }},"areaId":${if (room == null) "\"$AREA\"" else "null"},
        "cleaningTypeId":"$type","status":"PENDING","source":"$source","priority":3,"credits":1,
        "arrivalExpected":false,"assignedEmployeeId":null,"assignmentPosition":null,"notes":null,
        "refusalReason":null,"hasConflict":false,"rejectedItems":[],"createdAt":"2026-11-27T09:00:00Z",
        "updatedAt":"2026-11-27T09:00:00Z","startedAt":null,"finishedAt":null,"workedSeconds":0}"""

    @Test
    fun adHocRoomsReadsEveryPageOfTheDateAndKeepsTheAdHocOfTheTypeInARoom() =
        runTest {
            val core =
                SeedCore(
                    SERVER_A,
                    MockEngine { request ->
                        requests += request
                        val body =
                            if (request.url.parameters["cursor"] == null) {
                                """{"items":[${task(1, ROOM_1, TYPE, "AD_HOC")},${task(2, ROOM_2, TYPE, "CHECKOUT")}],
                                "nextCursor":"c2"}"""
                            } else {
                                """{"items":[${task(
                                    3,
                                    ROOM_3,
                                    TYPE,
                                    "AD_HOC",
                                )},${task(4, ROOM_2, OTHER_TYPE, "AD_HOC")},
                                ${task(5, null, TYPE, "AD_HOC")}],"nextCursor":null}"""
                            }
                        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    },
                )
            core.use {
                val rooms = CoreHousekeepingGateway(it.core).adHocRooms(LocalDate.of(2026, 11, 27), TYPE)

                assertEquals(setOf(ROOM_1, ROOM_3), rooms)
            }
            assertEquals(2, requests.size)
            requests.forEach {
                assertEquals(HttpMethod.Get, it.method)
                assertEquals("/api/v1/housekeeping-tasks", it.url.encodedPath)
                assertEquals("2026-11-27", it.url.parameters["date"])
            }
            assertEquals("c2", requests[1].url.parameters["cursor"])
        }
}
