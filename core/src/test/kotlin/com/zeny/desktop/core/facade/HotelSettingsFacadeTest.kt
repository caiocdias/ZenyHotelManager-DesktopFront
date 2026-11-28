package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.sdk.model.AddressDto
import com.zeny.desktop.sdk.model.ChildAgeBandDto
import com.zeny.desktop.sdk.model.EarlyLateDto
import com.zeny.desktop.sdk.model.HotelRequest
import com.zeny.desktop.sdk.model.OperationalSettingsDto
import com.zeny.desktop.sdk.model.PolicySettingsDto
import com.zeny.desktop.sdk.model.TaxSettingsDto
import de.quati.kotlin.util.Option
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

private const val HOTEL_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val LOGO_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val CLIENT_FILE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f99"
private const val TWO_MB = 2 * 1024 * 1024
private const val FOUR_MB = 4 * 1024 * 1024
private const val SECRET = "tok-sigiloso"

/** A fachada dos dados e dos parâmetros do hotel contra o `MockEngine`; só dados fictícios. */
class HotelSettingsFacadeTest {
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

    private fun hotelJson(logo: String? = LOGO_ID) =
        """{"address":{"city":"Gramado","district":"Centro","ibgeCityCode":"4309100","number":"10",
        "postalCode":"95670000","state":"RS","street":"Rua das Hortênsias"},
        "cnpj":"11222333000181","configured":true,"id":"$HOTEL_ID","legalName":"Hotel Teste Ltda",
        "taxRegime":"SIMPLES_NACIONAL","timezone":"America/Sao_Paulo","tradeName":"Hotel Teste",
        "updatedAt":"2026-11-27T10:00:00Z"${logo?.let { ""","logoFileId":"$it"""" }.orEmpty()}}"""

    private fun MockRequestHandleScope.versioned(
        body: String,
        etag: String? = "\"4\"",
        status: HttpStatusCode = HttpStatusCode.OK,
    ): HttpResponseData = if (etag == null) json(body, status) else json(body, status, HttpHeaders.ETag to etag)

    private fun input(logoFileId: String? = LOGO_ID) =
        HotelInput(
            tradeName = "Hotel Teste",
            legalName = "Hotel Teste Ltda",
            cnpj = "11222333000181",
            cadastur = null,
            municipalRegistration = null,
            taxRegime = HotelRequest.TaxRegime.SIMPLES_NACIONAL,
            timezone = "America/Sao_Paulo",
            address =
                AddressDto(
                    city = "Gramado",
                    district = "Centro",
                    ibgeCityCode = "4309100",
                    number = "10",
                    postalCode = "95670000",
                    state = AddressDto.State.RS,
                    street = "Rua das Hortênsias",
                ),
            logoFileId = logoFileId,
        )

    private fun body(index: Int): JsonObject = Json.parseToJsonElement(bodies[index]).jsonObject

