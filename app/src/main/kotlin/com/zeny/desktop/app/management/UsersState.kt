package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.sdk.model.UserResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * A seção "Usuários": a lista (só os ativos; todos com [showInactive]) com perfis, "administrador", "PIN definido",
 * "troca de senha pendente" e "bloqueado até"; o formulário ([form]: criar ou editar nome e perfis), a redefinição de
 * senha e PIN ([reset]), as sessões do usuário ([sessions], com `iam.sessions.manage`) e desativar e reativar com
 * confirmação. Toda escrita passa por [approve] (`null`: aprovação cancelada, nada muda) e depois do sucesso a lista é
 * relida. Sem `iam.users.manage`, nenhuma escrita. Um envio por vez; a recusa do servidor (por exemplo, o último
 * administrador) vira a mensagem do catálogo e a lista fica como estava.
 */
@Suppress("TooManyFunctions", "LongParameterList") // a lista, o formulário, a redefinição, as sessões e o desativar
class UsersState(
    private val source: AccessSource,
    scope: CoroutineScope,
    private val permissions: Set<String>,
    private val approve: UserApprove = { it.run(null) },
    private val approveReset: ResetApprove = { it.run(null) },
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var job: Job? = null
    private var closed = false
    private var zone: ZoneId? = null

    val canManage = IAM_USERS_MANAGE in permissions
    val canSeeSessions = IAM_SESSIONS_MANAGE in permissions

    var items by mutableStateOf<List<UserResponse>>(emptyList())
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
    var form by mutableStateOf<UserFormState?>(null)
        private set
    var reset by mutableStateOf<SecretResetState?>(null)
        private set
    var sessions by mutableStateOf<UserSessionsState?>(null)
        private set

    /** O usuário que espera a confirmação de desativar ou reativar. */
    var pendingToggle by mutableStateOf<UserResponse?>(null)
        private set

    val visible: List<UserResponse>
        get() = if (showInactive) items else items.filter { it.active }

    init {
        reload()
    }

    /** Os perfis do usuário em texto, com "(inativo)" no perfil inativo; sem perfis, "Sem perfis". */
    fun rolesOf(user: UserResponse): String =
        user.roles.joinToString(", ") { roleLabel(it.name, it.active) }.ifEmpty { UsersText.NO_ROLES }

    /** As marcas do usuário: "administrador", "PIN definido", "troca de senha pendente" e "bloqueado até <data>". */
    fun badgesOf(user: UserResponse): List<String> =
        listOfNotNull(
            UsersText.ADMINISTRATOR.takeIf { user.administrator },
            UsersText.PIN_SET.takeIf { user.hasPin },
            UsersText.PASSWORD_PENDING.takeIf { user.passwordChangeRequired },
            user.lockedUntilIso()?.let { UsersText.lockedUntil(it, zone) },
        )

    fun canToggle(): Boolean = canManage

    /** Relê a lista (e o fuso, para as datas); a leitura anterior em voo é cancelada. */
    fun reload() {
        if (closed) return
        job?.cancel()
        loading = true
        error = null
        job =
            ownScope.launch {
                try {
                    zone = readOr(zone) { source.hotelZone() }
                    items = source.users()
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
        openForm(null)
    }

    /** Abre o usuário no formulário: editável com a permissão; senão só leitura. */
    fun open(user: UserResponse) {
        if (closed || busy) return
        openForm(user.id.toString())
    }

    fun closeForm() {
        val current = form ?: return
        if (current.saving) return
        current.close()
        form = null
    }

    fun askReset(
        user: UserResponse,
        kind: SecretKind,
    ) {
        if (closed || !canManage || busy) return
        reset?.close()
        reset =
            SecretResetState(
                source,
                ownScope,
                kind,
                user.id.toString(),
                user.name,
                permissions,
                approveReset,
            ) { done ->
                reset?.close()
                reset = null
                message = if (done == SecretKind.PASSWORD) UsersText.PASSWORD_RESET_DONE else UsersText.PIN_RESET_DONE
                refresh()
            }
    }

    fun closeReset() {
        val current = reset ?: return
        if (current.saving) return
        current.close()
        reset = null
    }

    /** Abre as sessões do usuário; sem `iam.sessions.manage`, nada abre. */
    fun openSessions(user: UserResponse) {
        if (closed || !canSeeSessions) return
        sessions?.close()
        sessions = UserSessionsState(source, ownScope, permissions, user.id.toString(), user.name)
    }

    fun closeSessions() {
        sessions?.close()
        sessions = null
    }

    fun askToggle(user: UserResponse) {
        if (closed || !canManage || busy) return
        pendingToggle = user
    }

    fun cancelToggle() {
        pendingToggle = null
    }

    /** Desativa o usuário ativo ou reativa o inativo, confirmado, e relê a lista. */
    fun confirmToggle() {
        val user = pendingToggle ?: return
        pendingToggle = null
        if (closed || !canManage || busy) return
        val id = user.id.toString()
        val activate = !user.active
        write(
            action = { if (activate) source.reactivateUser(id) else source.deactivateUser(id) },
            done = { if (activate) UsersText.REACTIVATED else UsersText.DEACTIVATED },
        )
    }

    /** Fecha a seção: cancela o que estiver em voo e esvazia senha e PIN dos diálogos abertos. */
    fun close() {
        closed = true
        form?.close()
        reset?.close()
        sessions?.close()
        jobs.cancel()
    }

    override fun toString(): String = "UsersState(loading=$loading, busy=$busy)"

    private fun openForm(id: String?) {
        form?.close()
        form =
            UserFormState(source, ownScope, permissions, id, approve) { _, created ->
                if (created) {
                    form?.close()
                    form = null
                    message = UsersText.CREATED
                }
                refresh()
            }
    }

    private fun write(
        action: () -> ApprovableAction<UserResponse>,
        done: () -> String,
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
                message = e.asApiError().userMessage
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
            items = source.users()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            message = listOfNotNull(message, e.asApiError().userMessage).joinToString(" ")
        }
    }
}
