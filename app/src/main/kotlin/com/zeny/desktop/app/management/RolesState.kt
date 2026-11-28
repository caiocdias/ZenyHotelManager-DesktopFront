package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.sdk.model.RoleResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val DUPLICATE_STATUS = 409

/**
 * A seção "Perfis de acesso": a lista dos perfis (só os ativos; todos com [showInactive]), com o modelo de origem por
 * rótulo e o Administrador marcado "do sistema"; criar e editar no [editor] ([RoleEditorState]), duplicar (nome e,
 * opcional, a descrição; vazia mantém a do original), desativar e reativar com confirmação. Toda escrita passa por
 * [approve] (`null`: aprovação cancelada, nada muda) e, depois do sucesso, a lista é relida. Um envio por vez. Sem
 * `iam.roles.manage`, nenhuma escrita; o perfil do sistema não se edita nem se desativa (o servidor também recusa).
 */
@Suppress("TooManyFunctions") // a lista, o editor, duplicar e desativar ou reativar
class RolesState(
    private val source: AccessSource,
    scope: CoroutineScope,
    private val permissions: Set<String>,
    private val approve: RoleApprove = { it.run(null) },
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var job: Job? = null
    private var closed = false

    val canManage = IAM_ROLES_MANAGE in permissions

    var items by mutableStateOf<List<RoleResponse>>(emptyList())
        private set
    var showInactive by mutableStateOf(false)
    var loading by mutableStateOf(true)
        private set

    /** A leitura da lista falhou: "Tentar de novo". */
    var error by mutableStateOf<ApiError?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** O resultado da última ação, já em pt-BR. */
    var message by mutableStateOf<String?>(null)
        private set

    /** O editor aberto (criar, editar ou ver), ou `null`. */
    var editor by mutableStateOf<RoleEditorState?>(null)
        private set

    /** O perfil que espera a confirmação de desativar ou reativar. */
    var pendingToggle by mutableStateOf<RoleResponse?>(null)
        private set

    /** O perfil sendo duplicado, com o nome e a descrição da cópia. */
    var duplicating by mutableStateOf<RoleResponse?>(null)
        private set
    var duplicateName by mutableStateOf("")
    var duplicateDescription by mutableStateOf("")
    var duplicateErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    val visible: List<RoleResponse>
        get() = if (showInactive) items else items.filter { it.active }

    init {
        reload()
    }

    /** O modelo de origem do perfil em pt-BR, ou `null` sem modelo. */
    fun templateOf(role: RoleResponse): String? = role.template.known()?.let { templateLabel(it.value) }

    fun canEdit(role: RoleResponse): Boolean = canManage && !role.systemRole

    fun canToggle(role: RoleResponse): Boolean = canManage && !role.systemRole

    fun canDuplicate(): Boolean = canManage

    /** Relê a lista; a leitura anterior em voo é cancelada. */
    fun reload() {
        if (closed) return
        job?.cancel()
        loading = true
        error = null
        job =
            ownScope.launch {
                try {
                    items = source.roles()
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    error = e.asApiError()
                }
                loading = false
            }
    }

    fun startCreate() {
        if (closed || !canManage || busy) return
        openEditor(null)
    }

    /** Abre o perfil no editor: editável com a permissão e fora do perfil do sistema; senão só leitura. */
    fun open(role: RoleResponse) {
        if (closed || busy) return
        openEditor(role.id.toString())
    }

    fun closeEditor() {
        val current = editor ?: return
        if (current.saving) return
        current.close()
        editor = null
    }

    fun askDuplicate(role: RoleResponse) {
        if (closed || !canManage || busy) return
        duplicating = role
        duplicateName = ""
        duplicateDescription = ""
        duplicateErrors = emptyMap()
    }

    fun cancelDuplicate() {
        if (!busy) duplicating = null
    }

    /** Duplica o perfil escolhido: o nome (1 a 100) e a descrição (até 500; vazia vai `null`, a do original). */
    fun confirmDuplicate() {
        val role = duplicating?.takeIf { !closed && canManage && !busy } ?: return
        val typedName = duplicateName.trim()
        val typedDescription = duplicateDescription.trim()
        val errors = mutableMapOf<String, String>()
        when {
            typedName.isEmpty() -> errors[ROLE_FIELD_NAME] = RolesText.NAME_REQUIRED
            typedName.length > ROLE_NAME_MAX -> errors[ROLE_FIELD_NAME] = RolesText.NAME_TOO_LONG
        }
        if (typedDescription.length > ROLE_DESCRIPTION_MAX) {
            errors[DUPLICATE_DESCRIPTION] = RolesText.DESCRIPTION_TOO_LONG
        }
        duplicateErrors = errors
        if (errors.isNotEmpty()) return
        write(
            action = { source.duplicateRole(role.id.toString(), typedName, typedDescription.ifEmpty { null }) },
            done = {
                duplicating = null
                RolesText.DUPLICATED
            },
            refused = { failure ->
                val problem = failure as? ApiError.Problem
                if (problem?.status == DUPLICATE_STATUS && problem.code == ROLE_NAME_TAKEN) {
                    duplicateErrors = mapOf(ROLE_FIELD_NAME to problem.userMessage)
                    true
                } else {
                    false
                }
            },
        )
    }

    fun askToggle(role: RoleResponse) {
        if (closed || !canToggle(role) || busy) return
        pendingToggle = role
    }

    fun cancelToggle() {
        pendingToggle = null
    }

    /** Desativa o perfil ativo ou reativa o inativo, confirmado, e relê a lista. */
    fun confirmToggle() {
        val role = pendingToggle ?: return
        pendingToggle = null
        if (closed || !canToggle(role) || busy) return
        val id = role.id.toString()
        val activate = !role.active
        write(
            action = { if (activate) source.reactivateRole(id) else source.deactivateRole(id) },
            done = { if (activate) RolesText.REACTIVATED else RolesText.DEACTIVATED },
        )
    }

    fun close() {
        closed = true
        editor?.close()
        jobs.cancel()
    }

    override fun toString(): String = "RolesState(loading=$loading, busy=$busy)"

    private fun openEditor(id: String?) {
        editor?.close()
        editor =
            RoleEditorState(source, ownScope, permissions, id, approve) { _, created ->
                if (created) {
                    editor?.close()
                    editor = null
                    message = RolesText.CREATED
                }
                refresh()
            }
    }

    /** Uma escrita da lista: [done] dá a mensagem do sucesso; [refused] trata a recusa que é dela (devolve `true`). */
    private fun write(
        action: () -> ApprovableAction<RoleResponse>,
        done: () -> String,
        refused: (ApiError) -> Boolean = { false },
    ) {
        message = null
        busy = true
        ownScope.launch {
            try {
                val response = approve(action())
                currentCoroutineContext().ensureActive()
                if (response != null) {
                    message = done()
                    refreshNow()
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                val failure = e.asApiError()
                if (!refused(failure)) message = failure.userMessage
            } finally {
                busy = false
            }
        }
    }

    private fun refresh() {
        if (closed) return
        ownScope.launch { refreshNow() }
    }

    /** Relê a lista depois de uma escrita; se falhar, a lista anterior fica e a mensagem traz o erro. */
    private suspend fun refreshNow() {
        try {
            items = source.roles()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            message = listOfNotNull(message, e.asApiError().userMessage).joinToString(" ")
        }
    }

    private companion object {
        const val DUPLICATE_DESCRIPTION = "description"
    }
}
