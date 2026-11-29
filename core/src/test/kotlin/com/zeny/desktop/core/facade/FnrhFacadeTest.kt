package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.json
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val SUBMISSION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c11"
private const val RESERVATION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c12"

/** A fachada da FNRH (fila de envio e status) contra o `MockEngine`. */
class FnrhFacadeTest {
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

    private fun submission(status: String) =
        """{"attempts":1,"createdAt":"2026-11-10T12:00:00Z","errors":[],"id":"$SUBMISSION",
        "nextAttemptAt":"2026-11-10T12:05:00Z","operation":"CHECK_IN","reservationCode":"R-1",
        "reservationId":"$RESERVATION","status":"$status"}"""

    private val page = """{"items":[${submission("FAILED")}],"nextCursor":"abc"}"""

    @Test
    fun submissionsFilterByStatus() =
        runTest {
            core { json(page, HttpStatusCode.OK) }.use { core ->
                val result = core.fnrh.submissions(FnrhSubmissionStatus.FAILED, "cur", 20)
                assertEquals("abc", result.nextCursor)
                assertEquals(1, result.items.size)
                core.fnrh.submissions(null, null)
            }
            val first = requests[0].url.parameters
            assertEquals("FAILED", first["status"])
            assertEquals("cur", first["cursor"])
            assertEquals("20", first["limit"])
            val second = requests[1].url.parameters
            assertNull(second["status"])
            assertNull(second["cursor"])
            assertEquals("50", second["limit"])
        }

    @Test
    fun retryAndDismissPostToTheSubmission() =
        runTest {
            core { json(submission("PENDING"), HttpStatusCode.OK) }.use { core ->
                assertEquals("PENDING", core.fnrh.retry(SUBMISSION).status)
                core.fnrh.dismiss(SUBMISSION)
            }
            assertEquals(HttpMethod.Post, requests[0].method)
            assertEquals("/api/v1/fnrh/submissions/$SUBMISSION/retry", requests[0].url.encodedPath)
            assertEquals(HttpMethod.Post, requests[1].method)
            assertEquals("/api/v1/fnrh/submissions/$SUBMISSION/dismiss", requests[1].url.encodedPath)
        }

    @Test
    fun statusReadsTheIntegrationState() =
        runTest {
            val body =
                """{"configured":true,"enabled":false,"environment":"HOMOLOGATION","lastFailureOutcome":"UNAVAILABLE"}"""
            core { json(body, HttpStatusCode.OK) }.use { core ->
                val status = core.fnrh.status()
                assertEquals("HOMOLOGATION", status.environment)
                assertEquals(false, status.enabled)
            }
            assertEquals("/api/v1/fnrh/status", requests.single().url.encodedPath)
        }
}
