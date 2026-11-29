package com.zeny.desktop.core.facade

import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.sdk.client.FNRHApi
import com.zeny.desktop.sdk.model.FnrhStatusResponse
import com.zeny.desktop.sdk.model.FnrhSubmissionResponse
import com.zeny.desktop.sdk.model.ListFnrhSubmissionsParamStatus
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

private const val FNRH_PAGE_SIZE = 50

/** As situações de uma submissão à FNRH, para o filtro da fila. */
enum class FnrhSubmissionStatus(
    internal val wire: ListFnrhSubmissionsParamStatus,
) {
    PENDING(ListFnrhSubmissionsParamStatus.PENDING),
    SENT(ListFnrhSubmissionsParamStatus.SENT),
    FAILED(ListFnrhSubmissionsParamStatus.FAILED),
    INVALID(ListFnrhSubmissionsParamStatus.INVALID),
    CANCELLED(ListFnrhSubmissionsParamStatus.CANCELLED),
    DISMISSED(ListFnrhSubmissionsParamStatus.DISMISSED),
}

/** Uma página da fila, da mais antiga à mais nova; [nextCursor] nulo é a última. */
data class FnrhSubmissionPage(
    val items: List<FnrhSubmissionResponse>,
    val nextCursor: String?,
)

/** A FNRH: o status e a fila de envio (`fnrh.submissions.read`); `retry` e `dismiss` pedem `...manage`. */
class FnrhFacade internal constructor(
    private val fnrh: FNRHApi,
    private val executor: ApiExecutor,
) {
    suspend fun status(): FnrhStatusResponse = executor.execute { fnrh.getFnrhStatus(it.headers) }.value

    suspend fun submissions(
        status: FnrhSubmissionStatus?,
        cursor: String?,
        limit: Int = FNRH_PAGE_SIZE,
    ): FnrhSubmissionPage {
        val page =
            executor.execute { fnrh.listFnrhSubmissions(status?.wire, cursor, limit, it.headers) }.value
        val next = (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }
        return FnrhSubmissionPage(page.items, next)
    }

    /** Devolve a submissão `FAILED` ou `INVALID` à fila; outra situação é `409 FNRH_SUBMISSION_NOT_RETRYABLE`. */
    suspend fun retry(id: String): FnrhSubmissionResponse {
        val uuid = Uuid.parse(id)
        return executor.execute { fnrh.retryFnrhSubmission(uuid, it.headers) }.value
    }

    /** Descarta a submissão `FAILED` ou `INVALID`; outra situação é `409 FNRH_SUBMISSION_NOT_DISMISSABLE`. */
    suspend fun dismiss(id: String): FnrhSubmissionResponse {
        val uuid = Uuid.parse(id)
        return executor.execute { fnrh.dismissFnrhSubmission(uuid, it.headers) }.value
    }
}
