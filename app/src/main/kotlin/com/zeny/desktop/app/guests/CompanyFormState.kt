package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.CompanyEdit
import com.zeny.desktop.core.facade.CompanyVersion
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.form.FormField
import com.zeny.desktop.design.form.FormState
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.design.input.MoneyInput
import com.zeny.desktop.sdk.model.CompanyResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val MANAGE = "guests.companies.manage"
private const val CNPJ = "cnpj"
private const val CNPJ_ALREADY_IN_USE = "CNPJ_ALREADY_IN_USE"
private const val COMPANY_NOT_FOUND = "COMPANY_NOT_FOUND"
private const val INVALID_FORMAT = "INVALID_FORMAT"
private const val HTTP_NOT_FOUND = 404
private const val HTTP_SERVER_ERROR = 500
private const val MAX_NAME = 200
private const val MAX_REGISTRATION = 30
private const val MAX_EMAIL = 254
private const val MAX_PHONE = 30

/**
 * O cadastro (`companyId` nulo) e a edição da empresa [companyId] no diálogo da aba Empresas, com a situação
 * (desativar com confirmação, reativar). Na edição, os dados vêm de `profile` com o `ETag`, e o salvar o devolve no
 * `If-Match`; o `412` relê a empresa, refaz o formulário com ela, avisa e mantém o diálogo. Desativar e reativar
 * guardam a versão devolvida. O `404` encerra o diálogo e chama [onGone] com a mensagem. Qualquer mudança bem-sucedida
 * chama [onChanged] com a empresa nova (a busca se refaz). Sem `guests.companies.manage`, nada é gravado. Os erros do
 * servidor vão ao campo de mesmo nome (o `cnpj` com `INVALID_FORMAT` mostra "CNPJ inválido."); o que não tem campo vai
 * ao aviso do formulário, sempre com o texto do catálogo. Cadastro com resultado desconhecido não é repetido. Dado de
 * contato: o `toString` não mostra os campos.
 */
