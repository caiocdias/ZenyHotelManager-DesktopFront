package com.zeny.desktop.sdk

import com.zeny.desktop.sdk.client.PaymentsApi
import com.zeny.desktop.sdk.model.PixWebhookRequest
import de.quati.ogen.client.ktor.HttpClientOgen
import de.quati.ogen.client.ktor.ogenAuthAttr
import de.quati.ogen.core.SecurityRequirementObject
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Caracterização do webhook Pix: `receivePixWebhook` é a única operação que declara `paymentsWebhookToken`, e
 * não declara `bearerAuth`. O front não o chama (o `401` dele, com o token do usuário, viraria `SessionEnded`).
 */
class SdkPaymentsWebhookTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val requests = mutableListOf<HttpRequestData>()

    private fun client(): HttpClientOgen {
        val engine =
            MockEngine { request ->
                requests += request
                respond("", HttpStatusCode.NoContent)
            }
        val http = HttpClient(engine) { install(ContentNegotiation) { json(json) } }
        return HttpClientOgen.Base(http, "http://servidor.teste", {}, json)
    }

    private fun securitySchemesOf(request: HttpRequestData) =
        request.attributes[ogenAuthAttr].flatMap { it.requirements }.map { (it as SecurityRequirementObject.Http).name }

    private val contract by lazy { File("../api/openapi.yaml").readText() }
    private val paths by lazy { contract.substringAfter("\npaths:\n").substringBefore("\ncomponents:\n") }
    private val operationId = Regex("(?m)^ {6}operationId: (\\S+)$")

    private fun operationBlocks() = paths.split(Regex("(?m)^ {4}(?:get|post|put|delete|patch):\\n")).drop(1)

    /** `operationId` -> esquemas do `security:` próprio da operação; ausente do mapa = herda o global. */
    private fun declaredSecurityByOperation(): Map<String, List<String>> {
        val operations = operationBlocks()
        val security = Regex("(?m)^ {6}security:(?: \\[])?\\n((?: {6}- .*\\n)*)")
        val scheme = Regex("- (\\w+): \\[]")
        return operations
            .mapNotNull { block ->
                val id = operationId.find(block)?.groupValues?.get(1) ?: return@mapNotNull null
                val declared = security.find(block) ?: return@mapNotNull null
                id to scheme.findAll(declared.groupValues[1]).map { it.groupValues[1] }.toList()
            }.toMap()
    }

    @Test
    fun receivePixWebhookDeclaresPaymentsWebhookTokenAndNotBearerAuth() =
        runBlocking {
            PaymentsApi(client()).prepareReceivePixWebhook("pix", PixWebhookRequest(pix = emptyList())).execute()

            assertEquals(listOf("paymentsWebhookToken"), securitySchemesOf(requests.single()))
        }

    @Test
    fun receivePixWebhookIsTheOnlyOperationWithPaymentsWebhookToken() {
        val declared = declaredSecurityByOperation()

        val withScheme = declared.filterValues { "paymentsWebhookToken" in it }.keys
        assertEquals(setOf("receivePixWebhook", "receiveTerminalWebhook"), withScheme)
        assertEquals(listOf("paymentsWebhookToken"), declared["receivePixWebhook"])
    }

    /**
     * Piso do leitor por indentação (testador): ele tem de achar as 415 operações do pin (as mesmas que o
     * `SdkAttackTest` amarra), cada `operationId` do arquivo inteiro, cada `security:` próprio e cada esquema
     * listado neles. Se uma mudança de forma do YAML o fizer ler de menos, isto fica vermelho antes que a
     * exclusividade do `paymentsWebhookToken` passe por não ter lido a operação.
     */
    @Test
    fun securityParserReadsEveryOperationAndEverySecurityBlockOfTheContract() {
        val parsedIds = operationBlocks().mapNotNull { operationId.find(it)?.groupValues?.get(1) }
        val declared = declaredSecurityByOperation()

        assertEquals(EXPECTED_OPERATIONS, parsedIds.size)
        assertEquals(Regex("(?m)^\\s+operationId: ").findAll(contract).count(), parsedIds.toSet().size)
        assertEquals(Regex("(?m)^ {6}security:").findAll(paths).count(), declared.size)
        assertEquals(Regex("(?m)^ {6}- \\w+: \\[]$").findAll(paths).count(), declared.values.sumOf { it.size })
        assertTrue(declared.values.flatten().containsAll(listOf("paymentsWebhookToken", "printAgentToken")))
    }

    private companion object {
        const val EXPECTED_OPERATIONS = 426
    }
}
