package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.app.folio.codeOf
import com.zeny.desktop.app.folio.folioOf
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.CommonArea
import com.zeny.desktop.core.facade.DamageReport
import com.zeny.desktop.core.facade.DamageRequest
import com.zeny.desktop.core.facade.DamageReview
import com.zeny.desktop.core.facade.LostAndFoundItem
import com.zeny.desktop.core.facade.LostAndFoundRequest
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.model.FolioResponse
import com.zeny.desktop.sdk.model.TransactionCodeResponse
import kotlinx.coroutines.CompletableDeferred
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import kotlin.uuid.Uuid

internal const val OCCURRENCES_REPORT = "housekeeping.occurrences.report"
internal const val LOSTFOUND_MANAGE = "housekeeping.lostfound.manage"

internal const val ITEM_A = "0190f000-0000-7000-8000-0000000aa001"
internal const val ITEM_B = "0190f000-0000-7000-8000-0000000aa002"
internal const val REGISTERED = "0190f000-0000-7000-8000-0000000aa0ff"
internal const val WATCH = "Relógio dourado SIGILO"
internal const val LOCKER = "Armário 3 SIGILO"
internal const val RECEIVER = "Fulano SIGILO"
internal const val DISPOSAL = "Prazo vencido SIGILO"

/** 13:00Z é 10:00 em São Paulo. */
internal val FOUND: Instant = Instant.parse("2026-11-20T13:00:00Z")

internal const val DAMAGES_MANAGE = "housekeeping.damages.manage"
internal const val RESERVATIONS_READ = "reservations.read"

internal const val DAMAGE_A = "0190f000-0000-7000-8000-0000000dd001"
internal const val DAMAGE_B = "0190f000-0000-7000-8000-0000000dd002"
internal const val DAMAGE_REGISTERED = "0190f000-0000-7000-8000-0000000dd0ff"
internal const val RESERVATION_ID = "0190f000-0000-7000-8000-0000000ee001"
internal const val RESERVATION_CODE = "RSV-SIGILO-77"
internal const val POSTING_ID = "0190f000-0000-7000-8000-0000000ff001"
internal const val MIRROR = "Espelho trincado SIGILO"
internal const val WAIVER = "Cortesia da casa SIGILO"

internal val DAMAGE_CODE: Uuid = Uuid.parse("90000000-0000-0000-0000-0000000000d1")
internal val PENALTY_CODE: Uuid = Uuid.parse("90000000-0000-0000-0000-0000000000d2")
internal val DAMAGE_FOLIO: Uuid = Uuid.parse("60000000-0000-0000-0000-0000000000d1")
internal val CLOSED_FOLIO: Uuid = Uuid.parse("60000000-0000-0000-0000-0000000000d2")

/** Quem gere os danos (o Gerente e a Recepção do servidor): registra, gere, lê as UHs, as áreas e as reservas. */
internal val DM_MANAGER = setOf(OCCURRENCES_REPORT, DAMAGES_MANAGE, STATUS_READ, REGISTRY_READ, RESERVATIONS_READ)

/** A Governanta nos danos: registra e vê o que o servidor devolve, sem gerir. */
internal val DM_GOVERNESS = setOf(OCCURRENCES_REPORT, STATUS_READ, REGISTRY_READ)

internal fun money(text: String): Money = Money(BigDecimal(text))

@Suppress("LongParameterList") // os campos do dano que os testes variam
internal fun dmReport(
    id: String = DAMAGE_A,
    room: String? = ROOM_101,
    area: String? = null,
    status: String = "REPORTED",
    source: String = "MANUAL",
    estimated: Money? = money("120.00"),
    final: Money? = null,
    code: String? = null,
    reservation: String? = RESERVATION_ID,
    folio: String? = null,
    posting: String? = null,
    reason: String? = null,
    version: Long? = null,
) = DamageReport(
    id = id,
    roomId = room,
    areaId = area,
    description = MIRROR,
    estimatedCost = estimated,
    finalAmount = final,
    transactionCodeId = code,
    reservationId = reservation,
    folioId = folio,
    postingId = posting,
    status = status,
    source = source,
    waiverReason = reason,
    occurredAt = FOUND,
    version = version,
)

