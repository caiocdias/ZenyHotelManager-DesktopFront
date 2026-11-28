package com.zeny.desktop.seed.load

/** Arquivos de carga de exemplo para os testes; valores obviamente fictícios, nenhum segredo. */
object LoadSamples {
    val full: String =
        """
        {
          "version": 1,
          "departments": [ { "name": "Lavanderia" } ],
          "shifts": [ { "department": "HOUSEKEEPING", "name": "Manhã", "start": "07:00", "end": "15:00" } ],
          "checklistTemplates": [
            {
              "name": "Saída padrão",
              "context": "HOUSEKEEPING",
              "applicability": [ { "roomTypes": ["STD"], "cleaningTypes": [], "areas": [] } ],
              "sections": [
                {
                  "title": "Banheiro",
                  "items": [
                    { "key": "towels", "label": "Toalhas repostas", "type": "CHECK", "required": true },
                    { "key": "soap", "label": "Sabonetes", "type": "QUANTITY", "required": false, "unit": "un" },
                    {
                      "key": "state", "label": "Estado", "type": "SINGLE_CHOICE", "required": false,
                      "options": [ { "value": "ok", "label": "Bom" }, { "value": "bad", "label": "Ruim" } ]
                    }
                  ]
                }
              ]
            }
          ],
          "cleaningTypes": [
            {
              "code": "CHECKOUT", "name": "Saída", "defaultPriority": 3, "requiresInspection": true,
              "linenChangeEveryNights": 2, "checklistTemplate": "Saída padrão",
              "credits": [ { "roomType": "STD", "credits": 3 }, { "roomType": "LUX", "credits": 5 } ]
            }
          ],
          "scheduledCleanings": [
            { "area": "Lobby", "cleaningType": "CHECKOUT", "frequencyDays": 7, "lastDoneOn": "2026-11-20" },
            { "room": "101", "cleaningType": "CHECKOUT", "frequencyDays": 30 }
          ],
          "roles": [
            {
              "name": "Governança", "description": "Equipe de governança",
              "grants": [
                { "permission": "housekeeping.tasks.read", "scope": "ALL", "limits": [] },
                { "permission": "folio.discount", "scope": "OWN", "limits": [ { "key": "maxPercent", "max": "10.5" } ] }
              ]
            }
          ],
          "users": [
            {
              "login": "governanta.exemplo", "name": "Pessoa Exemplo", "roles": ["Governança"],
              "passwordEnv": "ZENY_LOAD_USER_GOV_PASSWORD", "pinEnv": "ZENY_LOAD_USER_GOV_PIN"
            }
          ],
          "employees": [
            {
              "department": "HOUSEKEEPING", "name": "Pessoa Exemplo", "position": "Governanta",
              "email": "exemplo@exemplo.invalid", "phone": "+55 11 0000-0000", "userLogin": "governanta.exemplo"
            }
          ],
          "cashPoints": [ { "name": "Recepção", "blindClose": true } ],
          "transactionCodes": [
            {
              "code": "FRIGOBAR", "name": "Frigobar", "kind": "CHARGE", "revenueGroup": "FOOD_BEVERAGE",
              "serviceChargeApplies": true, "serviceChargeRate": "12.5", "fiscalClassification": "Consumo"
            }
          ]
        }
        """.trimIndent()
}
