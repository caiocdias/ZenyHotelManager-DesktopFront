package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RoutingRuleInput
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.FolioResponse
import com.zeny.desktop.sdk.model.RoutingRuleResponse
import com.zeny.desktop.sdk.model.TransactionCodeResponse

/**
 * A porta do roteamento da conta: as regras da conta de origem (a lista e a leitura com o `ETag`), criar (com
 * `Idempotency-Key` pela `Intent`), alterar (com `If-Match`, sem a origem), desativar e reativar; abrir a conta da
 * empresa (também com `Idempotency-Key`); e o que o formulário lê: as contas da reserva (os destinos), os códigos de
 * lançamento ativos, a data operacional e as empresas ativas. O CNPJ das empresas não chega ao `app`.
 */
interface RoutingSource : CompanyPageSource {
    suspend fun rules(sourceFolioId: String): List<RoutingRuleResponse>

    suspend fun rule(id: String): RegistryVersion<RoutingRuleResponse>

    suspend fun createRule(
        input: RoutingRuleInput,
        intent: Intent,
    ): RegistryVersion<RoutingRuleResponse>

    suspend fun updateRule(
        id: String,
        etag: String,
        input: RoutingRuleInput,
    ): RegistryVersion<RoutingRuleResponse>

    suspend fun deactivateRule(id: String): RoutingRuleResponse

    suspend fun reactivateRule(id: String): RoutingRuleResponse

    suspend fun openCompanyFolio(
        reservationId: String,
        payerCompanyId: String,
        intent: Intent,
    ): FolioResponse

    suspend fun reservationFolios(reservationId: String): List<FolioResponse>

    suspend fun activeTransactionCodes(): List<TransactionCodeResponse>

    suspend fun businessDate(): BusinessDate
}
