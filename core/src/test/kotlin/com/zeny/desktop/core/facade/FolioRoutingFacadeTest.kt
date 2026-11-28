package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.http.Intent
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
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SOURCE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"
private const val TARGET = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b02"
private const val RULE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b03"
private const val RESERVATION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b04"
private const val COMPANY = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b05"
private const val CODE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b06"
private const val VERSION = "\"3\""
private const val STAMP = "2026-11-12T10:00:00Z"
private const val MAX_CODES = 50

/** A fachada do roteamento da conta contra o `MockEngine`. */
class FolioRoutingFacadeTest {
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

    private val rule =
        """{"active":true,"createdAt":"$STAMP","endsOn":null,"id":"$RULE","revenueGroup":"ROOM",
        "sourceFolioId":"$SOURCE","startsOn":"2026-12-01","targetFolioId":"$TARGET","transactionCodeIds":[],
        "updatedAt":"$STAMP"}"""

    private val folio =
        """{"balance":"0.00","creditLimitExceeded":false,"id":"$TARGET","number":"C-2026-1","openedAt":"$STAMP",
        "openedOn":"2026-12-01",
        "owner":{"id":"$RESERVATION","type":"RESERVATION"},"payerCompanyId":"$COMPANY","status":"OPEN",
        "updatedAt":"$STAMP"}"""

    private fun MockRequestHandleScope.versioned(body: String): HttpResponseData =
        json(body, HttpStatusCode.OK, HttpHeaders.ETag to VERSION)

    private fun lastBody(): JsonObject = Json.parseToJsonElement(bodies.last()).jsonObject

    private fun groupInput(
        criterion: RoutingCriterion = RoutingCriterion.Group(RevenueGroup.ROOM),
        endsOn: LocalDate? = null,
    ) = RoutingRuleInput(SOURCE, TARGET, criterion, LocalDate.of(2026, 12, 1), endsOn)

    @Test
    fun createRuleSendsSourceTargetGroupAndStartExactly() =
        runTest {
            val intent = Intent()
            core { versioned(rule) }.use { core ->
                val created = core.folioRouting.createRule(groupInput(), intent)
                assertEquals(VERSION, created.etag)
                assertEquals(RULE, created.value.id.toString())
            }
            val request = requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/routing-rules", request.url.encodedPath)
            assertEquals(intent.key, request.headers["Idempotency-Key"])
            assertEquals(setOf("sourceFolioId", "targetFolioId", "revenueGroup", "startsOn", "endsOn"), lastBody().keys)
            assertEquals(JsonNull, lastBody().getValue("endsOn"))
            assertEquals(SOURCE, lastBody().getValue("sourceFolioId").jsonPrimitive.content)
            assertEquals(TARGET, lastBody().getValue("targetFolioId").jsonPrimitive.content)
            assertEquals("ROOM", lastBody().getValue("revenueGroup").jsonPrimitive.content)
            assertEquals("2026-12-01", lastBody().getValue("startsOn").jsonPrimitive.content)
        }

    @Test
    fun createRuleByCodesSendsTheCodesAndTheEnd() =
        runTest {
            core { versioned(rule) }.use { core ->
                val input = groupInput(RoutingCriterion.Codes(listOf(CODE)), LocalDate.of(2026, 12, 5))
                core.folioRouting.createRule(input, Intent())
            }
            assertEquals(
                setOf("sourceFolioId", "targetFolioId", "transactionCodeIds", "startsOn", "endsOn"),
                lastBody().keys,
            )
            assertEquals("2026-12-05", lastBody().getValue("endsOn").jsonPrimitive.content)
        }

    @Test
    fun emptyOrTooManyCodesAreRefusedBeforeTheNetwork() =
        runTest {
            core { versioned(rule) }.use { core ->
                assertFailsWith<LocalValidationException> {
                    core.folioRouting.createRule(groupInput(RoutingCriterion.Codes(emptyList())), Intent())
                }
                val many = List(MAX_CODES + 1) { CODE }
                assertFailsWith<LocalValidationException> {
                    core.folioRouting.createRule(groupInput(RoutingCriterion.Codes(many)), Intent())
                }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun updateRuleSendsIfMatchAndNoSource() =
        runTest {
            core { versioned(rule) }.use { core ->
                core.folioRouting.updateRule(RULE, VERSION, groupInput(endsOn = LocalDate.of(2026, 12, 9)))
            }
            val request = requests.single()
            assertEquals(HttpMethod.Put, request.method)
            assertEquals(VERSION, request.headers[HttpHeaders.IfMatch])
            assertNull(request.headers["Idempotency-Key"])
            assertEquals(setOf("targetFolioId", "revenueGroup", "startsOn", "endsOn"), lastBody().keys)
        }

    @Test
    fun deactivateAndReactivateUseTheirEndpoints() =
        runTest {
            core { json(rule, HttpStatusCode.OK) }.use { core ->
                core.folioRouting.deactivateRule(RULE)
                core.folioRouting.reactivateRule(RULE)
            }
            assertEquals(
                listOf("/api/v1/routing-rules/$RULE/deactivate", "/api/v1/routing-rules/$RULE/reactivate"),
                requests.map { it.url.encodedPath },
            )
        }

    @Test
    fun rulesListsTheSourceFolioRulesWithInactiveOnes() =
        runTest {
            core { json("""{"items":[$rule]}""", HttpStatusCode.OK) }.use { core ->
                assertEquals(1, core.folioRouting.rules(SOURCE).size)
            }
            val url = requests.single().url
            assertEquals(SOURCE, url.parameters["sourceFolioId"])
            assertNull(url.parameters["active"])
        }

    @Test
    fun openCompanyFolioSendsReservationOwnerAndPayer() =
        runTest {
            val intent = Intent()
            core { json(folio, HttpStatusCode.Created) }.use { core ->
                val opened = core.folioRouting.openCompanyFolio(RESERVATION, COMPANY, intent)
                assertEquals(TARGET, opened.id.toString())
            }
            val request = requests.single()
            assertEquals("/api/v1/folios", request.url.encodedPath)
            assertEquals(intent.key, request.headers["Idempotency-Key"])
            val owner = lastBody().getValue("owner").jsonObject
            assertEquals("RESERVATION", owner.getValue("type").jsonPrimitive.content)
            assertEquals(RESERVATION, owner.getValue("id").jsonPrimitive.content)
            assertEquals(COMPANY, lastBody().getValue("payerCompanyId").jsonPrimitive.content)
        }
}
