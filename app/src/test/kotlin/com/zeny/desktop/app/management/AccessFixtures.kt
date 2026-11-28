package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RoleInput
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.LimitDefinitionResponse
import com.zeny.desktop.sdk.model.LimitValueResponse
import com.zeny.desktop.sdk.model.PermissionResponse
import com.zeny.desktop.sdk.model.RoleGrantResponse
import com.zeny.desktop.sdk.model.RoleResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlin.uuid.Uuid

internal const val ROLE_ADMIN = "0199d6b8-2a2e-7a3b-8c4d-5e6f7a8b9c01"
internal const val ROLE_MANAGER = "0199d6b8-2a2e-7a3b-8c4d-5e6f7a8b9c02"
internal const val ROLE_OLD = "0199d6b8-2a2e-7a3b-8c4d-5e6f7a8b9c03"
internal const val ROLE_NEW = "0199d6b8-2a2e-7a3b-8c4d-5e6f7a8b9c04"

internal const val P_POSTINGS_CREATE = "billing.postings.create"
internal const val P_POSTINGS_REVERSE = "billing.postings.reverse"
internal const val P_POSTINGS_ADJUST = "billing.postings.adjust"
internal const val P_ROLES_READ = "iam.roles.read"
internal const val P_ROLES_MANAGE = "iam.roles.manage"
internal const val P_PERMISSIONS_READ = "iam.permissions.read"
internal const val P_DISCOUNT = "rates.discount.apply"
internal const val P_TASKS_EXECUTE = "housekeeping.tasks.execute"
internal const val P_DAMAGES = "housekeeping.damages.manage"
internal const val P_SPA = "spa.treatments.manage"

/** As permissões efetivas da sessão do gerente: tudo do catálogo, menos o estorno. */
internal val MANAGER_SESSION =
    setOf(
        P_ROLES_READ,
        P_ROLES_MANAGE,
        P_PERMISSIONS_READ,
        P_POSTINGS_CREATE,
        P_POSTINGS_ADJUST,
        P_DISCOUNT,
        P_TASKS_EXECUTE,
        P_DAMAGES,
        P_SPA,
    )

private fun limitDef(
    key: String,
    unit: LimitDefinitionResponse.Unit,
    description: String,
) = LimitDefinitionResponse(description = description, key = key, unit = unit)

private fun permission(
    code: String,
    module: String,
    description: String,
    scopes: List<PermissionResponse.ScopesItem> = listOf(PermissionResponse.ScopesItem.ALL),
    limits: List<LimitDefinitionResponse> = emptyList(),
    sensitive: Boolean = false,
) = PermissionResponse(
    code = code,
    description = description,
    limits = limits,
    module = module,
    scopes = scopes,
    sensitive = sensitive,
)

/** O catálogo, com os módulos intercalados de propósito: o agrupamento segue a primeira aparição de cada um. */
internal fun accessCatalog(): List<PermissionResponse> =
    listOf(
        permission(P_POSTINGS_CREATE, "billing", "Lançar na conta"),
        permission(P_ROLES_READ, "iam", "Consultar os perfis de acesso"),
        permission(
            P_POSTINGS_REVERSE,
            "billing",
            "Estornar um lançamento",
            limits = listOf(limitDef("max_amount", LimitDefinitionResponse.Unit.MONEY, "Valor máximo do estorno")),
            sensitive = true,
        ),
        permission(
            P_POSTINGS_ADJUST,
            "billing",
            "Ajustar um lançamento",
            limits = listOf(limitDef("max_amount", LimitDefinitionResponse.Unit.MONEY, "Valor máximo do ajuste")),
            sensitive = true,
        ),
        permission(P_ROLES_MANAGE, "iam", "Criar e alterar perfis de acesso", sensitive = true),
        permission(
            P_DISCOUNT,
            "rates",
            "Conceder desconto na diária",
            scopes = listOf(PermissionResponse.ScopesItem.OWN, PermissionResponse.ScopesItem.ALL),
            limits =
                listOf(
                    limitDef("max_percent", LimitDefinitionResponse.Unit.PERCENT, "Desconto máximo"),
                    limitDef("max_nights", LimitDefinitionResponse.Unit.QUANTITY, "Noites máximas"),
                ),
        ),
        permission(
            P_TASKS_EXECUTE,
            "housekeeping",
            "Executar as tarefas de governança",
            scopes = listOf(PermissionResponse.ScopesItem.OWN, PermissionResponse.ScopesItem.ALL),
        ),
        permission(P_DAMAGES, "housekeeping", "Registrar danos"),
        permission(
            P_SPA,
            "spa",
            "Gerir tratamentos",
            scopes = listOf(PermissionResponse.ScopesItem.OWN),
        ),
    )

internal fun grantOf(
    permission: String,
    scope: RoleGrantResponse.Scope = RoleGrantResponse.Scope.ALL,
    vararg limits: LimitValueResponse,
) = RoleGrantResponse(limits = limits.toList(), permission = permission, scope = scope)

internal fun maxOf(
    key: String,
    max: String,
) = LimitValueResponse(key = key, max = Option.Some(max), unlimited = false)

internal fun unlimitedOf(key: String) = LimitValueResponse(key = key, unlimited = true)

