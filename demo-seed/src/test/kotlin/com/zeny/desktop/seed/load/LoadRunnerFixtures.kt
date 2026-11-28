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

    /** Acesso e pessoal: uma role nova, um usuário com ela e com uma role do servidor, dois colaboradores. */
    val access: String =
        """
        {
          "version": 1,
          "departments": [ { "name": "Lavanderia" } ],
          "roles": [
            {
              "name": "Governança", "description": "Equipe de governança",
              "grants": [
                { "permission": "housekeeping.tasks.read", "scope": "ALL", "limits": [] },
                {
                  "permission": "folio.discount", "scope": "OWN",
                  "limits": [ { "key": "maxPercent", "max": "10.5" }, { "key": "maxAmount", "unlimited": true } ]
                }
              ]
            }
          ],
          "users": [
            {
              "login": "camareira.exemplo", "name": "Pessoa Exemplo Um", "roles": ["Governança", "recepção"],
              "passwordEnv": "ZENY_LOAD_USER_CAM_PASSWORD", "pinEnv": "ZENY_LOAD_USER_CAM_PIN"
            }
          ],
          "employees": [
            {
              "department": "HOUSEKEEPING", "name": "Pessoa Exemplo Um", "position": "Camareira",
              "email": "um@exemplo.invalid", "userLogin": "camareira.exemplo"
            },
            { "department": "Lavanderia", "name": "Pessoa Exemplo Dois", "position": "Lavadeira" }
          ]
        }
        """.trimIndent()

    /** Valores de teste, fictícios, das variáveis que o [access] nomeia. */
    const val TEST_PASSWORD = "provisoria-de-teste-1"
    const val TEST_PIN = "4321"

    val accessEnv =
        mapOf("ZENY_LOAD_USER_CAM_PASSWORD" to TEST_PASSWORD, "ZENY_LOAD_USER_CAM_PIN" to TEST_PIN)

    fun secrets(
        file: LoadFile,
        env: Map<String, String> = accessEnv,
    ) = assertIs<LoadSecretsResult.Ok>(LoadSecrets.resolve(file, env))

    /** As seções de caixa: um ponto de caixa e dois códigos de lançamento, um com taxa de serviço própria. */
    val finance: String =
        """
        {
          "version": 1,
          "cashPoints": [ { "name": "Recepção", "blindClose": false } ],
          "transactionCodes": [
            {
              "code": "FRIGOBAR", "name": "Frigobar", "kind": "CHARGE", "revenueGroup": "FOOD_BEVERAGE",
              "serviceChargeApplies": true, "serviceChargeRate": "12.5", "fiscalClassification": "Consumo"
            },
            {
              "code": "MULTA", "name": "Multa", "kind": "PENALTY", "revenueGroup": "FEES",
              "serviceChargeApplies": false
            }
          ]
        }
        """.trimIndent()

    fun only(vararg sections: String) = sections.joinToString(",\n", prefix = "{\n\"version\": 1,\n", postfix = "\n}")
}
