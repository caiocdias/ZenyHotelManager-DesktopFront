package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SUBMISSION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c11"
private const val RESERVATION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c12"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c13"
private const val ETAG = "\"3\""
private const val SETTINGS =
    """{"defaultRequesterCpf":"***.***.***-25","enabled":false,"environment":"HOMOLOGATION","passwordSet":true,"username":"hotel"}"""

/** A fachada da FNRH (fila de envio e status) contra o `MockEngine`. */
class FnrhFacadeTest {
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

    private fun body(index: Int) = Json.parseToJsonElement(bodies[index]).jsonObject

    @Test
    fun settingsReadsTheEtag() =
        runTest {
            core { json(SETTINGS, HttpStatusCode.OK, HttpHeaders.ETag to ETAG) }.use { core ->
                val read = core.fnrh.settings()
                assertEquals(ETAG, read.etag)
                assertEquals(true, read.value.passwordSet)
            }
            assertEquals(HttpMethod.Get, requests.single().method)
            assertEquals("/api/v1/fnrh/settings", requests.single().url.encodedPath)
        }

    @Test
    fun updateSendsIfMatchAndExplicitEnabledAndEnvironment() =
        runTest {
            core { json(SETTINGS, HttpStatusCode.OK, HttpHeaders.ETag to "\"4\"") }.use { core ->
                val saved =
                    core.fnrh.updateSettings(
                        ETAG,
                        FnrhSettingsInput(FnrhEnvironment.PRODUCTION, "hotel", "segredo", null, false),
                    )
                assertEquals("\"4\"", saved.etag)
            }
            assertEquals(HttpMethod.Put, requests.single().method)
            assertEquals(ETAG, requests.single().headers[HttpHeaders.IfMatch])
            val sent = body(0)
            assertEquals("PRODUCTION", sent.getValue("environment").jsonPrimitive.content)
            assertEquals("false", sent.getValue("enabled").jsonPrimitive.content)
            assertEquals("hotel", sent.getValue("username").jsonPrimitive.content)
            assertEquals("segredo", sent.getValue("password").jsonPrimitive.content)
            assertEquals(JsonNull, sent.getValue("defaultRequesterCpf"), "CPF nulo vai explícito (remove)")
        }

    @Test
    fun absentPasswordIsOmitted() =
        runTest {
            core { json(SETTINGS, HttpStatusCode.OK, HttpHeaders.ETag to ETAG) }.use { core ->
                core.fnrh.updateSettings(
                    ETAG,
                    FnrhSettingsInput(FnrhEnvironment.HOMOLOGATION, "hotel", null, "52998224725", true),
                )
            }
            val sent = body(0)
            assertTrue("password" !in sent.keys, "senha ausente mantém a atual")
            assertEquals("52998224725", sent.getValue("defaultRequesterCpf").jsonPrimitive.content)
            assertEquals("true", sent.getValue("enabled").jsonPrimitive.content)
        }

    @Test
    fun clearCredentialsSendsIfMatch() =
        runTest {
            core { json(SETTINGS, HttpStatusCode.OK, HttpHeaders.ETag to "\"5\"") }.use { core ->
                assertEquals("\"5\"", core.fnrh.clearCredentials(ETAG).etag)
            }
            assertEquals(HttpMethod.Post, requests.single().method)
            assertEquals("/api/v1/fnrh/settings/clear-credentials", requests.single().url.encodedPath)
            assertEquals(ETAG, requests.single().headers[HttpHeaders.IfMatch])
        }

    @Test
    fun requestersListSetAndDeactivate() =
        runTest {
            val one = """{"cpf":"***.***.***-25","userId":"$USER"}"""
            core { request ->
                when {
                    request.url.encodedPath.endsWith("/deactivate") -> json("", HttpStatusCode.NoContent)
                    request.method == HttpMethod.Get -> json("[$one]", HttpStatusCode.OK)
                    else -> json(one, HttpStatusCode.OK)
                }
            }.use { core ->
                assertEquals(1, core.fnrh.requesters().size)
                assertEquals("***.***.***-25", core.fnrh.setRequester(USER, "52998224725").cpf)
                core.fnrh.deactivateRequester(USER)
            }
            assertEquals("/api/v1/fnrh/requesters", requests[0].url.encodedPath)
            assertEquals(HttpMethod.Put, requests[1].method)
            assertEquals("/api/v1/fnrh/requesters/$USER", requests[1].url.encodedPath)
            assertEquals("52998224725", body(1).getValue("cpf").jsonPrimitive.content)
            assertEquals(HttpMethod.Post, requests[2].method)
            assertEquals("/api/v1/fnrh/requesters/$USER/deactivate", requests[2].url.encodedPath)
        }

    @Test
    fun domainsListValuesAndRefresh() =
        runTest {
            core { request ->
                if (request.method == HttpMethod.Post) {
                    json("""{"domains":[{"count":3,"domain":"genders"}]}""", HttpStatusCode.OK)
                } else {
                    json("""[{"code":"1","label":"Aéreo"}]""", HttpStatusCode.OK)
                }
            }.use { core ->
                assertEquals(
                    "Aéreo",
                    core.fnrh
                        .domainValues("transport-modes")
                        .single()
                        .label,
                )
                assertEquals(
                    3,
                    core.fnrh
                        .refreshDomains()
                        .domains
                        .single()
                        .count,
                )
            }
            assertEquals("/api/v1/fnrh/domains/transport-modes", requests[0].url.encodedPath)
            assertEquals("/api/v1/fnrh/domains/refresh", requests[1].url.encodedPath)
        }
}
