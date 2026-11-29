package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.reservations.BookingText
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.BlockPickUpInput
import com.zeny.desktop.core.facade.BlockReservationInput
import com.zeny.desktop.core.facade.RoomingListInput
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.BookingResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val MAX_ROWS = 30
private const val MAX_SPECIAL_REQUESTS = 1000
private const val MAX_CHILD_AGE = 17
private const val MAX_ADULTS = 99

/** Uma reserva do pick-up ou da rooming list: o tipo de UH, as datas, a ocupação, os pedidos e o hóspede opcional. */
class PickUpRow(
    private val locked: () -> Boolean = { false },
) {
    private var typeValue by mutableStateOf("")
    private var arrivalValue by mutableStateOf("")
    private var departureValue by mutableStateOf("")
    private var adultsValue by mutableStateOf("1")
    private var agesValue by mutableStateOf("")
    private var requestsValue by mutableStateOf("")

    /** As entradas viram no-op enquanto o diálogo está travado (resultado desconhecido ou só fechar). */
    var typeId: String
        get() = typeValue
        set(value) {
            if (!locked()) typeValue = value
        }
    var arrivalText: String
        get() = arrivalValue
        set(value) {
            if (!locked()) arrivalValue = value
        }
    var departureText: String
        get() = departureValue
        set(value) {
            if (!locked()) departureValue = value
        }
    var adultsText: String
        get() = adultsValue
        set(value) {
            if (!locked()) adultsValue = value
        }
    var childAgesText: String
        get() = agesValue
        set(value) {
            if (!locked()) agesValue = value
        }
    var specialRequests: String
        get() = requestsValue
        set(value) {
            if (!locked()) requestsValue = value
        }
    var guestId by mutableStateOf<String?>(null)
        internal set
    var guestLabel by mutableStateOf<String?>(null)
        internal set
}

/**
 * O pick-up de uma reserva do bloqueio ([isList] falso) ou a rooming list de 1 a 30 delas ([isList] verdadeiro). Os
 * [roomTypes] são só os do bloqueio e as datas valem só nas [nights] do tipo escolhido (sem day use). A origem é
 * obrigatória (começa na primeira da nova reserva) e o titular da agrupadora é opcional num bloqueio de hóspede e
 * obrigatório num de empresa ([holderRequired]). `segment` vai `EVENT` (na fachada).
 *
 * Entrada inválida é recusada no campo, antes da rede. A escrita leva uma `Idempotency-Key` por intenção: a mesma
 * [Intent] vale enquanto o resultado é desconhecido e a entrada não muda; resposta definitiva ou entrada nova gera
 * outra. Uma escrita por vez. Depois do `201` (a repetição com `Idempotent-Replayed` também), [bookingCode] mostra o
 * código da reserva agrupadora e [onPickedUp] relê o bloqueio.
 */
