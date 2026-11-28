package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

private const val CASH_POINT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val CODE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a02"
private const val VERSION = "\"7\""
private const val STAMP = "2026-11-12T10:00:00Z"

/** A fachada dos pontos de caixa e dos códigos de lançamento contra o `MockEngine`. */
class FinanceRegistryFacadeTest {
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

    private val cashPoint =
        """{"active":true,"blindClose":false,"createdAt":"$STAMP","id":"$CASH_POINT","name":"Recepção",
        "updatedAt":"$STAMP"}"""

    private val code =
        """{"active":true,"code":"FRIGO","createdAt":"$STAMP","id":"$CODE","kind":"CHARGE","name":"Frigobar",
        "passThrough":false,"revenueGroup":"FOOD_BEVERAGE","serviceChargeApplies":true,"updatedAt":"$STAMP"}"""

    private fun MockRequestHandleScope.versioned(
        body: String,
        etag: String? = VERSION,
    ): HttpResponseData =
        if (etag == null) json(body, HttpStatusCode.OK) else json(body, HttpStatusCode.OK, HttpHeaders.ETag to etag)

    private fun lastBody(): JsonObject = Json.parseToJsonElement(bodies.last()).jsonObject

    private fun createInput(
        kind: TransactionCodeKind = TransactionCodeKind.CHARGE,
        applies: Boolean = true,
        rate: BigDecimal? = null,
        fiscal: String? = null,
    ) = TransactionCodeCreateInput("FRIGO", "Frigobar", kind, RevenueGroup.FOOD_BEVERAGE, applies, rate, fiscal)

    @Test
    fun createCashPointSendsBlindCloseExplicitly() =
        runTest {
            core { versioned(cashPoint) }.use { core ->
                val created = core.financeRegistry.createCashPoint(CashPointInput("Recepção", true))
                assertEquals(VERSION, created.etag)
                assertEquals(setOf("name", "blindClose"), lastBody().keys)
                assertEquals("true", lastBody().getValue("blindClose").jsonPrimitive.content)
                core.financeRegistry.createCashPoint(CashPointInput("Bar", false))
                assertEquals("false", lastBody().getValue("blindClose").jsonPrimitive.content)
            }
            assertEquals(HttpMethod.Post, requests.first().method)
            requests.forEach { assertNull(it.headers["Idempotency-Key"]) }
        }

    @Test
    fun updateCashPointResendsReadBlindClose() =
        runTest {
            core { versioned(cashPoint) }.use { core ->
                core.financeRegistry.updateCashPoint(CASH_POINT, "\"3\"", CashPointInput("Recepção 2", false))
                assertEquals("false", lastBody().getValue("blindClose").jsonPrimitive.content)
                assertEquals("Recepção 2", lastBody().getValue("name").jsonPrimitive.content)
            }
        }

    @Test
    fun updateSendsIfMatch() =
        runTest {
            core { versioned(if (it.url.encodedPath.contains("cash-points")) cashPoint else code) }.use { core ->
                assertEquals(VERSION, core.financeRegistry.cashPoint(CASH_POINT).etag)
                assertEquals(VERSION, core.financeRegistry.transactionCode(CODE).etag)
                core.financeRegistry.updateCashPoint(CASH_POINT, "\"3\"", CashPointInput("Recepção", true))
                assertEquals(HttpMethod.Put, requests.last().method)
                assertEquals("\"3\"", requests.last().headers[HttpHeaders.IfMatch])
                core.financeRegistry.updateTransactionCode(
                    CODE,
                    "\"4\"",
                    TransactionCodeUpdateInput("FRIGO", "Frigobar", true, null, null),
                )
                assertEquals(HttpMethod.Put, requests.last().method)
                assertEquals("\"4\"", requests.last().headers[HttpHeaders.IfMatch])
            }
        }

    @Test
    fun createTransactionCodeSendsServiceChargeAppliesExplicitly() =
        runTest {
            core { versioned(code) }.use { core ->
                core.financeRegistry.createTransactionCode(createInput(applies = false))
                val keys =
                    setOf(
                        "code",
                        "name",
                        "kind",
                        "revenueGroup",
                        "serviceChargeApplies",
                        "serviceChargeRate",
                        "fiscalClassification",
                    )
                assertEquals(keys, lastBody().keys)
                assertEquals("false", lastBody().getValue("serviceChargeApplies").jsonPrimitive.content)
                assertEquals("CHARGE", lastBody().getValue("kind").jsonPrimitive.content)
                assertEquals("FOOD_BEVERAGE", lastBody().getValue("revenueGroup").jsonPrimitive.content)
                core.financeRegistry.createTransactionCode(
                    createInput(rate = BigDecimal("12.5"), fiscal = "5102"),
                )
                assertEquals("true", lastBody().getValue("serviceChargeApplies").jsonPrimitive.content)
                assertEquals("12.5", lastBody().getValue("serviceChargeRate").jsonPrimitive.content)
                assertEquals("5102", lastBody().getValue("fiscalClassification").jsonPrimitive.content)
                assertFailsWith<LocalValidationException> {
                    core.financeRegistry.createTransactionCode(createInput(kind = TransactionCodeKind.TAX))
                }
            }
            assertEquals(2, requests.size)
        }

