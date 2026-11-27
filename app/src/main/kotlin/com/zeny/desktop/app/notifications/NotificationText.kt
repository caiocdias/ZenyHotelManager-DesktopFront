package com.zeny.desktop.app.notifications

import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.design.feedback.errorMessage
import java.time.ZoneId

private const val BADGE_LIMIT = 99

/** Textos puros do sino e do painel (pt-BR); sem estado. Nenhum deles carrega o título nem o corpo. */
object NotificationText {
    const val GENERIC_TYPE = "Aviso"
    const val UNKNOWN_READ_RESULT = "Não foi possível confirmar a leitura."
    const val EMPTY = "Nenhuma notificação."
    const val DISCONNECTED = "As notificações pararam de se atualizar."
    const val UNKNOWN_PREFERENCES_RESULT = "Não foi possível confirmar as preferências."
    const val MANDATORY = "Obrigatório"
    private const val NO_TIME = "—"

    /** O número do sino: zero (ou ainda não lido) esconde; acima de 99, "99+". */
    fun badge(count: Int?): String? =
        when {
            count == null || count <= 0 -> null
            count > BADGE_LIMIT -> "$BADGE_LIMIT+"
            else -> count.toString()
        }

    /** A `description` do tipo, como as preferências do servidor a dão; tipo fora delas é "Aviso". */
    fun typeLabel(
        type: String,
        labels: Map<String, String>,
    ): String = labels[type]?.takeIf { it.isNotBlank() } ?: GENERIC_TYPE

    /** O instante no fuso do hotel; sem fuso (ou ilegível), "—". */
    fun time(
        iso: String,
        zone: ZoneId?,
    ): String = ReceptionText.instant(iso, zone) ?: NO_TIME

    /** A leitura que falhou: o `code` conhecido mostra a mensagem do catálogo; o resultado desconhecido, o aviso. */
    fun readFailure(error: ApiError): String =
        when (error) {
            is ApiError.Problem -> errorMessage(error)
            else -> UNKNOWN_READ_RESULT
        }
}