@Suppress("TooManyFunctions", "LongParameterList") // campos, linhas, validação e escrita do mesmo diálogo
class BlockPickUpState(
    private val source: GroupsSource,
    scope: CoroutineScope,
    private val blockId: String,
    val roomTypes: List<RoomTypeResponse>,
    private val nights: Map<String, Set<LocalDate>>,
    val holderRequired: Boolean,
    val isList: Boolean,
    private val onPickedUp: () -> Unit = {},
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false
    private var pending: Pair<Any, Intent>? = null

    var origin by mutableStateOf(BookingText.ORIGINS.first())
        private set
    var holderGuestId by mutableStateOf<String?>(null)
        private set
    var holderLabel by mutableStateOf<String?>(null)
        private set
    var rows by mutableStateOf(listOf(PickUpRow { locked }))
        private set
    var errors by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** O código da reserva agrupadora criada; com ele o diálogo mostra o resultado. */
    var bookingCode by mutableStateOf<String?>(null)
        private set

    /** O último resultado é desconhecido: as entradas ficam travadas até uma resposta definitiva. */
    var unconfirmed by mutableStateOf(false)
        private set

    /** A falha ficou guardada no servidor sob a chave: repetir não adianta, só fechar e conferir. */
    var closeOnly by mutableStateOf(false)
        private set

    private val locked: Boolean get() = closed || busy || unconfirmed || closeOnly || bookingCode != null

    private val canSubmit: Boolean get() = !busy && bookingCode == null

    /** As entradas e as escolhas estão liberadas. */
    val editable: Boolean get() = !locked

    fun chooseOrigin(value: String) {
        if (!locked && value in BookingText.ORIGINS) origin = value
    }

    fun chooseHolder(
        id: String,
        label: String,
    ) {
        if (locked) return
        holderGuestId = id
        holderLabel = label
    }

    fun clearHolder() {
        if (locked) return
        holderGuestId = null
        holderLabel = null
    }

    fun chooseGuest(
        index: Int,
        id: String,
        label: String,
    ) {
        if (locked) return
        rows.getOrNull(index)?.apply {
            guestId = id
            guestLabel = label
        }
    }

    fun clearGuest(index: Int) {
        if (locked) return
        rows.getOrNull(index)?.apply {
            guestId = null
            guestLabel = null
        }
    }

    /** Só a rooming list tem mais de uma reserva, até 30. */
    fun addRow() {
        if (!isList || locked) return
        if (rows.size >= MAX_ROWS) {
            notice = GroupsText.ROWS_MAX
            return
        }
        rows = rows + PickUpRow { locked }
    }

    fun removeRow(index: Int) {
        if (locked || rows.size <= 1 || index !in rows.indices) return
        rows = rows.filterIndexed { i, _ -> i != index }
        notice = null
    }

    /** Valida e grava; entrada inválida é recusada no campo, sem rede, e uma escrita por vez. */
    fun submit() {
        if (closed || closeOnly || !canSubmit) return
        notice = null
        val found = mutableMapOf<String, String>()
        val stays = rows.mapIndexed { index, row -> stayOf(index, row, found) }
        if (holderRequired && holderGuestId == null) found[FIELD_HOLDER] = GroupsText.HOLDER_REQUIRED_FOR_COMPANY
        errors = found
        if (found.isNotEmpty()) return
        busy = true
        ownScope.launch { write(stays.filterNotNull()) }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "BlockPickUpState(list=$isList, rows=${rows.size}, busy=$busy)"

    private suspend fun write(stays: List<BlockReservationInput>) {
        try {
            val made =
                if (isList) {
                    val input = RoomingListInput(holderGuestId, origin, stays)
                    source.roomingList(blockId, input, intentFor(input))
                } else {
                    val input = BlockPickUpInput(holderGuestId, origin, stays.single())
                    source.pickUp(blockId, input, intentFor(input))
                }
            currentCoroutineContext().ensureActive()
            finish(made)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            refuse(e.asApiError())
        } finally {
            busy = false
        }
    }

    private fun intentFor(input: Any): Intent {
        val current = pending?.takeIf { it.first == input } ?: (input to Intent())
        pending = current
        return current.second
    }

    private fun finish(made: BookingResponse) {
        pending = null
        unconfirmed = false
        bookingCode = made.code
        onPickedUp()
    }

    private fun refuse(error: ApiError) {
        when (classifyWriteFailure(error)) {
            WriteFailure.UNKNOWN -> {
                notice = if (isList) GroupsText.ROOMING_UNCONFIRMED else GroupsText.PICK_UP_UNCONFIRMED
                unconfirmed = true
            }

            WriteFailure.UNKNOWN_STORED -> {
                notice = GroupsText.PICK_UP_UNCONFIRMED_STORED
                unconfirmed = true
                closeOnly = true
            }

            WriteFailure.DEFINITIVE -> {
                pending = null
                unconfirmed = false
                notice = error.userMessage
            }
        }
    }

    private fun stayOf(
        index: Int,
        row: PickUpRow,
        found: MutableMap<String, String>,
    ): BlockReservationInput? {
        val key = "row.$index"
        if (row.typeId !in roomTypes.map { it.id.toString() }) found["$key.roomTypeId"] = GroupsText.ROOM_TYPE_REQUIRED
        val arrival = dateOf(row.arrivalText, "$key.arrival", found)
        val departure = dateOf(row.departureText, "$key.departure", found)
        if (arrival != null && departure != null) checkPeriod(row.typeId, arrival, departure, key, found)
        val adults = wholeOrNull(row.adultsText)?.takeIf { it in 1..MAX_ADULTS }
        if (adults == null) found["$key.adults"] = GroupsText.ADULTS_INVALID
        val ages = agesOf(row.childAgesText)
        if (ages == null) found["$key.childAges"] = GroupsText.CHILD_AGES_INVALID
        val requests = row.specialRequests.trim().takeIf { it.isNotEmpty() }
        if ((requests?.length ?: 0) > MAX_SPECIAL_REQUESTS) {
            found["$key.specialRequests"] = GroupsText.SPECIAL_REQUESTS_TOO_LONG
        }
        if (found.keys.any { it.startsWith("$key.") }) return null
        return BlockReservationInput(
            row.typeId,
            checkNotNull(arrival),
            checkNotNull(departure),
            checkNotNull(adults),
            checkNotNull(ages),
            requests,
            row.guestId,
        )
    }

    private fun checkPeriod(
        typeId: String,
        arrival: LocalDate,
        departure: LocalDate,
        key: String,
        found: MutableMap<String, String>,
    ) {
        if (!departure.isAfter(arrival)) {
            found["$key.departure"] = GroupsText.DEPARTURE_AFTER_ARRIVAL
            return
        }
        val offered = nights[typeId] ?: return
        val stay = generateSequence(arrival) { it.plusDays(1) }.takeWhile { it.isBefore(departure) }
        if (stay.any { it !in offered }) found["$key.arrival"] = GroupsText.DATES_OUTSIDE_BLOCK
    }

    private fun dateOf(
        text: String,
        key: String,
        found: MutableMap<String, String>,
    ): LocalDate? =
        when (val parsed = DateInput.parse(text)) {
            is InputResult.Valid -> {
                parsed.value.value
            }

            else -> {
                found[key] = GroupsText.INVALID_DATE
                null
            }
        }

    /** As idades separadas por vírgula ou espaço; vazio é nenhuma criança, e uma inválida é `null`. */
    private fun agesOf(text: String): List<Int>? {
        val parts = text.split(',', ' ').filter { it.isNotBlank() }
        val ages = parts.map { wholeOrNull(it)?.takeIf { age -> age in 0..MAX_CHILD_AGE } }
        return if (ages.any { it == null }) null else ages.filterNotNull()
    }
}

private const val FIELD_HOLDER = "holder"
