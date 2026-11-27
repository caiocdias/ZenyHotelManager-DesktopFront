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
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ROOM_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val TEMPLATE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val EXECUTION_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
private const val VERSION_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d02"
private const val EXECUTOR_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val MODEL_NAME = "Vistoria sigilosa da UH"

/** Os relatórios de checklist (e o início com UH) contra o `MockEngine`; só dados fictícios. */
class ChecklistReportsFacadeTest {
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

    private fun day(
        month: Int,
        day: Int,
    ) = BusinessDate(LocalDate.of(2026, month, day))

    private fun compliance(rate: String?) =
        """{"items":[{"complianceRate":${rate?.let { "\"$it\"" } ?: "null"},"context":"OTHER","evaluatedCount":8,
        "executions":3,"notApplicableCount":1,"notOkCount":2,"okCount":6,"templateId":"$TEMPLATE_ID",
        "templateName":"$MODEL_NAME"}]}"""

    private fun history(cursor: String) =
        """{"items":[{"complianceRate":"50","context":"OTHER","evaluatedCount":2,"executionId":"$EXECUTION_ID",
        "executorId":"$EXECUTOR_ID","notApplicableCount":0,"notOkCount":1,"okCount":1,
        "referenceAt":"2026-11-27T10:00:00Z","status":"COMPLETED","templateId":"$TEMPLATE_ID",
        "templateName":"$MODEL_NAME"},{"context":"OTHER","evaluatedCount":0,"executionId":"$EXECUTION_ID",
        "notApplicableCount":0,"notOkCount":0,"okCount":0,"referenceAt":"2026-11-26T10:00:00Z",
        "status":"PENDING","templateId":"$TEMPLATE_ID","templateName":"$MODEL_NAME"}],"nextCursor":"$cursor"}"""

    private fun execution() =
        """{"answers":[],"checklistVersion":{"applicability":[],"context":"OTHER","id":"$VERSION_ID",
        "name":"Vistoria da UH","number":1,"publishedAt":"2026-11-26T10:00:00Z","sections":[],
        "templateId":"$TEMPLATE_ID"},"execution":{"candidateIds":[],"context":"OTHER",
        "createdAt":"2026-11-27T10:00:00Z","id":"$EXECUTION_ID","offline":false,"status":"IN_PROGRESS",
        "templateId":"$TEMPLATE_ID","updatedAt":"2026-11-27T10:00:00Z","version":1,"versionNumber":1}}"""

    private val period = ReportPeriod(day(11, 1), day(11, 27))

    @Test
    fun complianceSendsThePeriod() =
        runTest {
            core { json(compliance("12.5")) }.use { core ->
                val row = core.checklistReports.compliance(period).single()
                assertEquals(TEMPLATE_ID, row.templateId)
                assertEquals(MODEL_NAME, row.templateName)
                assertEquals(
                    listOf(3L, 6L, 2L, 1L, 8L),
                    listOf(row.executions, row.ok, row.notOk, row.notApplicable, row.evaluated),
                )
                assertEquals(BigDecimal("12.5"), row.rate)
                core.checklistReports.compliance(ReportPeriod(null, null))
            }
            val first = requests[0]
            assertEquals(HttpMethod.Get, first.method)
            assertEquals("/api/v1/checklist-reports/compliance", first.url.encodedPath)
            assertEquals("2026-11-01", first.url.parameters["from"])
            assertEquals("2026-11-27", first.url.parameters["to"])
            assertNull(requests[1].url.parameters["from"], "só quando dados")
            assertNull(requests[1].url.parameters["to"])
        }

