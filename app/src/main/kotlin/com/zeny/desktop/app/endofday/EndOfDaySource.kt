package com.zeny.desktop.app.endofday

import com.zeny.desktop.core.facade.EndOfDayPending
import java.time.ZoneId

/**
 * O que a área "Fechamento do dia" usa do servidor: as pendências antes de fechar (`reporting.pending.read`) e o fuso
 * do hotel (nulo quando o servidor não manda um fuso válido). Os erros vêm como `ApiError`.
 */
interface EndOfDaySource {
    suspend fun pending(): EndOfDayPending

    suspend fun hotelZone(): ZoneId?
}
