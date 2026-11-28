package com.zeny.desktop.seed.load

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** As regras do servidor que o leitor confere localmente (parte do `LoadFileReaderTest`, separada pelo tamanho). */
class LoadFileReaderRulesTest {
    private val base: JsonObject = Json.parseToJsonElement(LoadSamples.full).jsonObject

    /** O arquivo completo com o campo [key] do primeiro item de [section] trocado por [value] (`null` remove). */
    private fun with(
        section: String,
        key: String,
        value: String?,
        index: Int = 0,
    ): String {
        val items = base.getValue(section) as kotlinx.serialization.json.JsonArray
        val item = items[index].jsonObject
        val changed =
            if (value ==
                null
            ) {
                JsonObject(item - key)
            } else {
                JsonObject(item + (key to Json.parseToJsonElement(value)))
            }
        val list = buildJsonArray { items.forEachIndexed { i, e -> add(if (i == index) changed else e) } }
        return JsonObject(base + (section to list)).toString()
    }

    private fun withSection(
        section: String,
        value: JsonElement,
    ) = JsonObject(base + (section to value)).toString()

    private fun errors(text: String): List<LoadError> =
        assertIs<LoadFileResult.Invalid>(LoadFileReader.read(text.toByteArray())).errors

    private fun single(text: String): LoadError = errors(text).single()

    private fun ok(text: String): LoadFile = assertIs<LoadFileResult.Ok>(LoadFileReader.read(text.toByteArray())).file

    @Test
    fun threeErrorsInDifferentSectionsAreAllReportedWithTheirPaths() {
        val text =
            """
            {
              "version": 1,
              "departments": [ { "name": "Lavanderia", "color": "azul" } ],
              "cleaningTypes": [
                {
                  "code": "DEEP", "name": "Profunda", "defaultPriority": 2, "requiresInspection": false,
                  "credits": [ { "roomType": "STD", "credits": 1.5 } ]
                }
              ],
              "scheduledCleanings": [ { "area": "Lobby", "cleaningType": "DEEP", "frequencyDays": 0 } ]
            }
            """.trimIndent()
        assertEquals(
            listOf(
                LoadError("$.departments[0].color", "Chave desconhecida."),
                LoadError("$.cleaningTypes[0].credits[0].credits", "Deve ser um número inteiro."),
                LoadError("$.scheduledCleanings[0].frequencyDays", "Deve ficar entre 1 e 365."),
            ),
            errors(text),
        )
    }

    @Test
    fun creditsGoFromOneToHundredInUpToTwoHundredRowsWithEachRoomTypeOnce() {
        fun credits(vararg rows: String) = with("cleaningTypes", "credits", "[${rows.joinToString()}]")
        val path = "$.cleaningTypes[0].credits"
        assertEquals(
            LoadError("$path[0].credits", "Deve ficar entre 1 e 100."),
            single(credits("""{"roomType":"STD","credits":0}""")),
        )
        assertEquals(
            LoadError("$path[0].credits", "Deve ficar entre 1 e 100."),
            single(credits("""{"roomType":"STD","credits":101}""")),
        )
        assertEquals(
            LoadError("$path[0].credits", "Deve ser um número, sem aspas."),
            single(credits("""{"roomType":"STD","credits":"3"}""")),
        )
        val twice = single(credits("""{"roomType":"STD","credits":1}""", """{"roomType":"std","credits":2}"""))
        assertEquals("$path[1]", twice.path)
        assertEquals("Repete o tipo de UH de $path[0].", twice.message)
        val rows = (1..201).map { """{"roomType":"T$it","credits":1}""" }
        assertEquals(LoadError(path, "Até 200 itens."), single(credits(*rows.toTypedArray())))
        assertEquals(
            200,
            ok(credits(*rows.take(200).toTypedArray()))
                .cleaningTypes
                .single()
                .credits.size,
        )
    }

