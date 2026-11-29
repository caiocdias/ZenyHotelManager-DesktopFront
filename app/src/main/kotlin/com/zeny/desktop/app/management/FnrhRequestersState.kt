package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.design.input.DocumentInput
import com.zeny.desktop.design.input.DocumentKind
import com.zeny.desktop.design.input.InputResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val CPF = "cpf"
private const val USER_ID = "userId"

/** Uma linha da lista: o usuário (ou "Usuário removido") e o CPF como o servidor o mascara. */
data class FnrhRequesterRow(
    val userId: String,
    val name: String,
    val cpf: String,
)

/** Um usuário que se pode escolher ao definir o CPF. */
data class FnrhUserOption(
    val id: String,
    val name: String,
)

/**
 * A aba "Solicitantes": o CPF de cada usuário que opera a FNRH. A lista junta o CPF mascarado ao nome do usuário; sem
 * nome, "Usuário removido". Definir (ou trocar) escolhe o usuário entre os do cadastro e digita o CPF, conferido na
 * tela (sem rede) e enviado só com os dígitos; o campo some depois de gravar e na falha. Desativar pede confirmação e
 * apaga o CPF do usuário; um `404` mostra a mensagem e relê. Só com `fnrh.settings.manage`.
 */
@Suppress("TooManyFunctions") // uma função por ação da aba
class FnrhRequestersState(
    private val source: FnrhSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false

    val canManage = FNRH_SETTINGS_MANAGE in permissions

    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var rows by mutableStateOf<List<FnrhRequesterRow>>(emptyList())
        private set
    var users by mutableStateOf<List<FnrhUserOption>>(emptyList())
        private set
    var pendingDeactivation by mutableStateOf<String?>(null)
        private set

    var selectedUser by mutableStateOf<String?>(null)
    var cpf by mutableStateOf("")

    init {
        reload()
    }

    /** Relê a lista de solicitantes e os usuários para escolher. */
    fun reload() {
        if (closed) return
        loading = true
        error = null
        ownScope.launch {
            try {
                val read = source.requesters()
                val names = readOr(null) { source.userNames() }
                val all = readOr(emptyList()) { source.users() }
                currentCoroutineContext().ensureActive()
                rows =
                    read.map {
                        val id = it.userId.toString()
                        FnrhRequesterRow(
                            id,
                            when {
                                names == null -> AuditText.UNKNOWN_USER
                                else -> names.nameOf(id) ?: AuditText.REMOVED_USER
                            },
                            it.cpf,
                        )
                    }
                users = all.filter { it.active }.map { FnrhUserOption(it.id.toString(), it.name) }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                error = e.asApiError().userMessage
            }
            loading = false
        }
    }

    /** Define ou troca o CPF do usuário escolhido. */
    fun set() {
        if (!canManage || busy || closed) return
        message = null
        val user = selectedUser
        val errors = mutableMapOf<String, String>()
        if (user == null) errors[USER_ID] = FnrhText.USER_REQUIRED
        val digits = digitsOf(cpf)
        if (digits == null) errors[CPF] = FnrhText.INVALID_CPF
        fieldErrors = errors
        if (user == null || digits == null) return
        cpf = ""
        busy = true
        ownScope.launch {
            try {
                source.setRequester(user, digits)
                currentCoroutineContext().ensureActive()
                selectedUser = null
                message = FnrhText.REQUESTER_SAVED
                reload()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                val outcome = saveFailureOf(e.asApiError(), setOf(CPF))
                if (outcome is SaveFailure.Refused) fieldErrors = outcome.fieldErrors
                message =
                    when (outcome) {
                        is SaveFailure.Refused -> outcome.message
                        is SaveFailure.Stale -> outcome.message
                    }
            } finally {
                busy = false
            }
        }
    }

    /** Pede a confirmação de desativar o CPF do usuário. */
    fun requestDeactivate(userId: String) {
        if (!canManage || busy || closed) return
        message = null
        pendingDeactivation = userId
    }

    fun cancelDeactivation() {
        pendingDeactivation = null
    }

    fun confirmDeactivation() {
        val user = pendingDeactivation ?: return
        pendingDeactivation = null
        if (!canManage || busy || closed) return
        busy = true
        ownScope.launch {
            try {
                source.deactivateRequester(user)
                currentCoroutineContext().ensureActive()
                message = FnrhText.REQUESTER_DEACTIVATED
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                message = e.asApiError().userMessage
            } finally {
                busy = false
            }
            reload()
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "FnrhRequestersState(rows=${rows.size}, busy=$busy)"

    /** Os 11 dígitos do CPF digitado (com ou sem pontuação, dígitos verificadores conferidos), ou `null`. */
    private fun digitsOf(text: String): String? {
        val parsed = DocumentInput.parse(text)
        return (parsed as? InputResult.Valid)?.value?.takeIf { it.kind == DocumentKind.CPF }?.value
    }
}
