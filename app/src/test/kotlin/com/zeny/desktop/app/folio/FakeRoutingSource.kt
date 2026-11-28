package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.CompanyChoice
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RoutingRuleInput
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.FolioResponse
import com.zeny.desktop.sdk.model.RoutingRuleResponse
import com.zeny.desktop.sdk.model.TransactionCodeResponse
import de.quati.kotlin.util.Option
import java.time.LocalDate
import kotlin.uuid.Uuid

val RULE_ID: Uuid = Uuid.parse("a0000000-0000-0000-0000-000000000001")
val COMPANY_FOLIO_ID: Uuid = Uuid.parse("a0000000-0000-0000-0000-000000000002")
val COMPANY_ID: Uuid = Uuid.parse("a0000000-0000-0000-0000-000000000003")
val OTHER_COMPANY_ID: Uuid = Uuid.parse("a0000000-0000-0000-0000-000000000004")

/** Uma regra por grupo (padrão `ROOM`) ou por códigos, da conta [FOLIO_ID] para [target]. */
@Suppress("LongParameterList") // fixture: cada campo que os testes variam, com padrão
fun ruleOf(
    id: Uuid = RULE_ID,
    target: Uuid = COMPANY_FOLIO_ID,
    group: RoutingRuleResponse.RevenueGroup? = RoutingRuleResponse.RevenueGroup.ROOM,
    codes: List<Uuid> = emptyList(),
    startsOn: String = "2026-12-01",
    endsOn: String? = null,
    active: Boolean = true,
) = RoutingRuleResponse(
    active = active,
    createdAt = "2026-11-18T12:00:00Z",
    endsOn = Option.Some(endsOn),
    id = id,
    revenueGroup = Option.Some(group),
    sourceFolioId = FOLIO_ID,
    startsOn = startsOn,
    targetFolioId = target,
    transactionCodeIds = codes,
    updatedAt = "2026-11-18T12:00:00Z",
)

/** Uma chamada de criação (com a `Intent`) ou de alteração (com o `ETag`): a regra enviada e quem a enviou. */
data class RuleWrite(
    val id: String?,
    val etag: String?,
    val input: RoutingRuleInput,
    val intent: Intent?,
)

/** Uma chamada de "Abrir conta da empresa": a reserva, a empresa e a `Intent`. */
data class OpenCall(
    val reservationId: String,
    val companyId: String,
    val intent: Intent,
)

/** Servidor de mentira do roteamento: as respostas são lambdas trocáveis, e cada chamada é registrada. */
class FakeRoutingSource : RoutingSource {
    var ruleList: suspend () -> List<RoutingRuleResponse> = { listOf(ruleOf()) }
    var ruleRead: suspend (String) -> RegistryVersion<RoutingRuleResponse> = { RegistryVersion(ruleOf(), "\"r1\"") }
    var create: suspend (RuleWrite) -> RegistryVersion<RoutingRuleResponse> = { RegistryVersion(ruleOf(), "\"r1\"") }
    var update: suspend (RuleWrite) -> RegistryVersion<RoutingRuleResponse> = { RegistryVersion(ruleOf(), "\"r2\"") }
    var open: suspend (OpenCall) -> FolioResponse = { folioOf(id = COMPANY_FOLIO_ID, number = "C-2026-9") }
    var folios: suspend () -> List<FolioResponse> = {
        listOf(folioOf(), folioOf(id = OTHER_FOLIO_ID, number = "F-0002"))
    }
    var codes: suspend () -> List<TransactionCodeResponse> = { listOf(codeOf()) }
    var day: suspend () -> BusinessDate = { BusinessDate(LocalDate.of(2026, 12, 1)) }
    var companies: suspend (String?, String?) -> Page<CompanyChoice> = { _, _ ->
        Page(listOf(CompanyChoice(COMPANY_ID.toString(), "Acme Turismo")), null)
    }

    val writes = mutableListOf<RuleWrite>()
    val opens = mutableListOf<OpenCall>()
    val toggles = mutableListOf<Pair<String, Boolean>>()
    var toggleFailure: Throwable? = null
    var ruleReads = 0
    var listReads = 0

    override suspend fun rules(sourceFolioId: String): List<RoutingRuleResponse> {
        listReads++
        return ruleList()
    }

    override suspend fun rule(id: String): RegistryVersion<RoutingRuleResponse> {
        ruleReads++
        return ruleRead(id)
    }

    override suspend fun createRule(
        input: RoutingRuleInput,
        intent: Intent,
    ): RegistryVersion<RoutingRuleResponse> {
        val call = RuleWrite(null, null, input, intent)
        writes += call
        return create(call)
    }

    override suspend fun updateRule(
        id: String,
        etag: String,
        input: RoutingRuleInput,
    ): RegistryVersion<RoutingRuleResponse> {
        val call = RuleWrite(id, etag, input, null)
        writes += call
        return update(call)
    }

    override suspend fun deactivateRule(id: String): RoutingRuleResponse {
        toggleFailure?.let { throw it }
        toggles += id to false
        return ruleOf(active = false)
    }

    override suspend fun reactivateRule(id: String): RoutingRuleResponse {
        toggleFailure?.let { throw it }
        toggles += id to true
        return ruleOf()
    }

    override suspend fun openCompanyFolio(
        reservationId: String,
        payerCompanyId: String,
        intent: Intent,
    ): FolioResponse {
        val call = OpenCall(reservationId, payerCompanyId, intent)
        opens += call
        return open(call)
    }

    override suspend fun reservationFolios(reservationId: String): List<FolioResponse> = folios()

    override suspend fun activeTransactionCodes(): List<TransactionCodeResponse> = codes()

    override suspend fun businessDate(): BusinessDate = day()

    override suspend fun activeCompanyPage(
        name: String?,
        cursor: String?,
        limit: Int,
    ): Page<CompanyChoice> = companies(name, cursor)
}
