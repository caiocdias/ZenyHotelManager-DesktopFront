package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.types.ExtensibleEnumLabels

/** Os textos de pessoa das ocorrências da Governança (achados e perdidos). */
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

    private val lostFoundStatuses =
        ExtensibleEnumLabels(
            mapOf(
                "STORED" to "Guardado",
                "RETURNED" to "Devolvido",
                "DISCARDED" to "Descartado",
                "DONATED" to "Doado",
            ),
        )

    private val sources =
        ExtensibleEnumLabels(mapOf("MANUAL" to "Registro manual", "OFFLINE" to "App móvel", "CHECKLIST" to "Checklist"))

    fun lostFoundStatus(value: String): String = lostFoundStatuses.label(value)

    fun source(value: String): String = sources.label(value)
}
