package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.FnrhEnvironment
import com.zeny.desktop.core.facade.FnrhSettingsInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.design.input.DocumentInput
import com.zeny.desktop.design.input.DocumentKind
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.FnrhSettingsResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

internal const val DEFAULT_REQUESTER_CPF = "defaultRequesterCpf"
internal const val PASSWORD = "password"
private const val USERNAME = "username"
private const val ENVIRONMENT = "environment"
private const val PASSWORD_FOR_ENVIRONMENT = "FNRH_PASSWORD_REQUIRED_FOR_ENVIRONMENT_CHANGE"
private val SETTINGS_FIELDS = setOf(DEFAULT_REQUESTER_CPF, USERNAME, PASSWORD)

/** O que a tela pede para confirmar antes de agir. */
enum class FnrhConfirmation { ENABLE, CLEAR }

/**
 * A aba "Configuração" da FNRH. A senha e o CPF padrão nunca vêm preenchidos: a senha gravada aparece como
 * "configurada" e o CPF como "configurado (final NN)". Como o `PUT` apaga o CPF padrão que não vai no corpo e o `GET`
 * só o devolve mascarado, com um CPF lido gravar exige digitá-lo de novo ou marcar "Remover o CPF padrão": a tela
 * recusa no campo, sem rede, e nunca reenvia o mascarado. Ambiente, usuário e `enabled` vão sempre com o valor da
 * tela (o lido, se ninguém mexeu); a senha em branco não é enviada. De desligada para ligada, e para "Limpar
 * credencial", há confirmação. A senha e o CPF digitados somem depois de gravar, na falha e ao cancelar. O `412` relê a
 * configuração e avisa. Só com `fnrh.settings.manage`.
 */
