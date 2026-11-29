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
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ORDER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val ROOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val AREA = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val EMPLOYEE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val FILE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val SESSION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"
private const val NOT_UUID = "id-que-nao-e-uuid"
private const val ETAG = "\"wo-3\""
private const val SECRET = "texto-livre-secreto"
private const val TEN_MB = 10 * 1024 * 1024
private val CONTENT = "conteudo-ficticio".encodeToByteArray()

/** A fachada das ordens de serviço contra o `MockEngine`, pelo `ZenyCore` real; só dados fictícios. */
@Suppress("TooManyFunctions") // um teste por critério de aceite
class WorkOrdersFacadeTest {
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

    private fun order(
        status: String = "OPEN",
        location: String = """"roomId":"$ROOM",""",
        assignee: String = """"assigneeEmployeeId":"$EMPLOYEE",""",
        thirdParty: String = """"thirdPartyName":"Eletro Ltda",""",
        due: String = """"dueAt":"2026-12-05T15:00:00Z",""",
    ) = """{$location$assignee$thirdParty$due"attachments":[],"category":"PLUMBING","description":"Torneira",
        "id":"$ORDER","laborCost":"10.00","notes":[],"number":"OS-1","openedAt":"2026-11-26T10:00:00Z",
        "openedBy":"$USER","origin":"RECEPTION","partsCost":"0.00","priority":"HIGH","status":"$status",
        "thirdPartyCost":"0.00","updatedAt":"2026-11-26T10:00:00Z"}"""

    private fun file() =
        """{"contentType":"image/jpeg","createdAt":"2026-11-20T09:59:00Z","id":"$FILE",
        "purpose":"maintenance.work-order-photo","sensitive":false,"sizeBytes":1234}"""

    private fun version(json: String = order()): WorkOrderVersion = WorkOrderVersion(Json.decodeFromString(json), ETAG)

    @Suppress("LongParameterList") // os campos da edição que cada teste varia, todos com o valor lido por padrão
    private fun edit(
        location: FieldChange<WorkOrderLocation> = FieldChange.Unchanged,
        assignee: FieldChange<String> = FieldChange.Unchanged,
        thirdParty: FieldChange<String> = FieldChange.Unchanged,
        due: FieldChange<Instant> = FieldChange.Unchanged,
        description: String = " Torneira ",
        labor: Money = Money.parse("10.00"),
    ) = WorkOrderEdit(
        location,
        WorkOrderCategory.PLUMBING,
        WorkOrderPriority.HIGH,
        description,
        assignee,
        thirdParty,
        due,
        labor,
        Money.parse("0.00"),
        Money.parse("0.00"),
    )

    private fun openInput(
        description: String = " Torneira pingando ",
        location: WorkOrderLocation = WorkOrderLocation.Room(ROOM),
        due: Instant? = null,
    ) = WorkOrderOpenInput(
        location,
        WorkOrderCategory.PLUMBING,
        WorkOrderPriority.HIGH,
        description,
        due,
        WorkOrderOrigin.RECEPTION,
    )

    private fun upload(
        purpose: WorkOrderFilePurpose,
        extension: String,
        bytes: ByteArray = CONTENT,
    ) = WorkOrderUpload(purpose, extension, bytes)

    private fun bodyOf(index: Int = requests.size - 1): JsonObject = Json.parseToJsonElement(bodies[index]).jsonObject

    @Test
    fun pageSendsOnlyTheFiltersSet() =
        runTest {
            core { json("""{"items":[${order()}],"nextCursor":"c2"}""") }.use { core ->
                val filter = WorkOrderFilter(WorkOrderStatus.ON_HOLD, ROOM, null, WorkOrderPriority.URGENT, EMPLOYEE)
                val page = core.workOrders.page(filter, "c1", 20)
                assertEquals("c2", page.nextCursor)
                assertEquals(1, page.items.size)
                val query = requests.single().url.parameters
                assertEquals("ON_HOLD", query["status"])
                assertEquals(ROOM, query["roomId"])
                assertNull(query["areaId"])
                assertEquals("URGENT", query["priority"])
                assertEquals(EMPLOYEE, query["assigneeEmployeeId"])
                assertEquals("c1", query["cursor"])
                assertEquals("20", query["limit"])
            }
        }

