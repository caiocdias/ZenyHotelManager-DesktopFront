package com.zeny.desktop.sdk

import com.zeny.desktop.sdk.client.PaymentsApi
import com.zeny.desktop.sdk.model.TerminalWebhookRequest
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
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Caracterização do webhook do terminal: `receiveTerminalWebhook` declara `paymentsWebhookToken` e não
 * `bearerAuth`, como o Pix. O front não o chama (o `401` dele, com o token do usuário, viraria `SessionEnded`).
 */
class SdkTerminalWebhookTest {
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

    @Test
    fun receiveTerminalWebhookDeclaresPaymentsWebhookTokenAndNotBearerAuth() =
        runBlocking {
            PaymentsApi(client()).prepareReceiveTerminalWebhook("TERMINAL", TerminalWebhookRequest()).execute()

            val schemes = requests.single().attributes[ogenAuthAttr].flatMap { it.requirements }
            assertEquals(listOf("paymentsWebhookToken"), schemes.map { (it as SecurityRequirementObject.Http).name })
        }
}
