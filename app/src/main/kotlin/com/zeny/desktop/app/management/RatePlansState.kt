package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.RatePlanInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.CancellationPolicyResponse
import com.zeny.desktop.sdk.model.GuaranteePolicyResponse
import com.zeny.desktop.sdk.model.PackageResponse
import com.zeny.desktop.sdk.model.RatePlanResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Como a derivação passa pela aprovação de superior: `null` é aprovação cancelada. */
typealias RatePlanApprove = suspend (ApprovableAction<RatePlanResponse>) -> ApiResponse<RatePlanResponse>?

private const val PLAN_CODE = "code"
private const val PLAN_NAME = "name"
private const val PLAN_DESCRIPTION = "description"
private const val PLAN_CATEGORY = "category"
private const val PLAN_CHANNELS = "channels"
private const val PLAN_MEAL_PLAN = "mealPlan"
private const val PLAN_ROOM_TYPES = "roomTypeIds"
private const val PLAN_CANCELLATION = "cancellationPolicyId"
private const val PLAN_GUARANTEE = "guaranteePolicyId"
private const val PLAN_PACKAGES = "packageIds"
private const val PLAN_DESCRIPTION_MAX = 1000
private val PLAN_CODE_FORMAT = Regex("""^[A-Za-z0-9_-]{1,20}$""")

/** As categorias do contrato, na ordem do formulário (só na criação). */
internal val PLAN_CATEGORIES = listOf("NORMAL", "COURTESY", "HOUSE_USE")

/** Os canais que o contrato aceita no request. */
internal val PLAN_CHANNEL_VALUES = listOf("DIRECT", "WEBSITE", "OTA")

/** Os regimes que o contrato aceita no request. */
internal val PLAN_MEAL_PLAN_VALUES = listOf("ROOM_ONLY", "BREAKFAST", "HALF_BOARD")

/**
 * A aba "Planos" da seção "Tarifas": código, nome, descrição, categoria (só na criação), canais, regime, tipos de UH
 * e as políticas de cancelamento e de garantia, e os pacotes. Tipo, política e pacote inativos já atribuídos aparecem
 * (marcados) e voltam no envio; para escolha nova só os ativos. O pacote lido que a lista não traz (falha na leitura)
 * volta no envio como veio.
 * Canal ou regime lido fora do contrato não é regravado: o formulário o mostra como "Outro (valor)" e recusa salvar,
 * sem ir à rede. Sem política de cancelamento ou de garantia ativa, o formulário diz qual falta e não envia.
 * `409 RATE_PLAN_CODE_ALREADY_IN_USE` marca `code`. Escreve com `rates.plans.manage`.
 */
