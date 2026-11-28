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
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ITEM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val ITEM_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val ITEM_3 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c03"
private const val ROOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c11"
private const val AREA = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c12"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c21"
private const val PATH = "/api/v1/lost-and-found-items"
private const val DESCRIPTION = "Relógio SIGILO dourado"
private const val STORAGE = "Armário SIGILO 3"
private const val RETURNED_TO = "Fulano SIGILO"
private const val REASON = "Vencido SIGILO"

/** Os achados e perdidos contra o `MockEngine`: a lista, a leitura por id, o registro e as ações; dados fictícios. */
class LostAndFoundFacadeTest {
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

    @Suppress("LongParameterList") // os campos do achado que os testes variam
    private fun item(
        id: String = ITEM,
        room: String? = ROOM,
        area: String? = null,
        status: String = "STORED",
        expired: Boolean = false,
        storage: String? = STORAGE,
        returnedTo: String? = null,
        reason: String? = null,
        resolvedAt: String? = null,
    ) = """{"id":"$id","roomId":${room.quoted()},"areaId":${area.quoted()},"description":"$DESCRIPTION",
        "storagePlace":${storage.quoted()},"status":"$status","source":"MANUAL","expired":$expired,
        "foundAt":"2026-11-20T13:00:00Z","reportedBy":"$USER","returnedTo":${returnedTo.quoted()},
        "disposalReason":${reason.quoted()},"resolvedAt":${resolvedAt.quoted()},"resolvedBy":null,
        "createdAt":"2026-11-20T13:00:00Z","updatedAt":"2026-11-20T13:00:00Z"}"""

    private fun String?.quoted() = this?.let { "\"$it\"" } ?: "null"

    private suspend fun bodyOf(request: HttpRequestData): JsonObject =
        Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject

    @Test
    fun itemsReadEveryPageWithTheFilter() =
        runTest {
            val returnedJson =
                item(
                    ITEM_2,
                    room = null,
                    area = AREA,
                    status = "RETURNED",
                    storage = null,
                    returnedTo = RETURNED_TO,
                    resolvedAt = "2026-11-21T10:00:00Z",
                )
            core { request ->
                if (request.url.parameters["cursor"] == null) {
                    json("""{"items":[${item(ITEM_3, expired = true)},${item(ITEM)}],"nextCursor":"c2"}""")
                } else {
                    json("""{"items":[$returnedJson],"nextCursor":null}""")
                }
            }.use { core ->
                val first = core.lostAndFound.items(null, null, 50)
                val second = core.lostAndFound.items(null, first.nextCursor, 50)
                core.lostAndFound.items(true, null, 50)
                core.lostAndFound.items(false, null, 50)

                assertEquals(listOf(ITEM_3, ITEM), first.items.map { it.id }, "a ordem da resposta")
                assertEquals("c2", first.nextCursor)
                assertEquals(listOf(ITEM_2), second.items.map { it.id })
                assertNull(second.nextCursor)
                requests.forEach {
                    assertEquals(HttpMethod.Get, it.method)
                    assertEquals(PATH, it.url.encodedPath)
                    assertEquals("50", it.url.parameters["limit"])
                }
                assertNull(requests[0].url.parameters["expired"], "sem filtro, sem o parâmetro")
                assertEquals("c2", requests[1].url.parameters["cursor"])
                assertEquals("true", requests[2].url.parameters["expired"])
                assertEquals("false", requests[3].url.parameters["expired"])
                val row = first.items.first()
                assertEquals(ROOM, row.roomId)
                assertNull(row.areaId)
                assertEquals(DESCRIPTION, row.description)
                assertEquals(STORAGE, row.storagePlace)
                assertEquals("STORED", row.status)
                assertEquals("MANUAL", row.source)
                assertTrue(row.expired)
                assertEquals(Instant.parse("2026-11-20T13:00:00Z"), row.foundAt)
                assertNull(row.returnedTo)
                assertNull(row.disposalReason)
                assertNull(row.resolvedAt)
                assertNull(row.version, "a lista não tem versão por item")
                val returned = second.items.single()
                assertNull(returned.roomId)
                assertEquals(AREA, returned.areaId)
                assertNull(returned.storagePlace)
                assertEquals(RETURNED_TO, returned.returnedTo)
                assertEquals(Instant.parse("2026-11-21T10:00:00Z"), returned.resolvedAt)
            }
        }

