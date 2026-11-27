package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.client.HousekeepingApi
import com.zeny.desktop.sdk.model.AssignmentAdjustRequest
import com.zeny.desktop.sdk.model.AssignmentItemRequest
import com.zeny.desktop.sdk.model.AssignmentPlanResponse
import com.zeny.desktop.sdk.model.AssignmentSuggestRequest
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

private const val NOT_FOUND = 404
private const val PLAN_NOT_FOUND = "ASSIGNMENT_PLAN_NOT_FOUND"
private const val NOT_ASSIGNABLE = "ASSIGNMENT_TASK_NOT_ASSIGNABLE"

/** As posições que o contrato aceita no ajuste. */
private val POSITIONS = 1..1000

/** A versão no `ETag` forte do servidor: `"7"`. */
private val PLAN_VERSION_TAG = Regex("^\"(\\d{1,19})\"$")

/**
 * O plano do dia de uma [date]: as tarefas de cada camareira por posição ([items]) e as que estão no plano sem
 * camareira ([unassigned], na ordem do servidor). [status] é extensível (`DRAFT`, `PUBLISHED`); [version] é a do
 * `ETag`, que toda escrita devolve no `If-Match`.
 */
data class AssignmentPlan(
    val id: String,
    val date: BusinessDate,
    val status: String,
    val items: List<PlanItem>,
    val unassigned: List<String>,
    val version: Long,
)

/** A tarefa [taskId] com a camareira [employeeId], na [position] dela. */
data class PlanItem(
    val taskId: String,
    val employeeId: String,
    val position: Int,
)

/** Uma mudança do plano: o `PATCH` leva só ela. */
sealed interface PlanChange {
    /** Leva a tarefa (do plano ou de fora dele) à camareira [employeeId] (nula: sem camareira), na [position]. */
    data class Move(
        val taskId: String,
        val employeeId: String?,
        val position: Int,
    ) : PlanChange

    /** Tira a tarefa do plano (diferente de deixá-la sem camareira). */
    data class Remove(
        val taskId: String,
    ) : PlanChange
}

/** Uma camareira que a publicação não avisou, com o motivo extensível ([reason]: `NO_USER`, `NOT_DELIVERED`). */
data class NotNotified(
    val employeeId: String,
    val reason: String,
)

/** A publicação do plano: o [status] e a [version] novos, quantas camareiras foram avisadas e as não avisadas. */
data class PlanPublication(
    val id: String,
    val date: BusinessDate,
    val status: String,
    val version: Long,
    val notified: Int,
    val notNotified: List<NotNotified>,
)

/**
 * O plano do dia: a leitura (`housekeeping.tasks.read`) e a sugestão, o ajuste e a publicação
 * (`housekeeping.assignments.manage`), todos com o `If-Match` da versão lida (a sugestão só com o plano existente).
 * `412` sobe como `ApiError.PreconditionFailed`; o `428` (sem `If-Match` com o plano já criado), como o `Problem`. Ids
 * que não são UUID e posição fora de 1–1000 lançam [LocalValidationException] antes da rede, sem o valor na mensagem;
 * datas ilegíveis e o `ETag` sem versão na resposta são `IncompatibleResponse`.
 */
