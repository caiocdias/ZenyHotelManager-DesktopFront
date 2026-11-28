package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.IamApi
import com.zeny.desktop.sdk.model.CreateUserRequest
import com.zeny.desktop.sdk.model.DuplicateRoleRequest
import com.zeny.desktop.sdk.model.LimitRequest
import com.zeny.desktop.sdk.model.PermissionResponse
import com.zeny.desktop.sdk.model.ResetPasswordRequest
import com.zeny.desktop.sdk.model.ResetPinRequest
import com.zeny.desktop.sdk.model.RoleGrantRequest
import com.zeny.desktop.sdk.model.RoleRequest
import com.zeny.desktop.sdk.model.RoleResponse
import com.zeny.desktop.sdk.model.SessionResponse
import com.zeny.desktop.sdk.model.SetUserRolesRequest
import com.zeny.desktop.sdk.model.UpdateUserRequest
import com.zeny.desktop.sdk.model.UserResponse
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

/** Maior página que o contrato aceita: as listas vêm inteiras, com o mínimo de idas ao servidor. */
private const val ACCESS_PAGE_SIZE = 200

/** Um limite da concessão: exatamente um de [max] (decimal do contrato) ou [unlimited]. */
data class LimitInput(
    val key: String,
    val max: String?,
    val unlimited: Boolean,
) {
    init {
        require((max != null) != unlimited) { "limite com max ou ilimitado, nunca os dois nem nenhum" }
    }
}

/** A concessão de uma permissão; [scope] é `OWN` ou `ALL` e [limits] traz uma entrada por chave declarada. */
data class GrantInput(
    val permission: String,
    val scope: String,
    val limits: List<LimitInput>,
)

/** O perfil que a tela envia: o nome, a descrição (vazia vale) e o conjunto inteiro de concessões. */
data class RoleInput(
    val name: String,
    val description: String,
    val grants: List<GrantInput>,
)

/** O usuário novo; [pin] ausente vai `null` e [roleIds] vai sempre explícito. Senha e PIN ficam fora do `toString`. */
data class CreateUserInput(
    val login: String,
    val name: String,
    val password: String,
    val pin: String?,
    val roleIds: List<String>,
) {
    override fun toString(): String =
        "CreateUserInput(login=$login, name=$name, password=***, pin=***, roleIds=$roleIds)"
}

/** A senha nova de um usuário; fica fora do `toString`. */
data class PasswordReset(
    val newPassword: String,
) {
    override fun toString(): String = "PasswordReset(newPassword=***)"
}

/** O PIN novo de um usuário; fica fora do `toString`. */
data class PinReset(
    val newPin: String,
) {
    override fun toString(): String = "PinReset(newPin=***)"
}

/**
 * A administração de acesso: usuários, perfis (roles), catálogo de permissões e sessões. As listas vêm inteiras, com
 * ativos e inativos. As escritas sensíveis (as 12 de usuário e perfil) devolvem [ApprovableAction], sem
 * `Idempotency-Key` e com o `X-Approval-Token` na repetição aprovada; as que alteram um registro mandam o `If-Match`
 * (ADR 0016) e o `ETag` novo sai pela `ApiResponse`, que [versionOf] transforma em [RegistryVersion]. Um `id` que não é
 * UUID lança `IllegalArgumentException` antes de ir à rede.
 */
