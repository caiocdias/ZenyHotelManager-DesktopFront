package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.FnrhSettingsInput
import com.zeny.desktop.core.facade.FnrhSubmissionPage
import com.zeny.desktop.core.facade.FnrhSubmissionStatus
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.UserNames
import com.zeny.desktop.sdk.model.FnrhDomainValueResponse
import com.zeny.desktop.sdk.model.FnrhDomainsRefreshResponse
import com.zeny.desktop.sdk.model.FnrhRequesterResponse
import com.zeny.desktop.sdk.model.FnrhSettingsResponse
import com.zeny.desktop.sdk.model.FnrhStatusResponse
import com.zeny.desktop.sdk.model.FnrhSubmissionResponse
import com.zeny.desktop.sdk.model.UserResponse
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

internal const val FNRH_USER_BIA = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f11"
internal const val FNRH_USER_GONE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f12"

/** A configuração como o servidor devolve: o CPF padrão mascarado (`cpf` = final) e a senha só como `passwordSet`. */
internal fun fnrhSettings(
    enabled: Boolean = false,
    environment: String = "HOMOLOGATION",
    username: String? = "hotel",
    passwordSet: Boolean = true,
    cpfTail: String? = "25",
): FnrhSettingsResponse {
    val cpf = cpfTail?.let { ""","defaultRequesterCpf":"***.***.***-$it"""" }.orEmpty()
    val user = username?.let { ""","username":"$it"""" }.orEmpty()
    return Json.decodeFromString(
        """{"enabled":$enabled,"environment":"$environment","passwordSet":$passwordSet$cpf$user}""",
    )
}

internal fun fnrhRequester(
    userId: String,
    tail: String = "25",
): FnrhRequesterResponse = Json.decodeFromString("""{"cpf":"***.***.***-$tail","userId":"$userId"}""")

internal fun fnrhDomainValue(
    code: String,
    label: String,
): FnrhDomainValueResponse = Json.decodeFromString("""{"code":"$code","label":"$label"}""")

internal fun fnrhRefresh(vararg counts: Pair<String, Int>): FnrhDomainsRefreshResponse =
    Json.decodeFromString(
        """{"domains":[${counts.joinToString(",") { """{"count":${it.second},"domain":"${it.first}"}""" }}]}""",
    )

internal class FakeFnrhSource(
    var status: FnrhStatusResponse = fnrhStatus(),
    var pages: Map<String?, FnrhSubmissionPage> =
        mapOf(null to FnrhSubmissionPage(listOf(fnrhSubmission(1)), null)),
    var zone: ZoneId? = ZoneId.of("America/Sao_Paulo"),
    var settings: FnrhSettingsResponse = fnrhSettings(),
    var requesters: List<FnrhRequesterResponse> =
        listOf(fnrhRequester(FNRH_USER_BIA), fnrhRequester(FNRH_USER_GONE, "77")),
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

    var etag = "\"1\""
    val updates = mutableListOf<Pair<String, FnrhSettingsInput>>()
    val clears = mutableListOf<String>()
    var settingsFailure: Exception? = null
    var writeFailure: Exception? = null
    var settingsReads = 0
    var users: List<UserResponse> = listOf(auditUser(FNRH_USER_BIA, "Bia"))
    val setRequesters = mutableListOf<Pair<String, String>>()
    val deactivations = mutableListOf<String>()
    var requesterFailure: Exception? = null
    var namesFailure: Exception? = null
    var domainValues: Map<String, List<FnrhDomainValueResponse>> = emptyMap()
    var refresh: FnrhDomainsRefreshResponse = fnrhRefresh("transport-modes" to 3)
    var refreshFailure: Exception? = null
    val domainReads = mutableListOf<String>()
    var refreshes = 0

    /** Depois da escrita, o servidor passa a devolver esta configuração e esta versão. */
    var afterWrite: FnrhSettingsResponse? = null

    override suspend fun settings(): RegistryVersion<FnrhSettingsResponse> {
        settingsReads++
        settingsFailure?.let { throw it }
        return RegistryVersion(settings, etag)
    }

    override suspend fun updateSettings(
        etag: String,
        input: FnrhSettingsInput,
    ): RegistryVersion<FnrhSettingsResponse> {
        updates += etag to input
        return written()
    }

    override suspend fun clearCredentials(etag: String): RegistryVersion<FnrhSettingsResponse> {
        clears += etag
        return written()
    }

    private fun written(): RegistryVersion<FnrhSettingsResponse> {
        writeFailure?.let { throw it }
        afterWrite?.let { settings = it }
        etag = "\"${etag.trim('"').toInt() + 1}\""
        return RegistryVersion(settings, etag)
    }

    override suspend fun requesters(): List<FnrhRequesterResponse> {
        requesterFailure?.let { throw it }
        return requesters
    }

    override suspend fun setRequester(
        userId: String,
        cpf: String,
    ): FnrhRequesterResponse {
        setRequesters += userId to cpf
        requesterFailure?.let { throw it }
        return fnrhRequester(userId, cpf.takeLast(2)).also { requesters = requesters + it }
    }

    override suspend fun deactivateRequester(userId: String) {
        deactivations += userId
        requesterFailure?.let { throw it }
        requesters = requesters.filter { it.userId.toString() != userId }
    }

    override suspend fun domainValues(domain: String): List<FnrhDomainValueResponse> {
        domainReads += domain
        return domainValues[domain].orEmpty()
    }

    override suspend fun refreshDomains(): FnrhDomainsRefreshResponse {
        refreshes++
        refreshFailure?.let { throw it }
        return refresh
    }

    override suspend fun users(): List<UserResponse> = users

    override suspend fun userNames(): UserNames =
        namesFailure?.let { throw it } ?: UserNames::class.java
            .getDeclaredConstructor(Map::class.java)
            .apply { isAccessible = true }
            .newInstance(users.associate { it.id.toString() to it.name })
}