class HousekeepingPlanFacade internal constructor(
    private val housekeeping: HousekeepingApi,
    private val executor: ApiExecutor,
) {
    /** O plano de [date] com a versão do `ETag`; sem plano (`404 ASSIGNMENT_PLAN_NOT_FOUND`), `null`. */
    suspend fun plan(date: BusinessDate): AssignmentPlan? =
        try {
            planOf(executor.execute { housekeeping.getAssignmentPlan(date.toApi(), it.headers) })
        } catch (e: ApiError.Problem) {
            if (e.status == NOT_FOUND && e.code == PLAN_NOT_FOUND) null else throw e
        }

    /**
     * Refaz o rascunho de [date] (cria o plano se não há) para todas as camareiras escaladas: sem `employeeIds`, de
     * propósito. O `If-Match` vai só com a [version] do plano existente.
     */
    suspend fun suggest(
        date: BusinessDate,
        version: Long?,
    ): AssignmentPlan =
        planOf(
            executor.execute {
                housekeeping.suggestAssignmentPlan(
                    date = date.toApi(),
                    ifMatch = version?.let(::tagOf),
                    assignmentSuggestRequest = AssignmentSuggestRequest(),
                    block = it.headers,
                )
            },
        )

    /** Manda só a [change], pelo `PATCH` do contrato, com o `If-Match` da [version]; o plano volta a `DRAFT`. */
    suspend fun adjust(
        date: BusinessDate,
        version: Long,
        change: PlanChange,
    ): AssignmentPlan {
        val body = bodyOf(change)
        return planOf(
            executor.execute {
                housekeeping.adjustAssignmentPlan(date.toApi(), tagOf(version), body, it.headers)
            },
        )
    }

    /** Publica o plano de [date] com o `If-Match` da [version]: as tarefas ficam com a camareira e a posição. */
    suspend fun publish(
        date: BusinessDate,
        version: Long,
    ): PlanPublication {
        val published =
            executor.execute { housekeeping.publishAssignmentPlan(date.toApi(), tagOf(version), it.headers) }.value
        return PlanPublication(
            id = published.id.toString(),
            date = planDateOf(published.date),
            status = published.status,
            version = published.version,
            notified = published.notified,
            notNotified = published.notNotified.map { NotNotified(it.employeeId.toString(), it.reason) },
        )
    }

    private fun planOf(response: ApiResponse<AssignmentPlanResponse>): AssignmentPlan {
        val version =
            response.etag
                ?.let { PLAN_VERSION_TAG.matchEntire(it.trim()) }
                ?.groupValues
                ?.get(1)
                ?.toLongOrNull()
                ?: throw planUnreadable("sem a versão no ETag")
        val plan = response.value
        return AssignmentPlan(
            id = plan.id.toString(),
            date = planDateOf(plan.date),
            status = plan.status,
            items = plan.items.map { PlanItem(it.taskId.toString(), it.employeeId.toString(), it.position) },
            unassigned = plan.unassigned.map { it.toString() },
            version = version,
        )
    }
}

/**
 * Os ids das tarefas que a publicação recusou com `422 ASSIGNMENT_TASK_NOT_ASSIGNABLE` (em `errors[].field`), na
 * ordem do servidor; outro erro, ou campo que não é UUID, fica fora.
 */
fun notAssignableTaskIds(error: ApiError): List<String> =
    (error as? ApiError.Problem)
        ?.takeIf { it.code == NOT_ASSIGNABLE }
        ?.fieldErrors
        ?.mapNotNull { Uuid.parseOrNull(it.field)?.toString() }
        .orEmpty()

private fun bodyOf(change: PlanChange): AssignmentAdjustRequest =
    when (change) {
        is PlanChange.Move -> {
            if (change.position !in POSITIONS) throw LocalValidationException("posição fora de 1 a 1000")
            val item =
                AssignmentItemRequest(
                    employeeId = Option.Some(change.employeeId?.let { planIdOf(it, "camareira") }),
                    position = Option.Some(change.position),
                    taskId = planIdOf(change.taskId, "tarefa"),
                )
            AssignmentAdjustRequest(items = Option.Some(listOf(item)))
        }

        is PlanChange.Remove -> {
            AssignmentAdjustRequest(remove = Option.Some(listOf(planIdOf(change.taskId, "tarefa"))))
        }
    }

private fun tagOf(version: Long): String = "\"$version\""

/** Um id da mudança (vem da tela): fora de UUID é recusa local, sem o valor na mensagem. */
private fun planIdOf(
    id: String,
    what: String,
): Uuid = Uuid.parseOrNull(id) ?: throw LocalValidationException("id de $what inválido")

private fun planDateOf(text: String): BusinessDate =
    try {
        BusinessDate.parse(text)
    } catch (_: IllegalArgumentException) {
        throw planUnreadable("data ilegível")
    }

/** Fora do contrato, sem o valor na mensagem. */
private fun planUnreadable(what: String) =
    ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException(what)))
