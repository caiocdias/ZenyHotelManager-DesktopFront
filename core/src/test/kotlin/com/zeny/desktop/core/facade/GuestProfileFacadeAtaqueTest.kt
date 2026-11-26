package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.PreferencesSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.prefs.Preferences
import kotlin.random.Random
import kotlin.streams.asSequence
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val GUEST_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"
private const val DOC_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b02"
private const val ETAG = "\"v3\""
private const val NUMBER_DIGITS = 11

/**
 * Ataque do testador à fachada de hóspedes da M5 E01, pelo `ZenyCore` real sobre o `MockEngine`: o cursor ausente ou
 * em branco, o `PUT` com todo texto opcional em branco, o `ETag` em branco e o número revelado (inclusive numa
 * resposta malformada) longe da saída, do disco e dos erros. Só dados fictícios.
 */
class GuestProfileFacadeAtaqueTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()
    private val node: Preferences = Preferences.userRoot().node("zeny-test-${UUID.randomUUID()}")
    private val settings = PreferencesSettings(node)
    private val number = (1..NUMBER_DIGITS).joinToString("") { Random.nextInt(0, 10).toString() }
    private val sentinel = "sentinela-${UUID.randomUUID()}"

    @AfterTest
    fun tearDown() {
        node.removeNode()
        Preferences.userRoot().flush()
    }

    private fun core(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): ZenyCore =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            settings,
            MockEngine { request ->
                requests += request
                handler(request)
            },
        )

    private val guest =
        """{"birthDate":"1990-05-17","createdAt":"2026-11-12T10:00:00Z","documents":[],
        "fullName":"Fulana Fictícia","gender":"OTHER","genderDescription":"descrição fictícia",
        "hasSensitiveData":false,"id":"$GUEST_ID","nationality":"BR","notes":"nota","phone":"+5511999990000",
        "preferences":{},"residenceCountry":"BR","socialName":"Fulana","status":"ACTIVE",
        "updatedAt":"2026-11-12T10:00:00Z","vip":false}"""

    private suspend fun current(): GuestVersion {
        val version = core { json(guest, HttpStatusCode.OK, "ETag" to ETAG) }.use { it.guests.profile(GUEST_ID) }
        requests.clear()
        return version
    }

    private fun body(request: HttpRequestData): JsonObject =
        Json.parseToJsonElement((request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()).jsonObject

    @Test
    fun searchPageWithoutNextCursorIsNull() =
        runTest {
            for (page in listOf("""{"items":[]}""", """{"items":[],"nextCursor":null}""")) {
                core { json(page) }.use { core ->
                    assertNull(core.guests.searchPage("Fulana", null).nextCursor, page)
                }
            }
        }

    @Test
    fun searchPageWithBlankNextCursorIsNull() =
        runTest {
            for (cursor in listOf("", "   ")) {
                core { json("""{"items":[],"nextCursor":"$cursor"}""") }.use { core ->
                    assertNull(core.guests.searchPage("Fulana", null).nextCursor, "cursor '$cursor'")
                }
            }
        }

    @Test
    fun firstSearchPageSendsNoCursor() =
        runTest {
            core { json("""{"items":[]}""") }.use { it.guests.searchPage("Fulana", null) }
            val sent = requests.single().url.parameters
            assertFalse("cursor" in sent.names())
        }

    @Test
    fun everyBlankOptionalTextGoesAsExplicitNull() =
        runTest {
            val read = current()
            val blank =
                GuestProfileEdit(
                    fullName = "Fulana Fictícia",
                    socialName = " ",
                    email = "",
                    phone = "\t",
                    birthDate = null,
                    nationality = "  ",
                    residenceCountry = "",
                    gender = null,
                    genderDescription = "   ",
                    notes = " \n ",
                    vip = false,
                    address = null,
                    preferences = GuestPreferencesInput(null, null, null),
                    dietaryRestrictions = null,
                    companyId = null,
                )
            core { json(guest, HttpStatusCode.OK, "ETag" to "\"v4\"") }.use { it.guests.update(read, blank) }
            val sent = body(requests.single())
            val optional =
                listOf(
                    "socialName",
                    "email",
                    "phone",
                    "birthDate",
                    "nationality",
                    "residenceCountry",
                    "gender",
                    "genderDescription",
                    "notes",
                )
            for (field in optional) assertEquals(JsonNull, sent[field], field)
            assertTrue(sent.values.none { it is JsonPrimitive && it.isString && it.content.isBlank() }, "$sent")
        }

    @Test
    fun blankEtagIsIncompatible() =
        runTest {
            core { json(guest, HttpStatusCode.OK, "ETag" to "  ") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.guests.profile(GUEST_ID) }
            }
        }

    @Test
    fun forbiddenRevealIsTypedWithCatalogMessageAndNoNumber() =
        runTest {
            core { problem(HttpStatusCode.Forbidden, "ACCESS_DENIED") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.guests.revealDocument(GUEST_ID, DOC_ID) }
                assertEquals(403, error.status)
                assertEquals("Você não tem permissão para esta ação.", error.userMessage)
            }
        }

    /**
     * Revelar pelo core real (êxito e três respostas malformadas que trazem o número): nem a saída capturada, nem os
     * erros (mensagem, pilha, causas), nem as preferências e o `tmpdir` isolados contêm o número.
     */
    @Test
    fun revealedNumberNeverReachesOutputDiskNorErrors() =
        runTest {
            settings.lastLogin = sentinel
            val malformed =
                listOf(
                    // tipo fora do enum fechado
                    """{"guestId":"$GUEST_ID","id":"$DOC_ID","issuingCountry":"BR","number":"$number","type":"XYZ"}""",
                    // campo obrigatório ausente
                    """{"id":"$DOC_ID","issuingCountry":"BR","number":"$number","type":"CPF"}""",
                    // JSON truncado logo depois do número
                    """{"guestId":"$GUEST_ID","id":"$DOC_ID","number":"$number",""",
                )
            val ok =
                """{"guestId":"$GUEST_ID","id":"$DOC_ID","issuingCountry":"BR","number":"$number","type":"CPF"}"""
            val errors = mutableListOf<Throwable>()
            val captured = ByteArrayOutputStream()
            val (out, err) = System.out to System.err
            System.setOut(PrintStream(captured, true))
            System.setErr(PrintStream(captured, true))
            try {
                core { json(ok) }.use { core ->
                    val revealed = core.guests.revealDocument(GUEST_ID, DOC_ID)
                    assertEquals(number, revealed.number)
                    assertFalse(number in revealed.toString())
                }
                for (body in malformed) {
                    core { json(body) }.use { core ->
                        errors +=
                            assertFailsWith<ApiError.IncompatibleResponse>(body) {
                                core.guests.revealDocument(GUEST_ID, DOC_ID)
                            }
                    }
                }
            } finally {
                System.setOut(out)
                System.setErr(err)
            }
            node.flush()
            Preferences.userRoot().flush()

            assertEquals(malformed.size, errors.size)
            assertFalse(number in captured.toString(Charsets.UTF_8), "número na saída")
            for (error in errors) assertNoNumber(error)
            assertNoNumberOnDisk()
        }

    private fun assertNoNumber(error: Throwable) {
        assertFalse(number in error.stackTraceToString(), "número na pilha de ${error::class.simpleName}")
        for (cause in generateSequence(error) { it.cause }) {
            assertFalse(number in cause.message.orEmpty(), "número na mensagem de ${cause::class.qualifiedName}")
            assertFalse(number in cause.toString(), "número no toString de ${cause::class.qualifiedName}")
        }
    }

    private fun assertNoNumberOnDisk() {
        val roots = listOf("java.util.prefs.userRoot", "java.io.tmpdir").map { Paths.get(System.getProperty(it)) }
        for (root in roots) assertTrue(root.toString().contains("core/build/tmp"), "fora do isolamento: $root")
        val texts = roots.flatMap(::regularFiles).associateWith { String(Files.readAllBytes(it), Charsets.ISO_8859_1) }
        assertTrue(texts.values.any { sentinel in it }, "preferências não encontradas em $roots")
        for ((file, text) in texts) assertFalse(number in text, "número em $file")
    }

    private fun regularFiles(root: Path): List<Path> =
        if (Files.isDirectory(root)) {
            Files.walk(root).use { paths -> paths.asSequence().filter(Files::isRegularFile).toList() }
        } else {
            emptyList()
        }
}
