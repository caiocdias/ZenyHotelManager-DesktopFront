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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ID_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val ID_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val TYPE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val POLICY_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val GUARANTEE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f02"
private const val PACKAGE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8ba001"
private const val ETAG = "\"7\""
private const val STAMP = "2026-11-12T10:00:00Z"

/** A fachada do cadastro de tarifas (temporadas, planos, derivação, políticas e pacotes) contra o `MockEngine`. */
class RateRegistryFacadeTest {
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

    private fun season(
        id: String = ID_1,
        active: Boolean = true,
    ) =
        """{"active":$active,"createdAt":"$STAMP","endsOn":"2026-12-31","id":"$id","name":"Alta","startsOn":"2026-12-01",
        "updatedAt":"$STAMP"}"""

    private fun plan(
        id: String = ID_1,
        active: Boolean = true,
    ) = """{"active":$active,"cancellationPolicyId":"$POLICY_ID","category":"NORMAL","channels":["DIRECT"],"code":"BAR",
        "createdAt":"$STAMP","guaranteePolicyId":"$GUARANTEE_ID","id":"$id","mealPlan":"BREAKFAST","name":"Padrão",
        "packageIds":["$PACKAGE_ID"],"roomTypeIds":["$TYPE_ID"],"updatedAt":"$STAMP"}"""

    private val cancellationPolicy =
        """{"active":true,"createdAt":"$STAMP","deadlineHours":24,"id":"$POLICY_ID","name":"Flexível",
        "penaltyType":"NIGHTS","penaltyNights":1,"updatedAt":"$STAMP"}"""

    private val guaranteePolicy =
        """{"active":true,"createdAt":"$STAMP","id":"$GUARANTEE_ID","name":"Sem garantia","type":"NONE",
        "updatedAt":"$STAMP"}"""

    private val pack =
        """{"active":true,"code":"CAFE","createdAt":"$STAMP","id":"$PACKAGE_ID","includedInRate":true,"name":"Café",
        "postingRhythm":"DAILY","price":"0.00","pricing":"PER_PERSON_PER_NIGHT",
        "transactionCodeId":"0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bb001","updatedAt":"$STAMP"}"""

    private fun page(
        items: List<String>,
        next: String?,
    ) = """{"items":[${items.joinToString(",")}]${next?.let { ""","nextCursor":"$it"""" }.orEmpty()}}"""

    private fun MockRequestHandleScope.versioned(
        body: String,
        etag: String? = ETAG,
    ): HttpResponseData =
        if (etag == null) json(body, HttpStatusCode.OK) else json(body, HttpStatusCode.OK, HttpHeaders.ETag to etag)

    private fun lastBody(): JsonObject = Json.parseToJsonElement(bodies.last()).jsonObject

    private fun planInput(
        description: String? = null,
        packages: List<String> = listOf(PACKAGE_ID),
    ) = RatePlanInput(
        code = "BAR",
        name = "Padrão",
        description = description,
        category = "NORMAL",
        channels = listOf("DIRECT", "OTA"),
        mealPlan = "BREAKFAST",
        roomTypeIds = listOf(TYPE_ID),
        cancellationPolicyId = POLICY_ID,
        guaranteePolicyId = GUARANTEE_ID,
        packageIds = packages,
    )

