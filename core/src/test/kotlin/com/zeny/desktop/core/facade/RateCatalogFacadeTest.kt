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

private const val POLICY = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val GUARANTEE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f02"
private const val PACKAGE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val CODE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8ba201"
private const val VERSION = "\"7\""
private const val STAMP = "2026-11-12T10:00:00Z"

/** A fachada das políticas de cancelamento e de garantia contra o `MockEngine`. */
class RateCatalogFacadeTest {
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

    private val cancellation =
        """{"active":true,"createdAt":"$STAMP","deadlineHours":24,"id":"$POLICY","name":"Flexível",
        "penaltyType":"NIGHTS","penaltyNights":1,"updatedAt":"$STAMP"}"""

    private val guarantee =
        """{"active":true,"createdAt":"$STAMP","id":"$GUARANTEE","name":"Sinal","type":"DEPOSIT",
        "depositPercent":"30","dueDaysBefore":7,"updatedAt":"$STAMP"}"""

    private fun MockRequestHandleScope.versioned(
        body: String,
        etag: String? = VERSION,
    ): HttpResponseData =
        if (etag == null) json(body, HttpStatusCode.OK) else json(body, HttpStatusCode.OK, HttpHeaders.ETag to etag)

    private fun lastBody(): JsonObject = Json.parseToJsonElement(bodies.last()).jsonObject

    private fun cancellationInput(
        type: CancellationPenaltyType,
        percent: BigDecimal? = null,
        nights: Int? = null,
        amount: BigDecimal? = null,
    ) = CancellationPolicyInput("Flexível", 24, type, percent, nights, amount)

    private fun guaranteeInput(
        type: GuaranteeType,
        percent: BigDecimal? = null,
        days: Int? = null,
    ) = GuaranteePolicyInput("Garantia", type, percent, days)

    @Test
    fun cancellationRequestCarriesOnlyThePenaltyOfTheChosenType() =
        runTest {
            core { versioned(cancellation) }.use { core ->
                val facade = core.rateCatalog
                facade.createCancellationPolicy(
                    cancellationInput(CancellationPenaltyType.PERCENT_OF_STAY, percent = BigDecimal("12.5")),
                )
                val keys =
                    setOf("name", "deadlineHours", "penaltyType", "penaltyPercent", "penaltyNights", "penaltyAmount")
                assertEquals(keys, lastBody().keys)
                assertEquals("PERCENT_OF_STAY", lastBody().getValue("penaltyType").jsonPrimitive.content)
                assertEquals("12.5", lastBody().getValue("penaltyPercent").jsonPrimitive.content)
                assertEquals(JsonNull, lastBody().getValue("penaltyNights"))
                assertEquals(JsonNull, lastBody().getValue("penaltyAmount"))

                facade.createCancellationPolicy(cancellationInput(CancellationPenaltyType.NIGHTS, nights = 2))
                assertEquals(JsonNull, lastBody().getValue("penaltyPercent"))
                assertEquals("2", lastBody().getValue("penaltyNights").jsonPrimitive.content)
                assertEquals(JsonNull, lastBody().getValue("penaltyAmount"))

                facade.createCancellationPolicy(
                    cancellationInput(CancellationPenaltyType.FIXED_AMOUNT, amount = BigDecimal("150.00")),
                )
                assertEquals(JsonNull, lastBody().getValue("penaltyPercent"))
                assertEquals(JsonNull, lastBody().getValue("penaltyNights"))
                assertEquals("150.00", lastBody().getValue("penaltyAmount").jsonPrimitive.content)
            }
            requests.forEach { assertNull(it.headers["Idempotency-Key"]) }
        }

    @Test
    fun guaranteeRequestCarriesDepositFieldsOnlyForDeposit() =
        runTest {
            core { versioned(guarantee) }.use { core ->
                val facade = core.rateCatalog
                facade.createGuaranteePolicy(guaranteeInput(GuaranteeType.DEPOSIT, BigDecimal("30"), 7))
                assertEquals(setOf("name", "type", "depositPercent", "dueDaysBefore"), lastBody().keys)
                assertEquals("30", lastBody().getValue("depositPercent").jsonPrimitive.content)
                assertEquals("7", lastBody().getValue("dueDaysBefore").jsonPrimitive.content)

                facade.createGuaranteePolicy(guaranteeInput(GuaranteeType.CARD, BigDecimal("30"), 7))
                assertEquals("CARD", lastBody().getValue("type").jsonPrimitive.content)
                assertEquals(JsonNull, lastBody().getValue("depositPercent"))
                assertEquals(JsonNull, lastBody().getValue("dueDaysBefore"))

                facade.createGuaranteePolicy(guaranteeInput(GuaranteeType.NONE))
                assertEquals(JsonNull, lastBody().getValue("depositPercent"))
                assertEquals(JsonNull, lastBody().getValue("dueDaysBefore"))
            }
        }

    @Test
    fun updateSendsIfMatchAndReadsCarryTheEtag() =
        runTest {
            core { versioned(if (it.url.encodedPath.contains("cancellation")) cancellation else guarantee) }
                .use { core ->
                    val facade = core.rateCatalog
                    assertEquals(VERSION, facade.cancellationPolicy(POLICY).etag)
                    assertEquals(VERSION, facade.guaranteePolicy(GUARANTEE).etag)
                    val input = cancellationInput(CancellationPenaltyType.NIGHTS, nights = 1)
                    facade.updateCancellationPolicy(POLICY, "\"3\"", input)
                    assertEquals(HttpMethod.Put, requests.last().method)
                    assertEquals("\"3\"", requests.last().headers[HttpHeaders.IfMatch])
                    facade.updateGuaranteePolicy(GUARANTEE, "\"4\"", guaranteeInput(GuaranteeType.NONE))
                    assertEquals("\"4\"", requests.last().headers[HttpHeaders.IfMatch])
                }
        }