/** Quem gere os achados (a Governanta do servidor): registra, gere e lê as UHs e as áreas. */
internal val LF_MANAGER = setOf(OCCURRENCES_REPORT, LOSTFOUND_MANAGE, STATUS_READ, REGISTRY_READ)

/** Quem só registra (e vê os próprios): sem gerir. */
internal val LF_REPORTER = setOf(OCCURRENCES_REPORT, STATUS_READ, REGISTRY_READ)

@Suppress("LongParameterList") // os campos do achado que os testes variam
internal fun lfItem(
    id: String = ITEM_A,
    room: String? = ROOM_101,
    area: String? = null,
    description: String = WATCH,
    storage: String? = LOCKER,
    status: String = "STORED",
    source: String = "MANUAL",
    expired: Boolean = false,
    returnedTo: String? = null,
    reason: String? = null,
    version: Long? = null,
) = LostAndFoundItem(
    id = id,
    roomId = room,
    areaId = area,
    description = description,
    storagePlace = storage,
    status = status,
    source = source,
    expired = expired,
    foundAt = FOUND,
    returnedTo = returnedTo,
    disposalReason = reason,
    resolvedAt = null,
    version = version,
)

/**
 * A porta das ocorrências num teste, como o servidor: as páginas por filtro e cursor, o item por id com a versão
 * ([byId]), o registro (volta `STORED`, `MANUAL`, com o id [REGISTERED]) e as ações, que conferem a versão (`412`), a
 * situação (`409 …_TRANSITION_NOT_ALLOWED`) e o prazo (`409 …_NOT_EXPIRED`) e sobem a versão. As escritas "presas"
 * esperam o teste completar; [writeFailure] responde no lugar do servidor. Os danos seguem o mesmo molde: o registro
 * numa UH de [occupied] nasce vinculado à reserva dela (só [showsLink] — quem gere — vê o vínculo); a revisão, a
 * cobrança e a dispensa conferem a versão e a situação; [writeLandsThenFails] grava a escrita e responde a falha
 * (o resultado desconhecido). A leitura do dano "presa" devolve o dano como estava quando foi pedida.
 */
@Suppress("TooManyFunctions") // uma operação por leitura e escrita da porta
internal class FakeOccurrencesSource : OccurrencesSource {
    var zone: ZoneId? = SAO_PAULO

    /** As páginas pelo filtro (`expired`) e pelo cursor pedidos (nulo: a primeira). */
    val pages = mutableMapOf<Pair<Boolean?, String?>, Page<LostAndFoundItem>>()

    /** O item por id, como a leitura por id o devolve (com a versão do `ETag`). */
    val byId = mutableMapOf<String, LostAndFoundItem>()

    val heldWrites = ArrayDeque<CompletableDeferred<Unit>>()
    val heldReads = ArrayDeque<CompletableDeferred<Unit>>()

    var itemsFailure: Exception? = null
    var itemFailure: Exception? = null
    var writeFailure: Exception? = null
    var registerFailure: Exception? = null

    var areas = listOf(CommonArea(LOBBY, "Lobby", true), CommonArea(CLOSED_AREA, "Academia", false))
    var rooms = mapOf(ROOM_205 to "205", ROOM_101 to "101")

    val listRequests = mutableListOf<Pair<Boolean?, String?>>()
    val itemRequests = mutableListOf<String>()
    val registers = mutableListOf<LostAndFoundRequest>()
    val writes = mutableListOf<String>()
    var roomsRequests = 0
    var areasRequests = 0

    override suspend fun items(
        expired: Boolean?,
        cursor: String?,
        limit: Int,
    ): Page<LostAndFoundItem> {
        listRequests += expired to cursor
        itemsFailure?.let { throw it }
        return pages[expired to cursor] ?: Page(emptyList(), null)
    }

    override suspend fun item(id: String): LostAndFoundItem {
        itemRequests += id
        heldReads.removeFirstOrNull()?.await()
        itemFailure?.let { throw it }
        return byId[id] ?: throw ApiError.Problem(404, "HOUSEKEEPING_LOST_FOUND_NOT_FOUND", null, emptyList())
    }

