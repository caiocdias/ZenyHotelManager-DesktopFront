package com.zeny.desktop.app.management

import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class PaymentProvidersTextTest {
    private val zone = ZoneId.of("America/Sao_Paulo")

    @Test
    fun environmentsAndOutcomesHavePortugueseLabels() {
        assertEquals("Homologação", PaymentProvidersText.environment("HOMOLOGATION"))
        assertEquals("Produção", PaymentProvidersText.environment("PRODUCTION"))
        assertEquals("Outro (SANDBOX)", PaymentProvidersText.environment("SANDBOX"))
        assertEquals("Resultado incerto", PaymentProvidersText.failure("UNKNOWN_OUTCOME"))
        assertEquals("Recusado pelo provedor (dados inválidos)", PaymentProvidersText.failure("VALIDATION"))
        assertEquals("Outro (NOVO)", PaymentProvidersText.failure("NOVO"))
    }

    @Test
    fun requestStatusesAndOperationsHavePortugueseLabels() {
        assertEquals("Encerrado", PaymentProvidersText.status("DISMISSED"))
        assertEquals("Cobrança Pix", PaymentProvidersText.operation("CREATE_PIX_CHARGE"))
        assertEquals("Devolução", PaymentProvidersText.operation("REFUND"))
        assertEquals("Operação no terminal", PaymentProvidersText.operation("START_TERMINAL_OPERATION"))
        assertEquals("Cancelamento no terminal", PaymentProvidersText.operation("CANCEL_TERMINAL_OPERATION"))
        assertEquals("Captura da pré-autorização", PaymentProvidersText.operation("CAPTURE_TERMINAL_AUTHORIZATION"))
        assertEquals("Outro (X)", PaymentProvidersText.operation("X"))
    }

    @Test
    fun integrationReadsAsAPerson() {
        assertEquals("Não configurado", PaymentProvidersText.integration(configured = false, enabled = true))
        assertEquals("Configurado, desligado", PaymentProvidersText.integration(configured = true, enabled = false))
        assertEquals("Ligado", PaymentProvidersText.integration(configured = true, enabled = true))
    }

    @Test
    fun callsUseTheHotelZoneOrSayNone() {
        assertEquals(
            listOf("Nenhuma chamada registrada"),
            PaymentProvidersText.calls(null, null, null, zone),
        )
        assertEquals(
            listOf("Último sucesso: 10/11/2026 09:00", "Última falha: nenhuma"),
            PaymentProvidersText.calls("2026-11-10T12:00:00Z", null, null, zone),
        )
    }

    @Test
    fun countsAreLabelledBySituation() {
        assertEquals(
            listOf("Pendente: 1", "Enviado: 2", "Falhou: 3", "Encerrado: 4", "Em envio: 5"),
            PaymentProvidersText.counts(1, 2, 3, 4, 5),
        )
    }
}
