package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.FnrhSettingsInput
import com.zeny.desktop.core.facade.FnrhSubmissionPage
import com.zeny.desktop.core.facade.FnrhSubmissionStatus
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.UserNames
import com.zeny.desktop.sdk.model.FnrhDomainValueResponse
import com.zeny.desktop.sdk.model.FnrhDomainsRefreshResponse
import com.zeny.desktop.sdk.model.FnrhRequesterResponse
import com.zeny.desktop.sdk.model.FnrhSettingsResponse
import com.zeny.desktop.sdk.model.FnrhStatusResponse
import com.zeny.desktop.sdk.model.FnrhSubmissionResponse
import com.zeny.desktop.sdk.model.UserResponse
import java.time.ZoneId

/** A permissão de ler a fila de envio e o status (e de ver a aba "Fila de envio"). */
internal const val FNRH_SUBMISSIONS_READ = "fnrh.submissions.read"

/** A permissão de ler reservas; sem ela, o código da reserva na fila não abre o detalhe. */
internal const val DETAIL_RESERVATIONS_READ = "reservations.reservations.read"

/** A permissão de reenviar e descartar envios. */
internal const val FNRH_SUBMISSIONS_MANAGE = "fnrh.submissions.manage"

/** A permissão de configurar a integração; com a de ler a fila, abre a seção "FNRH". */
internal const val FNRH_SETTINGS_MANAGE = "fnrh.settings.manage"

/** A permissão de ler os valores dos domínios oficiais (a aba "Domínios"). */
internal const val FNRH_DOMAINS_READ = "fnrh.domains.read"

/**
 * O que a seção "FNRH" da "Gestão" usa do servidor: o status e a fila de envio (por situação, com cursor), o
 * reenvio e o descarte de um envio, o fuso do hotel, a configuração (com `ETag`), os solicitantes, os domínios e os
 * usuários para escolher e nomear o solicitante. Os erros vêm como `ApiError`; `users` e `userNames` exigem
 * `iam.users.read`.
 */
@Suppress("TooManyFunctions") // uma função por operação que as abas da seção usam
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

    suspend fun settings(): RegistryVersion<FnrhSettingsResponse>

    suspend fun updateSettings(
        etag: String,
        input: FnrhSettingsInput,
    ): RegistryVersion<FnrhSettingsResponse>

    suspend fun clearCredentials(etag: String): RegistryVersion<FnrhSettingsResponse>

    suspend fun requesters(): List<FnrhRequesterResponse>

    suspend fun setRequester(
        userId: String,
        cpf: String,
    ): FnrhRequesterResponse

    suspend fun deactivateRequester(userId: String)

    suspend fun domainValues(domain: String): List<FnrhDomainValueResponse>

    suspend fun refreshDomains(): FnrhDomainsRefreshResponse

    suspend fun users(): List<UserResponse>

    suspend fun userNames(): UserNames
}
