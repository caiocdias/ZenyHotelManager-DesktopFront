package com.zeny.desktop.app.checklists

import com.zeny.desktop.app.rooms.UserNamesSource
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.ChecklistAnswer
import com.zeny.desktop.core.facade.ChecklistCompletion
import com.zeny.desktop.core.facade.ChecklistExecutionFilter
import com.zeny.desktop.core.facade.ChecklistExecutionVersion
import com.zeny.desktop.core.facade.FailedItem
import com.zeny.desktop.core.facade.LocationHistoryEntry
import com.zeny.desktop.core.facade.PhotoUpload
import com.zeny.desktop.core.facade.ReportPeriod
import com.zeny.desktop.core.facade.TemplateCompliance
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.pdf.OpenFileChooser
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse
import com.zeny.desktop.sdk.model.ChecklistTemplateSummaryResponse
import kotlin.coroutines.CoroutineContext

/** Quantas páginas de modelos ativos a área lê no máximo (50 por página). */
private const val MAX_TEMPLATE_PAGES = 20

/** Uma UH que o histórico por UH oferece: o número na tela, o id no pedido. */
data class RoomChoice(
    val id: String,
    val number: String,
)

/**
 * O que a área "Checklists" usa do servidor: os modelos ativos, as execuções, o início (avulso ou de rotina), a troca
 * das respostas com `If-Match`, a conclusão, a foto dos itens, os nomes dos executores, o fuso do hotel, os
 * relatórios (conformidade, itens mais reprovados e histórico de uma UH) e as UHs ativas. Os erros vêm como
 * `ApiError`; a troca das respostas lança `ChecklistAnswersRejected` no `400` por item.
 */
@Suppress("TooManyFunctions") // uma função por operação da fachada que a área usa
interface ChecklistsSource : UserNamesSource {
    /** Uma página dos modelos ativos, em ordem de nome. */
    suspend fun templates(cursor: String?): Page<ChecklistTemplateSummaryResponse>

    /** Uma página das execuções do [filter], da mais nova à mais antiga. */
    suspend fun executions(
        filter: ChecklistExecutionFilter,
        cursor: String?,
    ): Page<ChecklistExecutionSummaryResponse>

    suspend fun execution(id: String): ChecklistExecutionVersion

    suspend fun start(templateId: String): ChecklistExecutionVersion

    suspend fun startScheduled(id: String): ChecklistExecutionVersion

    suspend fun replaceAnswers(
        current: ChecklistExecutionVersion,
        answers: List<ChecklistAnswer>,
    ): ChecklistExecutionVersion

    suspend fun complete(id: String): ChecklistCompletion

    suspend fun uploadPhoto(
        photo: PhotoUpload,
        clientFileId: String,
    ): String

    suspend fun downloadPhoto(fileId: String): ByteArray

    /** O dia do hotel, pelo fuso em que as horas aparecem. */
    suspend fun businessDay(): BusinessDay

    /** A conformidade por modelo das execuções concluídas no [period]. */
    suspend fun compliance(period: ReportPeriod): List<TemplateCompliance>

    /** Os itens com reprovação no [period], do mais reprovado ao menos. */
    suspend fun failedItems(period: ReportPeriod): List<FailedItem>

    /** Uma página do histórico da UH [roomId] no [period], da mais recente à mais antiga. */
    suspend fun locationHistory(
        roomId: String,
        period: ReportPeriod,
        cursor: String?,
    ): Page<LocationHistoryEntry>

    /** As UHs ativas, em ordem natural do número (`rooms.status.read`). */
    suspend fun rooms(): List<RoomChoice>
}

/**
 * A foto dos itens ligada à casca: a escolha pelo seletor nativo [chooser] (no contexto [ui]) com a leitura segura
 * (no [io]), e o envio e o download pela [source].
 */
fun photoPortOf(
    source: ChecklistsSource,
    chooser: OpenFileChooser,
    ui: CoroutineContext,
    io: CoroutineContext,
): PhotoPort =
    object : PhotoPort {
        override suspend fun pick(): PhotoPick = pickPhotoFrom(chooser, ui, io)

        override suspend fun upload(
            photo: PhotoUpload,
            clientFileId: String,
        ): String = source.uploadPhoto(photo, clientFileId)

        override suspend fun download(fileId: String): ByteArray = source.downloadPhoto(fileId)

        override fun toString(): String = "PhotoPort"
    }

/** Os modelos ativos, todas as páginas (até [MAX_TEMPLATE_PAGES]), em ordem de nome. */
internal suspend fun ChecklistsSource.activeTemplates(): List<ChecklistTemplateSummaryResponse> {
    val read = mutableListOf<ChecklistTemplateSummaryResponse>()
    var cursor: String? = null
    var pages = 0
    do {
        val page = templates(cursor)
        read += page.items
        cursor = page.nextCursor
        pages++
    } while (cursor != null && pages < MAX_TEMPLATE_PAGES)
    return read
}
