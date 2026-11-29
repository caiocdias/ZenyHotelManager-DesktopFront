package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.json
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val ENTRY = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"

/** A fachada da trilha de auditoria contra o `MockEngine`. */
class AuditFacadeTest {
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

    private val page =
        """{"items":[{"action":"guests.documents.reveal","after":{"number":"***"},"id":"$ENTRY",
        "occurredAt":"2026-11-10T12:00:00Z","outcome":"SUCCEEDED","userId":"$USER"}],"nextCursor":"abc"}"""

    @Test
    fun filtersGoInTheQuery() =
        runTest {
            val from = Instant.parse("2026-11-01T03:00:00Z")
            val to = Instant.parse("2026-11-02T03:00:00Z")
            core { json(page, HttpStatusCode.OK) }.use { core ->
                core.audit.entries(AuditFilter(USER, "iam.user", "42", from, to), "cur", 20)
            }
            val query = requests.single().url.parameters
            assertEquals(USER, query["userId"])
            assertEquals("iam.user", query["entityType"])
            assertEquals("42", query["entityId"])
            assertEquals("2026-11-01T03:00:00Z", query["from"])
            assertEquals("2026-11-02T03:00:00Z", query["to"])
            assertEquals("cur", query["cursor"])
            assertEquals("20", query["limit"])
        }

    @Test
    fun entityIdWithoutTypeIsRefusedBeforeNetwork() =
        runTest {
            core { json(page, HttpStatusCode.OK) }.use { core ->
                assertFailsWith<LocalValidationException> {
                    core.audit.entries(AuditFilter(null, null, "42", null, null), null)
                }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun nextCursorComesBack() =
        runTest {
            core { json(page, HttpStatusCode.OK) }.use { core ->
                val result = core.audit.entries(AuditFilter(null, null, null, null, null), null)
                assertEquals("abc", result.nextCursor)
                assertEquals(1, result.items.size)
            }
            val query = requests.single().url.parameters
            assertNull(query["userId"])
            assertNull(query["cursor"])
        }
}
