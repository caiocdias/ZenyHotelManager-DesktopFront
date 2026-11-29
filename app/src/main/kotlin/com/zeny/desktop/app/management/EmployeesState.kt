package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.EmployeeInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.DepartmentResponse
import com.zeny.desktop.sdk.model.EmployeeResponse
import com.zeny.desktop.sdk.model.UserResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import java.text.Collator
import java.util.Locale

private const val EMPLOYEE_NAME = "name"
private const val EMPLOYEE_POSITION = "position"
private const val EMPLOYEE_EMAIL = "email"
private const val EMPLOYEE_PHONE = "phone"
private const val EMPLOYEE_DEPARTMENT = "departmentId"
private const val EMPLOYEE_USER = "userId"
private const val NAME_MAX = 120
private const val POSITION_MAX = 80
private const val EMAIL_MAX = 254
private const val PHONE_MAX = 30
private val PHONE_PATTERN = Regex("""[0-9+() -]*""")
private val EMAIL_SHAPE = Regex("""[^@\s]+@[^@\s]+""")
private val BY_NAME: Collator = Collator.getInstance(Locale.forLanguageTag("pt-BR"))

/**
 * A aba "Colaboradores" da seção "Pessoal": a lista em ordem de nome, ativos e (com "Mostrar inativos") inativos,
 * filtrável por setor. Criar e alterar nome, cargo, setor, e-mail, telefone e o vínculo com um usuário; desativar e
 * reativar. E-mail e telefone vazios vão como `null`; o telefone segue o padrão do contrato (recusado no campo, sem
 * rede). O vínculo só oferece usuários ativos (`iam.users.read`); sem essa leitura, ou com ela falha, o vínculo lido
 * volta como veio (ADR 0016) e a aba diz por quê. Só "Sem vínculo" manda `null`. Escreve com
 * `staff.employees.manage`. Nome, e-mail e telefone não vão para o `toString`.
 */
