package com.zeny.desktop.seed.load

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.seed.data.AreaSpec
import com.zeny.desktop.seed.data.HousekeepingTarget
import com.zeny.desktop.seed.data.RoomSpec
import com.zeny.desktop.seed.data.RoomTypeSpec
import com.zeny.desktop.seed.people.AdminSignIn
import com.zeny.desktop.seed.people.shutDown
import com.zeny.desktop.seed.sdk.SdkConfigGateway
import com.zeny.desktop.seed.sdk.SdkLoadGateway
import com.zeny.desktop.seed.sdk.SdkSession
import com.zeny.desktop.seed.sdk.SdkSessionFactory
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

private const val ROOM_TYPE = "LIVE"
private const val AREA = "Área da carga"
private const val ROOM = "L01"
private const val TEMPLATE = "Saída da carga"
private const val AREA_TYPE = "AREA_LIVE"
private const val TASKS_PAGE = 200
private const val RUN_POLLS = 30

/**
 * Verificação ao vivo da carga: só roda com `ZENY_LOAD_SERVER` e `ZENY_LOAD_LIVE=1` (sem elas, pula), contra um
 * `zeny-front` recriado sem o `demo-seed`; login e senhas só das variáveis `ZENY_LOAD_ADMIN_*` (nunca impressas).
 * Cria como pré-condição um tipo de UH, uma área e uma UH; carrega duas vezes um arquivo com setor, turno, modelo,
 * créditos no tipo de sistema `CHECKOUT`, um tipo novo e uma faxina na área, confere por listagem que nada duplicou,
 * e fecha o dia: a faxina vencida gera a tarefa na data nova. Comando, só nesse subshell:
 * `(set -a; . <segredos>; set +a; ZENY_LOAD_LIVE=1 ./gradlew :demo-seed:test --tests '*LiveLoad*' --rerun)`
 */
class LiveLoadCheck {
    private val json =
        """
        {
          "version": 1,
          "departments": [ { "name": "Lavanderia da carga" } ],
          "shifts": [ { "department": "Lavanderia da carga", "name": "Manhã", "start": "07:00", "end": "15:00" } ],
          "checklistTemplates": [
            {
              "name": "$TEMPLATE", "context": "HOUSEKEEPING", "applicability": [],
              "sections": [
                { "title": "Banheiro", "items": [ { "key": "towels", "label": "Toalhas", "type": "CHECK", "required": true } ] }
              ]
            }
          ],
          "cleaningTypes": [
            {
              "code": "CHECKOUT", "name": "Limpeza de saída", "defaultPriority": 2, "requiresInspection": false,
              "checklistTemplate": "$TEMPLATE", "credits": [ { "roomType": "$ROOM_TYPE", "credits": 3 } ]
            },
            {
              "code": "$AREA_TYPE", "name": "Limpeza da área", "defaultPriority": 3, "requiresInspection": false,
              "credits": [ { "roomType": "$ROOM_TYPE", "credits": 2 } ]
            }
          ],
          "scheduledCleanings": [ { "area": "$AREA", "cleaningType": "$AREA_TYPE", "frequencyDays": 7 } ]
        }
        """.trimIndent()

    @Test
    fun loadingTwiceDuplicatesNothingAndTheEndOfDayGeneratesTheScheduledTask() {
        assumeTrue(System.getenv("ZENY_LOAD_SERVER") != null && System.getenv("ZENY_LOAD_LIVE") == "1")
        val path = Files.createTempFile("carga", ".json")
        Files.writeString(path, json)
        val parsed = LoadArgs.parse(listOf("--file", path.toString()), System.getenv())
        assertIs<LoadParse.Ok>(parsed, "variáveis ZENY_LOAD_* incompletas")
        val config = parsed.config
        val file = assertIs<LoadFileResult.Ok>(LoadFileReader.read(json.toByteArray())).file
        val secrets = LoadSecretsResult.Ok(emptyMap(), emptyMap())
        runBlocking {
            withAdmin(config) { preconditions(SdkConfigGateway(it.seed)) }
            val first = mutableListOf<String>()
            assertEquals(0, LoadProgram.run(config, file, secrets, first::add, first::add), "1a execução: $first")
            first.forEach { println("1a execução: $it") }
            val counted = withAdmin(config) { counts(SdkLoadGateway(it.seed)) }
            println("contagem depois da 1a: $counted")
            assertTrue(counted.values.all { it == 1 }, "contagem: $counted")
            val second = mutableListOf<String>()
            assertEquals(0, LoadProgram.run(config, file, secrets, second::add, second::add), "2a execução: $second")
            second.forEach { println("2a execução: $it") }
            // "já existia", também "(diferente do arquivo, não alterado)": o arquivo não reproduz o nome do CHECKOUT
            assertTrue(second.dropLast(1).all { it.substringAfter(": ").startsWith("já existia") }, "2a: $second")
            assertEquals(counted, withAdmin(config) { counts(SdkLoadGateway(it.seed)) }, "a 2a execução duplicou")
            withAdmin(config) { closeTheDayAndCheckTheTask(it.seed.core, SdkLoadGateway(it.seed)) }
        }
        Files.deleteIfExists(path)
    }

