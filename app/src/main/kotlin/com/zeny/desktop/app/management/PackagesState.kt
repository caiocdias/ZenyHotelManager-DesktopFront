package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PackageInput
import com.zeny.desktop.core.facade.PackagePostingRhythm
import com.zeny.desktop.core.facade.PackagePricing
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.design.input.MoneyInput
import com.zeny.desktop.sdk.model.PackageResponse
import com.zeny.desktop.sdk.model.TransactionCodeResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val PACKAGE_CODE = "code"
private const val PACKAGE_NAME = "name"
private const val PACKAGE_PRICE = "price"
private const val PACKAGE_PRICING = "pricing"
private const val PACKAGE_RHYTHM = "postingRhythm"
private const val PACKAGE_INCLUDED = "includedInRate"
private const val PACKAGE_TRANSACTION_CODE = "transactionCodeId"
private const val FORBIDDEN = 403
private val PACKAGE_CODE_FORMAT = Regex("""^[A-Za-z0-9_-]{1,20}$""")

/**
 * A aba "Pacotes" da seção "Tarifas": código (até 20, letras, dígitos, `_` e `-`, em maiúsculas), nome, preço em reais
 * (`MoneyInput`, sem `Double`), cobrança, ritmo de lançamento, "incluso na diária" (sempre explícito) e o código de
 * lançamento. Só os códigos `CHARGE` ativos são oferecidos; sem `billing.codes.read` (ou com o `403`), o formulário
 * diz por que não há código para escolher, sem esconder a lista. Cobrança por estadia só se lança na chegada: a tela
 * força o ritmo. O código é único (`409 PACKAGE_CODE_ALREADY_IN_USE` marca `code`); desativar um pacote em uso mostra a
 * recusa do servidor (`422 PACKAGE_IN_USE`). Escreve com `rates.plans.manage`.
 */
