package com.zeny.desktop.app.endofday

import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.EndOfDayPending
import com.zeny.desktop.core.facade.EndOfDayRun
import com.zeny.desktop.core.facade.ExportFile
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.core.facade.RunIssue
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.flow.Flow
import java.time.ZoneId

/**
 * O que a área "Fechamento do dia" usa do servidor: as pendências antes de fechar (`reporting.pending.read`), as
 * execuções com as etapas e as pendências delas (`endofday.runs.read`), o dia do hotel (a data operacional e o fuso;
 * o fuso nulo quando o servidor não manda um válido), o stream de tempo real e as duas escritas
 * (`endofday.runs.execute` ou a aprovação de um superior): o disparo e a retomada. Os erros vêm como `ApiError`.
 */
interface EndOfDaySource {
    suspend fun pending(): EndOfDayPending

    suspend fun hotelZone(): ZoneId?

    /** As pendências do fechamento exportadas no [format] (`reporting.pending.read`), com os bytes do servidor. */
    suspend fun exportPending(format: ExportFormat): ExportFile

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

    /** Dispara o fechamento da [date] confirmada, com a chave da [intent]; a resposta traz a execução como estiver. */
    fun start(
        date: BusinessDate,
        intent: Intent,
    ): ApprovableAction<EndOfDayRun>

    /** Retoma a execução [id] que falhou, com a chave da [intent]; a resposta traz a execução como estiver. */
    fun resume(
        id: String,
        intent: Intent,
    ): ApprovableAction<EndOfDayRun>
}
