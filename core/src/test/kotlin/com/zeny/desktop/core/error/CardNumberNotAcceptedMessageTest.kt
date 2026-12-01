package com.zeny.desktop.core.error

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** `CARD_NUMBER_NOT_ACCEPTED` chega com o texto enviado no `detail` e em `errors[].message`: a tela nunca o mostra. */
class CardNumberNotAcceptedMessageTest {
    private val body =
        """{"type":"about:blank","title":"Bad Request","status":400,"code":"CARD_NUMBER_NOT_ACCEPTED",
        "detail":"O valor 4111111111111111 parece um número de cartão.",
        "errors":[{"field":"notes","message":"4111 1111 1111 1111 não é aceito","code":"CARD_NUMBER_NOT_ACCEPTED"}]}"""

    private val longDigitRun = Regex("\\d{13,}")

    @Test
    fun messageSaysTheTextLooksLikeACardNumberAndCardNumbersAreNotAccepted() {
        val message = assertNotNull(ErrorCatalog.message("CARD_NUMBER_NOT_ACCEPTED"))
        assertTrue(message.contains("parece um número de cartão"), message)
        assertTrue(message.contains("não aceita número de cartão"), message)
    }

    @Test
    fun displayedTextOfTheProblemNeverEchoesTheCardNumber() =
        runTest {
            val engine =
                MockEngine {
                    respond(
                        body,
                        HttpStatusCode.BadRequest,
                        headersOf(HttpHeaders.ContentType, "application/problem+json"),
                    )
                }
            val response = HttpClient(engine) { expectSuccess = false }.use { it.get("http://x/y") }

            val error = ProblemMapper.fromResponse(response)

            assertFalse(longDigitRun.containsMatchIn(error.userMessage), error.userMessage)
            assertFalse(error.userMessage.contains("4111"), error.userMessage)
            assertTrue(error.userMessage.contains("número de cartão"), error.userMessage)
        }

    @Test
    fun catalogMessageForTheCodeIgnoresTheDetail() {
        val text = ErrorCatalog.userMessage(400, "CARD_NUMBER_NOT_ACCEPTED", "4111111111111111")
        assertFalse(longDigitRun.containsMatchIn(text), text)
    }
}
