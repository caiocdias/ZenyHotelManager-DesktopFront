package com.zeny.desktop.app.maintenance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.housekeeping.RequestOption
import com.zeny.desktop.core.facade.CommonArea
import com.zeny.desktop.core.facade.Employee
import com.zeny.desktop.sdk.model.WorkOrderResponse
import de.quati.kotlin.util.Option
import java.text.Collator
import java.time.ZoneId
import java.util.Locale

private val PT_BR = Locale.forLanguageTag("pt-BR")

internal fun WorkOrderResponse.roomIdText(): String? = (roomId as? Option.Some)?.value?.toString()

internal fun WorkOrderResponse.areaIdText(): String? = (areaId as? Option.Some)?.value?.toString()

internal fun WorkOrderResponse.assigneeIdText(): String? = (assigneeEmployeeId as? Option.Some)?.value?.toString()

/**
 * Os nomes que a lista e o detalhe mostram no lugar dos ids: os números das UHs, as áreas comuns e os colaboradores,
 * cada um lido com a sua permissão e **independente** dos outros (`null` até a leitura chegar, ou para sempre se a
 * permissão falta ou a leitura falhou). Sem o nome, o rótulo é "—", nunca o id. Os nomes de pessoa ficam fora do
 * `toString`. O fuso do hotel serve aos instantes e ao prazo digitado.
 */
class WorkOrderLabels {
    var roomNumbers by mutableStateOf<Map<String, String>?>(null)
    var areas by mutableStateOf<List<CommonArea>?>(null)
    var employees by mutableStateOf<List<Employee>?>(null)
    var zone by mutableStateOf<ZoneId?>(null)

    /** As UHs pelo número, para escolher; vazio sem a leitura. */
    val roomOptions: List<RequestOption>
        get() =
            roomNumbers
                .orEmpty()
                .entries
                .sortedWith(compareBy({ it.value.length }, { it.value }))
                .map { RequestOption(it.key, "${MaintenanceText.ROOM} ${it.value}") }

    /** As áreas ativas pelo nome; vazio sem a leitura. */
    val areaOptions: List<RequestOption>
        get() {
            val collator = Collator.getInstance(PT_BR)
            return areas
                .orEmpty()
                .filter { it.active }
                .map { RequestOption(it.id, it.name) }
                .sortedWith(compareBy(collator) { it.label })
        }

    /** Os colaboradores pelo nome; vazio sem a leitura. */
    val employeeOptions: List<RequestOption>
        get() {
            val collator = Collator.getInstance(PT_BR)
            return employees
                .orEmpty()
                .map { RequestOption(it.id, it.name) }
                .sortedWith(compareBy(collator) { it.label })
        }

    /** O número da UH da ordem, ou `null` sem UH ou sem a leitura dos números. */
    fun roomNumber(order: WorkOrderResponse): String? = order.roomIdText()?.let { roomNumbers?.get(it) }

    /** "UH 101", o nome da área, ou "—" (a UH ou a área sem nome lido: "UH —", "Área —"; sem local: "—"). */
    fun location(order: WorkOrderResponse): String {
        val room = order.roomIdText()
        val area = order.areaIdText()
        return when {
            room != null -> {
                "${MaintenanceText.ROOM} ${roomNumbers?.get(room) ?: MaintenanceText.NO_LABEL}"
            }

            area != null -> {
                areas?.firstOrNull { it.id == area }?.name ?: "${MaintenanceText.AREA} ${MaintenanceText.NO_LABEL}"
            }

            else -> {
                MaintenanceText.NO_LABEL
            }
        }
    }

    /** O responsável pelo nome; sem responsável, "Sem responsável"; sem o nome lido, "—". */
    fun assignee(order: WorkOrderResponse): String {
        val id = order.assigneeIdText() ?: return MaintenanceText.NO_ASSIGNEE
        return employees?.firstOrNull { it.id == id }?.name ?: MaintenanceText.NO_LABEL
    }

    override fun toString(): String = "WorkOrderLabels(rooms=${roomNumbers?.size}, areas=${areas?.size})"
}
