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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ID_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val ID_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val TYPE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val FEATURE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
private const val ETAG = "\"7\""
private const val STAMP = "2026-11-12T10:00:00Z"

/** A fachada do cadastro de UHs, tipos, áreas e características contra o `MockEngine`, pelo `ZenyCore` real. */
class RoomRegistryFacadeTest {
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

    private fun room(
        id: String = ID_1,
        active: Boolean = true,
    ) = """{"active":$active,"createdAt":"$STAMP","featureIds":["$FEATURE_ID"],"floor":"1","id":"$id","number":"101",
        "roomTypeId":"$TYPE_ID","updatedAt":"$STAMP"}"""

    private fun roomType(
        id: String = ID_1,
        active: Boolean = true,
    ) = """{"active":$active,"code":"STD","createdAt":"$STAMP","displayOrder":3,"featureIds":["$FEATURE_ID"],
        "id":"$id","maxAdults":3,"maxChildren":1,"name":"Standard","standardAdults":2,"standardChildren":0,
        "updatedAt":"$STAMP"}"""

    private fun area(
        id: String = ID_1,
        kind: String = "POOL",
        active: Boolean = true,
    ) = """{"active":$active,"createdAt":"$STAMP","id":"$id","kind":"$kind","name":"Piscina","updatedAt":"$STAMP"}"""

    private fun feature(
        id: String = ID_1,
        active: Boolean = true,
    ) = """{"active":$active,"code":"VISTA","createdAt":"$STAMP","id":"$id","key":"VIEW","name":"Vista",
        "updatedAt":"$STAMP"}"""

    private fun page(
        items: List<String>,
        next: String?,
    ) = """{"items":[${items.joinToString(",")}]${next?.let { ""","nextCursor":"$it"""" }.orEmpty()}}"""

    private fun MockRequestHandleScope.versioned(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        etag: String? = ETAG,
    ): HttpResponseData = if (etag == null) json(body, status) else json(body, status, HttpHeaders.ETag to etag)

    private fun lastBody(): JsonObject = Json.parseToJsonElement(bodies.last()).jsonObject

    private fun roomInput(
        features: List<String> = listOf(FEATURE_ID),
        floor: String? = "1",
        notes: String? = null,
    ) = RoomInput("101", TYPE_ID, features, floor, notes)

    private fun typeInput(features: List<String> = emptyList()) =
        RoomTypeInput("STD", "Standard", null, null, 3, features, 2, 0, 3, 1)

    @Test
    fun listsReadEveryPageWithActiveAndInactive() =
        runTest {
            core { request ->
                val cursor = request.url.parameters["cursor"]
                val path = request.url.encodedPath
                val item =
                    when {
                        path.endsWith("/room-types") -> roomType()
                        path.endsWith("/room-features") -> feature()
                        path.endsWith("/areas") -> area()
                        else -> room()
                    }
                json(page(listOf(item), if (cursor == null) "c2" else null))
            }.use { core ->
                assertEquals(2, core.roomRegistry.rooms().size)
                assertEquals(2, core.roomRegistry.roomTypes().size)
                assertEquals(2, core.roomRegistry.areas().size)
                assertEquals(2, core.roomRegistry.features().size)
            }
            assertEquals(8, requests.size)
            requests.forEach {
                assertEquals("200", it.url.parameters["limit"])
                assertNull(it.url.parameters["active"], "sem filtro: ativos e inativos")
            }
            assertEquals(
                listOf(null, "c2", null, "c2", null, "c2", null, "c2"),
                requests.map { it.url.parameters["cursor"] },
            )
        }

