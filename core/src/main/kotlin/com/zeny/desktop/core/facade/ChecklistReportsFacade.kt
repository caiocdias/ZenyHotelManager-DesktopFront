package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.client.ChecklistsApi
import de.quati.kotlin.util.Option
import java.math.BigDecimal
import kotlin.uuid.Uuid

private const val REPORT_LIMIT = 20
private const val HISTORY_LIMIT = 50

/** O sujeito de uma UH nas execuções de checklist. */
internal const val ROOM_SUBJECT_TYPE = "rooms.room"

/** O período do filtro dos relatórios, em datas do hotel, inclusivas; nulo não é enviado. */
data class ReportPeriod(
    val from: BusinessDate?,
    val to: BusinessDate?,
)

/** A conformidade de um modelo no período; [rate] em pontos (12,5 = 12,5%), nulo se nada foi avaliado. */
data class TemplateCompliance(
    val templateId: String,
    val templateName: String,
    val executions: Long,
    val ok: Long,
    val notOk: Long,
    val notApplicable: Long,
    val evaluated: Long,
    val rate: BigDecimal?,
) {
    override fun toString(): String = "TemplateCompliance(executions=$executions, evaluated=$evaluated)"
}

/** Um item de marcação com reprovações no período; [failureRate] em pontos. */
data class FailedItem(
    val templateId: String,
    val templateName: String,
    val itemKey: String,
    val itemLabel: String,
    val ok: Long,
    val notOk: Long,
    val notApplicable: Long,
    val evaluated: Long,
    val failureRate: BigDecimal,
) {
    override fun toString(): String = "FailedItem(notOk=$notOk, evaluated=$evaluated)"
}

/** Uma execução no histórico de um local; o [executorId] é nulo na pendente de rotina. Sem nomes no `toString`. */
data class LocationHistoryEntry(
    val executionId: String,
    val templateName: String,
    val status: ExecutionStatus,
    val executorId: String?,
    val referenceAt: String,
    val ok: Long,
    val notOk: Long,
    val notApplicable: Long,
    val evaluated: Long,
    val rate: BigDecimal?,
) {
    override fun toString(): String = "LocationHistoryEntry(status=$status, referenceAt=$referenceAt)"
}

/**
 * Os relatórios de checklist (`checklists.reports.read`): conformidade por modelo, itens mais reprovados e histórico
 * de um local. Período invertido lança `LocalValidationException` antes da rede; um `id` que não é UUID lança
 * `IllegalArgumentException`. As taxas vêm como texto decimal e viram [BigDecimal]; texto ilegível é
 * `IncompatibleResponse`, sem o valor na mensagem.
 */
class ChecklistReportsFacade internal constructor(
    private val checklists: ChecklistsApi,
    private val executor: ApiExecutor,
) {
    /** A conformidade por modelo das execuções concluídas no período, em ordem de nome. */
    suspend fun compliance(period: ReportPeriod): List<TemplateCompliance> {
        validate(period)
        val report =
            executor
                .execute {
                    checklists.getChecklistComplianceReport(
                        from = period.from?.toApi(),
                        to = period.to?.toApi(),
                        block = it.headers,
                    )
                }.value
        return report.items.map {
            TemplateCompliance(
                templateId = it.templateId.toString(),
                templateName = it.templateName,
                executions = it.executions,
                ok = it.okCount,
                notOk = it.notOkCount,
                notApplicable = it.notApplicableCount,
                evaluated = it.evaluatedCount,
                rate = rateOf(it.complianceRate),
            )
        }
    }

    /** Os itens com reprovação no período, do mais reprovado ao menos, até [limit]. */
    suspend fun failedItems(
        period: ReportPeriod,
        limit: Int = REPORT_LIMIT,
    ): List<FailedItem> {
        validate(period)
        val report =
            executor
                .execute {
                    checklists.getChecklistFailedItemsReport(
                        from = period.from?.toApi(),
                        to = period.to?.toApi(),
                        limit = limit,
                        block = it.headers,
                    )
                }.value
        return report.items.map {
            FailedItem(
                templateId = it.templateId.toString(),
                templateName = it.templateName,
                itemKey = it.itemKey,
                itemLabel = it.itemLabel,
                ok = it.okCount,
                notOk = it.notOkCount,
                notApplicable = it.notApplicableCount,
                evaluated = it.evaluatedCount,
                failureRate = rateOf(it.failureRate) ?: throw unreadableRate(),
            )
        }
    }

    /** Uma página do histórico da UH, da mais recente à mais antiga; `nextCursor` em branco é o fim. */
    suspend fun locationHistory(
        roomId: String,
        period: ReportPeriod,
        cursor: String?,
        limit: Int = HISTORY_LIMIT,
    ): Page<LocationHistoryEntry> {
        val subjectId = Uuid.parseOrNull(roomId) ?: throw IllegalArgumentException("id inválido")
        validate(period)
        val page =
            executor
                .execute {
                    checklists.getChecklistLocationHistory(
                        subjectType = ROOM_SUBJECT_TYPE,
                        subjectId = subjectId,
                        from = period.from?.toApi(),
                        to = period.to?.toApi(),
                        cursor = cursor,
                        limit = limit,
                        block = it.headers,
                    )
                }.value
        val entries =
            page.items.map {
                LocationHistoryEntry(
                    executionId = it.executionId.toString(),
                    templateName = it.templateName,
                    status = ExecutionStatus.valueOf(it.status.name),
                    executorId = (it.executorId as? Option.Some)?.value?.toString(),
                    referenceAt = it.referenceAt,
                    ok = it.okCount,
                    notOk = it.notOkCount,
                    notApplicable = it.notApplicableCount,
                    evaluated = it.evaluatedCount,
                    rate = rateOf((it.complianceRate as? Option.Some)?.value),
                )
            }
        return Page(entries, (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() })
    }

    private fun validate(period: ReportPeriod) {
        val from = period.from
        val to = period.to
        if (from != null && to != null && to.value.isBefore(from.value)) {
            throw LocalValidationException("período invertido")
        }
    }
}

/** O texto decimal das taxas no contrato: até 3 dígitos inteiros e até 4 casas, sem expoente nem sinal de mais. */
private val RATE_TEXT = Regex("""^-?\d{1,3}(\.\d{1,4})?$""")

private fun rateOf(text: String?): BigDecimal? {
    if (text == null) return null
    if (!RATE_TEXT.matches(text)) throw unreadableRate()
    return text.toBigDecimal()
}

/** A taxa fora do contrato, sem o valor na mensagem. */
private fun unreadableRate() =
    ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("taxa ilegível")))

private fun rateOf(option: Option<String?>): BigDecimal? = rateOf((option as? Option.Some)?.value)
