package com.zeny.desktop.core.error

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Ataque ao `CARD_NUMBER_NOT_ACCEPTED`: o número, em qualquer formato, nunca chega ao texto nem ao log do problema. */
class CardNumberNotAcceptedAttackTest {
    private val digits13 = Regex("\\d{13,}")
    private val spacedOrDashed = Regex("(\\d[ -]?){13,}")

    private fun body(
        detail: String,
        message: String,
        title: String = "Bad Request",
    ) = """{"type":"about:blank","title":"$title","status":400,"code":"CARD_NUMBER_NOT_ACCEPTED",
        "detail":"$detail","errors":[{"field":"notes","message":"$message","code":"CARD_NUMBER_NOT_ACCEPTED"}]}"""

    private val formats = listOf("4111111111111111", "4111 1111 1111 1111", "4111-1111-1111-1111", "4111 1111 1111 111")

    @Test
    fun userMessageDoesNotEchoTheNumberInAnyFormatNeitherInDetailNorInErrors() {
        for (format in formats) {
            val error = ProblemMapper.fromBody(400, body("texto $format enviado", "campo $format"))
            val text = error.userMessage
            assertFalse(digits13.containsMatchIn(text), text)
            assertFalse(spacedOrDashed.containsMatchIn(text), text)
            assertFalse(text.contains("4111"), text)
        }
    }

    @Test
    fun numberInTheTitleDoesNotReachTheUserMessage() {
        val error = ProblemMapper.fromBody(400, body("d", "m", title = "4111111111111111"))
        assertFalse(error.userMessage.contains("4111"), error.userMessage)
    }

    @Test
    fun problemExposesNoNumberInToStringOrExceptionMessage() {
        val error = ProblemMapper.fromBody(400, body("4111111111111111", "4111 1111 1111 1111"))
        assertFalse(error.toString().contains("4111"), error.toString())
        assertFalse(error.message.orEmpty().contains("4111"))
    }

    @Test
    fun theCodeWinsEvenWithAnEmptyOrCodeLikeDetail() {
        for (detail in listOf("", "   ", "CARD_NUMBER_NOT_ACCEPTED")) {
            val text = ErrorCatalog.userMessage(400, "CARD_NUMBER_NOT_ACCEPTED", detail)
            assertTrue(text.contains("número de cartão"), text)
        }
    }
}
