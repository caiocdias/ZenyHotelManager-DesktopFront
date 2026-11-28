package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.CashPointInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.TransactionCodeCreateInput
import com.zeny.desktop.core.facade.TransactionCodeUpdateInput
import com.zeny.desktop.sdk.model.CashPointResponse
import com.zeny.desktop.sdk.model.TransactionCodeResponse

/** A permissão de ver os códigos de lançamento (e a seção "Financeiro"). */
internal const val BILLING_CODES_READ = "billing.codes.read"

/** A permissão de criar, editar, desativar e reativar códigos de lançamento. */
internal const val BILLING_CODES_MANAGE = "billing.codes.manage"

/** A permissão de criar, editar, desativar e reativar pontos de caixa (e de ver a seção "Financeiro"). */
internal const val BILLING_CASHPOINTS_MANAGE = "billing.cashpoints.manage"

/** A leitura dos turnos de caixa, que também lista os pontos de caixa. */
internal const val BILLING_SHIFTS_READ = "billing.shifts.read"

/**
 * O que a seção "Financeiro" da "Gestão" usa do servidor: os pontos de caixa e os códigos de lançamento. As listas
 * vêm inteiras (ativos e inativos; os códigos também só os ativos); cada leitura, criação e alteração traz o `ETag`,
 * que a alteração devolve no `If-Match`; desativar e reativar devolvem o novo estado. Os erros vêm como `ApiError`.
 */
@Suppress("TooManyFunctions") // seis operações por cadastro
interface FinanceRegistrySource {
    suspend fun cashPoints(): List<CashPointResponse>

    suspend fun cashPoint(id: String): RegistryVersion<CashPointResponse>

    suspend fun createCashPoint(input: CashPointInput): RegistryVersion<CashPointResponse>

    suspend fun updateCashPoint(
        id: String,
        etag: String,
        input: CashPointInput,
    ): RegistryVersion<CashPointResponse>

    suspend fun deactivateCashPoint(id: String): CashPointResponse

    suspend fun reactivateCashPoint(id: String): CashPointResponse

    /** Os códigos de lançamento; com [activeOnly], só os ativos (o que o "Lançar" e os pacotes oferecem). */
    suspend fun transactionCodes(activeOnly: Boolean = false): List<TransactionCodeResponse>

    suspend fun transactionCode(id: String): RegistryVersion<TransactionCodeResponse>

    suspend fun createTransactionCode(input: TransactionCodeCreateInput): RegistryVersion<TransactionCodeResponse>

    suspend fun updateTransactionCode(
        id: String,
        etag: String,
        input: TransactionCodeUpdateInput,
    ): RegistryVersion<TransactionCodeResponse>

    suspend fun deactivateTransactionCode(id: String): TransactionCodeResponse

    suspend fun reactivateTransactionCode(id: String): TransactionCodeResponse
}