    @Test
    fun readWithoutEtagIsIncompatible() =
        runTest {
            core { json(order()) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.workOrders.workOrder(ORDER) }
            }
            core { json(order(), HttpStatusCode.OK, "ETag" to "  ") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.workOrders.start(version()) }
            }
        }

    @Test
    fun readReturnsTheEtag() =
        runTest {
            core { json(order(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                val read = core.workOrders.workOrder(ORDER)
                assertEquals(ETAG, read.etag)
                assertEquals(ORDER, read.order.id.toString())
            }
        }

    @Test
    fun openSendsExplicitPriorityAndOriginAndNoCosts() =
        runTest {
            core { json(order(), HttpStatusCode.Created, "ETag" to ETAG) }.use { core ->
                val opened = core.workOrders.open(openInput(due = Instant.parse("2026-12-05T15:00:00Z")))
                assertEquals(ETAG, opened.etag)
                val request = requests.single()
                assertEquals(HttpMethod.Post, request.method)
                assertNull(request.headers["Idempotency-Key"])
                assertNull(request.headers["If-Match"])
                val body = bodyOf()
                assertEquals(
                    setOf("roomId", "category", "priority", "description", "dueAt", "origin"),
                    body.keys,
                )
                assertEquals("Torneira pingando", body.getValue("description").jsonPrimitive.content)
                assertEquals("HIGH", body.getValue("priority").jsonPrimitive.content)
                assertEquals("RECEPTION", body.getValue("origin").jsonPrimitive.content)
                assertEquals("2026-12-05T15:00:00Z", body.getValue("dueAt").jsonPrimitive.content)
            }
        }

    @Test
    fun openInAnAreaSendsAreaIdOnly() =
        runTest {
            core { json(order(), HttpStatusCode.Created, "ETag" to ETAG) }.use { core ->
                core.workOrders.open(openInput(location = WorkOrderLocation.Area(AREA)))
                val body = bodyOf()
                assertEquals(AREA, body.getValue("areaId").jsonPrimitive.content)
                assertFalse("roomId" in body.keys)
                assertFalse("dueAt" in body.keys, "sem prazo, o campo fica ausente")
            }
        }

    @Test
    fun updateResendsReadAssigneeThirdPartyAndDueWhenUnchanged() =
        runTest {
            core { json(order(), HttpStatusCode.OK, "ETag" to "\"wo-4\"") }.use { core ->
                val saved = core.workOrders.update(version(), edit())
                assertEquals("\"wo-4\"", saved.etag)
                val request = requests.single()
                assertEquals(HttpMethod.Put, request.method)
                assertTrue(request.url.encodedPath.endsWith("/work-orders/$ORDER"))
                assertEquals(ETAG, request.headers["If-Match"])
                assertNull(request.headers["Idempotency-Key"])
                val body = bodyOf()
                assertEquals(EMPLOYEE, body.getValue("assigneeEmployeeId").jsonPrimitive.content)
                assertEquals("Eletro Ltda", body.getValue("thirdPartyName").jsonPrimitive.content)
                assertEquals("2026-12-05T15:00:00Z", body.getValue("dueAt").jsonPrimitive.content)
                assertEquals(ROOM, body.getValue("roomId").jsonPrimitive.content)
                assertFalse("areaId" in body.keys)
                assertEquals("Torneira", body.getValue("description").jsonPrimitive.content)
                assertEquals("10.00", body.getValue("laborCost").jsonPrimitive.content)
                assertEquals("0.00", body.getValue("partsCost").jsonPrimitive.content)
                assertEquals("0.00", body.getValue("thirdPartyCost").jsonPrimitive.content)
            }
        }

    @Test
    fun updateResendsReadNullsAsNullNotAbsent() =
        runTest {
            val bare = order(assignee = "", thirdParty = "", due = "")
            core { json(bare, HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                core.workOrders.update(version(bare), edit())
                val body = bodyOf()
                for (key in listOf("assigneeEmployeeId", "thirdPartyName", "dueAt")) {
                    assertEquals(JsonNull, body[key], "$key lido como nulo vai como null")
                }
            }
        }

    @Test
    fun updateSendsNullWhenCleared() =
        runTest {
            core { json(order(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                core.workOrders.update(
                    version(),
                    edit(
                        assignee = FieldChange.Set(null),
                        thirdParty = FieldChange.Set(null),
                        due = FieldChange.Set(null),
                    ),
                )
                val body = bodyOf()
                assertEquals(JsonNull, body["assigneeEmployeeId"])
                assertEquals(JsonNull, body["thirdPartyName"])
                assertEquals(JsonNull, body["dueAt"])
            }
        }

    @Test
    fun updateSendsTheChangedValuesAndTheNewLocation() =
        runTest {
            core { json(order(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                core.workOrders.update(
                    version(),
                    edit(
                        location = FieldChange.Set(WorkOrderLocation.Area(AREA)),
                        assignee = FieldChange.Set(EMPLOYEE),
                        thirdParty = FieldChange.Set(" Hidro SA "),
                        due = FieldChange.Set(Instant.parse("2026-12-09T12:30:00Z")),
                        labor = Money.parse("1234.5"),
                    ),
                )
                val body = bodyOf()
                assertEquals(AREA, body.getValue("areaId").jsonPrimitive.content)
                assertFalse("roomId" in body.keys)
                assertEquals("Hidro SA", body.getValue("thirdPartyName").jsonPrimitive.content)
                assertEquals("2026-12-09T12:30:00Z", body.getValue("dueAt").jsonPrimitive.content)
                assertEquals("1234.50", body.getValue("laborCost").jsonPrimitive.content)
            }
        }

    @Test
    fun updateResendsTheReadAreaWhenLocationIsUnchanged() =
        runTest {
            val inArea = order(location = """"areaId":"$AREA",""")
            core { json(inArea, HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                core.workOrders.update(version(inArea), edit())
                val body = bodyOf()
                assertEquals(AREA, body.getValue("areaId").jsonPrimitive.content)
                assertFalse("roomId" in body.keys)
            }
        }

    @Test
    fun actionsSendIfMatchAndMapToTheirRoutes() =
        runTest {
            core { json(order("IN_PROGRESS"), HttpStatusCode.OK, "ETag" to "\"wo-9\"") }.use { core ->
                val facade = core.workOrders
                assertEquals("\"wo-9\"", facade.start(version()).etag)
                facade.hold(version(), " Falta peça ")
                facade.resume(version())
                facade.complete(version(), WorkOrderCompletion(" Trocada ", Money.parse("12.5"), null, null))
            }
            val tails = requests.map { it.url.encodedPath.substringAfterLast('/') }
            assertEquals(listOf("start", "hold", "resume", "complete"), tails)
            assertTrue(requests.all { it.method == HttpMethod.Post })
            assertTrue(requests.all { it.headers["If-Match"] == ETAG })
            assertTrue(requests.all { it.headers["Idempotency-Key"] == null })
            assertEquals("Falta peça", bodyOf(1).getValue("reason").jsonPrimitive.content)
            val complete = bodyOf(3)
            assertEquals("Trocada", complete.getValue("notes").jsonPrimitive.content)
            assertEquals("12.50", complete.getValue("laborCost").jsonPrimitive.content)
            assertEquals(setOf("notes", "laborCost"), complete.keys, "nulo fica ausente")
        }

    @Test
    fun cancelRepeatsWithApprovalTokenAndSameIfMatch() =
        runTest {
            val approval =
                """{"code":"APPROVAL_REQUIRED","detail":"d","action":"maintenance.work-order.cancel",
                "permission":"rooms.outoforder.manage","resourceRef":"maintenance.work-order:$ORDER"}"""
            core { request ->
                if (request.headers["X-Approval-Token"] == null) {
                    json(approval, HttpStatusCode.Forbidden)
                } else {
                    json(order("CANCELLED"), HttpStatusCode.OK, "ETag" to "\"wo-5\"")
                }
            }.use { core ->
                val action = core.workOrders.cancel(version(), " Duplicada ")
                assertFailsWith<ApiError.ApprovalRequired> { action.run(null) }
                val done = action.run("tok-gerente")
                assertEquals("\"wo-5\"", done.etag)
                assertEquals("\"wo-5\"", done.value.etag)
                assertEquals("CANCELLED", done.value.order.status)
            }
            assertEquals(2, requests.size)
            assertTrue(requests.all { it.url.encodedPath.endsWith("/work-orders/$ORDER/cancel") })
            assertTrue(requests.all { it.headers["If-Match"] == ETAG })
            assertNull(requests[0].headers["X-Approval-Token"])
            assertEquals("tok-gerente", requests[1].headers["X-Approval-Token"])
            assertTrue(requests.all { it.headers["Idempotency-Key"] == null })
            assertEquals("Duplicada", bodyOf(1).getValue("reason").jsonPrimitive.content)
        }

    @Test
    fun blockRoomRepeatsWithApprovalToken() =
        runTest {
            val approval =
                """{"code":"APPROVAL_REQUIRED","detail":"d","action":"rooms.out-of-order.open",
                "permission":"rooms.outoforder.manage","resourceRef":"rooms.room:$ROOM"}"""
            core { request ->
                if (request.headers["X-Approval-Token"] == null) {
                    json(approval, HttpStatusCode.Forbidden)
                } else {
                    json(order(), HttpStatusCode.OK, "ETag" to "\"wo-6\"")
                }
            }.use { core ->
                val start = BusinessDate.parse("2026-12-01")
                val end = BusinessDate.parse("2026-12-03")
                val action = core.workOrders.blockRoom(version(), BlockKind.OUT_OF_ORDER, start, end)
                assertFailsWith<ApiError.ApprovalRequired> { action.run(null) }
                assertEquals("\"wo-6\"", action.run("tok").value.etag)
            }
            assertTrue(requests.all { it.url.encodedPath.endsWith("/work-orders/$ORDER/room-block") })
            assertTrue(requests.all { it.headers["If-Match"] == ETAG })
            assertEquals("tok", requests[1].headers["X-Approval-Token"])
            val body = bodyOf(1)
            assertEquals("OUT_OF_ORDER", body.getValue("kind").jsonPrimitive.content)
            assertEquals("2026-12-01", body.getValue("startsOn").jsonPrimitive.content)
            assertEquals("2026-12-03", body.getValue("endsOn").jsonPrimitive.content)
        }

    @Test
    fun staleActionIsPreconditionFailed() =
        runTest {
            core { problem(HttpStatusCode.PreconditionFailed, "PRECONDITION_FAILED") }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> { core.workOrders.start(version()) }
                assertFailsWith<ApiError.PreconditionFailed> { core.workOrders.update(version(), edit()) }
                assertFailsWith<ApiError.PreconditionFailed> { core.workOrders.cancel(version(), "x").run(null) }
            }
        }

    @Test
    fun notesAndAttachmentsKeepTheEtag() =
        runTest {
            core { request ->
                if (request.url.encodedPath == "/api/v1/files") {
                    json(file(), HttpStatusCode.Created)
                } else {
                    json(order(), HttpStatusCode.Created, "ETag" to "\"wo-outro\"")
                }
            }.use { core ->
                val facade = core.workOrders
                assertEquals(ETAG, facade.addNote(version(), " Peça pedida ").etag)
                assertEquals(ETAG, facade.link(version(), FILE).etag)
                assertEquals(ETAG, facade.detach(version(), FILE).etag)
                val upload = WorkOrderUpload(WorkOrderFilePurpose.PHOTO, "PNG", CONTENT)
                assertEquals(ETAG, facade.upload(version(), upload, AttachmentIntent()).etag)
            }
            assertTrue(requests.all { it.headers["If-Match"] == null })
            assertEquals("Peça pedida", bodyOf(0).getValue("text").jsonPrimitive.content)
            assertTrue(requests[0].url.encodedPath.endsWith("/work-orders/$ORDER/notes"))
            assertTrue(requests[2].url.encodedPath.endsWith("/attachments/$FILE/detach"))
        }

    @Test
    fun uploadSendsNeutralNameAndLinks() =
        runTest {
            core { request ->
                if (request.url.encodedPath == "/api/v1/files") json(file(), HttpStatusCode.Created) else json(order())
            }.use { core ->
                val intent = AttachmentIntent()
                val upload = WorkOrderUpload(WorkOrderFilePurpose.PHOTO, "JPG", CONTENT)
                core.workOrders.upload(version(), upload, intent)
                core.workOrders.upload(version(), upload, intent)
                core.workOrders.upload(
                    version(),
                    WorkOrderUpload(WorkOrderFilePurpose.DOCUMENT, "pdf", CONTENT),
                    AttachmentIntent(),
                )
            }
            assertEquals(listOf("/api/v1/files", "/work-orders/$ORDER/attachments"), requests.take(2).map { path(it) })
            assertTrue("filename=\"anexo.jpg\"" in bodies[0])
            assertTrue("maintenance.work-order-photo" in bodies[0])
            assertTrue("maintenance.work-order-document" in bodies[4])
            assertTrue("filename=\"anexo.pdf\"" in bodies[4])
            val ids = listOf(0, 2, 4).map { clientFileId(bodies[it]) }
            assertEquals(ids[0], ids[1], "a mesma intenção manda o mesmo clientFileId")
            assertTrue(ids[0] != ids[2], "intenção nova, id novo")
            assertEquals(FILE, bodyOf(1).getValue("fileId").jsonPrimitive.content)
            assertTrue(requests.all { it.headers["Idempotency-Key"] == null })
        }

    private fun path(request: HttpRequestData): String =
        request.url.encodedPath.let { if (it.startsWith("/api/v1/files")) it else it.removePrefix("/api/v1") }

    private fun clientFileId(multipart: String): String =
        Regex("""clientFileId"?\s*\r?\n(?:[^\r\n]*\r?\n)*?\r?\n([0-9a-f-]{36})""")
            .find(multipart)
            ?.groupValues
            ?.get(1)
            ?: error("clientFileId ausente")

    @Test
    fun linkAlreadyAttachedSurfacesProblem() =
        runTest {
            core { problem(HttpStatusCode.Conflict, "FILE_ALREADY_ATTACHED") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.workOrders.link(version(), FILE) }
                assertEquals("FILE_ALREADY_ATTACHED", error.code)
            }
        }

    @Test
    fun downloadGoesThroughTheSignedUrlWithTheToken() =
        runTest {
            val url = "http://servidor.teste/api/v1/files/$FILE/content?token=abc"
            core { request ->
                if (request.url.encodedPath.endsWith("/download-url")) {
                    json("""{"expiresAt":"2026-11-20T10:05:00Z","url":"$url"}""")
                } else {
                    respondBytes(request)
                }
            }.use { core ->
                val content = core.workOrders.download(FILE)
                assertTrue(content.bytes.contentEquals(CONTENT))
            }
            assertEquals("abc", requests.last().url.parameters["token"])
        }

    @Test
    fun downloadFollowsTheDirectStorageUrlOfTheNonSensitivePurpose() =
        runTest {
            val direct = "http://armazenamento.teste/zeny-files/$FILE?X-Amz-Expires=300&X-Amz-Signature=assinatura"
            core { request ->
                when {
                    request.url.encodedPath == "/api/v1/auth/login" -> {
                        json(
                            """{"accessToken":"A1","accessTokenExpiresAt":"2099-11-11T13:15:00Z",
                            "passwordChangeRequired":false,"refreshToken":"R1",
                            "refreshTokenExpiresAt":"2099-12-11T13:00:00Z","sessionId":"$SESSION",
                            "tokenType":"Bearer","userId":"$USER"}""",
                        )
                    }

                    request.url.encodedPath.endsWith("/download-url") -> {
                        json("""{"expiresAt":"2026-11-20T10:05:00Z","url":"$direct"}""")
                    }

                    request.url.host == "armazenamento.teste" -> {
                        respond(CONTENT, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png"))
                    }

                    else -> {
                        error("pedido inesperado")
                    }
                }
            }.use { core ->
                core.session.login("maria", "segredo")
                val content = core.workOrders.download(FILE)
                assertTrue(content.bytes.contentEquals(CONTENT))
                assertEquals("image/png", content.contentType)
            }
            val lookup = requests.single { it.url.encodedPath.endsWith("/download-url") }
            assertNotNull(lookup.headers[HttpHeaders.Authorization], "o pedido ao servidor saiu sem a sessão")
            assertNull(requests.last().headers[HttpHeaders.Authorization], "o token de acesso foi para o armazenamento")
        }

    @Test
    fun documentAlsoFollowsTheDirectStorageUrlWithoutTheSession() =
        runTest {
            val direct = "http://armazenamento.teste/zeny-files/$FILE?X-Amz-Signature=assinatura"
            core { request ->
                when {
                    request.url.encodedPath == "/api/v1/auth/login" -> {
                        json(
                            """{"accessToken":"A1","accessTokenExpiresAt":"2099-11-11T13:15:00Z",
                            "passwordChangeRequired":false,"refreshToken":"R1",
                            "refreshTokenExpiresAt":"2099-12-11T13:00:00Z","sessionId":"$SESSION",
                            "tokenType":"Bearer","userId":"$USER"}""",
                        )
                    }

                    request.url.encodedPath.endsWith("/download-url") -> {
                        json("""{"expiresAt":"2026-11-20T10:05:00Z","url":"$direct"}""")
                    }

                    request.url.host == "armazenamento.teste" -> {
                        respond(CONTENT, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/pdf"))
                    }

                    else -> {
                        error("pedido inesperado")
                    }
                }
            }.use { core ->
                core.session.login("maria", "segredo")
                val content = core.workOrders.download(FILE)
                assertTrue(content.bytes.contentEquals(CONTENT))
                assertEquals("application/pdf", content.contentType)
            }
            val lookup = requests.single { it.url.encodedPath.endsWith("/download-url") }
            assertNotNull(lookup.headers[HttpHeaders.Authorization], "o pedido ao servidor saiu sem a sessão")
            val storage = requests.single { it.url.host == "armazenamento.teste" }
            assertNull(storage.headers[HttpHeaders.Authorization], "o token de acesso foi para o armazenamento")
        }

    private fun MockRequestHandleScope.respondBytes(request: HttpRequestData): HttpResponseData {
        check(request.url.encodedPath.endsWith("/content"))
        return respond(
            CONTENT,
            HttpStatusCode.OK,
            headersOf(HttpHeaders.ContentType, "image/jpeg"),
        )
    }

    @Test
    fun localRefusalsNeverReachTheNetwork() =
        runTest {
            core { json(order(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                val facade = core.workOrders
                val start = BusinessDate.parse("2026-12-03")
                val end = BusinessDate.parse("2026-12-01")
                val areaLocation = WorkOrderLocation.Area(NOT_UUID)
                val oversized = upload(WorkOrderFilePurpose.PHOTO, "png", ByteArray(TEN_MB + 1))
                val tooCostly = WorkOrderCompletion(null, Money.parse("99999.99"), Money.parse("100000"), null)
                val refusals: List<suspend () -> Any> =
                    listOf(
                        { facade.page(WorkOrderFilter(null, NOT_UUID, null, null, null), null) },
                        { facade.page(WorkOrderFilter(null, null, NOT_UUID, null, null), null) },
                        { facade.page(WorkOrderFilter(null, null, null, null, NOT_UUID), null) },
                        { facade.workOrder(NOT_UUID) },
                        { facade.open(openInput(description = "   ")) },
                        { facade.open(openInput(description = "x".repeat(2001))) },
                        { facade.open(openInput(location = WorkOrderLocation.Room(NOT_UUID))) },
                        { facade.update(version(), edit(description = " ")) },
                        { facade.update(version(), edit(labor = Money.parse("-0.01"))) },
                        { facade.update(version(), edit(labor = Money.parse("100000.00"))) },
                        { facade.update(version(), edit(labor = Money(BigDecimal("12.345")))) },
                        { facade.update(version(), edit(assignee = FieldChange.Set(NOT_UUID))) },
                        { facade.update(version(), edit(thirdParty = FieldChange.Set("x".repeat(201)))) },
                        { facade.update(version(), edit(location = FieldChange.Set(areaLocation))) },
                        { facade.update(version().copy(etag = " "), edit()) },
                        { facade.start(version().copy(etag = "")) },
                        { facade.hold(version(), "  ") },
                        { facade.hold(version(), "x".repeat(501)) },
                        { facade.resume(version().copy(etag = " ")) },
                        { facade.complete(version(), WorkOrderCompletion("x".repeat(2001), null, null, null)) },
                        { facade.complete(version(), tooCostly) },
                        { facade.cancel(version(), " ") },
                        { facade.cancel(version(), "x".repeat(501)) },
                        { facade.blockRoom(version(), BlockKind.OUT_OF_ORDER, start, end) },
                        { facade.blockRoom(version().copy(etag = " "), BlockKind.OUT_OF_SERVICE, end, start) },
                        { facade.addNote(version(), " ") },
                        { facade.addNote(version(), "x".repeat(1001)) },
                        { facade.link(version(), NOT_UUID) },
                        { facade.detach(version(), NOT_UUID) },
                        { facade.download(NOT_UUID) },
                        { facade.upload(version(), upload(WorkOrderFilePurpose.PHOTO, "pdf"), AttachmentIntent()) },
                        { facade.upload(version(), upload(WorkOrderFilePurpose.DOCUMENT, "jpg"), AttachmentIntent()) },
                        { facade.upload(version(), upload(WorkOrderFilePurpose.PHOTO, "../png"), AttachmentIntent()) },
                        { facade.upload(version(), oversized, AttachmentIntent()) },
                    )
                for ((index, refusal) in refusals.withIndex()) {
                    val error =
                        assertFailsWith<IllegalArgumentException>("recusa $index") {
                            refusal()
                        }
                    assertFalse(error.message.orEmpty().contains(NOT_UUID), "recusa $index vaza o valor")
                }
                assertTrue(requests.isEmpty(), "nenhuma recusa local pode ir à rede")
            }
        }

    @Test
    fun toStringsHideFreeText() {
        val open = openInput(description = SECRET)
        val edit = edit(description = SECRET, thirdParty = FieldChange.Set(SECRET))
        val completion = WorkOrderCompletion(SECRET, null, null, null)
        val upload = WorkOrderUpload(WorkOrderFilePurpose.PHOTO, "png", CONTENT)
        val texts = listOf(open, edit, completion, upload, version(), AttachmentIntent())
        for (value in texts) {
            val text = value.toString()
            assertFalse(SECRET in text, "$text vaza texto livre")
            assertFalse("Torneira" in text, "$text vaza a descrição")
            assertFalse("Eletro" in text, "$text vaza o terceiro")
            assertFalse("conteudo-ficticio" in text, "$text vaza bytes")
        }
        assertTrue(ETAG in version().toString())
    }
}
