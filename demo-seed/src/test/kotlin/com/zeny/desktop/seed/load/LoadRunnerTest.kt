package com.zeny.desktop.seed.load

import com.zeny.desktop.seed.load.LoadRunnerFixtures.file
import com.zeny.desktop.seed.load.LoadRunnerFixtures.governance
import com.zeny.desktop.seed.load.LoadRunnerFixtures.noSecrets
import com.zeny.desktop.seed.load.LoadRunnerFixtures.only
import com.zeny.desktop.seed.load.LoadRunnerFixtures.template
import kotlinx.coroutines.test.runTest
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A carga das seções de governança com as portas falsas: cada item uma vez, e a segunda execução não escreve. */
class LoadRunnerTest {
    private suspend fun load(
        gateway: FakeLoadGateway,
        json: String,
        checkOnly: Boolean = false,
    ): LoadOutcome = LoadRunner(gateway, LoadReport()).run(file(json), noSecrets, checkOnly)

    private fun statuses(outcome: LoadOutcome) =
        assertIs<LoadOutcome.Done>(outcome).report.entries().associate { it.path to it.status }

    @Test
    fun firstRunCreatesEachItemOnce() =
        runTest {
            val gateway = FakeLoadGateway()
            val report = statuses(load(gateway, governance))
            assertEquals(
                listOf(
                    "createDepartment",
                    "createShift",
                    "createShift",
                    "createCleaningType",
                    "createChecklistTemplate",
                    "publishChecklistTemplate",
                    "updateCleaningType",
                    "createScheduledCleaning",
                    "createScheduledCleaning",
                ),
                gateway.writes,
            )
            assertEquals(
                mapOf(
                    "$.departments[0]" to "criado",
                    "$.shifts[0]" to "criado",
                    "$.shifts[1]" to "criado",
                    "$.cleaningTypes[1]" to "criado",
                    "$.checklistTemplates[0]" to "criado",
                    "$.cleaningTypes[0]" to "atualizado",
                    "$.scheduledCleanings[0]" to "criado",
                    "$.scheduledCleanings[1]" to "criado",
                ),
                report,
            )
            val laundry = gateway.departments.single { it.name == "Lavanderia" }
            assertEquals(
                listOf("dep-hk" to "Manhã", laundry.id to "Tarde"),
                gateway.shifts.map { it.departmentId to it.name },
            )
            assertEquals(LocalTime.of(15, 0), gateway.shifts[1].start)
            val template = gateway.templates.single()
            assertTrue(template.published)
            val checkout = gateway.type("CHECKOUT").type
            assertEquals(template.id, checkout.checklistTemplateId)
            assertEquals(listOf(CreditFound("rt-std", 3)), checkout.credits)
            val deep = gateway.type("DEEP").type
            assertEquals(listOf(CreditFound("rt-std", 6)), deep.credits)
            assertEquals(
                listOf(
                    Triple("area-lobby", null, deep.id),
                    Triple(null, "room-101", "ct-checkout"),
                ),
                gateway.schedules.map { Triple(it.areaId, it.roomId, it.cleaningTypeId) },
            )
        }

    @Test
    fun secondRunWritesNothingAndReportsEverythingAsExisting() =
        runTest {
            val gateway = FakeLoadGateway()
            load(gateway, governance)
            val writesBefore = gateway.writes.size
            val report = statuses(load(gateway, governance))
            assertEquals(writesBefore, gateway.writes.size, "a segunda execução escreveu: ${gateway.writes}")
            assertEquals(8, report.size)
            assertTrue(report.values.all { it == "já existia" }, "relatório: $report")
        }

    @Test
    fun checkOnlyStopsAfterTheResolutionWithoutWriting() =
        runTest {
            val gateway = FakeLoadGateway()
            assertEquals(LoadOutcome.Checked, load(gateway, governance, checkOnly = true))
            assertEquals(emptyList(), gateway.writes)
        }

    @Test
    fun existingWithOtherCaseCountsAsExisting() =
        runTest {
            val gateway = FakeLoadGateway()
            gateway.departments += DepartmentFound("dep-laundry", "LAVANDERIA", null)
            gateway.shifts += ShiftFound("shift-1", "dep-laundry", "tarde", LocalTime.of(15, 0), LocalTime.of(23, 0))
            gateway.templates += FakeTemplate("tpl-1", "SAÍDA PADRÃO", "HOUSEKEEPING", active = true, published = true)
            val json =
                only(
                    """"departments": [ { "name": "Lavanderia" } ]""",
                    """"shifts": [ { "department": "lavanderia", "name": "Tarde",
                       "start": "15:00", "end": "23:00" } ]""",
                    """"checklistTemplates": [ ${template("Saída padrão")} ]""",
                    """"cleaningTypes": [ { "code": "CHECKOUT", "name": "Limpeza de saída", "defaultPriority": 2,
                       "requiresInspection": false, "credits": [] } ]""",
                )
            val report = statuses(load(gateway, json))
            assertEquals(emptyList(), gateway.writes)
            assertEquals(
                mapOf(
                    "$.departments[0]" to "já existia",
                    "$.shifts[0]" to "já existia",
                    "$.checklistTemplates[0]" to "já existia",
                    "$.cleaningTypes[0]" to "já existia",
                ),
                report,
            )
        }