@Suppress("TooManyFunctions") // a base pede uma função por papel; o resto é o formulário
class PackagesState(
    private val source: RateCatalogSource,
    scope: CoroutineScope,
    private val permissions: Set<String>,
) : RegistryListState<PackageResponse, PackageInput>(
        scope,
        permissions,
        RATES_PLANS_MANAGE,
        setOf(
            PACKAGE_CODE,
            PACKAGE_NAME,
            PACKAGE_PRICE,
            PACKAGE_PRICING,
            PACKAGE_RHYTHM,
            PACKAGE_INCLUDED,
            PACKAGE_TRANSACTION_CODE,
        ),
        mapOf("PACKAGE_CODE_ALREADY_IN_USE" to PACKAGE_CODE),
    ) {
    var code by mutableStateOf("")
    var name by mutableStateOf("")
    var price by mutableStateOf("")
    var includedInRate by mutableStateOf(false)

    var pricing by mutableStateOf(PackagePricing.PER_NIGHT)
        private set
    var postingRhythm by mutableStateOf(PackagePostingRhythm.DAILY)
        private set
    var transactionCodeId by mutableStateOf("")
        private set

    private var unknownPricing by mutableStateOf<String?>(null)
    private var unknownRhythm by mutableStateOf<String?>(null)

    /** A cobrança lida fora do contrato, como "Outro (valor)", ou `null`; o valor não se troca nem se grava. */
    val unknownPricingLabel: String? get() = unknownPricing?.let(RateRegistryText::other)

    /** O ritmo lido fora do contrato, como "Outro (valor)", ou `null`. */
    val unknownRhythmLabel: String? get() = unknownRhythm?.let(RateRegistryText::other)

    private var allCodes by mutableStateOf<List<TransactionCodeResponse>>(emptyList())

    /** Por que os códigos não puderam ser lidos, ou `null`. */
    var codesWarning by mutableStateOf<String?>(null)
        private set

    /** Os códigos de cobrança ativos, para escolher. */
    val codeChoices: List<TransactionCodeResponse>
        get() = allCodes.filter { it.active && it.kind == TransactionCodeResponse.Kind.CHARGE }

    /** O pacote aberto tem um código que não está entre as escolhas (inativo ou sem leitura): ele é mantido. */
    val keepsUnlistedCode: Boolean
        get() = transactionCodeId.isNotEmpty() && codeChoices.none { it.id.toString() == transactionCodeId }

    /** Não há código de cobrança ativo para escolher (a leitura deu certo). */
    val noChargeCodes: Boolean
        get() = codesWarning == null && codeChoices.isEmpty() && !keepsUnlistedCode

    override val createdText = PackagesText.CREATED
    override val savedText = PackagesText.SAVED
    override val deactivatedText = PackagesText.DEACTIVATED
    override val reactivatedText = PackagesText.REACTIVATED

    init {
        reload()
    }

    /** Por estadia só se lança na chegada: o ritmo é forçado. */
    fun choosePricing(chosen: PackagePricing) {
        if (unknownPricing != null) return
        pricing = chosen
        if (chosen == PackagePricing.PER_STAY) postingRhythm = PackagePostingRhythm.ON_ARRIVAL
    }

    /** Por estadia, só "na chegada" se escolhe. */
    fun canChooseRhythm(rhythm: PackagePostingRhythm): Boolean =
        pricing != PackagePricing.PER_STAY || rhythm == PackagePostingRhythm.ON_ARRIVAL

    fun choosePostingRhythm(chosen: PackagePostingRhythm) {
        if (unknownRhythm != null || !canChooseRhythm(chosen)) return
        postingRhythm = chosen
    }

    fun chooseCode(id: String) {
        transactionCodeId = id
    }

    override suspend fun loadChoices() {
        if (BILLING_CODES_READ !in permissions) {
            allCodes = emptyList()
            codesWarning = PackagesText.NO_CODES_PERMISSION
            return
        }
        try {
            allCodes = source.transactionCodes(activeOnly = true)
            codesWarning = null
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            val forbidden = (e as? ApiError.Problem)?.status == FORBIDDEN
            allCodes = emptyList()
            codesWarning = if (forbidden) PackagesText.NO_CODES_PERMISSION else PackagesText.CODES_FAILED
        }
    }

    override suspend fun fetchAll(): List<PackageResponse> = source.packages().sortedBy { it.code }

    override suspend fun fetchOne(id: String): RegistryVersion<PackageResponse> = source.packageVersion(id)

    override suspend fun create(input: PackageInput): RegistryVersion<PackageResponse> = source.createPackage(input)

    override suspend fun update(
        id: String,
        input: PackageInput,
        etag: String,
    ): RegistryVersion<PackageResponse> = source.updatePackage(id, etag, input)

    override suspend fun setActive(
        item: PackageResponse,
        active: Boolean,
    ): PackageResponse =
        if (active) source.reactivatePackage(item.id.toString()) else source.deactivatePackage(item.id.toString())

    /** Abre o formulário vazio e relê os códigos: um código criado em "Financeiro" já aparece. */
    override fun startCreate() {
        super.startCreate()
        refreshChoices()
    }

    override fun edit(item: PackageResponse) {
        super.edit(item)
        refreshChoices()
    }

    override fun idOf(item: PackageResponse): String = item.id.toString()

    override fun isActive(item: PackageResponse): Boolean = item.active

    override fun nameOf(item: PackageResponse): String = "${item.code} · ${item.name}"

    override fun fill(item: PackageResponse?) {
        code = item?.code.orEmpty()
        name = item?.name.orEmpty()
        price = item?.price?.let(::moneyText).orEmpty()
        includedInRate = item?.includedInRate ?: false
        fillChoices(item?.pricing?.value, item?.postingRhythm?.value)
        transactionCodeId = item?.transactionCodeId?.toString().orEmpty()
    }

    /** A cobrança e o ritmo lidos: o que o app não conhece fica à vista como "Outro (valor)" e recusa o salvamento. */
    internal fun fillChoices(
        pricingValue: String?,
        rhythmValue: String?,
    ) {
        val knownPricing = pricingValue?.let(PackagePricing::fromSerialOrNull)
        val knownRhythm = rhythmValue?.let(PackagePostingRhythm::fromSerialOrNull)
        unknownPricing = pricingValue.takeIf { knownPricing == null }
        unknownRhythm = rhythmValue.takeIf { knownRhythm == null }
        pricing = knownPricing ?: PackagePricing.PER_NIGHT
        postingRhythm = knownRhythm ?: PackagePostingRhythm.DAILY
    }

    override fun checked(errors: MutableMap<String, String>): PackageInput? {
        val typedCode = code.trim()
        if (!PACKAGE_CODE_FORMAT.matches(typedCode)) errors[PACKAGE_CODE] = PackagesText.CODE_INVALID
        val typedName = name.trim()
        if (typedName.isEmpty()) {
            errors[PACKAGE_NAME] = RoomRegistryText.REQUIRED
        } else if (typedName.length > REGISTRY_NAME_MAX) {
            errors[PACKAGE_NAME] = RoomRegistryText.NAME_TOO_LONG
        }
        val amount = (MoneyInput.parse(price) as? InputResult.Valid)?.value?.amount?.takeIf { it.signum() >= 0 }
        if (amount == null) errors[PACKAGE_PRICE] = PackagesText.PRICE_INVALID
        if (unknownPricing != null) errors[PACKAGE_PRICING] = PackagesText.UNKNOWN_VALUE
        if (unknownRhythm != null) errors[PACKAGE_RHYTHM] = PackagesText.UNKNOWN_VALUE
        val perStayNotOnArrival =
            pricing == PackagePricing.PER_STAY && postingRhythm != PackagePostingRhythm.ON_ARRIVAL
        if (unknownPricing == null && perStayNotOnArrival) {
            errors[PACKAGE_RHYTHM] = PackagesText.PER_STAY_ON_ARRIVAL
        }
        if (transactionCodeId.isEmpty()) errors[PACKAGE_TRANSACTION_CODE] = PackagesText.TRANSACTION_CODE_REQUIRED
        if (errors.isNotEmpty() || amount == null) return null
        return PackageInput(
            typedCode.uppercase(),
            typedName,
            amount,
            pricing,
            postingRhythm,
            includedInRate,
            transactionCodeId,
        )
    }
}
