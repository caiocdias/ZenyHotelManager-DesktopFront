package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

private const val GUEST_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val CONSENT_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a05"
private const val ETAG = "\"v3\""

/** Ataque à `GuestPrivacyFacade` (M5 E06): recusas do servidor, leitura parcial dos domínios e enums na leitura. */
class GuestPrivacyFacadeAtaqueTest {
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

    private fun sentDisability(request: HttpRequestData): String? =
        Json
            .parseToJsonElement((request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString())
            .jsonObject["disability"]
            ?.jsonPrimitive
            ?.takeIf { it.isString }
            ?.content

    @Test
    fun aFailingSecondDomainFailsTheChoicesInsteadOfReturningHalf() =
        runTest {
            core { request ->
                if (request.url.encodedPath.endsWith("disability-options")) {
                    json("""[{"code":"NAO","label":"Não"},{"code":"SIM","label":"Sim"}]""")
                } else {
                    problem(HttpStatusCode.Forbidden, "FORBIDDEN")
                }
            }.use { core ->
                assertFailsWith<ApiError> { core.guestPrivacy.disabilityChoices() }
            }
            assertEquals(2, requests.size)
        }

    @Test
    fun forbiddenDomainsFailWithThePortugueseMessage() =
        runTest {
            core { problem(HttpStatusCode.Forbidden, "FORBIDDEN") }.use { core ->
                val error = assertFailsWith<ApiError> { core.guestPrivacy.disabilityChoices() }
                assertFalse(error.userMessage.contains("FORBIDDEN"), error.userMessage)
            }
            assertEquals(1, requests.size, "o segundo domínio foi pedido depois da recusa do primeiro")
        }

    @Test
    fun recordingOnAMergedOrAnonymizedProfileFailsWithTheCatalogMessage() =
        runTest {
            val expected =
                mapOf(
                    "GUEST_ALREADY_MERGED" to "Este perfil de hóspede já foi unificado a outro.",
                    "GUEST_ANONYMIZED" to "Os dados deste hóspede foram anonimizados.",
                )
            for ((code, message) in expected) {
                core { problem(HttpStatusCode.Conflict, code) }.use { core ->
                    val error =
                        assertFailsWith<ApiError.Problem>(code) {
                            core.guestPrivacy.recordSensitiveData(GUEST_ID, SensitiveDataInput("WHITE", null))
                        }
                    assertEquals(code, error.code)
                    assertEquals(message, error.userMessage)
                }
            }
        }

    @Test
    fun revokingAMissingConsentFailsWithTheCatalogMessage() =
        runTest {
            core { problem(HttpStatusCode.NotFound, "CONSENT_NOT_FOUND") }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> {
                        core.guestPrivacy.revokeConsent(GUEST_ID, CONSENT_ID, "PHONE")
                    }
                assertEquals("O consentimento não foi encontrado.", error.userMessage)
            }
        }

    @Test
    fun aConsentIdThatIsNotAUuidFailsBeforeTheNetwork() =
        runTest {
            core { problem(HttpStatusCode.NotFound, "CONSENT_NOT_FOUND") }.use { core ->
                assertFailsWith<IllegalArgumentException> {
                    core.guestPrivacy.revokeConsent(GUEST_ID, "nao-uuid", "PHONE")
                }
                assertFailsWith<IllegalArgumentException> { core.guestPrivacy.consents("nao-uuid") }
            }
            assertEquals(0, requests.size)
        }

    @Test
    fun everyRaceColorOfTheContractIsAccepted() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                for (race in listOf("WHITE", "BLACK", "BROWN", "YELLOW", "INDIGENOUS", "NOT_DECLARED")) {
                    core.guestPrivacy.recordSensitiveData(GUEST_ID, SensitiveDataInput(race, null))
                }
            }
            assertEquals(6, requests.size)
        }

    @Test
    fun disabilityCodeIsTrimmedButOtherwiseLeftForTheServerToValidate() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                core.guestPrivacy.recordSensitiveData(GUEST_ID, SensitiveDataInput(null, "  FISICA  "))
                core.guestPrivacy.recordSensitiveData(GUEST_ID, SensitiveDataInput(null, "visual x"))
            }
            assertEquals(listOf("FISICA", "visual x"), requests.map { sentDisability(it) })
        }

    @Test
    fun aConsentListWithAPurposeOutsideTheContractIsIncompatible() =
        runTest {
            core {
                json(
                    """{"items":[{"active":true,"grantedAt":"2026-11-12T10:00:00Z","grantedSource":"PHONE",
                    "guestId":"$GUEST_ID","id":"$CONSENT_ID","purpose":"PROFILING"}]}""",
                )
            }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.guestPrivacy.consents(GUEST_ID) }
            }
        }

    @Test
    fun aRecordAnswerWithABlankEtagIsIncompatible() =
        runTest {
            core { json(guest(), HttpStatusCode.OK, "ETag" to "") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> {
                    core.guestPrivacy.recordSensitiveData(GUEST_ID, SensitiveDataInput("WHITE", null))
                }
            }
        }
}
