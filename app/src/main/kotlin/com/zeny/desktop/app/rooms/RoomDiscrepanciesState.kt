package com.zeny.desktop.app.rooms

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.sdk.model.RoomDiscrepancyResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse.Occupancy
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * Uma UH em divergência como a aba a mostra: o que a recepção diz e o que a governança encontrou (ocupação e número
 * de hóspedes), quem observou, pelo nome, e quando, no fuso do hotel.
 */
data class DiscrepancyLine(
    val roomId: String,
    val number: String,
    val kind: String,
    val frontDesk: String,
    val observed: String,
    val author: String,
    val at: String,
) {
    override fun toString(): String = "DiscrepancyLine(roomId=$roomId)"
}

/**
 * A aba "Divergências": lê ao nascer (a aba aberta) e em [refresh] ("Atualizar" e "Tentar de novo"); a resposta de
 * uma leitura mais velha é descartada. Sem o fuso do hotel, a hora aparece como [NO_TIME]. [close] cancela a leitura
 * em voo.
 */
class RoomDiscrepanciesState(
    private val source: RoomsSource,
    scope: CoroutineScope,
    private val authors: AuthorNames,
) {
    var lines by mutableStateOf<List<DiscrepancyLine>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<ApiError?>(null)
        private set
    private var loaded by mutableStateOf(false)
    private var generation = 0

    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    /** A leitura chegou e não há divergência. */
    val empty: Boolean
        get() = loaded && !loading && error == null && lines.isEmpty()

    init {
        refresh()
    }

    fun refresh() {
        val mine = ++generation
        loading = true
        error = null
        ownScope.launch {
            try {
                val read = source.discrepancies()
                val zone = hotelZone()
                val shown = read.map { line(it, zone) }
                if (mine != generation) return@launch
                lines = shown
                loaded = true
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine != generation) return@launch
                error = e as? ApiError ?: ApiError.Network(e)
            }
            loading = false
        }
    }

    fun close() {
        jobs.cancel()
    }

    override fun toString(): String = "RoomDiscrepanciesState(lines=${lines.size}, loading=$loading)"

    private suspend fun line(
        item: RoomDiscrepancyResponse,
        zone: ZoneId?,
    ) = DiscrepancyLine(
        roomId = item.roomId.toString(),
        number = item.number,
        kind = discrepancyKindLabel(item.kind),
        frontDesk = occupancyText(item.frontDeskOccupancy.occupancy(), item.frontDeskGuestCount),
        observed = occupancyText(item.observedOccupancy.occupancy(), item.observedGuestCount),
        author = authors.authorOf(item.observedBy.toString()),
        at = ReceptionText.instant(item.observedAt, zone) ?: NO_TIME,
    )

    private suspend fun hotelZone(): ZoneId? =
        try {
            source.businessDay().zone
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }
}

/** "Vaga", ou "Ocupada" com o número de hóspedes quando contado ("Ocupada, 2 hóspedes"). */
private fun occupancyText(
    occupancy: Occupancy,
    guests: Option<Int?>,
): String {
    val label = occupancyLabel(occupancy)
    val count = (guests as? Option.Some)?.value ?: return label
    return "$label, $count ${if (count == 1) "hóspede" else "hóspedes"}"
}

private fun RoomDiscrepancyResponse.FrontDeskOccupancy.occupancy(): Occupancy =
    when (this) {
        RoomDiscrepancyResponse.FrontDeskOccupancy.VACANT -> Occupancy.VACANT
        RoomDiscrepancyResponse.FrontDeskOccupancy.OCCUPIED -> Occupancy.OCCUPIED
    }

private fun RoomDiscrepancyResponse.ObservedOccupancy.occupancy(): Occupancy =
    when (this) {
        RoomDiscrepancyResponse.ObservedOccupancy.VACANT -> Occupancy.VACANT
        RoomDiscrepancyResponse.ObservedOccupancy.OCCUPIED -> Occupancy.OCCUPIED
    }