    @Test
    fun hotelReadCarriesTheEtag() =
        runTest {
            core { versioned(hotelJson()) }.use { core ->
                val version = core.hotelSettings.hotel()
                assertEquals("\"4\"", version.etag)
                assertEquals("Hotel Teste", (version.value.tradeName as de.quati.kotlin.util.Option.Some).value)
            }
            core { versioned(hotelJson(), etag = null) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.hotelSettings.hotel() }
            }
        }

    @Test
    fun otherResourcesAlsoCarryTheEtag() =
        runTest {
            val operational =
                """{"endOfDayTime":"23:00","lostAndFoundRetentionDays":90,"preReservationAlertLeadHours":2,
                "preReservationExpiryHours":24,"maxHousekeepingTaskMinutes":60}"""
            core { versioned(operational, "\"7\"") }.use { core ->
                assertEquals("\"7\"", core.hotelSettings.operationalSettings().etag)
            }
            core { versioned(operational, etag = null) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.hotelSettings.policies() }
                assertFailsWith<ApiError.IncompatibleResponse> { core.hotelSettings.taxSettings() }
            }
        }

    @Test
    fun updateHotelSendsIfMatchAndEveryField() =
        runTest {
            core { versioned(hotelJson(), "\"5\"") }.use { core ->
                val saved = core.hotelSettings.updateHotel(input(), "\"4\"")
                assertEquals("\"5\"", saved.etag)
            }
            val request = requests.single()
            assertEquals(HttpMethod.Put, request.method)
            assertEquals("/api/v1/hotel", request.url.encodedPath)
            assertEquals("\"4\"", request.headers[HttpHeaders.IfMatch])
            val sent = body(0)
            assertEquals(JsonNull, sent["cadastur"], "opcional vazio vai null explícito")
            assertEquals(JsonNull, sent["municipalRegistration"])
            assertEquals(LOGO_ID, sent["logoFileId"]?.jsonPrimitive?.content)
            assertEquals("Hotel Teste", sent["tradeName"]?.jsonPrimitive?.content)
            assertEquals("Hotel Teste Ltda", sent["legalName"]?.jsonPrimitive?.content)
            assertEquals("11222333000181", sent["cnpj"]?.jsonPrimitive?.content)
            assertEquals("SIMPLES_NACIONAL", sent["taxRegime"]?.jsonPrimitive?.content)
            assertEquals("America/Sao_Paulo", sent["timezone"]?.jsonPrimitive?.content)
            assertEquals(
                "RS",
                sent["address"]
                    ?.jsonObject
                    ?.get("state")
                    ?.jsonPrimitive
                    ?.content,
            )
            assertTrue("\"\"" !in bodies[0], "nunca string vazia")
        }

    @Test
    fun updateHotelSendsNullLogoWhenNoneWasRead() =
        runTest {
            core { versioned(hotelJson(null)) }.use { core -> core.hotelSettings.updateHotel(input(null), "\"4\"") }
            assertEquals(JsonNull, body(0)["logoFileId"])
        }

    @Test
    fun updateHotelPreconditionFailed() =
        runTest {
            core {
                json("""{"code":"PRECONDITION_FAILED","detail":"x"}""", HttpStatusCode.PreconditionFailed)
            }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> { core.hotelSettings.updateHotel(input(), "\"4\"") }
            }
        }

    @Test
    fun updatePoliciesSendsIfMatchAndTheWholePolicy() =
        runTest {
            val policyJson =
                """{"checkInTime":"13:00","checkOutTime":"12:00","childAgeBands":[
                {"label":"Bebê","maxAge":2,"minAge":0},{"label":"Criança","maxAge":11,"minAge":3}],
                "childMaxAge":11,"cleaningWindowMinutes":90,"stayPolicyText":"Silêncio após as 22h."}"""
            val policy =
                PolicySettingsDto(
                    additionalPolicyText = Option.Some(null),
                    checkInTime = "13:00",
                    checkOutTime = "12:00",
                    childAgeBands =
                        listOf(
                            ChildAgeBandDto(label = "Bebê", maxAge = 2, minAge = 0),
                            ChildAgeBandDto(label = "Criança", maxAge = 11, minAge = 3),
                        ),
                    childMaxAge = 11,
                    cleaningWindowMinutes = 90,
                    earlyCheckIn = Option.Some(null),
                    lateCheckOut = Option.Some(EarlyLateDto(fee = "80.00", limitTime = "18:00")),
                    stayPolicyText = "Silêncio após as 22h.",
                )
            core { versioned(policyJson, "\"6\"") }.use { core ->
                assertEquals("\"6\"", core.hotelSettings.updatePolicies(policy, "\"5\"").etag)
            }
            val request = requests.single()
            assertEquals(HttpMethod.Put, request.method)
            assertEquals("/api/v1/hotel/policies", request.url.encodedPath)
            assertEquals("\"5\"", request.headers[HttpHeaders.IfMatch])
            val sent = body(0)
            assertEquals(JsonNull, sent["earlyCheckIn"], "early desligado vai null explícito")
            assertEquals(JsonNull, sent["additionalPolicyText"])
            assertEquals(
                "80.00",
                sent["lateCheckOut"]
                    ?.jsonObject
                    ?.get("fee")
                    ?.jsonPrimitive
                    ?.content,
            )
            assertEquals("13:00", sent["checkInTime"]?.jsonPrimitive?.content)
            assertEquals(2, sent["childAgeBands"]?.jsonArray?.size)
            assertEquals("90", sent["cleaningWindowMinutes"]?.jsonPrimitive?.content)
            assertEquals("11", sent["childMaxAge"]?.jsonPrimitive?.content)
            assertEquals("Silêncio após as 22h.", sent["stayPolicyText"]?.jsonPrimitive?.content)

            core {
                json("""{"code":"PRECONDITION_FAILED","detail":"x"}""", HttpStatusCode.PreconditionFailed)
            }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> { core.hotelSettings.updatePolicies(policy, "\"5\"") }
            }
        }

    @Test
    fun updateOperationalSettingsAndTaxesSendIfMatch() =
        runTest {
            val operational =
                OperationalSettingsDto(
                    endOfDayTime = "03:00",
                    lostAndFoundRetentionDays = 90,
                    preReservationAlertLeadHours = 12,
                    preReservationExpiryHours = 48,
                )
            val operationalJson =
                """{"endOfDayTime":"03:00:00","lostAndFoundRetentionDays":90,
                "preReservationAlertLeadHours":12,"preReservationExpiryHours":48}"""
            val taxJson = """{"issRate":"5.0000","serviceChargeRate":"10.0000"}"""
            val taxes =
                TaxSettingsDto(
                    issRate = "5.0000",
                    serviceChargeRate = "10.0000",
                    tourismFeePerPersonNight = Option.Some(null),
                )
            core { versioned(operationalJson, "\"8\"") }.use { core ->
                assertEquals("\"8\"", core.hotelSettings.updateOperationalSettings(operational, "\"7\"").etag)
            }
            core { versioned(taxJson, "\"10\"") }.use { core ->
                assertEquals("\"10\"", core.hotelSettings.updateTaxSettings(taxes, "\"9\"").etag)
            }
            assertEquals("/api/v1/hotel/operational-settings", requests[0].url.encodedPath)
            assertEquals(HttpMethod.Put, requests[0].method)
            assertEquals("\"7\"", requests[0].headers[HttpHeaders.IfMatch])
            val sentOperational = body(0)
            assertEquals("03:00", sentOperational["endOfDayTime"]?.jsonPrimitive?.content)
            assertEquals("90", sentOperational["lostAndFoundRetentionDays"]?.jsonPrimitive?.content)
            assertEquals("12", sentOperational["preReservationAlertLeadHours"]?.jsonPrimitive?.content)
            assertEquals("48", sentOperational["preReservationExpiryHours"]?.jsonPrimitive?.content)
            assertEquals("/api/v1/hotel/tax-settings", requests[1].url.encodedPath)
            assertEquals("\"9\"", requests[1].headers[HttpHeaders.IfMatch])
            val sentTaxes = body(1)
            assertEquals("5.0000", sentTaxes["issRate"]?.jsonPrimitive?.content)
            assertEquals("10.0000", sentTaxes["serviceChargeRate"]?.jsonPrimitive?.content)
            assertEquals(JsonNull, sentTaxes["tourismFeePerPersonNight"], "taxa de turismo vazia vai null explícito")
            for (call in listOf<suspend (ZenyCore) -> Unit>(
                { it.hotelSettings.updateOperationalSettings(operational, "\"7\"") },
                { it.hotelSettings.updateTaxSettings(taxes, "\"9\"") },
            )) {
                core {
                    json("""{"code":"PRECONDITION_FAILED","detail":"x"}""", HttpStatusCode.PreconditionFailed)
                }.use { core -> assertFailsWith<ApiError.PreconditionFailed> { call(core) } }
            }
        }

    @Test
    fun uploadLogoChecksBeforeTheNetwork() =
        runTest {
            val file =
                """{"contentType":"image/png","createdAt":"2026-11-27T10:00:00Z","id":"$LOGO_ID",
                "purpose":"hotel.logo","sensitive":false,"sizeBytes":4}"""
            core { json(file, HttpStatusCode.Created) }.use { core ->
                val bytes = byteArrayOf(1, 2, 3, 4)
                assertEquals(LOGO_ID, core.hotelSettings.uploadLogo(LogoUpload(bytes, "PNG"), CLIENT_FILE_ID))
                core.hotelSettings.uploadLogo(LogoUpload(bytes, "webp"), CLIENT_FILE_ID)
                core.hotelSettings.uploadLogo(LogoUpload(ByteArray(TWO_MB), "jpeg"), CLIENT_FILE_ID)
                assertFailsWith<LocalValidationException> {
                    core.hotelSettings.uploadLogo(LogoUpload(bytes, "gif"), CLIENT_FILE_ID)
                }
                assertFailsWith<LocalValidationException> {
                    core.hotelSettings.uploadLogo(LogoUpload(ByteArray(TWO_MB + 1), "png"), CLIENT_FILE_ID)
                }
            }
            assertEquals(3, requests.size, "as recusas locais não vão à rede")
            for ((i, request) in requests.withIndex()) {
                assertEquals(HttpMethod.Post, request.method)
                assertEquals("/api/v1/files", request.url.encodedPath)
                assertTrue("name=\"clientFileId\"" in bodies[i] && CLIENT_FILE_ID in bodies[i])
                assertTrue("hotel.logo" in bodies[i])
            }
            assertTrue("filename=\"logotipo.png\"" in bodies[0])
            assertTrue("filename=\"logotipo.webp\"" in bodies[1])
            assertTrue("filename=\"logotipo.jpeg\"" in bodies[2])
        }

    @Test
    fun downloadLogoHasACapAndNoUrlInErrors() =
        runTest {
            val url = "http://servidor.teste/api/v1/files/$LOGO_ID/content?token=$SECRET"
            val signed = """{"expiresAt":"2026-11-27T10:05:00Z","url":"$url"}"""

            fun MockRequestHandleScope.flow(
                request: HttpRequestData,
                size: Int,
            ): HttpResponseData =
                if (request.url.encodedPath.endsWith("/download-url")) {
                    json(signed)
                } else {
                    respond(ByteArray(size) { 7 }, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png"))
                }
            core { request -> flow(request, 4) }.use { core ->
                assertContentEquals(ByteArray(4) { 7 }, core.hotelSettings.downloadLogo(LOGO_ID))
            }
            core { request -> flow(request, FOUR_MB) }.use { core ->
                assertEquals(FOUR_MB, core.hotelSettings.downloadLogo(LOGO_ID).size, "teto de 4 MB, inclusivo")
            }
            core { request -> flow(request, FOUR_MB + 1) }.use { core ->
                val error = assertFailsWith<ApiError.IncompatibleResponse> { core.hotelSettings.downloadLogo(LOGO_ID) }
                val texts =
                    generateSequence<Throwable>(
                        error,
                    ) { it.cause }.flatMap { listOfNotNull(it.message, it.toString()) }
                assertTrue(texts.none { SECRET in it || "token" in it }, "sem URL nem token: ${texts.toList()}")
                assertIs<ApiError.IncompatibleResponse>(error)
            }
        }
}
