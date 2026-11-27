package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import com.zeny.desktop.core.types.BusinessDate
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val EXECUTION_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
private const val TEMPLATE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val VERSION_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d02"
private const val PHOTO_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val CLIENT_FILE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f99"
private const val TEN_MB = 10 * 1024 * 1024
private const val TWENTY_MB = 20 * 1024 * 1024
private const val SECRET_NOTE = "Hóspede Maria Sigilosa deixou mancha"
private const val SECRET_TEXT = "texto livre sigiloso"

/** A execução de checklists contra o `MockEngine`; só dados fictícios. */
class ChecklistsFacadeTest {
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

    private fun summary(status: String = "IN_PROGRESS") =
        """{"candidateIds":[],"context":"OTHER","createdAt":"2026-11-27T10:00:00Z","id":"$EXECUTION_ID",
        "offline":false,"status":"$status","templateId":"$TEMPLATE_ID","updatedAt":"2026-11-27T10:00:00Z",
        "version":3,"versionNumber":1}"""

    private fun execution(status: String = "IN_PROGRESS") =
        """{"answers":[{"answeredAt":"2026-11-27T10:01:00Z","choices":[],"itemKey":"bed","itemType":"TEXT",
        "photoMissing":false,"text":"$SECRET_TEXT","note":"$SECRET_NOTE"}],
        "checklistVersion":{"applicability":[],"context":"OTHER","id":"$VERSION_ID","name":"Vistoria da UH",
        "number":1,"publishedAt":"2026-11-26T10:00:00Z","sections":[],"templateId":"$TEMPLATE_ID"},
        "execution":${summary(status)}}"""

    private fun template(cursor: String?) =
        """{"items":[{"active":true,"context":"OTHER","createdAt":"2026-11-26T10:00:00Z",
        "hasUnpublishedChanges":false,"id":"$TEMPLATE_ID","name":"Vistoria da UH","publishedVersion":1,
        "updatedAt":"2026-11-26T10:00:00Z","version":2}]${cursor?.let { ""","nextCursor":"$it"""" }.orEmpty()}}"""

    private fun MockRequestHandleScope.versioned(
        body: String,
        etag: String? = "\"4\"",
        status: HttpStatusCode = HttpStatusCode.OK,
    ): HttpResponseData = if (etag == null) json(body, status) else json(body, status, HttpHeaders.ETag to etag)

    private fun MockRequestHandleScope.problemWith(
        status: HttpStatusCode,
        body: String,
    ): HttpResponseData = respond(body, status, headersOf(HttpHeaders.ContentType, "application/problem+json"))

    private fun body(index: Int): JsonObject = Json.parseToJsonElement(bodies[index]).jsonObject

    private suspend fun ZenyCore.version(): ChecklistExecutionVersion = checklists.execution(EXECUTION_ID)

    @Test
    fun templatesPageReadsOnlyActive() =
        runTest {
            core { request ->
                json(template(if (request.url.parameters["cursor"] == null) "proximo" else " "))
            }.use { core ->
                val first = core.checklists.templates(null)
                assertEquals("Vistoria da UH", first.items.single().name)
                assertEquals("proximo", first.nextCursor)
                val last = core.checklists.templates("proximo", 20)
                assertNull(last.nextCursor, "cursor em branco é o fim")
            }
            assertEquals(2, requests.size)
            for (request in requests) {
                assertEquals(HttpMethod.Get, request.method)
                assertEquals("/api/v1/checklist-templates", request.url.encodedPath)
                assertEquals("true", request.url.parameters["active"])
                assertNull(request.url.parameters["context"])
            }
            assertEquals("50", requests[0].url.parameters["limit"])
            assertEquals("proximo", requests[1].url.parameters["cursor"])
            assertEquals("20", requests[1].url.parameters["limit"])
        }

