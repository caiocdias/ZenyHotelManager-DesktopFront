package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.FnrhSubmissionPage
import com.zeny.desktop.core.facade.FnrhSubmissionStatus
import com.zeny.desktop.sdk.model.FnrhStatusResponse
import com.zeny.desktop.sdk.model.FnrhSubmissionResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import java.time.ZoneId

internal const val FNRH_RESERVATION_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
internal const val FNRH_GUEST_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f02"

internal fun fnrhId(n: Int) = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a${n.toString().padStart(2, '0')}"

/** Uma submissão como o servidor devolve; [errors] são pares campo e código. */
internal fun fnrhSubmission(
    n: Int,
    status: String = "FAILED",
    operation: String = "CHECK_IN",
    lastFailure: String? = "UNAVAILABLE",
    errors: List<Pair<String, String>> = emptyList(),
): FnrhSubmissionResponse {
    val errorJson =
        errors.joinToString(",") {
            """{"code":"${it.second}","field":"${it.first}","guestId":"$FNRH_GUEST_ID"}"""
        }
    val failureJson = lastFailure?.let { ""","lastFailure":"$it"""" }.orEmpty()
    return Json.decodeFromString(
        """{"attempts":2,"createdAt":"2026-11-10T12:00:00Z","errors":[$errorJson],"id":"${fnrhId(n)}",
        "nextAttemptAt":"2026-11-10T12:05:00Z","operation":"$operation","reservationCode":"R-$n",
        "reservationId":"$FNRH_RESERVATION_ID","status":"$status"$failureJson}""",
    )
}

@Suppress("LongParameterList") // um parâmetro por campo que os testes variam
internal fun fnrhStatus(
    configured: Boolean = true,
    enabled: Boolean = true,
    environment: String = "HOMOLOGATION",
    lastSuccessAt: String? = "2026-11-10T12:00:00Z",
    lastFailureAt: String? = "2026-11-10T13:00:00Z",
    lastFailureOutcome: String? = "UNAVAILABLE",
): FnrhStatusResponse {
    val extra =
        listOfNotNull(
            lastSuccessAt?.let { """"lastSuccessAt":"$it"""" },
            lastFailureAt?.let { """"lastFailureAt":"$it"""" },
            lastFailureOutcome?.let { """"lastFailureOutcome":"$it"""" },
        ).joinToString(",").let { if (it.isEmpty()) "" else ",$it" }
    return Json.decodeFromString(
        """{"configured":$configured,"enabled":$enabled,"environment":"$environment"$extra}""",
    )
}

internal class FakeFnrhSource(
    var status: FnrhStatusResponse = fnrhStatus(),
    var pages: Map<String?, FnrhSubmissionPage> =
        mapOf(null to FnrhSubmissionPage(listOf(fnrhSubmission(1)), null)),
    var zone: ZoneId? = ZoneId.of("America/Sao_Paulo"),
) : FnrhSource {
    val filters = mutableListOf<FnrhSubmissionStatus?>()
    val cursors = mutableListOf<String?>()
    val retries = mutableListOf<String>()
    val dismissals = mutableListOf<String>()
    var statusFailure: Exception? = null
    var listFailure: Exception? = null
    var actionFailure: Exception? = null
    var actionResult: FnrhSubmissionResponse = fnrhSubmission(1, status = "PENDING", lastFailure = null)

    /** Com um portão, `retry` e `dismiss` só respondem quando o teste o libera. */
    var gate: CompletableDeferred<Unit>? = null
    val reads get() = filters.size

    override suspend fun status(): FnrhStatusResponse = statusFailure?.let { throw it } ?: status

    override suspend fun submissions(
        status: FnrhSubmissionStatus?,
        cursor: String?,
        limit: Int,
    ): FnrhSubmissionPage {
        listFailure?.let { throw it }
        filters += status
        cursors += cursor
        return pages.getValue(cursor)
    }

    override suspend fun retry(id: String): FnrhSubmissionResponse {
        retries += id
        return act()
    }

    override suspend fun dismiss(id: String): FnrhSubmissionResponse {
        dismissals += id
        return act()
    }

    private suspend fun act(): FnrhSubmissionResponse {
        gate?.await()
        actionFailure?.let { throw it }
        return actionResult
    }

    override suspend fun hotelZone(): ZoneId? = zone
}
