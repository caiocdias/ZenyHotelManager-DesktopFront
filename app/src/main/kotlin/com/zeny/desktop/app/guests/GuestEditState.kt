package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.CompanyChoice
import com.zeny.desktop.core.facade.GuestAddressInput
import com.zeny.desktop.core.facade.GuestPreferencesInput
import com.zeny.desktop.core.facade.GuestProfileEdit
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.form.FormField
import com.zeny.desktop.design.form.FormState
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.GuestAddressDto
import com.zeny.desktop.sdk.model.GuestPreferencesDto
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val MANAGE = "guests.profiles.manage"
private const val COMPANIES_READ = "guests.companies.read"
private const val COMPANY_INACTIVE = "COMPANY_INACTIVE"
private const val UNKNOWN_COMPANY = "UNKNOWN_COMPANY"
private const val OTHER = "OTHER"
private const val BRAZIL = "BR"
private const val MAX_NAME = 200
private const val MAX_GENDER_DESCRIPTION = 100
private const val GENDER_DESCRIPTION_REQUIRES_OTHER = "GENDER_DESCRIPTION_REQUIRES_OTHER_GENDER"
private const val ADDRESS_REQUIRES_BRAZIL = "ADDRESS_REQUIRES_BRAZIL_RESIDENCE"
private const val DIETARY_REQUIRES_CONSENT = "DIETARY_RESTRICTIONS_REQUIRE_CONSENT"
private const val INVALID_ADDRESS = "INVALID_ADDRESS"
private const val DIETARY = "dietaryRestrictions"
private const val ADDRESS = "address"
private const val STATE = "address.state"
private const val POSTAL_CODE = "address.postalCode"
private const val IBGE_CODE = "address.ibgeCityCode"
private const val COMPLEMENT = "address.complement"
private const val MAX_DIETARY = 500
private const val MAX_PREFERENCE = 60
private const val BED = "preferences.bed"
private const val FLOOR = "preferences.floor"
private const val PILLOW = "preferences.pillow"
private val POSTAL_CODE_SHAPE = Regex("^\\d{5}-?\\d{3}$")
private val IBGE_CODE_SHAPE = Regex("^\\d{7}$")

/** Os campos obrigatórios do endereço, pelo nome do servidor (`errors[]` vem com `address.<campo>`). */
private val ADDRESS_REQUIRED =
    listOf("address.street", "address.number", "address.district", "address.city", IBGE_CODE, STATE, POSTAL_CODE)
private val ADDRESS_FIELDS = ADDRESS_REQUIRED + COMPLEMENT
private val COUNTRY = Regex("^[A-Za-z]{2}$")
private const val BAD_COUNTRY = "Use 2 letras, como BR."

/**
 * A edição da aba Dados sobre a versão [current] do perfil: nome, nome social, e-mail, telefone, nascimento,
 * nacionalidade, país de residência, gênero, descrição do gênero, observações, [vip], endereço, preferências e
 * restrição alimentar e, com `guests.companies.read`, a empresa ([chooseCompany] entre as ativas do [companyPicker], ou
 * nenhuma); sem a permissão, a empresa lida vai como veio. A empresa vai sempre explícita: `null` só quando o usuário
 * escolhe "Sem empresa", nunca por omissão, e a lida e hoje desativada continua e é reenviada. A descrição do gênero só
 * aparece e só é exigida com o gênero `OTHER`; com outro gênero ela vai como `null`, e [genderDescriptionWarning]
 * avisa que será apagada. Com endereço preenchido, um país de residência fora do Brasil mostra
 * [residenceCountryWarning] antes do envio.
 *
 * O endereço vai inteiro ou nenhum ([removeAddress]): o parcial aponta os campos que faltam, e o CEP, o código IBGE e a
 * UF (lista fechada) são conferidos antes do envio. A restrição alimentar só se edita com [dietaryAllowed]; travada,
 * vai com o valor lido do perfil.
 *
 * Sem `guests.profiles.manage`, ou com o perfil fora de `ACTIVE`, nada vai ao servidor. O sucesso chama [onSaved] com
 * a versão nova. O `412` relê o perfil, refaz o formulário com ele, chama [onReread] e avisa, sem reenviar. As recusas
 * mostram o texto do catálogo, nunca o `code`. Dado pessoal: o `toString` não mostra os campos.
 */
