package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.data.GuestCareCatalog
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val MARK = "DETALHE-MARCADO-DO-SERVIDOR"
private const val ECHO_CPF = "52998224725"
private const val GUEST_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9101"
private const val FILE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val FORBIDDEN = """{"code":"FORBIDDEN","title":"T","status":403}"""
private const val UPLOADED = """{"contentType":"image/png","createdAt":"2026-11-19T10:00:00Z","id":"$FILE_ID",
    "purpose":"guests.id-document-photo","sensitive":true,"sizeBytes":1}"""

/** Uma resposta do servidor falso: status, corpo e tipo. */
private data class CareReply(
    val status: HttpStatusCode,
    val body: String,
    val type: String,
)

/**
 * Ataque ao adaptador do cuidado com o cadastro: o eco do servidor em todo caminho de falha (412, 2xx ilegível,
 * campo), a recusa do vínculo depois do envio (arquivo órfão) e a entrada que o adaptador manda.
 */
class SdkGuestCareGatewayAtaqueTest {
    private val spec = GuestCareCatalog.build()
    private val requests = CopyOnWriteArrayList<HttpRequestData>()
    private val bodies = CopyOnWriteArrayList<String>()

    private fun gateway(handler: (HttpRequestData) -> CareReply) =
        SdkGuestCareGateway(
            SeedCore(
                SERVER_A,
                MockEngine { request ->
                    requests += request
                    bodies += request.body.toByteArray().decodeToString()
                    val reply = handler(request)
                    respond(reply.body, reply.status, headersOf(HttpHeaders.ContentType, reply.type))
                },
            ),
        )

    private val replies =
        listOf(
            CareReply(
                HttpStatusCode.PreconditionFailed,
                """{"code":"PRECONDITION_FAILED","title":"T","status":412,"detail":"$MARK $ECHO_CPF"}""",
                "application/problem+json",
            ),
            CareReply(HttpStatusCode.OK, """{"items":[{"id":"$MARK $ECHO_CPF""", "application/json"),
            CareReply(HttpStatusCode.OK, """{"items":"$MARK $ECHO_CPF"}""", "application/json"),
            CareReply(HttpStatusCode.Created, """{"id":"$MARK $ECHO_CPF"}""", "application/json"),
            CareReply(
                HttpStatusCode.UnprocessableEntity,
                """{"code":"X","title":"T","status":422,"detail":"$MARK",
                  |"errors":[{"field":"$MARK","code":"c","message":"$MARK $ECHO_CPF"}]}
                """.trimMargin(),
                "application/problem+json",
            ),
            CareReply(
                HttpStatusCode.InternalServerError,
                """{"code":"X","title":"T","status":500,"detail":"$MARK $ECHO_CPF"}""",
                "application/problem+json",
            ),
            CareReply(HttpStatusCode.BadGateway, "<html>$MARK $ECHO_CPF</html>", "text/html"),
        )

    private fun readable(error: Throwable): List<String> =
        generateSequence(error) { it.cause }.flatMap { sequenceOf(it.message.orEmpty(), it.toString()) }.toList() +
            when (error) {
                is ApiError.Problem -> {
                    listOf(error.detail.orEmpty(), error.code.orEmpty()) +
                        error.fieldErrors.flatMap { listOf(it.field, it.code, it.message) }
                }

                is ApiError.PreconditionFailed -> {
                    listOf(error.detail.orEmpty())
                }

                is ApiError.ApprovalRequired -> {
                    listOf(error.detail.orEmpty())
                }

                else -> {
                    emptyList()
                }
            }

    @Test
    fun noWriteOrReadLeaksTheServerEchoInAnyFailureShape() =
        runTest {
            for (reply in replies) {
                val gateway = gateway { reply }
                val calls: Map<String, suspend () -> Any?> =
                    mapOf(
                        "guestId" to { gateway.guestId(spec.restricted.cpf) },
                        "createGuest" to { gateway.createGuest(spec.restricted) },
                        "isRestricted" to { gateway.isRestricted(GUEST_ID) },
                        "restrict" to { gateway.restrict(GUEST_ID, spec.restrictionReason) },
                        "attachmentCount" to { gateway.attachmentCount(GUEST_ID) },
                        "attach" to { gateway.attach(GUEST_ID, spec.attachmentPurpose, "png", byteArrayOf(1)) },
                    )
                for ((name, call) in calls) {
                    val error = runCatching { call() }.exceptionOrNull()
                    val texts = error?.let { readable(it) }.orEmpty()
                    assertTrue(
                        texts.none { MARK in it || ECHO_CPF in it },
                        "$name com ${reply.status}: vazou o eco em $texts",
                    )
                }
            }
        }

