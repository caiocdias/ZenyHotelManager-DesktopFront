package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.GuestAddressInput
import com.zeny.desktop.core.facade.GuestPreferencesInput
import com.zeny.desktop.core.facade.GuestProfileEdit
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.form.FormField
import com.zeny.desktop.design.form.FormState
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val MANAGE = "guests.profiles.manage"
private const val OTHER = "OTHER"
private const val BRAZIL = "BR"
private const val MAX_NAME = 200
private const val MAX_GENDER_DESCRIPTION = 100
private const val GENDER_DESCRIPTION_REQUIRES_OTHER = "GENDER_DESCRIPTION_REQUIRES_OTHER_GENDER"
private const val ADDRESS_REQUIRES_BRAZIL = "ADDRESS_REQUIRES_BRAZIL_RESIDENCE"
private const val DIETARY_REQUIRES_CONSENT = "DIETARY_RESTRICTIONS_REQUIRE_CONSENT"
private const val DIETARY = "dietaryRestrictions"
private const val MAX_DIETARY = 500
private val COUNTRY = Regex("^[A-Za-z]{2}$")
private const val BAD_COUNTRY = "Use 2 letras, como BR."

/**
 * A edição da aba Dados sobre a versão [current] do perfil: nome, nome social, e-mail, telefone, nascimento,
 * nacionalidade, país de residência, gênero, descrição do gênero, observações e [vip]. O resto do perfil a fachada
 * reenvia com o valor lido. A descrição do gênero só aparece e só é exigida com o gênero `OTHER`; com outro gênero ela
 * vai como `null`, e [genderDescriptionWarning] avisa que será apagada. Com endereço gravado, um país de residência
 * fora do Brasil mostra [residenceCountryWarning] antes do envio.
 *
 * Sem `guests.profiles.manage`, ou com o perfil fora de `ACTIVE`, nada vai ao servidor. O sucesso chama [onSaved] com
 * a versão nova. O `412` relê o perfil, refaz o formulário com ele, chama [onReread] e avisa, sem reenviar. As recusas
 * mostram o texto do catálogo, nunca o `code`. Dado pessoal: o `toString` não mostra os campos.
 */
