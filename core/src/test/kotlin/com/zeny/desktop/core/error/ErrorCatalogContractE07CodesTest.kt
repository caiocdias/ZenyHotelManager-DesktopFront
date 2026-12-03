package com.zeny.desktop.core.error

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Os 14 códigos que entraram com o contrato de 28e69a9fb17e (caução integrada, estorno TEF e saída tardia). */
class ErrorCatalogContractE07CodesTest {
    private val newCodes =
        listOf(
            "CARD_AUTHORIZATION_EXPIRED",
            "CARD_AUTHORIZATION_MODE_NOT_SUPPORTED",
            "CARD_AUTHORIZATION_NOT_ACTIVE",
            "CARD_AUTHORIZATION_REQUEST_NOT_FOUND",
            "CARD_AUTHORIZATION_REQUEST_NOT_TEF",
            "CARD_CAPTURE_EXCEEDS_AUTHORIZED",
            "CARD_CAPTURE_IN_PROGRESS",
            "CARD_RELEASE_IN_PROGRESS",
            "DEPOSIT_SETTLEMENT_IN_PROGRESS",
            "LATE_CHECK_OUT_ALREADY_POSTED",
            "REFUND_PARTIAL_NOT_SUPPORTED",
            "REFUND_REQUEST_NOT_TEF",
            "REFUND_REQUIRES_PROVIDER",
            "TEF_REFUND_EXPIRED",
        )

    private fun msg(code: String) = assertNotNull(ErrorCatalog.message(code), "sem mensagem para $code")

    @Test
    fun everyNewCodeIsInTheContractAndHasADistinctPortugueseSentence() {
        val contract = ContractErrorCodes.all()
        assertEquals(14, newCodes.size)
        assertEquals(emptyList(), newCodes.filter { it !in contract }, "código fora do contrato")
        val messages = newCodes.map { msg(it) }
        assertEquals(newCodes.size, messages.toSet().size, "mensagens repetidas")
        for ((code, text) in newCodes.zip(messages)) {
            assertTrue(text.first().isUpperCase() && text.endsWith("."), "$code: $text")
        }
    }

    @Test
    fun refundRequiresProviderSendsTheOperatorToTheProviderRefundWithoutACardAction() {
        val text = msg("REFUND_REQUIRES_PROVIDER")
        assertEquals(
            "Este recebimento entrou por um provedor integrado; a devolução é feita pelo provedor " +
                "(“Devolver pelo provedor”).",
            text,
        )
        assertFalse(text.contains("cartão", ignoreCase = true), text)
    }

    @Test
    fun lateCheckOutAlreadyPostedSaysTheDepositSettlementPostedItWithAnotherValue() {
        assertEquals(
            "A saída tardia já foi lançada pelo acerto da caução com outro valor.",
            msg("LATE_CHECK_OUT_ALREADY_POSTED"),
        )
    }

    @Test
    fun foliCloseBlockedByAnActiveDepositKeepsAnExistingCodeWithAMessage() {
        assertTrue(msg("FOLIO_HAS_ACTIVE_PRE_AUTHORIZATION").contains("pré-autorização"))
    }
}
