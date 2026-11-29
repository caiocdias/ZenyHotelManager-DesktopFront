package com.zeny.desktop.app.maintenance

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.AttachmentContent
import com.zeny.desktop.core.facade.AttachmentIntent
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.CommonArea
import com.zeny.desktop.core.facade.Employee
import com.zeny.desktop.core.facade.UserNames
import com.zeny.desktop.core.facade.WorkOrderCompletion
import com.zeny.desktop.core.facade.WorkOrderEdit
import com.zeny.desktop.core.facade.WorkOrderFilePurpose
import com.zeny.desktop.core.facade.WorkOrderFilter
import com.zeny.desktop.core.facade.WorkOrderOpenInput
import com.zeny.desktop.core.facade.WorkOrderUpload
import com.zeny.desktop.core.facade.WorkOrderVersion
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.WorkOrderAttachmentResponse
import com.zeny.desktop.sdk.model.WorkOrderNoteResponse
import com.zeny.desktop.sdk.model.WorkOrderResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import java.time.LocalDate
import java.time.ZoneId
import kotlin.uuid.Uuid

internal const val MT_READ = "maintenance.workorders.read"
internal const val MT_REQUEST = "maintenance.workorders.request"
internal const val MT_MANAGE = "maintenance.workorders.manage"
internal const val MT_ROOMS = "rooms.status.read"
internal const val MT_AREAS = "rooms.registry.read"
internal const val MT_EMPLOYEES = "staff.employees.read"

internal const val WO_A = "0190f000-0000-7000-8000-0000000c0001"
internal const val WO_B = "0190f000-0000-7000-8000-0000000c0002"
internal const val WO_NEW = "0190f000-0000-7000-8000-0000000c00ff"
internal const val MT_ROOM_101 = "0190f000-0000-7000-8000-00000000b101"
internal const val MT_ROOM_205 = "0190f000-0000-7000-8000-00000000b205"
internal const val MT_LOBBY = "0190f000-0000-7000-8000-00000000c001"
internal const val MT_EMPLOYEE = "0190f000-0000-7000-8000-0000000e0001"
internal const val MT_AUTHOR = "0190f000-0000-7000-8000-0000000a0001"
internal const val LEAK = "Torneira pingando SIGILO"
internal const val REASON = "Falta peça SIGILO"

/** O que o Gerente real tem na área: lê, abre e gere, mais as leituras de apoio. */
internal val MT_MANAGER = setOf(MT_READ, MT_REQUEST, MT_MANAGE, MT_ROOMS, MT_AREAS, MT_EMPLOYEES)

/** A Recepção real: lê e abre, com as UHs e as áreas, sem colaboradores. */
internal val MT_RECEPTION = setOf(MT_READ, MT_REQUEST, MT_ROOMS, MT_AREAS)

/** A Manutenção real: lê, abre e gere, sem nenhuma leitura de apoio. */
internal val MT_MAINTENANCE = setOf(MT_READ, MT_REQUEST, MT_MANAGE)

@Suppress("LongParameterList") // os campos da ordem que os testes variam
internal fun workOrder(
    id: String = WO_A,
    number: String = "OS-2026-000001",
    status: String = "OPEN",
    category: String = "PLUMBING",
    priority: String = "HIGH",
    origin: String = "RECEPTION",
    room: String? = MT_ROOM_101,
    area: String? = null,
    assignee: String? = null,
    notes: List<WorkOrderNoteResponse> = emptyList(),
    labor: String = "0.00",
) = WorkOrderResponse(
    areaId = area?.let { Option.Some(Uuid.parse(it)) } ?: Option.Undefined,
    assigneeEmployeeId = assignee?.let { Option.Some(Uuid.parse(it)) } ?: Option.Undefined,
    attachments = emptyList(),
    category = category,
    description = LEAK,
    id = Uuid.parse(id),
    laborCost = labor,
    notes = notes,
    number = number,
    openedAt = "2026-11-20T13:00:00Z",
    openedBy = Uuid.parse(MT_AUTHOR),
    origin = origin,
    partsCost = "0.00",
    priority = priority,
    roomId = room?.let { Option.Some(Uuid.parse(it)) } ?: Option.Undefined,
    status = status,
    thirdPartyCost = "0.00",
    updatedAt = "2026-11-20T13:00:00Z",
)

internal fun noteOf(text: String) =
    WorkOrderNoteResponse(
        authorId = Uuid.parse(MT_AUTHOR),
        createdAt = "2026-11-20T14:00:00Z",
        id = Uuid.parse("0190f000-0000-7000-8000-0000000d0001"),
        text = text,
    )

internal const val MT_FILE = "0190f000-0000-7000-8000-0000000f0001"

internal fun attachmentOf(
    purpose: WorkOrderFilePurpose = WorkOrderFilePurpose.PHOTO,
    id: String = MT_FILE,
) = WorkOrderAttachmentResponse(Uuid.parse(id), purpose.serial)

internal fun versionOf(
    order: WorkOrderResponse = workOrder(),
    etag: String = "v1",
) = WorkOrderVersion(order, etag)

internal fun forbidden() = ApiError.Problem(403, "FORBIDDEN", null, emptyList())