    @Test
    fun frequencyDaysIsAnIntegerFromOneTo365() {
        val path = "$.scheduledCleanings[0].frequencyDays"
        assertEquals(
            LoadError(path, "Deve ficar entre 1 e 365."),
            single(with("scheduledCleanings", "frequencyDays", "366")),
        )
        assertEquals(
            LoadError(path, "Deve ser um número, sem aspas."),
            single(with("scheduledCleanings", "frequencyDays", "\"7\"")),
        )
        assertEquals(
            LoadError(path, "Deve ser um número inteiro."),
            single(with("scheduledCleanings", "frequencyDays", "7.0")),
        )
        assertEquals(LoadError(path, "Obrigatório."), single(with("scheduledCleanings", "frequencyDays", null)))
        assertEquals(LoadError(path, "Obrigatório."), single(with("scheduledCleanings", "frequencyDays", "null")))
        assertEquals(365, ok(with("scheduledCleanings", "frequencyDays", "365")).scheduledCleanings[0].frequencyDays)
    }

    @Test
    fun scheduledCleaningHasExactlyOneOfRoomAndArea() {
        val both = with("scheduledCleanings", "area", "\"Lobby\"", index = 1)
        assertEquals(LoadError("$.scheduledCleanings[1]", "Informe room ou area, um só."), single(both))
        val neither = with("scheduledCleanings", "area", null)
        assertEquals(LoadError("$.scheduledCleanings[0]", "Informe room ou area, um só."), single(neither))
    }

    @Test
    fun shiftTimesAreHoursAndMinutes() {
        listOf("\"7:00\"", "\"24:00\"", "\"07:00:00\"", "\"07h00\"").forEach { bad ->
            assertEquals(
                LoadError("$.shifts[0].start", "Use o horário HH:mm, como 07:00."),
                single(with("shifts", "start", bad)),
                bad,
            )
        }
        assertEquals("23:59", ok(with("shifts", "end", "\"23:59\"")).shifts[0].end.toString())
    }

    @Test
    fun loginHasThreeToHundredAsciiCharactersWithoutEcho() {
        val bad = listOf("ab", "ana silva", "joão", ".ana", "a".repeat(101))
        bad.forEach { login ->
            val e = single(with("users", "login", "\"$login\""))
            assertEquals("$.users[0].login", e.path, login)
            assertEquals(false, login in e.message, e.message)
        }
        val good = "Ana.Silva+1@hotel.example"
        assertEquals(good, ok(with("users", "login", "\"$good\"")).users[0].login)
    }

    @Test
    fun codesAreUppercaseUpToTwenty() {
        val rule = "Use maiúsculas, dígitos, _ e -, até 20."
        assertEquals(
            LoadError("$.cleaningTypes[0].code", rule),
            errors(with("cleaningTypes", "code", "\"checkout\"")).first(),
        )
        assertEquals(
            LoadError("$.transactionCodes[0].code", rule),
            single(with("transactionCodes", "code", "\"FRIGOBAR_GRANDE_DEMAIS\"")),
        )
        assertEquals(
            LoadError("$.transactionCodes[0].code", rule),
            single(with("transactionCodes", "code", "\"FRIGO BAR\"")),
        )
        assertEquals("A-1_B", ok(with("transactionCodes", "code", "\"A-1_B\"")).transactionCodes[0].code)
    }

    @Test
    fun grantScopeIsOneOfTheContract() {
        val grants = """[ { "permission": "housekeeping.tasks.read", "scope": "MINE", "limits": [] } ]"""
        assertEquals(
            LoadError("$.roles[0].grants[0].scope", "Use um de: OWN, ALL."),
            single(with("roles", "grants", grants)),
        )
        val noLimits = """[ { "permission": "housekeeping.tasks.read", "scope": "ALL" } ]"""
        assertEquals(
            LoadError("$.roles[0].grants[0].limits", "Obrigatório."),
            single(with("roles", "grants", noLimits)),
        )
    }

