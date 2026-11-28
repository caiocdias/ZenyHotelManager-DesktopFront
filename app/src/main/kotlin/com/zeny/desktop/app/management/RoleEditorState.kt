package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.GrantInput
import com.zeny.desktop.core.facade.LimitInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RoleInput
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.LimitDefinitionResponse
import com.zeny.desktop.sdk.model.LimitValueResponse
import com.zeny.desktop.sdk.model.PermissionResponse
import com.zeny.desktop.sdk.model.RoleGrantResponse
import com.zeny.desktop.sdk.model.RoleResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.math.BigDecimal

/** A aprovação de superior das escritas de perfil: `null` é aprovação cancelada. */
typealias RoleApprove = suspend (ApprovableAction<RoleResponse>) -> ApiResponse<RoleResponse>?

internal const val ROLE_FIELD_NAME = "name"
private const val FIELD_DESCRIPTION = "description"
internal const val ROLE_NAME_MAX = 100
internal const val ROLE_DESCRIPTION_MAX = 500
private const val GRANTS_MAX = 500
private const val DUPLICATE_STATUS = 409
internal const val ROLE_NAME_TAKEN = "ROLE_NAME_ALREADY_IN_USE"
private const val SCOPE_ALL = "ALL"
private const val SCOPE_OWN = "OWN"
private const val TASKS_EXECUTE = "housekeeping.tasks.execute"
private const val DAMAGES_MANAGE = "housekeeping.damages.manage"
private const val POSTINGS_CREATE = "billing.postings.create"
private const val MONEY_SCALE = 2
private val CONTRACT_DECIMAL = Regex("""^\d{1,14}(?:\.(\d{1,4}))?$""")
private val PERCENT_MAX = BigDecimal(100)

/** Uma escolha de escopo da concessão: o valor do contrato e o rótulo em pt-BR. */
data class ScopeChoice(
    val value: String,
    val label: String,
)

/** Um limite da concessão como a tela o mostra: o teto digitado ou "Sem teto", e a recusa local. */
data class LimitRow(
    val key: String,
    val description: String,
    val unitLabel: String,
    val unlimited: Boolean,
    val maxText: String,
    val error: String?,
)

/**
 * Uma permissão do catálogo no editor. [grantable] diz se a sessão pode marcá-la (só as permissões efetivas dela);
 * [editable], se a concessão marcada pode mudar de escopo e de limites; [disabledReason] explica a desabilitada.
 */
data class PermissionRow(
    val code: String,
    val label: String,
    val sensitive: Boolean,
    val granted: Boolean,
    val grantable: Boolean,
    val editable: Boolean,
    val disabledReason: String?,
    val scope: String?,
    val scopeChoices: List<ScopeChoice>,
    val limits: List<LimitRow>,
    val notices: List<String>,
)

/** As permissões de um módulo, na ordem do catálogo; [module] vazio agrupa as concessões fora do catálogo. */
data class PermissionGroup(
    val module: String,
    val label: String,
    val permissions: List<PermissionRow>,
)

/**
 * Um limite em edição. Enquanto não [edited], o valor lido ([read]) volta exatamente como veio. [absent] é a chave
 * que o catálogo declara e a concessão lida não trouxe: a tela a mostra com "Teto 0", mas ela só vai no envio quando a
 * concessão é editada (ADR 0016; o servidor compara a concessão lida por igualdade estrutural).
 */
private data class LimitDraft(
    val key: String,
    val unlimited: Boolean,
    val maxText: String,
    val read: LimitValueResponse?,
    val edited: Boolean,
    val absent: Boolean = false,
)

/** Uma concessão em edição: a permissão, o escopo e um limite por chave. */
private data class GrantDraft(
    val permission: String,
    val scope: String,
    val limits: List<LimitDraft>,
)

