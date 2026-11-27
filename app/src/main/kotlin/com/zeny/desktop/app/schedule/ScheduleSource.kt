package com.zeny.desktop.app.schedule

import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.Department
import com.zeny.desktop.core.facade.ScheduleEntry
import com.zeny.desktop.core.types.BusinessDate

/**
 * O que a área "Escala" usa do servidor: a escala de uma data (`staff.schedule.read`; com escopo `OWN`, o servidor
 * devolve só as do colaborador vinculado), os setores (`staff.employees.read`) e o dia do hotel. Os erros vêm como
 * `ApiError`.
 */
interface ScheduleSource {
    suspend fun scheduleOf(date: BusinessDate): List<ScheduleEntry>

    suspend fun departments(): List<Department>

    suspend fun businessDay(): BusinessDay
}
