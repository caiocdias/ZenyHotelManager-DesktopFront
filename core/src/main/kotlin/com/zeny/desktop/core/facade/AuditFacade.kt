package com.zeny.desktop.core.facade

import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.sdk.client.AuditApi
import com.zeny.desktop.sdk.model.AuditEntryResponse
import de.quati.kotlin.util.Option
import java.time.Instant
import kotlin.uuid.Uuid

private const val AUDIT_PAGE_SIZE = 50

/** Os filtros da trilha; [entityId] só vale com [entityType]; [from] é inclusivo e [to] exclusivo, em UTC. */
data class AuditFilter(
    val userId: String?,
    val entityType: String?,
    val entityId: String?,
    val from: Instant?,
    val to: Instant?,
)

/** Uma página da trilha, das mais recentes para as mais antigas; [nextCursor] nulo é a última. */
data class AuditPage(
    val items: List<AuditEntryResponse>,
    val nextCursor: String?,
)

/** A trilha de auditoria (`audit.read`). `entityId` sem `entityType` e `userId` que não é UUID lançam antes da rede. */
class AuditFacade internal constructor(
    private val audit: AuditApi,
    private val executor: ApiExecutor,
) {
    suspend fun entries(
        filter: AuditFilter,
        cursor: String?,
        limit: Int = AUDIT_PAGE_SIZE,
    ): AuditPage {
        val type = filter.entityType?.takeIf { it.isNotBlank() }
        val id = filter.entityId?.takeIf { it.isNotBlank() }
        if (id != null && type == null) throw LocalValidationException("o id do recurso exige o tipo")
        val user =
            filter.userId?.let { Uuid.parseOrNull(it) ?: throw LocalValidationException("id de usuário inválido") }
        val from = filter.from?.toString()
        val to = filter.to?.toString()
        val page =
            executor
                .execute { audit.listAuditEntries(user, type, id, from, to, cursor, limit, it.headers) }
                .value
        val next = (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }
        return AuditPage(page.items, next)
    }
}
