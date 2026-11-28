package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.cli.Secret
import com.zeny.desktop.seed.load.ApplicabilityWrite
import com.zeny.desktop.seed.load.CashPointLoad
import com.zeny.desktop.seed.load.ChecklistItemLoad
import com.zeny.desktop.seed.load.ChecklistSectionLoad
import com.zeny.desktop.seed.load.ChoiceOptionLoad
import com.zeny.desktop.seed.load.CleaningTypeWrite
import com.zeny.desktop.seed.load.CreditFound
import com.zeny.desktop.seed.load.EmployeeWrite
import com.zeny.desktop.seed.load.GrantLoad
import com.zeny.desktop.seed.load.LimitFound
import com.zeny.desktop.seed.load.LimitLoad
import com.zeny.desktop.seed.load.PermissionFound
import com.zeny.desktop.seed.load.RoleLoad
import com.zeny.desktop.seed.load.TemplateWrite
import com.zeny.desktop.seed.load.TransactionCodeLoad
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

private const val TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
private const val ROOM_TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e02"
private const val TEMPLATE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e03"
private const val ROLE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e04"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e05"
private const val DEPARTMENT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e06"
private const val EMPLOYEE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e07"
private const val CASH_POINT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e08"
private const val CODE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e09"
private const val AT = "2026-11-28T10:00:00Z"

/** Valores de teste, fictícios. */
private const val TEST_PASSWORD = "provisoria-de-teste-3"
private const val TEST_PIN = "9876"

