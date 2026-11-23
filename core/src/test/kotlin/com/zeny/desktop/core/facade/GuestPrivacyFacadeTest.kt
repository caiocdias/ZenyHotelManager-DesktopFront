package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import de.quati.kotlin.util.Option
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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val GUEST_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val CONSENT_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a05"
private const val ETAG = "\"v9\""
private const val RACE = "BROWN"
private const val DISABILITY = "VISUAL"

/** Dados sensíveis, consentimentos e escolhas de deficiência contra o `MockEngine`; só dados fictícios. */
class GuestPrivacyFacadeTest {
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

    private fun guest() =
        """{"createdAt":"2026-11-12T10:00:00Z","documents":[],"fullName":"Fulana Fictícia","hasSensitiveData":true,
        "id":"$GUEST_ID","preferences":{},"residenceCountry":"BR","status":"ACTIVE",
        "updatedAt":"2026-11-12T10:00:00Z","vip":false}"""

    private fun consent(
        purpose: String = "MARKETING",
        active: Boolean = true,
        extra: String = "",
    ) = """{"active":$active,"grantedAt":"2026-11-12T10:00:00Z","grantedSource":"PHONE","guestId":"$GUEST_ID",
        "id":"$CONSENT_ID","purpose":"$purpose"$extra}"""

