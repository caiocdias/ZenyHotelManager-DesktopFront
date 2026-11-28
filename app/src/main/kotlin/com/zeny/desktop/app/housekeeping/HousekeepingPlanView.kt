package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.facade.AssignmentPlan
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.facade.PlanPublication
import com.zeny.desktop.core.types.BusinessDate

private const val PENDING = "PENDING"

/**
 * Uma tarefa no plano, com o [index] dela entre as linhas do plano (as das camareiras, na ordem da tela, depois as
 * "Sem camareira"; as de "Fora do plano" contam à parte) e os textos: local, "De dd/MM" ([from], nulo na tarefa da
 * data), situação, tipo de limpeza, créditos e "Chegada prevista". A que sumiu ([unavailable]) só tem o local "Tarefa
 * indisponível". [refusal] é a recusa da publicação que caiu nela. O local fica fora do `toString`.
 */
data class PlanTaskLine(
    val index: Int,
    val taskId: String,
    val location: String,
    val from: String?,
    val status: String?,
    val cleaningType: String?,
    val credits: String?,
    val arrival: String?,
    val unavailable: Boolean,
    val refusal: String?,
) {
    override fun toString(): String = "PlanTaskLine(index=$index, taskId=$taskId, unavailable=$unavailable)"
}

/** Uma camareira do plano ([scheduled] quando está na escala; senão o nome é "Camareira"). Nome fora do `toString`. */
data class PlanHousekeeper(
    val employeeId: String,
    val name: String,
    val scheduled: Boolean,
    val tasks: List<PlanTaskLine>,
) {
    override fun toString(): String =
        "PlanHousekeeper(employeeId=$employeeId, scheduled=$scheduled, tasks=${tasks.size})"
}

/**
 * O plano da [date] como a tela o mostra: sem plano ([exists] falso), só o aviso com "Sugerir"; com ele, a situação
 * ([status]), as camareiras (as escaladas na ordem da escala, depois as do plano fora dela), "Sem camareira" na ordem
 * do plano e "Fora do plano" (as `PENDING` da data que não estão nele, na ordem da lista).
 */
data class PlanView(
    val date: BusinessDate,
    val exists: Boolean,
    val status: String?,
    val housekeepers: List<PlanHousekeeper>,
    val unassigned: List<PlanTaskLine>,
    val outside: List<PlanTaskLine>,
) {
    /** Todas as linhas do plano, na ordem do [PlanTaskLine.index]. */
    val lines: List<PlanTaskLine>
        get() = housekeepers.flatMap { it.tasks } + unassigned

    override fun toString(): String =
        "PlanView(date=${date.toApi()}, exists=$exists, housekeepers=${housekeepers.size}, " +
            "unassigned=${unassigned.size}, outside=${outside.size})"
}

/** A publicação: "N camareiras avisadas" e uma linha por não avisada, com o motivo; os nomes, fora do `toString`. */
data class PublicationView(
    val notified: String,
    val notNotified: List<String>,
) {
    override fun toString(): String = "PublicationView(notNotified=${notNotified.size})"
}

/** Os textos de uma tarefa: o local e o tipo de limpeza, com os nomes que a sessão lê. */
internal interface TaskLabels {
    fun location(task: HousekeepingTask): String

    fun cleaningType(task: HousekeepingTask): String
}

/**
 * O que o plano da data junta: o [plan] (nulo: sem plano), as tarefas da lista da data ([listed], na ordem do
 * servidor), as de outra data lidas por id ([carried]), as que sumiram ([gone]), as camareiras da escala
 * ([housekeepers]; nulas sem acesso) e as tarefas recusadas na publicação ([refused] → mensagem).
 */
@Suppress("LongParameterList") // o que uma leitura do plano junta, cada parte de uma leitura da porta
internal class PlanInputs(
    val date: BusinessDate,
    val plan: AssignmentPlan?,
    val listed: List<HousekeepingTask>,
    val carried: Map<String, HousekeepingTask>,
    val gone: Set<String>,
    val housekeepers: List<Housekeeper>?,
    val refused: Map<String, String>,
)

/** Monta o [PlanView] das [inputs], com os textos de [labels]. */
internal fun planViewOf(
    inputs: PlanInputs,
    labels: TaskLabels,
): PlanView {
    val plan = inputs.plan ?: return PlanView(inputs.date, false, null, emptyList(), emptyList(), emptyList())
    val known = inputs.listed.associateBy { it.id } + inputs.carried
    var index = 0
    val lineOf = { taskId: String -> taskLineOf(index++, taskId, known[taskId], inputs, labels) }
    val scheduled = inputs.housekeepers.orEmpty()
    val scheduledIds = scheduled.map { it.employeeId }.toSet()
    val offSchedule =
        plan.items
            .map { it.employeeId }
            .distinct()
            .filter { it !in scheduledIds }
    val groups =
        scheduled.map { Triple(it.employeeId, it.name, true) } +
            offSchedule.map { Triple(it, HousekeepingText.HOUSEKEEPER, false) }
    val housekeepers =
        groups.map { (employeeId, name, isScheduled) ->
            val tasks = plan.items.filter { it.employeeId == employeeId }.sortedBy { it.position }
            PlanHousekeeper(employeeId, name, isScheduled, tasks.map { lineOf(it.taskId) })
        }
    val unassigned = plan.unassigned.map(lineOf)
    val inPlan = plan.items.map { it.taskId }.toSet() + plan.unassigned
    index = 0
    val outside = inputs.listed.filter { it.status == PENDING && it.id !in inPlan }.map { lineOf(it.id) }
    return PlanView(
        inputs.date,
        true,
        HousekeepingText.planStatus(plan.status),
        housekeepers,
        unassigned,
        outside,
    )
}

private fun taskLineOf(
    index: Int,
    taskId: String,
    task: HousekeepingTask?,
    inputs: PlanInputs,
    labels: TaskLabels,
): PlanTaskLine {
    val refusal = inputs.refused[taskId]
    if (task == null) {
        return PlanTaskLine(
            index,
            taskId,
            HousekeepingText.TASK_UNAVAILABLE,
            null,
            null,
            null,
            null,
            null,
            true,
            refusal,
        )
    }
    return PlanTaskLine(
        index = index,
        taskId = taskId,
        location = labels.location(task),
        from = task.date.takeIf { it != inputs.date }?.let(HousekeepingText::from),
        status = HousekeepingText.status(task.status),
        cleaningType = labels.cleaningType(task),
        credits = HousekeepingText.credits(task.credits),
        arrival = HousekeepingText.ARRIVAL.takeIf { task.arrivalExpected },
        unavailable = false,
        refusal = refusal,
    )
}

/** A publicação com os nomes das [housekeepers] escaladas (fora delas, "Camareira"). */
internal fun publicationViewOf(
    publication: PlanPublication,
    housekeepers: List<Housekeeper>?,
): PublicationView {
    val names = housekeepers.orEmpty().associate { it.employeeId to it.name }
    return PublicationView(
        HousekeepingText.notified(publication.notified),
        publication.notNotified.map {
            "${names[it.employeeId] ?: HousekeepingText.HOUSEKEEPER}: ${HousekeepingText.notNotifiedReason(it.reason)}"
        },
    )
}
