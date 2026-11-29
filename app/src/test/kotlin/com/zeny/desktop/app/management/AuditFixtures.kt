package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.AuditFilter
import com.zeny.desktop.core.facade.AuditPage
import com.zeny.desktop.core.facade.UserNames
import com.zeny.desktop.sdk.model.AuditEntryResponse
import com.zeny.desktop.sdk.model.UserResponse
import de.quati.kotlin.util.Option
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.time.ZoneId
import kotlin.uuid.Uuid

internal const val AUDIT_USER_BIA = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
internal const val AUDIT_USER_GONE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d02"

@Suppress("LongParameterList") // um parâmetro por campo que os testes variam
internal fun auditEntry(
    n: Int,
    action: String = "iam.user.create",
    userId: String? = AUDIT_USER_BIA,
    outcome: AuditEntryResponse.Outcome = AuditEntryResponse.Outcome.SUCCEEDED,
    errorCode: String? = null,
    after: String? = null,
) = AuditEntryResponse(
    action = action,
    after = after?.let { Option.Some<JsonElement>(Json.parseToJsonElement(it)) } ?: Option.Undefined,
    entityId = Option.Some("e$n"),
    entityType = Option.Some("iam.user"),
    errorCode = Option.Some(errorCode),
    id = Uuid.parse("0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e${n.toString().padStart(2, '0')}"),
    occurredAt = "2026-11-10T12:00:00Z",
    outcome = outcome,
    userId = Option.Some(userId?.let { Uuid.parse(it) }),
)

internal fun auditUser(
    id: String,
    name: String,
): UserResponse =
    Json.decodeFromString(
        """{"active":true,"administrator":false,"createdAt":"2026-01-01T00:00:00Z","hasPin":false,"id":"$id",
        "login":"${name.lowercase()}","name":"$name","passwordChangeRequired":false,"roles":[],
        "updatedAt":"2026-01-01T00:00:00Z"}""",
    )

internal class FakeAuditSource(
    var pages: List<AuditPage> = listOf(AuditPage(listOf(auditEntry(1)), null)),
    var zone: ZoneId? = ZoneId.of("America/Sao_Paulo"),
    var users: List<UserResponse> = listOf(auditUser(AUDIT_USER_BIA, "Bia")),
    var failure: Exception? = null,
) : AuditSource {
    val filters = mutableListOf<AuditFilter>()
    val cursors = mutableListOf<String?>()
    val reads get() = filters.size

    override suspend fun entries(
        filter: AuditFilter,
        cursor: String?,
        limit: Int,
    ): AuditPage {
        failure?.let { throw it }
        filters += filter
        cursors += cursor
        return pages[cursor?.removePrefix("c")?.toInt() ?: 0]
    }

    override suspend fun users(): List<UserResponse> = users

    override suspend fun userNames(): UserNames =
        UserNames::class.java
            .getDeclaredConstructor(Map::class.java)
            .apply { isAccessible = true }
            .newInstance(users.associate { it.id.toString() to it.name })

    override suspend fun hotelZone(): ZoneId? = zone
}
