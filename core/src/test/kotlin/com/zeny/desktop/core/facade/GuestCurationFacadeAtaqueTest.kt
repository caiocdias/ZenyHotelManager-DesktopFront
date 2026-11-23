package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.CoreJson
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import com.zeny.desktop.sdk.model.GuestResponse
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

private const val A_SURVIVOR = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"
private const val A_MERGED = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b02"
private const val A_READ_ETAG = "\"v4\""
private const val A_ETAG = "\"v5\""
private const val A_SECRET = "Fulana Ataque Sigilosa"

/** Ataque à fachada de curadoria: os ramos que não decodificam, as recusas tipadas, a rede e as bordas do cursor. */
class GuestCurationFacadeAtaqueTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-ataque"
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

    private fun guest(
        id: String = A_SURVIVOR,
        extra: String = "",
    ) = """{"createdAt":"2026-11-12T10:00:00Z","documents":[],"fullName":"$A_SECRET","hasSensitiveData":false,
        "id":"$id","preferences":{},"status":"ACTIVE","updatedAt":"2026-11-12T10:00:00Z","vip":false$extra}"""

    private fun survivor(etag: String = A_READ_ETAG): GuestVersion =
        GuestVersion(CoreJson.decodeFromString(GuestResponse.serializer(), guest()), etag)

    private val writes: List<Pair<String, suspend (ZenyCore) -> GuestWriteResult>> =
        listOf(
            "merge" to { it.guestCuration.merge(survivor(), A_MERGED, emptySet()) },
            "restrict" to { it.guestCuration.restrict(A_SURVIVOR, "motivo") },
            "lift" to { it.guestCuration.liftRestriction(A_SURVIVOR) },
        )

    @Test
    fun writesWhoseChosenBranchDoesNotDecodeAreIncompatibleWithoutGuestData() =
        runTest {
            val bodies =
                listOf(
                    """{"fullName":"$A_SECRET"}""",
                    guest().replace("\"ACTIVE\"", "\"STATUS_SIGILOSO\""),
                    guest().replace("\"vip\":false", "\"vip\":\"$A_SECRET\""),
                    """{"id":"nao-uuid-sigiloso","restricted":true}""",
                    """{"id":"$A_SURVIVOR","restricted":"$A_SECRET"}""",
                    """{"restricted":false}""",
                )
            for (sent in bodies) {
                core { json(sent, HttpStatusCode.OK, "ETag" to A_ETAG) }.use { core ->
                    for ((name, write) in writes) {
                        val error = assertFailsWith<ApiError.IncompatibleResponse>("$name $sent") { write(core) }
                        val trace = error.stackTraceToString()
                        for (secret in listOf(A_SECRET, "SIGILOSO", "sigiloso")) {
                            assertFalse(secret in trace, "$name ecoou o corpo: $sent")
                        }
                    }
                }
            }
        }

    @Test
    fun aSummaryWithANullFullNameKeyIsIncompatibleNotGuessed() =
        runTest {
            val sent = """{"id":"$A_SURVIVOR","restricted":true,"fullName":null}"""
            core { json(sent, HttpStatusCode.OK, "ETag" to A_ETAG) }.use { core ->
                for ((name, write) in writes) {
                    assertFailsWith<ApiError.IncompatibleResponse>(name) { write(core) }
                }
            }
        }

    @Test
    fun restrictionWritesSurfaceTheServerRefusalsTyped() =
        runTest {
            val refusals =
                listOf(
                    HttpStatusCode.Conflict to "GUEST_ALREADY_MERGED",
                    HttpStatusCode.Forbidden to "FORBIDDEN",
                    HttpStatusCode.BadRequest to "VALIDATION_FAILED",
                    HttpStatusCode.NotFound to "GUEST_NOT_FOUND",
                    HttpStatusCode.InternalServerError to "INTERNAL_ERROR",
                )
            for ((status, code) in refusals) {
                core { problem(status, code) }.use { core ->
                    for ((name, write) in writes.drop(1)) {
                        val error = assertFailsWith<ApiError.Problem>("$name $code") { write(core) }
                        assertEquals(status.value, error.status, "$name $code")
                        assertEquals(code, error.code, "$name $code")
                    }
                }
            }
            assertTrue(requests.none { it.headers[HttpHeaders.IfMatch] != null }, "restrição e retirada sem If-Match")
            assertTrue(requests.none { it.headers["Idempotency-Key"] != null }, "sem Idempotency-Key")
            assertTrue(requests.none { it.headers["X-Approval-Token"] != null }, "sem aprovação")
        }

    @Test
    fun mergeRefusalsAreTypedProblemsWithTheCatalogMessage() =
        runTest {
            val refusals =
                listOf(
                    Triple(HttpStatusCode.Conflict, "GUEST_ALREADY_MERGED", null),
                    Triple(
                        HttpStatusCode.Conflict,
                        "GUEST_MERGE_SAME_PROFILE",
                        "Não é possível unificar um perfil com ele mesmo.",
                    ),
                    Triple(HttpStatusCode.NotFound, "GUEST_NOT_FOUND", null),
                    Triple(HttpStatusCode.PreconditionRequired, "PRECONDITION_REQUIRED", null),
                    Triple(HttpStatusCode.Forbidden, "FORBIDDEN", null),
                )
            for ((status, code, message) in refusals) {
                core { problem(status, code) }.use { core ->
                    val error =
                        assertFailsWith<ApiError.Problem>(code) {
                            core.guestCuration.merge(survivor(), A_MERGED, setOf("EMAIL"))
                        }
                    assertEquals(status.value, error.status, code)
                    assertEquals(code, error.code, code)
                    if (message != null) assertEquals(message, error.userMessage, code)
                }
            }
        }

    @Test
    fun mergeNetworkFailureIsNetworkAndIsSentOnce() =
        runTest {
            core { throw IOException("conexão caiu") }.use { core ->
                assertFailsWith<ApiError.Network> {
                    core.guestCuration.merge(survivor(), A_MERGED, emptySet())
                }
            }
            assertEquals(1, requests.size, "sem Idempotency-Key, a mesclagem nunca é repetida sozinha")
        }

    @Test
    fun weakEtagsTravelVerbatimInBothDirections() =
        runTest {
            val weak = "W/\"v9\""
            core { json(guest(), HttpStatusCode.OK, "ETag" to weak) }.use { core ->
                val result = core.guestCuration.merge(survivor(etag = "W/\"v4\""), A_MERGED, emptySet())
                assertEquals(weak, result.etag)
                assertEquals(weak, assertIs<GuestWriteResult.Full>(result).version.etag)
            }
            assertEquals("W/\"v4\"", requests.single().headers[HttpHeaders.IfMatch])
        }

    @Test
    fun sameProfileRefusalDoesNotEchoTheId() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to A_ETAG) }.use { core ->
                for (same in listOf(A_SURVIVOR, A_SURVIVOR.uppercase())) {
                    val error =
                        assertFailsWith<IllegalArgumentException> {
                            core.guestCuration.merge(survivor(), same, emptySet())
                        }
                    assertFalse(A_SURVIVOR in error.message.orEmpty().lowercase(), error.message)
                }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun candidatesAcceptAnUppercaseGuestIdAndSendTheSameUuid() =
        runTest {
            core { json("""{"items":[]}""") }.use { core ->
                core.guestCuration.duplicateCandidates(null, guestId = A_SURVIVOR.uppercase())
            }
            val sent = requests.single().url.parameters["guestId"]
            assertEquals(A_SURVIVOR, sent?.lowercase())
        }

    @Test
    fun anEmptyCandidatesPageWithACursorKeepsTheCursor() =
        runTest {
            core { json("""{"items":[],"nextCursor":"c9"}""") }.use { core ->
                val page = core.guestCuration.duplicateCandidates("c8")
                assertTrue(page.items.isEmpty())
                assertEquals("c9", page.nextCursor, "página vazia com cursor não encerra a lista")
            }
        }

    @Test
    fun candidatesForAMissingGuestAreATypedNotFound() =
        runTest {
            core { problem(HttpStatusCode.NotFound, "GUEST_NOT_FOUND") }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> {
                        core.guestCuration.duplicateCandidates(null, guestId = A_SURVIVOR)
                    }
                assertEquals(404, error.status)
                assertEquals("GUEST_NOT_FOUND", error.code)
            }
        }

    @Test
    fun candidatesWithAMissingReasonsListOrANullSideAreIncompatible() =
        runTest {
            val bodies =
                listOf(
                    """{"items":[{"documentTypes":[],"first":${guest()},"second":${guest(A_MERGED)}}]}""",
                    """{"items":[{"documentTypes":[],"first":${guest()},"reasons":["EMAIL"],"second":null}]}""",
                    """{"items":[{"documentTypes":["cpf"],"first":${guest()},"reasons":["EMAIL"],
                        "second":${guest(A_MERGED)}}]}""",
                    """{"items":[{"documentTypes":[],"first":${guest()},"reasons":["email"],
                        "second":${guest(A_MERGED)}}]}""",
                )
            for (sent in bodies) {
                core { json(sent) }.use { core ->
                    val error =
                        assertFailsWith<ApiError.IncompatibleResponse>(sent) {
                            core.guestCuration.duplicateCandidates(null)
                        }
                    assertFalse(A_SECRET in error.stackTraceToString(), sent)
                }
            }
        }
}