    private fun body(request: HttpRequestData): JsonObject =
        Json.parseToJsonElement((request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()).jsonObject

    @Test
    fun recordSensitiveDataAlwaysSendsBothFields() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                val version = core.guestPrivacy.recordSensitiveData(GUEST_ID, SensitiveDataInput(RACE, DISABILITY))
                assertEquals(ETAG, version.etag)
                assertEquals(GUEST_ID, version.guest.id.toString())
                core.guestPrivacy.recordSensitiveData(GUEST_ID, SensitiveDataInput(RACE, "  "))
                core.guestPrivacy.recordSensitiveData(GUEST_ID, SensitiveDataInput(null, DISABILITY))
                core.guestPrivacy.recordSensitiveData(GUEST_ID, SensitiveDataInput("", null))
            }
            assertEquals(4, requests.size)
            assertTrue(requests.all { it.method == HttpMethod.Put })
            assertTrue(requests.all { it.url.encodedPath == "/api/v1/guests/$GUEST_ID/sensitive-data" })
            assertTrue(requests.all { "dataSubjectRequest" !in it.url.parameters.names() })
            val bodies = requests.map { body(it) }
            assertTrue(bodies.all { it.keys == setOf("raceColor", "disability") }, "$bodies")
            assertEquals(RACE, bodies[0]["raceColor"]!!.jsonPrimitive.content)
            assertEquals(DISABILITY, bodies[0]["disability"]!!.jsonPrimitive.content)
            assertEquals(JsonNull, bodies[1]["disability"], "deficiência em branco vai como null")
            assertEquals(JsonNull, bodies[2]["raceColor"])
            assertEquals(JsonNull, bodies[3]["raceColor"], "raça/cor vazia vai como null")
            assertEquals(JsonNull, bodies[3]["disability"])
        }

    @Test
    fun recordSensitiveDataWithoutEtagIsIncompatible() =
        runTest {
            core { json(guest()) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> {
                    core.guestPrivacy.recordSensitiveData(GUEST_ID, SensitiveDataInput(RACE, null))
                }
            }
        }

    @Test
    fun raceColorOutsideTheEnumFailsBeforeTheNetworkWithoutEchoingIt() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                for (race in listOf("branca", "OTHER", "SEGREDO-RACA")) {
                    val error =
                        assertFailsWith<IllegalArgumentException>(race) {
                            core.guestPrivacy.recordSensitiveData(GUEST_ID, SensitiveDataInput(race, null))
                        }
                    assertFalse(race in error.message.orEmpty())
                }
                assertFailsWith<IllegalArgumentException> {
                    core.guestPrivacy.recordSensitiveData("nao-uuid", SensitiveDataInput(null, null))
                }
            }
            assertEquals(0, requests.size)
        }

    @Test
    fun sensitiveDataInvalidIsTranslated() =
        runTest {
            core { problem(HttpStatusCode.BadRequest, "SENSITIVE_DATA_INVALID") }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> {
                        core.guestPrivacy.recordSensitiveData(GUEST_ID, SensitiveDataInput(null, "x y"))
                    }
                assertTrue(error.userMessage.contains("deficiência"), error.userMessage)
            }
        }

    @Test
    fun grantAndRevokeConvertTheEnumsBeforeTheNetwork() =
        runTest {
            core { request ->
                when {
                    request.url.encodedPath.endsWith("/consents") && request.method == HttpMethod.Get -> {
                        json(
                            """{"items":[${consent(
                                active = false,
                                extra =
                                    ""","revokedAt":"2026-11-13T10:00:00Z","revokedSource":"EMAIL",
                                    "revokedBy":"$GUEST_ID","supersededAt":"2026-11-14T10:00:00Z",
                                    "supersededBy":"$CONSENT_ID"""",
                            )}]}""",
                        )
                    }

                    else -> {
                        json(consent("DIETARY_RESTRICTIONS"), HttpStatusCode.Created)
                    }
                }
            }.use { core ->
                for (bad in listOf("OTHER", "marketing", "")) {
                    assertFailsWith<IllegalArgumentException>("purpose $bad") {
                        core.guestPrivacy.grantConsent(GUEST_ID, bad, "PHONE")
                    }
                    assertFailsWith<IllegalArgumentException>("source $bad") {
                        core.guestPrivacy.grantConsent(GUEST_ID, "MARKETING", bad)
                    }
                    assertFailsWith<IllegalArgumentException>("revoke source $bad") {
                        core.guestPrivacy.revokeConsent(GUEST_ID, CONSENT_ID, bad)
                    }
                }
                assertEquals(0, requests.size)

                val granted = core.guestPrivacy.grantConsent(GUEST_ID, "DIETARY_RESTRICTIONS", "PAPER_FORM")
                assertEquals("DIETARY_RESTRICTIONS", granted.purpose.value)
                val sent = body(requests.last())
                assertEquals("DIETARY_RESTRICTIONS", sent["purpose"]!!.jsonPrimitive.content)
                assertEquals("PAPER_FORM", sent["source"]!!.jsonPrimitive.content)
                assertEquals("/api/v1/guests/$GUEST_ID/consents", requests.last().url.encodedPath)

                core.guestPrivacy.revokeConsent(GUEST_ID, CONSENT_ID, "WEBSITE")
                assertEquals("WEBSITE", body(requests.last())["source"]!!.jsonPrimitive.content)
                assertEquals(
                    "/api/v1/guests/$GUEST_ID/consents/$CONSENT_ID/revoke",
                    requests.last().url.encodedPath,
                )

                val listed = core.guestPrivacy.consents(GUEST_ID).single()
                assertFalse(listed.active)
                assertEquals("EMAIL", (listed.revokedSource as Option.Some).value?.value)
                assertTrue(listed.revokedAt is Option.Some)
                assertTrue(listed.supersededBy is Option.Some)
            }
        }

    @Test
    fun grantingWithAnActiveConsentOfTheSamePurposeReturnsIt() =
        runTest {
            core { json(consent("MARKETING"), HttpStatusCode.OK) }.use { core ->
                val result = core.guestPrivacy.grantConsent(GUEST_ID, "MARKETING", "IN_PERSON")
                assertEquals("MARKETING", result.purpose.value)
                assertTrue(result.active)
            }
        }

    @Test
    fun disabilityChoicesCombineOptionsAndTypes() =
        runTest {
            core { request ->
                when (request.url.encodedPath) {
                    "/api/v1/fnrh/domains/disability-options" -> {
                        json(
                            """[{"code":"NAO","label":"Não"},{"code":"SIM","label":"Sim"},
                            {"code":"NAOINFORMAR","label":"Prefere não informar"}]""",
                        )
                    }

                    "/api/v1/fnrh/domains/disability-types" -> {
                        json("""[{"code":"FISICA","label":"Física"},{"code":"VISUAL","label":"Visual"}]""")
                    }

                    else -> {
                        problem(HttpStatusCode.NotFound, "NOT_FOUND")
                    }
                }
            }.use { core ->
                val choices = core.guestPrivacy.disabilityChoices()
                assertEquals(
                    listOf(
                        FnrhChoice("NAO", "Não"),
                        FnrhChoice("NAOINFORMAR", "Prefere não informar"),
                        FnrhChoice("FISICA", "Física"),
                        FnrhChoice("VISUAL", "Visual"),
                    ),
                    choices,
                )
            }
            assertEquals(2, requests.size)
        }

    @Test
    fun inputsToStringHideTheData() {
        val texts =
            listOf(
                SensitiveDataInput(RACE, DISABILITY).toString(),
                GuestAddressInput("Rua Secreta", "7", null, "Bairro", "Cidade", "3550308", "SP", "01001-000")
                    .toString(),
                GuestPreferencesInput("cama-secreta", null, null).toString(),
            )
        for (text in texts) {
            for (secret in listOf(RACE, DISABILITY, "Rua Secreta", "01001", "cama-secreta")) {
                assertFalse(secret in text, text)
            }
        }
    }
}
