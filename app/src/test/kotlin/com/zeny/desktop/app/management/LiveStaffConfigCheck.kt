package com.zeny.desktop.app.management

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.EmployeeInput
import com.zeny.desktop.core.facade.GenerateInput
import com.zeny.desktop.core.facade.PatternKind
import com.zeny.desktop.core.facade.RecordEntriesInput
import com.zeny.desktop.core.facade.ScheduleKind
import com.zeny.desktop.core.facade.SchedulePatternInput
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.time.LocalDate
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

private const val WEEK_LAST_OFFSET = 6L
private const val DAY_OFF_OFFSET = 2L
private const val PREFIX_LENGTH = 8

/**
 * Verificação ao vivo de "Gestão > Pessoal > Montar escala" (M7 E09), com a sessão real do administrador
 * (`ZENY_LIVE_ADMIN_*`, com `staff.employees.manage` e `staff.schedule.manage`) sobre o `core.staffConfig` e o
 * `core.staff` (a leitura do M6, a mesma da área "Escala"): cria um colaborador (nome `E09LIVE-<id>`) num setor e
 * turno já existentes, um padrão fixo com dois dias da semana, gera a semana a partir da data operacional, lê as
 * datas do padrão com o colaborador no turno, lança uma folga numa delas e a lê lá. No fim (mesmo se algo falhar),
 * desativa o padrão e o colaborador e gera de novo o período; a folga lançada à mão não é apagada pela geração (o
 * contrato não tem apagar entrada), e o relatório diz o que sobrou.
 *
 * Pulada sem o opt-in `ZENY_LIVE_STAFF=1` (checado antes de ler qualquer credencial); com ele, a falta de credencial
 * ou de permissão **falha**. Credenciais só do ambiente, nunca impressas; na saída, só datas, ids e contagens.
 * Comando, só num subshell: `(set -a; . <arquivo>; set +a; ZENY_LIVE_STAFF=1 ./gradlew :app:test --tests
 * '*LiveStaffConfigCheck*' --rerun)`
 */
class LiveStaffConfigCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_STAFF") == "1", "sem ZENY_LIVE_STAFF=1: verificação real pulada")
    }

    @Test
    fun generatedWeekAndRecordedDayOffAreReadBackFromTheScheduleArea() {
        val url = ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida")
        val login = env("ZENY_LIVE_ADMIN_LOGIN")
        val passwords = listOf("ZENY_LIVE_ADMIN_PASSWORD", "ZENY_LIVE_ADMIN_NEW_PASSWORD").mapNotNull(::optionalEnv)
        if (passwords.isEmpty()) fail("defina ZENY_LIVE_ADMIN_PASSWORD para a verificação real")
        val (core, connection) = signIn(url, login, passwords)
        try {
            val permissions = runBlocking { connection.me() }.permissions
            assertTrue(STAFF_EMPLOYEES_MANAGE in permissions, "o administrador sem $STAFF_EMPLOYEES_MANAGE")
            assertTrue(STAFF_SCHEDULE_MANAGE in permissions, "o administrador sem $STAFF_SCHEDULE_MANAGE")
            runCheck(core)
        } finally {
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    private fun runCheck(core: ZenyCore) {
        val config = core.staffConfig
        val shift = runBlocking { config.shifts() }.firstOrNull() ?: fail("nenhum turno cadastrado: rode o seed")
        val departmentId = shift.departmentId.toString()
        val shiftId = shift.id.toString()
        val today = runBlocking { core.hotel.businessDay() }.date.value
        val last = today.plusDays(WEEK_LAST_OFFSET)
        val patternDays = setOf(today, today.plusDays(DAY_OFF_OFFSET))
        val weekdays = patternDays.map(LocalDate::getDayOfWeek).toSet()
        val name = "E09LIVE-${UUID.randomUUID().toString().take(PREFIX_LENGTH)}"
        var employeeId: String? = null
        var patternId: String? = null
        try {
            employeeId =
                runBlocking {
                    config.createEmployee(
                        EmployeeInput(departmentId, name, "Teste ao vivo", null, null, null),
                    )
                }.value.id
                    .toString()
            val created = runBlocking { config.employee(employeeId) }.value
            assertTrue(created.active, "o colaborador nasceu inativo")
            patternId =
                runBlocking {
                    config.createSchedulePattern(
                        SchedulePatternInput(employeeId, PatternKind.FIXED, shiftId, today, last, weekdays),
                    )
                }.value.id
                    .toString()
            val generated =
                runBlocking { config.generateSchedule(GenerateInput(today, last, null, employeeId)) }
            println("LiveStaffConfigCheck: geração ${generated.from} a ${generated.to}: $generated")
            assertEquals(patternDays.size, generated.created, "as entradas criadas pelo padrão fixo")

            fun mine(day: LocalDate) =
                runBlocking { core.staff.scheduleOf(BusinessDate(day)) }.filter { it.employeeId == employeeId }
            generateSequence(today) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.forEach { day ->
                val entries = mine(day)
                if (day in patternDays) {
                    val entry = entries.singleOrNull() ?: fail("$day: o colaborador não está na escala")
                    assertEquals(ScheduleKind.SHIFT, entry.kind, "$day: tipo")
                    assertEquals(shiftId, entry.shift?.id, "$day: turno")
                } else {
                    assertTrue(entries.isEmpty(), "$day: fora do padrão, ninguém")
                }
            }
            val dayOff = today.plusDays(DAY_OFF_OFFSET)
            val recorded =
                runBlocking {
                    core.staffConfig.recordEntries(
                        RecordEntriesInput(employeeId, ScheduleKind.DAY_OFF, null, dayOff, null, null),
                    )
                }
            assertEquals(1, recorded.size, "as entradas lançadas")
            val read = mine(dayOff).single()
            assertEquals(ScheduleKind.DAY_OFF, read.kind, "$dayOff: a folga lida")
            assertTrue(read.shift == null, "$dayOff: folga sem turno")
            println("LiveStaffConfigCheck: $name no turno em ${patternDays.sorted()}; folga lançada e lida em $dayOff")
        } finally {
            cleanUp(core, employeeId, patternId, departmentId, today, last)
        }
    }

    /** Desativa o padrão e o colaborador e gera de novo o período; imprime o que a geração deixou. */
    @Suppress("LongParameterList") // o que a verificação criou e o período a gerar de novo
    private fun cleanUp(
        core: ZenyCore,
        employeeId: String?,
        patternId: String?,
        departmentId: String,
        from: LocalDate,
        to: LocalDate,
    ) {
        val config = core.staffConfig
        patternId?.let { runCatching { runBlocking { config.deactivateSchedulePattern(it) } } }
        employeeId?.let { runCatching { runBlocking { config.deactivateEmployee(it) } } }
        val again =
            runCatching { runBlocking { config.generateSchedule(GenerateInput(from, to, null, employeeId)) } }
                .recoverCatching {
                    runBlocking {
                        config.generateSchedule(
                            GenerateInput(from, to, departmentId, null),
                        )
                    }
                }
        val outcome = again.getOrNull() ?: again.exceptionOrNull()?.javaClass
        println("LiveStaffConfigCheck: limpeza, geração de novo: $outcome")
        val left =
            generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.sumOf { day ->
                runBlocking { core.staff.scheduleOf(BusinessDate(day)) }.count { it.employeeId == employeeId }
            }
        println("LiveStaffConfigCheck: entradas do colaborador de teste que sobraram na escala: $left")
    }

    private fun signIn(
        url: ServerUrl,
        login: String,
        passwords: List<String>,
    ): Pair<ZenyCore, CoreConnection> {
        for (password in passwords) {
            val core = ZenyCore(url, MemorySettings())
            val connection = CoreConnection(core)
            if (runCatching { runBlocking { connection.login(login, password) } }.isSuccess) return core to connection
            connection.close()
        }
        fail("o login do administrador foi recusado")
    }

    private fun optionalEnv(name: String): String? = System.getenv(name)?.takeIf { it.isNotEmpty() }

    private fun env(name: String): String = optionalEnv(name) ?: fail("defina $name para a verificação real")
}
