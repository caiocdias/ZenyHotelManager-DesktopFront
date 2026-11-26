package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.types.Money
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val ETAG = "\"3\""
private const val NEW_ETAG = "\"4\""
private const val CNPJ = "12345678000199"
private const val LEGAL = "Razão Fictícia de Teste Ltda"
private const val CONTACT = "Contato Fictício"
private const val MAIL = "contato@teste.invalid"
private const val BAD_ID = "segredo-123"

/** Empresas contra o `MockEngine`, pelo `ZenyCore` real; só dados fictícios. */
class CompaniesFacadeTest {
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

    private fun company(
        active: Boolean = true,
        withAddress: Boolean = true,
    ): String {
        val address =
            if (withAddress) {
                ""","address":{"city":"Cidade","district":"Bairro","ibgeCityCode":"3550308","number":"10",
                "postalCode":"01001000","state":"SP","street":"Rua Fictícia"}"""
            } else {
                ""
            }
        return """{"active":$active,"cnpj":"$CNPJ","contactName":"$CONTACT","createdAt":"2026-11-01T10:00:00Z",
            "email":"$MAIL","id":"$ID","legalName":"$LEGAL","tradeName":"Fantasia",
            "updatedAt":"2026-11-01T10:00:00Z"$address}"""
    }

    private fun edit(
        cnpj: String = "12.345.678/0001-99",
        legalName: String = LEGAL,
        creditLimit: Money? = Money.parse("1500.5"),
    ) = CompanyEdit(
        legalName = legalName,
        tradeName = "  ",
        cnpj = cnpj,
        stateRegistration = null,
        municipalRegistration = "123",
        email = MAIL,
        billingEmail = "",
        phone = null,
        contactName = CONTACT,
        creditLimit = creditLimit,
    )

    private suspend fun bodyOf(request: HttpRequestData): JsonObject =
        Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject

    private suspend fun readVersion(withAddress: Boolean = true): CompanyVersion {
        val version =
            core { json(company(withAddress = withAddress), HttpStatusCode.OK, "ETag" to ETAG) }
                .use { it.companies.profile(ID) }
        requests.clear()
        return version
    }

    @Test
    fun searchSendsTheFilters() =
        runTest {
            val page = """{"items":[${company()}],"nextCursor":"  "}"""
            core { json(page) }.use { core ->
                val result = core.companies.search("  ${"a".repeat(250)}  ", " 12.345.678/0001-aa ", false, "c-1")
                assertNull(result.nextCursor)
                assertEquals(1, result.items.size)
            }
            val query = requests.single().url.parameters
            assertEquals("a".repeat(200), query["name"])
            assertEquals("123456780001AA", query["cnpj"])
            assertEquals("false", query["active"])
            assertEquals("c-1", query["cursor"])
            requests.clear()
            core { json(page) }.use { core ->
                core.companies.search("a", "", null, null)
                core.companies.search("ab", null, true, null)
            }
            val (first, second) = requests.map { it.url.parameters }
            assertFalse(first.contains("name"))
            assertFalse(first.contains("cnpj"))
            assertFalse(first.contains("active"))
            assertEquals("ab", second["name"])
            assertEquals("true", second["active"])
        }

    @Test
    fun companyReturnsAnInactiveCompanyAsInactive() =
        runTest {
            core { json(company(active = false)) }.use { core ->
                assertFalse(core.companies.company(ID).active)
            }
            core { json("""{"items":[${company(active = false)}]}""") }.use { core ->
                val page = core.companies.activeCompanyPage(null, null)
                assertFalse(page.items.single().active)
            }
            assertTrue(CompanyChoice("a", "b").active)
        }

    @Test
    fun companyChoiceToStringHidesTheName() {
        val text = CompanyChoice(ID, "Maria da Silva MEI").toString()
        assertFalse("Maria" in text)
        assertFalse("Silva" in text)
    }

