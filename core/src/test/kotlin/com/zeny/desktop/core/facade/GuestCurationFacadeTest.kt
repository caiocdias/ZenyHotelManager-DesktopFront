package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.CoreJson
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import com.zeny.desktop.sdk.model.DuplicateCandidateResponse
import com.zeny.desktop.sdk.model.GuestResponse
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.zeny.desktop.sdk.model.DuplicateCandidateResponse.ReasonsItem as Reason

private const val SURVIVOR_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val MERGED_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a02"
private const val READ_ETAG = "\"v4\""
private const val ETAG = "\"v5\""
private const val SECRET_NAME = "Fulana Fictícia"
private const val CANDIDATES_PATH = "/api/v1/guests/duplicate-candidates"

/** Candidatos a duplicado, mesclagem e restrição contra o `MockEngine`; só dados fictícios. */
class GuestCurationFacadeTest {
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

    private fun guest(
        id: String = SURVIVOR_ID,
        extra: String = "",
    ) = """{"createdAt":"2026-11-12T10:00:00Z","documents":[],"fullName":"$SECRET_NAME","hasSensitiveData":false,
        "id":"$id","preferences":{},"status":"ACTIVE","updatedAt":"2026-11-12T10:00:00Z","vip":false$extra}"""

    private fun summary(restricted: Boolean = true) = """{"id":"$SURVIVOR_ID","restricted":$restricted}"""

    private fun survivor(): GuestVersion =
        GuestVersion(CoreJson.decodeFromString(GuestResponse.serializer(), guest()), READ_ETAG)

