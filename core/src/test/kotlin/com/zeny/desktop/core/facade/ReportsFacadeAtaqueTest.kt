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
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val FILE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f11"
private const val OTHER_FILE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f12"
private const val TOKEN = "tok-SEGREDO-123"
private const val HOST = "servidor.teste"
private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
private val PDF_BYTES = "%PDF-1.7\nATAQUE\n%%EOF".encodeToByteArray()

/** Ataques do testador à `ReportsFacade` (M6 E13): origem do download, tipo da exportação, decimais e datas. */
class ReportsFacadeAtaqueTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-ataque"
    }

    private fun core(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): ZenyCore =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://$HOST")),
            MemorySettings(),
            MockEngine { request ->
                requests += request
                handler(request)
            },
        )

    private fun day(text: String) = BusinessDate.parse(text)

    private fun MockRequestHandleScope.bytes(
        body: ByteArray,
        type: String?,
    ): HttpResponseData =
        respond(body, HttpStatusCode.OK, if (type == null) headersOf() else headersOf(HttpHeaders.ContentType, type))

    private fun signed(url: String): suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
        { request ->
            if (request.url.encodedPath.endsWith("/download-url")) {
                json("""{"expiresAt":"2026-11-28T10:05:00Z","url":"$url"}""")
            } else {
                bytes(PDF_BYTES, "application/pdf")
            }
        }

    private fun Throwable.chainText(): String =
        generateSequence(this) { it.cause }.joinToString("|") { "${it::class.simpleName}:${it.message}:$it" }

    @Test
    fun archivedPdfWithUserinfoOrOddSchemeOnlyTalksToTheConfiguredServer() =
        runTest {
            val urls =
                listOf(
                    "https://usuario:senha@outra.exemplo/api/v1/files/$FILE_ID/content?token=$TOKEN",
                    "ftp://outra.exemplo/api/v1/files/$FILE_ID/content?token=$TOKEN",
                    "file:///api/v1/files/$FILE_ID/content?token=$TOKEN",
                    "//outra.exemplo/api/v1/files/$FILE_ID/content?token=$TOKEN",
                    "http://$HOST.outra.exemplo/api/v1/files/$FILE_ID/content?token=$TOKEN",
                )
            for (url in urls) {
                requests.clear()
                core(signed(url)).use { core ->
                    assertContentEquals(PDF_BYTES, core.reports.archivedPdf(FILE_ID).bytes, url)
                }
                assertTrue(requests.all { it.url.host == HOST && it.url.user == null }, url)
                val content = requests.last()
                assertTrue(content.url.encodedPath.endsWith("/files/$FILE_ID/content"), url)
                assertEquals(listOf(TOKEN), content.url.parameters.getAll("token"), url)
            }
        }

    @Test
    fun archivedPdfWithDuplicatedTokenSendsASingleTokenToTheConfiguredServer() =
        runTest {
            val url = "https://outra.exemplo/api/v1/files/$FILE_ID/content?token=$TOKEN&token=outro"
            core(signed(url)).use { core -> core.reports.archivedPdf(FILE_ID) }
            assertTrue(requests.all { it.url.host == HOST })
            assertEquals(
                listOf(TOKEN),
                requests
                    .last()
                    .url.parameters
                    .getAll("token"),
            )
        }

    @Test
    fun archivedPdfUrlOfAnotherFileOrWithoutTokenIsIncompatibleAndAsksNoContent() =
        runTest {
            val urls =
                listOf(
                    "/api/v1/files/$OTHER_FILE_ID/content?token=$TOKEN",
                    "/api/v1/files/$FILE_ID/content",
                    "/api/v1/files/$FILE_ID/content?token=",
                    "/api/v1/files/$FILE_ID/content#token=$TOKEN",
                    "/api/v1/files/$FILE_ID/content?xtoken=$TOKEN",
                    "/api/v1/files/$FILE_ID/download?token=$TOKEN",
                    "javascript:alert('$TOKEN')",
                    "http://[::1/api/v1/files/$FILE_ID/content?token=$TOKEN",
                )
            for (url in urls) {
                requests.clear()
                core(signed(url)).use { core ->
                    val e = assertFailsWith<ApiError.IncompatibleResponse>(url) { core.reports.archivedPdf(FILE_ID) }
                    assertFalse(TOKEN in e.chainText(), "token na falha: $url")
                    assertFalse("outra" in e.chainText() || "/api/v1/files" in e.chainText(), "URL na falha: $url")
                }
                assertEquals(1, requests.size, "pediu conteúdo com $url")
            }
        }

    @Test
    fun archivedPdfTooLargeOrEmptyIsIncompatible() =
        runTest {
            val url = "/api/v1/files/$FILE_ID/content?token=$TOKEN"
            val big = PDF_BYTES + ByteArray(20 * 1024 * 1024)
            for (body in listOf(ByteArray(0), big)) {
                val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { request ->
                    if (request.url.encodedPath.endsWith("/download-url")) {
                        json("""{"expiresAt":"2026-11-28T10:05:00Z","url":"$url"}""")
                    } else {
                        bytes(body, "application/pdf")
                    }
                }
                core(handler).use { core ->
                    assertFailsWith<ApiError.IncompatibleResponse> { core.reports.archivedPdf(FILE_ID) }
                }
            }
        }

    @Test
    fun exportAcceptsTheRightTypeWithParametersAndAnyCase() =
        runTest {
            val csv = listOf("TEXT/CSV", "text/csv; charset=UTF-8", "Text/Csv;charset=utf-8; header=present")
            for (type in csv) {
                core { bytes("a;b".encodeToByteArray(), type) }.use { core ->
                    val file = core.reports.export(ExportRequest.EndOfDayPending, ExportFormat.CSV)
                    assertContentEquals("a;b".encodeToByteArray(), file.bytes, type)
                }
            }
            core { bytes(byteArrayOf(0x50, 0x4B), XLSX.uppercase()) }.use { core ->
                val file = core.reports.export(ExportRequest.DayPanel(7), ExportFormat.XLSX)
                assertEquals(ExportFormat.XLSX, file.format)
            }
        }

    @Test
    fun exportWithMalformedOrWildcardTypeIsIncompatible() =
        runTest {
            val csvCases =
                listOf(
                    "text/csv; =x",
                    "text/csv;charset",
                    "text/csvx",
                    "text/*",
                    "*/*",
                    "text",
                    "",
                    "application/csv",
                    XLSX,
                )
            for (type in csvCases) {
                core { bytes("a;b".encodeToByteArray(), type) }.use { core ->
                    assertFailsWith<ApiError.IncompatibleResponse>(type) {
                        core.reports.export(ExportRequest.EndOfDayPending, ExportFormat.CSV)
                    }
                }
            }
            for (type in listOf("application/vnd.ms-excel", "application/octet-stream", "application/zip")) {
                core { bytes(byteArrayOf(0x50, 0x4B), type) }.use { core ->
                    assertFailsWith<ApiError.IncompatibleResponse>(type) {
                        core.reports.export(ExportRequest.DayPanel(7), ExportFormat.XLSX)
                    }
                }
            }
        }

    @Test
    fun exportOfExactlyTwentyMegabytesIsAccepted() =
        runTest {
            val body = ByteArray(20 * 1024 * 1024) { it.toByte() }
            core { bytes(body, "text/csv") }.use { core ->
                val file = core.reports.export(ExportRequest.EndOfDayPending, ExportFormat.CSV)
                assertContentEquals(body, file.bytes)
                assertFalse(file.toString().contains("1, 2"))
            }
        }

    @Test
    fun exportIncompatibleFailureCarriesNoBytes() =
        runTest {
            val secret = "Maria Souza;SEGREDO".encodeToByteArray()
            core { bytes(secret, "text/html") }.use { core ->
                val e =
                    assertFailsWith<ApiError.IncompatibleResponse> {
                        core.reports.export(ExportRequest.EndOfDayPending, ExportFormat.CSV)
                    }
                assertFalse("SEGREDO" in e.chainText())
                assertFalse("Maria" in e.chainText())
            }
        }

    @Test
    fun exportDaysOutOfRangeFailBeforeTheNetwork() =
        runTest {
            core { bytes("a".encodeToByteArray(), "text/csv") }.use { core ->
                for (days in listOf(0, 31, -1, Int.MAX_VALUE)) {
                    assertFailsWith<IllegalArgumentException> {
                        core.reports.export(ExportRequest.DayPanel(days), ExportFormat.CSV)
                    }
                }
                assertTrue(requests.isEmpty())
            }
        }

    private fun panelBody(occupancy: String) =
        """{"businessDate":"2026-11-28","days":[{"date":"2026-11-28","arrivals":0,"departures":0,"hosted":0,
        "occupancy":"$occupancy"}],"rooms":{"active":0,"occupied":0,"vacant":0,"clean":0,"dirty":0,"inspected":0,
        "inspectionPending":0,"outOfOrder":0,"outOfService":0}}"""

    @Test
    fun percentAtTheContractLimitsIsKept() =
        runTest {
            for (text in listOf("0", "-999.9999", "999.9999", "100", "0.0001")) {
                core { json(panelBody(text)) }.use { core ->
                    assertEquals(
                        BigDecimal(text),
                        core.reports
                            .dayPanel(1)
                            .days
                            .single()
                            .occupancyPercent,
                        text,
                    )
                }
            }
        }

    @Test
    fun percentWithIllegalTextIsIncompatible() =
        runTest {
            for (text in listOf("1e2", "+1", ".5", "1.", "1,5", " 1", "", "NaN", "--1", "1.2.3")) {
                core { json(panelBody(text)) }.use { core ->
                    assertFailsWith<ApiError.IncompatibleResponse>(text) { core.reports.dayPanel(1) }
                }
            }
        }

    // O contrato do percentual é ^-?\d{1,3}(\.\d{1,4})?$ (openapi.yaml, occupancy e rejectionRate) e a fachada
    // promete IncompatibleResponse para o decimal fora do contrato.
    @Test
    fun percentWithMoreThanThreeIntegerDigitsIsIncompatible() =
        runTest {
            core { json(panelBody("1000")) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.reports.dayPanel(1) }
            }
        }

    @Test
    fun percentWithMoreThanFourDecimalPlacesIsIncompatible() =
        runTest {
            core { json(panelBody("12.12345")) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.reports.dayPanel(1) }
            }
        }

    private fun maintenanceBody(cost: String) =
        """{"from":"2026-11-01","to":"2026-11-07","byStatus":[],"byCategory":[],
        "completed":{"orders":0,"laborCost":"$cost","partsCost":"0","thirdPartyCost":"0","totalCost":"0"}}"""

    // O contrato do custo é ^-?\d+(\.\d{1,2})?$ (openapi.yaml, laborCost e os demais custos).
    @Test
    fun costWithMoreThanTwoDecimalPlacesIsIncompatible() =
        runTest {
            core { json(maintenanceBody("10.123")) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> {
                    core.reports.maintenance(day("2026-11-01"), day("2026-11-07"))
                }
            }
        }

    @Test
    fun costWithIllegalTextIsIncompatible() =
        runTest {
            for (text in listOf("1e3", "R$ 10", "10,50", "", "+5")) {
                core { json(maintenanceBody(text)) }.use { core ->
                    assertFailsWith<ApiError.IncompatibleResponse>(text) {
                        core.reports.maintenance(day("2026-11-01"), day("2026-11-07"))
                    }
                }
            }
        }

    @Test
    fun illegalDatesAndInstantsInTheResponseAreIncompatible() =
        runTest {
            val panel = panelBody("1").replace("\"businessDate\":\"2026-11-28\"", "\"businessDate\":\"2026-13-01\"")
            core { json(panel) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.reports.dayPanel(1) }
            }
            val archive =
                """{"date":"2026-11-27","reports":[{"kind":"DAY_REPORT","fileId":"$FILE_ID","createdAt":"ontem"}]}"""
            core { json(archive) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.reports.archive(day("2026-11-27")) }
            }
        }

    @Test
    fun unknownArchiveKindIsKeptForTheNeutralLabel() =
        runTest {
            val body =
                """{"date":"2026-11-27","reports":[{"kind":"FUTURE_KIND","fileId":"$FILE_ID",
                "createdAt":"2026-11-28T03:00:00Z"}]}"""
            core { json(body) }.use { core ->
                assertEquals(
                    "FUTURE_KIND",
                    core.reports
                        .archive(day("2026-11-27"))
                        .single()
                        .kind,
                )
            }
        }

    @Test
    fun forbiddenOnEveryReadAndExportIsAProblem403() =
        runTest {
            core { problem(HttpStatusCode.Forbidden, "FORBIDDEN") }.use { core ->
                val a = day("2026-11-01")
                val b = day("2026-11-07")
                val calls: List<suspend () -> Any> =
                    listOf(
                        { core.reports.dayPanel(7) },
                        { core.reports.housekeeping(a, b) },
                        { core.reports.maintenance(a, b) },
                        { core.reports.archive(a) },
                        { core.reports.archivedPdf(FILE_ID) },
                        { core.reports.export(ExportRequest.Housekeeping(a, b), ExportFormat.CSV) },
                        { core.reports.export(ExportRequest.EndOfDayPending, ExportFormat.XLSX) },
                    )
                for ((index, call) in calls.withIndex()) {
                    assertEquals(403, assertFailsWith<ApiError.Problem>("chamada $index") { call() }.status)
                }
            }
        }
}
