package com.zeny.desktop.seed.load

import com.zeny.desktop.seed.load.LoadRunnerFixtures.file
import com.zeny.desktop.seed.load.LoadRunnerFixtures.noSecrets
import com.zeny.desktop.seed.load.LoadRunnerFixtures.only
import com.zeny.desktop.seed.load.LoadRunnerFixtures.template
import kotlinx.coroutines.test.runTest
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A fase 2: toda referência existe no arquivo ou no servidor, sem ambiguidade, antes da primeira escrita. */
class LoadRunnerResolutionTest {
    private suspend fun refused(
        gateway: FakeLoadGateway,
        json: String,
    ): List<LoadError> {
        val outcome = LoadRunner(gateway, LoadReport()).run(file(json), noSecrets, checkOnly = false)
        assertEquals(0, gateway.writeCount(), "escreveu antes de resolver: ${gateway.writes}")
        return assertIs<LoadOutcome.Refused>(outcome).errors
    }

    @Test
    fun referenceInNeitherTheFileNorTheServerIsRefusedInEverySection() =
        runTest {
            val rule = """[ { "roomTypes": ["XX"], "cleaningTypes": ["NOPE"], "areas": ["Nenhuma"] } ]"""
            val json =
                only(
                    """"departments": [ { "name": "Lavanderia" } ]""",
                    """"shifts": [ { "department": "Inexistente", "name": "Manhã",
                       "start": "07:00", "end": "15:00" } ]""",
                    """"checklistTemplates": [ ${template("Pesada", applicability = rule)} ]""",
                    """"cleaningTypes": [ { "code": "DEEP", "name": "Faxina pesada", "defaultPriority": 3,
                       "requiresInspection": true, "checklistTemplate": "Fantasma",
                       "credits": [ { "roomType": "XX", "credits": 6 } ] } ]""",
                    """"scheduledCleanings": [
                       { "room": "999", "cleaningType": "NOPE", "frequencyDays": 7 },
                       { "area": "Sumida", "cleaningType": "DEEP", "frequencyDays": 7 } ]""",
                )
            val errors = refused(FakeLoadGateway(), json)
            assertEquals(
                listOf(
                    "$.shifts[0].department",
                    "$.checklistTemplates[0].applicability[0].roomTypes[0]",
                    "$.checklistTemplates[0].applicability[0].cleaningTypes[0]",
                    "$.checklistTemplates[0].applicability[0].areas[0]",
                    "$.cleaningTypes[0].checklistTemplate",
                    "$.cleaningTypes[0].credits[0].roomType",
                    "$.scheduledCleanings[0].room",
                    "$.scheduledCleanings[0].cleaningType",
                    "$.scheduledCleanings[1].area",
                ),
                errors.map { it.path },
            )
            assertTrue(errors.all { it.message.contains("não está no arquivo nem no servidor") }, "$errors")
        }

    @Test
    fun nameWithMoreThanOneMatchOnTheServerIsAmbiguous() =
        runTest {
            val gateway = FakeLoadGateway()
            gateway.departments += DepartmentFound("dep-1", "Lavanderia", null)
            gateway.departments += DepartmentFound("dep-2", "lavanderia", null)
            gateway.shifts += ShiftFound("s-1", "dep-hk", "Manhã", LocalTime.of(7, 0), LocalTime.of(15, 0))
            gateway.shifts += ShiftFound("s-2", "dep-hk", "MANHÃ", LocalTime.of(7, 0), LocalTime.of(15, 0))
            gateway.templates += FakeTemplate("t-1", "Saída", "HOUSEKEEPING", active = true, published = true)
            gateway.templates += FakeTemplate("t-2", "Saída", "HOUSEKEEPING", active = false, published = true)
            val json =
                only(
                    """"departments": [ { "name": "Lavanderia" } ]""",
                    """"shifts": [
                       { "department": "Lavanderia", "name": "Tarde", "start": "15:00", "end": "23:00" },
                       { "department": "HOUSEKEEPING", "name": "Manhã", "start": "07:00", "end": "15:00" } ]""",
                    """"cleaningTypes": [ { "code": "DEEP", "name": "Faxina pesada", "defaultPriority": 3,
                       "requiresInspection": true, "checklistTemplate": "Saída", "credits": [] } ]""",
                )
            val errors = refused(gateway, json)
            assertEquals(
                listOf(
                    "$.departments[0].name",
                    "$.shifts[1].name",
                    "$.cleaningTypes[0].checklistTemplate",
                ),
                errors.map { it.path },
            )
            assertTrue(errors.all { it.message.contains("mais de um") }, "$errors")
        }

    @Test
    fun linkedTemplateMustBeAnActiveHousekeepingTemplate() =
        runTest {
            val gateway = FakeLoadGateway()
            gateway.templates += FakeTemplate("t-1", "Vistoria", "INSPECTION", active = true, published = true)
            gateway.templates += FakeTemplate("t-2", "Antigo", "HOUSEKEEPING", active = false, published = true)
            gateway.templates += FakeTemplate("t-3", "Rascunho", "HOUSEKEEPING", active = true, published = false)
            val json =
                only(
                    """"checklistTemplates": [ ${template("Antigo")} ]""",
                    """"cleaningTypes": [
                       { "code": "A1", "name": "A", "defaultPriority": 3, "requiresInspection": true,
                         "checklistTemplate": "Vistoria", "credits": [] },
                       { "code": "A2", "name": "B", "defaultPriority": 3, "requiresInspection": true,
                         "checklistTemplate": "Antigo", "credits": [] },
                       { "code": "A3", "name": "C", "defaultPriority": 3, "requiresInspection": true,
                         "checklistTemplate": "Rascunho", "credits": [] } ]""",
                )
            val errors = refused(gateway, json)
            assertEquals(
                listOf(
                    "$.cleaningTypes[0].checklistTemplate",
                    "$.cleaningTypes[1].checklistTemplate",
                    "$.cleaningTypes[2].checklistTemplate",
                ),
                errors.map { it.path },
            )
            assertTrue(errors[0].message.contains("HOUSEKEEPING"), errors[0].message)
            assertTrue(errors[1].message.contains("desativado"), errors[1].message)
            assertTrue(errors[2].message.contains("publicad"), errors[2].message)
        }

    @Test
    fun newScheduledCleaningNeedsAnActivePlaceAndCleaningType() =
        runTest {
            val json =
                only(
                    """"scheduledCleanings": [
                       { "room": "102", "cleaningType": "STAYOVER", "frequencyDays": 7 },
                       { "area": "Antiga", "cleaningType": "STAYOVER", "frequencyDays": 7 },
                       { "area": "Lobby", "cleaningType": "TURNDOWN", "frequencyDays": 7 } ]""",
                )
            val errors = refused(FakeLoadGateway(), json)
            assertEquals(
                listOf(
                    "$.scheduledCleanings[0].room",
                    "$.scheduledCleanings[1].area",
                    "$.scheduledCleanings[2].cleaningType",
                ),
                errors.map { it.path },
            )
            assertTrue(errors.all { it.message.contains("desativad") }, "$errors")
        }
}