    @Test
    fun profileReturnsTheCompanyWithEtag() =
        runTest {
            val version = readVersion()
            assertEquals(ETAG, version.etag)
            assertEquals(LEGAL, version.company.legalName)
            core { json(company()) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.companies.profile(ID) }
            }
            core { json("""{"code":"COMPANY_NOT_FOUND","detail":"d"}""", HttpStatusCode.NotFound) }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.companies.profile(ID) }
                assertEquals("COMPANY_NOT_FOUND", error.code)
            }
        }

    @Test
    fun createSendsEveryFieldExplicitly() =
        runTest {
            core { json(company(), HttpStatusCode.Created, "ETag" to ETAG) }.use { core ->
                val version = core.companies.create(edit())
                assertEquals(ETAG, version.etag)
            }
            val request = requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/companies", request.url.encodedPath)
            assertFalse(request.headers.contains("Idempotency-Key"))
            val body = bodyOf(request)
            assertEquals(
                setOf(
                    "cnpj",
                    "legalName",
                    "tradeName",
                    "stateRegistration",
                    "municipalRegistration",
                    "email",
                    "billingEmail",
                    "phone",
                    "contactName",
                    "creditLimit",
                    "address",
                ),
                body.keys,
            )
            assertEquals(CNPJ, body.getValue("cnpj").jsonPrimitive.content)
            assertEquals(LEGAL, body.getValue("legalName").jsonPrimitive.content)
            assertEquals(JsonNull, body.getValue("tradeName"))
            assertEquals(JsonNull, body.getValue("stateRegistration"))
            assertEquals(JsonNull, body.getValue("billingEmail"))
            assertEquals(JsonNull, body.getValue("phone"))
            assertEquals(JsonNull, body.getValue("address"))
            assertEquals("123", body.getValue("municipalRegistration").jsonPrimitive.content)
            assertEquals("1500.5", body.getValue("creditLimit").jsonPrimitive.content)
        }

    @Test
    fun createUppercasesCnpjAndSendsNullCreditLimit() =
        runTest {
            core { json(company(), HttpStatusCode.Created, "ETag" to ETAG) }.use { core ->
                core.companies.create(edit(cnpj = "12.abc.345/0001-99", creditLimit = null))
            }
            val body = bodyOf(requests.single())
            assertEquals("12ABC345000199", body.getValue("cnpj").jsonPrimitive.content)
            assertEquals(JsonNull, body.getValue("creditLimit"))
        }

    @Test
    fun updateSendsIfMatchAndKeepsTheReadAddress() =
        runTest {
            val current = readVersion()
            core { json(company(), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use { core ->
                assertEquals(NEW_ETAG, core.companies.update(current, edit()).etag)
            }
            val request = requests.single()
            assertEquals(HttpMethod.Put, request.method)
            assertEquals("/api/v1/companies/$ID", request.url.encodedPath)
            assertEquals(ETAG, request.headers["If-Match"])
            val address = bodyOf(request).getValue("address").jsonObject
            assertEquals("Rua Fictícia", address.getValue("street").jsonPrimitive.content)
            assertEquals("SP", address.getValue("state").jsonPrimitive.content)

            val noAddress = readVersion(withAddress = false)
            core { json(company(), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use { core ->
                core.companies.update(noAddress, edit())
            }
            assertEquals(JsonNull, bodyOf(requests.single()).getValue("address"))
        }

    @Test
    fun updateTypedPreconditionErrorsAndMissingEtag() =
        runTest {
            val current = readVersion()
            val failed = """{"code":"PRECONDITION_FAILED","detail":"d"}"""
            core { json(failed, HttpStatusCode.PreconditionFailed) }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> { core.companies.update(current, edit()) }
            }
            val required = """{"code":"PRECONDITION_REQUIRED","detail":"d"}"""
            core { json(required, HttpStatusCode.PreconditionRequired) }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.companies.update(current, edit()) }
                assertEquals(428, error.status)
            }
            requests.clear()
            core { json(company()) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.companies.update(current, edit()) }
                val blank = CompanyVersion(current.company, " ")
                assertFailsWith<LocalValidationException> { core.companies.update(blank, edit()) }
            }
            assertEquals(1, requests.size)
        }

    @Test
    fun createAndUpdateTypedErrors() =
        runTest {
            val current = readVersion()
            val invalid =
                """{"code":"VALIDATION_FAILED","detail":"d",
                "errors":[{"field":"cnpj","code":"INVALID_FORMAT","message":"m"}]}"""
            core { json(invalid, HttpStatusCode.BadRequest) }.use { core ->
                val created = assertFailsWith<ApiError.Problem> { core.companies.create(edit()) }
                assertEquals("cnpj", created.fieldErrors.single().field)
                assertEquals("INVALID_FORMAT", created.fieldErrors.single().code)
                val updated = assertFailsWith<ApiError.Problem> { core.companies.update(current, edit()) }
                assertEquals("cnpj", updated.fieldErrors.single().field)
            }
            core { json("""{"code":"CNPJ_ALREADY_IN_USE","detail":"d"}""", HttpStatusCode.Conflict) }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.companies.create(edit()) }
                assertEquals("Já existe uma empresa com este CNPJ.", error.userMessage)
            }
        }

    @Test
    fun deactivateAndReactivateReturnTheNewVersion() =
        runTest {
            core { json(company(active = false), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use { core ->
                val version = core.companies.deactivate(ID)
                assertEquals(NEW_ETAG, version.etag)
                assertFalse(version.company.active)
            }
            core { json(company(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                assertEquals(ETAG, core.companies.reactivate(ID).etag)
            }
            val (deactivate, reactivate) = requests
            assertEquals("/api/v1/companies/$ID/deactivate", deactivate.url.encodedPath)
            assertEquals("/api/v1/companies/$ID/reactivate", reactivate.url.encodedPath)
            requests.forEach {
                assertEquals(HttpMethod.Post, it.method)
                assertFalse(it.headers.contains("If-Match"))
                assertFalse(it.headers.contains("Idempotency-Key"))
                assertEquals(0, it.body.toByteArray().size)
            }
        }

    @Test
    fun everyVersionNeedsAnEtag() =
        runTest {
            val current = readVersion()
            core { json(company()) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.companies.create(edit()) }
                assertFailsWith<ApiError.IncompatibleResponse> { core.companies.profile(ID) }
                assertFailsWith<ApiError.IncompatibleResponse> { core.companies.update(current, edit()) }
                assertFailsWith<ApiError.IncompatibleResponse> { core.companies.deactivate(ID) }
                assertFailsWith<ApiError.IncompatibleResponse> { core.companies.reactivate(ID) }
            }
        }

    @Test
    fun localRefusals() =
        runTest {
            val current = readVersion()
            core { json(company()) }.use { core ->
                val errors =
                    listOf(
                        assertFailsWith<LocalValidationException> { core.companies.profile(BAD_ID) },
                        assertFailsWith<LocalValidationException> { core.companies.deactivate(BAD_ID) },
                        assertFailsWith<LocalValidationException> { core.companies.reactivate(BAD_ID) },
                        assertFailsWith<LocalValidationException> { core.companies.create(edit(legalName = "  ")) },
                        assertFailsWith<LocalValidationException> {
                            core.companies.create(edit(cnpj = "1234-SEGREDO"))
                        },
                        assertFailsWith<LocalValidationException> {
                            core.companies.update(current, edit(cnpj = "123"))
                        },
                        assertFailsWith<LocalValidationException> {
                            core.companies.create(edit(creditLimit = Money.parse("-0.01")))
                        },
                    )
                val messages = errors.joinToString(" ") { it.message.orEmpty() }
                listOf(BAD_ID, "SEGREDO", "-0.01", LEGAL).forEach { assertFalse(it in messages) }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun toStringHidesContactData() =
        runTest {
            val texts = listOf(edit().toString(), readVersion().toString())
            texts.forEach { text ->
                listOf(CONTACT, MAIL, LEGAL, CNPJ, "Fantasia").forEach { assertFalse(it in text, text) }
            }
        }
}
