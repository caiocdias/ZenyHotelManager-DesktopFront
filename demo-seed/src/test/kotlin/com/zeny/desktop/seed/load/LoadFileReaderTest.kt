package com.zeny.desktop.seed.load

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoadFileReaderTest {
    private fun ok(text: String): LoadFile = assertIs<LoadFileResult.Ok>(LoadFileReader.read(text.toByteArray())).file

    private fun errors(bytes: ByteArray): List<LoadError> =
        assertIs<LoadFileResult.Invalid>(LoadFileReader.read(bytes)).errors

    private fun errors(text: String): List<LoadError> = errors(text.toByteArray())

    private fun single(text: String): LoadError = errors(text).single()

    @Test
    fun fullFileBecomesLoadFileWithTheValuesOfTheJson() {
        val f = ok(LoadSamples.full)
        assertEquals(1, f.version)
        assertEquals(listOf(DepartmentLoad("Lavanderia", "$.departments[0]")), f.departments)
        assertEquals(
            ShiftLoad("HOUSEKEEPING", "Manhã", LocalTime.of(7, 0), LocalTime.of(15, 0), "$.shifts[0]"),
            f.shifts.single(),
        )
        val template = f.checklistTemplates.single()
        assertEquals("Saída padrão", template.name)
        assertEquals("HOUSEKEEPING", template.context)
        assertEquals(listOf(ApplicabilityLoad(listOf("STD"), emptyList(), emptyList())), template.applicability)
        val items = template.sections.single().items
        assertEquals("Banheiro", template.sections.single().title)
        assertEquals(listOf("towels", "soap", "state"), items.map { it.key })
        assertEquals(true, items[0].required)
        assertEquals("un", items[1].unit)
        assertEquals(listOf(ChoiceOptionLoad("ok", "Bom"), ChoiceOptionLoad("bad", "Ruim")), items[2].options)
        val type = f.cleaningTypes.single()
        assertEquals("CHECKOUT", type.code)
        assertEquals("Saída", type.name)
        assertEquals(3, type.defaultPriority)
        assertEquals(true, type.requiresInspection)
        assertEquals(2, type.linenChangeEveryNights)
        assertEquals("Saída padrão", type.checklistTemplate)
        assertEquals(
            listOf(
                CreditLoad("STD", 3, "$.cleaningTypes[0].credits[0]"),
                CreditLoad("LUX", 5, "$.cleaningTypes[0].credits[1]"),
            ),
            type.credits,
        )
        assertEquals("$.cleaningTypes[0]", type.path)
        val (area, room) = f.scheduledCleanings
        assertEquals("Lobby", area.area)
        assertNull(area.room)
        assertEquals(LocalDate.of(2026, 11, 20), area.lastDoneOn)
        assertEquals("101", room.room)
        assertEquals(30, room.frequencyDays)
        assertNull(room.lastDoneOn)
    }

    @Test
    fun fullFileCarriesAccessAndFinanceSections() {
        val f = ok(LoadSamples.full)
        val role = f.roles.single()
        assertEquals("Governança", role.name)
        assertEquals("Equipe de governança", role.description)
        assertEquals(listOf("ALL", "OWN"), role.grants.map { it.scope })
        assertEquals(listOf(LimitLoad("maxPercent", BigDecimal("10.5"), false)), role.grants[1].limits)
        val user = f.users.single()
        assertEquals("governanta.exemplo", user.login)
        assertEquals(listOf("Governança"), user.roles)
        assertEquals("ZENY_LOAD_USER_GOV_PASSWORD", user.passwordEnv)
        assertEquals("ZENY_LOAD_USER_GOV_PIN", user.pinEnv)
        val employee = f.employees.single()
        assertEquals("Governanta", employee.position)
        assertEquals("governanta.exemplo", employee.userLogin)
        assertEquals("+55 11 0000-0000", employee.phone)
        assertEquals(listOf(CashPointLoad("Recepção", true, "$.cashPoints[0]")), f.cashPoints)
        val code = f.transactionCodes.single()
        assertEquals("FRIGOBAR", code.code)
        assertEquals("CHARGE", code.kind)
        assertEquals("FOOD_BEVERAGE", code.revenueGroup)
        assertEquals(true, code.serviceChargeApplies)
        assertEquals(BigDecimal("12.5"), code.serviceChargeRate)
        assertEquals("Consumo", code.fiscalClassification)
    }

    @Test
    fun omittedSectionsBecomeEmptyLists() {
        val f = ok("""{ "version": 1 }""")
        assertEquals(
            LoadFile(
                1,
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
            ),
            f,
        )
    }

    @Test
    fun byteOrderMarkIsIgnored() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val f = assertIs<LoadFileResult.Ok>(LoadFileReader.read(bom + """{ "version": 1 }""".toByteArray())).file
        assertEquals(1, f.version)
    }

    @Test
    fun emptyFileIsRefused() {
        assertEquals(LoadError("$", "O arquivo está vazio."), errors(ByteArray(0)).single())
        assertEquals(LoadError("$", "O arquivo está vazio."), single("  \n "))
    }

    @Test
    fun malformedJsonIsRefusedWithLineAndNoContentEcho() {
        val e = single("{\n  \"version\": 1,\n  \"departments\": [ MARCADOR ]\n}")
        assertEquals("$", e.path)
        assertTrue(e.message.startsWith("O arquivo não é um JSON válido"), e.message)
        assertTrue("linha 3" in e.message, e.message)
        assertTrue("MARCADOR" !in e.message, e.message)
    }

    @Test
    fun lenientJsonIsRefusedAsMalformed() {
        val cases =
            listOf(
                """{ version: 1 }""",
                """{ "version": 1, version: 1 }""",
                """{ "version": 1, "departments": [ { "name": 'Lavanderia' } ] }""",
                """{ "version": 1, "departments": [ { "name": Lavanderia } ] }""",
                """{ "version": 01 }""",
                """{ "version": 1, }""",
                """{ "version": 1 } // fim""",
            )
        cases.forEach { text ->
            val e = errors(text).single()
            assertEquals("$", e.path, text)
            assertTrue(e.message.startsWith("O arquivo não é um JSON válido"), "$text -> ${e.message}")
            assertTrue("Lavanderia" !in e.message, e.message)
        }
    }

    @Test
    fun topLevelMustBeAnObject() {
        assertEquals(LoadError("$", "Deve ser um objeto."), single("[1, 2]"))
    }

    @Test
    fun invalidUtf8IsRefused() {
        val bytes =
            """{ "version": 1, "departments": [ { "name": "X""".toByteArray() +
                byteArrayOf(0xC3.toByte(), 0x28) + """" } ] }""".toByteArray()
        assertEquals(LoadError("$", "O arquivo não está em UTF-8."), errors(bytes).single())
    }

    @Test
    fun repeatedKeyInTheSameObjectIsRefused() {
        val e = single("""{ "version": 1, "departments": [ { "name": "A" }, { "name": "B", "name": "C" } ] }""")
        assertEquals(LoadError("$.departments[1].name", "Chave repetida no mesmo objeto."), e)
        assertEquals(
            LoadError("$.version", "Chave repetida no mesmo objeto."),
            single("""{ "version": 1, "version": 1 }"""),
        )
    }

    @Test
    fun repeatedKeyWrittenWithEscapeIsStillRepeated() {
        val e = single("""{ "version": 1, "version": 1 }""")
        assertEquals("$.version", e.path)
    }

    @Test
    fun sameKeyInDifferentObjectsIsFine() {
        ok("""{ "version": 1, "departments": [ { "name": "A" }, { "name": "B" } ] }""")
    }

    @Test
    fun fileLargerThanOneMebibyteIsRefused() {
        val big = ByteArray(LoadFileReader.MAX_BYTES + 1) { ' '.code.toByte() }
        assertEquals(LoadError("$", "O arquivo passa de 1 MiB."), errors(big).single())
    }

    @Test
    fun versionMustBeOne() {
        assertEquals(LoadError("$.version", "Versão não suportada; use 1."), single("""{ "version": 2 }"""))
        assertEquals(LoadError("$.version", "Obrigatório."), single("""{ "departments": [] }"""))
        assertEquals(LoadError("$.version", "Deve ser um número, sem aspas."), single("""{ "version": "1" }"""))
        assertEquals(LoadError("$.version", "Versão não suportada; use 1."), single("""{ "version": 0 }"""))
    }

    @Test
    fun duplicateCleaningTypeCodeIsRefused() {
        val type =
            """{ "code": "DEEP", "name": "Profunda", "defaultPriority": 2, "requiresInspection": false, "credits": [] }"""
        val e = single("""{ "version": 1, "cleaningTypes": [ $type, $type ] }""")
        assertEquals("$.cleaningTypes[1]", e.path)
        assertTrue("$.cleaningTypes[0]" in e.message, e.message)
    }

    @Test
    fun duplicateLoginIgnoringCaseIsRefusedWithoutEchoingTheLogin() {
        fun user(
            login: String,
            env: String,
        ) = """{ "login": "$login", "name": "Pessoa", "roles": [], "passwordEnv": "ZENY_LOAD_USER_$env" }"""
        val e = single("""{ "version": 1, "users": [ ${user("Ana.Exemplo", "A")}, ${user("ana.exemplo", "B")} ] }""")
        assertEquals("$.users[1]", e.path)
        assertTrue("$.users[0]" in e.message, e.message)
        assertTrue("exemplo" !in e.message.lowercase(), e.message)
    }
}
