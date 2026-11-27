package com.zeny.desktop.app.notifications

import com.zeny.desktop.app.rooms.CurlResponse
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.PreferenceChange
import com.zeny.desktop.core.session.SessionState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.TimeSource

private const val LOAD_TIMEOUT_MILLIS = 30_000L
private const val SETTLE_TIMEOUT_MILLIS = 10_000L
private const val POLL_MILLIS = 20L
private const val LIMIT_MILLIS = 2_000L
private const val CURL_TIMEOUT_SECONDS = 60L
private const val MAX_RESTORE_STEPS = 3

/**
 * Verificação ao vivo das notificações (M6 E05), com a Recepcionista (`ZENY_LIVE_VIEWER_*`) no `CoreConnection`
 * real e o `NotificationsState`/`NotificationPreferencesState` reais numa thread só, como na UI:
 *
 * 1. a Governanta (`ZENY_LIVE_HOUSEKEEPER_*`, por `curl`: o `app` não importa cliente HTTP) leva uma UH vaga de não
 *    pronta a pronta por uma operação de governança que avisa (`notifications.room-released`: a conclusão de uma
 *    tarefa da UH, ou a aprovação da inspeção dela) e o contador da Recepcionista sobe em até 2 s, sem recarregar
 *    (critério 1, H2; o servidor não tem aviso de diferença de caixa); em seguida, "Marcar todas como lidas" zera o
 *    contador relido (critério 2);
 * 2. as preferências gravadas pelo diálogo reaparecem ao reabrir, e a verificação as devolve ao que eram (critério 3).
 *
 * A inspeção voluntária (`POST /api/v1/room-inspections`) **não** serve para o critério 1: ela só aceita a UH Limpa
 * sem inspeção pendente, que já está pronta, e a pendente recebe `409 HOUSEKEEPING_INSPECTION_USE_TASK`; por isso a
 * verificação usa uma tarefa de governança do dia que já exista para uma UH vaga (ela não publica plano nem atribui).
 * A UH volta à governança que tinha; a tarefa usada fica concluída (o servidor não desfaz).
 *
 * Pulada sem o opt-in `ZENY_LIVE_HOUSEKEEPING=1`; com ele, a falta de credencial ou de tarefa usável **falha**.
 * Credenciais só do ambiente, nunca impressas; na saída, só ids, números e contadores (título e corpo nunca).
 * Comando, só num subshell: `(set -a; . <arquivo>; set +a; ZENY_LIVE_HOUSEKEEPING=1 ./gradlew :app:test --tests
 * '*LiveNotificationsCheck' --rerun)`
 */
class LiveNotificationsCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_HOUSEKEEPING") == "1", "sem ZENY_LIVE_HOUSEKEEPING=1: verificação pulada")
    }

    @Test
    fun releasedRoomRaisesTheDeskCountWithinTwoSecondsAndReadAllZeroesIt() {
        val housekeeper =
            GovernessCurl(url.value, env("ZENY_LIVE_HOUSEKEEPER_LOGIN"), env("ZENY_LIVE_HOUSEKEEPER_PASSWORD"))
        housekeeper.login()
        try {
            withViewer { source ->
                withUi { ui, scope ->
                    val state = runBlocking(ui) { NotificationsState(source, scope) }
                    try {
                        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { state.count != null }
                        val roomReleased = runBlocking { source.preferences() }.first { it.type == ROOM_RELEASED }
                        assertTrue(roomReleased.inApp, "a Recepcionista desligou \"No painel\" da room-released")
                        val plan = housekeeper.pickReleasableTask()
                        println("LiveNotificationsCheck: tarefa ${plan.taskId} (${plan.status}), UH ${plan.roomId}")
                        val original = housekeeper.roomStatus(plan.roomId)
                        restoringAfter({ housekeeper.restore(plan.roomId, original) }) {
                            release(ui, state, housekeeper, plan)
                        }
                        readAllZeroes(ui, state, source)
                    } finally {
                        runBlocking(ui) { state.close() }
                    }
                }
            }
        } finally {
            housekeeper.logout()
        }
    }

    /**
     * Prepara a UH (Suja, se a tarefa ainda vai ser concluída) e roda os passos da tarefa; no passo que deixa a UH
     * pronta, o contador da Recepcionista tem de passar do valor de antes em até 2 s depois da resposta.
     */
    private fun release(
        ui: CoroutineDispatcher,
        state: NotificationsState,
        housekeeper: GovernessCurl,
        plan: ReleasableTask,
    ) {
        if (plan.status != "AWAITING_INSPECTION") housekeeper.makeDirty(plan.roomId)
        check(!housekeeper.roomStatus(plan.roomId).ready) { "a UH já estava pronta: a liberação não avisaria" }
        val steps = housekeeper.stepsFor(plan)
        for ((name, step) in steps) {
            // O contador relido do servidor, já assentado, antes do passo.
            val before = settledCount(ui, state)
            val receivedAt = step()
            val ready = housekeeper.roomStatus(plan.roomId).ready
            println("LiveNotificationsCheck: passo $name feito; UH pronta: $ready; contador antes: $before")
            if (!ready) continue
            awaitOn(ui, LOAD_TIMEOUT_MILLIS) { (state.count ?: -1) > before }
            val elapsed = receivedAt.elapsedNow().inWholeMilliseconds
            val after = runBlocking(ui) { state.count }
            println("LiveNotificationsCheck: contador $before -> $after em $elapsed ms depois da liberação")
            assertTrue(elapsed <= LIMIT_MILLIS, "o contador levou $elapsed ms (limite $LIMIT_MILLIS ms)")
            return
        }
        fail("nenhum passo deixou a UH ${plan.roomId} pronta")
    }

    /**
     * O critério 2 sozinho, sem depender da liberação: com as não lidas que a Recepcionista tiver, "Marcar todas"
     * zera o contador relido. Com zero não lidas antes, a prova é fraca, e a saída diz isso.
     */
    @Test
    fun readAllZeroesTheRereadCount() {
        withViewer { source ->
            withUi { ui, scope ->
                val state = runBlocking(ui) { NotificationsState(source, scope) }
                try {
                    awaitOn(ui, LOAD_TIMEOUT_MILLIS) { state.count != null }
                    readAllZeroes(ui, state, source, requireUnread = false)
                } finally {
                    runBlocking(ui) { state.close() }
                }
            }
        }
    }

    /** "Marcar todas como lidas" pelo estado: o contador relido é zero, e o servidor confirma. */
    private fun readAllZeroes(
        ui: CoroutineDispatcher,
        state: NotificationsState,
        source: NotificationsSource,
        requireUnread: Boolean = true,
    ) {
        val before = settledCount(ui, state)
        if (before == 0) println("LiveNotificationsCheck: sem não lidas antes de \"marcar todas\" (prova fraca)")
        assertTrue(
            !requireUnread || before > 0,
            "sem não lidas antes de \"marcar todas\": o critério 2 não fica provado",
        )
        runBlocking(ui) {
            state.openPanel()
        }
        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { !state.loading }
        runBlocking(ui) { state.readAll() }
        awaitOn(ui, SETTLE_TIMEOUT_MILLIS) { !state.busy && state.count == 0 }
        assertNull(runBlocking(ui) { state.message }, "\"marcar todas\" avisou: ${state.message}")
        assertEquals(0, runBlocking { source.unreadCount() }, "o servidor ainda tem não lidas")
        assertTrue(runBlocking(ui) { state.rows.none { it.unread } }, "o painel ainda mostra \"Nova\"")
        assertNull(runBlocking(ui) { state.badge }, "o sino ainda mostra número")
        println("LiveNotificationsCheck: \"marcar todas\": $before -> 0 (relido)")
    }

    @Test
    fun savedPreferencesComeBackOnReopen() {
        withViewer { source ->
            withUi { ui, scope ->
                val state = runBlocking(ui) { NotificationPreferencesState(source, scope) }
                val original = runBlocking { source.preferences() }
                val index = original.indexOfFirst { !it.mandatory }
                assertTrue(index >= 0, "nenhum tipo opcional no catálogo")
                val row = original[index]
                println("LiveNotificationsCheck: preferência ${row.type}: painel ${row.inApp}, push ${row.push}")
                try {
                    open(ui, state)
                    // Liga o painel, se desligado; senão inverte o push.
                    runBlocking(ui) {
                        if (!row.inApp) state.setInApp(index, true) else state.setPush(index, !row.push)
                    }
                    val wanted = runBlocking(ui) { state.rows[index].inApp to state.rows[index].push }
                    assertTrue(wanted != (row.inApp to row.push), "a mudança não pegou no diálogo")
                    runBlocking(ui) { state.save() }
                    awaitOn(ui, SETTLE_TIMEOUT_MILLIS) { !state.saving }
                    assertNull(runBlocking(ui) { state.message }, "a gravação avisou: ${state.message}")
                    assertTrue(!runBlocking(ui) { state.visible }, "o diálogo não fechou ao gravar")
                    open(ui, state)
                    val reopened = runBlocking(ui) { state.rows[index] }
                    assertEquals(row.type, reopened.type)
                    assertEquals(wanted, reopened.inApp to reopened.push, "ao reabrir, o diálogo não mostra o gravado")
                    assertEquals(
                        wanted,
                        runBlocking { source.preferences() }[index].let { it.inApp to it.push },
                        "o servidor não tem o gravado",
                    )
                    println("LiveNotificationsCheck: reaberto com painel ${wanted.first}, push ${wanted.second}")
                    runBlocking(ui) { state.cancel() }
                } finally {
                    runBlocking(ui) { state.close() }
                    val back =
                        runBlocking {
                            source.updatePreferences(listOf(PreferenceChange(row.type, row.inApp, row.push)))
                        }
                    val restored = back.first { it.type == row.type }
                    check(restored.inApp == row.inApp && restored.push == row.push) {
                        "a preferência ${row.type} não voltou ao que era"
                    }
                    println("LiveNotificationsCheck: preferência ${row.type} devolvida")
                }
            }
        }
    }

    private fun open(
        ui: CoroutineDispatcher,
        state: NotificationPreferencesState,
    ) {
        runBlocking(ui) { state.open() }
        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { !state.loading && state.rows.isNotEmpty() }
        assertNull(runBlocking(ui) { state.message }, "a leitura das preferências avisou")
    }

    /** O contador depois de 300 ms sem mudar (as leituras pedidas por mensagens anteriores já voltaram). */
    private fun settledCount(
        ui: CoroutineDispatcher,
        state: NotificationsState,
    ): Int {
        var last = runBlocking(ui) { state.count }
        var stableSince = TimeSource.Monotonic.markNow()
        val started = TimeSource.Monotonic.markNow()
        while (stableSince.elapsedNow().inWholeMilliseconds < SETTLE_MILLIS) {
            check(started.elapsedNow().inWholeMilliseconds < SETTLE_TIMEOUT_MILLIS) { "o contador não assentou" }
            Thread.sleep(POLL_MILLIS)
            val now = runBlocking(ui) { state.count }
            if (now != last) {
                last = now
                stableSince = TimeSource.Monotonic.markNow()
            }
        }
        return assertNotNull(last, "o contador nunca foi lido")
    }

    /** Entra como Recepcionista pelo `CoreConnection` real; a sessão tem de seguir ativa no fim; fecha tudo. */
    private fun withViewer(block: (NotificationsSource) -> Unit) {
        val connection = CoreConnection(ZenyCore(url, MemorySettings()))
        try {
            runBlocking { connection.login(env("ZENY_LIVE_VIEWER_LOGIN"), env("ZENY_LIVE_VIEWER_PASSWORD")) }
            block(assertNotNull(connection.notificationsSource(), "o CoreConnection não oferece as notificações"))
            assertIs<SessionState.Active>(connection.state.value, "a sessão da Recepcionista caiu")
        } finally {
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    private fun withUi(block: (CoroutineDispatcher, CoroutineScope) -> Unit) =
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { ui ->
            val scope = CoroutineScope(SupervisorJob() + ui)
            try {
                block(ui, scope)
            } finally {
                scope.cancel()
            }
        }

    private fun awaitOn(
        ui: CoroutineDispatcher,
        timeoutMillis: Long,
        condition: () -> Boolean,
    ) = runBlocking {
        withTimeout(timeoutMillis) { while (!withContext(ui) { condition() }) delay(POLL_MILLIS) }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")

    private companion object {
        const val ROOM_RELEASED = "notifications.room-released"
        const val SETTLE_MILLIS = 300L
    }
}

/** Uma tarefa de governança do dia, de UH vaga, que a Governanta pode levar até a liberação. */
private class ReleasableTask(
    val taskId: String,
    val roomId: String,
    val status: String,
)

/** A governança de uma UH como o servidor a guarda, com a prontidão. */
private data class RoomHousekeeping(
    val status: String,
    val inspectionPending: Boolean,
    val ready: Boolean,
)

private inline fun restoringAfter(
    restore: () -> Unit,
    block: () -> Unit,
) {
    try {
        block()
    } catch (
        @Suppress("TooGenericExceptionCaught") failure: Throwable,
    ) {
        runCatching(restore).exceptionOrNull()?.let(failure::addSuppressed)
        throw failure
    }
    restore()
}

/**
 * A Governanta por `curl`, no molde da `LiveRoomMapCheck`: URL, cabeçalhos e corpo só pela configuração na entrada
 * padrão (`curl -q -K -`), ambiente enxuto e `stderr` descartado; token e respostas nunca impressos.
 */
@Suppress("TooManyFunctions") // os passos da tarefa, da inspeção e da restauração
private class GovernessCurl(
    private val baseUrl: String,
    private val login: String,
    private val password: String,
) {
    private var token: String? = null

    override fun toString() = "GovernessCurl"

    fun login() {
        val device = obj("id" to JsonPrimitive(UUID.randomUUID().toString()), "name" to JsonPrimitive("LiveNotif"))
        val body = obj("device" to device, "login" to JsonPrimitive(login), "password" to JsonPrimitive(password))
        token = null
        val response = call("login", "POST", "/api/v1/auth/login", body = body)
        check(response.code == HTTP_OK) { "login da Governanta recusado: HTTP ${response.code}" }
        token = response.json()["accessToken"]?.jsonPrimitive?.content ?: error("login sem accessToken")
    }

    fun logout() {
        if (token == null) return
        runCatching { call("logout", "POST", "/api/v1/auth/logout") }
        token = null
    }

    /**
     * Uma tarefa do dia de UH vaga e sem OOO que a Governanta (execução `ALL`) leve à liberação: primeiro a que espera
     * inspeção numa UH Limpa com inspeção pendente; depois a em andamento, a atribuída ou a recusada.
     */
    fun pickReleasableTask(): ReleasableTask {
        val response = call("tarefas", "GET", "/api/v1/housekeeping-tasks?limit=100")
        check(response.code == HTTP_OK) { "lista de tarefas recusada: HTTP ${response.code}" }
        val tasks =
            response
                .json()
                .getValue("items")
                .jsonArray
                .map { it.jsonObject }
        val counts = tasks.groupingBy { it.text("status") }.eachCount()
        println("LiveNotificationsCheck: tarefas do dia por status: $counts")
        val order = listOf("AWAITING_INSPECTION", "IN_PROGRESS", "ASSIGNED", "REJECTED")
        val candidates =
            tasks
                .filter { it.text("roomId") != null && it.text("status") in order }
                .sortedBy { order.indexOf(it.text("status")) }
        for (task in candidates) {
            val roomId = checkNotNull(task.text("roomId"))
            val room = call("status", "GET", "/api/v1/rooms/$roomId/status").json()
            val vacant = room.text("occupancy") == "VACANT" && room["outOfOrder"].isAbsent()
            val awaiting = task.text("status") == "AWAITING_INSPECTION"
            val usable =
                if (awaiting) {
                    room.housekeeping().let {
                        it.status == "CLEAN" && it.inspectionPending
                    }
                } else {
                    true
                }
            if (vacant && usable) return ReleasableTask(checkNotNull(task.text("id")), roomId, task.text("status")!!)
        }
        fail("nenhuma tarefa de governança do dia, de UH vaga, que a Governanta possa levar à liberação")
    }

    /** Os passos que faltam à tarefa, cada um devolvendo quando chegaram os últimos bytes da resposta. */
    fun stepsFor(plan: ReleasableTask): List<Pair<String, () -> TimeSource.Monotonic.ValueTimeMark>> {
        val taskPath = "/api/v1/housekeeping-tasks/${plan.taskId}"
        val inspect =
            listOf<Pair<String, () -> TimeSource.Monotonic.ValueTimeMark>>(
                "início da inspeção" to {
                    val start = write("início da inspeção", "$taskPath/inspection/start")
                    check(start.json().findKey("checklistExecutionId").isAbsent()) {
                        "a inspeção abriu checklist: a verificação não responde checklists"
                    }
                    start.receivedAt
                },
                "aprovação" to {
                    val body = obj("result" to JsonPrimitive("APPROVED"), "answers" to JsonNull)
                    write("aprovação", "$taskPath/inspection/complete", body).receivedAt
                },
            )
        if (plan.status == "AWAITING_INSPECTION") return inspect
        val complete =
            "conclusão" to {
                val body = obj("answers" to JsonNull, "foundOccupancy" to JsonNull, "foundGuestCount" to JsonNull)
                write("conclusão", "$taskPath/complete", body).receivedAt
            }
        val start =
            "início" to {
                val started = write("início", "$taskPath/start")
                check(started.json().findKey("checklistExecutionId").isAbsent()) {
                    "a tarefa abriu checklist: a verificação não responde checklists"
                }
                started.receivedAt
            }
        val execution = if (plan.status == "IN_PROGRESS") listOf(complete) else listOf(start, complete)
        return execution + inspect
    }

    fun roomStatus(roomId: String): RoomHousekeeping = readRoom(roomId).first

    /** A UH Suja pela mudança manual de governança (a tarefa só limpa UH Suja). */
    fun makeDirty(roomId: String) {
        if (roomStatus(roomId).status != "DIRTY") change(roomId, transition("MARK_DIRTY"))
    }

    /** Volta a governança de [roomId] à [original] pela mudança manual; se não conseguir, diz qual UH ficou. */
    fun restore(
        roomId: String,
        original: RoomHousekeeping,
    ) {
        val target = original.status to original.inspectionPending
        try {
            repeat(MAX_RESTORE_STEPS) {
                val now = roomStatus(roomId)
                val step = stepTowards(now.status to now.inspectionPending, target) ?: return
                change(roomId, step)
            }
            val now = roomStatus(roomId)
            check(now.status to now.inspectionPending == target) { "governança não voltou" }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            println("LiveNotificationsCheck: UH $roomId ficou alterada; era $target")
            throw e
        }
    }

    private fun change(
        roomId: String,
        request: JsonObject,
    ) {
        val etag = readRoom(roomId).second
        val response =
            call("mudança", "POST", "/api/v1/rooms/$roomId/housekeeping-status", ifMatch = etag, body = request)
        check(response.code == HTTP_OK) { "mudança de governança recusada: HTTP ${response.code}" }
    }

    private fun write(
        step: String,
        path: String,
        body: JsonObject? = null,
    ): CurlResponse {
        val response = call(step, "POST", path, body = body)
        check(response.code in HTTP_OK..HTTP_LAST_SUCCESS) {
            val code = runCatching { response.json()["code"]?.jsonPrimitive?.content }.getOrNull()
            "$step recusado: HTTP ${response.code} ${code.orEmpty()}"
        }
        return response
    }

    private fun readRoom(roomId: String): Pair<RoomHousekeeping, String> {
        val response = call("status", "GET", "/api/v1/rooms/$roomId/status")
        check(response.code == HTTP_OK) { "status da UH recusado: HTTP ${response.code}" }
        return response.json().housekeeping() to (response.headers["etag"] ?: error("status sem ETag"))
    }

    private fun call(
        step: String,
        method: String,
        path: String,
        ifMatch: String? = null,
        body: JsonObject? = null,
    ): CurlResponse {
        val config =
            buildString {
                appendLine("silent")
                appendLine("include")
                appendLine("no-buffer")
                appendLine("connect-timeout = 5")
                appendLine("max-time = $CURL_TIMEOUT_SECONDS")
                appendLine("request = ${quoted(method)}")
                appendLine("url = ${quoted(baseUrl.trimEnd('/') + path)}")
                appendLine("header = ${quoted("Accept: application/json")}")
                token?.let { appendLine("header = ${quoted("Authorization: Bearer $it")}") }
                ifMatch?.let { appendLine("header = ${quoted("If-Match: $it")}") }
                appendLine("header = ${quoted("Idempotency-Key: ${UUID.randomUUID()}")}")
                if (body != null) {
                    appendLine("header = ${quoted("Content-Type: application/json")}")
                    appendLine("data-raw = ${quoted(body.toString())}")
                }
                appendLine("write-out = ${quoted("\n%{http_code}")}")
            }
        val builder = ProcessBuilder("curl", "-q", "-K", "-").redirectError(ProcessBuilder.Redirect.DISCARD)
        builder.environment().apply {
            val kept = listOf("PATH", "HOME").associateWith { System.getenv(it) }
            clear()
            kept.forEach { (name, value) -> if (value != null) put(name, value) }
        }
        val process =
            try {
                builder.start()
            } catch (e: IOException) {
                throw IllegalStateException("curl não encontrado no PATH", e)
            }
        process.outputStream.use { it.write(config.toByteArray()) }
        val bytes = ByteArrayOutputStream()
        var last = TimeSource.Monotonic.markNow()
        val buffer = ByteArray(READ_BUFFER_BYTES)
        process.inputStream.use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                last = TimeSource.Monotonic.markNow()
                bytes.write(buffer, 0, read)
            }
        }
        check(process.waitFor(CURL_TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "curl não terminou ($step)" }
        check(process.exitValue() == 0) { "curl falhou na etapa $step (código ${process.exitValue()})" }
        return CurlResponse.parse(bytes.toString(Charsets.UTF_8), last)
    }

    private fun quoted(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

    private companion object {
        const val HTTP_OK = 200
        const val HTTP_LAST_SUCCESS = 204
        const val READ_BUFFER_BYTES = 8192
    }
}

private fun obj(vararg entries: Pair<String, JsonElement>) = JsonObject(mapOf(*entries))

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonElement?.isAbsent() = this == null || this is JsonNull

private fun JsonObject.housekeeping() =
    RoomHousekeeping(
        getValue("housekeepingStatus").jsonPrimitive.content,
        getValue("inspectionPending").jsonPrimitive.boolean,
        getValue("readyForCheckIn").jsonPrimitive.boolean,
    )

/** O primeiro valor de [key] em qualquer nível do objeto (a resposta da ação embrulha a tarefa). */
private fun JsonElement.findKey(key: String): JsonElement? =
    when (this) {
        is JsonObject -> this[key] ?: values.firstNotNullOfOrNull { it.findKey(key) }
        is JsonArray -> firstNotNullOfOrNull { it.findKey(key) }
        else -> null
    }

private fun transition(
    name: String,
    requiresInspection: Boolean? = null,
): JsonObject =
    JsonObject(
        buildMap {
            put("transition", JsonPrimitive(name))
            if (requiresInspection != null) put("requiresInspection", JsonPrimitive(requiresInspection))
        },
    )

/** O próximo passo manual de [current] rumo a [target] (no máximo dois pela SPEC §8.4); `null` já chegou. */
private fun stepTowards(
    current: Pair<String, Boolean>,
    target: Pair<String, Boolean>,
): JsonObject? =
    when {
        current == target -> null
        target.first == "DIRTY" -> transition("MARK_DIRTY")
        current.first == "DIRTY" && target.first == "CLEAN" -> transition("MARK_CLEAN", target.second)
        current.first == "DIRTY" -> transition("MARK_CLEAN", requiresInspection = false)
        target.first == "INSPECTED" -> transition("MARK_INSPECTED")
        else -> transition("MARK_DIRTY")
    }
