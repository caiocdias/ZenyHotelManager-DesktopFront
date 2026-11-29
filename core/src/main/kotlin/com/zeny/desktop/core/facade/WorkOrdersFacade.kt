package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.client.FilesApi
import com.zeny.desktop.sdk.client.MaintenanceApi
import com.zeny.desktop.sdk.model.ListWorkOrdersParamPriority
import com.zeny.desktop.sdk.model.ListWorkOrdersParamStatus
import com.zeny.desktop.sdk.model.WorkOrderAttachRequest
import com.zeny.desktop.sdk.model.WorkOrderCancelRequest
import com.zeny.desktop.sdk.model.WorkOrderCompleteRequest
import com.zeny.desktop.sdk.model.WorkOrderHoldRequest
import com.zeny.desktop.sdk.model.WorkOrderNoteRequest
import com.zeny.desktop.sdk.model.WorkOrderOpenRequest
import com.zeny.desktop.sdk.model.WorkOrderResponse
import com.zeny.desktop.sdk.model.WorkOrderRoomBlockBody
import com.zeny.desktop.sdk.model.WorkOrderUpdateRequest
import de.quati.kotlin.util.Option
import de.quati.ogen.client.ktor.FileUpload
import io.ktor.client.HttpClient
import java.math.BigDecimal
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.uuid.Uuid

private const val DEFAULT_LIMIT = 50
private const val MAX_DESCRIPTION = 2000
private const val MAX_REASON = 500
private const val MAX_NOTE = 1000
private const val MAX_THIRD_PARTY = 200
private const val MAX_PERIOD_DAYS = 365L
private const val MONEY_SCALE = 2
private val MAX_MONEY = BigDecimal("99999.99")

/** O envio vai até 10 MB; o conteúdo baixado, até 20 MB (o PNG regravado pelo servidor pode passar do enviado). */
private const val MAX_UPLOAD_BYTES = 10 * 1024 * 1024
private const val MAX_CONTENT_BYTES = 20L * 1024 * 1024

private val PHOTO_EXTENSIONS = setOf("jpg", "jpeg", "png")
private val DOCUMENT_EXTENSIONS = setOf("pdf")

