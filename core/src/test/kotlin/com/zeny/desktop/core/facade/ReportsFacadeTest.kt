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
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val FILE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val EMPLOYEE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f02"
private const val CLEANING = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f03"
private const val ROOM_TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f04"
private const val XLSX_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
private val PDF = "%PDF-1.7\nSEGREDO\n%%EOF".encodeToByteArray()

/** Relatórios, arquivo do fechamento e exportações, contra o `MockEngine`; só dados fictícios. */
class ReportsFacadeTest {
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

    private fun date(text: String) = BusinessDate.parse(text)

    private fun MockRequestHandleScope.bytes(
        body: ByteArray,
        type: String?,
        status: HttpStatusCode = HttpStatusCode.OK,
    ): HttpResponseData =
        respond(
            body,
            status,
            if (type == null) headersOf() else headersOf(HttpHeaders.ContentType, type),
        )

    @Test
    fun dayPanelMapsAllCounts() =
        runTest {
            val body =
                """{"businessDate":"2026-11-28","days":[
                {"date":"2026-11-28","arrivals":3,"departures":2,"hosted":10,"occupancy":"12.5"},
                {"date":"2026-11-29","arrivals":0,"departures":1,"hosted":9}],
                "rooms":{"active":20,"occupied":10,"vacant":10,"clean":7,"dirty":3,"inspected":5,
                "inspectionPending":2,"outOfOrder":1,"outOfService":4}}"""
            core { json(body) }.use { core ->
                val panel = core.reports.dayPanel(2)
                assertEquals("2026-11-28", panel.businessDate.toApi())
                assertEquals(BigDecimal("12.5"), panel.days[0].occupancyPercent)
                assertNull(panel.days[1].occupancyPercent)
                assertEquals(3L, panel.days[0].arrivals)
                assertEquals(1L, panel.days[1].departures)
                assertEquals(9L, panel.days[1].hosted)
                assertEquals(20L, panel.rooms.active)
                assertEquals(4L, panel.rooms.outOfService)
                assertEquals(2L, panel.rooms.inspectionPending)
                assertEquals("2", requests.single().url.parameters["days"])
            }
        }

    @Test
    fun dayPanelDaysOutOfRangeFailBeforeTheNetwork() =
        runTest {
            core { json("{}") }.use { core ->
                assertFailsWith<IllegalArgumentException> { core.reports.dayPanel(0) }
                assertFailsWith<IllegalArgumentException> { core.reports.dayPanel(31) }
                assertTrue(requests.isEmpty())
            }
        }

    @Test
    fun housekeepingAndMaintenanceKeepDecimals() =
        runTest {
            val housekeeping =
                """{"from":"2026-11-01","to":"2026-11-07","attendants":[{"employeeId":"$EMPLOYEE","rooms":5,"credits":6}],
                "cleaningTypes":[{"cleaningTypeId":"$CLEANING","roomTypeId":"$ROOM_TYPE","tasks":4,"averageMinutes":22.5,
                "inspections":3,"rejections":1,"rejectionRate":"999.9999"}],
                "voluntaryInspections":{"inspections":2,"rejections":0}}"""
            val maintenance =
                """{"from":"2026-11-01","to":"2026-11-07","byStatus":[{"status":"OPEN","orders":2}],
                "byCategory":[{"category":"WEIRD","orders":2}],
                "completed":{"orders":1,"averageHours":1.25,"laborCost":"10.10","partsCost":"0.05",
                "thirdPartyCost":"100","totalCost":"110.15"}}"""
            core { request ->
                json(if (request.url.encodedPath.endsWith("/housekeeping")) housekeeping else maintenance)
            }.use { core ->
                val h = core.reports.housekeeping(date("2026-11-01"), date("2026-11-07"))
                assertEquals(EMPLOYEE, h.attendants.single().employeeId)
                assertEquals(BigDecimal("999.9999"), h.cleaningTypes.single().rejectionRatePercent)
                assertEquals(22.5, h.cleaningTypes.single().averageMinutes)
                assertNull(h.voluntary.rejectionRatePercent)
                val m = core.reports.maintenance(date("2026-11-01"), date("2026-11-07"))
                assertEquals("WEIRD", m.byCategory.single().category)
                assertEquals(BigDecimal("10.10"), m.completed.laborCost)
                assertEquals(BigDecimal("110.15"), m.completed.totalCost)
                assertEquals(1.25, m.completed.averageHours)
                assertEquals("2026-11-01", requests[0].url.parameters["from"])
                assertEquals("2026-11-07", requests[0].url.parameters["to"])
            }
        }

    @Test
    fun archiveListsDayReport() =
        runTest {
            val body =
                """{"date":"2026-11-27","reports":
                [{"kind":"DAY_REPORT","fileId":"$FILE","createdAt":"2026-11-28T03:00:00Z"}]}"""
            core { json(body) }.use { core ->
                val list = core.reports.archive(date("2026-11-27"))
                assertEquals(
                    listOf(ArchivedReport("DAY_REPORT", FILE, Instant.parse("2026-11-28T03:00:00Z"))),
                    list,
                )
                assertEquals("2026-11-27", requests.single().url.parameters["date"])
            }
        }

