package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.client.HousekeepingApi
import com.zeny.desktop.sdk.model.HousekeepingChecklistAnswerRequest
import com.zeny.desktop.sdk.model.HousekeepingInspectionCompleteRequest
import com.zeny.desktop.sdk.model.HousekeepingInspectionDto
import com.zeny.desktop.sdk.model.HousekeepingInspectionResponse
import com.zeny.desktop.sdk.model.HousekeepingRoomInspectionRequest
import com.zeny.desktop.sdk.model.HousekeepingTaskActionResponse
import com.zeny.desktop.sdk.model.HousekeepingTaskCompleteRequest
import com.zeny.desktop.sdk.model.HousekeepingTaskRefuseRequest
import de.quati.kotlin.util.Option
import de.quati.ogen.client.ktor.HttpResponseTyped
import io.ktor.client.request.HttpRequestBuilder
import kotlin.uuid.Uuid

private const val MIN_GUESTS = 1
private const val MAX_GUESTS = 40
private const val BAD_REQUEST = 400

/** A chave de um item do checklist, como o contrato a aceita nos itens reprovados. */
private val ITEM_KEY = Regex("^[a-z0-9][a-z0-9_-]{0,39}$")

/** O campo posicional de um erro das respostas: `answers[2].quantity`. */
private val ANSWER_FIELD = Regex("""^answers\[\d+]""")

/** O motivo da recusa da limpeza. */
enum class RefusalReason { DO_NOT_DISTURB, GUEST_REFUSED }

/** O resultado da inspeção. */
enum class InspectionResult { APPROVED, REJECTED }

/** O `422 CHECKLIST_REQUIRED_ITEMS_MISSING` da conclusão da tarefa ou da inspeção, com as chaves que faltam. */
class ChecklistItemsMissing(
    val keys: List<String>,
    cause: Throwable? = null,
) : Exception("itens obrigatórios sem resposta", cause)

/**
 * A conclusão da tarefa: as respostas do checklist aberto no início ([answers], nulas numa tarefa sem checklist), a
 * ocupação encontrada (nula: não informada) e as pessoas encontradas (só com [FoundOccupancy.OCCUPIED], de 1 a 40).
 * As respostas ficam fora do `toString`.
 */
data class TaskCompletion(
    val answers: List<ChecklistAnswer>?,
    val foundOccupancy: FoundOccupancy?,
    val foundGuestCount: Int?,
) {
    override fun toString(): String =
        "TaskCompletion(answers=${answers?.size}, foundOccupancy=$foundOccupancy, foundGuestCount=$foundGuestCount)"
}

/**
 * A conclusão da inspeção: o [result], as respostas do checklist da inspeção (nulas sem checklist) e as chaves dos
 * itens reprovados (só na reprovação; na aprovação não vão). As respostas ficam fora do `toString`.
 */
data class InspectionCompletion(
    val result: InspectionResult,
    val answers: List<ChecklistAnswer>?,
    val rejectedItems: List<String>,
) {
    override fun toString(): String =
        "InspectionCompletion(result=$result, answers=${answers?.size}, rejectedItems=$rejectedItems)"
}

/**
 * Uma inspeção de UH: [status] (`IN_PROGRESS`, `COMPLETED`) e [result] (`APPROVED`, `REJECTED`) são extensíveis e
 * chegam como o servidor os manda. [checklistExecutionId] é o checklist da inspeção, quando há modelo.
 */
data class HousekeepingInspection(
    val id: String,
    val taskId: String?,
    val roomId: String,
    val status: String,
    val result: String?,
    val rejectedItems: List<String>,
    val checklistExecutionId: String?,
)

/** A resposta do início e da conclusão da inspeção: a inspeção, a tarefa com a versão nova e se a UH mudou. */
data class InspectionOutcome(
    val inspection: HousekeepingInspection,
    val task: HousekeepingTask,
    val roomChanged: Boolean?,
)

