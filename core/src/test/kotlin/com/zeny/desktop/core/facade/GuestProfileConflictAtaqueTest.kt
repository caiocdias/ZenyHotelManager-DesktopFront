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
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val GUEST_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val DOC_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val ETAG = "\"v7\""
private const val FULL_NAME = "Fulana Conflito Fictícia"
private const val CONCURRENT = "Outra operação mexeu neste registro ao mesmo tempo. Tente de novo."

/**
 * Ataque do testador (M5 E01, segunda rodada) à fachada do perfil: o `409 CONCURRENT_UPDATE` nas três escritas que
 * sobem a versão e o perfil com `status`, `gender` ou tipo de documento fora dos enums fechados do contrato (ADR 0007),
 * que vira `IncompatibleResponse` sem `code` cru nem dado pessoal. Só dados fictícios.
 */
class GuestProfileConflictAtaqueTest {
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
        status: String = "ACTIVE",
        gender: String = "FEMALE",
        documentType: String = "CPF",
    ) = """{"createdAt":"2026-11-12T10:00:00Z","documents":[{"createdAt":"2026-11-12T10:00:00Z","id":"$DOC_ID",
        "issuingCountry":"BR","maskedNumber":"***.456.789-**","type":"$documentType"}],
        "fullName":"$FULL_NAME","gender":"$gender","hasSensitiveData":false,"id":"$GUEST_ID","preferences":{},
        "residenceCountry":"BR","status":"$status","updatedAt":"2026-11-12T10:00:00Z","vip":false}"""

    private suspend fun current(): GuestVersion {
        val version = core { json(guest(), HttpStatusCode.OK, "ETag" to ETAG) }.use { it.guests.profile(GUEST_ID) }
        requests.clear()
        return version
    }

    private fun edit() =
        GuestProfileEdit(
            fullName = FULL_NAME,
            socialName = null,
            email = null,
            phone = null,
            birthDate = null,
            nationality = null,
            residenceCountry = "BR",
            gender = "FEMALE",
            genderDescription = null,
            notes = null,
            vip = false,
            address = null,
            preferences = GuestPreferencesInput(null, null, null),
            dietaryRestrictions = null,
            companyId = null,
        )

    private fun Throwable.chain(): Sequence<Throwable> = generateSequence(this) { it.cause }

    private fun assertConcurrent(error: ApiError.Problem) {
        assertEquals(409, error.status)
        assertEquals("CONCURRENT_UPDATE", error.code)
        assertEquals(CONCURRENT, error.userMessage)
        assertFalse("CONCURRENT_UPDATE" in error.userMessage, error.userMessage)
        assertFalse("detalhe" in error.userMessage, error.userMessage)
        assertEquals(1, requests.size, "a escrita sem Idempotency-Key foi repetida sozinha")
        requests.clear()
    }

    @Test
    fun concurrentUpdateOnProfilePutIsTypedWithTheCatalogMessage() =
        runTest {
            val read = current()
            core { problem(HttpStatusCode.Conflict, "CONCURRENT_UPDATE") }.use { core ->
                assertConcurrent(assertFailsWith<ApiError.Problem> { core.guests.update(read, edit()) })
            }
        }

    @Test
    fun concurrentUpdateOnAddDocumentIsTypedWithTheCatalogMessage() =
        runTest {
            core { problem(HttpStatusCode.Conflict, "CONCURRENT_UPDATE") }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> {
                        core.guests.addDocument(GUEST_ID, GuestDocumentInput("RG", "123456789", null))
                    }
                assertConcurrent(error)
            }
        }

    @Test
    fun concurrentUpdateOnRemoveDocumentIsTypedWithTheCatalogMessage() =
        runTest {
            core { problem(HttpStatusCode.Conflict, "CONCURRENT_UPDATE") }.use { core ->
                assertConcurrent(assertFailsWith<ApiError.Problem> { core.guests.removeDocument(GUEST_ID, DOC_ID) })
            }
        }

    @Test
    fun profileWithStatusOutsideTheClosedEnumIsIncompatible() =
        runTest {
            assertIncompatibleRead(guest(status = "ARCHIVED_X"), "ARCHIVED_X")
        }

    @Test
    fun profileWithGenderOutsideTheClosedEnumIsIncompatible() =
        runTest {
            assertIncompatibleRead(guest(gender = "NONBINARY_X"), "NONBINARY_X")
        }

    @Test
    fun profileWithDocumentTypeOutsideTheClosedEnumIsIncompatible() =
        runTest {
            assertIncompatibleRead(guest(documentType = "DNI_X"), "DNI_X")
        }

    @Test
    fun writeResponsesWithAnEnumOutsideTheContractAreIncompatible() =
        runTest {
            val read = current()
            val odd = guest(status = "ARCHIVED_X")
            core { json(odd, HttpStatusCode.OK, "ETag" to "\"v8\"") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.guests.update(read, edit()) }
                assertFailsWith<ApiError.IncompatibleResponse> {
                    core.guests.addDocument(GUEST_ID, GuestDocumentInput("RG", "123456789", null))
                }
                assertFailsWith<ApiError.IncompatibleResponse> { core.guests.removeDocument(GUEST_ID, DOC_ID) }
            }
        }

    @Test
    fun searchPageWithStatusOutsideTheClosedEnumIsIncompatible() =
        runTest {
            core { json("""{"items":[${guest(status = "ARCHIVED_X")}]}""") }.use { core ->
                val error = assertFailsWith<ApiError.IncompatibleResponse> { core.guests.searchPage("Fulana", null) }
                assertFalse(error.chain().any { FULL_NAME in it.toString() }, "o nome do hóspede vazou no erro")
            }
        }

    private suspend fun assertIncompatibleRead(
        body: String,
        unknown: String,
    ) {
        core { json(body, HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
            val error = assertFailsWith<ApiError.IncompatibleResponse> { core.guests.profile(GUEST_ID) }
            assertTrue(error.userMessage.isNotBlank())
            assertFalse(unknown in error.userMessage, error.userMessage)
            for (link in error.chain()) {
                assertFalse(FULL_NAME in link.toString(), "o nome do hóspede vazou em ${link::class.simpleName}")
                assertFalse(FULL_NAME in link.stackTraceToString(), "o nome do hóspede vazou na pilha")
            }
        }
    }
}