    private suspend fun <T> withAdmin(
        config: LoadConfig,
        block: suspend (SdkSession) -> T,
    ): T {
        val session =
            AdminSignIn(SdkSessionFactory(config.server))
                .open(config.adminLogin, config.adminPassword, config.adminNewPassword, "ZENY_LOAD_ADMIN_NEW_PASSWORD")
        return try {
            block(session)
        } finally {
            session.shutDown()
        }
    }

    /** O tipo de UH, a área e a UH que a carga cita; o ambiente sem o `demo-seed` não os tem. */
    private suspend fun preconditions(config: SdkConfigGateway) {
        val roomTypeId =
            config.roomTypeIds()[ROOM_TYPE]
                ?: config.createRoomType(RoomTypeSpec(ROOM_TYPE, "Tipo da carga", 1, 2, 0, 2, 1))
        if (AREA !in config.areaNames()) config.createArea(AreaSpec(AREA, "LOBBY"))
        if (ROOM !in config.rooms()) {
            config.createRoom(RoomSpec(ROOM, 1, ROOM_TYPE, HousekeepingTarget.CLEAN, outOfOrder = false), roomTypeId)
        }
    }

    /** Quantos registros de cada item da carga o servidor tem (ativos e inativos), pela listagem. */
    private suspend fun counts(gateway: SdkLoadGateway): Map<String, Int> {
        val departments = gateway.departments().filter { it.name == "Lavanderia da carga" }
        val area = gateway.areas().single { it.name == AREA }
        val areaTypes = gateway.cleaningTypes().filter { it.code == AREA_TYPE }
        val roomType = gateway.roomTypes().single { it.code == ROOM_TYPE }
        val checkout = gateway.cleaningTypes().single { it.code == "CHECKOUT" }
        return mapOf(
            "setor" to departments.size,
            "turno" to gateway.shifts().count { it.departmentId in departments.map(DepartmentFound::id) },
            "modelo" to gateway.checklistTemplates().count { it.name == TEMPLATE },
            "tipo novo" to areaTypes.size,
            "crédito no CHECKOUT" to checkout.credits.count { it.roomTypeId == roomType.id },
            "faxina" to
                gateway.scheduledCleanings().count { s ->
                    s.areaId == area.id &&
                        areaTypes.any { it.id == s.cleaningTypeId }
                },
        )
    }

    /** Fecha a data operacional e confere a tarefa da faxina programada na data nova. */
    private suspend fun closeTheDayAndCheckTheTask(
        core: ZenyCore,
        gateway: SdkLoadGateway,
    ) {
        val today = core.hotel.businessDate()
        var run =
            core.endOfDay
                .start(today, Intent())
                .run(null)
                .value
        var polls = 0
        while (run.status == "RUNNING" && polls++ < RUN_POLLS) {
            delay(2.seconds)
            run = core.endOfDay.run(run.id)
        }
        println("fechamento de ${today.toApi()}: ${run.status}")
        assertEquals("COMPLETED", run.status)
        val tomorrow = BusinessDate(today.value.plusDays(1))
        assertEquals(tomorrow, core.hotel.businessDate())
        val area = gateway.areas().single { it.name == AREA }
        val areaType = gateway.cleaningTypes().single { it.code == AREA_TYPE }
        val tasks = core.housekeeping.tasksOf(tomorrow, null, TASKS_PAGE).items
        val scheduled = tasks.filter { it.areaId == area.id && it.cleaningTypeId == areaType.id }
        println(
            "tarefas de ${tomorrow.toApi()}: ${tasks.size}; da faxina: ${scheduled.size} ${scheduled.map {
                it.source
            }}",
        )
        assertTrue(scheduled.isNotEmpty(), "o fechamento não gerou a tarefa da faxina programada")
    }
}