@Suppress("LongParameterList", "TooManyFunctions") // a porta, a versão, as permissões, o escopo e os três retornos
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

    /** A recusa do endereço como um todo (`errors[]` com `address` puro), no bloco do endereço. */
    var addressMessage by mutableStateOf<String?>(null)
        private set

    /** A empresa que vai no `PUT` (id); `null` é "Sem empresa". Começa na lida e só [chooseCompany] a troca. */
    var companyId by mutableStateOf(linkedCompanyId(current))
        private set

    /** O nome da empresa de [companyId], lido por id; nulo enquanto não chega, se falhou ou se o id foi trocado. */
    private var company by mutableStateOf<CompanyChoice?>(null)

    /** O quadro de busca da escolha da empresa está aberto. */
    var pickingCompany by mutableStateOf(false)
        private set

    /** A recusa da empresa (`COMPANY_INACTIVE`, `UNKNOWN_COMPANY`), no campo "Empresa". */
    var companyMessage by mutableStateOf<String?>(null)
        private set

    /** A empresa só se escolhe com `guests.companies.read` (além de `guests.profiles.manage`). */
    val canChooseCompany: Boolean = canManage && COMPANIES_READ in permissions

    /** As empresas ativas para escolher; nulo sem [canChooseCompany]. */
    val companyPicker: GuestCompanyPicker? = if (canChooseCompany) GuestCompanyPicker(source, ownScope) else null

    private var companyGeneration = 0
    private var closed = false

    /** O texto do campo "Empresa": "Sem empresa", o nome (com "(desativada)") ou, sem o nome, "Empresa vinculada". */
    val companyLabel: String
        get() =
            when (val id = companyId) {
                null -> GuestText.NO_COMPANY
                else -> company?.takeIf { it.id == id }?.let(GuestText::companyName) ?: GuestText.COMPANY_LINKED
            }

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
                hasAddress && field("residenceCountry").text.trim().uppercase() != BRAZIL
            }

    /** Algum campo do endereço preenchido: então todos os obrigatórios têm de estar. */
    val hasAddress: Boolean get() = ADDRESS_FIELDS.any { text(it).isNotBlank() }

    /** A UF escolhida (sigla); vazia sem endereço. */
    val uf: String get() = text(STATE)

    /**
     * A restrição alimentar só se edita com o consentimento `DIETARY_RESTRICTIONS` ativo; travada (sem ele, ou com a
     * lista de consentimentos carregando ou em falha), o `PUT` leva o valor lido do perfil, nunca `null` por omissão.
     */
    val dietaryLocked: Boolean get() = !dietaryAllowed()

    val dietaryHint: String? get() = GuestText.DIETARY_NEEDS_CONSENT.takeIf { dietaryLocked }

    val canSave: Boolean
        get() = canManage && !busy && !saved && !closed && version.guest.status == GuestResponse.Status.ACTIVE

    /** Abre a busca de empresa (sem filtro de nome, a primeira página). */
    fun openCompanyPicker() {
        val picker = companyPicker ?: return
        if (!canSave) return
        pickingCompany = true
        picker.search()
    }

    fun closeCompanyPicker() {
        pickingCompany = false
    }

    /** Escolhe a empresa ([choice] nulo é "Sem empresa"); sem [canChooseCompany] ou com a edição travada, nada. */
    fun chooseCompany(choice: CompanyChoice?) {
        if (!canChooseCompany || !canSave) return
        companyGeneration++
        companyId = choice?.id
        company = choice
        companyMessage = null
        pickingCompany = false
    }

    fun selectGender(value: String) {
        if (value in GuestText.GENDERS) field("gender").onChange(value)
    }

    /** Só uma das 27 UFs do contrato. */
    fun selectState(value: String) {
        if (value in GuestText.STATES) field(STATE).onChange(value)
    }

    /** Esvazia o endereço: salvar envia `address = null`. */
    fun removeAddress() {
        ADDRESS_FIELDS.forEach { field(it).onChange("") }
        addressMessage = null
    }

    fun save() {
        if (!canSave) return
        message = null
        addressMessage = null
        companyMessage = null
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
            code == COMPANY_INACTIVE || code == UNKNOWN_COMPANY -> companyMessage = failure.userMessage
            failure is ApiError.Problem && failure.fieldErrors.isNotEmpty() -> onFields(failure)
            else -> message = failure.userMessage
        }
    }

    /** O `address` puro vai ao bloco do endereço; os demais, aos campos (`address.<campo>`, `preferences.<campo>`…). */
    private fun onFields(failure: ApiError.Problem) {
        val (whole, rest) = failure.fieldErrors.partition { it.field == ADDRESS }
        whole.firstOrNull()?.let {
            addressMessage = if (failure.code == INVALID_ADDRESS) failure.userMessage else it.message
        }
        if (rest.isNotEmpty()) form.applyServerErrors(ApiError.Problem(failure.status, failure.code, null, rest))
    }

    /** O `412`: relê o perfil, refaz o formulário com ele e avisa; nada é reenviado. */
    private suspend fun reread() {
        try {
            val fresh = source.profile(version.guest.id.toString())
            if (closed) return
            version = fresh
            form = formOf(fresh.guest)
            vip = fresh.guest.vip
            resetCompany(fresh)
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
            address = address(),
            preferences = GuestPreferencesInput(optional(BED), optional(FLOOR), optional(PILLOW)),
            dietaryRestrictions = dietary(),
            companyId = companyId,
        )
    }

    /** A empresa de [fresh] vira a escolhida (a lida), e o nome dela é lido de novo. */
    private fun resetCompany(fresh: GuestVersion) {
        companyId = linkedCompanyId(fresh)
        company = null
        companyMessage = null
        readCompanyName()
    }

    /** O nome da empresa de [companyId] (só com [canChooseCompany]); a resposta de uma leitura mais velha cai fora. */
    private fun readCompanyName() {
        val id = companyId
        if (!canChooseCompany || id == null) return
        val mine = ++companyGeneration
        ownScope.launch {
            try {
                val read = source.company(id)
                if (!closed && mine == companyGeneration) company = read
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                // Sem o nome o campo mostra "Empresa vinculada"; o id lido continua indo no `PUT`.
                currentCoroutineContext().ensureActive()
            }
        }
    }

    /** Travada, a restrição vai com o valor lido; editável, com o digitado (em branco vira `null`). */
    private fun dietary(): String? =
        if (dietaryLocked) version.guest.dietaryRestrictions.valueOrNull() else optional(DIETARY)

    private fun address(): GuestAddressInput? =
        if (!hasAddress) {
            null
        } else {
            GuestAddressInput(
                street = text("address.street").trim(),
                number = text("address.number").trim(),
                complement = optional(COMPLEMENT),
                district = text("address.district").trim(),
                city = text("address.city").trim(),
                ibgeCityCode = text(IBGE_CODE).trim(),
                state = text(STATE),
                postalCode = text(POSTAL_CODE).trim(),
            )
        }

    init {
        readCompanyName()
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
            ) + addressFields(guest.address.valueOrNull()) + preferenceFields(guest.preferences),
        )

    private fun addressFields(address: GuestAddressDto?) =
        listOf(
            FormField("address.street", "Logradouro", address?.street.orEmpty()) { addressError(it) },
            FormField("address.number", "Número", address?.number.orEmpty()) { addressError(it) },
            FormField(COMPLEMENT, "Complemento", address?.complement?.valueOrNull().orEmpty()),
            FormField("address.district", "Bairro", address?.district.orEmpty()) { addressError(it) },
            FormField("address.city", "Cidade", address?.city.orEmpty()) { addressError(it) },
            FormField(IBGE_CODE, "Código IBGE do município", address?.ibgeCityCode.orEmpty()) {
                addressError(it) ?: shapeError(it, IBGE_CODE_SHAPE, GuestText.BAD_IBGE_CODE)
            },
            FormField(STATE, "UF", address?.state?.value.orEmpty()) { addressError(it) },
            FormField(POSTAL_CODE, "CEP", address?.postalCode.orEmpty()) {
                addressError(it) ?: shapeError(it, POSTAL_CODE_SHAPE, GuestText.BAD_POSTAL_CODE)
            },
        )

    private fun preferenceFields(preferences: GuestPreferencesDto) =
        listOf(
            FormField(FLOOR, "Andar", preferences.floor.text()) { preferenceError(it) },
            FormField(BED, "Cama", preferences.bed.text()) { preferenceError(it) },
            FormField(PILLOW, "Travesseiro", preferences.pillow.text()) { preferenceError(it) },
        )

    /** Com algum campo do endereço preenchido, cada obrigatório vazio aponta que falta. */
    private fun addressError(text: String): String? =
        GuestText.NEED_ADDRESS_FIELD.takeIf { text.isBlank() && hasAddress }

    /** Em branco não se confere a forma (o vazio é do [addressError]). */
    private fun shapeError(
        text: String,
        shape: Regex,
        error: String,
    ): String? = error.takeIf { text.isNotBlank() && !shape.matches(text.trim()) }

    private fun preferenceError(text: String): String? =
        GuestText.PREFERENCE_TOO_LONG.takeIf { text.trim().length > MAX_PREFERENCE }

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

private fun linkedCompanyId(version: GuestVersion): String? {
    val id = version.guest.companyId.valueOrNull()
    return id?.toString()
}

private fun <T> Option<T?>.valueOrNull(): T? = (this as? Option.Some)?.value

private fun Option<String?>.text(): String = valueOrNull().orEmpty()

private fun Option<GuestResponse.Gender?>.serial(): String = valueOrNull()?.value.orEmpty()

/** A data do servidor (`YYYY-MM-DD`) no formato da tela; fora do formato, o texto como veio (salvar o recusa). */
private fun birthText(raw: String): String =
    if (raw.isEmpty()) raw else runCatching { DateInput.format(BusinessDate.parse(raw)) }.getOrDefault(raw)
