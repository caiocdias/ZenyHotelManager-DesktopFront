package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.CreateUserInput
import com.zeny.desktop.core.facade.PasswordReset
import com.zeny.desktop.core.facade.PinReset
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.RoleResponse
import com.zeny.desktop.sdk.model.UserResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** A aprovação de superior das escritas de usuário: `null` é aprovação cancelada. */
typealias UserApprove = suspend (ApprovableAction<UserResponse>) -> ApiResponse<UserResponse>?

/** A aprovação de superior da redefinição de senha e de PIN: `null` é aprovação cancelada. */
typealias ResetApprove = suspend (ApprovableAction<Unit>) -> ApiResponse<Unit>?

internal const val USER_FIELD_LOGIN = "login"
internal const val USER_FIELD_NAME = "name"
private const val USER_FIELD_PASSWORD = "password"
private const val USER_FIELD_PIN = "pin"
private const val USER_NAME_MAX = 200
private const val USER_ROLES_MAX = 50
private const val PASSWORD_MIN = 12
private const val PASSWORD_MAX = 128
private const val LOGIN_IN_USE_STATUS = 409
private const val LOGIN_IN_USE = "LOGIN_ALREADY_IN_USE"
private val LOGIN_PATTERN = Regex("""^[A-Za-z0-9._@+-]{3,100}$""")
private val PIN_PATTERN = Regex("""^\d{4,8}$""")

/** Um perfil que a tela oferece ao usuário: o rótulo (com "(inativo)") e se está marcado. */
data class RoleChoice(
    val id: String,
    val label: String,
    val selected: Boolean,
)

/** A mensagem da senha (12 a 128 e confirmação igual), sem repetir o valor; `null` quando vale. */
internal fun passwordProblem(
    password: String,
    confirm: String,
): String? =
    when {
        password.length !in PASSWORD_MIN..PASSWORD_MAX -> UsersText.PASSWORD_INVALID
        password != confirm -> UsersText.PASSWORD_MISMATCH
        else -> null
    }

/** A mensagem do PIN (4 a 8 dígitos e confirmação igual), sem repetir o valor; `null` quando vale. */
internal fun pinProblem(
    pin: String,
    confirm: String,
): String? =
    when {
        !PIN_PATTERN.matches(pin) -> UsersText.PIN_INVALID
        pin != confirm -> UsersText.PIN_MISMATCH
        else -> null
    }

/**
 * O formulário de um usuário. [userId] `null` cria (login, nome, senha provisória, PIN opcional e perfis); senão a
 * leitura (`GET`) dá o `ETag` e o nome e os perfis se salvam à parte ([saveName] e [saveRoles]), cada resposta virando
 * a versão da escrita seguinte. Os perfis oferecidos são os ativos; na edição, o inativo ainda atribuído também vem
 * (e vai no reenvio, ADR 0016). Sem `iam.roles.read` os perfis ficam só leitura; sem `iam.users.manage`, tudo.
 *
 * Senha e PIN são mascarados na tela, nunca vão a log nem a preferências, ficam fora do [toString] e são esvaziados no
 * sucesso, na recusa do servidor e em [close]. A validação local não repete o valor. Um envio por vez; `412` oferece
 * [reload]. As escritas passam por [approve] (`null`: aprovação cancelada, o formulário fica).
 */
