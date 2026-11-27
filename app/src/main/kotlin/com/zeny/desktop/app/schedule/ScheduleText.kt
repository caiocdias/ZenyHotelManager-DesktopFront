package com.zeny.desktop.app.schedule

import com.zeny.desktop.core.facade.EntryShift
import com.zeny.desktop.core.facade.ScheduleKind
import java.time.format.DateTimeFormatter

private val HOUR = DateTimeFormatter.ofPattern("HH:mm")

/** Os textos de pessoa da escala. */
object ScheduleText {
    const val AREA = "Escala"
    const val UNAVAILABLE = "Escala indisponível nesta conexão."
    const val PREVIOUS = "Dia anterior"
    const val NEXT = "Próximo dia"
    const val TODAY = "Hoje"
    const val DATE = "Data"
    const val NEEDS_DATE = "Informe a data."
    const val DEPARTMENT = "Setor"
    const val ABSENCES = "Ausências"
    const val EMPTY = "Ninguém escalado nesta data."
    const val RETRY = "Tentar de novo"

    /** "<nome> · <início>–<fim>", com "(até o dia seguinte)" no turno que atravessa a meia-noite. */
    fun shiftTitle(shift: EntryShift): String {
        val title = "${shift.name} · ${HOUR.format(shift.start)}–${HOUR.format(shift.end)}"
        return if (shift.crossesMidnight) "$title (até o dia seguinte)" else title
    }

    /** O rótulo do tipo da entrada: a marca da troca ou o tipo da ausência (o turno comum não o mostra). */
    fun kind(kind: ScheduleKind): String =
        when (kind) {
            ScheduleKind.SHIFT -> "Turno"
            ScheduleKind.SWAP -> "Troca"
            ScheduleKind.DAY_OFF -> "Folga"
            ScheduleKind.ABSENCE -> "Falta"
            ScheduleKind.VACATION -> "Férias"
        }
}
