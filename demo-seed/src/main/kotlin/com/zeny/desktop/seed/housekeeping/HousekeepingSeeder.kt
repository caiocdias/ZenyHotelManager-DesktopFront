package com.zeny.desktop.seed.housekeeping

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.booking.BookingGateway
import com.zeny.desktop.seed.config.SeededConfig
import com.zeny.desktop.seed.data.DemoData
import com.zeny.desktop.seed.data.SeedReport
import java.time.LocalDate

private const val ALREADY_EXISTS = "HOUSEKEEPING_TASK_ALREADY_EXISTS"
private const val CHECKOUT_KEY = "CHECKOUT"
private const val CONFIRMED = "CONFIRMED"
private const val VACANT_TASKS = 2
private const val DEMO_NOTES = "Avulsa de demonstração"
private const val NO_ACTIVE_TYPE =
    "nenhum tipo de limpeza ativo; as tarefas avulsas da demonstração não foram criadas."
private const val NO_ALLOCATED_ARRIVAL = "sem chegada alocada do seed na data; a terceira avulsa foi para uma UH vaga."

/**
 * O tipo de limpeza de saída da demo: o ativo de chave `CHECKOUT` ou, na falta, o primeiro ativo; sem nenhum ativo,
 * `null`. As avulsas do seed e os modelos de checklist de limpeza e de inspeção usam o mesmo tipo.
 */
fun checkoutTypeOf(types: List<CleaningTypeFound>): String? {
    val active = types.filter { it.active }
    return (active.firstOrNull { it.key == CHECKOUT_KEY } ?: active.firstOrNull())?.id
}

/** Um tipo de limpeza do servidor: o id, a chave da carga inicial (nula nos criados à mão) e se está ativo. */
data class CleaningTypeFound(
    val id: String,
    val key: String?,
    val active: Boolean,
)

/** Uma tarefa avulsa da demo numa UH, na [date], com as observações fixas da demo ([notes], sem dado de hóspede). */
data class AdHocTaskSpec(
    val roomId: String,
    val cleaningTypeId: String,
    val date: LocalDate,
    val notes: String?,
)

/** O que o seed das tarefas de governança precisa do servidor; o adaptador fica sobre `seed.core.housekeeping`. */
interface HousekeepingGateway {
    /** Todos os tipos de limpeza, na ordem do servidor. */
    suspend fun cleaningTypes(): List<CleaningTypeFound>

    /** As UHs que já têm avulsa (`AD_HOC`) do tipo [cleaningTypeId] na [date], de qualquer status. */
    suspend fun adHocRooms(
        date: LocalDate,
        cleaningTypeId: String,
    ): Set<String>

    /** Pede a avulsa; a recusa vem como `ApiError` (`409 HOUSEKEEPING_TASK_ALREADY_EXISTS`: já existe). */
    suspend fun request(task: AdHocTaskSpec)
}

/**
 * Semeia, com a sessão do administrador e depois das reservas (o `arrivalExpected` da tarefa é o retrato do momento
 * da criação), 3 tarefas avulsas na data operacional: 2 em UHs vagas (sem reserva do seed e fora de OOO; a primeira
 * com as observações da demo) e 1 na UH de uma chegada do seed ainda `CONFIRMED` e alocada na UH do catálogo (a
 * primeira, na ordem do catálogo). Sem essa chegada, a terceira vai para outra UH vaga, com aviso. Uma UH-alvo que já
 * tem a avulsa do seed na data vem antes da regra, para a escolha não mudar com o estado da reserva. O tipo é o ativo
 * de chave `CHECKOUT` ou, na falta, o primeiro ativo; sem nenhum ativo, só avisa. O `409
 * HOUSEKEEPING_TASK_ALREADY_EXISTS` (mesmo local, data e tipo) conta como já existe: repetir não cria nada.
 */
class HousekeepingSeeder(
    private val gateway: HousekeepingGateway,
    private val bookings: BookingGateway,
    private val report: SeedReport,
) {
    suspend fun seed(
        data: DemoData,
        config: SeededConfig,
        today: LocalDate,
    ) {
        val type = cleaningType()
        if (type == null) {
            report.warn(NO_ACTIVE_TYPE)
            return
        }
        val reserved = data.reservations.mapNotNull { it.roomNumber }.toSet()
        val vacant =
            data.rooms
                .filter { !it.outOfOrder && it.number !in reserved }
                .mapNotNull { config.roomIds[it.number] }
        val third = thirdRoom(data, config, vacant.getOrNull(VACANT_TASKS), today, type)
        val rooms = vacant.take(VACANT_TASKS) + listOfNotNull(third)
        var created = 0
        var kept = 0
        rooms.forEachIndexed { index, roomId ->
            val notes = DEMO_NOTES.takeIf { index == 0 }
            if (request(AdHocTaskSpec(roomId, type, today, notes))) created++ else kept++
        }
        report.housekeepingTasks(created, kept)
    }

    private suspend fun cleaningType(): String? = checkoutTypeOf(gateway.cleaningTypes())

    /**
     * A UH da terceira avulsa. Primeiro a UH-alvo (as das chegadas do catálogo, depois a vaga de reserva [fallback])
     * que já tem a avulsa do seed na data: repetir depois do check-in da chegada não cria outra noutra UH. Sem ela, a
     * da chegada do seed ainda alocada; sem chegada, a [fallback], com aviso.
     */
    private suspend fun thirdRoom(
        data: DemoData,
        config: SeededConfig,
        fallback: String?,
        today: LocalDate,
        type: String,
    ): String? {
        val targets = arrivalSpecs(data).mapNotNull { config.roomIds[it.roomNumber] } + listOfNotNull(fallback)
        val existing = gateway.adHocRooms(today, type)
        return targets.firstOrNull { it in existing }
            ?: allocatedArrival(data, config)
            ?: fallback.also { report.warn(NO_ALLOCATED_ARRIVAL) }
    }

    private fun arrivalSpecs(data: DemoData) = data.reservations.filter { !it.checkIn && it.roomNumber != null }

    /** A UH da primeira chegada do seed (sem check-in no catálogo) que segue `CONFIRMED` e alocada nela. */
    private suspend fun allocatedArrival(
        data: DemoData,
        config: SeededConfig,
    ): String? =
        arrivalSpecs(data)
            .firstNotNullOfOrNull { spec ->
                val roomId = config.roomIds[spec.roomNumber]
                val found = bookings.findReservation(spec.externalId)
                roomId.takeIf { found?.status == CONFIRMED && found.roomId == roomId }
            }

    /** `true` se criou; `false` se já existia. */
    private suspend fun request(task: AdHocTaskSpec): Boolean =
        try {
            gateway.request(task)
            true
        } catch (e: ApiError.Problem) {
            if (e.code != ALREADY_EXISTS) throw e
            false
        }
}
