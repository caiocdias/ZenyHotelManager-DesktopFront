package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Bordas da simulação do expurgo no `core`: `403` sem corpo de problema e contagens zeradas. */
class GuestPurgeFacadeEdgeTest {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private fun core(
        body: String,
        status: HttpStatusCode,
        contentType: String,
    ): ZenyCore =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine { respond(body, status, headersOf(HttpHeaders.ContentType, contentType)) },
        )

    @Test
    fun forbiddenWithoutProblemBodyRisesAsUnexpectedWithTheStatus() =
        runTest {
            val error =
                core("<html>proibido</html>", HttpStatusCode.Forbidden, "text/html").use {
                    assertFailsWith<ApiError.Unexpected> { it.guestPurge.simulation() }
                }
            assertEquals(403, error.status)
        }

    @Test
    fun zeroCountsAndUnknownModeWithFractionAndOffsetAreRead() =
        runTest {
            val body =
                """{"asOf":"2026-12-02T10:15:30.123456-03:00","configuredMode":"ARCHIVE","retentionDays":0,
                "fnrhHoldCapDays":0,"notDue":0,"wouldPurge":0,"wouldPurgePastCap":0,"heldInHouse":0,
                "heldFnrhBlocking":0,"heldFnrhCapped":0,"extra":[1,2]}"""
            val result = core(body, HttpStatusCode.OK, "application/json").use { it.guestPurge.simulation() }
            assertEquals(
                PurgeSimulation("2026-12-02T10:15:30.123456-03:00", "ARCHIVE", 0, 0, 0, 0, 0, 0, 0, 0),
                result,
            )
        }
}