/**
 * O editor de um perfil de acesso: nome, descrição e o conjunto de concessões, agrupado por módulo do catálogo (com a
 * descrição dele e a marca "sensível"), com o escopo e os limites de cada concessão. [roleId] `null` cria; senão a
 * leitura (`GET`) dá o `ETag` e salvar manda o `If-Match`, adotando a resposta como a nova versão.
 *
 * Alteração por substituição (ADR 0016): toda concessão vai no envio, e o que a tela não mudou vai como foi lido
 * (escopo, `max` e `unlimited`), inclusive a concessão de uma permissão que a sessão não tem, que não pode ser
 * desmarcada nem alterada. Só as permissões efetivas da sessão ([permissions], ADR 0013) podem ser marcadas; a regra
 * de delegação é do servidor (`403 GRANT_EXCEEDS_OWN_PERMISSIONS` vira a mensagem e o formulário fica). Concessão nova
 * nasce em `ALL` (se o catálogo a oferece; senão no primeiro escopo) e com `max = "0"` em cada chave declarada (ADR
 * 0014). O teto segue a unidade e é recusado antes da rede, sem repetir o digitado.
 *
 * Sem `iam.roles.manage`, sem `iam.permissions.read` (aviso [catalogNotice]) ou no perfil do sistema, só leitura.
 * As escritas passam por [approve]; `null` (aprovação cancelada) mantém o formulário. `412` oferece [reload], que
 * relê e descarta a edição. Um envio por vez. [onSaved] recebe o perfil gravado e se ele foi criado.
 */
