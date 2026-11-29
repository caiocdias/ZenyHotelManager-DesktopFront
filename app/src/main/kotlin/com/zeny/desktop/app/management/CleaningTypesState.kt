package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.CleaningCreditInput
import com.zeny.desktop.core.facade.CleaningTypeInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.ChecklistTemplateSummaryResponse
import com.zeny.desktop.sdk.model.CleaningTypeResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope

private const val CLEANING_CODE = "code"
private const val CLEANING_NAME = "name"
private const val CLEANING_PRIORITY = "defaultPriority"
private const val CLEANING_LINEN = "linenChangeEveryNights"
private const val CLEANING_TEMPLATE = "checklistTemplateId"
private const val CLEANING_CREDITS = "credits"
private const val DEFAULT_PRIORITY = "3"
private const val MAX_CREDIT_ROWS = 200
private val PRIORITY_RANGE = 1..5
private val LINEN_RANGE = 1..60
private val CREDIT_RANGE = 1..100
private val CLEANING_CODE_FORMAT = Regex("""^[A-Za-z0-9_-]{1,20}$""")

/** Uma linha de crédito do formulário: o tipo de UH (`null` enquanto não escolhido) e o valor digitado. */
data class CreditRow(
    val roomTypeId: String?,
    val credits: String,
)

/**
 * A aba "Tipos de limpeza" da seção "Governança": código, nome, prioridade padrão (1 a 5), inspeção, troca de enxoval
 * (1 a 60 noites, vazio é "só a pedido"), o modelo de checklist vinculado e os créditos por tipo de UH (1 a 100, até
 * 200 linhas, cada tipo de UH uma vez). Só inteiros: `1.5` ou `7,5` são recusados no campo, sem rede. A chave de
 * sistema só se lê e nunca vai no corpo. No `PUT` vai tudo o que a tela não edita com o valor lido: os créditos dos
 * tipos de UH que ela não lista (inativos) e o vínculo lido enquanto o usuário não o troca (sem
 * `checklists.templates.read`, nem se lê a lista, e o vínculo fica). O código é único (`409` marca `code`) e o `400` de
 * crédito repetido ou de tipo de UH desconhecido marca `credits`. Escreve com `housekeeping.config.manage`.
 */
