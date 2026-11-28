package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.BillingApi
import com.zeny.desktop.sdk.model.CashPointRequest
import com.zeny.desktop.sdk.model.CashPointResponse
import com.zeny.desktop.sdk.model.TransactionCodeCreateRequest
import com.zeny.desktop.sdk.model.TransactionCodeResponse
import com.zeny.desktop.sdk.model.TransactionCodeUpdateRequest
import de.quati.kotlin.util.Option
import java.math.BigDecimal
import kotlin.uuid.Uuid

private const val FINANCE_PAGE_SIZE = 200

/** O tipo do código de lançamento que o request de criação aceita. */
typealias TransactionCodeKind = TransactionCodeCreateRequest.Kind

/** O grupo de receita que o request de criação do código aceita. */
typealias RevenueGroup = TransactionCodeCreateRequest.RevenueGroup

/** O ponto de caixa que a tela envia; [blindClose] vai sempre explícito (o omitido voltaria ao fechamento cego). */
data class CashPointInput(
    val name: String,
    val blindClose: Boolean,
)

/**
 * O código de lançamento novo. [serviceChargeApplies] só vale em `CHARGE`; [serviceChargeRate] é a taxa própria (vazia
 * vale a do hotel) e só vai com [serviceChargeApplies].
 */
data class TransactionCodeCreateInput(
    val code: String,
    val name: String,
    val kind: TransactionCodeKind,
    val revenueGroup: RevenueGroup,
    val serviceChargeApplies: Boolean,
    val serviceChargeRate: BigDecimal?,
    val fiscalClassification: String?,
)

/** O que se altera num código: tipo e grupo de receita não mudam depois de criados. */
data class TransactionCodeUpdateInput(
    val code: String,
    val name: String,
    val serviceChargeApplies: Boolean,
    val serviceChargeRate: BigDecimal?,
    val fiscalClassification: String?,
)

/**
 * Os pontos de caixa e os códigos de lançamento do hotel. As listas trazem todas as páginas (ativos e inativos; os
 * códigos também só os ativos); leitura, criação e alteração devolvem o valor com o `ETag` (sem ele,
 * `IncompatibleResponse`) e a alteração manda o `If-Match`. Todo campo do request vai explícito (ADR 0014 e 0016). Um
 * `id` que não é UUID lança `IllegalArgumentException` antes de ir à rede; nenhum `POST` leva `Idempotency-Key`.
 */