    private fun linkRefusing() =
        gateway { request ->
            if (request.url.encodedPath == "/api/v1/files") {
                CareReply(HttpStatusCode.Created, UPLOADED, "application/json")
            } else {
                CareReply(
                    HttpStatusCode.Forbidden,
                    """{"code":"FORBIDDEN","title":"T","status":403,"detail":"$MARK $ECHO_CPF"}""",
                    "application/problem+json",
                )
            }
        }

    @Test
    fun linkRefusedAfterUploadKeepsStatusAndCodeAndDropsTheDetail() =
        runTest {
            val error =
                assertFailsWith<ApiError.Problem> {
                    linkRefusing().attach(GUEST_ID, spec.attachmentPurpose, "png", byteArrayOf(1))
                }
            assertEquals(403, error.status)
            assertEquals("FORBIDDEN", error.code)
            assertNull(error.detail)
            assertEquals(2, requests.size, "o envio passou e o vínculo foi tentado")
        }

    @Test
    fun orphanFileAfterRefusedLinkIsNotReusedAndTheNextTryUploadsWithAFreshClientFileId() =
        runTest {
            val gateway = linkRefusing()
            repeat(2) {
                assertFailsWith<ApiError.Problem> {
                    gateway.attach(GUEST_ID, spec.attachmentPurpose, "png", byteArrayOf(1))
                }
            }
            val uploads = requests.indices.filter { requests[it].url.encodedPath == "/api/v1/files" }
            assertEquals(2, uploads.size)
            val pattern = Regex("clientFileId[\\s\\S]*?([0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12})")
            val ids = uploads.map { pattern.find(bodies[it])?.groupValues?.get(1) }
            assertTrue(ids.all { it != null }, bodies.toString())
            assertTrue(ids[0] != ids[1], "o mesmo clientFileId reaproveitaria o arquivo órfão: $ids")
        }

    @Test
    fun refusedUploadNeverTriesTheLink() =
        runTest {
            val gateway = gateway { CareReply(HttpStatusCode.Forbidden, FORBIDDEN, "application/problem+json") }
            assertFailsWith<ApiError.Problem> {
                gateway.attach(GUEST_ID, spec.attachmentPurpose, "png", byteArrayOf(1))
            }
            assertEquals(listOf("/api/v1/files"), requests.map { it.url.encodedPath })
        }

    @Test
    fun guestIdWithNoMatchIsNullAndSearchesTheCpfAsCpf() =
        runTest {
            val gateway = gateway { CareReply(HttpStatusCode.OK, """{"items":[]}""", "application/json") }
            assertNull(gateway.guestId(spec.toAnonymize.cpf))
            assertTrue(spec.toAnonymize.cpf in bodies.single())
            assertTrue("\"CPF\"" in bodies.single(), bodies.single())
        }

    @Test
    fun createGuestSendsNoFieldBeyondTheFictitiousProfileAndTheCpf() =
        runTest {
            val gateway =
                gateway {
                    CareReply(
                        HttpStatusCode.Created,
                        """{"createdAt":"2026-11-19T10:00:00Z","documents":[],"fullName":"x","hasSensitiveData":false,
                          |"id":"$GUEST_ID","preferences":{},"status":"ACTIVE","updatedAt":"2026-11-19T10:00:00Z",
                          |"vip":false}
                        """.trimMargin(),
                        "application/json",
                    )
                }
            gateway.createGuest(spec.toAnonymize)
            val sent = bodies.single()
            listOf("email", "phone", "passport", "address", "password", "pin").forEach {
                assertTrue(it !in sent.lowercase(), "$it em $sent")
            }
            assertTrue("\"vip\":false" in sent.replace(" ", ""), sent)
        }
}