@Suppress("TooManyFunctions", "LongParameterList") // a porta, a empresa, as permissões, o escopo e os dois retornos
class CompanyFormState(
    private val source: CompanySource,
    private val companyId: String?,
    permissions: Set<String>,
    scope: CoroutineScope,
    private val onChanged: (CompanyResponse) -> Unit = {},
    private val onGone: (String) -> Unit = {},
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val canManage = MANAGE in permissions

    private var version by mutableStateOf<CompanyVersion?>(null)

    var form by mutableStateOf(formOf(null))
        private set

    var loading by mutableStateOf(companyId != null)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** O cadastro ou a edição foi gravada. */
    var saved by mutableStateOf(false)
        private set

    /** A empresa sumiu (`404`): o diálogo se fecha. */
    var gone by mutableStateOf(false)
        private set

    /** O aviso ou a recusa sem campo, em texto de pessoa. */
    var message by mutableStateOf<String?>(null)
        private set
    var confirmingDeactivate by mutableStateOf(false)
        private set

    private var closed = false

    /** O diálogo pode se fechar: salvou ou a empresa sumiu. */
    val finished: Boolean get() = saved || gone

    /** A situação lida; nula no cadastro e enquanto a empresa não foi lida. */
    val active: Boolean? get() = version?.company?.active

    val canDismiss: Boolean get() = !busy

    val canSave: Boolean
        get() = canManage && !busy && !finished && !closed && !loading && (companyId == null || version != null)

    val canDeactivate: Boolean get() = canManage && !busy && !finished && active == true

    val canReactivate: Boolean get() = canManage && !busy && !finished && active == false

    init {
        if (companyId != null) load()
    }

    fun reload() {
        if (companyId != null && loadError != null && !loading) load()
    }

    fun save() {
        if (!canSave) return
        message = null
        confirmingDeactivate = false
        form.clearServerErrors()
        if (!form.validate()) return
        val edit = edit()
        val sent = version
        busy = true
        ownScope.launch {
            try {
                val next = if (sent == null) source.create(edit) else source.update(sent, edit)
                if (closed) return@launch
                version = next
                saved = true
                onChanged(next.company)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (!closed) failSave(e as? ApiError ?: ApiError.Network(e), creating = sent == null)
            } finally {
                busy = false
            }
        }
    }

    fun askDeactivate() {
        if (!canDeactivate) return
        message = null
        confirmingDeactivate = true
    }

    fun cancelDeactivate() {
        confirmingDeactivate = false
    }

    fun confirmDeactivate() {
        val id = companyId
        if (!confirmingDeactivate || !canDeactivate || id == null) return
        confirmingDeactivate = false
        changeSituation(CompanyText.DEACTIVATED) { source.deactivate(id) }
    }

    fun reactivate() {
        val id = companyId
        if (!canReactivate || id == null) return
        changeSituation(CompanyText.REACTIVATED) { source.reactivate(id) }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "CompanyFormState(busy=$busy, saved=$saved)"

    private fun load() {
        val id = companyId ?: return
        loading = true
        loadError = null
        ownScope.launch {
            try {
                val fresh = source.profile(id)
                if (closed) return@launch
                version = fresh
                form = formOf(fresh.company)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (!closed) {
                    val failure = e as? ApiError ?: ApiError.Network(e)
                    if (isNotFound(failure)) vanish(failure) else loadError = failure.userMessage
                }
            } finally {
                loading = false
            }
        }
    }

    private fun changeSituation(
        done: String,
        call: suspend () -> CompanyVersion,
    ) {
        message = null
        busy = true
        ownScope.launch {
            try {
                val before = version?.company
                val next = call()
                if (closed) return@launch
                version = next
                message = done
                if (before != null && !sameData(before, next.company)) {
                    // Outra pessoa mudou os dados: salvar com os campos velhos e o ETag novo os apagaria.
                    form = formOf(next.company)
                    message = "$done ${CompanyText.STALE}"
                }
                onChanged(next.company)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (!closed) failSituation(e as? ApiError ?: ApiError.Network(e))
            } finally {
                busy = false
            }
        }
    }

    /** Os dados que o formulário e o `PUT` levam (inclusive o endereço); a situação e as datas não contam. */
    private fun sameData(
        a: CompanyResponse,
        b: CompanyResponse,
    ): Boolean = a.copy(active = b.active, createdAt = b.createdAt, updatedAt = b.updatedAt) == b

    private suspend fun failSituation(failure: ApiError) {
        when {
            isNotFound(failure) -> {
                vanish(failure)
            }

            isUnknownOutcome(failure) -> {
                message = CompanyText.LIFECYCLE_UNKNOWN
                reread()?.let {
                    form = formOf(it.company)
                    onChanged(it.company)
                }
            }

            else -> {
                message = failure.userMessage
            }
        }
    }

    private suspend fun failSave(
        failure: ApiError,
        creating: Boolean,
    ) {
        val code = (failure as? ApiError.Problem)?.code
        when {
            failure is ApiError.PreconditionFailed && !creating -> rereadAfterConflict()
            isNotFound(failure) -> vanish(failure)
            creating && isUnknownOutcome(failure) -> message = CompanyText.CREATE_UNKNOWN
            code == CNPJ_ALREADY_IN_USE -> onField(CNPJ, failure as ApiError.Problem)
            else -> form.applyServerErrors(if (failure is ApiError.Problem) withCnpjText(failure) else failure)
        }
    }

    /** O `412`: relê a empresa, refaz o formulário com ela e avisa; nada é reenviado. */
    private suspend fun rereadAfterConflict() {
        val fresh = reread()
        if (fresh != null) {
            form = formOf(fresh.company)
            message = CompanyText.STALE
        }
    }

    /** Relê a empresa e guarda a versão; em falha, avisa (o `404` encerra) e devolve nulo. */
    private suspend fun reread(): CompanyVersion? {
        val id = companyId ?: return null
        return try {
            source.profile(id).takeUnless { closed }?.also { version = it }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            val failure = e as? ApiError ?: ApiError.Network(e)
            when {
                closed -> Unit
                isNotFound(failure) -> vanish(failure)
                message == CompanyText.LIFECYCLE_UNKNOWN -> Unit
                else -> message = "${CompanyText.STALE_NOT_RELOADED} ${failure.userMessage}"
            }
            null
        }
    }

    private fun vanish(failure: ApiError) {
        gone = true
        onGone(failure.userMessage)
    }

    private fun isNotFound(failure: ApiError): Boolean =
        failure is ApiError.Problem && (failure.status == HTTP_NOT_FOUND || failure.code == COMPANY_NOT_FOUND)

    /** Rede, resposta fora do formato ou erro do servidor: a gravação pode ter acontecido. */
    private fun isUnknownOutcome(failure: ApiError): Boolean =
        failure is ApiError.Network ||
            failure is ApiError.IncompatibleResponse ||
            (failure is ApiError.Unexpected && failure.status >= HTTP_SERVER_ERROR)

    /** O `INVALID_FORMAT` do `cnpj` mostra o texto da tela, não o do servidor. */
    private fun withCnpjText(failure: ApiError.Problem): ApiError.Problem =
        ApiError.Problem(
            failure.status,
            failure.code,
            failure.detail,
            failure.fieldErrors.map {
                if (it.field == CNPJ && it.code == INVALID_FORMAT) it.copy(message = CompanyText.BAD_CNPJ) else it
            },
        )

    /** A recusa de um código conhecido vai para [name] com o texto do catálogo, nunca com o texto cru do servidor. */
    private fun onField(
        name: String,
        failure: ApiError.Problem,
    ) {
        val code = failure.code.orEmpty()
        form.applyServerErrors(
            ApiError.Problem(failure.status, code, null, listOf(FieldError(name, code, failure.userMessage))),
        )
    }

    private fun edit(): CompanyEdit {
        val limit = (MoneyInput.parse(text("creditLimit")) as? InputResult.Valid)?.value
        val cnpj = (CompanyText.parseCnpj(text(CNPJ)) as InputResult.Valid).value
        return CompanyEdit(
            legalName = text("legalName").trim(),
            tradeName = optional("tradeName"),
            cnpj = cnpj,
            stateRegistration = optional("stateRegistration"),
            municipalRegistration = optional("municipalRegistration"),
            email = optional("email"),
            billingEmail = optional("billingEmail"),
            phone = optional("phone"),
            contactName = optional("contactName"),
            creditLimit = limit,
        )
    }

    private fun text(name: String): String = form.fields.first { it.name == name }.text

    private fun optional(name: String): String? = text(name).trim().takeIf { it.isNotEmpty() }

    private fun formOf(company: CompanyResponse?) =
        FormState(
            listOf(
                FormField("legalName", "Razão social", company?.legalName.orEmpty()) { legalNameError(it) },
                limited("tradeName", "Nome fantasia", company?.tradeName, MAX_NAME),
                FormField(CNPJ, "CNPJ", company?.cnpj?.let(CompanyText::cnpj).orEmpty()) { cnpjError(it) },
                limited("stateRegistration", "Inscrição estadual", company?.stateRegistration, MAX_REGISTRATION),
                limited(
                    "municipalRegistration",
                    "Inscrição municipal",
                    company?.municipalRegistration,
                    MAX_REGISTRATION,
                ),
                limited("email", "E-mail", company?.email, MAX_EMAIL),
                limited("billingEmail", "E-mail de cobrança", company?.billingEmail, MAX_EMAIL),
                limited("phone", "Telefone", company?.phone, MAX_PHONE),
                limited("contactName", "Contato", company?.contactName, MAX_NAME),
                FormField("creditLimit", "Limite de crédito", limitText(company?.creditLimit)) { limitError(it) },
            ),
        )

    private fun limited(
        name: String,
        label: String,
        value: Option<String?>?,
        max: Int,
    ) = FormField(name, label, (value as? Option.Some)?.value.orEmpty()) {
        CompanyText.tooLong(max).takeIf { _ -> it.trim().length > max }
    }

    private fun legalNameError(text: String): String? =
        when {
            text.isBlank() -> CompanyText.NEED_LEGAL_NAME
            text.trim().length > MAX_NAME -> CompanyText.tooLong(MAX_NAME)
            else -> null
        }

    private fun cnpjError(text: String): String? =
        when (val parsed = CompanyText.parseCnpj(text)) {
            InputResult.Empty -> CompanyText.NEED_CNPJ
            is InputResult.Invalid -> parsed.message
            is InputResult.Valid -> null
        }

    private fun limitError(text: String): String? =
        when (val parsed = MoneyInput.parse(text)) {
            InputResult.Empty -> null
            is InputResult.Invalid -> parsed.message
            is InputResult.Valid -> CompanyText.LIMIT_NEGATIVE.takeIf { parsed.value.amount.signum() < 0 }
        }

    /** O limite do servidor no formato do campo; fora do formato, o texto como veio (salvar o recusa). */
    private fun limitText(creditLimit: Option<String?>?): String {
        val raw = (creditLimit as? Option.Some)?.value ?: return ""
        return runCatching { MoneyInput.format(Money.parse(raw)) }.getOrDefault(raw)
    }

    companion object {
        /** "Nova empresa", "Editar", "Desativar" e "Reativar" só existem com `guests.companies.manage`. */
        fun manages(permissions: Set<String>): Boolean = MANAGE in permissions
    }
}