@Suppress("TooManyFunctions") // seis operações por cadastro
class FinanceRegistryFacade internal constructor(
    private val billing: BillingApi,
    private val executor: ApiExecutor,
) {
    /** Todos os pontos de caixa, ativos e inativos, todas as páginas. */
    suspend fun cashPoints(): List<CashPointResponse> =
        readAll { cursor, limit ->
            val page = executor.execute { billing.listCashPoints(null, cursor, limit, it.headers) }.value
            Page(page.items, nextOf(page.nextCursor))
        }

    suspend fun cashPoint(id: String): RegistryVersion<CashPointResponse> {
        val cashPointId = uuidOf(id)
        return versionOf(executor.execute { billing.getCashPoint(cashPointId, it.headers) })
    }

    suspend fun createCashPoint(input: CashPointInput): RegistryVersion<CashPointResponse> {
        val request = requestOf(input)
        return versionOf(executor.execute { billing.createCashPoint(request, it.headers) })
    }

    suspend fun updateCashPoint(
        id: String,
        etag: String,
        input: CashPointInput,
    ): RegistryVersion<CashPointResponse> {
        val cashPointId = uuidOf(id)
        val request = requestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { billing.updateCashPoint(cashPointId, etag, request, it.headers) })
    }

    suspend fun deactivateCashPoint(id: String): CashPointResponse {
        val cashPointId = uuidOf(id)
        return executor.execute { billing.deactivateCashPoint(cashPointId, it.headers) }.value
    }

    suspend fun reactivateCashPoint(id: String): CashPointResponse {
        val cashPointId = uuidOf(id)
        return executor.execute { billing.reactivateCashPoint(cashPointId, it.headers) }.value
    }

    /** Os códigos de lançamento, todas as páginas; com [activeOnly], só os ativos. */
    suspend fun transactionCodes(activeOnly: Boolean = false): List<TransactionCodeResponse> =
        readAll { cursor, limit ->
            val active = true.takeIf { activeOnly }
            val page = executor.execute { billing.listTransactionCodes(active, null, cursor, limit, it.headers) }.value
            Page(page.items, nextOf(page.nextCursor))
        }

    suspend fun transactionCode(id: String): RegistryVersion<TransactionCodeResponse> {
        val codeId = uuidOf(id)
        return versionOf(executor.execute { billing.getTransactionCode(codeId, it.headers) })
    }

    suspend fun createTransactionCode(input: TransactionCodeCreateInput): RegistryVersion<TransactionCodeResponse> {
        val request = requestOf(input)
        return versionOf(executor.execute { billing.createTransactionCode(request, it.headers) })
    }

    suspend fun updateTransactionCode(
        id: String,
        etag: String,
        input: TransactionCodeUpdateInput,
    ): RegistryVersion<TransactionCodeResponse> {
        val codeId = uuidOf(id)
        val request = requestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { billing.updateTransactionCode(codeId, etag, request, it.headers) })
    }

    suspend fun deactivateTransactionCode(id: String): TransactionCodeResponse {
        val codeId = uuidOf(id)
        return executor.execute { billing.deactivateTransactionCode(codeId, it.headers) }.value
    }

    suspend fun reactivateTransactionCode(id: String): TransactionCodeResponse {
        val codeId = uuidOf(id)
        return executor.execute { billing.reactivateTransactionCode(codeId, it.headers) }.value
    }

    private fun requestOf(input: CashPointInput) =
        CashPointRequest(blindClose = Option.Some(input.blindClose), name = input.name)

    /** A taxa de serviço só vale em `CHARGE`; a taxa própria só vai com ela aplicada (sem ela, `null`). */
    private fun requestOf(input: TransactionCodeCreateInput): TransactionCodeCreateRequest {
        if (input.serviceChargeApplies && input.kind != TransactionCodeKind.CHARGE) {
            throw LocalValidationException("taxa de serviço só vale em cobrança")
        }
        return TransactionCodeCreateRequest(
            code = input.code,
            fiscalClassification = Option.Some(input.fiscalClassification),
            kind = input.kind,
            name = input.name,
            revenueGroup = input.revenueGroup,
            serviceChargeApplies = Option.Some(input.serviceChargeApplies),
            serviceChargeRate = rateOf(input.serviceChargeApplies, input.serviceChargeRate),
        )
    }

    private fun requestOf(input: TransactionCodeUpdateInput) =
        TransactionCodeUpdateRequest(
            code = input.code,
            fiscalClassification = Option.Some(input.fiscalClassification),
            name = input.name,
            serviceChargeApplies = input.serviceChargeApplies,
            serviceChargeRate = rateOf(input.serviceChargeApplies, input.serviceChargeRate),
        )

    private fun rateOf(
        applies: Boolean,
        rate: BigDecimal?,
    ): Option<String?> = Option.Some(rate.takeIf { applies }?.toPlainString())

    private suspend fun <I> readAll(fetch: suspend (cursor: String?, limit: Int) -> Page<I>): List<I> {
        val pager = CursorPager(FINANCE_PAGE_SIZE, fetch)
        val all = mutableListOf<I>()
        while (pager.hasMore) all += pager.next()
        return all
    }

    private fun nextOf(cursor: Option<String?>): String? = (cursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")

    private fun <T : Any> versionOf(response: ApiResponse<T>): RegistryVersion<T> {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return RegistryVersion(response.value, etag)
    }
}
