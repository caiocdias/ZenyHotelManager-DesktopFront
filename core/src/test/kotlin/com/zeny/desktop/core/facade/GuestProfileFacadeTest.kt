package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.GuestProfileRequest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val GUEST_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val DOC_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a02"
private const val COMPANY_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a03"
private const val ETAG = "\"v7\""
private const val NEW_ETAG = "\"v8\""
private const val FICTIONAL_NAME = "Fulana Fictícia de Teste"
private const val FICTIONAL_NUMBER = "123.456.789-09"
private const val FICTIONAL_DESCRIPTION = "descrição fictícia de gênero"
private const val ADDRESS =
    """{"city":"Cidade","district":"Bairro","ibgeCityCode":"3550308","number":"10","postalCode":"01001000",
    "state":"SP","street":"Rua Fictícia"}"""

private val EDIT_ADDRESS =
    GuestAddressInput("Rua Nova", "20", "  ", "Centro", "Campinas", "3509502", "SP", "13010-000")

/** Perfil, edição e documentos do hóspede contra o `MockEngine`, pelo `ZenyCore` real; só dados fictícios. */
class GuestProfileFacadeTest {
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

    private fun guest(
        vip: Boolean = false,
        fullAddress: Boolean = true,
    ) = """{"address":${if (fullAddress) ADDRESS else "null"},"birthDate":"1990-05-17",
        "companyId":"$COMPANY_ID","createdAt":"2026-11-12T10:00:00Z","dietaryRestrictions":"sem glúten",
        "documents":[{"createdAt":"2026-11-12T10:00:00Z","id":"$DOC_ID","issuingCountry":"BR",
        "maskedNumber":"***.456.789-**","type":"CPF"}],"email":"fulana@teste.invalid","fullName":"$FICTIONAL_NAME",
        "gender":"OTHER","genderDescription":"$FICTIONAL_DESCRIPTION","hasSensitiveData":false,"id":"$GUEST_ID",
        "nationality":"BR","notes":"nota","phone":"+5511999990000",
        "preferences":{"bed":"king","floor":"alto","pillow":"macio"},
        "residenceCountry":"BR","socialName":"Fulana","status":"ACTIVE","updatedAt":"2026-11-12T10:00:00Z",
        "vip":$vip}"""

    private suspend fun current(
        vip: Boolean = false,
        fullAddress: Boolean = true,
    ): GuestVersion {
        val version =
            core { json(guest(vip, fullAddress), HttpStatusCode.OK, "ETag" to ETAG) }
                .use { it.guests.profile(GUEST_ID) }
        requests.clear()
        return version
    }

    private fun edit(
        vip: Boolean = false,
        email: String? = "novo@teste.invalid",
        gender: String? = "OTHER",
        address: GuestAddressInput? = EDIT_ADDRESS,
        companyId: String? = COMPANY_ID,
    ) = GuestProfileEdit(
        fullName = "Fulana Editada",
        socialName = "  ",
        email = email,
        phone = "+5511988880000",
        birthDate = BusinessDate.parse("1991-01-02"),
        nationality = "BR",
        residenceCountry = "BR",
        gender = gender,
        genderDescription = "outra descrição",
        notes = "",
        vip = vip,
        address = address,
        preferences = GuestPreferencesInput("queen", "  ", "firme"),
        dietaryRestrictions = "vegano",
        companyId = companyId,
    )

