package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.json
import com.zeny.desktop.core.types.Money
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val CNPJ = "12345678000199"
private val CONTRACT_MONEY = Regex("""^-?\d+(\.\d{1,2})?$""")

/**
 * Ataque do testador (M5 E04) à `CompaniesFacade`: o limite de crédito com mais de 2 casas e o filtro de nome que
 * cai abaixo do mínimo depois do aparo. Só dados fictícios.
 */
class CompaniesFacadeAtaqueTest {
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

    private val company =
        """{"active":true,"cnpj":"$CNPJ","createdAt":"2026-11-01T10:00:00Z","id":"$ID",
        "legalName":"Razão Fictícia Ltda","updatedAt":"2026-11-01T10:00:00Z"}"""

    private fun edit(creditLimit: Money?) =
        CompanyEdit(
            legalName = "Razão Fictícia Ltda",
            tradeName = null,
            cnpj = CNPJ,
            stateRegistration = null,
            municipalRegistration = null,
            email = null,
            billingEmail = null,
            phone = null,
            contactName = null,
            creditLimit = creditLimit,
        )

    @Test
    fun creditLimitWithMoreThanTwoSignificantDecimalsIsRefusedBeforeTheNetwork() =
        runTest {
            core { json(company, HttpStatusCode.Created, "ETag" to "\"1\"") }.use { core ->
                listOf("1.234", "0.005", "10.001").forEach { text ->
                    val error =
                        assertFailsWith<LocalValidationException>(text) {
                            core.companies.create(edit(Money(BigDecimal(text))))
                        }
                    assertFalse(text in error.message.orEmpty(), "o valor não vai na mensagem")
                }
            }
            assertTrue(requests.isEmpty(), "nada vai à rede")
        }

    @Test
    fun creditLimitSentAlwaysMatchesTheContractFormat() =
        runTest {
            val limits = listOf("1500.500", "1500.50", "1500.5", "1500", "0", "1E+3", "0.10", "1500.000")
            limits.forEach { text ->
                requests.clear()
                core { json(company, HttpStatusCode.Created, "ETag" to "\"1\"") }.use { core ->
                    core.companies.create(edit(Money(BigDecimal(text))))
                }
                val sent =
                    Json
                        .parseToJsonElement(
                            requests
                                .single()
                                .body
                                .toByteArray()
                                .decodeToString(),
                        ).jsonObject
                        .getValue("creditLimit")
                        .jsonPrimitive
                        .content
                val reason = "o limite '$text' foi enviado como '$sent', fora do formato do contrato"
                assertTrue(CONTRACT_MONEY.matches(sent), reason)
            }
        }

    @Test
    fun searchNameThatFallsBelowTwoCharactersAfterTrimmingIsNotSent() =
        runTest {
            val page = """{"items":[]}"""
            listOf("  a  ", "   ", "\t\n", " ", "").forEach { typed ->
                requests.clear()
                core { json(page) }.use { it.companies.search(typed, null, null, null) }
                assertFalse(
                    "name" in
                        requests
                            .single()
                            .url.parameters
                            .names(),
                    "para '$typed'",
                )
            }
            requests.clear()
            core { json(page) }.use { it.companies.search("  ab  ", null, null, null) }
            assertEquals("ab", requests.single().url.parameters["name"])
        }

    @Test
    fun activeCompanyPageNameThatFallsBelowTwoCharactersAfterTrimmingIsNotSent() =
        runTest {
            val page = """{"items":[]}"""
            core { json(page) }.use { it.companies.activeCompanyPage("  a ", null) }
            val query = requests.single().url.parameters
            assertFalse("name" in query.names())
            assertEquals("true", query["active"])
        }
}