    @Test
    fun limitHasExactlyOneOfMaxAndUnlimited() {
        fun limit(body: String) =
            with("roles", "grants", """[ { "permission": "folio.discount", "scope": "OWN", "limits": [ $body ] } ]""")
        val path = "$.roles[0].grants[0].limits[0]"
        val rule = "Informe max ou \"unlimited\": true, um só."
        assertEquals(
            LoadError(path, rule),
            single(limit("""{ "key": "maxPercent", "max": "10", "unlimited": true }""")),
        )
        assertEquals(LoadError(path, rule), single(limit("""{ "key": "maxPercent" }""")))
        assertEquals(LoadError(path, rule), single(limit("""{ "key": "maxPercent", "unlimited": false }""")))
        val unlimited =
            ok(limit("""{ "key": "maxPercent", "unlimited": true }"""))
                .roles[0]
                .grants[0]
                .limits
                .single()
        assertEquals(LimitLoad("maxPercent", null, true), unlimited)
    }

    @Test
    fun serviceChargeRateIsReadFromTheTextOfTheValueAsBigDecimal() {
        assertEquals(
            BigDecimal("12.50"),
            ok(with("transactionCodes", "serviceChargeRate", "12.50")).transactionCodes[0].serviceChargeRate,
        )
        assertEquals(
            BigDecimal("0.1234"),
            ok(with("transactionCodes", "serviceChargeRate", "\"0.1234\"")).transactionCodes[0].serviceChargeRate,
        )
        assertEquals(
            null,
            ok(with("transactionCodes", "serviceChargeRate", null)).transactionCodes[0].serviceChargeRate,
        )
        listOf("1234", "1.23456", "\"abc\"", "1e2", "true", "-1", "\"-0.5\"", "100.01", "999").forEach { bad ->
            assertEquals(
                "$.transactionCodes[0].serviceChargeRate",
                single(with("transactionCodes", "serviceChargeRate", bad)).path,
                bad,
            )
        }
    }

    @Test
    fun serviceChargeOnlyInChargeCodesAndTheOwnRateOnlyWithTheServiceCharge() {
        assertEquals(
            BigDecimal("100"),
            ok(with("transactionCodes", "serviceChargeRate", "100")).transactionCodes[0].serviceChargeRate,
        )
        assertEquals(
            BigDecimal("0"),
            ok(with("transactionCodes", "serviceChargeRate", "\"0\"")).transactionCodes[0].serviceChargeRate,
        )

        fun tax(applies: Boolean) =
            """[ { "code": "ISS", "name": "ISS", "kind": "TAX", "revenueGroup": "TAXES", "serviceChargeApplies": $applies } ]"""
        assertEquals(
            LoadError(
                "$.transactionCodes[0].serviceChargeApplies",
                "A taxa de serviço só se aplica a código CHARGE.",
            ),
            single(withSection("transactionCodes", Json.parseToJsonElement(tax(true)))),
        )
        ok(withSection("transactionCodes", Json.parseToJsonElement(tax(false))))
        assertEquals(
            LoadError(
                "$.transactionCodes[0].serviceChargeRate",
                "A taxa própria exige \"serviceChargeApplies\": true.",
            ),
            single(
                with("transactionCodes", "serviceChargeApplies", "false"),
            ),
        )
    }

    @Test
    fun checklistTemplateHasExplicitContextAndApplicability() {
        val path = "$.checklistTemplates[0]"
        assertEquals(LoadError("$path.context", "Obrigatório."), single(with("checklistTemplates", "context", null)))
        assertEquals(
            LoadError("$path.applicability", "Obrigatório."),
            single(with("checklistTemplates", "applicability", null)),
        )
        val emptyRule = """[ { "roomTypes": [], "cleaningTypes": [], "areas": [] } ]"""
        assertEquals("$path.applicability[0]", single(with("checklistTemplates", "applicability", emptyRule)).path)
        val missingList = """[ { "roomTypes": ["STD"], "areas": [] } ]"""
        assertEquals(
            LoadError("$path.applicability[0].cleaningTypes", "Obrigatório."),
            single(with("checklistTemplates", "applicability", missingList)),
        )
        assertEquals(
            emptyList(),
            ok(with("checklistTemplates", "applicability", "[]")).checklistTemplates[0].applicability,
        )
        val wrongContext = single(with("checklistTemplates", "context", "\"INSPECTION\""))
        assertEquals(
            LoadError(
                "$.cleaningTypes[0].checklistTemplate",
                "O modelo vinculado precisa ser do contexto HOUSEKEEPING.",
            ),
            wrongContext,
        )
        assertEquals("$path.context", single(with("checklistTemplates", "context", "\"KITCHEN\"")).path)
    }