@Suppress("TooManyFunctions") // uma função por operação do contrato
class AccessFacade internal constructor(
    private val iam: IamApi,
    private val executor: ApiExecutor,
) {
    suspend fun permissions(): List<PermissionResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { iam.listPermissions(cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    suspend fun roles(): List<RoleResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { iam.listRoles(cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    suspend fun role(id: String): RegistryVersion<RoleResponse> {
        val roleId = uuidOf(id)
        return versionOf(executor.execute { iam.getRole(roleId, it.headers) })
    }

    suspend fun users(): List<UserResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { iam.listUsers(cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    suspend fun user(id: String): RegistryVersion<UserResponse> {
        val userId = uuidOf(id)
        return versionOf(executor.execute { iam.getUser(userId, it.headers) })
    }

    suspend fun userSessions(userId: String): List<SessionResponse> {
        val id = uuidOf(userId)
        return readAll { cursor, limit ->
            val page = executor.execute { iam.listUserSessions(id, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }
    }

    suspend fun mySessions(): List<SessionResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { iam.listMySessions(cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }

    fun createRole(input: RoleInput): ApprovableAction<RoleResponse> {
        val request = requestOf(input)
        return executor.approvableWithoutKey { iam.createRole(it.approvalToken, request, it.headers) }
    }

    fun updateRole(
        id: String,
        input: RoleInput,
        etag: String,
    ): ApprovableAction<RoleResponse> {
        val roleId = uuidOf(id)
        val request = requestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return executor.approvableWithoutKey { iam.updateRole(roleId, etag, it.approvalToken, request, it.headers) }
    }

    /** [description] ausente vai `null` explícito. */
    fun duplicateRole(
        id: String,
        name: String,
        description: String?,
    ): ApprovableAction<RoleResponse> {
        val roleId = uuidOf(id)
        val request = DuplicateRoleRequest(description = Option.Some(description), name = name)
        return executor.approvableWithoutKey { iam.duplicateRole(roleId, it.approvalToken, request, it.headers) }
    }

    fun deactivateRole(id: String): ApprovableAction<RoleResponse> {
        val roleId = uuidOf(id)
        return executor.approvableWithoutKey { iam.deactivateRole(roleId, it.approvalToken, it.headers) }
    }

    fun reactivateRole(id: String): ApprovableAction<RoleResponse> {
        val roleId = uuidOf(id)
        return executor.approvableWithoutKey { iam.reactivateRole(roleId, it.approvalToken, it.headers) }
    }

    fun createUser(input: CreateUserInput): ApprovableAction<UserResponse> {
        val request =
            CreateUserRequest(
                login = input.login,
                name = input.name,
                password = input.password,
                pin = Option.Some(input.pin),
                roleIds = input.roleIds.map(::uuidOf),
            )
        return executor.approvableWithoutKey { iam.createUser(it.approvalToken, request, it.headers) }
    }

    fun updateUserName(
        id: String,
        name: String,
        etag: String,
    ): ApprovableAction<UserResponse> {
        val userId = uuidOf(id)
        require(etag.isNotBlank()) { "etag inválido" }
        val request = UpdateUserRequest(name = name)
        return executor.approvableWithoutKey { iam.updateUser(userId, etag, it.approvalToken, request, it.headers) }
    }

    /** Manda o conjunto inteiro de perfis; o vazio vai `[]`. */
    fun setUserRoles(
        id: String,
        roleIds: List<String>,
        etag: String,
    ): ApprovableAction<UserResponse> {
        val userId = uuidOf(id)
        val request = SetUserRolesRequest(roleIds = roleIds.map(::uuidOf))
        require(etag.isNotBlank()) { "etag inválido" }
        return executor.approvableWithoutKey { iam.setUserRoles(userId, etag, it.approvalToken, request, it.headers) }
    }

    fun deactivateUser(id: String): ApprovableAction<UserResponse> {
        val userId = uuidOf(id)
        return executor.approvableWithoutKey { iam.deactivateUser(userId, it.approvalToken, it.headers) }
    }

    fun reactivateUser(id: String): ApprovableAction<UserResponse> {
        val userId = uuidOf(id)
        return executor.approvableWithoutKey { iam.reactivateUser(userId, it.approvalToken, it.headers) }
    }

    fun resetPassword(
        id: String,
        reset: PasswordReset,
    ): ApprovableAction<Unit> {
        val userId = uuidOf(id)
        val request = ResetPasswordRequest(newPassword = reset.newPassword)
        return executor.approvableWithoutKey { iam.resetUserPassword(userId, it.approvalToken, request, it.headers) }
    }

    fun resetPin(
        id: String,
        reset: PinReset,
    ): ApprovableAction<Unit> {
        val userId = uuidOf(id)
        val request = ResetPinRequest(newPin = reset.newPin)
        return executor.approvableWithoutKey { iam.resetUserPin(userId, it.approvalToken, request, it.headers) }
    }

    suspend fun revokeMySession(sessionId: String) {
        val id = uuidOf(sessionId)
        executor.execute { iam.revokeMySession(id, it.headers) }
    }

    suspend fun revokeUserSession(
        userId: String,
        sessionId: String,
    ) {
        val user = uuidOf(userId)
        val session = uuidOf(sessionId)
        executor.execute { iam.revokeUserSession(user, session, it.headers) }
    }

    /** O valor e o `ETag` de uma resposta; sem `ETag`, `ApiError.IncompatibleResponse`. */
    fun <T : Any> versionOf(response: ApiResponse<T>): RegistryVersion<T> {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return RegistryVersion(response.value, etag)
    }

    private fun requestOf(input: RoleInput) =
        RoleRequest(
            description = input.description,
            grants = input.grants.map(::requestOf),
            name = input.name,
        )

    private fun requestOf(grant: GrantInput) =
        RoleGrantRequest(
            limits = grant.limits.map(::requestOf),
            permission = grant.permission,
            scope =
                RoleGrantRequest.Scope.fromSerialOrNull(grant.scope)
                    ?: throw LocalValidationException("escopo fora do contrato"),
        )

    private fun requestOf(limit: LimitInput) =
        if (limit.unlimited) {
            LimitRequest(key = limit.key, unlimited = Option.Some(true))
        } else {
            LimitRequest(key = limit.key, max = Option.Some(limit.max))
        }

    private suspend fun <I> readAll(fetch: suspend (cursor: String?, limit: Int) -> Page<I>): List<I> {
        val pager = CursorPager(ACCESS_PAGE_SIZE, fetch)
        val all = mutableListOf<I>()
        while (pager.hasMore) all += pager.next()
        return all
    }

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")

    private fun Option<String?>.valueOrNull(): String? = (this as? Option.Some)?.value?.takeIf { it.isNotBlank() }
}