    @Test
    fun readOneCarriesTheEtag() =
        runTest {
            core { request ->
                val path = request.url.encodedPath
                versioned(
                    when {
                        path.contains("/room-types/") -> roomType()
                        path.contains("/room-features/") -> feature()
                        path.contains("/areas/") -> area()
                        else -> room()
                    },
                )
            }.use { core ->
                assertEquals(ETAG, core.roomRegistry.room(ID_1).etag)
                assertEquals(ETAG, core.roomRegistry.roomType(ID_1).etag)
                assertEquals(ETAG, core.roomRegistry.area(ID_1).etag)
                val read = core.roomRegistry.feature(ID_1)
                assertEquals(ETAG, read.etag)
                assertEquals("VISTA", read.value.code)
            }
            core { versioned(room(), etag = null) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.roomRegistry.room(ID_1) }
                assertFailsWith<ApiError.IncompatibleResponse> { core.roomRegistry.roomType(ID_1) }
                assertFailsWith<ApiError.IncompatibleResponse> { core.roomRegistry.area(ID_1) }
                assertFailsWith<ApiError.IncompatibleResponse> { core.roomRegistry.feature(ID_1) }
            }
        }

    @Test
    fun updateSendsEveryFieldWithTheReadValues() =
        runTest {
            core { versioned(room(), etag = "\"8\"") }.use { core ->
                val saved = core.roomRegistry.updateRoom(ID_1, roomInput(), ETAG)
                assertEquals("\"8\"", saved.etag)
            }
            val request = requests.single()
            assertEquals(HttpMethod.Put, request.method)
            assertEquals(ETAG, request.headers[HttpHeaders.IfMatch])
            val room = lastBody()
            assertEquals(setOf("number", "roomTypeId", "featureIds", "floor", "notes"), room.keys)
            assertEquals(listOf(FEATURE_ID), room.getValue("featureIds").jsonArray.map { it.jsonPrimitive.content })
            assertEquals(JsonNull, room.getValue("notes"), "opcional vazio vai null explícito")

            requests.clear()
            bodies.clear()
            core { versioned(roomType(), etag = "\"9\"") }.use { core ->
                core.roomRegistry.updateRoomType(ID_1, typeInput(listOf(FEATURE_ID)), ETAG)
            }
            assertEquals(ETAG, requests.single().headers[HttpHeaders.IfMatch])
            val type = lastBody()
            assertEquals(
                setOf(
                    "code",
                    "name",
                    "description",
                    "bedSetup",
                    "displayOrder",
                    "featureIds",
                    "standardAdults",
                    "standardChildren",
                    "maxAdults",
                    "maxChildren",
                ),
                type.keys,
            )
            assertEquals("3", type.getValue("displayOrder").jsonPrimitive.content)
            assertEquals(JsonNull, type.getValue("description"))
            assertEquals(JsonNull, type.getValue("bedSetup"))

            core { problem(HttpStatusCode.PreconditionFailed, "PRECONDITION_FAILED") }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> { core.roomRegistry.updateRoom(ID_1, roomInput(), ETAG) }
                assertFailsWith<ApiError.PreconditionFailed> {
                    core.roomRegistry.updateRoomType(ID_1, typeInput(), ETAG)
                }
            }
        }

    @Test
    fun updateOfAreaAndFeatureSendsIfMatchAndNullDescription() =
        runTest {
            core { request ->
                versioned(if (request.url.encodedPath.contains("/areas/")) area() else feature())
            }.use { core ->
                core.roomRegistry.updateArea(ID_1, AreaInput("Piscina", "POOL", null), ETAG)
                assertEquals(ETAG, requests.last().headers[HttpHeaders.IfMatch])
                assertEquals(JsonNull, lastBody().getValue("description"))
                core.roomRegistry.updateFeature(ID_1, RoomFeatureInput("VISTA", "Vista"), ETAG)
                assertEquals(ETAG, requests.last().headers[HttpHeaders.IfMatch])
                assertEquals(setOf("code", "name"), lastBody().keys)
            }
        }

    @Test
    fun createSendsDefaultedFieldsExplicitly() =
        runTest {
            core { request ->
                val created = if (request.url.encodedPath.endsWith("/room-types")) roomType() else room()
                versioned(created, HttpStatusCode.Created)
            }.use { core ->
                val room = core.roomRegistry.createRoom(roomInput(features = emptyList(), floor = null))
                assertEquals(ETAG, room.etag)
                assertEquals(JsonArray(emptyList()), lastBody().getValue("featureIds"))
                assertEquals(JsonNull, lastBody().getValue("floor"))
                core.roomRegistry.createRoomType(typeInput().copy(displayOrder = 0))
                assertEquals(JsonArray(emptyList()), lastBody().getValue("featureIds"))
                assertEquals("0", lastBody().getValue("displayOrder").jsonPrimitive.content)
            }
            assertTrue(requests.all { it.method == HttpMethod.Post && HttpHeaders.IfMatch !in it.headers.names() })
        }

    @Test
    fun createOfAreaAndFeatureReturnsTheVersion() =
        runTest {
            core { request ->
                versioned(if (request.url.encodedPath.endsWith("/areas")) area() else feature(), HttpStatusCode.Created)
            }.use { core ->
                assertEquals(ETAG, core.roomRegistry.createArea(AreaInput("Piscina", "POOL", null)).etag)
                assertEquals(ETAG, core.roomRegistry.createFeature(RoomFeatureInput("VISTA", "Vista")).etag)
            }
        }

    @Test
    fun deactivateAndReactivateReturnTheNewState() =
        runTest {
            core { request ->
                val path = request.url.encodedPath
                val active = path.endsWith("/reactivate")
                json(
                    when {
                        path.contains("/room-types/") -> roomType(active = active)
                        path.contains("/room-features/") -> feature(active = active)
                        path.contains("/areas/") -> area(active = active)
                        else -> room(active = active)
                    },
                )
            }.use { core ->
                val registry = core.roomRegistry
                assertEquals(false, registry.deactivateRoom(ID_1).active)
                assertEquals(true, registry.reactivateRoom(ID_1).active)
                assertEquals(false, registry.deactivateRoomType(ID_1).active)
                assertEquals(true, registry.reactivateRoomType(ID_1).active)
                assertEquals(false, registry.deactivateArea(ID_1).active)
                assertEquals(true, registry.reactivateArea(ID_1).active)
                assertEquals(false, registry.deactivateFeature(ID_1).active)
                assertEquals(true, registry.reactivateFeature(ID_1).active)
                val before = requests.size
                listOf<suspend (String) -> Unit>(
                    { registry.deactivateRoom(it) },
                    { registry.reactivateRoom(it) },
                    { registry.deactivateRoomType(it) },
                    { registry.reactivateRoomType(it) },
                    { registry.deactivateArea(it) },
                    { registry.reactivateArea(it) },
                    { registry.deactivateFeature(it) },
                    { registry.reactivateFeature(it) },
                    { registry.room(it) },
                    { registry.roomType(it) },
                    { registry.area(it) },
                    { registry.feature(it) },
                    { registry.updateRoom(it, roomInput(), ETAG) },
                ).forEach { call -> assertFailsWith<IllegalArgumentException> { call("não-é-uuid") } }
                assertEquals(before, requests.size, "id inválido não vai à rede")
            }
        }

    @Test
    fun invalidFeatureOrTypeIdsFailBeforeTheNetwork() =
        runTest {
            core { versioned(room()) }.use { core ->
                assertFailsWith<IllegalArgumentException> {
                    core.roomRegistry.createRoom(roomInput(features = listOf("x")))
                }
                assertFailsWith<IllegalArgumentException> { core.roomRegistry.updateRoom(ID_1, roomInput(), " ") }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun unknownAreaKindIsNotDecodedBySdkAndIsIncompatible() =
        runTest {
            core { json(page(listOf(area(ID_2, kind = "SAUNA")), null)) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.roomRegistry.areas() }
            }
        }
}
