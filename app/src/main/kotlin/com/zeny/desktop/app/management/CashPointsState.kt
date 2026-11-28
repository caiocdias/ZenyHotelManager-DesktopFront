package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.CashPointInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.CashPointResponse
import kotlinx.coroutines.CoroutineScope

private const val CASH_POINT_NAME = "name"
private const val CASH_POINT_BLIND_CLOSE = "blindClose"

/**
 * A aba "Caixas" da seção "Financeiro": nome e fechamento cego. O fechamento cego nasce marcado (o padrão do servidor)
 * e, na alteração, vai o valor lido, tocado ou não: o omitido voltaria ao cego. O nome é único (`409
 * CASH_POINT_NAME_ALREADY_IN_USE` marca `name`). Escreve com `billing.cashpoints.manage`; a lista vale com a leitura
 * dela, de `billing.codes.read` ou de `billing.shifts.read` (a permissão só de leitura vê a aba sem escrever).
 */
class CashPointsState(
    private val source: FinanceRegistrySource,
    scope: CoroutineScope,
    permissions: Set<String>,
) : RegistryListState<CashPointResponse, CashPointInput>(
        scope,
        permissions,
        BILLING_CASHPOINTS_MANAGE,
        setOf(CASH_POINT_NAME, CASH_POINT_BLIND_CLOSE),
        mapOf("CASH_POINT_NAME_ALREADY_IN_USE" to CASH_POINT_NAME),
    ) {
    var name by mutableStateOf("")
    var blindClose by mutableStateOf(true)

    override val createdText = FinanceText.CASH_POINT_CREATED
    override val savedText = FinanceText.CASH_POINT_SAVED
    override val deactivatedText = FinanceText.CASH_POINT_DEACTIVATED
    override val reactivatedText = FinanceText.CASH_POINT_REACTIVATED

    init {
        reload()
    }

    override suspend fun fetchAll(): List<CashPointResponse> = source.cashPoints().sortedBy { it.name.lowercase() }

    override suspend fun fetchOne(id: String): RegistryVersion<CashPointResponse> = source.cashPoint(id)

    override suspend fun create(input: CashPointInput): RegistryVersion<CashPointResponse> =
        source.createCashPoint(input)

    override suspend fun update(
        id: String,
        input: CashPointInput,
        etag: String,
    ): RegistryVersion<CashPointResponse> = source.updateCashPoint(id, etag, input)

    override suspend fun setActive(
        item: CashPointResponse,
        active: Boolean,
    ): CashPointResponse =
        if (active) {
            source.reactivateCashPoint(item.id.toString())
        } else {
            source.deactivateCashPoint(item.id.toString())
        }

    override fun idOf(item: CashPointResponse): String = item.id.toString()

    override fun isActive(item: CashPointResponse): Boolean = item.active

    override fun nameOf(item: CashPointResponse): String = item.name

    override fun fill(item: CashPointResponse?) {
        name = item?.name.orEmpty()
        blindClose = item?.blindClose ?: true
    }

    override fun checked(errors: MutableMap<String, String>): CashPointInput? {
        val typedName = name.trim()
        if (typedName.isEmpty()) {
            errors[CASH_POINT_NAME] = RoomRegistryText.REQUIRED
        } else if (typedName.length > REGISTRY_NAME_MAX) {
            errors[CASH_POINT_NAME] = RoomRegistryText.NAME_TOO_LONG
        }
        if (errors.isNotEmpty()) return null
        return CashPointInput(typedName, blindClose)
    }
}