/**
 * A execução (`housekeeping.tasks.execute`) e a inspeção (`housekeeping.inspections.perform`) das tarefas de
 * governança. Toda ação leva `If-Match` com a versão conhecida da tarefa e devolve a tarefa com a versão do `ETag`
 * novo; a resposta não traz as observações nem os itens reprovados — exceto a conclusão da inspeção, que junta à
 * tarefa os itens reprovados da própria inspeção. Nenhuma ação leva `Idempotency-Key` (o contrato não a declara). Os
 * erros sobem como `ApiError`, menos o `422 CHECKLIST_REQUIRED_ITEMS_MISSING` ([ChecklistItemsMissing]) e o `400` das
 * respostas do checklist ([ChecklistAnswersRejected], por item). Id fora de UUID, pessoas fora de 1–40 e chave de item
 * inválida lançam [LocalValidationException] antes da rede, sem o valor na mensagem.
 */
class HousekeepingExecutionFacade internal constructor(
    private val housekeeping: HousekeepingApi,
    private val executor: ApiExecutor,
) {
    suspend fun start(
        id: String,
        version: Long,
    ): HousekeepingTask =
        act(id, version) { uuid, ifMatch, headers -> housekeeping.startHousekeepingTask(uuid, ifMatch, headers) }

    suspend fun pause(
        id: String,
        version: Long,
    ): HousekeepingTask =
        act(id, version) { uuid, ifMatch, headers -> housekeeping.pauseHousekeepingTask(uuid, ifMatch, headers) }

    suspend fun resume(
        id: String,
        version: Long,
    ): HousekeepingTask =
        act(id, version) { uuid, ifMatch, headers -> housekeeping.resumeHousekeepingTask(uuid, ifMatch, headers) }

    suspend fun retry(
        id: String,
        version: Long,
    ): HousekeepingTask =
        act(id, version) { uuid, ifMatch, headers -> housekeeping.retryHousekeepingTask(uuid, ifMatch, headers) }

    suspend fun refuse(
        id: String,
        version: Long,
        reason: RefusalReason,
    ): HousekeepingTask {
        val body = HousekeepingTaskRefuseRequest(HousekeepingTaskRefuseRequest.Reason.fromSerial(reason.name))
        return act(id, version) { uuid, ifMatch, headers ->
            housekeeping.refuseHousekeepingTask(uuid, ifMatch, body, headers)
        }
    }

    /**
     * Conclui a tarefa. `answers` só vai quando dado; a ocupação ausente quando não informada; as pessoas só com
     * [FoundOccupancy.OCCUPIED].
     */
    suspend fun complete(
        id: String,
        version: Long,
        input: TaskCompletion,
    ): HousekeepingTask {
        val count = input.foundGuestCount
        if (count != null) {
            if (input.foundOccupancy != FoundOccupancy.OCCUPIED) {
                throw LocalValidationException("pessoas encontradas só com a UH ocupada")
            }
            if (count !in MIN_GUESTS..MAX_GUESTS) {
                throw LocalValidationException("pessoas encontradas fora do intervalo aceito")
            }
        }
        val answers = input.answers
        val body =
            HousekeepingTaskCompleteRequest(
                answers = answers?.let { Option.Some(it.map(::answerOf)) } ?: Option.Undefined,
                foundOccupancy =
                    optionOf(
                        input.foundOccupancy?.let {
                            HousekeepingTaskCompleteRequest.FoundOccupancy.fromSerial(
                                it.name,
                            )
                        },
                    ),
                foundGuestCount = optionOf(count),
            )
        return checklistErrors(answers) {
            act(id, version) { uuid, ifMatch, headers ->
                housekeeping.completeHousekeepingTask(uuid, ifMatch, body, headers)
            }
        }
    }

    /** Abre a inspeção da tarefa `AWAITING_INSPECTION` (e o checklist dela, com modelo); a versão da tarefa sobe. */
    suspend fun startInspection(
        id: String,
        version: Long,
    ): InspectionOutcome {
        val uuid = idOf(id)
        return outcomeOf(
            executor.execute { housekeeping.startHousekeepingInspection(uuid, ifMatchOf(version), it.headers) },
        )
    }

    /**
     * Conclui a inspeção: `rejectedItems` só na reprovação, e só quando houver. A tarefa devolvida leva os itens
     * reprovados da inspeção, que a resposta da tarefa não traz.
     */
    suspend fun completeInspection(
        id: String,
        version: Long,
        input: InspectionCompletion,
    ): InspectionOutcome {
        val uuid = idOf(id)
        val rejected = input.rejectedItems.takeIf { input.result == InspectionResult.REJECTED }.orEmpty()
        if (rejected.any { !ITEM_KEY.matches(it) }) throw LocalValidationException("chave de item inválida")
        val answers = input.answers
        val body =
            HousekeepingInspectionCompleteRequest(
                result = HousekeepingInspectionCompleteRequest.Result.fromSerial(input.result.name),
                answers = answers?.let { Option.Some(it.map(::answerOf)) } ?: Option.Undefined,
                rejectedItems = if (rejected.isEmpty()) Option.Undefined else Option.Some(rejected),
            )
        val outcome =
            checklistErrors(answers) {
                outcomeOf(
                    executor.execute {
                        housekeeping.completeHousekeepingInspection(uuid, ifMatchOf(version), body, it.headers)
                    },
                )
            }
        return outcome.copy(task = outcome.task.copy(rejectedItems = outcome.inspection.rejectedItems))
    }

    /** A inspeção voluntária de uma UH limpa sem pendência (só aprova). */
    suspend fun inspectRoom(roomId: String): HousekeepingInspection {
        val body = HousekeepingRoomInspectionRequest(idOf(roomId))
        return inspectionOf(executor.execute { housekeeping.inspectRoom(body, it.headers) }.value.inspection)
    }

    private suspend fun act(
        id: String,
        version: Long,
        call: suspend (
            Uuid,
            String,
            HttpRequestBuilder.() -> Unit,
        ) -> HttpResponseTyped<HousekeepingTaskActionResponse>,
    ): HousekeepingTask {
        val uuid = idOf(id)
        val response = executor.execute { call(uuid, ifMatchOf(version), it.headers) }
        return actionTaskOf(response.value, versionOf(response.etag))
    }

    private fun outcomeOf(response: ApiResponse<HousekeepingInspectionResponse>): InspectionOutcome =
        InspectionOutcome(
            inspection = inspectionOf(response.value.inspection),
            task = actionTaskOf(response.value.task, versionOf(response.etag)),
            roomChanged = (response.value.roomChanged as? Option.Some)?.value,
        )
}

