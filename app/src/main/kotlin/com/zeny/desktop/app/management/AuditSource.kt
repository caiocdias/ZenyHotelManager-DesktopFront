package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.AuditFilter
import com.zeny.desktop.core.facade.AuditPage
import com.zeny.desktop.core.facade.UserNames
import com.zeny.desktop.sdk.model.UserResponse
import java.time.ZoneId

/** A permissão de ler a trilha de auditoria (e de ver a seção "Auditoria"). */
internal const val AUDIT_READ = "audit.read"

/**
 * O que a seção "Auditoria" da "Gestão" usa do servidor: as entradas por página (do cursor, das mais novas para as
 * mais antigas), os usuários para o filtro "Quem agiu", os nomes para as linhas e o fuso do hotel. Os erros vêm como
 * `ApiError`; `users` e `userNames` exigem `iam.users.read`.
 */
interface AuditSource {
    suspend fun entries(
        filter: AuditFilter,
        cursor: String?,
        limit: Int,
    ): AuditPage

    suspend fun users(): List<UserResponse>

    suspend fun userNames(): UserNames

    suspend fun hotelZone(): ZoneId?
}
