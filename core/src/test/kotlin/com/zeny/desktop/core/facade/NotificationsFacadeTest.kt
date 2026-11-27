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
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val NOTIFICATION_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val SECRET_TITLE = "UH 999 liberada"
private const val SECRET_BODY = "Reserva ZZ99XX saiu"
private const val TASK_TYPE = "notifications.task-assigned"
private const val MANDATORY_TYPE = "notifications.integration-failure"

/** As notificações e as preferências contra o `MockEngine`; só dados fictícios. */
class NotificationsFacadeTest {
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

    private fun notification(readAt: String? = null) =
        """{"body":"$SECRET_BODY","createdAt":"2026-11-27T10:00:00Z","id":"$NOTIFICATION_ID",
        "readAt":${readAt?.let { "\"$it\"" } ?: "null"},"title":"$SECRET_TITLE",
        "type":"notifications.room-released","version":2}"""

    private fun preferences() =
        """{"preferences":[
        {"description":"Tarefa atribuída a você","inApp":true,"mandatory":false,"push":true,"type":"$TASK_TYPE"},
        {"description":"Falha de integração","inApp":true,"mandatory":true,"push":false,"type":"$MANDATORY_TYPE"}]}"""

    @Test
    fun pageSendsTheFilter() =
        runTest {
            core { request ->
                val next = if (request.url.parameters["cursor"] == null) "proximo" else " "
                json("""{"items":[${notification()}],"nextCursor":"$next"}""")
            }.use { core ->
                val first = core.notifications.page(unreadOnly = false, cursor = null)
                assertEquals("proximo", first.nextCursor)
                assertEquals(NOTIFICATION_ID, first.items.single().id)
                val last = core.notifications.page(unreadOnly = true, cursor = "proximo", limit = 5)
                assertNull(last.nextCursor, "cursor em branco é o fim")
            }
            assertEquals(HttpMethod.Get, requests[0].method)
            assertEquals("/api/v1/notifications", requests[0].url.encodedPath)
            assertNull(requests[0].url.parameters["unread"], "só quando pedido")
            assertEquals("30", requests[0].url.parameters["limit"])
            assertEquals("true", requests[1].url.parameters["unread"])
            assertEquals("proximo", requests[1].url.parameters["cursor"])
            assertEquals("5", requests[1].url.parameters["limit"])
        }

    @Test
    fun unreadCountReadsTheNumber() =
        runTest {
            core { json("""{"count":7}""") }.use { core -> assertEquals(7, core.notifications.unreadCount()) }
            assertEquals("/api/v1/notifications/unread-count", requests.single().url.encodedPath)
        }

