package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RoomTypeInput
import com.zeny.desktop.sdk.model.RoomFeatureResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope

internal const val TYPE_CODE = "code"
internal const val TYPE_NAME = "name"
private const val TYPE_DESCRIPTION = "description"
private const val TYPE_BED_SETUP = "bedSetup"
private const val TYPE_ORDER = "displayOrder"
private const val TYPE_STANDARD_ADULTS = "standardAdults"
private const val TYPE_STANDARD_CHILDREN = "standardChildren"
private const val TYPE_MAX_ADULTS = "maxAdults"
private const val TYPE_MAX_CHILDREN = "maxChildren"
private const val TYPE_DESCRIPTION_MAX = 1000
private const val TYPE_BED_SETUP_MAX = 200
private const val ADULTS_MIN = 1
private const val OCCUPANCY_MAX = 20
private const val ORDER_MAX = 9999

/**
 * A aba "Tipos" da seção "UHs": código, nome, descrição, camas, ordem de exibição, ocupação padrão e máxima e as
 * características do tipo. A lista vem na ordem de exibição. As características para escolha nova são as ativas; as já
 * atribuídas aparecem (marcadas como inativas, se for o caso) e voltam no `PUT`, que sempre manda `featureIds` e
 * `displayOrder`. Ocupação fora da faixa e número não numérico não vão à rede; "máxima menor que a padrão" é do
 * servidor (`400 ROOM_TYPE_OCCUPANCY_INVALID`). `409 ROOM_TYPE_CODE_ALREADY_IN_USE` marca o campo `code`.
 */