/** A porta da carga sobre o `sdk`, com o `MockEngine`: corpo do `PUT`, `If-Match`, listagens com inativos. */
class SdkLoadGatewayTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()
    private val bodies = CopyOnWriteArrayList<String>()

    private fun gateway(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        SdkLoadGateway(
            SeedCore(
                SERVER_A,
                MockEngine { request ->
                    requests += request
                    bodies += request.body.toByteArray().decodeToString()
                    handler(request)
                },
            ),
        )

    private fun MockRequestHandleScope.json(
        body: String,
        etag: String? = null,
    ): HttpResponseData {
        val headers =
            listOfNotNull(
                HttpHeaders.ContentType to listOf("application/json"),
                etag?.let {
                    HttpHeaders.ETag to
                        listOf(it)
                },
            )
        return respond(body, HttpStatusCode.OK, headersOf(*headers.toTypedArray()))
    }

    private fun type(active: Boolean = true) =
        """{"active":$active,"code":"CHECKOUT","createdAt":"2026-11-26T10:00:00Z",
        "credits":[{"credits":3,"roomTypeId":"$ROOM_TYPE"}],"defaultPriority":2,"id":"$TYPE","key":"CHECKOUT",
        "missingCreditRoomTypeIds":[],"name":"Limpeza de saída","requiresInspection":false,
        "updatedAt":"2026-11-26T10:00:00Z"}"""

    @Test
    fun cleaningTypesListAllPagesWithInactiveOnes() =
        runTest {
            val found =
                gateway { request ->
                    if (request.url.parameters["cursor"] == null) {
                        json("""{"items":[${type()}],"nextCursor":"p2"}""")
                    } else {
                        json("""{"items":[${type(active = false)}]}""")
                    }
                }.cleaningTypes()
            assertEquals(listOf(true, false), found.map { it.active })
            assertEquals(listOf(CreditFound(ROOM_TYPE, 3)), found[0].credits)
            assertNull(found[0].checklistTemplateId)
            for (request in requests) {
                assertEquals("/api/v1/cleaning-types", request.url.encodedPath)
                assertNull(request.url.parameters["active"], "lê ativos e inativos")
            }
        }

    @Test
    fun permissionsListTheWholeCatalogWithTheLimitKeys() =
        runTest {
            val permission =
                """{"code":"folio.discount","description":"Desconto","module":"billing","scopes":["OWN","ALL"],
                "sensitive":true,"limits":[{"description":"Teto","key":"maxPercent","unit":"PERCENT"}]}"""
            val found =
                gateway { request ->
                    if (request.url.parameters["cursor"] == null) {
                        json("""{"items":[$permission],"nextCursor":"p2"}""")
                    } else {
                        json("""{"items":[${permission.replace("folio.discount", "frontdesk.read")}]}""")
                    }
                }.permissions()
            assertEquals(
                listOf(
                    PermissionFound("folio.discount", listOf("maxPercent")),
                    PermissionFound("frontdesk.read", listOf("maxPercent")),
                ),
                found,
            )
            assertEquals(listOf("/api/v1/permissions", "/api/v1/permissions"), requests.map { it.url.encodedPath })
        }

    @Test
    fun cleaningTypeWithoutEtagFails() =
        runTest {
            assertFailsWith<ApiError.IncompatibleResponse> { gateway { json(type()) }.cleaningType(TYPE) }
            assertEquals("\"4\"", gateway { json(type(), etag = "\"4\"") }.cleaningType(TYPE).etag)
        }

    @Test
    fun updateSendsTheWholeBodyWithIfMatchAndAnExplicitNullTemplate() =
        runTest {
            val write =
                CleaningTypeWrite(
                    code = "CHECKOUT",
                    name = "Limpeza de saída",
                    defaultPriority = 2,
                    requiresInspection = false,
                    linenChangeEveryNights = null,
                    checklistTemplateId = null,
                    credits = listOf(CreditFound(ROOM_TYPE, 4)),
                )
            gateway { json(type(), etag = "\"5\"") }.updateCleaningType(TYPE, "\"4\"", write)
            val request = requests.single()
            assertEquals(HttpMethod.Put, request.method)
            assertEquals("/api/v1/cleaning-types/$TYPE", request.url.encodedPath)
            assertEquals("\"4\"", request.headers[HttpHeaders.IfMatch])
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals(JsonNull, body["checklistTemplateId"], "o vínculo lido vai explícito, nunca \"\"")
            assertEquals(JsonNull, body["linenChangeEveryNights"])
            assertEquals("CHECKOUT", body["code"]!!.jsonPrimitive.content)
            assertNull(body["key"], "a key do servidor não vai no corpo")
            val credit = body["credits"]!!.jsonArray.single().jsonObject
            assertEquals(ROOM_TYPE, credit["roomTypeId"]!!.jsonPrimitive.content)
            assertEquals("4", credit["credits"]!!.jsonPrimitive.content)
        }

    @Test
    fun createTemplateSendsContextApplicabilityAndItems() =
        runTest {
            val template =
                """{"active":true,"applicability":[],"context":"HOUSEKEEPING","createdAt":"2026-11-26T10:00:00Z",
                "hasUnpublishedChanges":true,"id":"$TEMPLATE","name":"Saída","sections":[],
                "updatedAt":"2026-11-26T10:00:00Z"}"""
            val write =
                TemplateWrite(
                    name = "Saída",
                    context = "HOUSEKEEPING",
                    applicability = listOf(ApplicabilityWrite(listOf(ROOM_TYPE), listOf(TYPE), emptyList())),
                    sections =
                        listOf(
                            ChecklistSectionLoad(
                                "Banheiro",
                                listOf(
                                    ChecklistItemLoad("towels", "Toalhas", "CHECK", true, null, emptyList()),
                                    ChecklistItemLoad(
                                        "state",
                                        "Estado",
                                        "SINGLE_CHOICE",
                                        false,
                                        null,
                                        listOf(ChoiceOptionLoad("ok", "Bom"), ChoiceOptionLoad("bad", "Ruim")),
                                    ),
                                ),
                            ),
                        ),
                )
            val draft = gateway { json(template, etag = "\"0\"") }.createChecklistTemplate(write)
            assertEquals(TEMPLATE, draft.id)
            assertEquals("\"0\"", draft.etag)
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals("HOUSEKEEPING", body["context"]!!.jsonPrimitive.content)
            val rule = body["applicability"]!!.jsonArray.single().jsonObject
            assertEquals(listOf(ROOM_TYPE), rule["roomTypeIds"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals(listOf(TYPE), rule["cleaningTypeIds"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals(0, rule["assetIds"]!!.jsonArray.size)
            val items =
                body["sections"]!!
                    .jsonArray
                    .single()
                    .jsonObject["items"]!!
                    .jsonArray
                    .map { it.jsonObject }
            assertEquals(listOf("CHECK", "SINGLE_CHOICE"), items.map { it["type"]!!.jsonPrimitive.content })
            assertEquals(2, items[1]["options"]!!.jsonArray.size)
        }

    private fun role(active: Boolean = true) =
        """{"active":$active,"createdAt":"$AT","customized":false,"description":"Equipe","id":"$ROLE",
        "name":"Governança","systemRole":false,"updatedAt":"$AT","grants":[{"permission":"folio.discount",
        "scope":"OWN","limits":[{"key":"maxPercent","max":"10.50","unlimited":false},
        {"key":"maxAmount","unlimited":true}]}]}"""

    private val employee =
        """{"active":false,"createdAt":"$AT","departmentId":"$DEPARTMENT","id":"$EMPLOYEE","name":"Pessoa Exemplo",
        "position":"Camareira","updatedAt":"$AT","userId":"$USER"}"""

    private val cashPoint =
        """{"active":false,"blindClose":true,"createdAt":"$AT","id":"$CASH_POINT","name":"Recepção","updatedAt":"$AT"}"""

    private val code =
        """{"active":false,"code":"FRIGOBAR","createdAt":"$AT","id":"$CODE","kind":"CHARGE","name":"Frigobar",
        "passThrough":false,"revenueGroup":"FOOD_BEVERAGE","serviceChargeApplies":true,"serviceChargeRate":"12.5",
        "updatedAt":"$AT"}"""

    private val user =
        """{"active":false,"administrator":false,"createdAt":"$AT","hasPin":true,"id":"$USER",
        "login":"pessoa.exemplo","name":"Pessoa Exemplo","passwordChangeRequired":true,"roles":[],"updatedAt":"$AT"}"""

    @Test
    fun accessAndFinanceListingsReadInactiveOnesWithoutTheActiveFilter() =
        runTest {
            val gateway =
                gateway { request ->
                    when (request.url.encodedPath) {
                        "/api/v1/roles" -> json("""{"items":[${role(active = false)}]}""")
                        "/api/v1/users" -> json("""{"items":[$user]}""")
                        "/api/v1/employees" -> json("""{"items":[$employee]}""")
                        "/api/v1/cash-points" -> json("""{"items":[$cashPoint]}""")
                        else -> json("""{"items":[$code]}""")
                    }
                }
            val role = gateway.roles().single()
            assertFalse(role.active)
            assertEquals(
                listOf(LimitFound("maxPercent", BigDecimal("10.50"), false), LimitFound("maxAmount", null, true)),
                role.grants.single().limits,
            )
            assertEquals(listOf(USER to false), gateway.users().map { it.id to it.active })
            val found = gateway.employees().single()
            assertEquals(listOf(DEPARTMENT, USER), listOf(found.departmentId, found.userId))
            assertEquals(listOf(true to false), gateway.cashPoints().map { it.blindClose to it.active })
            val transactionCode = gateway.transactionCodes().single()
            assertEquals(BigDecimal("12.5"), transactionCode.serviceChargeRate)
            assertEquals(listOf("CHARGE", "FOOD_BEVERAGE"), listOf(transactionCode.kind, transactionCode.revenueGroup))
            assertEquals(
                listOf(
                    "/api/v1/roles",
                    "/api/v1/users",
                    "/api/v1/employees",
                    "/api/v1/cash-points",
                    "/api/v1/transaction-codes",
                ),
                requests.map { it.url.encodedPath },
            )
            for (request in requests) assertNull(request.url.parameters["active"], "lê ativos e inativos")
        }

    @Test
    fun createRoleSendsEachGrantWithItsLimitsAlwaysExplicit() =
        runTest {
            val load =
                RoleLoad(
                    "Governança",
                    "Equipe",
                    listOf(
                        GrantLoad("housekeeping.tasks.read", "ALL", emptyList()),
                        GrantLoad(
                            "folio.discount",
                            "OWN",
                            listOf(
                                LimitLoad("maxPercent", BigDecimal("10.5"), false),
                                LimitLoad("maxAmount", null, true),
                            ),
                        ),
                    ),
                    "$.roles[0]",
                )
            assertEquals(ROLE, gateway { json(role()) }.createRole(load))
            assertEquals(HttpMethod.Post, requests.single().method)
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals("Governança", body["name"]!!.jsonPrimitive.content)
            assertEquals("Equipe", body["description"]!!.jsonPrimitive.content)
            val grants = body["grants"]!!.jsonArray.map { it.jsonObject }
            assertEquals(0, grants[0]["limits"]!!.jsonArray.size, "a lista vazia vai explícita")
            assertEquals("ALL", grants[0]["scope"]!!.jsonPrimitive.content)
            val (percent, amount) = grants[1]["limits"]!!.jsonArray.map { it.jsonObject }
            assertEquals("10.5", percent["max"]!!.jsonPrimitive.content)
            assertEquals("false", percent["unlimited"]!!.jsonPrimitive.content)
            assertEquals(JsonNull, amount["max"])
            assertEquals("true", amount["unlimited"]!!.jsonPrimitive.content)
        }

    @Test
    fun createUserSendsTheSecretsOnlyInTheBodyAndRedactsTheErrors() =
        runTest {
            gateway {
                json(user)
            }.createUser("pessoa.exemplo", "Pessoa Exemplo", Secret(TEST_PASSWORD), Secret(TEST_PIN), listOf(ROLE))
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals(TEST_PASSWORD, body["password"]!!.jsonPrimitive.content)
            assertEquals(TEST_PIN, body["pin"]!!.jsonPrimitive.content)
            assertEquals(listOf(ROLE), body["roleIds"]!!.jsonArray.map { it.jsonPrimitive.content })
            val problem =
                """{"status":409,"code":"LOGIN_ALREADY_IN_USE","detail":"recebido $TEST_PASSWORD e $TEST_PIN"}"""
            val error =
                assertFailsWith<ApiError.Problem> {
                    gateway {
                        respond(
                            problem,
                            HttpStatusCode.Conflict,
                            headersOf(HttpHeaders.ContentType, "application/problem+json"),
                        )
                    }.createUser(
                        "pessoa.exemplo",
                        "Pessoa Exemplo",
                        Secret(TEST_PASSWORD),
                        Secret(TEST_PIN),
                        emptyList(),
                    )
                }
            assertFalse(error.detail.orEmpty().contains(TEST_PASSWORD) || error.detail.orEmpty().contains(TEST_PIN))
        }

    @Test
    fun createEmployeeCashPointAndTransactionCodeSendTheFieldsWithDefaultsExplicit() =
        runTest {
            val gateway =
                gateway { request ->
                    when (request.url.encodedPath) {
                        "/api/v1/employees" -> json(employee)
                        "/api/v1/cash-points" -> json(cashPoint)
                        else -> json(code)
                    }
                }
            gateway.createEmployee(
                EmployeeWrite(DEPARTMENT, "Pessoa Exemplo", "Camareira", null, "+55 11 0000-0000", USER),
            )
            gateway.createCashPoint(CashPointLoad("Recepção", blindClose = false, "$.cashPoints[0]"))
            gateway.createTransactionCode(
                TransactionCodeLoad("MULTA", "Multa", "PENALTY", "FEES", false, null, null, "$.transactionCodes[0]"),
            )
            gateway.createTransactionCode(
                TransactionCodeLoad(
                    "FRIGOBAR",
                    "Frigobar",
                    "CHARGE",
                    "FOOD_BEVERAGE",
                    true,
                    BigDecimal("12.5"),
                    "Consumo",
                    "$.transactionCodes[1]",
                ),
            )
            val sent = bodies.map { Json.parseToJsonElement(it).jsonObject }
            val employeeBody = sent[0]
            val cashPointBody = sent[1]
            val penalty = sent[2]
            val charge = sent[3]
            assertEquals(DEPARTMENT, employeeBody["departmentId"]!!.jsonPrimitive.content)
            assertEquals(USER, employeeBody["userId"]!!.jsonPrimitive.content)
            assertEquals("+55 11 0000-0000", employeeBody["phone"]!!.jsonPrimitive.content)
            assertEquals("false", cashPointBody["blindClose"]!!.jsonPrimitive.content, "o padrão vai explícito")
            assertEquals("false", penalty["serviceChargeApplies"]!!.jsonPrimitive.content)
            assertEquals(JsonNull, penalty["serviceChargeRate"])
            assertEquals(JsonNull, penalty["fiscalClassification"])
            assertEquals("PENALTY", penalty["kind"]!!.jsonPrimitive.content)
            assertEquals("12.5", charge["serviceChargeRate"]!!.jsonPrimitive.content)
            assertEquals("Consumo", charge["fiscalClassification"]!!.jsonPrimitive.content)
        }
}