@Suppress("TooManyFunctions") // a base pede uma função por papel; o resto é o formulário
class EmployeesState(
    private val source: StaffConfigSource,
    private val access: AccessSource?,
    scope: CoroutineScope,
    private val permissions: Set<String>,
) : RegistryListState<EmployeeResponse, EmployeeInput>(
        scope,
        permissions,
        STAFF_EMPLOYEES_MANAGE,
        setOf(EMPLOYEE_NAME, EMPLOYEE_POSITION, EMPLOYEE_EMAIL, EMPLOYEE_PHONE, EMPLOYEE_DEPARTMENT, EMPLOYEE_USER),
        mapOf(
            "USER_ALREADY_LINKED" to EMPLOYEE_USER,
            "USER_INACTIVE" to EMPLOYEE_USER,
            "UNKNOWN_USER" to EMPLOYEE_USER,
        ),
    ) {
    var name by mutableStateOf("")
    var position by mutableStateOf("")
    var email by mutableStateOf("")
    var phone by mutableStateOf("")

    /** O setor do colaborador; `null` enquanto não escolhido. */
    var departmentId by mutableStateOf<String?>(null)
        private set

    /** O usuário vinculado (o lido, na edição); `null` é "Sem vínculo". */
    var linkUserId by mutableStateOf<String?>(null)
        private set

    /** Os setores, na ordem do servidor. */
    var departments by mutableStateOf<List<DepartmentResponse>>(emptyList())
        private set

    /** Os setores foram lidos; `false` é falha de leitura. */
    var departmentsRead by mutableStateOf(true)
        private set

    /** Os usuários ativos que o vínculo oferece. */
    var users by mutableStateOf<List<UserResponse>>(emptyList())
        private set
    private var usersRead by mutableStateOf(false)

    /** O filtro por setor da lista; `null` mostra todos. */
    var departmentFilter by mutableStateOf<String?>(null)
        private set

    /** Dá para escolher o usuário: tem `iam.users.read` e a lista foi lida. */
    val canChooseUser: Boolean get() = usersRead

    /** Por que o vínculo não pode ser mudado aqui; `null` quando pode. */
    val linkNote: String?
        get() =
            when {
                usersRead -> null
                access == null || IAM_USERS_READ !in permissions -> StaffConfigText.LINK_WITHOUT_USERS_READ
                else -> StaffConfigText.LINK_USERS_UNAVAILABLE
            }

    override val visible: List<EmployeeResponse>
        get() = super.visible.filter { departmentFilter == null || it.departmentId.toString() == departmentFilter }

    override val createdText = StaffConfigText.EMPLOYEE_CREATED
    override val savedText = StaffConfigText.EMPLOYEE_SAVED
    override val deactivatedText = StaffConfigText.EMPLOYEE_DEACTIVATED
    override val reactivatedText = StaffConfigText.EMPLOYEE_REACTIVATED

    init {
        reload()
    }

    override fun refusalMessage(error: ApiError): String? = StaffConfigText.refusalOf(error)

    fun chooseDepartment(id: String) {
        departmentId = id
    }

    fun chooseFilter(id: String?) {
        departmentFilter = id
    }

    /** Escolhe o usuário do vínculo; sem a lista de usuários, o vínculo lido não muda. */
    fun chooseUser(id: String?) {
        if (usersRead) linkUserId = id
    }

    fun departmentNameOf(item: EmployeeResponse): String =
        departments.firstOrNull { it.id == item.departmentId }?.name ?: item.departmentId.toString().take(SHORT_ID)

    /** O nome do usuário vinculado: o da lista, ou "Vínculo atual (mantido)" quando não está nela. */
    fun linkLabel(userId: String?): String =
        when (userId) {
            null -> {
                StaffConfigText.NO_LINK
            }

            else -> {
                users.firstOrNull { it.id.toString() == userId }?.let { "${it.name} (${it.login})" }
                    ?: StaffConfigText.CURRENT_LINK
            }
        }

    override suspend fun loadChoices() {
        val read = readOr<List<DepartmentResponse>?>(null) { source.departments() }
        departmentsRead = read != null
        if (read != null) departments = read
        val people =
            if (access != null &&
                IAM_USERS_READ in permissions
            ) {
                readOr<List<UserResponse>?>(null) { access.users() }
            } else {
                null
            }
        usersRead = people != null
        users = people.orEmpty().filter { it.active }
    }

    override suspend fun fetchAll(): List<EmployeeResponse> =
        source.employees().sortedWith(compareBy(BY_NAME) { it.name })

    override suspend fun fetchOne(id: String): RegistryVersion<EmployeeResponse> = source.employee(id)

    override suspend fun create(input: EmployeeInput): RegistryVersion<EmployeeResponse> = source.createEmployee(input)

    override suspend fun update(
        id: String,
        input: EmployeeInput,
        etag: String,
    ): RegistryVersion<EmployeeResponse> = source.updateEmployee(id, etag, input)

    override suspend fun setActive(
        item: EmployeeResponse,
        active: Boolean,
    ): EmployeeResponse = if (active) source.reactivateEmployee(idOf(item)) else source.deactivateEmployee(idOf(item))

    override fun idOf(item: EmployeeResponse): String = item.id.toString()

    override fun isActive(item: EmployeeResponse): Boolean = item.active

    override fun nameOf(item: EmployeeResponse): String = item.name

    override fun fill(item: EmployeeResponse?) {
        name = item?.name.orEmpty()
        position = item?.position.orEmpty()
        email = optionalText(item?.email).orEmpty()
        phone = optionalText(item?.phone).orEmpty()
        departmentId = item?.departmentId?.toString()
        linkUserId = item?.let { (it.userId as? Option.Some)?.value?.toString() }
    }

    override fun checked(errors: MutableMap<String, String>): EmployeeInput? {
        val typedName = name.trim()
        val typedPosition = position.trim()
        val typedEmail = email.trim()
        val typedPhone = phone.trim()
        textError(EMPLOYEE_NAME, typedName, NAME_MAX, StaffConfigText.EMPLOYEE_NAME_TOO_LONG, errors)
        textError(EMPLOYEE_POSITION, typedPosition, POSITION_MAX, StaffConfigText.POSITION_TOO_LONG, errors)
        val chosen = departmentId
        if (chosen == null) errors[EMPLOYEE_DEPARTMENT] = StaffConfigText.EMPLOYEE_DEPARTMENT_REQUIRED
        if (typedEmail.isNotEmpty() && (typedEmail.length > EMAIL_MAX || !EMAIL_SHAPE.matches(typedEmail))) {
            errors[EMPLOYEE_EMAIL] = StaffConfigText.EMAIL_INVALID
        }
        if (typedPhone.length > PHONE_MAX || !PHONE_PATTERN.matches(typedPhone)) {
            errors[EMPLOYEE_PHONE] = StaffConfigText.PHONE_INVALID
        }
        if (errors.isNotEmpty() || chosen == null) return null
        return EmployeeInput(
            chosen,
            typedName,
            typedPosition,
            typedEmail.ifEmpty { null },
            typedPhone.ifEmpty { null },
            linkUserId,
        )
    }

    private fun textError(
        field: String,
        text: String,
        max: Int,
        tooLong: String,
        errors: MutableMap<String, String>,
    ) {
        if (text.isEmpty()) {
            errors[field] = RoomRegistryText.REQUIRED
        } else if (text.length > max) {
            errors[field] = tooLong
        }
    }
}

/** O texto de um campo opcional anulável do contrato; ausente ou `null`, `null`. */
internal fun optionalText(option: Option<String?>?): String? = (option as? Option.Some)?.value

private const val SHORT_ID = 8