@Suppress("TooManyFunctions") // a base pede o contrato inteiro; o resto é o formulário
class RoomTypesState(
    private val source: RoomRegistrySource,
    scope: CoroutineScope,
    permissions: Set<String>,
) : RegistryListState<RoomTypeResponse, RoomTypeInput>(
        scope,
        permissions,
        ROOMS_REGISTRY_MANAGE,
        setOf(
            TYPE_CODE,
            TYPE_NAME,
            TYPE_DESCRIPTION,
            TYPE_BED_SETUP,
            TYPE_ORDER,
            TYPE_STANDARD_ADULTS,
            TYPE_STANDARD_CHILDREN,
            TYPE_MAX_ADULTS,
            TYPE_MAX_CHILDREN,
        ),
        mapOf("ROOM_TYPE_CODE_ALREADY_IN_USE" to TYPE_CODE),
    ) {
    var code by mutableStateOf("")
    var name by mutableStateOf("")
    var description by mutableStateOf("")
    var bedSetup by mutableStateOf("")
    var displayOrder by mutableStateOf("0")
    var standardAdults by mutableStateOf("2")
    var standardChildren by mutableStateOf("0")
    var maxAdults by mutableStateOf("2")
    var maxChildren by mutableStateOf("0")

    /** Os ids das características do tipo (as lidas, mesmo inativas, e as escolhidas). */
    var selectedFeatures by mutableStateOf<List<String>>(emptyList())
        private set
    private var allFeatures by mutableStateOf<List<RoomFeatureResponse>>(emptyList())

    /** As características que o formulário mostra: as ativas e as já atribuídas ao tipo. */
    val featureChoices: List<RoomFeatureResponse>
        get() = allFeatures.filter { it.active || it.id.toString() in selectedFeatures }

    override val createdText = RoomRegistryText.TYPE_CREATED
    override val savedText = RoomRegistryText.TYPE_SAVED
    override val deactivatedText = RoomRegistryText.TYPE_DEACTIVATED
    override val reactivatedText = RoomRegistryText.TYPE_REACTIVATED

    init {
        reload()
    }

    /** Marca ou desmarca a característica [id]; as demais ficam como estão. */
    fun toggleFeature(id: String) {
        selectedFeatures = if (id in selectedFeatures) selectedFeatures - id else selectedFeatures + id
    }

    override suspend fun loadChoices() {
        allFeatures = source.features()
    }

    override suspend fun fetchAll(): List<RoomTypeResponse> =
        source.roomTypes().sortedWith(
            compareBy({
                it.displayOrder
            }, { it.name }),
        )

    override suspend fun fetchOne(id: String): RegistryVersion<RoomTypeResponse> = source.roomType(id)

    override suspend fun create(input: RoomTypeInput): RegistryVersion<RoomTypeResponse> = source.createRoomType(input)

    override suspend fun update(
        id: String,
        input: RoomTypeInput,
        etag: String,
    ): RegistryVersion<RoomTypeResponse> = source.updateRoomType(id, input, etag)

    override suspend fun setActive(
        item: RoomTypeResponse,
        active: Boolean,
    ): RoomTypeResponse =
        if (active) source.reactivateRoomType(item.id.toString()) else source.deactivateRoomType(item.id.toString())

    override fun idOf(item: RoomTypeResponse): String = item.id.toString()

    override fun isActive(item: RoomTypeResponse): Boolean = item.active

    override fun nameOf(item: RoomTypeResponse): String = item.name

    override fun fill(item: RoomTypeResponse?) {
        code = item?.code.orEmpty()
        name = item?.name.orEmpty()
        description = item?.let { (it.description as? Option.Some)?.value }.orEmpty()
        bedSetup = item?.let { (it.bedSetup as? Option.Some)?.value }.orEmpty()
        displayOrder = (item?.displayOrder ?: 0).toString()
        standardAdults = (item?.standardAdults ?: 2).toString()
        standardChildren = (item?.standardChildren ?: 0).toString()
        maxAdults = (item?.maxAdults ?: 2).toString()
        maxChildren = (item?.maxChildren ?: 0).toString()
        selectedFeatures = item?.featureIds?.map { it.toString() }.orEmpty()
    }

    override fun checked(errors: MutableMap<String, String>): RoomTypeInput? {
        val typedCode = code.trim()
        val typedName = name.trim()
        val typedDescription = description.trim()
        val typedBeds = bedSetup.trim()
        if (!REGISTRY_CODE.matches(typedCode)) errors[TYPE_CODE] = RoomRegistryText.INVALID_CODE
        if (typedName.isEmpty()) {
            errors[TYPE_NAME] = RoomRegistryText.REQUIRED
        } else if (typedName.length > REGISTRY_NAME_MAX) {
            errors[TYPE_NAME] = RoomRegistryText.NAME_TOO_LONG
        }
        if (typedDescription.length > TYPE_DESCRIPTION_MAX) {
            errors[TYPE_DESCRIPTION] = RoomRegistryText.TYPE_DESCRIPTION_TOO_LONG
        }
        if (typedBeds.length > TYPE_BED_SETUP_MAX) errors[TYPE_BED_SETUP] = RoomRegistryText.BED_SETUP_TOO_LONG
        val order = ranged(TYPE_ORDER, displayOrder, 0, ORDER_MAX, RoomRegistryText.ORDER_RANGE, errors)
        val standardA = ranged(TYPE_STANDARD_ADULTS, standardAdults, ADULTS_MIN, OCCUPANCY_MAX, ADULTS_RANGE, errors)
        val standardC = ranged(TYPE_STANDARD_CHILDREN, standardChildren, 0, OCCUPANCY_MAX, CHILDREN_RANGE, errors)
        val maxA = ranged(TYPE_MAX_ADULTS, maxAdults, ADULTS_MIN, OCCUPANCY_MAX, ADULTS_RANGE, errors)
        val maxC = ranged(TYPE_MAX_CHILDREN, maxChildren, 0, OCCUPANCY_MAX, CHILDREN_RANGE, errors)
        if (errors.isNotEmpty()) return null
        return RoomTypeInput(
            code = typedCode,
            name = typedName,
            description = typedDescription.ifEmpty { null },
            bedSetup = typedBeds.ifEmpty { null },
            displayOrder = checkNotNull(order),
            featureIds = selectedFeatures,
            standardAdults = checkNotNull(standardA),
            standardChildren = checkNotNull(standardC),
            maxAdults = checkNotNull(maxA),
            maxChildren = checkNotNull(maxC),
        )
    }

    @Suppress("LongParameterList") // o campo, o texto, a faixa, a recusa e onde anotá-la
    private fun ranged(
        field: String,
        text: String,
        min: Int,
        max: Int,
        refusal: String,
        errors: MutableMap<String, String>,
    ): Int? {
        val value = wholeOrNull(text)?.takeIf { it in min..max }
        if (value == null) errors[field] = refusal
        return value
    }

    private companion object {
        const val ADULTS_RANGE = RoomRegistryText.ADULTS_RANGE
        const val CHILDREN_RANGE = RoomRegistryText.CHILDREN_RANGE
    }
}
