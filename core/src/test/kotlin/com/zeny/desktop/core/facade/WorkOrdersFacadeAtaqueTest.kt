package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.Money
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val ORDER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val ROOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val FILE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"
private const val SESSION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b02"
private const val ETAG = "\"wo-3\""
private const val ACCESS = "A1"
private const val SERVER_HOST = "servidor.teste"
private val CONTENT = "conteudo-ficticio".encodeToByteArray()

/**
 * Ataque do testador de etapa (M6 E12) à fachada das ordens de serviço: o token de acesso só vai à origem do servidor
 * configurado no download (`downloadSignedOrDirect`), os custos vão como texto de 2 casas e nunca somados, e os enums
 * extensíveis do servidor não quebram a leitura. Sessão autenticada de verdade (login no `MockEngine`), para que o
 * `Authorization` exista e a ausência dele fora da origem signifique algo. Só dados fictícios.
 */
class WorkOrdersFacadeAtaqueTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()
    private val bodies = CopyOnWriteArrayList<String>()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private suspend fun core(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): ZenyCore {
        val core =
            ZenyCore(
                checkNotNull(ServerUrl.parse("http://$SERVER_HOST")),
                MemorySettings(),
                MockEngine { request ->
                    requests += request
                    bodies += request.body.toByteArray().decodeToString()
                    when (request.url.encodedPath) {
                        "/api/v1/auth/login" -> tokens()
                        "/api/v1/auth/me" -> me()
                        else -> handler(request)
                    }
                },
            )
        core.session.login("maria", "segredo")
        requests.clear()
        bodies.clear()
        return core
    }

    private fun MockRequestHandleScope.tokens() =
        json(
            """{"accessToken":"$ACCESS","accessTokenExpiresAt":"2099-11-11T13:15:00Z",
            "passwordChangeRequired":false,"refreshToken":"R1","refreshTokenExpiresAt":"2099-12-11T13:00:00Z",
            "sessionId":"$SESSION","tokenType":"Bearer","userId":"$USER"}""",
        )

    private fun MockRequestHandleScope.me() =
        json(
            """{"login":"maria","name":"Maria","permissions":[],"roles":[],"sessionId":"$SESSION","userId":"$USER"}""",
        )

    private fun order(
        status: String = "OPEN",
        category: String = "PLUMBING",
        priority: String = "HIGH",
        origin: String = "RECEPTION",
        purpose: String = "maintenance.work-order-photo",
    ) = """{"roomId":"$ROOM","attachments":[{"id":"$FILE","purpose":"$purpose"}],"category":"$category",
        "description":"Torneira","id":"$ORDER","laborCost":"10.00","notes":[],"number":"OS-1",
        "openedAt":"2026-11-26T10:00:00Z","openedBy":"$USER","origin":"$origin","partsCost":"0.00",
        "priority":"$priority","status":"$status","thirdPartyCost":"0.00","updatedAt":"2026-11-26T10:00:00Z"}"""

    private fun version(): WorkOrderVersion = WorkOrderVersion(Json.decodeFromString(order()), ETAG)

    private fun MockRequestHandleScope.downloadUrl(url: String) =
        json("""{"expiresAt":"2026-11-20T10:05:00Z","url":"$url"}""")

    private fun MockRequestHandleScope.bytes() =
        respond(CONTENT, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/jpeg"))

    /** Nenhum pedido fora da origem configurada leva o `Authorization` da sessão. */
    private fun assertAccessTokenStaysHome() {
        for (request in requests) {
            if (request.url.host != SERVER_HOST || request.url.port != 80) {
                assertTrue(
                    request.headers.getAll(HttpHeaders.Authorization).isNullOrEmpty(),
                    "o token de acesso foi para ${request.url.host}:${request.url.port}",
                )
            }
        }
    }

    @Test
    fun theSessionBearerReallyGoesToTheConfiguredServer() =
        runTest {
            // Sanidade do ataque: sem isto, a ausência do Authorization fora da origem não provaria nada.
            core { request ->
                if (request.url.encodedPath.endsWith("/download-url")) {
                    downloadUrl("http://$SERVER_HOST/api/v1/files/$FILE/content?token=abc")
                } else {
                    bytes()
                }
            }.use { core -> core.workOrders.download(FILE) }
            assertEquals(listOf("Bearer $ACCESS"), requests.first().headers.getAll(HttpHeaders.Authorization))
        }

    @Test
    fun signedLookingUrlOnAForeignHostNeverReceivesTheAccessToken() =
        runTest {
            val foreign = "https://outro.teste/api/v1/files/$FILE/content?token=abc"
            core { request ->
                if (request.url.encodedPath.endsWith("/download-url")) downloadUrl(foreign) else bytes()
            }.use { core -> core.workOrders.download(FILE) }
            assertAccessTokenStaysHome()
        }

    @Test
    fun signedLookingUrlOnTheServerHostWithAnotherPortNeverReceivesTheAccessToken() =
        runTest {
            val otherPort = "http://$SERVER_HOST:9000/api/v1/files/$FILE/content?token=abc"
            core { request ->
                if (request.url.encodedPath.endsWith("/download-url")) downloadUrl(otherPort) else bytes()
            }.use { core -> core.workOrders.download(FILE) }
            assertAccessTokenStaysHome()
        }

    @Test
    fun directStorageUrlOnTheServerHostIsFetchedWithoutTheAccessToken() =
        runTest {
            val direct = "http://$SERVER_HOST/zeny-files/$FILE?X-Amz-Signature=assinatura"
            core { request ->
                if (request.url.encodedPath.endsWith("/download-url")) downloadUrl(direct) else bytes()
            }.use { core ->
                val content = core.workOrders.download(FILE)
                assertTrue(content.bytes.contentEquals(CONTENT))
            }
            val fetched = requests.last()
            assertEquals("/zeny-files/$FILE", fetched.url.encodedPath)
            assertTrue(fetched.headers.getAll(HttpHeaders.Authorization).isNullOrEmpty(), "Authorization no direto")
        }

    @Test
    fun directStorageRedirectIsNotFollowed() =
        runTest {
            val direct = "http://armazenamento.teste/zeny-files/$FILE?X-Amz-Signature=assinatura"
            core { request ->
                when {
                    request.url.encodedPath.endsWith("/download-url") -> {
                        downloadUrl(direct)
                    }

                    request.url.host == "armazenamento.teste" -> {
                        respond(
                            "",
                            HttpStatusCode.Found,
                            headersOf(HttpHeaders.Location, "http://$SERVER_HOST/api/v1/auth/me"),
                        )
                    }

                    else -> {
                        bytes()
                    }
                }
            }.use { core ->
                assertFailsWith<ApiError> { core.workOrders.download(FILE) }
            }
            assertEquals(2, requests.size, "o redirecionamento foi seguido: ${requests.map { it.url }}")
            assertAccessTokenStaysHome()
        }

    @Test
    fun directUrlWithUserInfoOrForeignSchemeIsRefusedWithoutFetching() =
        runTest {
            val refused =
                listOf(
                    "http://usuario:senha@armazenamento.teste/zeny-files/$FILE",
                    "file:///etc/passwd",
                    "ftp://armazenamento.teste/zeny-files/$FILE",
                    "/zeny-files/$FILE",
                )
            for (url in refused) {
                requests.clear()
                core { request ->
                    if (request.url.encodedPath.endsWith("/download-url")) downloadUrl(url) else bytes()
                }.use { core ->
                    val error = assertFailsWith<ApiError.IncompatibleResponse>(url) { core.workOrders.download(FILE) }
                    assertFalse(error.toString().contains("senha"), "a URL vazou no erro: $url")
                }
                assertEquals(1, requests.size, "pediu a URL recusada $url")
            }
        }

    @Test
    fun completionSendsEachCostAsTwoDecimalTextAndNeverATotal() =
        runTest {
            core { json(order("DONE"), HttpStatusCode.OK, "ETag" to "\"wo-4\"") }.use { core ->
                val completion =
                    WorkOrderCompletion(
                        null,
                        Money(BigDecimal("12.5")),
                        Money(BigDecimal("0")),
                        Money(BigDecimal("99999.99")),
                    )
                core.workOrders.complete(version(), completion)
            }
            val body = Json.parseToJsonElement(bodies.last()).jsonObject
            assertEquals("12.50", body.getValue("laborCost").jsonPrimitive.content)
            assertTrue(body.getValue("laborCost").jsonPrimitive.isString, "custo precisa ir como texto")
            assertEquals("0.00", body.getValue("partsCost").jsonPrimitive.content)
            assertEquals("99999.99", body.getValue("thirdPartyCost").jsonPrimitive.content)
            assertFalse(body.keys.any { it.contains("total", ignoreCase = true) }, "o cliente somou: ${body.keys}")
            assertFalse(body.containsKey("notes"), "notas nulas devem ficar ausentes")
            assertEquals(ETAG, requests.last().headers["If-Match"])
        }

    @Test
    fun costsOutOfTheContractRangeAreRefusedBeforeTheNetwork() =
        runTest {
            core { json(order("DONE"), HttpStatusCode.OK, "ETag" to "\"wo-4\"") }.use { core ->
                val invalid = listOf("-0.01", "0.001", "100000.00", "99999.991")
                for (amount in invalid) {
                    val completion = WorkOrderCompletion(null, Money(BigDecimal(amount)), null, null)
                    val error =
                        assertFailsWith<IllegalArgumentException>(amount) {
                            core.workOrders.complete(version(), completion)
                        }
                    assertFalse(error.message.orEmpty().contains(amount), "a recusa vaza o valor $amount")
                }
            }
            assertTrue(requests.isEmpty(), "uma recusa foi à rede: ${requests.map { it.url }}")
        }

    @Test
    fun unknownExtensibleValuesFromTheServerStillDecode() =
        runTest {
            val odd =
                order(
                    status = "WAITING_PARTS",
                    category = "HVAC",
                    priority = "CRITICAL",
                    origin = "GUEST_APP",
                    purpose = "maintenance.work-order-video",
                )
            core { request ->
                if (request.url.encodedPath.endsWith("/work-orders")) {
                    json("""{"items":[$odd],"nextCursor":""}""")
                } else {
                    json(odd, HttpStatusCode.OK, "ETag" to ETAG)
                }
            }.use { core ->
                val page = core.workOrders.page(WorkOrderFilter(null, null, null, null, null), null, 20)
                val item = page.items.single()
                assertEquals("WAITING_PARTS", item.status)
                assertEquals("HVAC", item.category)
                assertEquals("CRITICAL", item.priority)
                assertEquals("GUEST_APP", item.origin)
                assertEquals("maintenance.work-order-video", item.attachments.single().purpose)
                val read = core.workOrders.workOrder(ORDER)
                assertEquals("WAITING_PARTS", read.order.status)
            }
        }

    @Test
    fun transitionConflictSurfacesTheCatalogCode() =
        runTest {
            core { problem(HttpStatusCode.Conflict, "WORK_ORDER_TRANSITION_NOT_ALLOWED") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.workOrders.resume(version()) }
                assertEquals("WORK_ORDER_TRANSITION_NOT_ALLOWED", error.code)
            }
            assertEquals(ETAG, requests.single().headers["If-Match"])
        }

    @Test
    fun staleBlockAndCompletionArePreconditionFailed() =
        runTest {
            core { problem(HttpStatusCode.PreconditionFailed, "PRECONDITION_FAILED") }.use { core ->
                val day = BusinessDate.parse("2026-12-01")
                assertFailsWith<ApiError.PreconditionFailed> {
                    core.workOrders.blockRoom(version(), BlockKind.OUT_OF_ORDER, day, day).run(null)
                }
                assertFailsWith<ApiError.PreconditionFailed> {
                    core.workOrders.complete(version(), WorkOrderCompletion(null, null, null, null))
                }
                assertFailsWith<ApiError.PreconditionFailed> { core.workOrders.hold(version(), "Peça") }
            }
        }
}
