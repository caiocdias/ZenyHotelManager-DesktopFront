package com.zeny.desktop.seed

import com.zeny.desktop.core.error.ApiError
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
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

private const val ROOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d11"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d21"
private const val LF_PATH = "/api/v1/lost-and-found-items"
private const val DAMAGE_PATH = "/api/v1/damage-reports"
private val JSON = headersOf(HttpHeaders.ContentType, "application/json")

/** Ataque do testador de etapa (M6 E11): a leitura das descrições do seed sobre o `core`, com o `MockEngine`. */
class CoreOccurrenceGatewayTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()

    private fun item(
        n: Int,
        description: String,
        status: String,
    ) = """{"id":"0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c0$n","roomId":"$ROOM","areaId":null,
        "description":"$description","storagePlace":null,"status":"$status","source":"MANUAL","expired":false,
        "foundAt":"2026-11-20T13:00:00Z","reportedBy":"$USER","returnedTo":null,"disposalReason":null,
        "resolvedAt":null,"resolvedBy":null,"createdAt":"2026-11-20T13:00:00Z","updatedAt":"2026-11-20T13:00:00Z"}"""

    private fun damage(
        n: Int,
        description: String,
        status: String,
    ) = """{"id":"0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e0$n","roomId":"$ROOM","areaId":null,
        "description":"$description","estimatedCost":"150.00","finalAmount":null,"transactionCodeId":null,
        "reservationId":null,"folioId":null,"postingId":null,"status":"$status","source":"MANUAL",
        "waiverReason":null,"occurredAt":"2026-11-20T13:00:00Z","reportedBy":"$USER",
        "createdAt":"2026-11-20T13:00:00Z","updatedAt":"2026-11-20T13:00:00Z"}"""

    @Test
    fun foundDescriptionsReadEveryPageOfEveryStatusWithoutTheExpiredFilter() =
        runTest {
            SeedCore(
                SERVER_A,
                MockEngine { request ->
                    requests += request
                    val body =
                        if (request.url.parameters["cursor"] == null) {
                            """{"items":[${item(1, "Primeiro", "STORED")}],"nextCursor":"c2"}"""
                        } else {
                            """{"items":[${item(2, "Segundo", "DONATED")}],"nextCursor":null}"""
                        }
                    respond(body, HttpStatusCode.OK, JSON)
                },
            ).use {
                assertEquals(setOf("Primeiro", "Segundo"), CoreOccurrenceGateway(it.core).foundDescriptions())
            }
            assertEquals(2, requests.size, "não leu todas as páginas")
            requests.forEach {
                assertEquals(HttpMethod.Get, it.method)
                assertEquals(LF_PATH, it.url.encodedPath)
                assertNull(it.url.parameters["expired"], "o filtro de vencidos esconderia os do prazo")
            }
            assertEquals("c2", requests[1].url.parameters["cursor"])
        }

    @Test
    fun damageDescriptionsReadEveryPage() =
        runTest {
            SeedCore(
                SERVER_A,
                MockEngine { request ->
                    requests += request
                    val body =
                        if (request.url.parameters["cursor"] == null) {
                            """{"items":[${damage(1, "Primeiro", "REPORTED")}],"nextCursor":"c2"}"""
                        } else {
                            """{"items":[${damage(2, "Segundo", "WAIVED")}],"nextCursor":null}"""
                        }
                    respond(body, HttpStatusCode.OK, JSON)
                },
            ).use {
                assertEquals(setOf("Primeiro", "Segundo"), CoreOccurrenceGateway(it.core).damageDescriptions())
            }
            assertEquals(2, requests.size)
            requests.forEach { assertEquals(DAMAGE_PATH, it.url.encodedPath) }
            assertEquals("c2", requests[1].url.parameters["cursor"])
        }

    @Test
    fun aFailedReadSurfacesInsteadOfLookingEmpty() =
        runTest {
            SeedCore(
                SERVER_A,
                MockEngine { request ->
                    requests += request
                    if (request.url.parameters["cursor"] == null) {
                        val first =
                            if (request.url.encodedPath == LF_PATH) {
                                item(1, "Primeiro", "STORED")
                            } else {
                                damage(1, "Primeiro", "REPORTED")
                            }
                        respond("""{"items":[$first],"nextCursor":"c2"}""", HttpStatusCode.OK, JSON)
                    } else {
                        respond("", HttpStatusCode.ServiceUnavailable)
                    }
                },
            ).use {
                val gateway = CoreOccurrenceGateway(it.core)
                assertFailsWith<ApiError> { gateway.foundDescriptions() }
                assertFailsWith<ApiError> { gateway.damageDescriptions() }
            }
            assertFalse(requests.any { it.method == HttpMethod.Post }, "nada foi registrado")
        }
}
