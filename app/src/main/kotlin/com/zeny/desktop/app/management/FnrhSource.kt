package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.FnrhSubmissionPage
import com.zeny.desktop.core.facade.FnrhSubmissionStatus
import com.zeny.desktop.sdk.model.FnrhStatusResponse
import com.zeny.desktop.sdk.model.FnrhSubmissionResponse
import java.time.ZoneId

/** A permissão de ler a fila de envio e o status (e de ver a aba "Fila de envio"). */
internal const val FNRH_SUBMISSIONS_READ = "fnrh.submissions.read"

/** A permissão de ler reservas; sem ela, o código da reserva na fila não abre o detalhe. */
internal const val DETAIL_RESERVATIONS_READ = "reservations.reservations.read"

/** A permissão de reenviar e descartar envios. */
internal const val FNRH_SUBMISSIONS_MANAGE = "fnrh.submissions.manage"

/** A permissão de configurar a integração; com a de ler a fila, abre a seção "FNRH". */
internal const val FNRH_SETTINGS_MANAGE = "fnrh.settings.manage"

/**
 * O que a seção "FNRH" da "Gestão" usa do servidor: o status e a fila de envio (por situação, com cursor), o
 * reenvio e o descarte de um envio e o fuso do hotel. Os erros vêm como `ApiError`.
 */
interface FnrhSource {
    suspend fun status(): FnrhStatusResponse

    suspend fun submissions(
        status: FnrhSubmissionStatus?,
        cursor: String?,
        limit: Int,
    ): FnrhSubmissionPage

    suspend fun retry(id: String): FnrhSubmissionResponse

    suspend fun dismiss(id: String): FnrhSubmissionResponse

    suspend fun hotelZone(): ZoneId?
}