    @Test
    fun failedItemsSendsThePeriodAndLimit() =
        runTest {
            val body =
                """{"items":[{"evaluatedCount":4,"failureRate":"75","itemKey":"bed","itemLabel":"Cama arrumada",
                "notApplicableCount":0,"notOkCount":3,"okCount":1,"templateId":"$TEMPLATE_ID",
                "templateName":"$MODEL_NAME"}]}"""
            core { json(body) }.use { core ->
                val item = core.checklistReports.failedItems(period).single()
                assertEquals("bed", item.itemKey)
                assertEquals("Cama arrumada", item.itemLabel)
                assertEquals(BigDecimal("75"), item.failureRate)
                assertEquals(3L, item.notOk)
                core.checklistReports.failedItems(period, limit = 5)
            }
            assertEquals("/api/v1/checklist-reports/failed-items", requests[0].url.encodedPath)
            assertEquals("20", requests[0].url.parameters["limit"])
            assertEquals("5", requests[1].url.parameters["limit"])
            assertEquals("2026-11-01", requests[0].url.parameters["from"])
        }

    @Test
    fun locationHistoryNeedsTheRoom() =
        runTest {
            core { request ->
                json(history(if (request.url.parameters["cursor"] == null) "proximo" else " "))
            }.use { core ->
                val first = core.checklistReports.locationHistory(ROOM_ID, period, null)
                assertEquals("proximo", first.nextCursor)
                assertEquals(ExecutionStatus.COMPLETED, first.items[0].status)
                assertEquals(EXECUTOR_ID, first.items[0].executorId)
                assertEquals(BigDecimal("50"), first.items[0].rate)
                assertEquals(ExecutionStatus.PENDING, first.items[1].status)
                assertNull(first.items[1].executorId)
                assertNull(first.items[1].rate)
                val last = core.checklistReports.locationHistory(ROOM_ID, period, "proximo", 10)
                assertNull(last.nextCursor, "cursor em branco é o fim")
                assertFailsWith<IllegalArgumentException> {
                    core.checklistReports.locationHistory("nao-uuid", period, null)
                }
            }
            assertEquals(2, requests.size)
            assertEquals("/api/v1/checklist-reports/location-history", requests[0].url.encodedPath)
            assertEquals("rooms.room", requests[0].url.parameters["subjectType"])
            assertEquals(ROOM_ID, requests[0].url.parameters["subjectId"])
            assertEquals("50", requests[0].url.parameters["limit"])
            assertEquals("proximo", requests[1].url.parameters["cursor"])
            assertEquals("10", requests[1].url.parameters["limit"])
        }

    @Test
    fun periodInvertedIsRefusedLocally() =
        runTest {
            val inverted = ReportPeriod(day(11, 27), day(11, 1))
            core { json(compliance("1")) }.use { core ->
                assertFailsWith<LocalValidationException> { core.checklistReports.compliance(inverted) }
                assertFailsWith<LocalValidationException> { core.checklistReports.failedItems(inverted) }
                assertFailsWith<LocalValidationException> {
                    core.checklistReports.locationHistory(ROOM_ID, inverted, null)
                }
            }
            assertTrue(requests.isEmpty(), "nada foi à rede")
        }