    @Test
    fun emptyOwnRateGoesNull() =
        runTest {
            core { versioned(code) }.use { core ->
                core.financeRegistry.createTransactionCode(createInput(rate = null))
                assertEquals(JsonNull, lastBody().getValue("serviceChargeRate"))
                assertEquals(JsonNull, lastBody().getValue("fiscalClassification"))
                core.financeRegistry.updateTransactionCode(
                    CODE,
                    "\"4\"",
                    TransactionCodeUpdateInput("FRIGO", "Frigobar", true, null, null),
                )
                assertEquals(JsonNull, lastBody().getValue("serviceChargeRate"))
            }
        }

    @Test
    fun updateTransactionCodeSendsOnlyEditableFields() =
        runTest {
            core { versioned(code) }.use { core ->
                core.financeRegistry.updateTransactionCode(
                    CODE,
                    "\"4\"",
                    TransactionCodeUpdateInput("FRIGO", "Frigobar", false, BigDecimal("10"), "5102"),
                )
                assertEquals(
                    setOf("code", "name", "serviceChargeApplies", "serviceChargeRate", "fiscalClassification"),
                    lastBody().keys,
                )
                assertEquals("false", lastBody().getValue("serviceChargeApplies").jsonPrimitive.content)
                assertEquals(JsonNull, lastBody().getValue("serviceChargeRate"), "sem a taxa, a própria vai null")
                assertEquals("5102", lastBody().getValue("fiscalClassification").jsonPrimitive.content)
            }
        }

    @Test
    fun listsReadEveryPageWithInactiveAndOnlyActiveOnRequest() =
        runTest {
            core {
                val cursor = it.url.parameters["cursor"]
                val next = if (cursor == null) ""","nextCursor":"c2"""" else ""
                val body = if (it.url.encodedPath.contains("cash-points")) cashPoint else code
                json("""{"items":[$body]$next}""", HttpStatusCode.OK)
            }.use { core ->
                assertEquals(2, core.financeRegistry.cashPoints().size)
                assertNull(requests.first().url.parameters["active"])
                requests.clear()
                assertEquals(2, core.financeRegistry.transactionCodes(activeOnly = true).size)
                assertEquals("true", requests.first().url.parameters["active"])
                requests.clear()
                core.financeRegistry.transactionCodes()
                assertNull(requests.first().url.parameters["active"])
            }
        }

    @Test
    fun missingEtagIsIncompatibleAndBadInputNeverReachesTheNetwork() =
        runTest {
            core { versioned(cashPoint, etag = null) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.financeRegistry.cashPoint(CASH_POINT) }
                requests.clear()
                assertFailsWith<IllegalArgumentException> { core.financeRegistry.deactivateCashPoint("x") }
                assertFailsWith<IllegalArgumentException> { core.financeRegistry.reactivateTransactionCode("x") }
                assertFailsWith<IllegalArgumentException> {
                    core.financeRegistry.updateCashPoint(CASH_POINT, " ", CashPointInput("A", true))
                }
            }
            assertEquals(0, requests.size)
        }

    @Test
    fun deactivateAndReactivateUseThePaths() =
        runTest {
            core { json(if (it.url.encodedPath.contains("cash-points")) cashPoint else code) }.use { core ->
                core.financeRegistry.deactivateCashPoint(CASH_POINT)
                core.financeRegistry.reactivateCashPoint(CASH_POINT)
                core.financeRegistry.deactivateTransactionCode(CODE)
                core.financeRegistry.reactivateTransactionCode(CODE)
            }
            assertEquals(
                listOf(
                    "/api/v1/cash-points/$CASH_POINT/deactivate",
                    "/api/v1/cash-points/$CASH_POINT/reactivate",
                    "/api/v1/transaction-codes/$CODE/deactivate",
                    "/api/v1/transaction-codes/$CODE/reactivate",
                ),
                requests.map { it.url.encodedPath },
            )
        }
}
