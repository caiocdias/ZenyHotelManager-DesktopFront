package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.account.AccessText
import com.zeny.desktop.core.facade.AuditFilter
import com.zeny.desktop.core.facade.UserNames
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.AuditEntryResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import java.time.LocalDate
import java.time.ZoneId

private const val PAGE_SIZE = 50

/** Quem agiu, no filtro: todos, o sistema (entrada sem usuário) ou um usuário. */
sealed interface AuditActor {
    val label: String

    data object Everyone : AuditActor {
        override val label: String = AuditText.ALL_ACTORS
    }

    data object System : AuditActor {
        override val label: String = AuditText.SYSTEM
    }

    data class User(
        val id: String,
        val name: String,
    ) : AuditActor {
        override val label: String get() = name
    }
}

/** Uma linha da lista, já em texto de pessoa; [entry] guarda a entrada para o detalhe. */
data class AuditRow(
    val id: String,
    val whenText: String,
    val actor: String,
    val action: String,
    val resource: String,
    val result: String,
    val entry: AuditEntryResponse,
)

/** Os valores antes e depois da entrada aberta, em linhas "campo: valor". */
data class AuditDetail(
    val row: AuditRow,
    val before: List<AuditValueLine>,
    val after: List<AuditValueLine>,
)

/**
 * A seção "Auditoria": as entradas da trilha, das mais novas para as mais antigas, com "Carregar mais" pelo cursor.
 * Os filtros são o período (`dd/MM/aaaa` no fuso do hotel; o dia final entra inteiro, o `to` é o início do dia
 * seguinte), quem agiu e o recurso (tipo e id opcional, que exige o tipo). Período inválido, fim antes do início e id
 * sem tipo são recusados no campo, sem rede. "Sistema" filtra as entradas sem usuário na tela, página a página. A
 * resposta de uma leitura superada é descartada. Os valores `***` ficam mascarados.
 */
