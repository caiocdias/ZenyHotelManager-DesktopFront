package com.zeny.desktop.app.endofday

import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.EndOfDayPending
import com.zeny.desktop.core.facade.EndOfDayRun
import com.zeny.desktop.core.facade.RunIssue
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import kotlinx.coroutines.flow.Flow
import java.time.ZoneId

/**
 * O que a área "Fechamento do dia" usa do servidor: as pendências antes de fechar (`reporting.pending.read`), as
 * execuções com as etapas e as pendências delas (`endofday.runs.read`), o dia do hotel (a data operacional e o fuso;
 * o fuso nulo quando o servidor não manda um válido) e o stream de tempo real. Os erros vêm como `ApiError`.
 */
interface EndOfDaySource {
    suspend fun pending(): EndOfDayPending

    suspend fun hotelZone(): ZoneId?

    /** Uma página das execuções, da data operacional mais nova para a mais antiga. */
    suspend fun runs(
        cursor: String?,
        limit: Int,
    ): Page<EndOfDayRun>

    suspend fun run(id: String): EndOfDayRun

    /** Uma página das pendências da execução [runId], da mais antiga para a mais nova. */
    suspend fun issues(
        runId: String,
        cursor: String?,
        limit: Int,
    ): Page<RunIssue>

    suspend fun businessDay(): BusinessDay

    fun events(topics: Set<String>): Flow<RealtimeEvent>
}
