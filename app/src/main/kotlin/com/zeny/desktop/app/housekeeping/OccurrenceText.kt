package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.types.ExtensibleEnumLabels

/** Os textos de pessoa das ocorrências da Governança (achados e perdidos e danos). */
object OccurrenceText {
    const val TAB_LOST_FOUND = "Achados"
    const val REGISTER_ITEM = "Registrar achado"
    const val EXPIRED = "Prazo de guarda vencido"
    const val EMPTY_ITEMS = "Nenhum achado."
    const val DESCRIPTION = "Descrição"
    const val STORAGE_PLACE = "Local de guarda"
    const val RETURNED_TO = "Devolvido a"
    const val RETURN_TO = "A quem"
    const val REASON = "Motivo"
    const val CONFIRM = "Confirmar"
    const val SUBMIT = "Registrar"
    const val GUEST_DATA_WARNING = HousekeepingText.NOTES_WARNING
    const val RETURN_HINT = "Registre só o nome de quem recebeu o item."
    const val RECORDED_WARNING = "O texto fica gravado no registro."
    const val STALE = "O registro mudou desde a última leitura. Confira e tente de novo."
    const val UNKNOWN_OUTCOME = "Não foi possível confirmar a ação. Atualize antes de tentar de novo."
    const val NEEDS_DESCRIPTION = "Informe a descrição do item."
    const val DESCRIPTION_TOO_LONG = "A descrição passa de 500 caracteres."
    const val NEEDS_STORAGE_PLACE = "Informe o local de guarda."
    const val STORAGE_PLACE_TOO_LONG = "O local de guarda passa de 100 caracteres."
    const val NEEDS_RETURNED_TO = "Informe a quem o item foi devolvido."
    const val RETURNED_TO_TOO_LONG = "O nome de quem recebeu passa de 200 caracteres."
    const val NEEDS_REASON = "Informe o motivo."
    const val REASON_TOO_LONG = "O motivo passa de 500 caracteres."
    const val INVALID = "Confira o local e os textos."
    const val TAB_DAMAGES = "Danos"
    const val REGISTER_DAMAGE = "Registrar dano"
    const val EMPTY_DAMAGES = "Nenhum dano."
    const val ESTIMATED_COST = "Custo estimado"
    const val FINAL_AMOUNT = "Valor final"
    const val TRANSACTION_CODE = "Código de lançamento"
    const val FOLIO = "Conta"
    const val UNLINK = "Retirar o vínculo"
    const val LINKED_RESERVATION = "Reserva vinculada"
    const val NO_RESERVATION = "Sem reserva"
    const val ONLY_WAIVE = "Sem reserva vinculada, o dano só pode ser dispensado."
    const val CHARGE_WARNING = "O lançamento vai à conta escolhida."
    const val REFRESH_BEFORE_CHARGE = "Atualize antes de cobrar."
    const val CHARGED_FOLIO_UNKNOWN = "Conta da reserva"
    const val POSTED = "Lançamento feito na conta."
    const val NEEDS_DAMAGE_DESCRIPTION = "Informe a descrição do dano."
    const val COST_RANGE = "O custo estimado vai de R$ 0,00 a R$ 99.999,99."
    const val NEEDS_FINAL_AMOUNT = "Informe o valor final."
    const val FINAL_AMOUNT_RANGE = "O valor final vai de R$ 0,01 a R$ 99.999,99."
    const val NEEDS_CODE = "Escolha o código de lançamento."
    const val NO_CODES = "Nenhum código de lançamento de cobrança ativo."
    const val NEEDS_FOLIO = "Escolha a conta."
    const val NO_OPEN_FOLIOS = "Nenhuma conta aberta nesta reserva."

    private val lostFoundStatuses =
        ExtensibleEnumLabels(
            mapOf(
                "STORED" to "Guardado",
                "RETURNED" to "Devolvido",
                "DISCARDED" to "Descartado",
                "DONATED" to "Doado",
            ),
        )

    private val damageStatuses =
        ExtensibleEnumLabels(
            mapOf(
                "REPORTED" to "Registrado",
                "REVIEWED" to "Revisado",
                "CHARGED" to "Cobrado",
                "WAIVED" to "Dispensado",
            ),
        )

    private val sources =
        ExtensibleEnumLabels(mapOf("MANUAL" to "Registro manual", "OFFLINE" to "App móvel", "CHECKLIST" to "Checklist"))

    fun lostFoundStatus(value: String): String = lostFoundStatuses.label(value)

    fun damageStatus(value: String): String = damageStatuses.label(value)

    fun source(value: String): String = sources.label(value)

    /** A reserva vinculada pelo código (dado de reserva: só no detalhe, nunca em `toString` nem em log). */
    fun reservation(code: String): String = "Reserva $code"

    /** A conta pelo número, como a M4 ("Conta <número>"). */
    fun folio(number: String): String = "Conta $number"
}