@Suppress("TooManyFunctions") // a base pede o contrato inteiro; o resto é o formulário
class RatePlansState(
    private val source: RateRegistrySource,
    private val scope: CoroutineScope,
    private val permissions: Set<String>,
    private val approve: RatePlanApprove = { it.run(null) },
) : RegistryListState<RatePlanResponse, RatePlanInput>(
        scope,
        permissions,
        RATES_PLANS_MANAGE,
        setOf(
            PLAN_CODE,
            PLAN_NAME,
            PLAN_DESCRIPTION,
            PLAN_CATEGORY,
            PLAN_CHANNELS,
            PLAN_MEAL_PLAN,
            PLAN_ROOM_TYPES,
            PLAN_CANCELLATION,
            PLAN_GUARANTEE,
            PLAN_PACKAGES,
        ),
        mapOf("RATE_PLAN_CODE_ALREADY_IN_USE" to PLAN_CODE),
    ) {
    var code by mutableStateOf("")
    var name by mutableStateOf("")
    var description by mutableStateOf("")

    /** O valor do contrato da categoria; na edição é só leitura. */
    var category by mutableStateOf(PLAN_CATEGORIES.first())

    /** O valor do contrato do regime; um valor lido fora do contrato fica aqui, sem ser descartado. */
    var mealPlan by mutableStateOf(PLAN_MEAL_PLAN_VALUES.first())

    var channels by mutableStateOf<List<String>>(emptyList())
        private set
    var selectedRoomTypes by mutableStateOf<List<String>>(emptyList())
        private set
    var cancellationPolicyId by mutableStateOf("")
        private set
    var guaranteePolicyId by mutableStateOf("")
        private set

    /** Pode definir e retirar a derivação (`rates.prices.manage`). */
    val canDerive = RATES_PRICES_MANAGE in permissions

    /** A derivação em edição (o diálogo aberto), ou `null`. */
    var derivation by mutableStateOf<RatePlanDerivationState?>(null)
        private set

    /** O plano que a edição aberta leu, com o `ETag` (a derivação o usa); `null` fora da edição. */
    var selected by mutableStateOf<RegistryVersion<RatePlanResponse>?>(null)
        private set

    /** Os pacotes marcados (os do plano lido, mais ou menos o que se mexeu); vão em `packageIds`. */
    var selectedPackages by mutableStateOf<List<String>>(emptyList())
        private set
    private var allRoomTypes by mutableStateOf<List<RoomTypeResponse>>(emptyList())
    private var allCancellation by mutableStateOf<List<CancellationPolicyResponse>>(emptyList())
    private var allGuarantee by mutableStateOf<List<GuaranteePolicyResponse>>(emptyList())
    private var allPackages by mutableStateOf<List<PackageResponse>>(emptyList())
    private var choicesReady by mutableStateOf(false)

    /** Os avisos das listas que não puderam ser lidas (`roomTypes`, `cancellation`, `guarantee`, `packages`). */
    var choiceWarnings by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** Os planos ativos, para a escolha do plano base da derivação. */
    val activePlans: List<RatePlanResponse>
        get() = items.filter { it.active }

    val roomTypeChoices: List<RoomTypeResponse>
        get() = allRoomTypes.filter { it.active || it.id.toString() in selectedRoomTypes }

    val cancellationChoices: List<CancellationPolicyResponse>
        get() = allCancellation.filter { it.active || it.id.toString() == cancellationPolicyId }

    val guaranteeChoices: List<GuaranteePolicyResponse>
        get() = allGuarantee.filter { it.active || it.id.toString() == guaranteePolicyId }

    /** Não há política de cancelamento para escolher (nenhuma ativa e nenhuma atribuída). */
    val cancellationMissing: Boolean
        get() = choicesReady && "cancellation" !in choiceWarnings && cancellationChoices.isEmpty()

    /** Não há política de garantia para escolher (nenhuma ativa e nenhuma atribuída). */
    val guaranteeMissing: Boolean
        get() = choicesReady && "guarantee" !in choiceWarnings && guaranteeChoices.isEmpty()

    /** Os canais lidos fora do contrato, como "Outro (valor)". */
    val unknownChannelLabels: List<String>
        get() = channels.filter { it !in PLAN_CHANNEL_VALUES }.map(RateRegistryText::other)

    /** O regime lido fora do contrato, como "Outro (valor)", ou `null`. */
    val unknownMealPlanLabel: String?
        get() = mealPlan.takeIf { it !in PLAN_MEAL_PLAN_VALUES }?.let(RateRegistryText::other)

    /** Os pacotes ativos e os inativos que o plano ainda tem marcados. */
    val packageChoices: List<PackageResponse>
        get() = allPackages.filter { it.active || it.id.toString() in selectedPackages }

    override val createdText = RateRegistryText.PLAN_CREATED
    override val savedText = RateRegistryText.PLAN_SAVED
    override val deactivatedText = RateRegistryText.PLAN_DEACTIVATED
    override val reactivatedText = RateRegistryText.PLAN_REACTIVATED

    init {
        reload()
    }

    /** O canal ou o regime lido fora do contrato trava esses campos: o valor não se troca nem se descarta. */
    val fieldsLocked: Boolean
        get() = unknownChannelLabels.isNotEmpty() || unknownMealPlanLabel != null

    fun chooseMealPlan(value: String) {
        if (!fieldsLocked) mealPlan = value
    }

    fun toggleChannel(value: String) {
        if (fieldsLocked) return
        channels = if (value in channels) channels - value else channels + value
    }

    fun toggleRoomType(id: String) {
        selectedRoomTypes = if (id in selectedRoomTypes) selectedRoomTypes - id else selectedRoomTypes + id
    }

    fun togglePackage(id: String) {
        selectedPackages = if (id in selectedPackages) selectedPackages - id else selectedPackages + id
    }

    fun chooseCancellationPolicy(id: String) {
        cancellationPolicyId = id
    }

    fun chooseGuaranteePolicy(id: String) {
        guaranteePolicyId = id
    }

    override suspend fun loadChoices() {
        val warnings = mutableMapOf<String, String>()
        allRoomTypes =
            if (ROOMS_REGISTRY_READ in permissions) {
                readChoice(warnings, "roomTypes", RateRegistryText.ROOM_TYPES_FAILED, allRoomTypes) {
                    source.roomTypes()
                }
            } else {
                warnings["roomTypes"] = RateRegistryText.NO_ROOM_TYPES_PERMISSION
                emptyList()
            }
        allCancellation =
            readChoice(warnings, "cancellation", RateRegistryText.CANCELLATION_FAILED, allCancellation) {
                source.cancellationPolicies()
            }
        allGuarantee =
            readChoice(warnings, "guarantee", RateRegistryText.GUARANTEE_FAILED, allGuarantee) {
                source.guaranteePolicies()
            }
        allPackages =
            readChoice(warnings, "packages", RateRegistryText.PACKAGES_FAILED, allPackages) { source.packages() }
        choiceWarnings = warnings
        choicesReady = true
    }

    /** Lê uma lista sem que a falha dela esconda as outras: a falha vira aviso e mantém o que já se sabia. */
    private suspend fun <T> readChoice(
        warnings: MutableMap<String, String>,
        key: String,
        failure: String,
        previous: List<T>,
        read: suspend () -> List<T>,
    ): List<T> =
        try {
            read()
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            warnings[key] = failure
            previous
        }

    override suspend fun fetchAll(): List<RatePlanResponse> = source.ratePlans().sortedBy { it.name.lowercase() }

    override suspend fun fetchOne(id: String): RegistryVersion<RatePlanResponse> = source.ratePlan(id)

    override suspend fun create(input: RatePlanInput): RegistryVersion<RatePlanResponse> = source.createRatePlan(input)

    override suspend fun update(
        id: String,
        input: RatePlanInput,
        etag: String,
    ): RegistryVersion<RatePlanResponse> = source.updateRatePlan(id, etag, input)

    override suspend fun setActive(
        item: RatePlanResponse,
        active: Boolean,
    ): RatePlanResponse =
        if (active) source.reactivateRatePlan(item.id.toString()) else source.deactivateRatePlan(item.id.toString())

    /** Abre o formulário vazio e relê as escolhas: uma política criada nas outras abas já aparece. */
    override fun startCreate() {
        super.startCreate()
        refreshChoices()
    }

    /** Abre a edição e relê as escolhas, pelo mesmo motivo de [startCreate]. */
    override fun edit(item: RatePlanResponse) {
        super.edit(item)
        refreshChoices()
    }

    /** Abre a derivação do plano em edição; só com `rates.prices.manage` e a versão lida. */
    fun openDerivation() {
        val read = selected ?: return
        if (!canDerive || derivation != null || staleOffered) return
        derivation =
            RatePlanDerivationState(source, scope, permissions, read, { items }, approve) { adoptExternal(it) }
                .also { it.onReread = ::offerReloadFor }
    }

    /** Quem só deriva (sem `rates.plans.manage`) também abre o plano, para ver a versão e derivar. */
    override val canOpen: Boolean
        get() = canManage || canDerive

    override fun close() {
        closeDerivation()
        super.close()
    }

    fun closeDerivation() {
        derivation?.close()
        derivation = null
    }

    /** A regra de derivação do [plan] para a lista, ou `null`. */
    fun ruleOf(plan: RatePlanResponse): String? = RateRegistryText.derivationRule(plan, items)

    override fun onAdopted(read: RegistryVersion<RatePlanResponse>) {
        selected = read
    }

    override fun onFormClosed() {
        closeDerivation()
        selected = null
    }

    override fun idOf(item: RatePlanResponse): String = item.id.toString()

    override fun isActive(item: RatePlanResponse): Boolean = item.active

    override fun nameOf(item: RatePlanResponse): String = item.name

    override fun fill(item: RatePlanResponse?) {
        code = item?.code.orEmpty()
        name = item?.name.orEmpty()
        description = item?.let { (it.description as? Option.Some)?.value }.orEmpty()
        category = item?.category?.value ?: PLAN_CATEGORIES.first()
        channels = item?.channels.orEmpty()
        mealPlan = item?.mealPlan ?: PLAN_MEAL_PLAN_VALUES.first()
        selectedRoomTypes = item?.roomTypeIds?.map { it.toString() }.orEmpty()
        cancellationPolicyId = item?.cancellationPolicyId?.toString().orEmpty()
        guaranteePolicyId = item?.guaranteePolicyId?.toString().orEmpty()
        selectedPackages = item?.packageIds?.map { it.toString() }.orEmpty()
    }

    override fun checked(errors: MutableMap<String, String>): RatePlanInput? {
        val typedCode = code.trim()
        val typedName = name.trim()
        val typedDescription = description.trim()
        if (!PLAN_CODE_FORMAT.matches(typedCode)) errors[PLAN_CODE] = RoomRegistryText.INVALID_CODE
        if (typedName.isEmpty()) {
            errors[PLAN_NAME] = RoomRegistryText.REQUIRED
        } else if (typedName.length > REGISTRY_NAME_MAX) {
            errors[PLAN_NAME] = RoomRegistryText.NAME_TOO_LONG
        }
        if (typedDescription.length > PLAN_DESCRIPTION_MAX) {
            errors[PLAN_DESCRIPTION] = RateRegistryText.PLAN_DESCRIPTION_TOO_LONG
        }
        checkChannelsAndMealPlan(errors)
        if (selectedRoomTypes.isEmpty()) errors[PLAN_ROOM_TYPES] = RateRegistryText.ROOM_TYPE_REQUIRED
        if (cancellationPolicyId.isEmpty()) {
            errors[PLAN_CANCELLATION] =
                if (cancellationMissing) RateRegistryText.NO_CANCELLATION_POLICY else RoomRegistryText.REQUIRED
        }
        if (guaranteePolicyId.isEmpty()) {
            errors[PLAN_GUARANTEE] =
                if (guaranteeMissing) RateRegistryText.NO_GUARANTEE_POLICY else RoomRegistryText.REQUIRED
        }
        if (errors.isNotEmpty()) return null
        return RatePlanInput(
            code = typedCode,
            name = typedName,
            description = typedDescription.ifEmpty { null },
            category = category,
            channels = channels,
            mealPlan = mealPlan,
            roomTypeIds = selectedRoomTypes,
            cancellationPolicyId = cancellationPolicyId,
            guaranteePolicyId = guaranteePolicyId,
            packageIds = selectedPackages,
        )
    }

    private fun checkChannelsAndMealPlan(errors: MutableMap<String, String>) {
        if (channels.isEmpty()) {
            errors[PLAN_CHANNELS] = RateRegistryText.CHANNEL_REQUIRED
        } else if (unknownChannelLabels.isNotEmpty()) {
            errors[PLAN_CHANNELS] = RateRegistryText.UNKNOWN_VALUE
        }
        if (unknownMealPlanLabel != null) errors[PLAN_MEAL_PLAN] = RateRegistryText.UNKNOWN_VALUE
    }
}
