package com.zeny.desktop.app.maintenance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.temporal.ChronoUnit

private const val MAX_PERIOD_DAYS = 365L

/**
 * O bloqueio da UH pela ordem (só com `maintenance.workorders.manage`): o tipo (fora de ordem ou fora de serviço) e o
 * período, que começa na data operacional do hotel. [offered] diz se o botão aparece (ordem de UH, de situação viva);
 * o servidor decide o resto, e a ordem de área volta como `WORK_ORDER_NOT_ROOM` no aviso do detalhe. [summary] confirma
 * a UH, o tipo e o período antes de mandar. O fora de ordem pode pedir aprovação, pelo [approve] (a repetição leva o
 * token e a mesma versão); cancelada a aprovação, nada muda e o formulário fica. A escrita vai pela trava do
 * [WorkOrderDetailState]: o sucesso fecha o formulário; o `412` relê e mantém o que foi digitado.
 */
class WorkOrderBlockState internal constructor(
    private val detail: WorkOrderDetailState,
    private val source: MaintenanceSource,
    private val labels: WorkOrderLabels,
    private val approve: ApproveWorkOrder,
    private val scope: CoroutineScope,
) {
    private var generation = 0

    var visible by mutableStateOf(false)
        private set
    var kind by mutableStateOf(BlockKind.OUT_OF_ORDER)
    var startsOn by mutableStateOf("")
    var endsOn by mutableStateOf("")
    var error by mutableStateOf<String?>(null)
        private set

    /** "Bloquear UH" aparece: ordem de UH, de situação viva, lida e fora de escrita. */
    val offered: Boolean
        get() {
            val read = detail.version?.order ?: return false
            return live && read.roomIdText() != null
        }

    private val live: Boolean
        get() {
            val read = detail.version?.order ?: return false
            return detail.canManage && !detail.writing && actionsFor(read.status).isNotEmpty()
        }

    /** A pergunta da confirmação: a UH, o tipo e o período digitados. */
    val summary: String
        get() {
            val number = detail.version?.order?.let { labels.roomNumber(it) }
            val kindText = MaintenanceText.blockKind(kind.name)
            return if (number == null) {
                "${MaintenanceText.NO_ROOM_NUMBER} Bloquear como $kindText de $startsOn a $endsOn?"
            } else {
                "Bloquear ${MaintenanceText.ROOM} $number como $kindText de $startsOn a $endsOn?"
            }
        }

    /** Abre com "Fora de ordem" e o período na data operacional do hotel (sem a leitura, os campos ficam vazios). */
    fun open() {
        if (!live) return
        kind = BlockKind.OUT_OF_ORDER
        startsOn = ""
        endsOn = ""
        error = null
        visible = true
        val mine = ++generation
        scope.launch {
            val today =
                try {
                    DateInput.format(source.businessDay().date)
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    return@launch
                }
            if (mine == generation && startsOn.isEmpty() && endsOn.isEmpty()) {
                startsOn = today
                endsOn = today
            }
        }
    }

    fun cancel() {
        if (!detail.writing) visible = false
    }

    /** Confere o período e manda, pela aprovação. */
    fun confirm() {
        if (!visible || detail.writing || detail.version == null) return
        val period = checkedPeriod() ?: return
        val chosen = kind
        detail.send({ approve(source.blockRoom(it, chosen, period.first, period.second))?.value }) { visible = false }
    }

    /** O período digitado, ou `null` com a recusa em [error] (datas legíveis, fim depois do início, até 365 dias). */
    private fun checkedPeriod(): Pair<BusinessDate, BusinessDate>? {
        error = null
        val start = dateOf(startsOn, MaintenanceText.BLOCK_START_REQUIRED)
        val end = if (start == null) null else dateOf(endsOn, MaintenanceText.BLOCK_END_REQUIRED)
        error =
            when {
                start == null || end == null -> error
                end.value.isBefore(start.value) -> MaintenanceText.BLOCK_END_BEFORE_START
                ChronoUnit.DAYS.between(start.value, end.value) + 1 > MAX_PERIOD_DAYS -> MaintenanceText.BLOCK_TOO_LONG
                else -> null
            }
        return if (error == null && start != null && end != null) start to end else null
    }

    override fun toString(): String = "WorkOrderBlockState(visible=$visible, kind=$kind)"

    private fun dateOf(
        text: String,
        required: String,
    ): BusinessDate? =
        when (val parsed = DateInput.parse(text)) {
            InputResult.Empty -> {
                error = required
                null
            }

            is InputResult.Invalid -> {
                error = parsed.message
                null
            }

            is InputResult.Valid -> {
                parsed.value
            }
        }
}
