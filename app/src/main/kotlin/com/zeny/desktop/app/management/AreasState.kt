package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.AreaInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.AreaResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope

private const val AREA_NAME = "name"
private const val AREA_KIND = "kind"
private const val AREA_DESCRIPTION = "description"
private const val AREA_DESCRIPTION_MAX = 500

/**
 * A aba "Áreas" da seção "UHs": nome, tipo e descrição. O nome é único (`409 AREA_NAME_ALREADY_IN_USE` marca o campo
 * `name`). O tipo é o valor do contrato ([kind], mostrado por [areaKindLabel]) e o lido volta igual ao salvar; o
 * tipo é obrigatório na criação. Descrição vazia vai `null`, nunca `""`.
 */
class AreasState(
    private val source: RoomRegistrySource,
    scope: CoroutineScope,
    permissions: Set<String>,
) : RegistryListState<AreaResponse, AreaInput>(
        scope,
        permissions,
        ROOMS_REGISTRY_MANAGE,
        setOf(AREA_NAME, AREA_KIND, AREA_DESCRIPTION),
        mapOf("AREA_NAME_ALREADY_IN_USE" to AREA_NAME),
    ) {
    var name by mutableStateOf("")
    var kind by mutableStateOf<String?>(null)
    var description by mutableStateOf("")

    override val createdText = RoomRegistryText.AREA_CREATED
    override val savedText = RoomRegistryText.AREA_SAVED
    override val deactivatedText = RoomRegistryText.AREA_DEACTIVATED
    override val reactivatedText = RoomRegistryText.AREA_REACTIVATED

    init {
        reload()
    }

    override suspend fun fetchAll(): List<AreaResponse> = source.areas()

    override suspend fun fetchOne(id: String): RegistryVersion<AreaResponse> = source.area(id)

    override suspend fun create(input: AreaInput): RegistryVersion<AreaResponse> = source.createArea(input)

    override suspend fun update(
        id: String,
        input: AreaInput,
        etag: String,
    ): RegistryVersion<AreaResponse> = source.updateArea(id, input, etag)

    override suspend fun setActive(
        item: AreaResponse,
        active: Boolean,
    ): AreaResponse =
        if (active) source.reactivateArea(item.id.toString()) else source.deactivateArea(item.id.toString())

    override fun idOf(item: AreaResponse): String = item.id.toString()

    override fun isActive(item: AreaResponse): Boolean = item.active

    override fun nameOf(item: AreaResponse): String = item.name

    override fun fill(item: AreaResponse?) {
        name = item?.name.orEmpty()
        kind = item?.kind?.value
        description = item?.let { (it.description as? Option.Some)?.value }.orEmpty()
    }

    override fun checked(errors: MutableMap<String, String>): AreaInput? {
        val typedName = name.trim()
        val typedDescription = description.trim()
        val typedKind = kind
        if (typedName.isEmpty()) {
            errors[AREA_NAME] = RoomRegistryText.REQUIRED
        } else if (typedName.length > REGISTRY_NAME_MAX) {
            errors[AREA_NAME] = RoomRegistryText.NAME_TOO_LONG
        }
        if (typedKind == null) errors[AREA_KIND] = RoomRegistryText.PICK_AREA_KIND
        if (typedDescription.length > AREA_DESCRIPTION_MAX) {
            errors[AREA_DESCRIPTION] = RoomRegistryText.DESCRIPTION_TOO_LONG
        }
        if (errors.isNotEmpty() || typedKind == null) return null
        return AreaInput(typedName, typedKind, typedDescription.ifEmpty { null })
    }
}