    private fun body(request: HttpRequestData): JsonObject =
        Json.parseToJsonElement((request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()).jsonObject

    /** As três escritas que respondem `oneOf` (perfil completo ou resumo). */
    private val writes =
        listOf(
            write("merge") { it.guestCuration.merge(survivor(), MERGED_ID, emptySet()) },
            write("restrict") { it.guestCuration.restrict(SURVIVOR_ID, "motivo") },
            write("lift") { it.guestCuration.liftRestriction(SURVIVOR_ID) },
        )

    private fun write(
        name: String,
        call: suspend (ZenyCore) -> GuestWriteResult,
    ) = name to call

    @Test
    fun writesWithFullNameBecomeTheFullProfileWithTheEtag() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                for ((name, write) in writes) {
                    val result = assertIs<GuestWriteResult.Full>(write(core), name)
                    assertEquals(ETAG, result.etag, name)
                    assertEquals(ETAG, result.version.etag, name)
                    assertEquals(SECRET_NAME, result.version.guest.fullName, name)
                }
            }
        }

    @Test
    fun writesWithIdAndRestrictedBecomeTheSummaryWithTheEtag() =
        runTest {
            core { json(summary(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                for ((name, write) in writes) {
                    val result = assertIs<GuestWriteResult.Summary>(write(core), name)
                    assertEquals(ETAG, result.etag, name)
                    assertEquals(SURVIVOR_ID, result.summary.id.toString(), name)
                    assertTrue(result.summary.restricted, name)
                }
            }
        }

    @Test
    fun writesMatchingNoBranchOrBothAreIncompatible() =
        runTest {
            val bodies =
                listOf(
                    "",
                    "{}",
                    "[]",
                    "null",
                    "true",
                    """{"id":"$SURVIVOR_ID"}""",
                    guest(extra = ""","restricted":true"""),
                )
            for (sent in bodies) {
                core { json(sent, HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                    for ((name, write) in writes) {
                        val error = assertFailsWith<ApiError.IncompatibleResponse>("$name $sent") { write(core) }
                        assertFalse(SECRET_NAME in error.stackTraceToString(), "$name $sent")
                    }
                }
            }
        }

    @Test
    fun writesWithoutEtagAreIncompatible() =
        runTest {
            for (sent in listOf(guest(), summary())) {
                core { json(sent) }.use { core ->
                    for ((name, write) in writes) {
                        assertFailsWith<ApiError.IncompatibleResponse>("$name sem ETag") { write(core) }
                    }
                }
                core { json(sent, HttpStatusCode.OK, "ETag" to " ") }.use { core ->
                    for ((name, write) in writes) {
                        assertFailsWith<ApiError.IncompatibleResponse>("$name ETag em branco") { write(core) }
                    }
                }
            }
        }

    @Test
    fun mergeSendsTheSurvivorIfMatchTheMergedIdAndAnExplicitTakeFromMerged() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                core.guestCuration.merge(survivor(), MERGED_ID, setOf("EMAIL", "PHONE"))
                core.guestCuration.merge(survivor(), MERGED_ID, emptySet())
            }
            assertEquals(2, requests.size)
            for (request in requests) {
                assertEquals(HttpMethod.Post, request.method)
                assertEquals("/api/v1/guests/$SURVIVOR_ID/merge", request.url.encodedPath)
                assertEquals(READ_ETAG, request.headers[HttpHeaders.IfMatch])
                assertNull(request.headers["Idempotency-Key"], "a mesclagem não declara Idempotency-Key")
                assertNull(request.headers["X-Approval-Token"])
            }
            val (chosen, none) = requests.map { body(it) }
            assertEquals(MERGED_ID, chosen["mergedGuestId"]!!.jsonPrimitive.content)
            assertEquals(JsonArray(listOf(JsonPrimitive("EMAIL"), JsonPrimitive("PHONE"))), chosen["takeFromMerged"])
            assertEquals(JsonArray(emptyList()), none["takeFromMerged"], "sem escolha vai [] explícito (ADR 0014)")
        }

    @Test
    fun mergeRejectsInvalidInputBeforeTheNetworkWithoutEchoingIt() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                for (field in listOf("email", "SEGREDO_CAMPO", "")) {
                    val error =
                        assertFailsWith<IllegalArgumentException>(field) {
                            core.guestCuration.merge(survivor(), MERGED_ID, setOf("EMAIL", field))
                        }
                    if (field.isNotEmpty()) assertFalse(field in error.message.orEmpty())
                }
                assertFailsWith<IllegalArgumentException>("mesmo perfil") {
                    core.guestCuration.merge(survivor(), SURVIVOR_ID, emptySet())
                }
                assertFailsWith<IllegalArgumentException>("mesmo perfil em maiúsculas") {
                    core.guestCuration.merge(survivor(), SURVIVOR_ID.uppercase(), emptySet())
                }
                val error =
                    assertFailsWith<IllegalArgumentException>("id inválido") {
                        core.guestCuration.merge(survivor(), "nao-uuid-segredo", emptySet())
                    }
                assertFalse("segredo" in error.message.orEmpty())
            }
            assertTrue(requests.isEmpty(), "nada foi à rede")
        }

    @Test
    fun mergeRejectsABlankSurvivorEtagBeforeTheNetwork() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                for (blank in listOf("", "   ", "\t")) {
                    assertFailsWith<IllegalArgumentException>("ETag em branco") {
                        core.guestCuration.merge(survivor().copy(etag = blank), MERGED_ID, emptySet())
                    }
                }
            }
            assertTrue(requests.isEmpty(), "If-Match em branco nunca vai à rede")
        }

    @Test
    fun writesWithoutKeySendNeitherIdempotencyKeyNorApprovalToken() =
        runTest {
            core { json(summary(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                for ((_, write) in writes) write(core)
            }
            assertEquals(3, requests.size)
            for (request in requests) {
                assertNull(request.headers["Idempotency-Key"], request.url.encodedPath)
                assertNull(request.headers["X-Approval-Token"], request.url.encodedPath)
            }
            val (_, restrict, lift) = requests
            assertNull(restrict.headers[HttpHeaders.IfMatch], "a restrição não usa If-Match")
            assertNull(lift.headers[HttpHeaders.IfMatch], "a retirada não usa If-Match")
        }

    @Test
    fun mergeDocumentConflictAndPreconditionFailedAreTyped() =
        runTest {
            core { problem(HttpStatusCode.Conflict, "GUEST_MERGE_DOCUMENT_CONFLICT") }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> { core.guestCuration.merge(survivor(), MERGED_ID, emptySet()) }
                assertEquals(409, error.status)
                assertEquals("GUEST_MERGE_DOCUMENT_CONFLICT", error.code)
                assertEquals(
                    "Os perfis têm documentos do mesmo tipo com números diferentes. " +
                        "Retire o documento errado de um deles antes de unificar.",
                    error.userMessage,
                )
            }
            core { problem(HttpStatusCode.PreconditionFailed, "PRECONDITION_FAILED") }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> {
                    core.guestCuration.merge(survivor(), MERGED_ID, emptySet())
                }
            }
        }

    private fun candidate(
        reasons: String = """["DOCUMENT","EMAIL"]""",
        documentTypes: String = """["CPF"]""",
    ) = """{"documentTypes":$documentTypes,"first":${guest()},"reasons":$reasons,"second":${guest(MERGED_ID)}}"""

    private fun candidatesPage(next: String?) =
        """{"items":[${candidate()}]${if (next == null) "" else ""","nextCursor":$next"""}}"""

    @Test
    fun duplicateCandidatesPageByCursorAndDecodeReasonsAndDocumentTypes() =
        runTest {
            val pages = ArrayDeque(listOf("\"c2\"", null, "\"  \"", "null"))
            core { json(candidatesPage(pages.removeFirst())) }.use { core ->
                val first = core.guestCuration.duplicateCandidates(null)
                assertEquals("c2", first.nextCursor)
                val pair = first.items.single()
                assertEquals(
                    listOf(Reason.DOCUMENT, Reason.EMAIL),
                    pair.reasons,
                )
                assertEquals(listOf(DuplicateCandidateResponse.DocumentTypesItem.CPF), pair.documentTypes)
                assertEquals(SURVIVOR_ID, pair.first.id.toString())
                assertEquals(MERGED_ID, pair.second.id.toString())

                assertNull(core.guestCuration.duplicateCandidates("c2").nextCursor, "nextCursor ausente")
                assertNull(core.guestCuration.duplicateCandidates("c3", guestId = SURVIVOR_ID).nextCursor, "em branco")
                assertNull(core.guestCuration.duplicateCandidates(null).nextCursor, "null")
            }
            assertTrue(requests.all { it.method == HttpMethod.Get && it.url.encodedPath == CANDIDATES_PATH })
            assertFalse("cursor" in requests[0].url.parameters.names())
            assertFalse("guestId" in requests[0].url.parameters.names())
            assertEquals("c2", requests[1].url.parameters["cursor"])
            assertEquals("c3", requests[2].url.parameters["cursor"])
            assertEquals(SURVIVOR_ID, requests[2].url.parameters["guestId"])
        }

    @Test
    fun duplicateCandidatesWithValueOutsideTheEnumAreIncompatible() =
        runTest {
            for (sent in listOf(candidate(reasons = """["PHONE"]"""), candidate(documentTypes = """["SSN"]"""))) {
                core { json("""{"items":[$sent]}""") }.use { core ->
                    assertFailsWith<ApiError.IncompatibleResponse>(sent) {
                        core.guestCuration.duplicateCandidates(null)
                    }
                }
            }
        }

    @Test
    fun duplicateCandidatesRejectAnInvalidGuestIdBeforeTheNetwork() =
        runTest {
            core { json(candidatesPage(null)) }.use { core ->
                val error =
                    assertFailsWith<IllegalArgumentException> {
                        core.guestCuration.duplicateCandidates(null, guestId = "nao-uuid-segredo")
                    }
                assertFalse("segredo" in error.message.orEmpty())
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun restrictSendsTheTrimmedReasonAndLiftSendsNoBody() =
        runTest {
            core { json(summary(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                core.guestCuration.restrict(SURVIVOR_ID, "  Conduta inadequada  ")
                core.guestCuration.liftRestriction(SURVIVOR_ID)
            }
            val (restrict, lift) = requests
            assertEquals(HttpMethod.Post, restrict.method)
            assertEquals("/api/v1/guests/$SURVIVOR_ID/restrict", restrict.url.encodedPath)
            assertEquals(JsonObject(mapOf("reason" to JsonPrimitive("Conduta inadequada"))), body(restrict))
            assertEquals(HttpMethod.Post, lift.method)
            assertEquals("/api/v1/guests/$SURVIVOR_ID/lift-restriction", lift.url.encodedPath)
            assertIs<OutgoingContent.NoContent>(lift.body)
        }

    @Test
    fun restrictionWritesRejectInvalidInputBeforeTheNetwork() =
        runTest {
            core { json(summary(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                for (reason in listOf("", "   ", "\n\t")) {
                    assertFailsWith<IllegalArgumentException>("motivo em branco") {
                        core.guestCuration.restrict(SURVIVOR_ID, reason)
                    }
                }
                assertFailsWith<IllegalArgumentException> { core.guestCuration.restrict("nao-uuid", "motivo") }
                assertFailsWith<IllegalArgumentException> { core.guestCuration.liftRestriction("nao-uuid") }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun localRefusalIsATypedValidationFailure() =
        runTest {
            core { json(summary(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                val refusals: List<suspend () -> Unit> =
                    listOf(
                        { core.guestCuration.duplicateCandidates(null, guestId = "nao-uuid-segredo") },
                        { core.guestCuration.merge(survivor(), "nao-uuid-segredo", emptySet()) },
                        { core.guestCuration.merge(survivor(), MERGED_ID, setOf("SEGREDO_CAMPO")) },
                        { core.guestCuration.merge(survivor(), SURVIVOR_ID, emptySet()) },
                        { core.guestCuration.merge(survivor().copy(etag = " "), MERGED_ID, emptySet()) },
                        { core.guestCuration.restrict("nao-uuid-segredo", "motivo") },
                        { core.guestCuration.restrict(SURVIVOR_ID, "   ") },
                        { core.guestCuration.restrict(SURVIVOR_ID, "segredo".padEnd(501, 'x')) },
                        { core.guestCuration.liftRestriction("nao-uuid-segredo") },
                    )
                for (refusal in refusals) {
                    val error = assertFailsWith<LocalValidationException> { refusal() }
                    assertFalse("segredo" in error.message.orEmpty().lowercase())
                    assertIs<IllegalArgumentException>(error)
                }
            }
            assertTrue(requests.isEmpty(), "nada foi à rede")
        }

    @Test
    fun reasonLongerThan500IsRefusedBeforeTheNetwork() =
        runTest {
            val secret = "segredo".padEnd(501, 'x')
            core { json(summary(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                val error =
                    assertFailsWith<IllegalArgumentException> { core.guestCuration.restrict(SURVIVOR_ID, " $secret ") }
                assertFalse("segredo" in error.message.orEmpty())
                assertTrue(requests.isEmpty())
                core.guestCuration.restrict(SURVIVOR_ID, " ${"a".repeat(500)} ")
            }
            assertEquals(1, requests.size)
        }

    @Test
    fun resultsDoNotShowGuestDataInToString() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                val full = core.guestCuration.restrict(SURVIVOR_ID, "motivo")
                assertFalse(SECRET_NAME in full.toString(), full.toString())
            }
            core { json(summary(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                val summary = core.guestCuration.restrict(SURVIVOR_ID, "motivo")
                assertFalse(SURVIVOR_ID in summary.toString(), summary.toString())
                assertFalse("restricted=true" in summary.toString(), summary.toString())
            }
        }

    @Test
    fun takeFromMergedValuesAreTheContractFields() =
        runTest {
            val fields =
                setOf(
                    "FULL_NAME",
                    "SOCIAL_NAME",
                    "NATIONALITY",
                    "BIRTH_DATE",
                    "GENDER",
                    "EMAIL",
                    "PHONE",
                    "RESIDENCE",
                    "PREFERENCES",
                    "NOTES",
                    "COMPANY",
                    "SENSITIVE_DATA",
                    "DIETARY_RESTRICTIONS",
                )
            core { json(guest(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                core.guestCuration.merge(survivor(), MERGED_ID, fields)
            }
            val sent = body(requests.single())["takeFromMerged"]!!.jsonArray.map { it.jsonPrimitive.content }
            assertEquals(fields, sent.toSet())
        }
}
