package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A simulação do expurgo dos dados sensíveis contra o `MockEngine`. */
class GuestPurgeFacadeTest {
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

    private fun MockRequestHandleScope.reply(
        body: String,
        status: HttpStatusCode,
        contentType: String = "application/json",
    ): HttpResponseData = respond(body, status, headersOf(HttpHeaders.ContentType, contentType))

    private fun body(
        asOf: String = "2026-12-02T10:15:30Z",
        mode: String = "SIMULATE",
        extra: String = "",
    ) = """{"asOf":"$asOf","configuredMode":"$mode","retentionDays":1825,"fnrhHoldCapDays":30,
        "notDue":10,"wouldPurge":4,"wouldPurgePastCap":1,"heldInHouse":2,"heldFnrhBlocking":3,"heldFnrhCapped":5$extra}"""

    @Test
    fun readsTheTenFieldsFromTheContractBody() =
        runTest {
            val result = core { reply(body(), HttpStatusCode.OK) }.use { it.guestPurge.simulation() }
            val request = requests.single()
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/guests/sensitive-data-purge/simulation", request.url.encodedPath)
            assertEquals(
                PurgeSimulation("2026-12-02T10:15:30Z", PurgeModes.SIMULATE, 1825, 30, 10, 4, 1, 2, 3, 5),
                result,
            )
        }

    @Test
    fun unknownModeAndExtraFieldAreReadWithoutFailing() =
        runTest {
            val result =
                core { reply(body(mode = "ARCHIVE", extra = ""","novo":{"x":1}"""), HttpStatusCode.OK) }
                    .use { it.guestPurge.simulation() }
            assertEquals("ARCHIVE", result.configuredMode)
            assertEquals(4, result.wouldPurge)
        }

    @Test
    fun asOfWithFractionAndOffsetIsPreserved() =
        runTest {
            val asOf = "2026-12-02T10:15:30.123456-03:00"
            val result = core { reply(body(asOf = asOf), HttpStatusCode.OK) }.use { it.guestPurge.simulation() }
            assertEquals(asOf, result.asOf)
        }

    @Test
    fun forbiddenRisesAsApiErrorWithTheServerCode() =
        runTest {
            val problem = """{"status":403,"code":"FORBIDDEN","title":"Proibido"}"""
            val error =
                core { reply(problem, HttpStatusCode.Forbidden, "application/problem+json") }.use {
                    assertFailsWith<ApiError.Problem> { it.guestPurge.simulation() }
                }
            assertEquals(403, error.status)
            assertEquals("FORBIDDEN", error.code)
        }

    @Test
    fun serverErrorRisesAsTheCoreServerError() =
        runTest {
            val error =
                core { reply("""{"status":500}""", HttpStatusCode.InternalServerError, "application/problem+json") }
                    .use { assertFailsWith<ApiError> { it.guestPurge.simulation() } }
            val status = (error as? ApiError.Problem)?.status ?: (error as? ApiError.Unexpected)?.status
            assertEquals(500, status)
        }
}