    @Test
    fun notificationReadsOneAndTypesTheNotFound() =
        runTest {
            core { json(notification()) }.use { core ->
                assertEquals(2L, core.notifications.notification(NOTIFICATION_ID).version)
                assertFailsWith<IllegalArgumentException> { core.notifications.notification("nao-e-uuid") }
            }
            assertEquals("/api/v1/notifications/$NOTIFICATION_ID", requests.single().url.encodedPath)
            core { problem(HttpStatusCode.NotFound, "NOTIFICATION_NOT_FOUND") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.notifications.notification(NOTIFICATION_ID) }
                assertEquals("NOTIFICATION_NOT_FOUND", error.code)
                assertEquals(404, error.status)
            }
        }

    @Test
    fun readIsIdempotent() =
        runTest {
            core { json(notification(readAt = "2026-11-27T11:00:00Z")) }.use { core ->
                repeat(2) {
                    val read = core.notifications.read(NOTIFICATION_ID)
                    assertEquals("2026-11-27T11:00:00Z", read.readAt)
                }
            }
            assertEquals(2, requests.size)
            for (request in requests) {
                assertEquals(HttpMethod.Post, request.method)
                assertEquals("/api/v1/notifications/$NOTIFICATION_ID/read", request.url.encodedPath)
            }
            core { problem(HttpStatusCode.NotFound, "NOTIFICATION_NOT_FOUND") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.notifications.read(NOTIFICATION_ID) }
                assertEquals("NOTIFICATION_NOT_FOUND", error.code)
                assertEquals(404, error.status)
            }
        }

    @Test
    fun readAllReturnsHowMany() =
        runTest {
            core { json("""{"read":3}""") }.use { core -> assertEquals(3, core.notifications.readAll()) }
            assertEquals(HttpMethod.Post, requests.single().method)
            assertEquals("/api/v1/notifications/read-all", requests.single().url.encodedPath)
        }

    @Test
    fun preferencesReadAll() =
        runTest {
            core { json(preferences()) }.use { core ->
                val all = core.notifications.preferences()
                assertEquals(listOf(TASK_TYPE, MANDATORY_TYPE), all.map { it.type })
                assertEquals("Tarefa atribuída a você", all[0].description)
                assertEquals(listOf(true, true, false), listOf(all[0].inApp, all[0].push, all[0].mandatory))
                assertTrue(all[1].mandatory)
            }
            assertEquals("/api/v1/notification-preferences", requests.single().url.encodedPath)
        }

    @Test
    fun updateSendsOnlyTheGivenTypes() =
        runTest {
            core { json(preferences()) }.use { core ->
                val all =
                    core.notifications.updatePreferences(
                        listOf(PreferenceChange(TASK_TYPE, inApp = true, push = false)),
                    )
                assertEquals(2, all.size)
            }
            assertEquals(HttpMethod.Put, requests.single().method)
            val sent =
                Json
                    .parseToJsonElement(
                        bodies.single(),
                    ).jsonObject["preferences"]!!
                    .jsonArray
                    .single()
                    .jsonObject
            assertEquals(TASK_TYPE, sent["type"]!!.jsonPrimitive.content)
            assertTrue(sent["inApp"]!!.jsonPrimitive.boolean, "inApp sempre explícito")
            assertFalse(sent["push"]!!.jsonPrimitive.boolean, "push sempre explícito")
        }

    @Test
    fun invalidChangesAreRefusedBeforeTheNetwork() =
        runTest {
            core { json(preferences()) }.use { core ->
                val api = core.notifications
                val one = PreferenceChange(TASK_TYPE, inApp = true, push = true)
                assertFailsWith<LocalValidationException> { api.updatePreferences(emptyList()) }
                assertFailsWith<LocalValidationException> { api.updatePreferences(listOf(one, one.copy(push = false))) }
                assertFailsWith<LocalValidationException> {
                    api.updatePreferences(listOf(one.copy(inApp = false, push = true)))
                }
            }
            assertTrue(requests.isEmpty(), "nada vai à rede")
        }

    @Test
    fun contractErrorsAreTyped() =
        runTest {
            val change = listOf(PreferenceChange(TASK_TYPE, inApp = true, push = false))
            val cases =
                listOf(
                    HttpStatusCode.BadRequest to "UNKNOWN_NOTIFICATION_TYPE",
                    HttpStatusCode.BadRequest to "NOTIFICATION_PREFERENCE_INVALID",
                    HttpStatusCode.UnprocessableEntity to "NOTIFICATION_TYPE_MANDATORY",
                )
            for ((status, code) in cases) {
                core { problem(status, code) }.use { core ->
                    val error = assertFailsWith<ApiError.Problem> { core.notifications.updatePreferences(change) }
                    assertEquals(code, error.code)
                    assertEquals(status.value, error.status)
                }
            }
        }

    @Test
    fun notificationToStringShowsNoTitleOrBody() =
        runTest {
            core { json(notification()) }.use { core ->
                val one = core.notifications.notification(NOTIFICATION_ID)
                assertEquals(SECRET_TITLE, one.title)
                assertEquals(SECRET_BODY, one.body)
                assertFalse(SECRET_TITLE in one.toString() || SECRET_BODY in one.toString())
                assertTrue(NOTIFICATION_ID in one.toString())
            }
        }

    @Test
    fun toStringShowsNoDescription() {
        val preference = NotificationPreference(TASK_TYPE, "Descrição fictícia", true, false, false)
        assertFalse("Descrição" in preference.toString())
        assertTrue(TASK_TYPE in preference.toString())
    }
}
