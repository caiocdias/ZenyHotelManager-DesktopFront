package com.zeny.desktop.app.management

import kotlin.test.Test
import kotlin.test.assertEquals

class FnrhTextTest {
    @Test
    fun operationsStatusesAndFailuresInPortuguese() {
        assertEquals("Check-in", FnrhText.operation("CHECK_IN"))
        assertEquals("Não comparecimento", FnrhText.operation("NO_SHOW"))
        assertEquals("Inválida", FnrhText.status("INVALID"))
        assertEquals("Descartada", FnrhText.status("DISMISSED"))
        assertEquals("Serviço indisponível", FnrhText.failure("UNAVAILABLE"))
        assertEquals("Não comparecimento no serviço", FnrhText.failure("REMOTE_NO_SHOW"))
        assertEquals("Homologação", FnrhText.environment("HOMOLOGATION"))
        assertEquals("Produção", FnrhText.environment("PRODUCTION"))
        assertEquals("Nome: obrigatório", FnrhText.error("person.name", "REQUIRED"))
    }

    @Test
    fun unknownValueShowsOther() {
        assertEquals("Outro (X)", FnrhText.operation("X"))
        assertEquals("Outro (X)", FnrhText.status("X"))
        assertEquals("Outro (X)", FnrhText.failure("X"))
        assertEquals("Outro (SANDBOX)", FnrhText.environment("SANDBOX"))
        assertEquals("Outro (X)", FnrhText.errorField("X"))
        assertEquals("Outro (Y)", FnrhText.errorCode("Y"))
        assertEquals("Outro (a.b): Outro (Z)", FnrhText.error("a.b", "Z"))
    }

    @Test
    fun integrationStates() {
        assertEquals("Não configurada", FnrhText.integration(configured = false, enabled = false))
        assertEquals("Configurada, desligada", FnrhText.integration(configured = true, enabled = false))
        assertEquals("Ligada", FnrhText.integration(configured = true, enabled = true))
    }
}