    private fun body(request: HttpRequestData): JsonObject =
        Json.parseToJsonElement((request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()).jsonObject

    @Test
    fun profileReturnsGuestWithEtag() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                val version = core.guests.profile(GUEST_ID)
                assertEquals(ETAG, version.etag)
                assertEquals(FICTIONAL_NAME, version.guest.fullName)
            }
            assertEquals("/api/v1/guests/$GUEST_ID", requests.single().url.encodedPath)
        }

    @Test
    fun profileWithoutEtagIsIncompatible() =
        runTest {
            core { json(guest()) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.guests.profile(GUEST_ID) }
            }
        }

    @Test
    fun searchPageSendsTrimmedNameAndCursorAndReturnsNext() =
        runTest {
            val page = """{"items":[${guest()}],"nextCursor":"proximo"}"""
            core { json(page) }.use { core ->
                val result = core.guests.searchPage("  Fulana  ", "abc", 25)
                assertEquals(1, result.items.size)
                assertEquals("proximo", result.nextCursor)
            }
            val url = requests.single().url
            assertEquals("Fulana", url.parameters["name"])
            assertEquals("abc", url.parameters["cursor"])
            assertEquals("25", url.parameters["limit"])
        }

    @Test
    fun updateSendsIfMatchWithTheReadEtagAndNoIdempotencyKey() =
        runTest {
            val read = current()
            core { json(guest(), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use { core ->
                assertEquals(NEW_ETAG, core.guests.update(read, edit()).etag)
            }
            val request = requests.single()
            assertEquals(HttpMethod.Put, request.method)
            assertEquals("/api/v1/guests/$GUEST_ID", request.url.encodedPath)
            assertEquals(ETAG, request.headers["If-Match"])
            assertNull(request.headers["Idempotency-Key"])
        }

    @Test
    fun updateOfVipProfileSendsVipTrue() =
        runTest {
            val read = current(vip = true)
            core { json(guest(vip = true), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use { core ->
                core.guests.update(read, edit(vip = true))
            }
            assertTrue(body(requests.single())["vip"]!!.jsonPrimitive.boolean)
        }

    @Test
    fun updateResendsEveryFieldTheFormDoesNotEdit() =
        runTest {
            val read = current()
            core { json(guest(), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use { it.guests.update(read, edit()) }
            val sent = body(requests.single())
            assertEquals("Fulana Editada", sent["fullName"]!!.jsonPrimitive.content)
            assertEquals(COMPANY_ID, sent["companyId"]!!.jsonPrimitive.content)
            assertEquals("1991-01-02", sent["birthDate"]!!.jsonPrimitive.content)
            assertEquals("OTHER", sent["gender"]!!.jsonPrimitive.content)
            assertEquals("outra descrição", sent["genderDescription"]!!.jsonPrimitive.content)
        }

    @Test
    fun updateSendsAddressPreferencesAndDietaryFromTheEdit() =
        runTest {
            val read = current()
            core { json(guest(), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use { it.guests.update(read, edit()) }
            val sent = body(requests.single())
            val address = sent["address"]!!.jsonObject
            assertEquals("Rua Nova", address["street"]!!.jsonPrimitive.content)
            assertEquals("20", address["number"]!!.jsonPrimitive.content)
            assertEquals("Centro", address["district"]!!.jsonPrimitive.content)
            assertEquals("Campinas", address["city"]!!.jsonPrimitive.content)
            assertEquals("3509502", address["ibgeCityCode"]!!.jsonPrimitive.content)
            assertEquals("SP", address["state"]!!.jsonPrimitive.content)
            assertEquals("13010-000", address["postalCode"]!!.jsonPrimitive.content)
            assertEquals(JsonNull, address["complement"], "complemento em branco vai como null")
            val preferences = sent["preferences"]!!.jsonObject
            assertEquals("queen", preferences["bed"]!!.jsonPrimitive.content)
            assertEquals(JsonNull, preferences["floor"], "preferência em branco vai como null")
            assertEquals("firme", preferences["pillow"]!!.jsonPrimitive.content)
            assertEquals("vegano", sent["dietaryRestrictions"]!!.jsonPrimitive.content)
        }

    @Test
    fun blankDietaryAndNullAddressGoAsExplicitNull() =
        runTest {
            val read = current()
            core { json(guest(), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use {
                it.guests.update(read, edit(address = null).copy(dietaryRestrictions = "  "))
            }
            val sent = body(requests.single())
            assertTrue("address" in sent && sent["address"] == JsonNull)
            assertEquals(JsonNull, sent["dietaryRestrictions"])
        }

    @Test
    fun invalidStateIsRejectedBeforeTheNetwork() =
        runTest {
            val read = current()
            core { json(guest()) }.use { core ->
                for (state in listOf("XX", "sp", "", "São Paulo")) {
                    assertFailsWith<IllegalArgumentException>(state) {
                        core.guests.update(read, edit(address = EDIT_ADDRESS.copy(state = state)))
                    }
                }
            }
            assertEquals(0, requests.size)
        }

    @Test
    fun editAddressAndPreferencesToStringHideTheData() {
        assertFalse("Rua Nova" in EDIT_ADDRESS.toString())
        assertFalse("13010" in EDIT_ADDRESS.toString())
        assertFalse("firme" in GuestPreferencesInput("queen", null, "firme").toString())
        assertFalse("queen" in GuestPreferencesInput("queen", null, "firme").toString())
    }

    @Test
    fun blankOptionalTextIsExplicitNullNeverEmptyString() =
        runTest {
            val read = current(fullAddress = false)
            core { json(guest(), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use {
                it.guests.update(read, edit(email = "   ", address = null))
            }
            val sent = body(requests.single())
            for (field in listOf("socialName", "email", "notes", "address")) {
                assertEquals(JsonNull, sent[field], field)
            }
            assertTrue(sent.values.none { it is JsonPrimitive && it.isString && it.content.isEmpty() })
        }

    @Test
    fun everyRequestPropertyIsFilledByUpdate() =
        runTest {
            val read = current()
            core { json(guest(), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use { it.guests.update(read, edit()) }
            val descriptor = GuestProfileRequest.serializer().descriptor
            val declared = (0 until descriptor.elementsCount).map { descriptor.getElementName(it) }.toSet()
            val sent = body(requests.single()).keys
            assertEquals(emptySet(), declared - sent, "campo do contrato que o update não preenche")
        }

    @Test
    fun updateWithoutEtagInResponseIsIncompatible() =
        runTest {
            val read = current()
            core { json(guest()) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.guests.update(read, edit()) }
            }
        }

    @Test
    fun preconditionFailedIsTypedWithCatalogMessage() =
        runTest {
            val read = current()
            core { problem(HttpStatusCode.PreconditionFailed, "PRECONDITION_FAILED") }.use { core ->
                val error = assertFailsWith<ApiError.PreconditionFailed> { core.guests.update(read, edit()) }
                assertEquals("Alguém alterou este registro. Recarregue e tente de novo.", error.message)
            }
        }

    @Test
    fun genderOutsideTheEnumFailsBeforeNetwork() =
        runTest {
            val read = current()
            core { json(guest()) }.use { core ->
                for (gender in listOf("outro", "", "QUARANTINE")) {
                    val error =
                        assertFailsWith<IllegalArgumentException>(gender) {
                            core.guests.update(read, edit(gender = gender))
                        }
                    assertTrue(gender.isEmpty() || gender !in error.message.orEmpty())
                }
            }
            assertEquals(0, requests.size)
        }

    @Test
    fun genderDescriptionGoesAsTheUserSentIt() =
        runTest {
            val read = current()
            core { json(guest(), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use {
                it.guests.update(read, edit(gender = "MALE"))
            }
            assertEquals("outra descrição", body(requests.single())["genderDescription"]!!.jsonPrimitive.content)
        }

    @Test
    fun genderDescriptionRequiresOtherGenderIsTranslated() =
        runTest {
            val read = current()
            core { problem(HttpStatusCode.BadRequest, "GENDER_DESCRIPTION_REQUIRES_OTHER_GENDER") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.guests.update(read, edit(gender = "MALE")) }
                assertTrue(error.userMessage.contains("gênero"), error.userMessage)
            }
        }

    @Test
    fun addDocumentPostsWithoutIdempotencyKeyAndReturnsNewEtag() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use { core ->
                val version = core.guests.addDocument(GUEST_ID, GuestDocumentInput("PASSPORT", "AB123456", "AR"))
                assertEquals(NEW_ETAG, version.etag)
            }
            val request = requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/guests/$GUEST_ID/documents", request.url.encodedPath)
            assertNull(request.headers["Idempotency-Key"])
            val sent = body(request)
            assertEquals("PASSPORT", sent["type"]!!.jsonPrimitive.content)
            assertEquals("AR", sent["issuingCountry"]!!.jsonPrimitive.content)
        }

    @Test
    fun brazilianDocumentDropsIssuingCountry() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use { core ->
                core.guests.addDocument(GUEST_ID, GuestDocumentInput("CPF", FICTIONAL_NUMBER, "BR"))
            }
            assertFalse("issuingCountry" in body(requests.single()))
        }

    @Test
    fun blankIssuingCountryIsOmittedNeverEmptyString() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use { core ->
                core.guests.addDocument(GUEST_ID, GuestDocumentInput("PASSPORT", "AB123456", "  "))
            }
            assertFalse("issuingCountry" in body(requests.single()))
        }

    @Test
    fun addDocumentWithInvalidTypeFailsBeforeNetworkWithoutTheNumber() =
        runTest {
            core { json(guest()) }.use { core ->
                val error =
                    assertFailsWith<IllegalArgumentException> {
                        core.guests.addDocument(GUEST_ID, GuestDocumentInput("XYZ", FICTIONAL_NUMBER, null))
                    }
                assertFalse(FICTIONAL_NUMBER in error.message.orEmpty())
            }
            assertEquals(0, requests.size)
        }

    @Test
    fun addAndRemoveDocumentWithoutEtagAreIncompatible() =
        runTest {
            core { json(guest()) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> {
                    core.guests.addDocument(GUEST_ID, GuestDocumentInput("PASSPORT", "AB123456", "AR"))
                }
                assertFailsWith<ApiError.IncompatibleResponse> { core.guests.removeDocument(GUEST_ID, DOC_ID) }
            }
        }

    @Test
    fun removeDocumentPostsAndReturnsNewEtag() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use { core ->
                assertEquals(NEW_ETAG, core.guests.removeDocument(GUEST_ID, DOC_ID).etag)
            }
            val request = requests.single()
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/guests/$GUEST_ID/documents/$DOC_ID/remove", request.url.encodedPath)
            assertNull(request.headers["Idempotency-Key"])
        }

    @Test
    fun revealDocumentReturnsTheNumber() =
        runTest {
            val response =
                """{"guestId":"$GUEST_ID","id":"$DOC_ID","issuingCountry":"BR","number":"$FICTIONAL_NUMBER","type":"CPF"}"""
            core { json(response) }.use { core ->
                val revealed = core.guests.revealDocument(GUEST_ID, DOC_ID)
                assertEquals(FICTIONAL_NUMBER, revealed.number)
                assertEquals("CPF", revealed.type)
                assertEquals(DOC_ID, revealed.documentId)
            }
            assertEquals("/api/v1/guests/$GUEST_ID/documents/$DOC_ID/reveal", requests.single().url.encodedPath)
        }

    @Test
    fun revealedDocumentToStringHidesTheNumber() {
        val revealed = RevealedDocument(DOC_ID, "CPF", "BR", FICTIONAL_NUMBER)
        assertFalse(FICTIONAL_NUMBER in revealed.toString())
        assertFalse(FICTIONAL_NUMBER in GuestDocumentInput("CPF", FICTIONAL_NUMBER, null).toString())
    }

    @Test
    fun editAndVersionToStringHidePersonalData() =
        runTest {
            assertEquals("GuestProfileEdit(***)", edit().toString())
            val text = current().toString()
            assertFalse(FICTIONAL_NAME in text)
            assertFalse(FICTIONAL_DESCRIPTION in text)
        }

    @Test
    fun invalidIdsFailBeforeNetworkWithoutEchoingThem() =
        runTest {
            val bad = "segredo-123"
            core { json(guest()) }.use { core ->
                val errors =
                    listOf(
                        assertFailsWith<IllegalArgumentException> { core.guests.profile(bad) },
                        assertFailsWith<IllegalArgumentException> { core.guests.removeDocument(bad, DOC_ID) },
                        assertFailsWith<IllegalArgumentException> { core.guests.removeDocument(GUEST_ID, bad) },
                        assertFailsWith<IllegalArgumentException> { core.guests.revealDocument(bad, DOC_ID) },
                        assertFailsWith<IllegalArgumentException> {
                            core.guests.addDocument(bad, GuestDocumentInput("PASSPORT", "AB1", "AR"))
                        },
                    )
                assertTrue(errors.none { bad in it.message.orEmpty() })
            }
            assertEquals(0, requests.size)
        }

    @Test
    fun updateSendsTheChosenCompany() =
        runTest {
            val other = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a09"
            val current = current()
            core { json(guest(), HttpStatusCode.OK, "ETag" to NEW_ETAG) }.use { core ->
                core.guests.update(current, edit(companyId = other))
                core.guests.update(current, edit(companyId = null))
                assertFailsWith<LocalValidationException> { core.guests.update(current, edit(companyId = "x-1")) }
            }
            val (chosen, none) = requests
            assertEquals(other, body(chosen).getValue("companyId").jsonPrimitive.content)
            assertEquals(JsonNull, body(none).getValue("companyId"))
            assertEquals(2, requests.size)
        }
}