    @Test
    fun itemReadsWithItsVersion() =
        runTest {
            core { json(item(), HttpStatusCode.OK, HttpHeaders.ETag to "\"7\"") }.use { core ->
                val read = core.lostAndFound.item(ITEM)

                assertEquals(ITEM, read.id)
                assertEquals(7L, read.version)
                assertEquals("$PATH/$ITEM", requests.single().url.encodedPath)
            }
            listOf<String?>(null, "W/\"7\"", "\"sete\"").forEach { etag ->
                core {
                    if (etag == null) json(item()) else json(item(), HttpStatusCode.OK, HttpHeaders.ETag to etag)
                }.use { core -> assertFailsWith<ApiError.IncompatibleResponse> { core.lostAndFound.item(ITEM) } }
            }
            core { problem(HttpStatusCode.NotFound, "HOUSEKEEPING_LOST_FOUND_NOT_FOUND") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.lostAndFound.item(ITEM) }
                assertEquals(404, error.status)
                assertEquals("O item de achados e perdidos não foi encontrado.", error.userMessage)
            }
            core { json("""{"items":[${item().replace("2026-11-20T13", "ontem")}]}""") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.lostAndFound.items(null, null, 50) }
            }
            requests.clear()
            core { error("não deveria chamar o servidor") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.lostAndFound.item("achado-1") }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun registerSendsExactlyOneLocation() =
        runTest {
            core { json(item(), HttpStatusCode.Created, HttpHeaders.ETag to "\"1\"") }.use { core ->
                val created =
                    core.lostAndFound.register(LostAndFoundRequest(ROOM, null, "  $DESCRIPTION  ", "  $STORAGE "))
                core.lostAndFound.register(LostAndFoundRequest(null, AREA, DESCRIPTION, "   "))
                core.lostAndFound.register(LostAndFoundRequest(null, AREA, DESCRIPTION, null))

                assertEquals(ITEM, created.id)
                assertEquals(1L, created.version)
                requests.forEach {
                    assertEquals(HttpMethod.Post, it.method)
                    assertEquals(PATH, it.url.encodedPath)
                    assertNull(it.headers["Idempotency-Key"], "o contrato não tem Idempotency-Key")
                }
                val inRoom = bodyOf(requests[0])
                assertEquals(setOf("roomId", "description", "storagePlace"), inRoom.keys)
                assertEquals(ROOM, inRoom.getValue("roomId").jsonPrimitive.content)
                assertEquals(DESCRIPTION, inRoom.getValue("description").jsonPrimitive.content, "aparada")
                assertEquals(STORAGE, inRoom.getValue("storagePlace").jsonPrimitive.content, "aparada")
                assertEquals(setOf("areaId", "description"), bodyOf(requests[1]).keys, "guarda vazia fica ausente")
                assertEquals(setOf("areaId", "description"), bodyOf(requests[2]).keys)
            }
            requests.clear()
            core { error("não deveria chamar o servidor") }.use { core ->
                listOf(
                    LostAndFoundRequest(ROOM, AREA, DESCRIPTION, null),
                    LostAndFoundRequest(null, null, DESCRIPTION, null),
                    LostAndFoundRequest(ROOM, null, "   ", null),
                    LostAndFoundRequest(ROOM, null, "SIGILO" + "x".repeat(495), null),
                    LostAndFoundRequest(ROOM, null, DESCRIPTION, "SIGILO" + "x".repeat(95)),
                    LostAndFoundRequest("uh-SIGILO", null, DESCRIPTION, null),
                    LostAndFoundRequest(null, "area-SIGILO", DESCRIPTION, null),
                ).forEach { input ->
                    val error = assertFailsWith<LocalValidationException> { core.lostAndFound.register(input) }
                    assertFalse("SIGILO" in error.message.orEmpty(), error.message)
                }
            }
            assertTrue(requests.isEmpty())
            core { json(item(), HttpStatusCode.Created, HttpHeaders.ETag to "\"1\"") }.use { core ->
                core.lostAndFound.register(
                    LostAndFoundRequest(ROOM, null, " " + "x".repeat(500) + " ", "x".repeat(100)),
                )
            }
            assertEquals(1, requests.size, "500 e 100 caracteres depois de aparar cabem")
        }

    @Test
    fun actionsSendIfMatchAndTheirBody() =
        runTest {
            core { request ->
                val status =
                    when {
                        request.url.encodedPath.endsWith("/return") -> "RETURNED"
                        request.url.encodedPath.endsWith("/discard") -> "DISCARDED"
                        request.url.encodedPath.endsWith("/donate") -> "DONATED"
                        else -> "STORED"
                    }
                json(item(status = status), HttpStatusCode.OK, HttpHeaders.ETag to "\"9\"")
            }.use { core ->
                val stored = core.lostAndFound.changeStoragePlace(ITEM, 3, "  $STORAGE  ")
                val returned = core.lostAndFound.returnItem(ITEM, 4, " $RETURNED_TO ")
                val discarded = core.lostAndFound.discard(ITEM, 5, " $REASON ")
                val donated = core.lostAndFound.donate(ITEM, 6, REASON)

                val results = listOf(stored, returned, discarded, donated)
                assertEquals(listOf("STORED", "RETURNED", "DISCARDED", "DONATED"), results.map { it.status })
                results.forEach { assertEquals(9L, it.version) }
                assertEquals(
                    listOf(
                        HttpMethod.Put to "$PATH/$ITEM/storage-place",
                        HttpMethod.Post to "$PATH/$ITEM/return",
                        HttpMethod.Post to "$PATH/$ITEM/discard",
                        HttpMethod.Post to "$PATH/$ITEM/donate",
                    ),
                    requests.map { it.method to it.url.encodedPath },
                )
                assertEquals(
                    listOf("\"3\"", "\"4\"", "\"5\"", "\"6\""),
                    requests.map { it.headers[HttpHeaders.IfMatch] },
                )
                assertEquals(mapOf("storagePlace" to STORAGE), bodyOf(requests[0]).texts())
                assertEquals(mapOf("returnedTo" to RETURNED_TO), bodyOf(requests[1]).texts())
                assertEquals(mapOf("reason" to REASON), bodyOf(requests[2]).texts())
                assertEquals(mapOf("reason" to REASON), bodyOf(requests[3]).texts())
            }
            requests.clear()
            core { error("não deveria chamar o servidor") }.use { core ->
                val refusals =
                    listOf<suspend () -> Unit>(
                        { core.lostAndFound.changeStoragePlace(ITEM, 1, "  ") },
                        { core.lostAndFound.changeStoragePlace(ITEM, 1, "SIGILO" + "x".repeat(95)) },
                        { core.lostAndFound.returnItem(ITEM, 1, "") },
                        { core.lostAndFound.returnItem(ITEM, 1, "SIGILO" + "x".repeat(195)) },
                        { core.lostAndFound.discard(ITEM, 1, " ") },
                        { core.lostAndFound.discard(ITEM, 1, "SIGILO" + "x".repeat(495)) },
                        { core.lostAndFound.donate(ITEM, 1, "") },
                        { core.lostAndFound.donate(ITEM, 1, "SIGILO" + "x".repeat(495)) },
                    )
                refusals.forEach { call ->
                    val error = assertFailsWith<LocalValidationException> { call() }
                    assertFalse("SIGILO" in error.message.orEmpty(), error.message)
                }
                assertFailsWith<ApiError.IncompatibleResponse> { core.lostAndFound.discard("achado-1", 1, REASON) }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun refusalsAreTyped() =
        runTest {
            core { problem(HttpStatusCode.PreconditionFailed, "PRECONDITION_FAILED") }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> { core.lostAndFound.returnItem(ITEM, 1, RETURNED_TO) }
            }
            val refusals =
                mapOf(
                    "PRECONDITION_REQUIRED" to (428 to "Recarregue o registro antes de alterá-lo."),
                    "HOUSEKEEPING_LOST_FOUND_NOT_EXPIRED" to
                        (409 to "O prazo de guarda deste achado ainda não terminou."),
                    "HOUSEKEEPING_LOST_FOUND_TRANSITION_NOT_ALLOWED" to
                        (409 to "Esta ação não vale para a situação atual do achado."),
                    "HOUSEKEEPING_OCCURRENCE_LOCATION_INVALID" to
                        (422 to "Escolha a UH ou a área comum da ocorrência, só uma."),
                    "HOUSEKEEPING_OCCURRENCE_UNKNOWN_LOCATION" to
                        (422 to "O local informado para a ocorrência não existe."),
                    "HOUSEKEEPING_DATA_INVALID" to
                        (400 to "Os dados da governança estão inválidos. Corrija e tente de novo."),
                )
            refusals.forEach { (code, expected) ->
                val (status, message) = expected
                core { problem(HttpStatusCode.fromValue(status), code) }.use { core ->
                    val calls =
                        listOf<suspend () -> Unit>(
                            { core.lostAndFound.discard(ITEM, 1, REASON) },
                            { core.lostAndFound.register(LostAndFoundRequest(ROOM, null, DESCRIPTION, null)) },
                        )
                    calls.forEach { call ->
                        val error = assertFailsWith<ApiError.Problem> { call() }
                        assertEquals(status, error.status)
                        assertEquals(code, error.code)
                        assertEquals(message, error.userMessage)
                    }
                }
            }
        }

    @Test
    fun toStringHidesTheTexts() {
        val item =
            LostAndFoundItem(
                id = ITEM,
                roomId = ROOM,
                areaId = null,
                description = DESCRIPTION,
                storagePlace = STORAGE,
                status = "RETURNED",
                source = "MANUAL",
                expired = false,
                foundAt = Instant.parse("2026-11-20T13:00:00Z"),
                returnedTo = RETURNED_TO,
                disposalReason = REASON,
                resolvedAt = null,
                version = 2,
            )
        val input = LostAndFoundRequest(ROOM, null, DESCRIPTION, STORAGE)

        assertFalse("SIGILO" in item.toString(), item.toString())
        assertTrue(ITEM in item.toString())
        assertFalse("SIGILO" in input.toString(), input.toString())
        assertTrue(ROOM in input.toString())
    }

    private fun JsonObject.texts(): Map<String, String> = mapValues { it.value.jsonPrimitive.content }
}