    private val seasonInput = SeasonInput("Alta", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))

    @Test
    fun listsReadEveryPageWithActiveAndInactive() =
        runTest {
            core { request ->
                val cursor = request.url.parameters["cursor"]
                val path = request.url.encodedPath
                val item =
                    when {
                        path.endsWith("/seasons") -> season()
                        path.endsWith("/rate-plans") -> plan()
                        path.endsWith("/cancellation-policies") -> cancellationPolicy
                        path.endsWith("/guarantee-policies") -> guaranteePolicy
                        else -> pack
                    }
                json(page(listOf(item), if (cursor == null) "c2" else null))
            }.use { core ->
                assertEquals(2, core.rateRegistry.seasons().size)
                assertEquals(2, core.rateRegistry.ratePlans().size)
                assertEquals(2, core.rateRegistry.cancellationPolicies().size)
                assertEquals(2, core.rateRegistry.guaranteePolicies().size)
                assertEquals(2, core.rateRegistry.packages().size)
            }
            assertEquals(10, requests.size)
            requests.forEach {
                assertEquals("200", it.url.parameters["limit"])
                assertNull(it.url.parameters["active"], "sem filtro: ativos e inativos")
            }
        }

    @Test
    fun readOneCarriesTheEtagAndNoEtagIsIncompatible() =
        runTest {
            core { request -> versioned(if (request.url.encodedPath.contains("/seasons/")) season() else plan()) }
                .use { core ->
                    assertEquals(ETAG, core.rateRegistry.season(ID_1).etag)
                    assertEquals(ETAG, core.rateRegistry.ratePlan(ID_1).etag)
                }
            core { versioned(season(), etag = null) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.rateRegistry.season(ID_1) }
            }
        }

    @Test
    fun createSeasonSendsIsoDatesWithoutIdempotencyKey() =
        runTest {
            core { versioned(season()) }.use { core ->
                assertEquals(ETAG, core.rateRegistry.createSeason(seasonInput).etag)
            }
            val request = requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertNull(request.headers["Idempotency-Key"])
            val body = lastBody()
            assertEquals(setOf("name", "startsOn", "endsOn"), body.keys)
            assertEquals("2026-12-01", body.getValue("startsOn").jsonPrimitive.content)
            assertEquals("2026-12-31", body.getValue("endsOn").jsonPrimitive.content)
        }

    @Test
    fun updateSeasonSendsIfMatchAndReturnsTheNewVersion() =
        runTest {
            core { versioned(season(), etag = "\"8\"") }.use { core ->
                assertEquals("\"8\"", core.rateRegistry.updateSeason(ID_1, ETAG, seasonInput).etag)
            }
            val request = requests.single()
            assertEquals(HttpMethod.Put, request.method)
            assertEquals(ETAG, request.headers[HttpHeaders.IfMatch])
            assertTrue(request.url.encodedPath.endsWith("/seasons/$ID_1"))
        }

    @Test
    fun deactivateAndReactivateReturnTheNewState() =
        runTest {
            core { request ->
                val on = request.url.encodedPath.endsWith("/reactivate")
                json(if (request.url.encodedPath.contains("/seasons/")) season(active = on) else plan(active = on))
            }.use { core ->
                assertEquals(false, core.rateRegistry.deactivateSeason(ID_1).active)
                assertEquals(true, core.rateRegistry.reactivateSeason(ID_1).active)
                assertEquals(false, core.rateRegistry.deactivateRatePlan(ID_1).active)
                assertEquals(true, core.rateRegistry.reactivateRatePlan(ID_1).active)
            }
            assertEquals(
                listOf("deactivate", "reactivate", "deactivate", "reactivate"),
                requests.map { it.url.encodedPath.substringAfterLast('/') },
            )
        }

    @Test
    fun createRatePlanSendsCategoryNullDescriptionAndPackageIds() =
        runTest {
            core { versioned(plan()) }.use { core ->
                core.rateRegistry.createRatePlan(planInput(packages = emptyList()))
            }
            assertNull(requests.single().headers["Idempotency-Key"])
            val body = lastBody()
            assertEquals(
                setOf(
                    "code",
                    "name",
                    "description",
                    "category",
                    "channels",
                    "mealPlan",
                    "roomTypeIds",
                    "cancellationPolicyId",
                    "guaranteePolicyId",
                    "packageIds",
                ),
                body.keys,
            )
            assertEquals(JsonNull, body.getValue("description"))
            assertEquals(0, body.getValue("packageIds").jsonArray.size)
            assertEquals("NORMAL", body.getValue("category").jsonPrimitive.content)
            assertEquals(listOf("DIRECT", "OTA"), body.getValue("channels").jsonArray.map { it.jsonPrimitive.content })
        }

    @Test
    fun updateRatePlanIgnoresCategoryAndSendsEveryField() =
        runTest {
            core { versioned(plan(), etag = "\"8\"") }.use { core ->
                core.rateRegistry.updateRatePlan(ID_1, ETAG, planInput(description = "Tarifa base"))
            }
            val request = requests.single()
            assertEquals(HttpMethod.Put, request.method)
            assertEquals(ETAG, request.headers[HttpHeaders.IfMatch])
            val body = lastBody()
            assertEquals(
                setOf(
                    "code",
                    "name",
                    "description",
                    "channels",
                    "mealPlan",
                    "roomTypeIds",
                    "cancellationPolicyId",
                    "guaranteePolicyId",
                    "packageIds",
                ),
                body.keys,
            )
            assertEquals("Tarifa base", body.getValue("description").jsonPrimitive.content)
            assertEquals(listOf(PACKAGE_ID), body.getValue("packageIds").jsonArray.map { it.jsonPrimitive.content })
        }

    @Test
    fun updateRatePlanWithNullDescriptionSendsExplicitNull() =
        runTest {
            core { versioned(plan(), etag = "\"8\"") }.use { core ->
                core.rateRegistry.updateRatePlan(ID_1, ETAG, planInput(description = null))
            }
            val body = lastBody()
            assertTrue("description" in body.keys, "o campo vai, não é omitido")
            assertEquals(JsonNull, body.getValue("description"))
        }

    @Test
    fun setDerivationSendsPercentWithIfMatchAndTheTokenOnRepeat() =
        runTest {
            val problem =
                """{"code":"APPROVAL_REQUIRED","detail":"d","action":"rates.plan.derivation",
                "permission":"rates.prices.override","resourceRef":"rates.plan:$ID_1"}"""
            core { request ->
                if (request.headers["X-Approval-Token"] == null) {
                    json(problem, HttpStatusCode.Forbidden)
                } else {
                    json(plan())
                }
            }.use { core ->
                val action = core.rateRegistry.setDerivation(ID_1, ETAG, DerivationInput.Percent(ID_2, "-10.5"))
                assertFailsWith<ApiError.ApprovalRequired> { action.run(null) }
                action.run("tok")
            }
            assertEquals(2, requests.size)
            requests.forEach {
                assertEquals(HttpMethod.Put, it.method)
                assertTrue(it.url.encodedPath.endsWith("/rate-plans/$ID_1/derivation"))
                assertEquals(ETAG, it.headers[HttpHeaders.IfMatch])
                assertNull(it.headers["Idempotency-Key"])
            }
            assertEquals("tok", requests[1].headers["X-Approval-Token"])
            val body = lastBody()
            assertEquals("PERCENT", body.getValue("type").jsonPrimitive.content)
            assertEquals(ID_2, body.getValue("basePlanId").jsonPrimitive.content)
            assertEquals("-10.5", body.getValue("percent").jsonPrimitive.content)
        }

    @Test
    fun setDerivationAmountAndRemoveDerivation() =
        runTest {
            core { json(plan()) }.use { core ->
                core.rateRegistry.setDerivation(ID_1, ETAG, DerivationInput.Amount(ID_2, "-20.00", true)).run(null)
                val body = lastBody()
                assertEquals("AMOUNT", body.getValue("type").jsonPrimitive.content)
                assertEquals("-20.00", body.getValue("amount").jsonPrimitive.content)
                assertEquals(
                    true,
                    body
                        .getValue("perPerson")
                        .jsonPrimitive.content
                        .toBoolean(),
                )
                core.rateRegistry.removeDerivation(ID_1, ETAG).run(null)
            }
            val remove = requests.last()
            assertEquals(HttpMethod.Post, remove.method)
            assertTrue(remove.url.encodedPath.endsWith("/rate-plans/$ID_1/derivation/remove"))
            assertEquals(ETAG, remove.headers[HttpHeaders.IfMatch])
        }

    @Test
    fun nonUuidAndBlankEtagFailBeforeTheNetwork() =
        runTest {
            core { json(season()) }.use { core ->
                assertFailsWith<IllegalArgumentException> { core.rateRegistry.season("nao-e-uuid") }
                assertFailsWith<IllegalArgumentException> { core.rateRegistry.updateSeason("x", ETAG, seasonInput) }
                assertFailsWith<IllegalArgumentException> { core.rateRegistry.updateSeason(ID_1, " ", seasonInput) }
                assertFailsWith<IllegalArgumentException> { core.rateRegistry.removeDerivation("x", ETAG) }
                assertFailsWith<IllegalArgumentException> { core.rateRegistry.deactivateRatePlan("x") }
            }
            assertTrue(requests.isEmpty())
        }
}