    @Test
    fun inactiveRecordsAreNeitherRecreatedNorReactivated() =
        runTest {
            val gateway = FakeLoadGateway()
            gateway.templates += FakeTemplate("tpl-1", "Saída padrão", "HOUSEKEEPING", active = false, published = true)
            gateway.schedules += ScheduledCleaningFound("sc-1", null, "area-lobby", "ct-stayover", 7, active = false)
            val json =
                only(
                    """"checklistTemplates": [ ${template("Saída padrão")} ]""",
                    """"cleaningTypes": [ { "code": "TURNDOWN", "name": "Abertura de cama", "defaultPriority": 2,
                       "requiresInspection": false, "credits": [] } ]""",
                    """"scheduledCleanings": [ { "area": "lobby", "cleaningType": "STAYOVER", "frequencyDays": 7 } ]""",
                )
            val report = statuses(load(gateway, json))
            assertEquals(emptyList(), gateway.writes)
            assertEquals(
                mapOf(
                    "$.checklistTemplates[0]" to "já existia (inativo)",
                    "$.cleaningTypes[0]" to "já existia (inativo)",
                    "$.scheduledCleanings[0]" to "já existia (inativa)",
                ),
                report,
            )
        }

    @Test
    fun existingThatDiffersFromTheFileIsReportedAndLeftAlone() =
        runTest {
            val gateway = FakeLoadGateway()
            gateway.shifts += ShiftFound("shift-1", "dep-hk", "Manhã", LocalTime.of(6, 0), LocalTime.of(14, 0))
            gateway.templates += FakeTemplate("tpl-1", "Saída padrão", "INSPECTION", active = true, published = true)
            gateway.schedules += ScheduledCleaningFound("sc-1", null, "area-lobby", "ct-stayover", 30, active = true)
            val json =
                only(
                    """"shifts": [ { "department": "HOUSEKEEPING", "name": "Manhã",
                       "start": "07:00", "end": "15:00" } ]""",
                    """"checklistTemplates": [ ${template("Saída padrão")} ]""",
                    """"scheduledCleanings": [ { "area": "Lobby", "cleaningType": "STAYOVER", "frequencyDays": 7 } ]""",
                )
            val report = statuses(load(gateway, json))
            assertEquals(emptyList(), gateway.writes)
            val differs = "já existia (diferente do arquivo, não alterado)"
            assertEquals(
                mapOf(
                    "$.shifts[0]" to differs,
                    "$.checklistTemplates[0]" to differs,
                    "$.scheduledCleanings[0]" to differs,
                ),
                report,
            )
        }

    /** O guia (carga-inicial.md) diz que o modelo existente só tem o `context` comparado, não o conteúdo. */
    @Test
    fun existingTemplateWithOtherContentIsComparedOnlyByContextAndLeftAlone() =
        runTest {
            val gateway = FakeLoadGateway()
            val other = TemplateWrite("Saída padrão", "HOUSEKEEPING", emptyList(), emptyList())
            gateway.templates +=
                FakeTemplate("tpl-1", "Saída padrão", "HOUSEKEEPING", active = true, published = true, body = other)
            val json = only(""""checklistTemplates": [ ${template("Saída padrão")} ]""")
            val report = statuses(load(gateway, json))
            assertEquals(emptyList(), gateway.writes)
            assertEquals(mapOf("$.checklistTemplates[0]" to "já existia"), report)
        }

    @Test
    fun templateApplicabilityReachesANewCleaningTypeCreatedBeforeIt() =
        runTest {
            val gateway = FakeLoadGateway()
            val rule = """[ { "roomTypes": ["LUX"], "cleaningTypes": ["DEEP"], "areas": ["Lobby"] } ]"""
            val json =
                only(
                    """"checklistTemplates": [ ${template("Pesada", applicability = rule)} ]""",
                    """"cleaningTypes": [ { "code": "DEEP", "name": "Faxina pesada", "defaultPriority": 3,
                       "requiresInspection": true, "checklistTemplate": "Pesada", "credits": [] } ]""",
                )
            statuses(load(gateway, json))
            val deep = gateway.type("DEEP").type
            val body = gateway.templates.single().body!!
            assertEquals(
                listOf(ApplicabilityWrite(listOf("rt-lux"), listOf(deep.id), listOf("area-lobby"))),
                body.applicability,
            )
            assertEquals(null, gateway.createdTypes.single().checklistTemplateId, "o modelo ainda não existia")
            assertEquals(gateway.templates.single().id, deep.checklistTemplateId)
        }
}