@Suppress("TooManyFunctions") // uma função por ação da aba
class FnrhSettingsState(
    private val source: FnrhSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var version by mutableStateOf<RegistryVersion<FnrhSettingsResponse>?>(null)
    private var closed = false

    val canManage = FNRH_SETTINGS_MANAGE in permissions

    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var status by mutableStateOf<FnrhStatusView?>(null)
        private set
    var confirmation by mutableStateOf<FnrhConfirmation?>(null)
        private set

    var environment by mutableStateOf<FnrhEnvironment?>(null)
    var username by mutableStateOf("")
    var password by mutableStateOf("")
    var defaultCpf by mutableStateOf("")
    var removeDefaultCpf by mutableStateOf(false)
    var enabled by mutableStateOf(false)

    val passwordSummary: String
        get() = if (version?.value?.passwordSet == true) FnrhText.PASSWORD_SET else FnrhText.PASSWORD_UNSET

    /** "configurado (final NN)" quando há CPF padrão gravado. */
    val cpfSummary: String?
        get() = readCpf()?.let(FnrhText::cpfSummary)

    /** "Atual: Outro (X)" quando o servidor devolve um ambiente que este cliente não conhece. */
    val unknownEnvironment: String?
        get() =
            version?.value?.environment?.takeIf { environment == null }?.let {
                FnrhText.CURRENT_PREFIX +
                    FnrhText.environment(it)
            }

    val canSave: Boolean
        get() = canManage && !loading && !saving && version != null && confirmation == null

    init {
        reload()
    }

    /** Relê a configuração (e o status); o que estava digitado some. [notice] aparece depois da leitura. */
    fun reload(notice: String? = null) {
        if (closed) return
        loading = true
        error = null
        ownScope.launch {
            try {
                show(source.settings())
                message = notice
                readStatus()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                error = e.asApiError().userMessage
            }
            loading = false
        }
    }

    fun save() {
        if (!canSave) return
        message = null
        val input = checked() ?: return
        if (input.enabled && version?.value?.enabled == false) confirmation = FnrhConfirmation.ENABLE else submit(input)
    }

    /** "Limpar credencial": pede a confirmação. */
    fun requestClear() {
        if (!canSave) return
        message = null
        confirmation = FnrhConfirmation.CLEAR
    }

    fun confirm() {
        val asked = confirmation ?: return
        confirmation = null
        when (asked) {
            FnrhConfirmation.ENABLE -> checked()?.let(::submit)
            FnrhConfirmation.CLEAR -> clear()
        }
    }

    /** Cancela a confirmação sem enviar nada; o que se digitou de segredo some. */
    fun cancel() {
        confirmation = null
        clearTyped()
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "FnrhSettingsState(loading=$loading, saving=$saving)"

    private fun readCpf(): String? =
        (version?.value?.defaultRequesterCpf as? Option.Some)?.value?.takeIf { it.isNotBlank() }

    private fun clearTyped() {
        password = ""
        defaultCpf = ""
    }

    private fun show(fresh: RegistryVersion<FnrhSettingsResponse>) {
        val read = fresh.value
        version = fresh
        environment = FnrhEnvironment.of(read.environment)
        username = (read.username as? Option.Some)?.value.orEmpty()
        enabled = read.enabled
        clearTyped()
        removeDefaultCpf = false
        fieldErrors = emptyMap()
        message = null
        confirmation = null
    }

    private suspend fun readStatus() {
        val read = readOr(null) { source.status() } ?: return
        val zone = readOr(null) { source.hotelZone() } ?: ZoneId.systemDefault()
        currentCoroutineContext().ensureActive()
        status = fnrhStatusView(read, zone)
    }

    /** Confere o que a tela sabe conferir sem rede; com alguma recusa, ela fica no campo e devolve `null`. */
    private fun checked(): FnrhSettingsInput? {
        val errors = mutableMapOf<String, String>()
        val chosen = environment
        if (chosen == null) errors[ENVIRONMENT] = FnrhText.ENVIRONMENT_REQUIRED
        if (':' in username) errors[USERNAME] = FnrhText.USERNAME_COLON
        val cpf = cpfToSend(errors)
        fieldErrors = errors
        if (errors.isNotEmpty() || chosen == null) return null
        return FnrhSettingsInput(
            environment = chosen,
            username = username.trim().ifEmpty { null },
            password = password.takeIf { it.isNotBlank() },
            defaultRequesterCpf = cpf,
            enabled = enabled,
        )
    }

    private fun cpfToSend(errors: MutableMap<String, String>): String? {
        val typed = defaultCpf.trim()
        return when {
            removeDefaultCpf -> {
                null
            }

            typed.isEmpty() -> {
                if (readCpf() != null) errors[DEFAULT_REQUESTER_CPF] = FnrhText.RETYPE_OR_REMOVE_CPF
                null
            }

            else -> {
                val parsed = DocumentInput.parse(typed)
                if (parsed is InputResult.Valid && parsed.value.kind == DocumentKind.CPF) {
                    parsed.value.value
                } else {
                    errors[DEFAULT_REQUESTER_CPF] = FnrhText.INVALID_CPF
                    null
                }
            }
        }
    }

    private fun submit(input: FnrhSettingsInput) {
        val etag = version?.etag ?: return
        clearTyped()
        saving = true
        ownScope.launch {
            try {
                val saved = source.updateSettings(etag, input)
                currentCoroutineContext().ensureActive()
                show(saved)
                message = FnrhText.SETTINGS_SAVED
                readStatus()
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

    private fun clear() {
        val etag = version?.etag ?: return
        clearTyped()
        saving = true
        ownScope.launch {
            try {
                val cleared = source.clearCredentials(etag)
                currentCoroutineContext().ensureActive()
                show(cleared)
                message = FnrhText.CREDENTIAL_CLEARED
                readStatus()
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
        when (val outcome = saveFailureOf(failure, SETTINGS_FIELDS)) {
            is SaveFailure.Stale -> {
                reload(FnrhText.SETTINGS_CHANGED)
            }

            is SaveFailure.Refused -> {
                val environmentChange = (failure as? ApiError.Problem)?.code == PASSWORD_FOR_ENVIRONMENT
                fieldErrors =
                    if (environmentChange) {
                        outcome.fieldErrors + (PASSWORD to failure.userMessage)
                    } else {
                        outcome.fieldErrors
                    }
                message = if (environmentChange) null else outcome.message
            }
        }
    }
}