private fun ifMatchOf(version: Long) = "\"$version\""

private fun idOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw LocalValidationException("id inválido")

private fun inspectionOf(dto: HousekeepingInspectionDto) =
    HousekeepingInspection(
        id = dto.id.toString(),
        taskId = (dto.taskId as? Option.Some)?.value?.toString(),
        roomId = dto.roomId.toString(),
        status = dto.status,
        result = (dto.result as? Option.Some)?.value,
        rejectedItems = dto.rejectedItems,
        checklistExecutionId = (dto.checklistExecutionId as? Option.Some)?.value?.toString(),
    )

private fun answerOf(answer: ChecklistAnswer) =
    HousekeepingChecklistAnswerRequest(
        itemKey = answer.itemKey,
        check = optionOf(answer.check?.let { HousekeepingChecklistAnswerRequest.Check.fromSerial(it.name) }),
        quantity = optionOf(answer.quantity?.toDouble()),
        number = optionOf(answer.number?.toDouble()),
        text = optionOf(answer.text),
        choice = optionOf(answer.choice),
        choices = optionOf(answer.choices),
        photoFileId =
            optionOf(
                answer.photoFileId?.let {
                    Uuid.parseOrNull(it) ?: throw LocalValidationException("id de foto inválido")
                },
            ),
        note = optionOf(answer.note),
    )

/** O `422` dos obrigatórios vira [ChecklistItemsMissing]; o `400` que aponta as respostas, a recusa por item. */
private suspend fun <T> checklistErrors(
    sent: List<ChecklistAnswer>?,
    block: suspend () -> T,
): T =
    try {
        block()
    } catch (e: ApiError.Problem) {
        val missing = missingItemsOf(e)
        when {
            missing != null -> {
                throw ChecklistItemsMissing(missing, e)
            }

            e.status == BAD_REQUEST && sent != null && e.fieldErrors.any { ANSWER_FIELD.containsMatchIn(it.field) } -> {
                throw answersRejectionOf(e, sent)
            }

            else -> {
                throw e
            }
        }
    }

private fun answersRejectionOf(
    error: ApiError.Problem,
    sent: List<ChecklistAnswer>,
): ChecklistAnswersRejected = rejectionOf(error.fieldErrors, sent)
