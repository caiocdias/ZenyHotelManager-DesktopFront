package com.zeny.desktop.app.account

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.sdk.model.SessionResponse
import java.time.ZoneId
import kotlin.uuid.Uuid

internal const val SESSION_A = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c0a"
internal const val SESSION_B = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c0b"
internal const val SESSION_C = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c0c"

internal fun sessionOf(
    id: String,
    device: String = "Balcão",
    current: Boolean = false,
    createdAt: String = "2026-11-28T15:30:00Z",
) = SessionResponse(
    createdAt = createdAt,
    current = current,
    deviceId = "dev-$id",
    deviceName = device,
    expiresAt = "2026-12-28T15:30:00Z",
    id = Uuid.parse(id),
    lastSeenAt = "2026-11-28T16:45:00Z",
)

/** Uma [MySessionsSource] em memória: a lista que o servidor tem, as revogações pedidas e a falha a lançar. */
internal class FakeMySessionsSource(
    var sessions: List<SessionResponse> = emptyList(),
    var zone: ZoneId? = ZoneId.of("America/Sao_Paulo"),
) : MySessionsSource {
    var listCalls = 0
    val revoked = mutableListOf<String>()
    var revokeFailure: ApiError? = null
    var listFailure: ApiError? = null

    override suspend fun mySessions(): List<SessionResponse> {
        listCalls++
        listFailure?.let { throw it }
        return sessions
    }

    override suspend fun revokeMySession(sessionId: String) {
        revokeFailure?.let { throw it }
        revoked += sessionId
        sessions = sessions.filterNot { it.id.toString() == sessionId }
    }

    override suspend fun hotelZone(): ZoneId? = zone
}