    @Test
    fun executionsPageSendsTheFilters() =
        runTest {
            core { json("""{"items":[${summary()}],"nextCursor":""}""") }.use { core ->
                val date = BusinessDate(LocalDate.of(2026, 11, 27))
                val page =
                    core.checklists.executions(ChecklistExecutionFilter(ExecutionStatus.IN_PROGRESS, date), null)
                assertEquals(
                    EXECUTION_ID,
                    page.items
                        .single()
                        .id
                        .toString(),
                )
                assertNull(page.nextCursor)
                core.checklists.executions(ChecklistExecutionFilter(null, null), "c2", 10)
            }
            val filtered = requests[0].url.parameters
            assertEquals("/api/v1/checklist-executions", requests[0].url.encodedPath)
            assertEquals("IN_PROGRESS", filtered["status"])
            assertEquals("2026-11-27", filtered["businessDate"])
            assertNull(filtered["context"], "nenhuma tela filtra por contexto")
            val plain = requests[1].url.parameters
            assertNull(plain["status"])
            assertNull(plain["businessDate"])
            assertNull(plain["context"])
            assertEquals("c2", plain["cursor"])
            assertEquals("10", plain["limit"])
        }

    @Test
    fun executionVersionReturnsTheEtag() =
        runTest {
            core { versioned(execution()) }.use { core ->
                val version = core.version()
                assertEquals("\"4\"", version.etag)
                assertEquals(
                    EXECUTION_ID,
                    version.detail.execution.id
                        .toString(),
                )
                assertFailsWith<IllegalArgumentException> { core.checklists.execution("nao-uuid") }
            }
            assertEquals("/api/v1/checklist-executions/$EXECUTION_ID", requests.single().url.encodedPath)
            core { versioned(execution(), etag = null) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.version() }
            }
            core { problem(HttpStatusCode.NotFound, "CHECKLIST_EXECUTION_NOT_FOUND") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.version() }
                assertEquals("CHECKLIST_EXECUTION_NOT_FOUND", error.code)
            }
        }

    @Test
    fun startSendsOnlyTheTemplate() =
        runTest {
            core { versioned(execution(), status = HttpStatusCode.Created) }.use { core ->
                val version = core.checklists.start(TEMPLATE_ID)
                assertEquals("\"4\"", version.etag)
                assertFailsWith<IllegalArgumentException> { core.checklists.start("nao-uuid") }
            }
            val request = requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/checklist-executions", request.url.encodedPath)
            assertNull(request.headers["Idempotency-Key"])
            assertEquals(setOf("templateId"), body(0).keys, "o resto vai Undefined")
            assertEquals(TEMPLATE_ID, body(0)["templateId"]!!.jsonPrimitive.content)
            for (code in listOf(
                "CHECKLIST_TEMPLATE_INACTIVE",
                "CHECKLIST_TEMPLATE_NOT_PUBLISHED",
                "CHECKLIST_NO_APPLICABLE_TEMPLATE",
            )) {
                core { problem(HttpStatusCode.UnprocessableEntity, code) }.use { core ->
                    val error = assertFailsWith<ApiError.Problem> { core.checklists.start(TEMPLATE_ID) }
                    assertEquals(code, error.code)
                    assertEquals(422, error.status)
                }
            }
        }

    @Test
    fun startScheduledAssumes() =
        runTest {
            core { versioned(execution()) }.use { core ->
                val version = core.checklists.startScheduled(EXECUTION_ID)
                assertEquals("\"4\"", version.etag)
            }
            val request = requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/checklist-executions/$EXECUTION_ID/start", request.url.encodedPath)
            assertNull(request.headers["Idempotency-Key"])
            core { problem(HttpStatusCode.Conflict, "CHECKLIST_EXECUTION_ALREADY_STARTED") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.checklists.startScheduled(EXECUTION_ID) }
                assertEquals("CHECKLIST_EXECUTION_ALREADY_STARTED", error.code)
            }
        }

    @Test
    fun replaceAnswersSendsIfMatchAndOnlyTheTypedField() =
        runTest {
            core { request ->
                if (request.method == HttpMethod.Put) versioned(execution(), "\"5\"") else versioned(execution())
            }.use { core ->
                val current = core.version()
                val answers =
                    listOf(
                        ChecklistAnswer("bed", check = ChecklistCheck.NOT_OK),
                        ChecklistAnswer("minibar", quantity = BigDecimal("4.5"), note = "faltou água"),
                        ChecklistAnswer("photo", photoFileId = PHOTO_ID),
                        ChecklistAnswer("tags", choices = listOf("a", "b")),
                    )
                val next = core.checklists.replaceAnswers(current, answers)
                assertEquals("\"5\"", next.etag)
                val blank = ChecklistExecutionVersion(current.detail, " ")
                assertFailsWith<LocalValidationException> { core.checklists.replaceAnswers(blank, answers) }
            }
            assertEquals(2, requests.size, "ETag em branco não vai à rede")
            val put = requests[1]
            assertEquals(HttpMethod.Put, put.method)
            assertEquals("/api/v1/checklist-executions/$EXECUTION_ID/answers", put.url.encodedPath)
            assertEquals("\"4\"", put.headers[HttpHeaders.IfMatch])
            val sent = body(1)["answers"]!!.jsonArray.map { it.jsonObject }
            assertEquals(setOf("itemKey", "check"), sent[0].keys)
            assertEquals("NOT_OK", sent[0]["check"]!!.jsonPrimitive.content)
            assertEquals(setOf("itemKey", "quantity", "note"), sent[1].keys)
            assertEquals(BigDecimal("4.5"), BigDecimal(sent[1]["quantity"]!!.jsonPrimitive.content))
            assertEquals(setOf("itemKey", "photoFileId"), sent[2].keys)
            assertEquals(PHOTO_ID, sent[2]["photoFileId"]!!.jsonPrimitive.content)
            assertEquals(setOf("itemKey", "choices"), sent[3].keys)

            core { request ->
                if (request.method == HttpMethod.Put) {
                    json("""{"code":"PRECONDITION_FAILED","detail":"x"}""", HttpStatusCode.PreconditionFailed)
                } else {
                    versioned(execution())
                }
            }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> {
                    core.checklists.replaceAnswers(core.version(), listOf())
                }
            }
            core { request ->
                if (request.method == HttpMethod.Put) {
                    problem(HttpStatusCode(428, "Precondition Required"), "PRECONDITION_REQUIRED")
                } else {
                    versioned(execution())
                }
            }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> { core.checklists.replaceAnswers(core.version(), listOf()) }
                assertEquals(428, error.status)
            }
        }

    @Test
    fun replaceAnswersSendsNumberTextAndChoiceAsTheirOwnFieldWithoutLosingDigits() =
        runTest {
            core { request ->
                if (request.method == HttpMethod.Put) versioned(execution(), "\"5\"") else versioned(execution())
            }.use { core ->
                val answers =
                    listOf(
                        ChecklistAnswer("temperature", number = BigDecimal("-9999999999.9999")),
                        ChecklistAnswer("tiny", number = BigDecimal("0.0001")),
                        ChecklistAnswer("comment", text = SECRET_TEXT),
                        ChecklistAnswer("color", choice = "azul"),
                        ChecklistAnswer("stock", quantity = BigDecimal("999999.999")),
                    )
                core.checklists.replaceAnswers(core.version(), answers)
            }
            val sent = body(1)["answers"]!!.jsonArray.map { it.jsonObject }
            assertEquals(setOf("itemKey", "number"), sent[0].keys)
            assertEquals("temperature", sent[0]["itemKey"]!!.jsonPrimitive.content)
            assertEquals(
                0,
                BigDecimal("-9999999999.9999").compareTo(BigDecimal(sent[0]["number"]!!.jsonPrimitive.content)),
            )
            assertEquals(0, BigDecimal("0.0001").compareTo(BigDecimal(sent[1]["number"]!!.jsonPrimitive.content)))
            assertEquals(setOf("itemKey", "text"), sent[2].keys)
            assertEquals(SECRET_TEXT, sent[2]["text"]!!.jsonPrimitive.content)
            assertEquals(setOf("itemKey", "choice"), sent[3].keys)
            assertEquals("azul", sent[3]["choice"]!!.jsonPrimitive.content)
            assertEquals(setOf("itemKey", "quantity"), sent[4].keys)
            assertEquals(0, BigDecimal("999999.999").compareTo(BigDecimal(sent[4]["quantity"]!!.jsonPrimitive.content)))
        }

    @Test
    fun photoFileIdThatIsNotAUuidFailsBeforeTheNetwork() =
        runTest {
            core { versioned(execution()) }.use { core ->
                val current = core.version()
                assertFailsWith<IllegalArgumentException> {
                    core.checklists.replaceAnswers(current, listOf(ChecklistAnswer("photo", photoFileId = "../x")))
                }
            }
            assertEquals(1, requests.size, "o PUT com a foto inválida foi à rede")
        }

    @Test
    fun answerErrorsAreTranslatedToItemKeys() =
        runTest {
            val rejection =
                """{"code":"CHECKLIST_ANSWER_INVALID","detail":"d","errors":[
                {"field":"answers[1].quantity","code":"CHECKLIST_ANSWER_INVALID","message":"m1"},
                {"field":"answers[0].itemKey","code":"CHECKLIST_ANSWER_DUPLICATED","message":"m2"},
                {"field":"answers[7].text","code":"CHECKLIST_ANSWER_INVALID","message":"m3"},
                {"field":"answers","code":"CODIGO_FUTURO","message":"Mensagem do servidor."}]}"""
            core { request ->
                if (request.method == HttpMethod.Put) {
                    problemWith(HttpStatusCode.BadRequest, rejection)
                } else {
                    versioned(execution())
                }
            }.use { core ->
                val answers =
                    listOf(
                        ChecklistAnswer("bed", check = ChecklistCheck.OK),
                        ChecklistAnswer("minibar", quantity = BigDecimal.ONE),
                    )
                val rejected =
                    assertFailsWith<ChecklistAnswersRejected> {
                        core.checklists.replaceAnswers(core.version(), answers)
                    }
                assertEquals(
                    mapOf(
                        "minibar" to "A resposta do checklist é inválida.",
                        "bed" to "Há respostas repetidas para o mesmo item.",
                    ),
                    rejected.byItemKey,
                )
                assertEquals(
                    listOf("A resposta do checklist é inválida.", "Mensagem do servidor."),
                    rejected.general,
                    "índice fora da lista enviada e campo sem índice vão para general",
                )
            }
            core { request ->
                if (request.method == HttpMethod.Put) {
                    problem(HttpStatusCode.BadRequest, "CHECKLIST_EXECUTION_INVALID")
                } else {
                    versioned(execution())
                }
            }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> { core.checklists.replaceAnswers(core.version(), listOf()) }
                assertEquals("CHECKLIST_EXECUTION_INVALID", error.code, "400 sem erros de campo sobe como está")
            }
        }

    @Test
    fun completeTranslatesMissingItems() =
        runTest {
            core { json(execution("COMPLETED")) }.use { core ->
                val done = assertIs<ChecklistCompletion.Completed>(core.checklists.complete(EXECUTION_ID))
                assertEquals("COMPLETED", done.detail.execution.status.value)
            }
            assertEquals(HttpMethod.Post, requests.single().method)
            assertEquals("/api/v1/checklist-executions/$EXECUTION_ID/complete", requests.single().url.encodedPath)
            core {
                problemWith(
                    HttpStatusCode.UnprocessableEntity,
                    """{"code":"CHECKLIST_REQUIRED_ITEMS_MISSING","detail":"d","missingItems":["bed","photo"]}""",
                )
            }.use { core ->
                val missing = assertIs<ChecklistCompletion.ItemsMissing>(core.checklists.complete(EXECUTION_ID))
                assertEquals(listOf("bed", "photo"), missing.keys)
            }
            core {
                problemWith(
                    HttpStatusCode.UnprocessableEntity,
                    """{"code":"CHECKLIST_REQUIRED_ITEMS_MISSING","detail":"d","missingItems":"bed"}""",
                )
            }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.checklists.complete(EXECUTION_ID) }
                assertEquals("CHECKLIST_REQUIRED_ITEMS_MISSING", error.code, "extensão ilegível sobe o problema")
            }
            core { problem(HttpStatusCode.Conflict, "CHECKLIST_EXECUTION_ALREADY_COMPLETED") }.use { core ->
                assertEquals(ChecklistCompletion.AlreadyCompleted, core.checklists.complete(EXECUTION_ID))
            }
            core { problem(HttpStatusCode.Forbidden, "CHECKLIST_EXECUTOR_REQUIRED") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.checklists.complete(EXECUTION_ID) }
                assertEquals("Só quem executa o checklist pode responder e concluir.", error.userMessage)
            }
        }

    @Test
    fun uploadPhotoUsesTheClientFileId() =
        runTest {
            val file =
                """{"contentType":"image/jpeg","createdAt":"2026-11-27T10:00:00Z","id":"$PHOTO_ID",
                "purpose":"checklists.photo","sensitive":false,"sizeBytes":4}"""
            core { json(file, HttpStatusCode.Created) }.use { core ->
                val bytes = byteArrayOf(1, 2, 3, 4)
                assertEquals(PHOTO_ID, core.checklists.uploadPhoto(PhotoUpload(bytes, "JPG"), CLIENT_FILE_ID))
                core.checklists.uploadPhoto(PhotoUpload(bytes, "png"), CLIENT_FILE_ID)
                core.checklists.uploadPhoto(PhotoUpload(ByteArray(TEN_MB), "jpeg"), CLIENT_FILE_ID)
                assertFailsWith<LocalValidationException> {
                    core.checklists.uploadPhoto(PhotoUpload(bytes, "pdf"), CLIENT_FILE_ID)
                }
                assertFailsWith<LocalValidationException> {
                    core.checklists.uploadPhoto(PhotoUpload(ByteArray(TEN_MB + 1), "jpg"), CLIENT_FILE_ID)
                }
            }
            assertEquals(3, requests.size, "as recusas locais não vão à rede")
            for ((i, request) in requests.withIndex()) {
                assertEquals(HttpMethod.Post, request.method)
                assertEquals("/api/v1/files", request.url.encodedPath)
                assertTrue("name=\"clientFileId\"" in bodies[i] && CLIENT_FILE_ID in bodies[i])
                assertTrue("checklists.photo" in bodies[i])
            }
            assertTrue("filename=\"foto.jpg\"" in bodies[0])
            assertTrue("filename=\"foto.png\"" in bodies[1])
        }

    @Test
    fun downloadPhotoUsesTheSharedSignedDownload() =
        runTest {
            val secret = "tok-sigiloso"
            val url = "http://servidor.teste/api/v1/files/$PHOTO_ID/content?token=$secret"
            val signed = """{"expiresAt":"2026-11-27T10:05:00Z","url":"$url"}"""

            fun MockRequestHandleScope.flow(
                request: HttpRequestData,
                content: () -> HttpResponseData,
            ): HttpResponseData = if (request.url.encodedPath.endsWith("/download-url")) json(signed) else content()

            fun MockRequestHandleScope.png(size: Int) =
                respond(ByteArray(size) { 7 }, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png"))

            core { request -> flow(request) { png(4) } }.use { core ->
                assertContentEquals(ByteArray(4) { 7 }, core.checklists.downloadPhoto(PHOTO_ID))
            }
            assertEquals("/api/v1/files/$PHOTO_ID/download-url", requests[0].url.encodedPath)
            assertEquals("/api/v1/files/$PHOTO_ID/content", requests[1].url.encodedPath)
            assertEquals(secret, requests[1].url.parameters["token"])
            core { request -> flow(request) { png(TWENTY_MB) } }.use { core ->
                assertEquals(TWENTY_MB, core.checklists.downloadPhoto(PHOTO_ID).size, "teto de 20 MB, inclusivo")
            }
            core { request -> flow(request) { png(TWENTY_MB + 1) } }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.checklists.downloadPhoto(PHOTO_ID) }
            }
            core { request ->
                flow(request) { throw HttpRequestTimeoutException(request.url.toString(), 1L) }
            }.use { core ->
                val error = assertFailsWith<ApiError.Network> { core.checklists.downloadPhoto(PHOTO_ID) }
                val texts = mutableListOf(error.toString(), error.userMessage)
                var cause: Throwable? = error
                while (cause != null) {
                    texts += listOfNotNull(cause.message, cause.toString())
                    cause = cause.cause
                }
                assertTrue(texts.none { secret in it || "/content" in it }, "$texts")
            }
            assertFailsWith<IllegalArgumentException> { core { json("{}") }.use { it.checklists.downloadPhoto("x") } }
        }

    @Test
    fun toStringHidesAnswerContent() =
        runTest {
            val answer =
                ChecklistAnswer(
                    "damage_note",
                    text = SECRET_TEXT,
                    note = SECRET_NOTE,
                    choice = "o",
                    choices = listOf("c"),
                )
            val photo = PhotoUpload("bytes-sigilosos".encodeToByteArray(), "png")
            val rejected = ChecklistAnswersRejected(mapOf("bed" to "A resposta do checklist é inválida."), listOf())
            core { versioned(execution()) }.use { core ->
                val version = core.version()
                val completed = ChecklistCompletion.Completed(version.detail)
                val texts = listOf(answer, photo, rejected, version, completed).map { it.toString() }
                for (text in texts) {
                    assertFalse(SECRET_TEXT in text, text)
                    assertFalse(SECRET_NOTE in text, text)
                    assertFalse("bytes-sigilosos" in text, text)
                    assertFalse("[B@" in text, text)
                }
                assertTrue("damage_note" in texts[0], "a chave do item identifica a resposta")
            }
        }
}
