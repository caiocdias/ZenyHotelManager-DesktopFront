package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.BillingApi
import com.zeny.desktop.sdk.model.FolioOpenRequest
import com.zeny.desktop.sdk.model.FolioOwnerDto
import com.zeny.desktop.sdk.model.FolioResponse
import com.zeny.desktop.sdk.model.RoutingRuleCreateRequest
import com.zeny.desktop.sdk.model.RoutingRuleRequest
import com.zeny.desktop.sdk.model.RoutingRuleResponse
import de.quati.kotlin.util.Option
import java.time.LocalDate
import kotlin.uuid.Uuid

private const val ROUTING_PAGE_SIZE = 200
private const val MAX_RULE_CODES = 50

/** O critério da regra: um grupo de receita ou uma lista de códigos de lançamento, nunca os dois. */
sealed interface RoutingCriterion {
    data class Group(
        val group: RevenueGroup,
    ) : RoutingCriterion

    /** De 1 a 50 códigos de lançamento, pelo `id`. */
    data class Codes(
        val ids: List<String>,
    ) : RoutingCriterion
}

/** A regra que a tela envia; [endsOn] nulo é sem fim. A origem só vale na criação (o `PUT` não a muda). */
data class RoutingRuleInput(
    val sourceFolioId: String,
    val targetFolioId: String,
    val criterion: RoutingCriterion,
    val startsOn: LocalDate,
    val endsOn: LocalDate?,
)

/**
 * As regras de roteamento da conta e a abertura da conta da empresa para ser o destino. Criar a regra e abrir a conta
 * levam `Idempotency-Key` pela `Intent`; a alteração manda o `If-Match` e nunca a origem. Um `id` que não é UUID e o
 * critério fora de 1 a 50 códigos lançam `LocalValidationException` antes da rede.
 */
@Suppress("TooManyFunctions") // uma função por operação de roteamento
class FolioRoutingFacade internal constructor(
    private val billing: BillingApi,
    private val executor: ApiExecutor,
) {
    /** Todas as regras da conta de origem, ativas e inativas, todas as páginas. */
    suspend fun rules(sourceFolioId: String): List<RoutingRuleResponse> {
        val source = idOf(sourceFolioId, "conta")
        val pager =
            CursorPager(ROUTING_PAGE_SIZE) { cursor, limit ->
                val page = executor.execute { billing.listRoutingRules(source, null, null, cursor, limit, it.headers) }
                Page(page.value.items, nextOf(page.value.nextCursor))
            }
        val all = mutableListOf<RoutingRuleResponse>()
        while (pager.hasMore) all += pager.next()
        return all
    }

    suspend fun rule(id: String): RegistryVersion<RoutingRuleResponse> {
        val ruleId = idOf(id, "regra")
        return versionOf(executor.execute { billing.getRoutingRule(ruleId, it.headers) })
    }

    suspend fun createRule(
        input: RoutingRuleInput,
        intent: Intent,
    ): RegistryVersion<RoutingRuleResponse> {
        val request = createRequestOf(input)
        return versionOf(
            executor.execute(intent) { billing.createRoutingRule(it.requireIdempotencyKey(), request, it.headers) },
        )
    }

    suspend fun updateRule(
        id: String,
        etag: String,
        input: RoutingRuleInput,
    ): RegistryVersion<RoutingRuleResponse> {
        val ruleId = idOf(id, "regra")
        val request = updateRequestOf(input)
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { billing.updateRoutingRule(ruleId, etag, request, it.headers) })
    }

    suspend fun deactivateRule(id: String): RoutingRuleResponse {
        val ruleId = idOf(id, "regra")
        return executor.execute { billing.deactivateRoutingRule(ruleId, it.headers) }.value
    }

    suspend fun reactivateRule(id: String): RoutingRuleResponse {
        val ruleId = idOf(id, "regra")
        return executor.execute { billing.reactivateRoutingRule(ruleId, it.headers) }.value
    }

    /** Abre, para a reserva, uma conta com a empresa como pagadora; a mesma `Intent` repete a mesma abertura. */
    suspend fun openCompanyFolio(
        reservationId: String,
        payerCompanyId: String,
        intent: Intent,
    ): FolioResponse {
        val reservation = idOf(reservationId, "reserva")
        val company = idOf(payerCompanyId, "empresa")
        val request =
            FolioOpenRequest(
                owner = FolioOwnerDto(Option.Some(reservation), FolioOwnerDto.Type.RESERVATION),
                payerCompanyId = Option.Some(company),
            )
        return executor.execute(intent) { billing.openFolio(it.requireIdempotencyKey(), request, it.headers) }.value
    }

    private fun createRequestOf(input: RoutingRuleInput): RoutingRuleCreateRequest {
        val source = idOf(input.sourceFolioId, "conta de origem")
        val target = idOf(input.targetFolioId, "conta de destino")
        val criterion = input.criterion
        return RoutingRuleCreateRequest(
            endsOn = Option.Some(input.endsOn?.toString()),
            revenueGroup = groupOf(criterion) { RoutingRuleCreateRequest.RevenueGroup.fromSerial(it) },
            sourceFolioId = source,
            startsOn = input.startsOn.toString(),
            targetFolioId = target,
            transactionCodeIds = codesOf(criterion),
        )
    }

    private fun updateRequestOf(input: RoutingRuleInput): RoutingRuleRequest {
        val target = idOf(input.targetFolioId, "conta de destino")
        val criterion = input.criterion
        return RoutingRuleRequest(
            endsOn = Option.Some(input.endsOn?.toString()),
            revenueGroup = groupOf(criterion) { RoutingRuleRequest.RevenueGroup.fromSerial(it) },
            startsOn = input.startsOn.toString(),
            targetFolioId = target,
            transactionCodeIds = codesOf(criterion),
        )
    }

    /** Só o critério por grupo preenche o grupo; o enum do request sai do `value` do grupo. */
    private fun <E> groupOf(
        criterion: RoutingCriterion,
        map: (String) -> E,
    ): Option<E?> =
        when (criterion) {
            is RoutingCriterion.Group -> Option.Some(map(criterion.group.value))
            is RoutingCriterion.Codes -> Option.Undefined
        }

    private fun codesOf(criterion: RoutingCriterion): Option<List<Uuid>?> =
        when (criterion) {
            is RoutingCriterion.Group -> {
                Option.Undefined
            }

            is RoutingCriterion.Codes -> {
                if (criterion.ids.size !in 1..MAX_RULE_CODES) {
                    throw LocalValidationException("a regra por códigos leva de 1 a $MAX_RULE_CODES códigos")
                }
                Option.Some(criterion.ids.map { idOf(it, "código") })
            }
        }

    private fun nextOf(cursor: Option<String?>): String? = (cursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }

    private fun idOf(
        id: String,
        what: String,
    ): Uuid = Uuid.parseOrNull(id) ?: throw LocalValidationException("id de $what inválido")

    private fun <T : Any> versionOf(response: ApiResponse<T>): RegistryVersion<T> {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return RegistryVersion(response.value, etag)
    }
}