/** A porta da manutenção em memória: cada escrita anota "operação:etag" em [writes] e avança o `ETag`. */
internal class FakeMaintenanceSource : MaintenanceSource {
    val pages = mutableMapOf<String?, Page<WorkOrderResponse>>()
    val filters = mutableListOf<WorkOrderFilter>()
    val orders = mutableMapOf<String, WorkOrderVersion>()
    val writes = mutableListOf<String>()
    val failures = mutableMapOf<String, ArrayDeque<Exception>>()
    val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
    val opened = mutableListOf<WorkOrderOpenInput>()
    val completions = mutableListOf<WorkOrderCompletion>()
    val cancelTokens = mutableListOf<String?>()
    val edits = mutableListOf<WorkOrderEdit>()
    val blocks = mutableListOf<String>()
    val blockTokens = mutableListOf<String?>()
    val uploads = mutableListOf<WorkOrderUpload>()
    val uploadIntents = mutableListOf<String>()
    val detached = mutableListOf<String>()
    var downloadContent = AttachmentContent(ByteArray(0), "image/png")
    var employeeList: List<Employee>? = listOf(Employee(MT_EMPLOYEE, "Joana Técnica"))
    var areaList: List<CommonArea>? = listOf(CommonArea(MT_LOBBY, "Lobby", true))
    var roomMap: Map<String, String>? = mapOf(MT_ROOM_101 to "101", MT_ROOM_205 to "205")
    var zone: ZoneId = ZoneId.of("America/Sao_Paulo")

    fun fail(
        operation: String,
        error: Exception,
    ) {
        failures.getOrPut(operation) { ArrayDeque() }.addLast(error)
    }

    private fun check(operation: String) {
        failures[operation]?.removeFirstOrNull()?.let { throw it }
    }

    private suspend fun gate(operation: String) {
        gates[operation]?.await()
    }

    override suspend fun page(
        filter: WorkOrderFilter,
        cursor: String?,
        limit: Int,
    ): Page<WorkOrderResponse> {
        filters += filter
        gate("page")
        check("page")
        return pages[cursor] ?: Page(emptyList(), null)
    }

    override suspend fun workOrder(id: String): WorkOrderVersion {
        gate("workOrder")
        check("workOrder")
        return checkNotNull(orders[id])
    }

    override suspend fun open(input: WorkOrderOpenInput): WorkOrderVersion {
        opened += input
        check("open")
        val created =
            versionOf(workOrder(WO_NEW, status = "OPEN", origin = input.origin.name, category = input.category.name))
        orders[WO_NEW] = created
        return created
    }

    private fun next(
        operation: String,
        current: WorkOrderVersion,
        status: String? = null,
        notes: List<WorkOrderNoteResponse>? = null,
    ): WorkOrderVersion {
        writes += "$operation:${current.etag}"
        check(operation)
        val order = current.order.copy(status = status ?: current.order.status, notes = notes ?: current.order.notes)
        val etag = if (notes == null) "v${writes.size + 1}" else current.etag
        return WorkOrderVersion(order, etag).also { orders[order.id.toString()] = it }
    }

    override suspend fun update(
        current: WorkOrderVersion,
        edit: WorkOrderEdit,
    ): WorkOrderVersion {
        edits += edit
        return next("update", current)
    }

    override suspend fun start(current: WorkOrderVersion) = next("start", current, "IN_PROGRESS")

    override suspend fun hold(
        current: WorkOrderVersion,
        reason: String,
    ): WorkOrderVersion = next("hold:$reason", current, "ON_HOLD")

    override suspend fun resume(current: WorkOrderVersion) = next("resume", current, "IN_PROGRESS")

    override suspend fun complete(
        current: WorkOrderVersion,
        completion: WorkOrderCompletion,
    ): WorkOrderVersion {
        completions += completion
        return next("complete", current, "DONE")
    }

    override fun cancel(
        current: WorkOrderVersion,
        reason: String,
    ): ApprovableAction<WorkOrderVersion> =
        ApprovableAction { token ->
            cancelTokens += token
            val written = next("cancel:$reason", current, "CANCELLED")
            ApiResponse(written, written.etag, 200)
        }

    override fun blockRoom(
        current: WorkOrderVersion,
        kind: BlockKind,
        startsOn: BusinessDate,
        endsOn: BusinessDate,
    ): ApprovableAction<WorkOrderVersion> =
        ApprovableAction { token ->
            blockTokens += token
            blocks += "${kind.name}:${startsOn.toApi()}:${endsOn.toApi()}:${current.etag}"
            check("block")
            ApiResponse(current, current.etag, 200)
        }

    override suspend fun addNote(
        current: WorkOrderVersion,
        text: String,
    ): WorkOrderVersion = next("note:$text", current, notes = current.order.notes + noteOf(text))

    override suspend fun upload(
        current: WorkOrderVersion,
        input: WorkOrderUpload,
        intent: AttachmentIntent,
    ): WorkOrderVersion {
        uploads += input
        uploadIntents += intent.clientFileId
        check("upload")
        return withAttachments(current, current.order.attachments + attachmentOf(input.purpose))
    }

    override suspend fun link(
        current: WorkOrderVersion,
        fileId: String,
    ): WorkOrderVersion {
        check("link")
        return current
    }

    override suspend fun detach(
        current: WorkOrderVersion,
        fileId: String,
    ): WorkOrderVersion {
        detached += fileId
        check("detach")
        return withAttachments(current, current.order.attachments.filter { it.id.toString() != fileId })
    }

    override suspend fun download(
        fileId: String,
        purpose: WorkOrderFilePurpose,
    ): AttachmentContent = downloadContent

    private fun withAttachments(
        current: WorkOrderVersion,
        attachments: List<WorkOrderAttachmentResponse>,
    ) = WorkOrderVersion(current.order.copy(attachments = attachments), current.etag).also {
        orders[current.order.id.toString()] = it
    }

    override suspend fun employees(): List<Employee> = employeeList ?: throw forbidden()

    override suspend fun areas(): List<CommonArea> = areaList ?: throw forbidden()

    override suspend fun roomNumbers(): Map<String, String> = roomMap ?: throw forbidden()

    override suspend fun businessDay() = BusinessDay(BusinessDate(LocalDate.of(2026, 11, 20)), zone)

    override suspend fun userNames(): UserNames = throw forbidden()
}