    override suspend fun register(input: LostAndFoundRequest): LostAndFoundItem {
        registers += input
        heldWrites.removeFirstOrNull()?.await()
        registerFailure?.let { throw it }
        val created =
            lfItem(
                REGISTERED,
                room = input.roomId,
                area = input.areaId,
                description = input.description,
                storage = input.storagePlace,
                version = 1,
            )
        return created.also { byId[it.id] = it }
    }

    override suspend fun changeStoragePlace(
        id: String,
        version: Long,
        storagePlace: String,
    ): LostAndFoundItem = write("storage $id v=$version", id, version) { it.copy(storagePlace = storagePlace) }

    override suspend fun returnItem(
        id: String,
        version: Long,
        returnedTo: String,
    ): LostAndFoundItem =
        write("return $id v=$version", id, version) { it.copy(status = "RETURNED", returnedTo = returnedTo) }

    override suspend fun discard(
        id: String,
        version: Long,
        reason: String,
    ): LostAndFoundItem =
        write("discard $id v=$version", id, version, needsExpiry = true) {
            it.copy(status = "DISCARDED", expired = false, disposalReason = reason)
        }

    override suspend fun donate(
        id: String,
        version: Long,
        reason: String,
    ): LostAndFoundItem =
        write("donate $id v=$version", id, version, needsExpiry = true) {
            it.copy(status = "DONATED", expired = false, disposalReason = reason)
        }

    val damagePages = mutableMapOf<String?, Page<DamageReport>>()
    val damagesById = mutableMapOf<String, DamageReport>()
    val heldDamageReads = ArrayDeque<CompletableDeferred<Unit>>()
    var occupied = mapOf(ROOM_101 to RESERVATION_ID)
    var showsLink = true
    var damageFailure: Exception? = null
    var writeLandsThenFails: Exception? = null
    var codes =
        listOf(
            codeOf(DAMAGE_CODE, "DANO", "Dano ao patrimônio"),
            codeOf(PENALTY_CODE, "MULTA", "Multa", TransactionCodeResponse.Kind.PENALTY),
        )
    var folios =
        mapOf(
            RESERVATION_ID to
                listOf(
                    folioOf(DAMAGE_FOLIO, "F-0001"),
                    folioOf(CLOSED_FOLIO, "F-0002", status = FolioResponse.Status.CLOSED),
                ),
        )
    var reservationCodes = mapOf(RESERVATION_ID to RESERVATION_CODE)
    var codesFailure: Exception? = null

    val damageListRequests = mutableListOf<String?>()
    val damageRequests = mutableListOf<String>()
    val damageRegisters = mutableListOf<DamageRequest>()
    val damageWrites = mutableListOf<String>()
    val reviews = mutableListOf<DamageReview>()
    var codesRequests = 0
    val folioRequests = mutableListOf<String>()
    val reservationCodeRequests = mutableListOf<String>()

    override suspend fun damages(
        cursor: String?,
        limit: Int,
    ): Page<DamageReport> {
        damageListRequests += cursor
        return (damagePages[cursor] ?: Page(emptyList(), null)).let { page ->
            Page(page.items.map { it.seen() }, page.nextCursor)
        }
    }

    override suspend fun damage(id: String): DamageReport {
        damageRequests += id
        val before = damagesById[id]
        heldDamageReads.removeFirstOrNull()?.await()
        return before?.seen() ?: throw ApiError.Problem(404, "HOUSEKEEPING_DAMAGE_NOT_FOUND", null, emptyList())
    }

    override suspend fun registerDamage(input: DamageRequest): DamageReport {
        damageRegisters += input
        heldWrites.removeFirstOrNull()?.await()
        damageFailure?.let { throw it }
        val created =
            dmReport(
                DAMAGE_REGISTERED,
                room = input.roomId,
                area = input.areaId,
                estimated = input.estimatedCost,
                reservation = input.roomId?.let { occupied[it] },
                version = 1,
            ).copy(description = input.description)
        damagesById[created.id] = created
        return created.seen()
    }

    override suspend fun review(
        id: String,
        version: Long,
        input: DamageReview,
    ): DamageReport {
        reviews += input
        return damageWrite("review $id v=$version", id, version, setOf("REPORTED", "REVIEWED")) {
            it.copy(
                status = "REVIEWED",
                finalAmount = input.finalAmount,
                transactionCodeId = input.transactionCodeId,
                reservationId = input.reservationId,
            )
        }
    }

