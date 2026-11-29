package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.DepartmentResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope

private const val DEPARTMENT_NAME = "name"

/**
 * A aba "Setores" da seção "Pessoal": a lista na ordem de criação do servidor, com a chave dos seis setores
 * pré-carregados em pt-BR (só leitura, nunca vai no corpo), criar e renomear. Setor não tem desativar. O nome é único
 * (`409` marca `name`). Escreve com `staff.employees.manage`.
 */
class DepartmentsState(
    private val source: StaffConfigSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) : RegistryListState<DepartmentResponse, String>(
        scope,
        permissions,
        STAFF_EMPLOYEES_MANAGE,
        setOf(DEPARTMENT_NAME),
        mapOf("DEPARTMENT_NAME_ALREADY_IN_USE" to DEPARTMENT_NAME),
    ) {
    var name by mutableStateOf("")

    /** A chave do setor aberto em pt-BR (só leitura); vazia na criação e em setor criado depois. */
    var keyLabel by mutableStateOf("")
        private set

    override val supportsDeactivation: Boolean get() = false

    override val createdText = StaffConfigText.DEPARTMENT_CREATED
    override val savedText = StaffConfigText.DEPARTMENT_SAVED

    // setor não tem desativar nem reativar
    override val deactivatedText = ""
    override val reactivatedText = ""

    init {
        reload()
    }

    override fun refusalMessage(error: ApiError): String? = StaffConfigText.refusalOf(error)

    override suspend fun fetchAll(): List<DepartmentResponse> = source.departments()

    override suspend fun fetchOne(id: String): RegistryVersion<DepartmentResponse> = source.department(id)

    override suspend fun create(input: String): RegistryVersion<DepartmentResponse> = source.createDepartment(input)

    override suspend fun update(
        id: String,
        input: String,
        etag: String,
    ): RegistryVersion<DepartmentResponse> = source.updateDepartment(id, etag, input)

    override suspend fun setActive(
        item: DepartmentResponse,
        active: Boolean,
    ): DepartmentResponse = throw UnsupportedOperationException("setor não tem desativar")

    override fun idOf(item: DepartmentResponse): String = item.id.toString()

    override fun isActive(item: DepartmentResponse): Boolean = true

    override fun nameOf(item: DepartmentResponse): String = item.name

    override fun fill(item: DepartmentResponse?) {
        name = item?.name.orEmpty()
        keyLabel = keyLabelOf(item?.key?.let { (it as? Option.Some)?.value }?.value)
    }

    override fun checked(errors: MutableMap<String, String>): String? {
        val typedName = name.trim()
        if (typedName.isEmpty()) {
            errors[DEPARTMENT_NAME] = RoomRegistryText.REQUIRED
        } else if (typedName.length > REGISTRY_NAME_MAX) {
            errors[DEPARTMENT_NAME] = RoomRegistryText.NAME_TOO_LONG
        }
        return typedName.takeIf { errors.isEmpty() }
    }

    companion object {
        /** A chave do setor em pt-BR; desconhecida: "Outro (VALOR)"; sem chave: vazio. */
        fun keyLabelOf(key: String?): String = StaffConfigText.departmentKey(key)
    }
}