@Suppress("LongParameterList") // os campos do contrato que os testes variam
internal fun roleOf(
    id: String,
    name: String,
    active: Boolean = true,
    systemRole: Boolean = false,
    template: RoleResponse.Template? = null,
    description: String = "",
    grants: List<RoleGrantResponse> = emptyList(),
) = RoleResponse(
    active = active,
    createdAt = "2026-11-01T10:00:00Z",
    customized = false,
    description = description,
    grants = grants,
    id = Uuid.parse(id),
    name = name,
    systemRole = systemRole,
    template = if (template == null) Option.Undefined else Option.Some(template),
    updatedAt = "2026-11-01T10:00:00Z",
)

/** O perfil "Gerente": o estorno (fora das efetivas do gerente) sem teto, o desconto com dois tetos e a execução. */
internal fun managerRole(name: String = "Gerente") =
    roleOf(
        ROLE_MANAGER,
        name,
        template = RoleResponse.Template.MANAGER,
        description = "Toda a operação",
        grants =
            listOf(
                grantOf(P_POSTINGS_REVERSE, RoleGrantResponse.Scope.ALL, unlimitedOf("max_amount")),
                grantOf(
                    P_DISCOUNT,
                    RoleGrantResponse.Scope.OWN,
                    maxOf("max_percent", "12.5"),
                    maxOf("max_nights", "3"),
                ),
                grantOf(P_TASKS_EXECUTE, RoleGrantResponse.Scope.OWN),
            ),
    )

internal fun accessRoles(): MutableList<RoleResponse> =
    mutableListOf(
        roleOf(ROLE_ADMIN, "Administrador", systemRole = true, template = RoleResponse.Template.ADMINISTRATOR),
        managerRole(),
        roleOf(ROLE_OLD, "Recepção antiga", active = false, template = RoleResponse.Template.RECEPTIONIST),
    )

/** Uma escrita de perfil pedida à fonte: o tipo, o perfil, o que foi mandado e o token da tentativa. */
internal data class RoleCall(
    val kind: String,
    val id: String?,
    val input: RoleInput? = null,
    val etag: String? = null,
    val name: String? = null,
    val description: String? = null,
    val token: String?,
)

/**
 * Uma [AccessSource] em memória: o catálogo, os perfis, as leituras e escritas pedidas. [needsApproval] faz toda
 * escrita sem token responder `APPROVAL_REQUIRED`; [failWith] faz a próxima escrita falhar; [gate] segura a escrita
 * até ser completado; [noEtag] tira o `ETag` da resposta.
 */
internal class FakeAccessSource(
    var catalog: List<PermissionResponse> = accessCatalog(),
    val roles: MutableList<RoleResponse> = accessRoles(),
) : AccessSource {
    var catalogReads = 0
    var listReads = 0
    val roleReads = mutableListOf<String>()
    val calls = mutableListOf<RoleCall>()
    var needsApproval = false
    var failWith: Exception? = null
    var gate: CompletableDeferred<Unit>? = null
    var noEtag = false
    private var versions = 0

    override suspend fun permissions(): List<PermissionResponse> {
        catalogReads++
        return catalog
    }

    override suspend fun roles(): List<RoleResponse> {
        listReads++
        return roles.toList()
    }

    override suspend fun role(id: String): RegistryVersion<RoleResponse> {
        roleReads += id
        return RegistryVersion(roles.first { it.id.toString() == id }, "\"read-${roleReads.size}\"")
    }

    override fun createRole(input: RoleInput) =
        write(RoleCall("create", null, input = input, token = null)) {
            roleOf(ROLE_NEW, input.name, description = input.description).also { roles += it }
        }

    override fun updateRole(
        id: String,
        input: RoleInput,
        etag: String,
    ) = write(RoleCall("update", id, input = input, etag = etag, token = null)) {
        replace(id) { it.copy(name = input.name, description = input.description) }
    }

    override fun duplicateRole(
        id: String,
        name: String,
        description: String?,
    ) = write(RoleCall("duplicate", id, name = name, description = description, token = null)) {
        val original = roles.first { it.id.toString() == id }
        original.copy(id = Uuid.parse(ROLE_NEW), name = name, description = description ?: original.description).also {
            roles += it
        }
    }

    override fun deactivateRole(id: String) =
        write(RoleCall("deactivate", id, token = null)) { replace(id) { it.copy(active = false) } }

    override fun reactivateRole(id: String) =
        write(RoleCall("reactivate", id, token = null)) { replace(id) { it.copy(active = true) } }

    override fun <T : Any> versionOf(response: ApiResponse<T>): RegistryVersion<T> =
        RegistryVersion(
            response.value,
            response.etag ?: throw ApiError.IncompatibleResponse(IllegalStateException("sem ETag")),
        )

    private fun replace(
        id: String,
        change: (RoleResponse) -> RoleResponse,
    ): RoleResponse {
        val index = roles.indexOfFirst { it.id.toString() == id }
        return change(roles[index]).also { roles[index] = it }
    }

    private fun write(
        call: RoleCall,
        apply: () -> RoleResponse,
    ) = ApprovableAction { token ->
        calls += call.copy(token = token)
        gate?.await()
        if (needsApproval && token == null) {
            throw ApiError.ApprovalRequired("iam.roles", P_ROLES_MANAGE, call.id ?: "", null, null)
        }
        failWith?.let {
            failWith = null
            throw it
        }
        versions++
        ApiResponse(apply(), if (noEtag) null else "\"saved-$versions\"", 200)
    }
}