@Suppress("TooManyFunctions") // a base pede uma função por papel; o resto é o formulário
class CleaningTypesState(
    private val source: HousekeepingConfigSource,
    scope: CoroutineScope,
    private val permissions: Set<String>,
) : RegistryListState<CleaningTypeResponse, CleaningTypeInput>(
        scope,
        permissions,
        HOUSEKEEPING_CONFIG_MANAGE,
        setOf(
            CLEANING_CODE,
            CLEANING_NAME,
            CLEANING_PRIORITY,
            CLEANING_LINEN,
            CLEANING_TEMPLATE,
            CLEANING_CREDITS,
            "requiresInspection",
        ),
        mapOf(
            "CLEANING_TYPE_CODE_ALREADY_IN_USE" to CLEANING_CODE,
            "CLEANING_TYPE_CREDIT_DUPLICATED" to CLEANING_CREDITS,
            "CLEANING_TYPE_UNKNOWN_ROOM_TYPE" to CLEANING_CREDITS,
        ),
    ) {
    var code by mutableStateOf("")
    var name by mutableStateOf("")
    var priority by mutableStateOf(DEFAULT_PRIORITY)
    var requiresInspection by mutableStateOf(false)
    var linenChange by mutableStateOf("")

    /** A chave de sistema do tipo aberto em pt-BR (só leitura); vazia na criação e em tipo sem chave. */
    var keyLabel by mutableStateOf("")
        private set

    /** O modelo vinculado (lido ou escolhido); `null` é sem vínculo. */
    var templateId by mutableStateOf<String?>(null)
        private set
    var creditRows by mutableStateOf<List<CreditRow>>(emptyList())
        private set

    /** Os tipos de UH ativos que as linhas de crédito oferecem. */
    var offeredRoomTypes by mutableStateOf<List<RoomTypeResponse>>(emptyList())
        private set

    /** Os modelos ativos de governança publicados que o vínculo oferece. */
    var templates by mutableStateOf<List<ChecklistTemplateSummaryResponse>>(emptyList())
        private set

    /** Pode trocar o vínculo: sem `checklists.templates.read` a lista nem é lida e o vínculo lido fica. */
    val canChooseTemplate = CHECKLIST_TEMPLATES_READ in permissions

    /** O aviso sobre os tipos de UH que não deu para ler (sem permissão ou falha); vazio quando foram lidos. */
    var creditsNote by mutableStateOf("")
        private set

    /** Os modelos foram lidos (lista vazia é "nenhum publicado"); `false` é falha de leitura. */
    var templatesRead by mutableStateOf(true)
        private set

    private var roomTypeNames = emptyMap<String, String>()
    private var hiddenCredits = emptyList<CleaningCreditInput>()

    override val createdText = HousekeepingConfigText.TYPE_CREATED
    override val savedText = HousekeepingConfigText.TYPE_SAVED
    override val deactivatedText = HousekeepingConfigText.TYPE_DEACTIVATED
    override val reactivatedText = HousekeepingConfigText.TYPE_REACTIVATED

    init {
        reload()
    }

    /** Os nomes dos tipos de UH que [item] ainda não tem crédito (o aviso do servidor), na ordem dele. */
    fun missingCreditNames(item: CleaningTypeResponse): List<String> =
        item.missingCreditRoomTypeIds.map {
            roomTypeNames[it.toString()]
                ?: HousekeepingConfigText.shortId(it.toString())
        }

    fun chooseTemplate(id: String?) {
        if (canChooseTemplate) templateId = id
    }

    fun addCreditRow() {
        creditRows = creditRows + CreditRow(null, "")
    }

    fun removeCreditRow(index: Int) {
        creditRows = creditRows.filterIndexed { at, _ -> at != index }
    }

    fun chooseCreditRoomType(
        index: Int,
        roomTypeId: String,
    ) = changeRow(index) { it.copy(roomTypeId = roomTypeId) }

    fun typeCredit(
        index: Int,
        credits: String,
    ) = changeRow(index) { it.copy(credits = credits) }

    override suspend fun loadChoices() {
        if (canChooseTemplate) {
            val read = readOr<List<ChecklistTemplateSummaryResponse>?>(null) { source.housekeepingTemplates() }
            templatesRead = read != null
            templates = read.orEmpty()
        }
        if (ROOMS_REGISTRY_READ !in permissions) {
            creditsNote = HousekeepingConfigText.CREDITS_NO_READ
            return
        }
        val all = readOr<List<RoomTypeResponse>?>(null) { source.roomTypes() }
        creditsNote = if (all == null) HousekeepingConfigText.CREDITS_UNAVAILABLE else ""
        roomTypeNames = all.orEmpty().associate { it.id.toString() to it.name }
        offeredRoomTypes = all.orEmpty().filter { it.active }
    }

    override suspend fun fetchAll(): List<CleaningTypeResponse> = source.cleaningTypes().sortedBy { it.code }

    override suspend fun fetchOne(id: String): RegistryVersion<CleaningTypeResponse> = source.cleaningType(id)

    override suspend fun create(input: CleaningTypeInput): RegistryVersion<CleaningTypeResponse> =
        source.createCleaningType(input)

    override suspend fun update(
        id: String,
        input: CleaningTypeInput,
        etag: String,
    ): RegistryVersion<CleaningTypeResponse> = source.updateCleaningType(id, etag, input)

    override suspend fun setActive(
        item: CleaningTypeResponse,
        active: Boolean,
    ): CleaningTypeResponse =
        if (active) {
            source.reactivateCleaningType(item.id.toString())
        } else {
            source.deactivateCleaningType(item.id.toString())
        }

    override fun idOf(item: CleaningTypeResponse): String = item.id.toString()

    override fun isActive(item: CleaningTypeResponse): Boolean = item.active

    override fun nameOf(item: CleaningTypeResponse): String = "${item.code} · ${item.name}"

    override fun fill(item: CleaningTypeResponse?) {
        code = item?.code.orEmpty()
        name = item?.name.orEmpty()
        priority = item?.defaultPriority?.toString() ?: DEFAULT_PRIORITY
        requiresInspection = item?.requiresInspection ?: false
        linenChange =
            item
                ?.linenChangeEveryNights
                ?.let { (it as? Option.Some)?.value }
                ?.toString()
                .orEmpty()
        templateId = item?.checklistTemplateId?.let { (it as? Option.Some)?.value }?.toString()
        keyLabel = HousekeepingConfigText.cleaningKey(item?.key?.let { (it as? Option.Some)?.value })
        val offered = offeredRoomTypes.mapTo(mutableSetOf()) { it.id.toString() }
        val read = item?.credits.orEmpty().map { CleaningCreditInput(it.roomTypeId.toString(), it.credits) }
        creditRows = read.filter { it.roomTypeId in offered }.map { CreditRow(it.roomTypeId, it.credits.toString()) }
        hiddenCredits = read.filter { it.roomTypeId !in offered }
    }

    override fun checked(errors: MutableMap<String, String>): CleaningTypeInput? {
        val typedCode = code.trim().takeIf { CLEANING_CODE_FORMAT.matches(it) }?.uppercase()
        if (typedCode == null) errors[CLEANING_CODE] = HousekeepingConfigText.CODE_INVALID
        val typedName = name.trim()
        if (typedName.isEmpty()) {
            errors[CLEANING_NAME] = RoomRegistryText.REQUIRED
        } else if (typedName.length > REGISTRY_NAME_MAX) {
            errors[CLEANING_NAME] = RoomRegistryText.NAME_TOO_LONG
        }
        val typedPriority = strictInt(priority, PRIORITY_RANGE)
        if (typedPriority == null) errors[CLEANING_PRIORITY] = HousekeepingConfigText.PRIORITY_INVALID
        val typedLinen = strictInt(linenChange, LINEN_RANGE)
        if (linenChange.isNotBlank() &&
            typedLinen == null
        ) {
            errors[CLEANING_LINEN] = HousekeepingConfigText.LINEN_INVALID
        }
        val credits = checkedCredits(errors)
        if (errors.isNotEmpty()) return null
        return CleaningTypeInput(
            checkNotNull(typedCode),
            typedName,
            checkNotNull(typedPriority),
            requiresInspection,
            typedLinen,
            templateId,
            checkNotNull(credits),
        )
    }

    /** As linhas digitadas mais os créditos lidos que a tela não lista; a recusa vai ao campo `credits`. */
    private fun checkedCredits(errors: MutableMap<String, String>): List<CleaningCreditInput>? {
        val refusal = creditRefusal()
        if (refusal != null) {
            errors[CLEANING_CREDITS] = refusal
            return null
        }
        return creditRows.map {
            CleaningCreditInput(checkNotNull(it.roomTypeId), checkNotNull(strictInt(it.credits, CREDIT_RANGE)))
        } +
            hiddenCredits
    }

    private fun creditRefusal(): String? =
        when {
            creditRows.size + hiddenCredits.size > MAX_CREDIT_ROWS -> {
                HousekeepingConfigText.CREDITS_TOO_MANY
            }

            creditRows.any { it.roomTypeId == null } -> {
                HousekeepingConfigText.CREDIT_ROOM_TYPE_REQUIRED
            }

            creditRows.any { strictInt(it.credits, CREDIT_RANGE) == null } -> {
                HousekeepingConfigText.CREDIT_INVALID
            }

            creditRows.map { it.roomTypeId }.distinct().size != creditRows.size ||
                creditRows.any { row -> hiddenCredits.any { it.roomTypeId == row.roomTypeId } } -> {
                HousekeepingConfigText.CREDIT_ROOM_TYPE_REPEATED
            }

            else -> {
                null
            }
        }

    private fun changeRow(
        index: Int,
        change: (CreditRow) -> CreditRow,
    ) {
        creditRows = creditRows.mapIndexed { at, row -> if (at == index) change(row) else row }
    }
}