    override suspend fun charge(
        id: String,
        version: Long,
        folioId: String,
    ): DamageReport =
        damageWrite("charge $id v=$version folio=$folioId", id, version, setOf("REVIEWED")) {
            it.copy(status = "CHARGED", folioId = folioId, postingId = POSTING_ID)
        }

    override suspend fun waive(
        id: String,
        version: Long,
        reason: String,
    ): DamageReport =
        damageWrite("waive $id v=$version", id, version, setOf("REPORTED", "REVIEWED")) {
            it.copy(status = "WAIVED", waiverReason = reason)
        }

    override suspend fun transactionCodes(): List<TransactionCodeResponse> {
        codesRequests++
        codesFailure?.let { throw it }
        return codes
    }

    override suspend fun openFolios(reservationId: String): List<FolioResponse> {
        folioRequests += reservationId
        return folios[reservationId].orEmpty()
    }

    override suspend fun reservationCode(reservationId: String): String {
        reservationCodeRequests += reservationId
        return reservationCodes[reservationId]
            ?: throw ApiError.Problem(404, "RESERVATION_NOT_FOUND", null, emptyList())
    }

    override suspend fun roomNumbers(): Map<String, String> {
        roomsRequests++
        return rooms
    }

    override suspend fun areas(): List<CommonArea> {
        areasRequests++
        return areas
    }

    override suspend fun businessDay(): BusinessDay = BusinessDay(day(27), zone)

    private suspend fun write(
        call: String,
        id: String,
        version: Long,
        needsExpiry: Boolean = false,
        next: (LostAndFoundItem) -> LostAndFoundItem,
    ): LostAndFoundItem {
        writes += call
        heldWrites.removeFirstOrNull()?.await()
        val current = byId[id]
        val refusal =
            when {
                writeFailure != null -> writeFailure
                current == null -> ApiError.Problem(404, "HOUSEKEEPING_LOST_FOUND_NOT_FOUND", null, emptyList())
                version != current.version -> ApiError.PreconditionFailed(null)
                current.status != "STORED" -> conflict("HOUSEKEEPING_LOST_FOUND_TRANSITION_NOT_ALLOWED")
                needsExpiry && !current.expired -> conflict("HOUSEKEEPING_LOST_FOUND_NOT_EXPIRED")
                else -> null
            }
        refusal?.let { throw it }
        checkNotNull(current)
        return next(current).copy(version = (current.version ?: 0) + 1).also { byId[id] = it }
    }

    @Suppress("CyclomaticComplexMethod") // a ordem das recusas do servidor, uma por linha
    private suspend fun damageWrite(
        call: String,
        id: String,
        version: Long,
        allowed: Set<String>,
        next: (DamageReport) -> DamageReport,
    ): DamageReport {
        damageWrites += call
        heldWrites.removeFirstOrNull()?.await()
        val current = damagesById[id]
        val refusal =
            when {
                damageFailure != null -> {
                    damageFailure
                }

                current == null -> {
                    ApiError.Problem(404, "HOUSEKEEPING_DAMAGE_NOT_FOUND", null, emptyList())
                }

                version != current.version -> {
                    ApiError.PreconditionFailed(null)
                }

                current.status !in allowed && current.status == "REPORTED" && call.startsWith("charge") -> {
                    conflict("HOUSEKEEPING_DAMAGE_NOT_REVIEWED")
                }

                current.status !in allowed -> {
                    conflict("HOUSEKEEPING_DAMAGE_TRANSITION_NOT_ALLOWED")
                }

                call.startsWith("charge") && current.reservationId == null -> {
                    conflict("HOUSEKEEPING_DAMAGE_NO_RESERVATION")
                }

                else -> {
                    null
                }
            }
        refusal?.let { throw it }
        checkNotNull(current)
        val written = next(current).copy(version = (current.version ?: 0) + 1).also { damagesById[id] = it }
        writeLandsThenFails?.let { throw it }
        return written.seen()
    }

    /** O dano como o servidor o mostra: sem o vínculo, a conta e o lançamento para quem não gere. */
    private fun DamageReport.seen(): DamageReport =
        if (showsLink) this else copy(reservationId = null, folioId = null, postingId = null)

    private fun conflict(code: String) = ApiError.Problem(409, code, null, emptyList())
}