@Suppress("TooManyFunctions") // uma função por filtro e por ação da tela
class AuditState(
    private val source: AuditSource,
    scope: CoroutineScope,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var generation = 0
    private var closed = false
    private var zone: ZoneId? = null
    private var names: UserNames? = null
    private var shown: AuditFilter? = null
    private var shownActor: AuditActor = AuditActor.Everyone
    private var cursor: String? = null

    var fromText by mutableStateOf("")
        private set
    var toText by mutableStateOf("")
        private set
    var fromError by mutableStateOf<String?>(null)
        private set
    var toError by mutableStateOf<String?>(null)
        private set
    var actor by mutableStateOf<AuditActor>(AuditActor.Everyone)
        private set
    var entityType by mutableStateOf<String?>(null)
        private set
    var entityId by mutableStateOf("")
        private set
    var entityIdError by mutableStateOf<String?>(null)
        private set

    /** Os usuários do filtro "Quem agiu"; vazio sem `iam.users.read`. */
    var actors by mutableStateOf<List<AuditActor.User>>(emptyList())
        private set
    var rows by mutableStateOf<List<AuditRow>>(emptyList())
        private set
    var hasMore by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var detail by mutableStateOf<AuditDetail?>(null)
        private set

    init {
        ownScope.launch {
            val users = readOr(emptyList()) { source.users() }
            actors = users.map { AuditActor.User(it.id.toString(), it.name) }.sortedBy { it.name.lowercase() }
        }
        search()
    }

    fun onFromText(text: String) {
        fromText = text
        fromError = null
    }

    fun onToText(text: String) {
        toText = text
        toError = null
    }

    fun chooseActor(choice: AuditActor) {
        actor = choice
    }

    fun chooseEntityType(type: String?) {
        entityType = type
        entityIdError = null
    }

    fun onEntityId(text: String) {
        entityId = text
        entityIdError = null
    }

    /** Lê a primeira página com os filtros digitados; um campo recusado não pede nada. */
    fun search() {
        if (closed) return
        val range = checkedRange()
        val type = entityType
        val id = entityId.trim().takeIf { it.isNotEmpty() }
        if (id != null && type == null) entityIdError = AuditText.ID_NEEDS_TYPE
        if (range == null || entityIdError != null) return
        val chosen = actor
        val base = AuditFilter((chosen as? AuditActor.User)?.id, type, id, null, null)
        val mine = ++generation
        loading = true
        error = null
        detail = null
        ownScope.launch { read(mine, range, base, chosen) }
    }

    /** A próxima página, com os mesmos filtros da busca que a abriu. */
    fun loadMore() {
        val filter = shown
        val next = cursor
        if (closed || loading) return
        if (filter != null && next != null) {
            val mine = ++generation
            loading = true
            error = null
            ownScope.launch { fetch(mine, next, filter, shownActor, append = true) }
        }
    }

    fun select(row: AuditRow) {
        detail = AuditDetail(row, valuesOf(row.entry.before), valuesOf(row.entry.after))
    }

    fun closeDetail() {
        detail = null
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "AuditState(rows=${rows.size}, loading=$loading)"

    /** O período digitado como dias locais, ou `null` (com o erro no campo) quando recusado. */
    private fun checkedRange(): AuditRange? {
        val check = checkPeriod(fromText, toText)
        fromError = check.fromError
        toError = check.toError
        return check.range
    }

    private suspend fun read(
        mine: Int,
        range: AuditRange,
        base: AuditFilter,
        chosen: AuditActor,
    ) {
        try {
            val at = hotelZone()
            val filter =
                base.copy(
                    from = range.start?.let { it.atStartOfDay(at).toInstant() },
                    to = range.end?.let { it.plusDays(1).atStartOfDay(at).toInstant() },
                )
            fetch(mine, null, filter, chosen, append = false)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            fail(mine, e)
        }
    }

    private suspend fun fetch(
        mine: Int,
        cursor: String?,
        filter: AuditFilter,
        chosen: AuditActor,
        append: Boolean,
    ) {
        try {
            val page = source.entries(filter, cursor, PAGE_SIZE)
            val known = names ?: readOr(null) { source.userNames() }?.also { names = it }
            val at = hotelZone()
            currentCoroutineContext().ensureActive()
            if (mine != generation) return
            val fresh =
                page.items
                    .filter { chosen !is AuditActor.System || it.userId.valueOrNull() == null }
                    .map { rowOf(it, known, at) }
            rows = if (append) rows + fresh else fresh
            shown = filter
            shownActor = chosen
            this.cursor = page.nextCursor
            hasMore = page.nextCursor != null
            loading = false
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            fail(mine, e)
        }
    }

    private suspend fun fail(
        mine: Int,
        e: Exception,
    ) {
        currentCoroutineContext().ensureActive()
        if (mine != generation) return
        error = e.asApiError().userMessage
        loading = false
    }

    /** O fuso do hotel, lido uma vez com sucesso; sem ele, o do computador. */
    private suspend fun hotelZone(): ZoneId {
        zone?.let { return it }
        return readOr(null) { source.hotelZone() }?.also { zone = it } ?: ZoneId.systemDefault()
    }
}

/** O período em dias locais do hotel: o [end] entra inteiro (o `to` do servidor é o início do dia seguinte). */
private class AuditRange(
    val start: LocalDate?,
    val end: LocalDate?,
)

private class PeriodCheck(
    val range: AuditRange?,
    val fromError: String?,
    val toError: String?,
)

/** Lê os dois campos de data; data inválida e fim antes do início são recusados no campo, sem rede. */
private fun checkPeriod(
    fromText: String,
    toText: String,
): PeriodCheck {
    val from = DateInput.parse(fromText.trim())
    val to = DateInput.parse(toText.trim())
    val start = (from as? InputResult.Valid)?.value?.value
    val end = (to as? InputResult.Valid)?.value?.value
    val fromError = if (from is InputResult.Invalid) AuditText.INVALID_DATE else null
    var toError = if (to is InputResult.Invalid) AuditText.INVALID_DATE else null
    if (start != null && end != null && end.isBefore(start)) toError = AuditText.END_BEFORE_START
    val range = if (fromError == null && toError == null) AuditRange(start, end) else null
    return PeriodCheck(range, fromError, toError)
}

private fun rowOf(
    entry: AuditEntryResponse,
    known: UserNames?,
    at: ZoneId,
): AuditRow {
    val type = entry.entityType.valueOrNull()
    val id = entry.entityId.valueOrNull()
    return AuditRow(
        id = entry.id.toString(),
        whenText = AccessText.dateTime(entry.occurredAt, at),
        actor = actorOf(entry.userId.valueOrNull()?.toString(), known),
        action = AuditText.action(entry.action),
        resource =
            when {
                type == null -> AuditText.NO_RESOURCE
                id == null -> AuditText.entityType(type)
                else -> "${AuditText.entityType(type)} · $id"
            },
        result = AuditText.result(entry.outcome, entry.errorCode.valueOrNull()),
        entry = entry,
    )
}

private fun actorOf(
    userId: String?,
    known: UserNames?,
): String =
    when {
        userId == null -> AuditText.SYSTEM
        known == null -> AuditText.UNKNOWN_USER
        else -> known.nameOf(userId) ?: AuditText.REMOVED_USER
    }

private fun valuesOf(value: Option<JsonElement>): List<AuditValueLine> =
    AuditValues.flatten((value as? Option.Some)?.value)

private fun <T : Any> Option<T?>.valueOrNull(): T? = (this as? Option.Some)?.value