    @Test
    fun periodInvalidKeepsCode() =
        runTest {
            core { problem(HttpStatusCode.BadRequest, "REPORT_PERIOD_INVALID") }.use { core ->
                val e =
                    assertFailsWith<ApiError.Problem> {
                        core.reports.maintenance(
                            date("2026-11-07"),
                            date("2026-11-01"),
                        )
                    }
                assertEquals("REPORT_PERIOD_INVALID", e.code)
                val forbidden = core { problem(HttpStatusCode.Forbidden, "FORBIDDEN") }
                forbidden.use {
                    assertEquals(
                        403,
                        assertFailsWith<ApiError.Problem> { it.reports.archive(date("2026-11-07")) }.status,
                    )
                }
            }
        }

    @Test
    fun exportCallsTheRightOperation() =
        runTest {
            core { request ->
                if (request.url.encodedPath.endsWith("/csv")) {
                    bytes("a;b".encodeToByteArray(), "text/csv; charset=utf-8")
                } else {
                    bytes(byteArrayOf(1, 2), XLSX_TYPE)
                }
            }.use { core ->
                val a = date("2026-11-01")
                val b = date("2026-11-07")
                val cases =
                    listOf(
                        ExportRequest.DayPanel(5) to "day-panel",
                        ExportRequest.Housekeeping(a, b) to "housekeeping",
                        ExportRequest.Maintenance(a, b) to "maintenance",
                        ExportRequest.EndOfDayPending to "end-of-day-pending",
                    )
                for ((request, path) in cases) {
                    for (format in ExportFormat.entries) {
                        requests.clear()
                        val file = core.reports.export(request, format)
                        assertEquals(format, file.format)
                        val sent = requests.single()
                        assertTrue(
                            sent.url.encodedPath.endsWith("/reports/$path/${format.extension}"),
                            sent.url.encodedPath,
                        )
                        val accept = if (format == ExportFormat.CSV) "text/csv" else XLSX_TYPE
                        assertEquals(accept, sent.headers[HttpHeaders.Accept])
                        if (request is ExportRequest.DayPanel) assertEquals("5", sent.url.parameters["days"])
                        if (request is ExportRequest.Housekeeping || request is ExportRequest.Maintenance) {
                            assertEquals("2026-11-01", sent.url.parameters["from"])
                            assertEquals("2026-11-07", sent.url.parameters["to"])
                        }
                    }
                }
            }
        }

    @Test
    fun exportKeepsTheServerBytesAndHidesThemFromToString() =
        runTest {
            val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 65, 10)
            core { bytes(bom, "text/csv") }.use { core ->
                val file = core.reports.export(ExportRequest.EndOfDayPending, ExportFormat.CSV)
                assertContentEquals(bom, file.bytes)
                assertFalse(file.toString().contains("65"))
            }
        }

    @Test
    fun exportWithWrongContentTypeIsIncompatible() =
        runTest {
            val cases =
                listOf(
                    "{}".encodeToByteArray() to "application/json",
                    "<html>".encodeToByteArray() to "text/html",
                    "a".encodeToByteArray() to null,
                    ByteArray(0) to "text/csv",
                    "a".encodeToByteArray() to XLSX_TYPE, // xlsx onde se pediu csv
                    ByteArray(20 * 1024 * 1024 + 1) to "text/csv",
                )
            for ((body, type) in cases) {
                core { bytes(body, type) }.use { core ->
                    assertFailsWith<ApiError.IncompatibleResponse> {
                        core.reports.export(ExportRequest.EndOfDayPending, ExportFormat.CSV)
                    }
                }
            }
            core { bytes("a".encodeToByteArray(), "text/csv") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> {
                    core.reports.export(ExportRequest.DayPanel(7), ExportFormat.XLSX)
                }
            }
        }

    private fun signedHandler(
        url: String,
        content: MockRequestHandleScope.() -> HttpResponseData,
    ): suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData =
        { request ->
            if (request.url.encodedPath.endsWith("/download-url")) {
                json("""{"expiresAt":"2026-11-28T10:05:00Z","url":"$url"}""")
            } else {
                content()
            }
        }

    @Test
    fun archivedPdfNeverCallsAnotherOrigin() =
        runTest {
            val other = "https://outra.exemplo/api/v1/files/$FILE/content?token=t"
            core(signedHandler(other) { bytes(PDF, "application/pdf") }).use { core ->
                val pdf = core.reports.archivedPdf(FILE)
                assertContentEquals(PDF, pdf.bytes)
                assertTrue(requests.all { it.url.host == "servidor.teste" }, "outra origem recebeu pedido")
                assertEquals("t", requests.last().url.parameters["token"])
            }
            requests.clear()
            val relative = "/api/v1/files/$FILE/content?token=t"
            core(signedHandler(relative) { bytes(PDF, "application/pdf") }).use { core ->
                assertContentEquals(PDF, core.reports.archivedPdf(FILE).bytes)
                assertTrue(requests.all { it.url.host == "servidor.teste" })
            }
        }

    @Test
    fun archivedPdfRejectsNonPdf() =
        runTest {
            val url = "/api/v1/files/$FILE/content?token=t"
            core(signedHandler(url) { bytes("<html>".encodeToByteArray(), "application/pdf") }).use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.reports.archivedPdf(FILE) }
            }
            core(signedHandler(url) { bytes(PDF, "text/html") }).use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.reports.archivedPdf(FILE) }
            }
            core { json("{}") }.use { core ->
                requests.clear()
                assertFailsWith<IllegalArgumentException> { core.reports.archivedPdf("nao-e-uuid") }
                assertTrue(requests.isEmpty())
            }
        }
}