    @Test
    fun checklistItemsFollowTheirType() {
        fun items(vararg body: String) =
            with("checklistTemplates", "sections", """[ { "title": "Quarto", "items": [ ${body.joinToString()} ] } ]""")
        val path = "$.checklistTemplates[0].sections[0].items"
        assertEquals(
            LoadError("$path[0].options", "Só nos itens SINGLE_CHOICE e MULTI_CHOICE."),
            single(items("""{ "key": "a", "label": "A", "type": "CHECK", "required": false, "options": [] }""")),
        )
        assertEquals(
            LoadError("$path[0].options", "Obrigatório."),
            single(items("""{ "key": "a", "label": "A", "type": "MULTI_CHOICE", "required": false }""")),
        )
        assertEquals(
            LoadError("$path[0].unit", "Só nos itens QUANTITY e NUMBER."),
            single(items("""{ "key": "a", "label": "A", "type": "CHECK", "required": false, "unit": "un" }""")),
        )
        assertEquals(
            LoadError("$path[0].required", "Obrigatório."),
            single(items("""{ "key": "a", "label": "A", "type": "CHECK" }""")),
        )
        val repeated =
            single(
                items(
                    """{ "key": "a", "label": "A", "type": "CHECK", "required": false }""",
                    """{ "key": "a", "label": "B", "type": "TEXT", "required": false }""",
                ),
            )
        assertEquals("$path[1].key", repeated.path)
        assertEquals(
            LoadError("$.checklistTemplates[0].sections", "De 1 a 30 itens."),
            single(with("checklistTemplates", "sections", "[]")),
        )
    }

    @Test
    fun userVariablesMustBeZenyLoadUserNames() {
        listOf(
            "ZENY_LOAD_ADMIN_PASSWORD",
            "ZENY_SEED_ADMIN_PASSWORD",
            "PATH",
            "ZENY_LOAD_USER_",
            "zeny_load_user_x",
        ).forEach { name ->
            val e = single(with("users", "passwordEnv", "\"$name\""))
            assertEquals("$.users[0].passwordEnv", e.path, name)
            if (name != "ZENY_LOAD_USER_") assertEquals(false, name in e.message, e.message)
        }
        assertEquals("$.users[0].pinEnv", single(with("users", "pinEnv", "\"ZENY_LOAD_ADMIN_PIN\"")).path)
        assertEquals(null, ok(with("users", "pinEnv", null)).users[0].pinEnv)
    }

    @Test
    fun sameVariableInTwoUsersIsRefusedAtTheSecond() {
        val users =
            buildJsonArray {
                add(base.getValue("users").let { (it as kotlinx.serialization.json.JsonArray)[0] })
                add(
                    buildJsonObject {
                        put("login", kotlinx.serialization.json.JsonPrimitive("outra.pessoa"))
                        put("name", kotlinx.serialization.json.JsonPrimitive("Outra Pessoa"))
                        put("roles", buildJsonArray {})
                        put("passwordEnv", kotlinx.serialization.json.JsonPrimitive("ZENY_LOAD_USER_GOV_PASSWORD"))
                        put("pinEnv", JsonNull)
                    },
                )
            }
        val e = single(withSection("users", users))
        assertEquals(LoadError("$.users[1].passwordEnv", "Repete a variável de $.users[0].passwordEnv."), e)
    }
}