@Suppress("LongParameterList", "TooManyFunctions") // a porta, a versão, as permissões, o escopo e os dois avisos
class GuestEditState(
    private val source: GuestSource,
    current: GuestVersion,
    permissions: Set<String>,
    scope: CoroutineScope,
    private val onSaved: (GuestVersion) -> Unit = {},
    private val onReread: (GuestVersion) -> Unit = {},
    private val dietaryAllowed: () -> Boolean = { false },
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val canManage = MANAGE in permissions

    private var version by mutableStateOf(current)

    var form by mutableStateOf(formOf(current.guest))
        private set

    var vip by mutableStateOf(current.guest.vip)

    var busy by mutableStateOf(false)
        private set

    var saved by mutableStateOf(false)
        private set

    /** O aviso ou a recusa sem campo, já em texto de pessoa. */
    var message by mutableStateOf<String?>(null)
        private set

    private var closed = false

    /** O valor serial do gênero escolhido; vazio é "sem gênero". */
    val gender: String get() = field("gender").text

    val showsGenderDescription: Boolean get() = gender == OTHER

    val genderDescriptionWarning: String?
        get() =
            GuestText.GENDER_DESCRIPTION_WILL_BE_CLEARED.takeIf {
                !showsGenderDescription && field("genderDescription").text.isNotBlank()
            }

    val residenceCountryWarning: String?
        get() =
            GuestText.ADDRESS_NEEDS_BRAZIL.takeIf {
                version.guest.address.valueOrNull() != null &&
                    field("residenceCountry").text.trim().uppercase() != BRAZIL
            }

    /**
     * A restrição alimentar só se edita com o consentimento `DIETARY_RESTRICTIONS` ativo; travada (sem ele, ou com a
     * lista de consentimentos carregando ou em falha), o `PUT` leva o valor lido do perfil, nunca `null` por omissão.
     */
    val dietaryLocked: Boolean get() = !dietaryAllowed()

    val dietaryHint: String? get() = GuestText.DIETARY_NEEDS_CONSENT.takeIf { dietaryLocked }

    val canSave: Boolean
        get() = canManage && !busy && !saved && !closed && version.guest.status == GuestResponse.Status.ACTIVE

    fun selectGender(value: String) {
        if (value in GuestText.GENDERS) field("gender").onChange(value)
    }

    fun save() {
        if (!canSave) return
        message = null
        form.clearServerErrors()
        if (!form.validate()) return
        val edit = edit()
        val sent = version
        busy = true
        ownScope.launch {
            try {
                val next = source.update(sent, edit)
                if (closed) return@launch
                version = next
                saved = true
                message = GuestText.SAVED
                onSaved(next)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (!closed) fail(e as? ApiError ?: ApiError.Network(e))
            } finally {
                busy = false
            }
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "GuestEditState(busy=$busy, saved=$saved)"

    private suspend fun fail(failure: ApiError) {
        val code = (failure as? ApiError.Problem)?.code
        when {
            failure is ApiError.PreconditionFailed -> reread()
            code == GENDER_DESCRIPTION_REQUIRES_OTHER -> onField(genderTarget(), failure)
            code == ADDRESS_REQUIRES_BRAZIL -> onField("residenceCountry", failure)
            code == DIETARY_REQUIRES_CONSENT -> onField(DIETARY, failure)
            failure is ApiError.Problem && failure.fieldErrors.isNotEmpty() -> form.applyServerErrors(failure)
            else -> message = failure.userMessage
        }
    }

    /** O `412`: relê o perfil, refaz o formulário com ele e avisa; nada é reenviado. */
    private suspend fun reread() {
        try {
            val fresh = source.profile(version.guest.id.toString())
            if (closed) return
            version = fresh
            form = formOf(fresh.guest)
            vip = fresh.guest.vip
            message = GuestText.STALE
            onReread(fresh)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            message = "${GuestText.STALE_NOT_RELOADED} ${(e as? ApiError ?: ApiError.Network(e)).userMessage}"
        }
    }

    private fun genderTarget() = if (showsGenderDescription) "genderDescription" else "gender"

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

    private fun edit(): GuestProfileEdit {
        val birth = (DateInput.parse(text("birthDate")) as? InputResult.Valid)?.value
        return GuestProfileEdit(
            fullName = text("fullName").trim(),
            socialName = optional("socialName"),
            email = optional("email"),
            phone = optional("phone"),
            birthDate = birth,
            nationality = optional("nationality")?.uppercase(),
            residenceCountry = optional("residenceCountry")?.uppercase(),
            gender = gender.takeIf { it.isNotEmpty() },
            genderDescription = if (showsGenderDescription) optional("genderDescription") else null,
            notes = optional("notes"),
            vip = vip,
            address = readAddress(),
            preferences = readPreferences(),
            dietaryRestrictions = dietary(),
        )
    }

    /** Travada, a restrição vai com o valor lido; editável, com o digitado (em branco vira `null`). */
    private fun dietary(): String? =
        if (dietaryLocked) version.guest.dietaryRestrictions.valueOrNull() else optional(DIETARY)

    // A tela ainda não edita endereço, preferências nem restrição alimentar: o `PUT` leva o valor lido do perfil.
    private fun readAddress(): GuestAddressInput? =
        (version.guest.address as? Option.Some)?.value?.let {
            GuestAddressInput(
                street = it.street,
                number = it.number,
                complement = (it.complement as? Option.Some)?.value,
                district = it.district,
                city = it.city,
                ibgeCityCode = it.ibgeCityCode,
                state = it.state.value,
                postalCode = it.postalCode,
            )
        }

    private fun readPreferences(): GuestPreferencesInput {
        val read = version.guest.preferences
        return GuestPreferencesInput(
            bed = (read.bed as? Option.Some)?.value,
            floor = (read.floor as? Option.Some)?.value,
            pillow = (read.pillow as? Option.Some)?.value,
        )
    }

    private fun field(name: String): FormField = form.fields.first { it.name == name }

    private fun text(name: String): String = field(name).text

    private fun optional(name: String): String? = text(name).trim().takeIf { it.isNotEmpty() }

    private fun formOf(guest: GuestResponse) =
        FormState(
            listOf(
                FormField("fullName", "Nome completo", guest.fullName) { nameError(it) },
                FormField("socialName", "Nome social", guest.socialName.text()) { longName(it) },
                FormField("email", "E-mail", guest.email.text()),
                FormField("phone", "Telefone", guest.phone.text()),
                FormField("birthDate", "Data de nascimento", birthText(guest.birthDate.text())) { birthError(it) },
                FormField("nationality", "Nacionalidade", guest.nationality.text()) { countryError(it) },
                FormField("residenceCountry", "País de residência", guest.residenceCountry.text()) {
                    countryError(it)
                },
                FormField("gender", "Gênero", guest.gender.serial()),
                FormField("genderDescription", "Descrição do gênero", guest.genderDescription.text()) {
                    genderDescriptionError(it)
                },
                FormField("notes", "Observações", guest.notes.text()),
                FormField(DIETARY, "Restrição alimentar", guest.dietaryRestrictions.text()) { dietaryError(it) },
            ),
        )

    private fun nameError(text: String): String? = if (text.isBlank()) GuestText.NEED_NAME else longName(text)

    private fun longName(text: String): String? = GuestText.NAME_TOO_LONG.takeIf { text.trim().length > MAX_NAME }

    private fun birthError(text: String): String? = (DateInput.parse(text) as? InputResult.Invalid)?.message

    private fun countryError(text: String): String? =
        BAD_COUNTRY.takeIf { text.isNotBlank() && !COUNTRY.matches(text.trim()) }

    private fun dietaryError(text: String): String? =
        GuestText.DIETARY_TOO_LONG.takeIf { !dietaryLocked && text.trim().length > MAX_DIETARY }

    private fun genderDescriptionError(text: String): String? =
        when {
            !showsGenderDescription -> null
            text.isBlank() -> GuestText.NEED_GENDER_DESCRIPTION
            text.trim().length > MAX_GENDER_DESCRIPTION -> GuestText.GENDER_DESCRIPTION_TOO_LONG
            else -> null
        }
}

private fun <T> Option<T?>.valueOrNull(): T? = (this as? Option.Some)?.value

private fun Option<String?>.text(): String = valueOrNull().orEmpty()

private fun Option<GuestResponse.Gender?>.serial(): String = valueOrNull()?.value.orEmpty()

/** A data do servidor (`YYYY-MM-DD`) no formato da tela; fora do formato, o texto como veio (salvar o recusa). */
private fun birthText(raw: String): String =
    if (raw.isEmpty()) raw else runCatching { DateInput.format(BusinessDate.parse(raw)) }.getOrDefault(raw)