@Suppress("TooManyFunctions", "LongParameterList") // o formulário inteiro: criar, nome, perfis e as recusas
class UserFormState(
    private val source: AccessSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val userId: String?,
    private val approve: UserApprove = { it.run(null) },
    private val onSaved: (UserResponse, Boolean) -> Unit = { _, _ -> },
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false

    val canManage = IAM_USERS_MANAGE in permissions
    val canReadRoles = IAM_ROLES_READ in permissions
    val creating: Boolean = userId == null

    var login by mutableStateOf("")
    var name by mutableStateOf("")
    var password by mutableStateOf("")
    var passwordConfirm by mutableStateOf("")
    var pin by mutableStateOf("")
    var pinConfirm by mutableStateOf("")

    var loading by mutableStateOf(true)
        private set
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
    var version by mutableStateOf<RegistryVersion<UserResponse>?>(null)
        private set

    private var catalog by mutableStateOf<List<RoleResponse>>(emptyList())
    private var selected by mutableStateOf<Set<String>>(emptySet())

    val readOnly: Boolean get() = !canManage
    val rolesReadOnly: Boolean get() = !canManage || !canReadRoles

    val canSave: Boolean
        get() = canManage && !closed && !loading && loadError == null && !saving && !staleOffered

    /** Os perfis oferecidos, na ordem da lista, com os marcados. */
    val roleChoices: List<RoleChoice>
        get() {
            val assigned = version?.value?.roles.orEmpty()
            val assignedIds = assigned.map { it.id.toString() }.toSet()
            val offered =
                catalog
                    .filter { it.active || it.id.toString() in assignedIds }
                    .map { it.id.toString() to roleLabel(it.name, it.active) }
            val known = offered.map { it.first }.toSet()
            val rest =
                assigned
                    .filter { it.id.toString() !in known }
                    .map { it.id.toString() to roleLabel(it.name, it.active) }
            return (offered + rest).map { (id, label) -> RoleChoice(id, label, id in selected) }
        }

    init {
        load()
    }

    /** Marca ou desmarca um perfil oferecido; sem permissão de ler os perfis ou de gerenciar, nada muda. */
    fun toggleRole(id: String) {
        if (rolesReadOnly || saving || staleOffered) return
        if (roleChoices.none { it.id == id }) return
        selected = if (id in selected) selected - id else selected + id
    }

    /** Cria o usuário: valida tudo antes da rede e manda um envio por vez. */
    fun create() {
        if (!creating || !canSave) return
        val typedName = name.trim()
        val errors = createProblems(typedName)
        val roleIds = roleChoices.filter { it.selected }.map { it.id }
        message = if (roleIds.size > USER_ROLES_MAX) UsersText.TOO_MANY_ROLES else null
        fieldErrors = errors
        if (errors.isNotEmpty() || message != null) return
        val input = CreateUserInput(login, typedName, password, pin.ifEmpty { null }, roleIds)
        submit({ source.createUser(input) }) { response ->
            clearSecrets()
            onSaved(response.value, true)
        }
    }

    /** Salva o nome do usuário lido, com o `ETag` da última resposta. */
    fun saveName() {
        val current = version?.takeIf { !creating && canSave } ?: return
        val typedName = name.trim()
        val problem = nameProblem(typedName)
        fieldErrors = listOfNotNull(problem?.let { USER_FIELD_NAME to it }).toMap()
        if (problem == null) {
            submit({ source.updateUserName(current.value.id.toString(), typedName, current.etag) }) { response ->
                adoptSaved(response) { name = it.name }
                message = UsersText.SAVED_NAME
                onSaved(response.value, false)
            }
        }
    }

    /** Salva o conjunto inteiro de perfis (os inativos ainda atribuídos incluídos), com o `ETag` da última resposta. */
    fun saveRoles() {
        val current = version?.takeIf { !creating && canSave && !rolesReadOnly } ?: return
        val roleIds = roleChoices.filter { it.selected }.map { it.id }
        if (roleIds.size > USER_ROLES_MAX) {
            message = UsersText.TOO_MANY_ROLES
        } else {
            submit({ source.setUserRoles(current.value.id.toString(), roleIds, current.etag) }) { response ->
                adoptSaved(response) { selected = it.roles.map { role -> role.id.toString() }.toSet() }
                message = UsersText.SAVED_ROLES
                onSaved(response.value, false)
            }
        }
    }

    /** Relê o usuário (e os perfis, se ainda não vieram), descartando a edição; serve ao `412` e à leitura falha. */
    fun reload() {
        if (closed || saving) return
        load()
    }

    /** Fecha o formulário: cancela o que estiver em voo e esvazia senha e PIN. */
    fun close() {
        closed = true
        clearSecrets()
        jobs.cancel()
    }

    override fun toString(): String = "UserFormState(creating=$creating, loading=$loading, saving=$saving)"

    private fun createProblems(typedName: String): Map<String, String> {
        val errors = mutableMapOf<String, String>()
        if (!LOGIN_PATTERN.matches(login)) errors[USER_FIELD_LOGIN] = UsersText.LOGIN_INVALID
        nameProblem(typedName)?.let { errors[USER_FIELD_NAME] = it }
        passwordProblem(password, passwordConfirm)?.let { errors[USER_FIELD_PASSWORD] = it }
        val withPin = pin.isNotEmpty() || pinConfirm.isNotEmpty()
        if (withPin) pinProblem(pin, pinConfirm)?.let { errors[USER_FIELD_PIN] = it }
        return errors
    }

    private fun nameProblem(typed: String): String? =
        when {
            typed.isEmpty() -> UsersText.NAME_REQUIRED
            typed.length > USER_NAME_MAX -> UsersText.NAME_TOO_LONG
            else -> null
        }

    private fun clearSecrets() {
        password = ""
        passwordConfirm = ""
        pin = ""
        pinConfirm = ""
    }

    private fun load() {
        loading = true
        loadError = null
        ownScope.launch {
            try {
                if (canReadRoles && catalog.isEmpty()) catalog = source.roles()
                if (userId != null) adopt(source.user(userId))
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

    private fun adopt(read: RegistryVersion<UserResponse>) {
        version = read
        login = read.value.login
        name = read.value.name
        selected =
            read.value.roles
                .map { it.id.toString() }
                .toSet()
        fieldErrors = emptyMap()
        staleOffered = false
    }

    /** A resposta da escrita vira a versão atual; sem `ETag`, só "Recarregar". [apply] leva o que ela gravou à tela. */
    private fun adoptSaved(
        response: ApiResponse<UserResponse>,
        apply: (UserResponse) -> Unit,
    ) {
        try {
            version = source.versionOf(response)
            apply(response.value)
            fieldErrors = emptyMap()
        } catch (e: ApiError) {
            // Gravou, mas sem `ETag` não há versão para a próxima escrita: só "Recarregar".
            staleOffered = true
            message = e.userMessage
        }
    }

    private fun submit(
        action: () -> ApprovableAction<UserResponse>,
        done: (ApiResponse<UserResponse>) -> Unit,
    ) {
        message = null
        saving = true
        ownScope.launch {
            try {
                val response = approve(action())
                currentCoroutineContext().ensureActive()
                // Aprovação cancelada: o formulário fica, mas senha e PIN não ficam nos campos.
                if (response != null) done(response) else clearSecrets()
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

    private fun fail(failure: ApiError) {
        clearSecrets()
        val problem = failure as? ApiError.Problem
        if (problem?.status == LOGIN_IN_USE_STATUS && problem.code == LOGIN_IN_USE) {
            fieldErrors = mapOf(USER_FIELD_LOGIN to problem.userMessage)
            return
        }
        val fields = setOf(USER_FIELD_LOGIN, USER_FIELD_NAME, USER_FIELD_PASSWORD, USER_FIELD_PIN)
        when (val outcome = saveFailureOf(failure, fields)) {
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
}

/** Qual segredo a redefinição troca. */
enum class SecretKind { PASSWORD, PIN }

/** Quem tem o segredo redefinido e qual: o [kind], o [userId] e o [userName] (para o título). */
data class ResetTarget(
    val kind: SecretKind,
    val userId: String,
    val userName: String,
)

/**
 * A redefinição da senha ou do PIN de um usuário: o valor novo e a confirmação, mascarados, validados antes da rede sem
 * repetir o valor e esvaziados no sucesso, na recusa do servidor e em [close]. Um envio por vez; passa por [approve].
 */
class SecretResetState(
    private val source: AccessSource,
    scope: CoroutineScope,
    private val target: ResetTarget,
    permissions: Set<String>,
    private val approve: ResetApprove = { it.run(null) },
    private val onDone: (SecretKind) -> Unit = {},
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false

    val canManage = IAM_USERS_MANAGE in permissions
    val kind: SecretKind get() = target.kind
    val userName: String get() = target.userName

    var secret by mutableStateOf("")
    var confirmation by mutableStateOf("")
    var saving by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    /** Valida (sem repetir o valor) e redefine; `null` do [approve] (aprovação cancelada) mantém o diálogo. */
    fun submit() {
        if (closed || !canManage || saving) return
        error =
            when (kind) {
                SecretKind.PASSWORD -> passwordProblem(secret, confirmation)
                SecretKind.PIN -> pinProblem(secret, confirmation)
            }
        if (error != null) return
        val action =
            when (kind) {
                SecretKind.PASSWORD -> source.resetPassword(target.userId, PasswordReset(secret))
                SecretKind.PIN -> source.resetPin(target.userId, PinReset(secret))
            }
        message = null
        saving = true
        ownScope.launch {
            try {
                val response = approve(action)
                currentCoroutineContext().ensureActive()
                // Aprovação cancelada ou concluída: o valor digitado não fica no campo.
                clear()
                if (response != null) onDone(kind)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                clear()
                message = e.asApiError().userMessage
            } finally {
                saving = false
            }
        }
    }

    /** Fecha o diálogo: cancela o que estiver em voo e esvazia os campos. */
    fun close() {
        closed = true
        clear()
        jobs.cancel()
    }

    override fun toString(): String = "SecretResetState(kind=$kind, saving=$saving)"

    private fun clear() {
        secret = ""
        confirmation = ""
    }
}
