package com.zeny.desktop.app.schedule

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.ScheduleEntry
import com.zeny.desktop.core.facade.ScheduleKind
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val TIMEOUT_MILLIS = 30_000L
private const val POLL_MILLIS = 50L
private const val ANA = "Camareira Ana Demo"
private const val BIA = "Camareira Bia Demo"
private const val CAIO = "Técnico Caio Demo"
private const val NIGHT_DESK = "Recepcionista Noite Demo"
private val HOUR = DateTimeFormatter.ofPattern("HH:mm")

/** Uma linha do quadro: setor, título do turno (ou "Ausências: <tipo>") e o colaborador; nunca impressa (LGPD). */
private data class Row(
    val department: String,
    val slot: String,
    val person: String,
) {
    val key: String get() = "$department|$slot|$person"

    override fun toString(): String = "Row(department=$department, slot=$slot)"
}

/**
 * Verificação ao vivo da área "Escala" (E06), com a sessão real da Governanta (`ZENY_LIVE_HOUSEKEEPER_*`) sobre o
 * `CoreConnection` e o `ScheduleState` real, numa thread só, como na UI:
 *
 * 1. a escala de hoje (a data operacional) mostra os colaboradores do seed por setor e turno, iguais ao que a
 *    fachada (`core.staff`) lê da API — o esperado é montado aqui das entradas cruas, sem o `boardOf` —, com as
 *    camareiras, o técnico e o recepcionista da noite ("(até o dia seguinte)") nos turnos do seed;
 * 2. "Próximo dia" recarrega a data seguinte e mostra a folga da segunda camareira na seção "Ausências".
 *
 * Pulada sem o opt-in `ZENY_LIVE_HOUSEKEEPING=1` (checado antes de ler qualquer credencial); com ele, a falta de
 * credencial ou a escala vazia hoje **falha** ("rode o seed"). Credenciais só do ambiente, nunca impressas; na saída,
 * só datas e contagens. Comando, só num subshell: `(set -a; . <arquivo>; set +a; ZENY_LIVE_HOUSEKEEPING=1 ./gradlew
 * :app:test --tests '*LiveScheduleCheck' --rerun)`
 */
class LiveScheduleCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(
            System.getenv("ZENY_LIVE_HOUSEKEEPING") == "1",
            "sem ZENY_LIVE_HOUSEKEEPING=1: verificação real pulada",
        )
    }

    @Test
    fun todayShowsTheSeedStaffByDepartmentAndShiftAsTheApiReadsThem() =
        withSchedule { core, ui, state ->
            awaitLoaded(ui, state)
            val today = runBlocking(ui) { state.date } ?: fail("a data operacional não chegou")
            assertEquals(
                runBlocking { core.hotel.businessDay().date },
                today,
                "a escala não nasceu na data operacional",
            )
            val entries = runBlocking { core.staff.scheduleOf(today) }
            if (entries.isEmpty()) fail("a escala de ${today.toApi()} está vazia: rode o seed")
            val shown = runBlocking(ui) { rowsOf(state.departments) }
            val expected = expectedRows(core, entries)
            assertEquals(expected.sortedBy(Row::key), shown.sortedBy(Row::key), "o quadro difere do que a API leu")

            val ana = shown.single { it.person == ANA }
            val bia = shown.single { it.person == BIA }
            assertEquals(ana.department, bia.department, "as camareiras do seed estão em setores diferentes")
            assertTrue(ana.slot.startsWith("Manhã · 07:00–15:00"), "a primeira camareira fora da Manhã")
            assertTrue(bia.slot.startsWith("Tarde · 13:00–21:00"), "a segunda camareira fora da Tarde")
            assertTrue(shown.single { it.person == CAIO }.slot.startsWith("Comercial · 08:00–17:00"), "o técnico")
            assertEquals(
                "Noite · 23:00–07:00 (até o dia seguinte)",
                shown.single { it.person == NIGHT_DESK }.slot,
                "o recepcionista da noite",
            )
            println(
                "LiveScheduleCheck: ${today.toApi()} com ${entries.size} entradas em " +
                    "${runBlocking(ui) { state.departments.size }} setores",
            )
        }

    @Test
    fun nextDayReloadsAndShowsTheSecondMaidDayOff() =
        withSchedule { core, ui, state ->
            awaitLoaded(ui, state)
            val today = runBlocking(ui) { state.date } ?: fail("a data operacional não chegou")
            if (runBlocking { core.staff.scheduleOf(today) }.isEmpty()) {
                fail("a escala de ${today.toApi()} está vazia: rode o seed")
            }
            val tomorrow = BusinessDate(today.value.plusDays(1))
            runBlocking(ui) { state.next() }
            assertEquals(tomorrow, runBlocking(ui) { state.date }, "\"Próximo dia\" não trocou a data")
            awaitLoaded(ui, state)
            val shown = runBlocking(ui) { rowsOf(state.departments) }
            val entries = runBlocking { core.staff.scheduleOf(tomorrow) }
            assertEquals(
                expectedRows(core, entries).sortedBy(Row::key),
                shown.sortedBy(Row::key),
                "o quadro do dia seguinte difere do que a API leu",
            )
            val bia = shown.single { it.person == BIA }
            assertEquals("Ausências: Folga", bia.slot, "a folga da segunda camareira")
            assertTrue(shown.any { it.person == ANA && it.slot.startsWith("Manhã") }, "a primeira camareira sumiu")
            println("LiveScheduleCheck: ${tomorrow.toApi()} com ${entries.size} entradas, a folga na seção Ausências")
        }

    /** O que a tela deve mostrar, montado das entradas cruas da fachada e dos nomes dos setores. */
    private fun expectedRows(
        core: ZenyCore,
        entries: List<ScheduleEntry>,
    ): List<Row> {
        val names = runBlocking { core.staff.departments() }.associate { it.id to it.name }
        return entries.map { entry ->
            val department = names[entry.departmentId] ?: ScheduleText.DEPARTMENT
            val slot =
                when (entry.kind) {
                    ScheduleKind.SHIFT, ScheduleKind.SWAP -> {
                        val shift = entry.shift ?: fail("entrada de turno sem o turno")
                        val title = "${shift.name} · ${hm(shift.start)}–${hm(shift.end)}"
                        if (shift.crossesMidnight) "$title (até o dia seguinte)" else title
                    }

                    ScheduleKind.DAY_OFF -> {
                        "Ausências: Folga"
                    }

                    ScheduleKind.ABSENCE -> {
                        "Ausências: Falta"
                    }

                    ScheduleKind.VACATION -> {
                        "Ausências: Férias"
                    }
                }
            Row(department, slot, entry.employeeName + if (entry.kind == ScheduleKind.SWAP) " [Troca]" else "")
        }
    }

    private fun rowsOf(departments: List<ScheduleDepartment>): List<Row> =
        departments.flatMap { department ->
            department.shifts.flatMap { shift ->
                shift.people.map {
                    Row(department.name, shift.title, it.name + it.mark?.let { m -> " [$m]" }.orEmpty())
                }
            } + department.absences.map { Row(department.name, "Ausências: ${it.kind}", it.name) }
        }

    private fun hm(time: LocalTime) = HOUR.format(time)

    private fun awaitLoaded(
        ui: CoroutineDispatcher,
        state: ScheduleState,
    ) {
        awaitOn(ui) { !state.loading && (state.error != null || state.departments.isNotEmpty() || state.empty) }
        assertNull(runBlocking(ui) { state.error }, "a leitura da escala falhou")
    }

    private fun withSchedule(block: (ZenyCore, CoroutineDispatcher, ScheduleState) -> Unit) {
        val core = ZenyCore(url, MemorySettings())
        val connection = CoreConnection(core)
        try {
            runBlocking {
                connection.login(env("ZENY_LIVE_HOUSEKEEPER_LOGIN"), env("ZENY_LIVE_HOUSEKEEPER_PASSWORD"))
            }
            val permissions = runBlocking { connection.me() }.permissions
            assertTrue(SCHEDULE_READ in permissions, "a Governanta sem staff.schedule.read")
            assertTrue(EMPLOYEES_READ in permissions, "a Governanta sem staff.employees.read")
            val source = connection.scheduleSource()
            Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { ui ->
                val scope = CoroutineScope(SupervisorJob() + ui)
                val state = runBlocking(ui) { ScheduleState(source, scope, permissions) }
                try {
                    block(core, ui, state)
                } finally {
                    runBlocking(ui) { state.close() }
                    scope.cancel()
                }
            }
            assertIs<SessionState.Active>(connection.state.value, "a sessão da Governanta caiu")
        } finally {
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    private fun awaitOn(
        ui: CoroutineDispatcher,
        condition: () -> Boolean,
    ) = runBlocking {
        withTimeout(TIMEOUT_MILLIS) { while (!withContext(ui) { condition() }) delay(POLL_MILLIS) }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
