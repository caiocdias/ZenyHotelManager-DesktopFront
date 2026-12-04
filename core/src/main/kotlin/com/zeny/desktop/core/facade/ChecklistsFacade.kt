package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.client.ChecklistsApi
import com.zeny.desktop.sdk.client.FilesApi
import com.zeny.desktop.sdk.model.ChecklistAnswerDto
import com.zeny.desktop.sdk.model.ChecklistExecutionResponse
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse
import com.zeny.desktop.sdk.model.ChecklistSubjectDto
import com.zeny.desktop.sdk.model.ChecklistTemplateSummaryResponse
import com.zeny.desktop.sdk.model.ListChecklistExecutionsParamStatus
import com.zeny.desktop.sdk.model.ReplaceChecklistAnswersRequest
import com.zeny.desktop.sdk.model.StartChecklistExecutionRequest
import de.quati.kotlin.util.Option
import de.quati.ogen.client.ktor.FileUpload
import io.ktor.client.HttpClient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import kotlin.uuid.Uuid

private const val DEFAULT_LIMIT = 50
private const val BAD_REQUEST = 400
private const val PHOTO_PURPOSE = "checklists.photo"

/** O teto do envio da foto no servidor (10 MB). */
private const val MAX_PHOTO_BYTES = 10L * 1024 * 1024

/** Teto do conteúdo baixado: a foto é reencodada no servidor, e o PNG regravado pode passar dos 10 MB do envio. */
private const val MAX_PHOTO_CONTENT_BYTES = 20L * 1024 * 1024

private const val REQUIRED_ITEMS_MISSING = "CHECKLIST_REQUIRED_ITEMS_MISSING"
private const val ALREADY_COMPLETED = "CHECKLIST_EXECUTION_ALREADY_COMPLETED"

/** Extensão aceita → tipo declarado no multipart (o servidor detecta o tipo pelo conteúdo). */
private val PHOTO_TYPES = mapOf("jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png")

/** O campo posicional de um erro das respostas: `answers[2].quantity` → `2`. */
private val ANSWER_FIELD = Regex("""^answers\[(\d+)]""")

/** A situação de uma execução, para filtrar a lista. */
enum class ExecutionStatus { PENDING, IN_PROGRESS, COMPLETED }

/** A marcação de um item `CHECK`. */
enum class ChecklistCheck { OK, NOT_OK, NOT_APPLICABLE }

/**
 * A resposta de um item: só o campo do tipo do item preenchido; os nulos vão `Undefined`. Texto, observação e
 * escolhas ficam fora do `toString` (a observação pode trazer dado pessoal).
 */
data class ChecklistAnswer(
    val itemKey: String,
    val check: ChecklistCheck? = null,
    val quantity: BigDecimal? = null,
    val number: BigDecimal? = null,
    val text: String? = null,
    val choice: String? = null,
    val choices: List<String>? = null,
    val photoFileId: String? = null,
    val note: String? = null,
) {
    override fun toString(): String = "ChecklistAnswer(itemKey=$itemKey)"
}

/** Os filtros da lista de execuções; nulo não é enviado. */
data class ChecklistExecutionFilter(
    val status: ExecutionStatus?,
    val businessDate: BusinessDate?,
)

/** A execução com o `ETag` da resposta, que a troca das respostas devolve no `If-Match`; sem respostas no texto. */
data class ChecklistExecutionVersion(
    val detail: ChecklistExecutionResponse,
    val etag: String,
) {
    override fun toString(): String =
        "ChecklistExecutionVersion(executionId=${detail.execution.id}, status=${detail.execution.status}, " +
            "version=${detail.execution.version}, etag=$etag)"
}

/**
 * O `400` da troca das respostas, traduzido: a mensagem de cada item pela chave ([byItemKey], a partir da posição na
 * lista enviada) e as que não apontam um item ([general]). As mensagens vêm do catálogo.
 */
class ChecklistAnswersRejected(
    val byItemKey: Map<String, String>,
    val general: List<String>,
) : Exception("respostas recusadas")

/** O desfecho da conclusão: concluída, os obrigatórios que faltam (`422`) ou já concluída antes (`409`). */
sealed interface ChecklistCompletion {
    data class Completed(
        val detail: ChecklistExecutionResponse,
    ) : ChecklistCompletion {
        override fun toString(): String = "Completed(executionId=${detail.execution.id})"
    }

    data class ItemsMissing(
        val keys: List<String>,
    ) : ChecklistCompletion

    data object AlreadyCompleted : ChecklistCompletion
}

/** A foto escolhida para um item: os bytes e a extensão (`jpg`, `jpeg` ou `png`). Sem bytes no `toString`. */
class PhotoUpload(
    val bytes: ByteArray,
    val extension: String,
) {
    override fun toString(): String = "PhotoUpload(${bytes.size} bytes)"
}