@Suppress("TooManyFunctions", "LongParameterList") // o formulário inteiro; fonte, escopo, sessão, perfil e retornos
class RoleEditorState(
    private val source: AccessSource,
    scope: CoroutineScope,
    private val permissions: Set<String>,
    roleId: String?,
    private val approve: RoleApprove = { it.run(null) },
    private val onSaved: (RoleResponse, Boolean) -> Unit = { _, _ -> },
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false
    private var currentId: String? = roleId
    private var readDrafts: Map<String, GrantDraft> = emptyMap()

    val canManage = IAM_ROLES_MANAGE in permissions
    val canReadCatalog = IAM_PERMISSIONS_READ in permissions

    /** O aviso de quem não lê o catálogo de permissões: o perfil abre só leitura. */
    val catalogNotice: String? = if (canReadCatalog) null else RolesText.NO_CATALOG

    var name by mutableStateOf("")
    var description by mutableStateOf("")
    var loading by mutableStateOf(true)
        private set

    /** A leitura do perfil ou do catálogo falhou: "Tentar de novo" ([reload]). */
    var loadError by mutableStateOf<String?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** `412` (ou resposta sem `ETag`): só "Recarregar". */
    var staleOffered by mutableStateOf(false)
        private set

    /** A versão lida (valor e `ETag`); `null` na criação. */
    var version by mutableStateOf<RegistryVersion<RoleResponse>?>(null)
        private set

    private var catalog by mutableStateOf<List<PermissionResponse>>(emptyList())
    private var drafts by mutableStateOf<List<GrantDraft>>(emptyList())
    private var limitErrors by mutableStateOf<Map<String, String>>(emptyMap())

    /** O perfil do sistema (Administrador): não se edita. */
    val systemRole: Boolean get() = version?.value?.systemRole == true

    val readOnly: Boolean get() = !canManage || !canReadCatalog || systemRole

    val canSave: Boolean
        get() = !readOnly && !closed && !loading && loadError == null && !saving && !staleOffered

    /** Quantas concessões o perfil tem agora. */
    val grantCount: Int get() = drafts.size

    /** O catálogo agrupado por módulo, na ordem da primeira aparição; as concessões fora do catálogo vêm no fim. */
    val groups: List<PermissionGroup>
        get() {
            val byCode = drafts.associateBy { it.permission }
            val known = catalog.map { it.code }.toSet()
            val modules =
                catalog.groupBy { it.module }.map { (module, items) ->
                    PermissionGroup(module, moduleLabel(module), items.map { rowOf(it, byCode[it.code]) })
                }
            val orphans = drafts.filter { it.permission !in known }
            if (orphans.isEmpty() || catalog.isEmpty()) return modules
            return modules + PermissionGroup("", RolesText.OTHER_PERMISSIONS, orphans.map(::orphanRowOf))
        }

    init {
        load()
    }

    /** Marca ou desmarca [code]; só uma permissão efetiva da sessão muda. Remarcar uma lida a devolve como foi lida. */
    fun toggle(code: String) {
        if (readOnly || saving || code !in permissions) return
        val permission = catalog.firstOrNull { it.code == code } ?: return
        val current = drafts.firstOrNull { it.permission == code }
        if (current != null) {
            drafts = drafts - current
            limitErrors = limitErrors.filterKeys { !it.startsWith("$code/") }
        } else {
            drafts = drafts + (readDrafts[code] ?: newDraftOf(permission))
        }
    }

    /** Muda o escopo de uma concessão editável para um dos escopos que o catálogo oferece. */
    fun setScope(
        code: String,
        scope: String,
    ) {
        val permission = editablePermission(code) ?: return
        if (permission.scopes.none { it.value == scope }) return
        change(code) { it.copy(scope = scope).completed() }
    }

    fun setLimitMax(
        code: String,
        key: String,
        text: String,
    ) {
        editablePermission(code) ?: return
        changeLimit(code, key) { it.copy(maxText = text, edited = true) }
    }

    fun setUnlimited(
        code: String,
        key: String,
        unlimited: Boolean,
    ) {
        editablePermission(code) ?: return
        changeLimit(code, key) { it.copy(unlimited = unlimited, edited = true) }
    }

    fun save() {
        if (!canSave) return
        val errors = mutableMapOf<String, String>()
        val limitRefusals = mutableMapOf<String, String>()
        val input = checked(errors, limitRefusals)
        fieldErrors = errors
        limitErrors = limitRefusals
        if (input == null) return
        message = null
        saving = true
        val current = version
        ownScope.launch {
            try {
                val action =
                    if (current == null) {
                        source.createRole(input)
                    } else {
                        source.updateRole(current.value.id.toString(), input, current.etag)
                    }
                val response = approve(action)
                currentCoroutineContext().ensureActive()
                if (response != null) adoptSaved(response, created = current == null)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                fail(e.asApiError())
            } finally {
                saving = false
            }
        }
    }

    /** Relê o perfil (e o catálogo, se ainda não veio), descartando a edição; serve ao `412` e à leitura falha. */
    fun reload() {
        if (closed || saving) return
        load()
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "RoleEditorState(loading=$loading, saving=$saving, stale=$staleOffered)"

    private fun load() {
        loading = true
        loadError = null
        ownScope.launch {
            try {
                if (canReadCatalog && catalog.isEmpty()) catalog = source.permissions()
                val id = currentId
                if (id == null) fillNew() else adopt(source.role(id))
                message = null
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                loadError = e.asApiError().userMessage
            } finally {
                loading = false
            }
        }
    }

    private fun adoptSaved(
        response: ApiResponse<RoleResponse>,
        created: Boolean,
    ) {
        currentId = response.value.id.toString()
        try {
            adopt(source.versionOf(response))
            message = if (created) RolesText.CREATED else RolesText.SAVED
        } catch (e: ApiError) {
            // Gravou, mas sem `ETag` não há versão para a próxima escrita: só "Recarregar".
            staleOffered = true
            message = e.userMessage
        }
        onSaved(response.value, created)
    }

    private fun adopt(read: RegistryVersion<RoleResponse>) {
        version = read
        name = read.value.name
        description = read.value.description
        drafts = read.value.grants.map(::draftOf)
        readDrafts = drafts.associateBy { it.permission }
        fieldErrors = emptyMap()
        limitErrors = emptyMap()
        staleOffered = false
    }

    private fun fillNew() {
        name = ""
        description = ""
        readDrafts = emptyMap()
        drafts = emptyList()
        fieldErrors = emptyMap()
        limitErrors = emptyMap()
        staleOffered = false
    }

    private fun fail(failure: ApiError) {
        val problem = failure as? ApiError.Problem
        if (problem?.status == DUPLICATE_STATUS && problem.code == ROLE_NAME_TAKEN) {
            fieldErrors = mapOf(ROLE_FIELD_NAME to problem.userMessage)
            return
        }
        when (val outcome = saveFailureOf(failure, setOf(ROLE_FIELD_NAME, FIELD_DESCRIPTION))) {
            is SaveFailure.Stale -> {
                staleOffered = true
                message = outcome.message
            }

            is SaveFailure.Refused -> {
                fieldErrors = outcome.fieldErrors
                message = outcome.message
            }
        }
    }

    /**
     * A concessão lida, com `max = "0"` (só na tela, [LimitDraft.absent]) em cada chave que o catálogo declara e ela
     * não trouxe. Uma permissão fora do catálogo não chega pela leitura do servidor (ele só junta permissões não
     * obsoletas), então a concessão "Outro (<código>)" é reenviada como lida; se um dia chegasse, o servidor a
     * recusaria no `PUT`.
     */
    private fun draftOf(grant: RoleGrantResponse): GrantDraft {
        val read =
            grant.limits.map {
                LimitDraft(it.key, it.unlimited, typedOf(it.max.known()), it, edited = false)
            }
        val declared = catalog.firstOrNull { it.code == grant.permission }?.limits.orEmpty()
        val missing =
            declared
                .filter { def ->
                    read.none { it.key == def.key }
                }.map { zeroLimitOf(it.key).copy(edited = false, absent = true) }
        return GrantDraft(grant.permission, grant.scope.value, read + missing)
    }

    private fun newDraftOf(permission: PermissionResponse): GrantDraft {
        val scopes = permission.scopes.map { it.value }
        val scope = if (SCOPE_ALL in scopes) SCOPE_ALL else scopes.firstOrNull() ?: SCOPE_ALL
        return GrantDraft(permission.code, scope, permission.limits.map { zeroLimitOf(it.key) })
    }

    private fun zeroLimitOf(key: String) = LimitDraft(key, unlimited = false, maxText = "0", read = null, edited = true)

    /** A permissão de [code], se a concessão dela está marcada e a sessão pode alterá-la. */
    private fun editablePermission(code: String): PermissionResponse? =
        catalog.firstOrNull { it.code == code }?.takeIf {
            !readOnly && !saving && code in permissions && drafts.any { draft -> draft.permission == code }
        }

    private fun change(
        code: String,
        update: (GrantDraft) -> GrantDraft,
    ) {
        drafts = drafts.map { if (it.permission == code) update(it) else it }
    }

    private fun changeLimit(
        code: String,
        key: String,
        update: (LimitDraft) -> LimitDraft,
    ) = change(code) { draft ->
        draft.copy(limits = draft.limits.map { if (it.key == key) update(it) else it }).completed()
    }

    /** A concessão editada leva as chaves ausentes com o teto zero que a tela mostrou. */
    private fun GrantDraft.completed() = copy(limits = limits.map { if (it.absent) it.copy(edited = true) else it })

    private fun rowOf(
        permission: PermissionResponse,
        draft: GrantDraft?,
    ): PermissionRow {
        val own = permission.code in permissions
        val definitions = permission.limits.associateBy { it.key }
        return PermissionRow(
            code = permission.code,
            label = permission.description,
            sensitive = permission.sensitive,
            granted = draft != null,
            grantable = own && !readOnly,
            editable = draft != null && own && !readOnly,
            disabledReason = if (own) null else RolesText.NOT_OWN,
            scope = draft?.scope,
            scopeChoices = permission.scopes.map { ScopeChoice(it.value, scopeLabel(it.value)) },
            limits = draft?.limits.orEmpty().map { limitRowOf(permission.code, it, definitions[it.key]) },
            notices = if (draft == null) emptyList() else noticesOf(draft),
        )
    }

    private fun orphanRowOf(draft: GrantDraft) =
        PermissionRow(
            code = draft.permission,
            label = "Outro (${draft.permission})",
            sensitive = false,
            granted = true,
            grantable = false,
            editable = false,
            disabledReason = null,
            scope = draft.scope,
            scopeChoices = listOf(ScopeChoice(draft.scope, scopeLabel(draft.scope))),
            limits = draft.limits.map { limitRowOf(draft.permission, it, null) },
            notices = emptyList(),
        )

    private fun limitRowOf(
        code: String,
        draft: LimitDraft,
        definition: LimitDefinitionResponse?,
    ) = LimitRow(
        key = draft.key,
        description = definition?.description ?: "Outro (${draft.key})",
        unitLabel = definition?.let { limitUnitLabel(it.unit.value) }.orEmpty(),
        unlimited = draft.unlimited,
        maxText = draft.maxText,
        error = limitErrors[limitField(code, draft.key)],
    )

    private fun noticesOf(draft: GrantDraft): List<String> =
        when {
            draft.permission == TASKS_EXECUTE && draft.scope == SCOPE_OWN -> {
                listOf(RolesText.OWN_EXECUTE_NOTICE)
            }

            draft.permission == DAMAGES_MANAGE -> {
                val postings = catalog.firstOrNull { it.code == POSTINGS_CREATE }?.description ?: POSTINGS_CREATE
                listOf(RolesText.damagesWarning(postings))
            }

            else -> {
                emptyList()
            }
        }

    private fun checked(
        errors: MutableMap<String, String>,
        limitRefusals: MutableMap<String, String>,
    ): RoleInput? {
        val typedName = name.trim()
        val typedDescription = description.trim()
        when {
            typedName.isEmpty() -> errors[ROLE_FIELD_NAME] = RolesText.NAME_REQUIRED
            typedName.length > ROLE_NAME_MAX -> errors[ROLE_FIELD_NAME] = RolesText.NAME_TOO_LONG
        }
        if (typedDescription.length > ROLE_DESCRIPTION_MAX) {
            errors[FIELD_DESCRIPTION] = RolesText.DESCRIPTION_TOO_LONG
        }
        if (drafts.size > GRANTS_MAX) message = RolesText.TOO_MANY_GRANTS
        val grants =
            drafts.map { draft ->
                val units = catalog.firstOrNull { it.code == draft.permission }?.limits?.associate { it.key to it.unit }
                val limits =
                    draft.limits.filterNot { it.absent && !it.edited }.mapNotNull { limit ->
                        limitInputOf(limit, units?.get(limit.key)) { refusal ->
                            limitRefusals[limitField(draft.permission, limit.key)] = refusal
                        }
                    }
                GrantInput(draft.permission, draft.scope, limits)
            }
        if (errors.isNotEmpty() || limitRefusals.isNotEmpty() || drafts.size > GRANTS_MAX) return null
        return RoleInput(typedName, typedDescription, grants)
    }

    /** O limite a enviar: o lido, se não mudou; senão o digitado, validado pela unidade. A recusa vai a [refuse]. */
    private fun limitInputOf(
        limit: LimitDraft,
        unit: LimitDefinitionResponse.Unit?,
        refuse: (String) -> Unit,
    ): LimitInput? {
        val asRead = limit.read?.takeIf { !limit.edited }?.let(::readLimitOf)
        val typed = if (asRead == null && !limit.unlimited) limitValueOf(limit.maxText, unit) else null
        typed?.takeIf { it.value == null }?.let { refuse(it.refusal) }
        return when {
            asRead != null -> asRead
            limit.unlimited -> LimitInput(limit.key, null, true)
            else -> typed?.value?.let { LimitInput(limit.key, it, false) }
        }
    }

    /** O limite exatamente como lido; `null` se a leitura não trouxe nem `max` nem `unlimited`. */
    private fun readLimitOf(read: LimitValueResponse): LimitInput? =
        if (read.unlimited) {
            LimitInput(read.key, null, true)
        } else {
            read.max.known()?.let { LimitInput(read.key, it, false) }
        }

    private fun limitField(
        code: String,
        key: String,
    ) = "$code/$key"
}

/** O teto validado ([value]) ou a recusa ([refusal]), que nunca repete o digitado. */
private class LimitValue(
    val value: String?,
    val refusal: String,
)

/** O teto digitado (vírgula ou ponto decimal) no decimal do contrato, conforme a unidade do limite. */
private fun limitValueOf(
    text: String,
    unit: LimitDefinitionResponse.Unit?,
): LimitValue {
    val typed = text.trim().replace(',', '.')
    val refusal =
        when (unit) {
            LimitDefinitionResponse.Unit.MONEY -> RolesText.LIMIT_MONEY
            LimitDefinitionResponse.Unit.PERCENT -> RolesText.LIMIT_PERCENT
            LimitDefinitionResponse.Unit.QUANTITY -> RolesText.LIMIT_QUANTITY
            null -> RolesText.LIMIT_INVALID
        }
    val decimals =
        CONTRACT_DECIMAL
            .matchEntire(typed)
            ?.groupValues
            ?.get(1)
            ?.length
    val valid =
        decimals != null &&
            when (unit) {
                LimitDefinitionResponse.Unit.MONEY -> decimals <= MONEY_SCALE
                LimitDefinitionResponse.Unit.PERCENT -> BigDecimal(typed) <= PERCENT_MAX
                LimitDefinitionResponse.Unit.QUANTITY -> decimals == 0
                null -> true
            }
    return if (typed.isEmpty()) {
        LimitValue(
            null,
            RolesText.LIMIT_REQUIRED,
        )
    } else {
        LimitValue(typed.takeIf { valid }, refusal)
    }
}

/** O `max` do contrato como a tela o mostra (vírgula decimal); ausente, vazio. */
private fun typedOf(max: String?): String = max.orEmpty().replace('.', ',')
