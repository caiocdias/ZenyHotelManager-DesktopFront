package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.PurgeModes
import com.zeny.desktop.core.types.ExtensibleEnumLabels

private val MODE_LABELS =
    ExtensibleEnumLabels(
        mapOf(
            PurgeModes.OFF to "Desligado — o job não roda",
            PurgeModes.SIMULATE to "Simulação — o job só conta, sem apagar",
            PurgeModes.PURGE to "Expurgo — o job apaga os dados vencidos",
        ),
    )

/** Os textos da seção "Expurgo de dados sensíveis". Modo desconhecido do servidor aparece como "Outro (VALOR)". */
object PurgeSimulationText {
    const val SECTION = "Expurgo de dados sensíveis"
    const val TITLE = "Simulação do expurgo dos dados sensíveis da FNRH"
    const val NOTICE =
        "Esta consulta só conta: nenhum dado é apagado. Cada simulação fica registrada na trilha de auditoria."
    const val NOTE = "Ligar ou mudar o modo é configuração do servidor."
    const val MODE = "Modo do job"
    const val RETENTION = "Prazo"
    const val CAP = "Teto da FNRH"
    const val CUTOFF = "Instante de corte"
    const val SIMULATE_AGAIN = "Simular de novo"
    const val RETRY = "Tentar de novo"

    fun mode(value: String): String = MODE_LABELS.label(value)

    fun retention(days: Long): String = "$days dias depois do último check-out ou da gravação do dado"

    fun cap(days: Long): String = "$days dias a mais para uma submissão da FNRH com falha"
}

/** Uma contagem da simulação, com o rótulo e a explicação em pt-BR. */
data class PurgeCount(
    val key: String,
    val label: String,
    val explanation: String,
    val value: Int,
)
