package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.json
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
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
import kotlin.test.assertTrue

private const val GUEST_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"
private const val LINKED = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val OTHER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d02"

/** Ataque do testador (M5 E04): o `PUT` do hóspede lido com empresa; o `companyId` nunca some por omissão. */
class GuestProfileCompanyAtaqueTest {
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

    private val guest =
        """{"companyId":"$LINKED","createdAt":"2026-11-12T10:00:00Z","documents":[],"fullName":"Fulana Fictícia",
        "hasSensitiveData":false,"id":"$GUEST_ID","preferences":{},"status":"ACTIVE",
        "updatedAt":"2026-11-12T10:00:00Z","vip":false}"""

    private fun edit(companyId: String?) =
        GuestProfileEdit(
            fullName = "Fulana Fictícia",
            socialName = null,
            email = null,
            phone = null,
            birthDate = null,
            nationality = null,
            residenceCountry = null,
            gender = null,
            genderDescription = null,
            notes = null,
            vip = false,
            address = null,
            preferences = GuestPreferencesInput(null, null, null),
            dietaryRestrictions = null,
            companyId = companyId,
        )

    private suspend fun read(): GuestVersion =
        core { json(guest, HttpStatusCode.OK, "ETag" to "\"v1\"") }
            .use { it.guests.profile(GUEST_ID) }
            .also { requests.clear() }

    private suspend fun sent(companyId: String?): JsonObject {
        val current = read()
        core { json(guest, HttpStatusCode.OK, "ETag" to "\"v2\"") }.use { it.guests.update(current, edit(companyId)) }
        return Json
            .parseToJsonElement(
                requests
                    .single()
                    .body
                    .toByteArray()
                    .decodeToString(),
            ).jsonObject
    }

    @Test
    fun editKeepingTheReadCompanyResendsIt() =
        runTest {
            assertEquals(LINKED, sent(LINKED).getValue("companyId").jsonPrimitive.content)
        }

    @Test
    fun editChoosingAnotherCompanySendsTheChosenOneNotTheRead() =
        runTest {
            assertEquals(OTHER, sent(OTHER).getValue("companyId").jsonPrimitive.content)
        }

    @Test
    fun editChoosingNoCompanyOverAReadCompanySendsExplicitNull() =
        runTest {
            val body = sent(null)
            assertTrue("companyId" in body.keys, "a chave não pode ser omitida")
            assertEquals(JsonNull, body.getValue("companyId"))
        }

    @Test
    fun invalidCompanyIdIsRefusedBeforeTheNetworkWithoutTheValue() =
        runTest {
            val current = read()
            val error =
                core { json(guest) }.use { core ->
                    assertFailsWith<LocalValidationException> { core.guests.update(current, edit("segredo-123")) }
                }
            assertTrue("segredo-123" !in error.message.orEmpty())
            assertTrue(requests.isEmpty())
        }
}