/**
 * A execução de checklists: os modelos ativos, as execuções, o início (avulso ou de rotina), a troca das respostas
 * com `If-Match`, a conclusão e a foto dos itens. Nenhuma escrita leva `Idempotency-Key` (o contrato não a declara).
 * Um `id` que não é UUID lança `IllegalArgumentException` antes da rede, sem o valor na mensagem.
 */
class ChecklistsFacade internal constructor(
    private val checklists: ChecklistsApi,
    private val files: FilesApi,
    private val executor: ApiExecutor,
    private val storage: HttpClient,
) {
    /** Uma página dos modelos ativos, em ordem de nome; `nextCursor` em branco é o fim. */
    suspend fun templates(
        cursor: String?,
        limit: Int = DEFAULT_LIMIT,
    ): Page<ChecklistTemplateSummaryResponse> {
        val page =
            executor
                .execute { checklists.listChecklistTemplates(null, true, cursor, limit, it.headers) }
                .value
        return Page(page.items, page.nextCursor.valueOrNull())
    }

    /** Uma página das execuções, da mais nova à mais antiga; `nextCursor` em branco é o fim. */
    suspend fun executions(
        filter: ChecklistExecutionFilter,
        cursor: String?,
        limit: Int = DEFAULT_LIMIT,
    ): Page<ChecklistExecutionSummaryResponse> {
        val status = filter.status?.let { ListChecklistExecutionsParamStatus.valueOf(it.name) }
        val page =
            executor
                .execute {
                    checklists.listChecklistExecutions(
                        status = status,
                        businessDate = filter.businessDate?.toApi(),
                        cursor = cursor,
                        limit = limit,
                        block = it.headers,
                    )
                }.value
        return Page(page.items, page.nextCursor.valueOrNull())
    }

    /** A execução com as respostas, a versão usada e o `ETag`; sem `ETag`, `IncompatibleResponse`. */
    suspend fun execution(id: String): ChecklistExecutionVersion {
        val executionId = uuidOf(id)
        return versionOf(executor.execute { checklists.getChecklistExecution(executionId, it.headers) })
    }

    /**
     * Inicia uma execução avulsa do modelo, com a última versão publicada; o executor é o usuário. Com [roomId], a UH
     * é o sujeito da execução (aparece no histórico da UH); sem ele, vai sem sujeito.
     */
    suspend fun start(
        templateId: String,
        roomId: String? = null,
    ): ChecklistExecutionVersion {
        val template = uuidOf(templateId)
        val subject = roomId?.let { ChecklistSubjectDto(id = uuidOf(it), type = ROOM_SUBJECT_TYPE) }
        val request =
            StartChecklistExecutionRequest(templateId = Option.Some(template), subject = optionOf(subject))
        return versionOf(executor.execute { checklists.startChecklistExecution(request, it.headers) })
    }

    /** Assume a execução pendente de uma rotina; outro candidato antes: `409 CHECKLIST_EXECUTION_ALREADY_STARTED`. */
    suspend fun startScheduled(id: String): ChecklistExecutionVersion {
        val executionId = uuidOf(id)
        return versionOf(executor.execute { checklists.startScheduledChecklistExecution(executionId, it.headers) })
    }

    /**
     * Substitui as respostas pela lista dada, com o `ETag` de [current] no `If-Match`; `ETag` em branco lança
     * `LocalValidationException` antes da rede. O `400` com erros de campo vira [ChecklistAnswersRejected], com a
     * posição de cada erro traduzida para o `itemKey` da lista enviada.
     */
    suspend fun replaceAnswers(
        current: ChecklistExecutionVersion,
        answers: List<ChecklistAnswer>,
    ): ChecklistExecutionVersion {
        if (current.etag.isBlank()) throw LocalValidationException("versão da execução sem ETag")
        val executionId = current.detail.execution.id
        val request = ReplaceChecklistAnswersRequest(answers.map(::dtoOf))
        return try {
            versionOf(
                executor.execute {
                    checklists.replaceChecklistAnswers(executionId, current.etag, request, it.headers)
                },
            )
        } catch (e: ApiError.Problem) {
            throw rejectionOrSelf(e, answers)
        }
    }

    /**
     * Conclui a execução. `422 CHECKLIST_REQUIRED_ITEMS_MISSING` com as chaves legíveis vira
     * [ChecklistCompletion.ItemsMissing] (ilegíveis, o problema sobe); `409 CHECKLIST_EXECUTION_ALREADY_COMPLETED`
     * vira [ChecklistCompletion.AlreadyCompleted]. Os outros erros sobem como `ApiError`.
     */
    suspend fun complete(id: String): ChecklistCompletion {
        val executionId = uuidOf(id)
        return try {
            ChecklistCompletion.Completed(
                executor.execute { checklists.completeChecklistExecution(executionId, it.headers) }.value,
            )
        } catch (e: ApiError.Problem) {
            when (e.code) {
                ALREADY_COMPLETED -> ChecklistCompletion.AlreadyCompleted
                REQUIRED_ITEMS_MISSING -> missingItemsOf(e)?.let(ChecklistCompletion::ItemsMissing) ?: throw e
                else -> throw e
            }
        }
    }

    /**
     * Envia a foto com a [clientFileId] da escolha (repetir a mesma não duplica o arquivo) e devolve o `fileId`.
     * Extensão fora de `jpg`/`jpeg`/`png` e foto acima de 10 MB lançam `LocalValidationException` antes da rede. O
     * multipart leva `foto.<extensão>`, nunca o nome do arquivo do usuário.
     */
    suspend fun uploadPhoto(
        input: PhotoUpload,
        clientFileId: String,
    ): String {
        val extension = input.extension.lowercase()
        val contentType = PHOTO_TYPES[extension] ?: throw LocalValidationException("extensão de foto inválida")
        if (input.bytes.size > MAX_PHOTO_BYTES) throw LocalValidationException("foto acima de 10 MB")
        val file = FileUpload("foto.$extension", input.bytes, contentType)
        return executor
            .execute { files.uploadFile(clientFileId, file, PHOTO_PURPOSE, it.headers) }
            .value.id
            .toString()
    }

    /**
     * Baixa a foto em memória (teto de 20 MB) pela URL que o servidor emite: a direta ao armazenamento (a finalidade
     * não é sensível), pedida sem a sessão, ou a `…/content?token=`. A URL, a assinatura e o `token` nunca vão a
     * mensagem nem causa.
     */
    suspend fun downloadPhoto(fileId: String): ByteArray =
        downloadSignedOrDirect(files, executor, storage, uuidOf(fileId), MAX_PHOTO_CONTENT_BYTES).bytes

    private fun versionOf(response: ApiResponse<ChecklistExecutionResponse>): ChecklistExecutionVersion {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return ChecklistExecutionVersion(response.value, etag)
    }

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")
}