    @Test
    fun periodAndPermissionErrorsAreTyped() =
        runTest {
            core { problem(HttpStatusCode.BadRequest, "CHECKLIST_REPORT_PERIOD_INVALID") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.checklistReports.compliance(period) }
                assertEquals("CHECKLIST_REPORT_PERIOD_INVALID", error.code)
                assertEquals(400, error.status)
            }
            core { problem(HttpStatusCode.Forbidden, "FORBIDDEN") }.use { core ->
                assertEquals(
                    403,
                    assertFailsWith<ApiError.Problem> { core.checklistReports.failedItems(period) }.status,
                )
                assertEquals(
                    403,
                    assertFailsWith<ApiError.Problem> {
                        core.checklistReports.locationHistory(ROOM_ID, period, null)
                    }.status,
                )
            }
        }

    @Test
    fun ratesAreParsedFromTheContractText() =
        runTest {
            for (text in listOf("12.5", "0", "100", "12.3456")) {
                core { json(compliance(text)) }.use { core ->
                    assertEquals(
                        BigDecimal(text),
                        core.checklistReports
                            .compliance(period)
                            .single()
                            .rate,
                    )
                }
            }
            core { json(compliance(null)) }.use { core ->
                assertNull(
                    core.checklistReports
                        .compliance(period)
                        .single()
                        .rate,
                )
            }
            core { json(compliance("doze e meio")) }.use { core ->
                val error = assertFailsWith<ApiError.IncompatibleResponse> { core.checklistReports.compliance(period) }
                assertFalse("doze" in error.message.orEmpty(), "sem o valor na mensagem")
                assertFalse("doze" in generateSequence(error.cause) { it.cause }.joinToString { it.message.orEmpty() })
            }
        }

    @Test
    fun ratesOutsideTheContractPatternAreIncompatible() =
        runTest {
            for (text in listOf("1e5", "+3", ".5", "12345", "12.34567", "1.", " 1", "NaN")) {
                core { json(compliance(text)) }.use { core ->
                    val error =
                        assertFailsWith<ApiError.IncompatibleResponse>(text) {
                            core.checklistReports.compliance(period)
                        }
                    val messages = generateSequence<Throwable>(error) { it.cause }.joinToString { it.message.orEmpty() }
                    assertFalse(text.trim() in messages, "sem o valor na mensagem: $text")
                }
            }
            for (text in listOf("-12.5", "999.9999", "0.0")) {
                core { json(compliance(text)) }.use { core ->
                    val row = core.checklistReports.compliance(period).single()
                    assertEquals(BigDecimal(text), row.rate)
                }
            }
        }

    @Test
    fun failureRateNullOrMissingIsIncompatible() =
        runTest {
            val item =
                """"evaluatedCount":4,"itemKey":"bed","itemLabel":"Cama arrumada","notApplicableCount":0,
                "notOkCount":3,"okCount":1,"templateId":"$TEMPLATE_ID","templateName":"$MODEL_NAME""""
            for (rate in listOf(""""failureRate":null,""", "", """"failureRate":"1e2",""")) {
                core { json("""{"items":[{$rate$item}]}""") }.use { core ->
                    assertFailsWith<ApiError.IncompatibleResponse>(rate) { core.checklistReports.failedItems(period) }
                }
            }
        }

    @Test
    fun newTypesHideModelNamesAndExecutors() =
        runTest {
            core { request ->
                json(if (request.url.encodedPath.endsWith("history")) history(" ") else compliance("1"))
            }.use { core ->
                val rows = core.checklistReports.compliance(period)
                val entries = core.checklistReports.locationHistory(ROOM_ID, period, null).items
                for (text in listOf(rows.toString(), entries.toString(), period.toString())) {
                    assertFalse(MODEL_NAME in text)
                    assertFalse(EXECUTOR_ID in text)
                }
            }
        }

    @Test
    fun startCanCarryTheRoom() =
        runTest {
            core { json(execution(), HttpStatusCode.Created, HttpHeaders.ETag to "\"4\"") }.use { core ->
                core.checklists.start(TEMPLATE_ID, ROOM_ID)
                core.checklists.start(TEMPLATE_ID)
                assertFailsWith<IllegalArgumentException> { core.checklists.start(TEMPLATE_ID, "nao-uuid") }
            }
            assertEquals(2, requests.size, "o id inválido não foi à rede")
            val withRoom = Json.parseToJsonElement(bodies[0]).jsonObject
            assertEquals(setOf("templateId", "subject"), withRoom.keys)
            val subject = withRoom["subject"]!!.jsonObject
            assertEquals("rooms.room", subject["type"]!!.jsonPrimitive.content)
            assertEquals(ROOM_ID, subject["id"]!!.jsonPrimitive.content)
            assertEquals(setOf("templateId"), Json.parseToJsonElement(bodies[1]).jsonObject.keys)
        }
}
