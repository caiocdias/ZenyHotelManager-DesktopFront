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
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val A_ROOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val A_TEMPLATE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val AN_EXECUTION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
private const val SECRET_TEMPLATE = "Vistoria sigilosa da UH"
private const val SECRET_LABEL = "Colchão manchado"

/** Ataque à `ChecklistReportsFacade` (E04): `403` na conformidade, período sem datas, taxa ilegível e enum fora. */
class ChecklistReportsFacadeAtaqueTest {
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

    private fun failedBody(rate: String) =
        """{"items":[{"evaluatedCount":4,"failureRate":"$rate","itemKey":"bed","itemLabel":"$SECRET_LABEL",
        "notApplicableCount":0,"notOkCount":3,"okCount":1,"templateId":"$A_TEMPLATE",
        "templateName":"$SECRET_TEMPLATE"}]}"""

    private fun historyBody(
        rate: String = "50",
        status: String = "COMPLETED",
    ) = """{"items":[{"complianceRate":"$rate","context":"OTHER","evaluatedCount":2,"executionId":"$AN_EXECUTION",
        "notApplicableCount":0,"notOkCount":1,"okCount":1,"referenceAt":"2026-11-27T10:00:00Z",
        "status":"$status","templateId":"$A_TEMPLATE","templateName":"$SECRET_TEMPLATE"}]}"""

    private val open = ReportPeriod(null, null)

    @Test
    fun complianceForbiddenIsTyped() =
        runTest {
            core { problem(HttpStatusCode.Forbidden, "PERMISSION_DENIED") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.checklistReports.compliance(open) }
                assertEquals(403, error.status)
                assertEquals("Você não tem permissão para esta ação.", error.userMessage)
            }
        }

    @Test
    fun failedItemsAndHistoryWithoutDatesSendNoDates() =
        runTest {
            core { request ->
                json(if (request.url.encodedPath.endsWith("history")) historyBody() else failedBody("75"))
            }.use { core ->
                core.checklistReports.failedItems(open)
                core.checklistReports.locationHistory(A_ROOM, open, null)
                core.checklistReports.failedItems(ReportPeriod(BusinessDate(LocalDate.of(2026, 11, 1)), null))
            }
            for (request in requests.take(2)) {
                assertNull(request.url.parameters["from"], request.url.encodedPath)
                assertNull(request.url.parameters["to"], request.url.encodedPath)
            }
            assertNull(requests[1].url.parameters["cursor"], "sem cursor, sem o parâmetro")
            assertEquals("2026-11-01", requests[2].url.parameters["from"])
            assertNull(requests[2].url.parameters["to"], "o fim nulo foi enviado")
        }

    @Test
    fun unreadableRatesInFailedItemsAndHistoryAreIncompatibleWithoutTheValue() =
        runTest {
            for (text in listOf("doze", "1e2", "12,5", "1234")) {
                core { json(failedBody(text)) }.use { core ->
                    val error =
                        assertFailsWith<ApiError.IncompatibleResponse>(text) { core.checklistReports.failedItems(open) }
                    assertFalse(text in chain(error), "o valor foi para a mensagem: $text")
                }
                core { json(historyBody(rate = text)) }.use { core ->
                    val error =
                        assertFailsWith<ApiError.IncompatibleResponse>(text) {
                            core.checklistReports.locationHistory(A_ROOM, open, null)
                        }
                    assertFalse(text in chain(error), "o valor foi para a mensagem: $text")
                }
            }
        }

    @Test
    fun historyStatusOutsideTheContractIsIncompatible() =
        runTest {
            core { json(historyBody(status = "ARCHIVED")) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> {
                    core.checklistReports.locationHistory(A_ROOM, open, null)
                }
            }
        }

    @Test
    fun failedItemToStringHidesTheLabelAndTheTemplate() =
        runTest {
            core { json(failedBody("75")) }.use { core ->
                val items = core.checklistReports.failedItems(open)
                assertEquals(BigDecimal("75"), items.single().failureRate)
                val text = items.toString()
                assertFalse(SECRET_LABEL in text, "o rótulo do item vazou no toString")
                assertFalse(SECRET_TEMPLATE in text, "o nome do modelo vazou no toString")
                assertTrue("notOk=3" in text)
            }
        }

    private fun chain(error: Throwable): String =
        generateSequence(error) { it.cause }.joinToString { it.message.orEmpty() }
}