    @Test
    fun missingEtagIsIncompatibleAndBadInputNeverReachesTheNetwork() =
        runTest {
            core { versioned(cancellation, etag = null) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.rateCatalog.cancellationPolicy(POLICY) }
                requests.clear()
                assertFailsWith<IllegalArgumentException> { core.rateCatalog.deactivateGuaranteePolicy("x") }
                val input = cancellationInput(CancellationPenaltyType.NIGHTS, nights = 1)
                assertFailsWith<IllegalArgumentException> {
                    core.rateCatalog.updateCancellationPolicy(POLICY, " ", input)
                }
            }
            assertEquals(0, requests.size)
        }

    @Test
    fun deactivateAndReactivateUseThePolicyPaths() =
        runTest {
            core { json(if (it.url.encodedPath.contains("cancellation")) cancellation else guarantee) }.use { core ->
                core.rateCatalog.deactivateCancellationPolicy(POLICY)
                core.rateCatalog.reactivateCancellationPolicy(POLICY)
                core.rateCatalog.deactivateGuaranteePolicy(GUARANTEE)
                core.rateCatalog.reactivateGuaranteePolicy(GUARANTEE)
            }
            assertEquals(
                listOf(
                    "/api/v1/cancellation-policies/$POLICY/deactivate",
                    "/api/v1/cancellation-policies/$POLICY/reactivate",
                    "/api/v1/guarantee-policies/$GUARANTEE/deactivate",
                    "/api/v1/guarantee-policies/$GUARANTEE/reactivate",
                ),
                requests.map { it.url.encodedPath },
            )
        }

    private val packageJson =
        """{"active":true,"code":"CAFE","createdAt":"$STAMP","id":"$PACKAGE","includedInRate":false,"name":"Café",
        "postingRhythm":"DAILY","price":"35.00","pricing":"PER_NIGHT","transactionCodeId":"$CODE",
        "updatedAt":"$STAMP"}"""

    private fun packageInput(
        price: BigDecimal = BigDecimal("35.00"),
        included: Boolean = false,
    ) = PackageInput(
        "CAFE",
        "Café",
        price,
        PackagePricing.PER_NIGHT,
        PackagePostingRhythm.DAILY,
        included,
        CODE,
    )

    @Test
    fun createPackageSendsIncludedInRateExplicitly() =
        runTest {
            core { versioned(packageJson) }.use { core ->
                core.rateCatalog.createPackage(packageInput(included = false))
                assertEquals(HttpMethod.Post, requests.last().method)
                assertEquals("/api/v1/packages", requests.last().url.encodedPath)
                val keys =
                    setOf("code", "name", "price", "pricing", "postingRhythm", "includedInRate", "transactionCodeId")
                assertEquals(keys, lastBody().keys)
                assertEquals("false", lastBody().getValue("includedInRate").jsonPrimitive.content)
                assertEquals(CODE, lastBody().getValue("transactionCodeId").jsonPrimitive.content)
                core.rateCatalog.createPackage(packageInput(included = true))
                assertEquals("true", lastBody().getValue("includedInRate").jsonPrimitive.content)
            }
            requests.forEach { assertNull(it.headers["Idempotency-Key"]) }
        }

    @Test
    fun updatePackageSendsIfMatch() =
        runTest {
            core { versioned(packageJson) }.use { core ->
                assertEquals(VERSION, core.rateCatalog.`package`(PACKAGE).etag)
                core.rateCatalog.updatePackage(PACKAGE, "\"3\"", packageInput())
                assertEquals(HttpMethod.Put, requests.last().method)
                assertEquals("/api/v1/packages/$PACKAGE", requests.last().url.encodedPath)
                assertEquals("\"3\"", requests.last().headers[HttpHeaders.IfMatch])
                assertFailsWith<IllegalArgumentException> {
                    core.rateCatalog.updatePackage(PACKAGE, " ", packageInput())
                }
                assertFailsWith<IllegalArgumentException> { core.rateCatalog.deactivatePackage("x") }
            }
        }

    @Test
    fun priceGoesWithTwoDecimals() =
        runTest {
            core { versioned(packageJson) }.use { core ->
                core.rateCatalog.createPackage(packageInput(price = BigDecimal("35")))
                assertEquals("35.00", lastBody().getValue("price").jsonPrimitive.content)
                core.rateCatalog.createPackage(packageInput(price = BigDecimal("1234.5")))
                assertEquals("1234.50", lastBody().getValue("price").jsonPrimitive.content)
            }
        }

    @Test
    fun deactivateAndReactivateUseThePackagePaths() =
        runTest {
            core { json(packageJson) }.use { core ->
                core.rateCatalog.deactivatePackage(PACKAGE)
                core.rateCatalog.reactivatePackage(PACKAGE)
            }
            assertEquals(
                listOf("/api/v1/packages/$PACKAGE/deactivate", "/api/v1/packages/$PACKAGE/reactivate"),
                requests.map { it.url.encodedPath },
            )
        }
}
