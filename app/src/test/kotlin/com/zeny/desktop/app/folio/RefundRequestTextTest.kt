package com.zeny.desktop.app.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RefundRequestTextTest {
    @Test
    fun statusLabels() {
        assertEquals("Aguardando o provedor", RefundRequestText.status("AWAITING_REFUND"))
        assertEquals("A alocar", RefundRequestText.status("UNALLOCATED"))
        assertEquals("Devolvida", RefundRequestText.status("RECORDED"))
        assertEquals("Recusada pelo provedor", RefundRequestText.status("FAILED"))
        assertEquals("Outro (X)", RefundRequestText.status("X"))
    }

    @Test
    fun failureUsesTheCatalogOrTheGenericText() {
        assertEquals("A conta já está fechada.", RefundRequestText.failure("FOLIO_CLOSED"))
        assertEquals("O provedor recusou a devolução.", RefundRequestText.failure("NAO_EXISTE_NO_CATALOGO"))
        assertEquals(
            "O provedor não realizou a devolução, e o valor voltou ao reembolsável.",
            RefundRequestText.failure("PROVIDER_NOT_DONE"),
        )
        assertNull(RefundRequestText.failure(null))
    }
}
