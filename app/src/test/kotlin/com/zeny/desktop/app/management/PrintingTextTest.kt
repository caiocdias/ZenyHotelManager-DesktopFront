package com.zeny.desktop.app.management

import kotlin.test.Test
import kotlin.test.assertEquals

class PrintingTextTest {
    @Test
    fun kindsStatusesAndDocumentsAreInPortuguese() {
        assertEquals("Térmica (ESC/POS)", PrintingText.kind("THERMAL_ESCPOS"))
        assertEquals("A4 (PDF)", PrintingText.kind("A4_PDF"))
        assertEquals("Outro (LASER)", PrintingText.kind("LASER"))
        assertEquals("Enviado ao agente", PrintingText.status("SENT"))
        assertEquals("Outro (HELD)", PrintingText.status("HELD"))
        assertEquals("Extrato da conta", PrintingText.document("billing.statement"))
        assertEquals("Outro (x.y)", PrintingText.document("x.y"))
    }

    @Test
    fun failureUsesTheCatalogOrTheCode() {
        assertEquals("A impressora está desativada.", PrintingText.failure("PRINTER_INACTIVE"))
        assertEquals("Falhou (NOVO)", PrintingText.failure("NOVO"))
    }
}