/** Extensão aceita → tipo declarado no multipart (o servidor detecta o tipo pelo conteúdo). */
private val EXTENSION_TYPES =
    mapOf("jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "pdf" to "application/pdf")

/** A categoria do problema. */
enum class WorkOrderCategory { ELECTRICAL, PLUMBING, AIR_CONDITIONING, FURNITURE, OTHER }

/** A prioridade da ordem. */
enum class WorkOrderPriority { LOW, NORMAL, HIGH, URGENT }

/** O estado da ordem, para o filtro da lista; `DONE` e `CANCELLED` são finais. */
enum class WorkOrderStatus { OPEN, IN_PROGRESS, ON_HOLD, DONE, CANCELLED }

/** Quem pede a abertura; `CHECKLIST` é do servidor e não se abre por aqui. */
enum class WorkOrderOrigin { RECEPTION, HOUSEKEEPING, MAINTENANCE }

/** A finalidade do arquivo de uma ordem: foto (`jpg`, `jpeg`, `png`) ou documento (`pdf`). */
enum class WorkOrderFilePurpose(
    val serial: String,
) {
    PHOTO("maintenance.work-order-photo"),
    DOCUMENT("maintenance.work-order-document"),
}

/** O local da ordem: uma UH ou uma área comum, um dos dois. */
sealed interface WorkOrderLocation {
    data class Room(
        val roomId: String,
    ) : WorkOrderLocation

    data class Area(
        val areaId: String,
    ) : WorkOrderLocation
}

/** Um campo da edição: [Unchanged] reenvia o valor lido; `Set(null)` retira. O valor fica fora do `toString`. */
sealed interface FieldChange<out T> {
    data object Unchanged : FieldChange<Nothing>

    class Set<T>(
        val value: T?,
    ) : FieldChange<T> {
        override fun toString(): String = "Set"
    }
}

/** Os filtros da lista; nulo não é enviado. */
data class WorkOrderFilter(
    val status: WorkOrderStatus?,
    val roomId: String?,
    val areaId: String?,
    val priority: WorkOrderPriority?,
    val assigneeEmployeeId: String?,
)

/** A abertura de uma ordem. O `POST` ignora responsável, terceiro e custos. A descrição fica fora do `toString`. */
data class WorkOrderOpenInput(
    val location: WorkOrderLocation,
    val category: WorkOrderCategory,
    val priority: WorkOrderPriority,
    val description: String,
    val dueAt: Instant?,
    val origin: WorkOrderOrigin,
) {
    override fun toString(): String =
        "WorkOrderOpenInput(location=$location, category=$category, priority=$priority, origin=$origin)"
}

/**
 * A edição (PUT, o corpo inteiro). `Unchanged` reenvia o valor lido, inclusive `null`; `Set(null)` retira. A
 * descrição e o terceiro ficam fora do `toString`.
 */
data class WorkOrderEdit(
    val location: FieldChange<WorkOrderLocation>,
    val category: WorkOrderCategory,
    val priority: WorkOrderPriority,
    val description: String,
    val assigneeEmployeeId: FieldChange<String>,
    val thirdPartyName: FieldChange<String>,
    val dueAt: FieldChange<Instant>,
    val laborCost: Money,
    val partsCost: Money,
    val thirdPartyCost: Money,
) {
    override fun toString(): String = "WorkOrderEdit(category=$category, priority=$priority)"
}

/** A conclusão: nulo fica ausente (o servidor mantém o valor). As notas ficam fora do `toString`. */
data class WorkOrderCompletion(
    val notes: String?,
    val laborCost: Money?,
    val partsCost: Money?,
    val thirdPartyCost: Money?,
) {
    override fun toString(): String = "WorkOrderCompletion"
}

/** A ordem com o `ETag` da leitura, que a escrita devolve no `If-Match`. Sem texto livre no `toString`. */
data class WorkOrderVersion(
    val order: WorkOrderResponse,
    val etag: String,
) {
    override fun toString(): String =
        "WorkOrderVersion(orderId=${order.id}, number=${order.number}, status=${order.status}, etag=$etag)"
}

/** Um arquivo a enviar. Sem bytes no `toString`. */
class WorkOrderUpload(
    val purpose: WorkOrderFilePurpose,
    val extension: String,
    val bytes: ByteArray,
) {
    override fun toString(): String = "WorkOrderUpload(${bytes.size} bytes)"
}

/**
 * As ordens de serviço da manutenção. Nenhuma escrita leva `Idempotency-Key` (o contrato não a declara); `PUT` e as
 * ações levam o `ETag` no `If-Match`, e o `412` sobe como `ApiError.PreconditionFailed`. Notas e anexos não mudam o
 * `ETag`: a versão devolvida mantém a de entrada. O cancelamento e o bloqueio podem pedir aprovação e repetem com o
 * `X-Approval-Token`. Id fora de UUID, texto vazio onde obrigatório ou acima do limite, custo fora de 0,00–99999,99,
 * finalidade ou extensão inválida e período invertido lançam [LocalValidationException] antes da rede, sem o valor na
 * mensagem. Resposta sem `ETag` é `IncompatibleResponse`.
 */
@Suppress("TooManyFunctions") // uma função por operação do contrato
class WorkOrdersFacade internal constructor(
    private val maintenance: MaintenanceApi,
    private val files: FilesApi,
    private val executor: ApiExecutor,
    private val storage: HttpClient,
) {
    /** Uma página das ordens, da mais recente; `nextCursor` em branco é o fim. */
    suspend fun page(
        filter: WorkOrderFilter,
        cursor: String?,
        limit: Int = DEFAULT_LIMIT,
    ): Page<WorkOrderResponse> {
        val status = filter.status?.let { ListWorkOrdersParamStatus.valueOf(it.name) }
        val priority = filter.priority?.let { ListWorkOrdersParamPriority.valueOf(it.name) }
        val room = filter.roomId?.let { idOf(it, "UH") }
        val area = filter.areaId?.let { idOf(it, "área") }
        val assignee = filter.assigneeEmployeeId?.let { idOf(it, "responsável") }
        val page =
            executor
                .execute {
                    maintenance.listWorkOrders(status, room, area, priority, assignee, cursor, limit, it.headers)
                }.value
        val next = (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }
        return Page(page.items, next)
    }

    /** A ordem com o `ETag`. */
    suspend fun workOrder(id: String): WorkOrderVersion {
        val uuid = idOf(id, "ordem")
        return versioned(executor.execute { maintenance.getWorkOrder(uuid, it.headers) })
    }

    /** Abre a ordem (`201`); prioridade e origem vão sempre explícitas. */
    suspend fun open(input: WorkOrderOpenInput): WorkOrderVersion {
        val description = required(input.description, MAX_DESCRIPTION, "a descrição")
        val (room, area) = locationIds(input.location)
        val body =
            WorkOrderOpenRequest(
                areaId = area,
                category = WorkOrderOpenRequest.Category.fromSerial(input.category.name),
                description = description,
                dueAt = input.dueAt?.let { Option.Some(it.toString()) } ?: Option.Undefined,
                origin = WorkOrderOpenRequest.Origin.fromSerial(input.origin.name),
                priority = WorkOrderOpenRequest.Priority.fromSerial(input.priority.name),
                roomId = room,
            )
        return versioned(executor.execute { maintenance.openWorkOrder(body, it.headers) })
    }

    /** A edição inteira (PUT): o que a tela não muda vai com o valor lido, e `Set(null)` manda `null`. */
    suspend fun update(
        current: WorkOrderVersion,
        edit: WorkOrderEdit,
    ): WorkOrderVersion {
        val etag = etagOf(current)
        val read = current.order
        val description = required(edit.description, MAX_DESCRIPTION, "a descrição")
        val (room, area) =
            when (val location = edit.location) {
                FieldChange.Unchanged -> readLocation(read)
                is FieldChange.Set -> locationIds(location.value ?: throw LocalValidationException("informe o local"))
            }
        val assignee =
            when (val change = edit.assigneeEmployeeId) {
                FieldChange.Unchanged -> Option.Some(read.assigneeEmployeeId.orNull())
                is FieldChange.Set -> Option.Some(change.value?.let { idOf(it, "responsável") })
            }
        val thirdParty =
            when (val change = edit.thirdPartyName) {
                FieldChange.Unchanged -> Option.Some(read.thirdPartyName.orNull())
                is FieldChange.Set -> Option.Some(optionalText(change.value, MAX_THIRD_PARTY, "o terceiro"))
            }
        val due =
            when (val change = edit.dueAt) {
                FieldChange.Unchanged -> Option.Some(read.dueAt.orNull())
                is FieldChange.Set -> Option.Some(change.value?.toString())
            }
        val body =
            WorkOrderUpdateRequest(
                areaId = area,
                assigneeEmployeeId = assignee,
                category = WorkOrderUpdateRequest.Category.fromSerial(edit.category.name),
                description = description,
                dueAt = due,
                laborCost = moneyOf(edit.laborCost, "o custo de mão de obra"),
                partsCost = moneyOf(edit.partsCost, "o custo de peças"),
                priority = WorkOrderUpdateRequest.Priority.fromSerial(edit.priority.name),
                roomId = room,
                thirdPartyCost = moneyOf(edit.thirdPartyCost, "o custo do terceiro"),
                thirdPartyName = thirdParty,
            )
        return versioned(executor.execute { maintenance.updateWorkOrder(read.id, etag, body, it.headers) })
    }

    /** `OPEN` vai a `IN_PROGRESS`. */
    suspend fun start(current: WorkOrderVersion): WorkOrderVersion {
        val etag = etagOf(current)
        return versioned(executor.execute { maintenance.startWorkOrder(current.order.id, etag, it.headers) })
    }

    /** Coloca a ordem em espera, com o motivo. */
    suspend fun hold(
        current: WorkOrderVersion,
        reason: String,
    ): WorkOrderVersion {
        val etag = etagOf(current)
        val body = WorkOrderHoldRequest(required(reason, MAX_REASON, "o motivo"))
        return versioned(executor.execute { maintenance.holdWorkOrder(current.order.id, etag, body, it.headers) })
    }

    /** Retoma a ordem em espera. */
    suspend fun resume(current: WorkOrderVersion): WorkOrderVersion {
        val etag = etagOf(current)
        return versioned(executor.execute { maintenance.resumeWorkOrder(current.order.id, etag, it.headers) })
    }

    /** Conclui a ordem; o que [completion] deixa nulo fica ausente. */
    suspend fun complete(
        current: WorkOrderVersion,
        completion: WorkOrderCompletion,
    ): WorkOrderVersion {
        val etag = etagOf(current)
        val body =
            WorkOrderCompleteRequest(
                laborCost =
                    completion.laborCost?.let { Option.Some(moneyOf(it, "o custo de mão de obra")) }
                        ?: Option.Undefined,
                notes =
                    optionalText(completion.notes, MAX_DESCRIPTION, "as notas")?.let { Option.Some(it) }
                        ?: Option.Undefined,
                partsCost =
                    completion.partsCost?.let { Option.Some(moneyOf(it, "o custo de peças")) }
                        ?: Option.Undefined,
                thirdPartyCost =
                    completion.thirdPartyCost?.let { Option.Some(moneyOf(it, "o custo do terceiro")) }
                        ?: Option.Undefined,
            )
        return versioned(executor.execute { maintenance.completeWorkOrder(current.order.id, etag, body, it.headers) })
    }

    /** Cancela a ordem com o motivo; com bloqueio vigente pede aprovação, e a repetição leva o mesmo `If-Match`. */
    fun cancel(
        current: WorkOrderVersion,
        reason: String,
    ): ApprovableAction<WorkOrderVersion> {
        val etag = etagOf(current)
        val body = WorkOrderCancelRequest(required(reason, MAX_REASON, "o motivo"))
        val id = current.order.id
        return approvable { token ->
            executor.executeWithoutKey(token) {
                maintenance.cancelWorkOrder(id, etag, it.approvalToken, body, it.headers)
            }
        }
    }

    /** Bloqueia a UH da ordem (OOO pede aprovação); a repetição leva o `X-Approval-Token` e o mesmo `If-Match`. */
    fun blockRoom(
        current: WorkOrderVersion,
        kind: BlockKind,
        startsOn: BusinessDate,
        endsOn: BusinessDate,
    ): ApprovableAction<WorkOrderVersion> {
        val etag = etagOf(current)
        if (endsOn.value.isBefore(startsOn.value)) throw LocalValidationException("fim antes do início")
        if (ChronoUnit.DAYS.between(startsOn.value, endsOn.value) + 1 > MAX_PERIOD_DAYS) {
            throw LocalValidationException("período acima de 365 dias")
        }
        val body =
            WorkOrderRoomBlockBody(
                endsOn = endsOn.toApi(),
                kind = WorkOrderRoomBlockBody.Kind.fromSerial(kind.name),
                startsOn = startsOn.toApi(),
            )
        val id = current.order.id
        return approvable { token ->
            executor.executeWithoutKey(token) {
                maintenance.blockWorkOrderRoom(id, etag, it.approvalToken, body, it.headers)
            }
        }
    }

    /** Registra a observação (`201`); não muda o `ETag`. */
    suspend fun addNote(
        current: WorkOrderVersion,
        text: String,
    ): WorkOrderVersion {
        val body = WorkOrderNoteRequest(required(text, MAX_NOTE, "a observação"))
        return unversioned(
            current,
            executor.execute { maintenance.addWorkOrderNote(current.order.id, body, it.headers) },
        )
    }

    /**
     * Envia [input] com o `clientFileId` de [intent] e o vincula à ordem. Repetir a mesma intenção depois de uma falha
     * não duplica o arquivo. O nome do arquivo do usuário nunca vai ao servidor: o multipart leva `anexo.<extensão>`.
     */
    suspend fun upload(
        current: WorkOrderVersion,
        input: WorkOrderUpload,
        intent: AttachmentIntent,
    ): WorkOrderVersion {
        val extension = input.extension.lowercase()
        val accepted =
            when (input.purpose) {
                WorkOrderFilePurpose.PHOTO -> PHOTO_EXTENSIONS
                WorkOrderFilePurpose.DOCUMENT -> DOCUMENT_EXTENSIONS
            }
        if (extension !in accepted) throw LocalValidationException("extensão inválida para a finalidade")
        if (input.bytes.size > MAX_UPLOAD_BYTES) throw LocalValidationException("arquivo acima de 10 MB")
        val file = FileUpload("anexo.$extension", input.bytes, EXTENSION_TYPES.getValue(extension))
        val uploaded =
            executor
                .execute { files.uploadFile(intent.clientFileId, file, input.purpose.serial, it.headers) }
                .value
        return link(current, uploaded.id.toString())
    }

    /** Vincula um arquivo já enviado; já vinculado a outro registro: `FILE_ALREADY_ATTACHED`. Não muda o `ETag`. */
    suspend fun link(
        current: WorkOrderVersion,
        fileId: String,
    ): WorkOrderVersion {
        val body = WorkOrderAttachRequest(idOf(fileId, "anexo"))
        return unversioned(
            current,
            executor.execute { maintenance.attachWorkOrderFile(current.order.id, body, it.headers) },
        )
    }

    /** Retira o anexo da ordem. Não muda o `ETag`. */
    suspend fun detach(
        current: WorkOrderVersion,
        fileId: String,
    ): WorkOrderVersion {
        val file = idOf(fileId, "anexo")
        return unversioned(
            current,
            executor.execute { maintenance.detachWorkOrderFile(current.order.id, file, it.headers) },
        )
    }

    /**
     * Baixa o conteúdo só em memória, com teto de 20 MB. A foto ([WorkOrderFilePurpose.PHOTO], finalidade não sensível)
     * vai pela URL assinada do servidor ou pela URL direta ao armazenamento (`downloadSignedOrDirect`); o documento
     * ([WorkOrderFilePurpose.DOCUMENT]) só pelo token na origem do servidor (`downloadSigned`): a URL direta é recusada
     * como `IncompatibleResponse`.
     */
    suspend fun download(
        fileId: String,
        purpose: WorkOrderFilePurpose = WorkOrderFilePurpose.PHOTO,
    ): AttachmentContent {
        val id = idOf(fileId, "anexo")
        val response =
            when (purpose) {
                WorkOrderFilePurpose.PHOTO -> downloadSignedOrDirect(files, executor, storage, id, MAX_CONTENT_BYTES)
                WorkOrderFilePurpose.DOCUMENT -> downloadSigned(files, executor, id, MAX_CONTENT_BYTES)
            }
        return AttachmentContent(response.bytes, response.contentType)
    }

    private fun approvable(
        call: suspend (String?) -> ApiResponse<WorkOrderResponse>,
    ): ApprovableAction<WorkOrderVersion> =
        ApprovableAction { token ->
            val response = call(token)
            ApiResponse(versioned(response), response.etag, response.status)
        }

    private fun versioned(response: ApiResponse<WorkOrderResponse>): WorkOrderVersion {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return WorkOrderVersion(response.value, etag)
    }

    /** Notas e anexos não mudam o `ETag`: a versão devolvida mantém o de [current]. */
    private fun unversioned(
        current: WorkOrderVersion,
        response: ApiResponse<WorkOrderResponse>,
    ) = WorkOrderVersion(response.value, current.etag)

    private fun etagOf(current: WorkOrderVersion): String {
        if (current.etag.isBlank()) throw LocalValidationException("versão da ordem sem ETag")
        return current.etag
    }

    /**
     * O `roomId`/`areaId` do pedido: o escolhido vai, o outro fica **ausente** (não `null`), também no PUT. É a
     * exceção ao ADR 0016 ("o que a tela não edita vai com o valor lido"): o contrato aceita o local "numa UH ou numa
     * área, uma só", e mandar os dois, mesmo um deles `null`, não é o formato que o servidor define.
     */
    private fun locationIds(location: WorkOrderLocation): Pair<Option<Uuid?>, Option<Uuid?>> =
        when (location) {
            is WorkOrderLocation.Room -> Option.Some(idOf(location.roomId, "UH")) to Option.Undefined
            is WorkOrderLocation.Area -> Option.Undefined to Option.Some(idOf(location.areaId, "área"))
        }

    /** O local lido da ordem, reenviado quando a edição não o muda; o outro vai ausente, como em [locationIds]. */
    private fun readLocation(read: WorkOrderResponse): Pair<Option<Uuid?>, Option<Uuid?>> {
        val room = read.roomId.orNull()
        val area = read.areaId.orNull()
        return when {
            room != null -> Option.Some(room) to Option.Undefined
            area != null -> Option.Undefined to Option.Some(area)
            else -> throw LocalValidationException("ordem sem local")
        }
    }

    private fun required(
        text: String,
        max: Int,
        what: String,
    ): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw LocalValidationException("informe $what")
        if (trimmed.length > max) throw LocalValidationException("$what passa de $max caracteres")
        return trimmed
    }

    /** O texto opcional aparado: em branco é "sem valor" (nulo), nunca `""`; acima do limite é recusa. */
    private fun optionalText(
        text: String?,
        max: Int,
        what: String,
    ): String? {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.length > max) throw LocalValidationException("$what passa de $max caracteres")
        return trimmed.ifEmpty { null }
    }

    /** O custo como texto com ponto e 2 casas (`12.5` vai `12.50`), de 0,00 a 99999,99; fora, recusa sem o valor. */
    private fun moneyOf(
        money: Money,
        what: String,
    ): String {
        val amount = money.amount
        if (amount.scale() > MONEY_SCALE || amount.signum() < 0 || amount > MAX_MONEY) {
            throw LocalValidationException("$what está fora da faixa do contrato")
        }
        return Money(amount.setScale(MONEY_SCALE)).toApi()
    }

    private fun idOf(
        id: String,
        what: String,
    ): Uuid = Uuid.parseOrNull(id) ?: throw LocalValidationException("id de $what inválido")
}

private fun <T> Option<T?>.orNull(): T? = (this as? Option.Some)?.value
