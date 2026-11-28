package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RoomInput
import com.zeny.desktop.sdk.model.RoomFeatureResponse
import com.zeny.desktop.sdk.model.RoomResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope

private const val ROOM_NUMBER = "number"
private const val ROOM_TYPE = "roomTypeId"
private const val ROOM_FLOOR = "floor"
private const val ROOM_NOTES = "notes"
private const val ROOM_FLOOR_MAX = 40
private const val ROOM_NOTES_MAX = 1000
private const val NUMBER_PAD = 10
private val ROOM_NUMBER_PATTERN = Regex("""^[0-9A-Za-z][0-9A-Za-z-]{0,9}$""")
private val DIGIT_RUN = Regex("""\d+""")

/**
 * A aba "UHs" da seção "UHs": número, tipo, características, andar ou ala e observações. A lista vem por número
 * (101 antes de 1000) e pode ser filtrada por tipo. O tipo e as características para escolha nova são os ativos; os já
 * atribuídos à UH aparecem (marcados como inativos, se for o caso) e voltam no `PUT`, que sempre manda `featureIds`.
 * Número fora do padrão não vai à rede; `409 ROOM_NUMBER_ALREADY_IN_USE` (também contra UH desativada e com caixa
 * diferente) marca o campo `number`.
 */
@Suppress("TooManyFunctions") // a base pede o contrato inteiro; o resto é o formulário
class RoomRegistryRoomsState(
    private val source: RoomRegistrySource,
    scope: CoroutineScope,
    permissions: Set<String>,
) : RegistryListState<RoomResponse, RoomInput>(
        scope,
        permissions,
        ROOMS_REGISTRY_MANAGE,
        setOf(ROOM_NUMBER, ROOM_TYPE, ROOM_FLOOR, ROOM_NOTES),
        mapOf("ROOM_NUMBER_ALREADY_IN_USE" to ROOM_NUMBER),
    ) {
    var number by mutableStateOf("")
    var roomTypeId by mutableStateOf("")
    var floor by mutableStateOf("")
    var notes by mutableStateOf("")

    /** O id do tipo que filtra a lista; `null` mostra todos. */
    var typeFilter by mutableStateOf<String?>(null)

    /** Os ids das características da UH (as lidas, mesmo inativas, e as escolhidas). */
    var selectedFeatures by mutableStateOf<List<String>>(emptyList())
        private set
    private var allTypes by mutableStateOf<List<RoomTypeResponse>>(emptyList())
    private var allFeatures by mutableStateOf<List<RoomFeatureResponse>>(emptyList())

    /** Os tipos que o formulário oferece: os ativos e o já escolhido. */
    val typeChoices: List<RoomTypeResponse>
        get() = allTypes.filter { it.active || it.id.toString() == roomTypeId }

    /** Os tipos do filtro da lista: todos, ativos e inativos. */
    val filterTypes: List<RoomTypeResponse>
        get() = allTypes

    /** As características que o formulário mostra: as ativas e as já atribuídas à UH. */
    val featureChoices: List<RoomFeatureResponse>
        get() = allFeatures.filter { it.active || it.id.toString() in selectedFeatures }

    override val visible: List<RoomResponse>
        get() = super.visible.filter { room -> typeFilter?.let { room.roomTypeId.toString() == it } ?: true }

    override val createdText = RoomRegistryText.ROOM_CREATED
    override val savedText = RoomRegistryText.ROOM_SAVED
    override val deactivatedText = RoomRegistryText.ROOM_DEACTIVATED
    override val reactivatedText = RoomRegistryText.ROOM_REACTIVATED

    init {
        reload()
    }

    /** O nome do tipo da [room]; sem o tipo na leitura, vazio. */
    fun typeName(room: RoomResponse): String = allTypes.firstOrNull { it.id == room.roomTypeId }?.name.orEmpty()

    /** Marca ou desmarca a característica [id]; as demais ficam como estão. */
    fun toggleFeature(id: String) {
        selectedFeatures = if (id in selectedFeatures) selectedFeatures - id else selectedFeatures + id
    }

    override suspend fun loadChoices() {
        allTypes = source.roomTypes().sortedWith(compareBy({ it.displayOrder }, { it.name }))
        allFeatures = source.features()
    }

    override suspend fun fetchAll(): List<RoomResponse> = source.rooms().sortedBy { naturalKey(it.number) }

    override suspend fun fetchOne(id: String): RegistryVersion<RoomResponse> = source.room(id)

    override suspend fun create(input: RoomInput): RegistryVersion<RoomResponse> = source.createRoom(input)

    override suspend fun update(
        id: String,
        input: RoomInput,
        etag: String,
    ): RegistryVersion<RoomResponse> = source.updateRoom(id, input, etag)

    override suspend fun setActive(
        item: RoomResponse,
        active: Boolean,
    ): RoomResponse =
        if (active) source.reactivateRoom(item.id.toString()) else source.deactivateRoom(item.id.toString())

    override fun idOf(item: RoomResponse): String = item.id.toString()

    override fun isActive(item: RoomResponse): Boolean = item.active

    override fun nameOf(item: RoomResponse): String = item.number

    override fun fill(item: RoomResponse?) {
        number = item?.number.orEmpty()
        roomTypeId = item?.roomTypeId?.toString().orEmpty()
        floor = item?.let { (it.floor as? Option.Some)?.value }.orEmpty()
        notes = item?.let { (it.notes as? Option.Some)?.value }.orEmpty()
        selectedFeatures = item?.featureIds?.map { it.toString() }.orEmpty()
    }

    override fun checked(errors: MutableMap<String, String>): RoomInput? {
        val typedNumber = number.trim()
        val typedFloor = floor.trim()
        val typedNotes = notes.trim()
        if (!ROOM_NUMBER_PATTERN.matches(typedNumber)) errors[ROOM_NUMBER] = RoomRegistryText.INVALID_NUMBER
        if (roomTypeId.isEmpty()) errors[ROOM_TYPE] = RoomRegistryText.PICK_TYPE
        if (typedFloor.length > ROOM_FLOOR_MAX) errors[ROOM_FLOOR] = RoomRegistryText.FLOOR_TOO_LONG
        if (typedNotes.length > ROOM_NOTES_MAX) errors[ROOM_NOTES] = RoomRegistryText.NOTES_TOO_LONG
        if (errors.isNotEmpty()) return null
        return RoomInput(
            number = typedNumber,
            roomTypeId = roomTypeId,
            featureIds = selectedFeatures,
            floor = typedFloor.ifEmpty { null },
            notes = typedNotes.ifEmpty { null },
        )
    }

    /** A chave de ordenação: os números por valor (9 antes de 100) e as letras sem distinguir a caixa. */
    private fun naturalKey(number: String): String =
        DIGIT_RUN.replace(number.lowercase()) { it.value.padStart(NUMBER_PAD, '0') }
}
