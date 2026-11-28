package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.CreateUserInput
import com.zeny.desktop.core.facade.PasswordReset
import com.zeny.desktop.core.facade.PinReset
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RoleInput
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.PermissionResponse
import com.zeny.desktop.sdk.model.RoleResponse
import com.zeny.desktop.sdk.model.SessionResponse
import com.zeny.desktop.sdk.model.UserResponse
import java.time.ZoneId

/** A permissão de ver a seção "Perfis de acesso" da "Gestão" e de abrir um perfil. */
internal const val IAM_ROLES_READ = "iam.roles.read"

/** A permissão de criar, editar, duplicar, desativar e reativar perfis; sem ela, a seção fica só leitura. */
internal const val IAM_ROLES_MANAGE = "iam.roles.manage"

/** A permissão de ler o catálogo de permissões; sem ela, o editor de concessões abre só leitura. */
internal const val IAM_PERMISSIONS_READ = "iam.permissions.read"

/** A permissão de ver a seção "Usuários" da "Gestão" e de abrir um usuário. */
internal const val IAM_USERS_READ = "iam.users.read"

/** A permissão de criar, editar, redefinir senha e PIN, desativar e reativar usuários; sem ela, só leitura. */
internal const val IAM_USERS_MANAGE = "iam.users.manage"

/** A permissão de ver e revogar as sessões de um usuário. */
internal const val IAM_SESSIONS_MANAGE = "iam.sessions.manage"

/**
 * O que a "Gestão" usa da administração de acesso: o catálogo de permissões, os perfis (roles) e os usuários. As
 * listas vêm inteiras (ativos e inativos); a leitura de um perfil ou usuário traz o `ETag`, que a alteração devolve no
 * `If-Match`. Toda
 * escrita pode pedir aprovação ([ApprovableAction]); o `ETag` da resposta sai por [versionOf] (sem ele,
 * `ApiError.IncompatibleResponse`). Os erros vêm como `ApiError`.
 */
@Suppress("TooManyFunctions") // uma função por operação de perfil e de usuário
interface AccessSource {
    suspend fun permissions(): List<PermissionResponse>

    suspend fun roles(): List<RoleResponse>

    suspend fun role(id: String): RegistryVersion<RoleResponse>

    fun createRole(input: RoleInput): ApprovableAction<RoleResponse>

    fun updateRole(
        id: String,
        input: RoleInput,
        etag: String,
    ): ApprovableAction<RoleResponse>

    /** [description] `null` mantém a descrição do original. */
    fun duplicateRole(
        id: String,
        name: String,
        description: String?,
    ): ApprovableAction<RoleResponse>

    fun deactivateRole(id: String): ApprovableAction<RoleResponse>

    fun reactivateRole(id: String): ApprovableAction<RoleResponse>

    suspend fun users(): List<UserResponse>

    suspend fun user(id: String): RegistryVersion<UserResponse>

    suspend fun userSessions(userId: String): List<SessionResponse>

    /** O fuso do hotel, para as datas das sessões; `null` quando não se sabe. */
    suspend fun hotelZone(): ZoneId?

    fun createUser(input: CreateUserInput): ApprovableAction<UserResponse>

    fun updateUserName(
        id: String,
        name: String,
        etag: String,
    ): ApprovableAction<UserResponse>

    /** Manda o conjunto inteiro de perfis, os inativos ainda atribuídos incluídos. */
    fun setUserRoles(
        id: String,
        roleIds: List<String>,
        etag: String,
    ): ApprovableAction<UserResponse>

    fun deactivateUser(id: String): ApprovableAction<UserResponse>

    fun reactivateUser(id: String): ApprovableAction<UserResponse>

    fun resetPassword(
        id: String,
        reset: PasswordReset,
    ): ApprovableAction<Unit>

    fun resetPin(
        id: String,
        reset: PinReset,
    ): ApprovableAction<Unit>

    suspend fun revokeUserSession(
        userId: String,
        sessionId: String,
    )

    /** O valor e o `ETag` de uma resposta de escrita; sem `ETag`, `ApiError.IncompatibleResponse`. */
    fun <T : Any> versionOf(response: ApiResponse<T>): RegistryVersion<T>
}
