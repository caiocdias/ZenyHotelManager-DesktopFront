package com.zeny.desktop.seed.load

import kotlin.test.assertIs

/** Arquivos de carga das seções de governança para os testes do runner; valores fictícios, nenhum segredo. */
object LoadRunnerFixtures {
    val noSecrets = LoadSecretsResult.Ok(emptyMap(), emptyMap())

    fun file(json: String): LoadFile = assertIs<LoadFileResult.Ok>(LoadFileReader.read(json.toByteArray())).file

    /** Um item de cada seção de governança, com um tipo de sistema (`CHECKOUT`) e um novo (`DEEP`). */
    val governance: String =
        """
        {
          "version": 1,
          "departments": [ { "name": "Lavanderia" } ],
          "shifts": [
            { "department": "HOUSEKEEPING", "name": "Manhã", "start": "07:00", "end": "15:00" },
            { "department": "Lavanderia", "name": "Tarde", "start": "15:00", "end": "23:00" }
          ],
          "checklistTemplates": [ ${template("Saída padrão")} ],
          "cleaningTypes": [
            {
              "code": "CHECKOUT", "name": "Limpeza de saída", "defaultPriority": 2, "requiresInspection": false,
              "checklistTemplate": "Saída padrão", "credits": [ { "roomType": "STD", "credits": 3 } ]
            },
            {
              "code": "DEEP", "name": "Faxina pesada", "defaultPriority": 3, "requiresInspection": true,
              "credits": [ { "roomType": "STD", "credits": 6 } ]
            }
          ],
          "scheduledCleanings": [
            { "area": "Lobby", "cleaningType": "DEEP", "frequencyDays": 7 },
            { "room": "101", "cleaningType": "CHECKOUT", "frequencyDays": 30, "lastDoneOn": "2026-11-20" }
          ]
        }
        """.trimIndent()

    fun template(
        name: String,
        context: String = "HOUSEKEEPING",
        applicability: String = "[]",
    ) = """
        {
          "name": "$name", "context": "$context", "applicability": $applicability,
          "sections": [
            {
              "title": "Banheiro",
              "items": [ { "key": "towels", "label": "Toalhas repostas", "type": "CHECK", "required": true } ]
            }
          ]
        }
        """

    fun only(vararg sections: String) = sections.joinToString(",\n", prefix = "{\n\"version\": 1,\n", postfix = "\n}")
}
