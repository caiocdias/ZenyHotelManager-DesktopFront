package com.zeny.desktop.seed.load

/**
 * O modelo do arquivo de carga (`--template`): um exemplo de cada seção, que o operador troca pelos dados do hotel e
 * apaga o que não usa (seção omitida é lista vazia). Os valores são exemplos, sem dado do catálogo fictício; o modelo
 * nunca traz segredo, só os nomes das variáveis `ZENY_LOAD_USER_*` com a senha provisória e o PIN de cada usuário.
 */
object LoadTemplate {
    fun render(): String = TEMPLATE

    private val TEMPLATE =
        """
        {
          "version": 1,
          "departments": [
            { "name": "Lavanderia" }
          ],
          "shifts": [
            { "department": "HOUSEKEEPING", "name": "Manhã", "start": "07:00", "end": "15:00" }
          ],
          "checklistTemplates": [
            {
              "name": "Limpeza de saída",
              "context": "HOUSEKEEPING",
              "applicability": [],
              "sections": [
                {
                  "title": "Banheiro",
                  "items": [
                    { "key": "towels", "label": "Toalhas repostas", "type": "CHECK", "required": true },
                    { "key": "soaps", "label": "Sabonetes repostos", "type": "QUANTITY", "required": false, "unit": "un" },
                    {
                      "key": "state",
                      "label": "Estado do box",
                      "type": "SINGLE_CHOICE",
                      "required": false,
                      "options": [ { "value": "ok", "label": "Bom" }, { "value": "repair", "label": "Precisa de reparo" } ]
                    }
                  ]
                }
              ]
            }
          ],
          "cleaningTypes": [
            {
              "code": "CHECKOUT",
              "name": "Saída",
              "defaultPriority": 3,
              "requiresInspection": true,
              "linenChangeEveryNights": null,
              "checklistTemplate": "Limpeza de saída",
              "credits": [ { "roomType": "STD", "credits": 3 } ]
            }
          ],
          "scheduledCleanings": [
            { "area": "Recepção", "cleaningType": "CHECKOUT", "frequencyDays": 7, "lastDoneOn": null }
          ],
          "roles": [
            {
              "name": "Governança",
              "description": "Equipe de governança",
              "grants": [
                { "permission": "housekeeping.tasks.read", "scope": "ALL", "limits": [] }
              ]
            }
          ],
          "users": [
            {
              "login": "governanta",
              "name": "Nome da governanta",
              "roles": [ "Governança" ],
              "passwordEnv": "ZENY_LOAD_USER_GOVERNANTA_PASSWORD",
              "pinEnv": "ZENY_LOAD_USER_GOVERNANTA_PIN"
            }
          ],
          "employees": [
            {
              "department": "HOUSEKEEPING",
              "name": "Nome da governanta",
              "position": "Governanta",
              "email": null,
              "phone": null,
              "userLogin": "governanta"
            }
          ],
          "cashPoints": [
            { "name": "Recepção", "blindClose": true }
          ],
          "transactionCodes": [
            {
              "code": "FRIGOBAR",
              "name": "Frigobar",
              "kind": "CHARGE",
              "revenueGroup": "FOOD_BEVERAGE",
              "serviceChargeApplies": true,
              "serviceChargeRate": "10",
              "fiscalClassification": null
            }
          ]
        }
        """.trimIndent() + "\n"
}