/**
 * As chaves de `missingItems` do `422 CHECKLIST_REQUIRED_ITEMS_MISSING`, ou `null` se o problema não é esse ou a
 * extensão é ilegível (ausente, não lista, item que não é texto). A conclusão da tarefa de governança devolve o
 * mesmo problema e o lê por aqui.
 */
internal fun missingItemsOf(error: ApiError.Problem): List<String>? {
    val items = (error.extensions["missingItems"] as? JsonArray).takeIf { error.code == REQUIRED_ITEMS_MISSING }
    val keys = items?.map { (it as? JsonPrimitive)?.takeIf { item -> item.isString }?.content }
    return keys?.takeIf { null !in it }?.filterNotNull()
}

private fun dtoOf(answer: ChecklistAnswer): ChecklistAnswerDto =
    ChecklistAnswerDto(
        itemKey = answer.itemKey,
        check = optionOf(answer.check?.let { ChecklistAnswerDto.Check.fromSerial(it.name) }),
        quantity = optionOf(answer.quantity?.toDouble()),
        number = optionOf(answer.number?.toDouble()),
        text = optionOf(answer.text),
        choice = optionOf(answer.choice),
        choices = optionOf(answer.choices),
        photoFileId = optionOf(answer.photoFileId?.let(::photoUuidOf)),
        note = optionOf(answer.note),
    )

private fun photoUuidOf(id: String): Uuid =
    Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id de foto inválido")

internal fun <T> optionOf(value: T?): Option<T?> = if (value == null) Option.Undefined else Option.Some(value)

/** O `400` com erros de campo vira a recusa por item; os outros problemas sobem como estão. */
private fun rejectionOrSelf(
    error: ApiError.Problem,
    sent: List<ChecklistAnswer>,
): Exception =
    if (error.status != BAD_REQUEST || error.fieldErrors.isEmpty()) error else rejectionOf(error.fieldErrors, sent)

/** Cada erro com posição na lista enviada vai à chave dessa resposta (vale o primeiro); os outros, a `general`. */
internal fun rejectionOf(
    errors: List<FieldError>,
    sent: List<ChecklistAnswer>,
): ChecklistAnswersRejected {
    val byItemKey = linkedMapOf<String, String>()
    val general = mutableListOf<String>()
    for (error in errors) {
        val index =
            ANSWER_FIELD
                .find(error.field)
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull()
        val message = messageOf(error)
        val key = index?.let { sent.getOrNull(it) }?.itemKey
        if (key == null) general += message else byItemKey.putIfAbsent(key, message)
    }
    return ChecklistAnswersRejected(byItemKey, general)
}

/** A mensagem do código no catálogo; código desconhecido mostra a mensagem do servidor, se for texto de pessoa. */
private fun messageOf(error: FieldError): String =
    ErrorCatalog.message(error.code)
        ?: error.message.takeIf(ErrorCatalog::isShowableDetail)
        ?: ErrorCatalog.GENERIC_MESSAGE

private fun Option<String?>.valueOrNull(): String? = (this as? Option.Some)?.value?.takeIf { it.isNotBlank() }
