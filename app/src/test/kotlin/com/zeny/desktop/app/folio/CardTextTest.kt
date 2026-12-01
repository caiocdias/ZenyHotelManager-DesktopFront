package com.zeny.desktop.app.folio

import com.zeny.desktop.sdk.model.CardResponse
import com.zeny.desktop.sdk.model.PaymentResponse
import de.quati.kotlin.util.Option
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Os textos do cartão do servidor: modo, verificação e a linha da venda. */
class CardTextTest {
    @Test
    fun knownModesAndVerificationsHaveTheirLabels() {
        assertEquals("Smart POS", CardText.mode("SMART_POS"))
        assertEquals("TEF", CardText.mode("TEF"))
        assertEquals("confirmado pelo provedor", CardText.verification("PROVIDER_CONFIRMED"))
        assertEquals("não verificado", CardText.verification("UNVERIFIED"))
    }

    @Test
    fun unknownValuesShowAsOther() {
        assertEquals("Outro (NFC)", CardText.mode("NFC"))
        assertEquals("Outro (MAYBE)", CardText.verification("MAYBE"))
    }

    @Test
    fun saleJoinsTheKnownPartsAndOmitsTheNullOnes() {
        assertEquals(
            "Smart POS · RECEPCAO_01 · confirmado pelo provedor",
            CardText.sale(cardOf("SMART_POS", terminal = "RECEPCAO_01", verification = "PROVIDER_CONFIRMED")),
        )
        assertEquals("TEF · não verificado", CardText.sale(cardOf("TEF", verification = "UNVERIFIED")))
        assertEquals("TEF", CardText.sale(cardOf("TEF")))
        assertEquals("Outro (NFC) · Outro (X)", CardText.sale(cardOf("NFC", verification = "X")))
    }

    @Test
    fun saleIsNullWithoutCard() {
        assertNull(CardText.sale(null))
    }
}

/** O cartão do servidor com só o que o teste varia. */
fun cardOf(
    mode: String,
    terminal: String? = null,
    verification: String? = null,
) = CardResponse(
    chargeStatus = "SUCCEEDED",
    mode = mode,
    terminalId = terminal?.let { Option.Some(it) } ?: Option.Undefined,
    verification = verification?.let { Option.Some(it) } ?: Option.Undefined,
)

/** O pagamento com o `card` do servidor. */
fun PaymentResponse.withCard(card: CardResponse) = copy(card = Option.Some(card))
