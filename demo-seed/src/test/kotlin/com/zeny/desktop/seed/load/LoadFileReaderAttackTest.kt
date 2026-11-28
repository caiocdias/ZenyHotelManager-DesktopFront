package com.zeny.desktop.seed.load

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Ataques do testador ao leitor do arquivo de carga: entradas hostis que o JSON estrito precisa recusar sem pilha. */
class LoadFileReaderAttackTest {
    private fun result(text: String): LoadFileResult = LoadFileReader.read(text.toByteArray())

    private fun errors(text: String): List<LoadError> = assertIs<LoadFileResult.Invalid>(result(text)).errors

    private fun department(name: String) = """{"version":1,"departments":[{"name":$name}]}"""

    private fun cleaningType(credits: String) =
        """{"version":1,"cleaningTypes":[{"code":"X","name":"X","defaultPriority":3,"requiresInspection":false,""" +
            """"linenChangeEveryNights":1,"credits":[{"roomType":"STD","credits":$credits}]}]}"""

    private val deep = 200_000

    @Test
    fun deeplyNestedArrayUnderUnknownKeyIsRefusedWithoutStackOverflow() {
        val text = """{"version":1,"x":${"[".repeat(deep)}${"]".repeat(deep)}}"""
        assertTrue(text.length < LoadFileReader.MAX_BYTES)
        assertTrue(errors(text).isNotEmpty())
    }

    @Test
    fun deeplyNestedObjectsAsTheRootOfTheFileAreRefusedWithoutStackOverflow() {
        val text = """{"a":""".repeat(deep / 4) + "1" + "}".repeat(deep / 4)
        assertTrue(text.length < LoadFileReader.MAX_BYTES)
        assertTrue(errors(text).isNotEmpty())
    }

    @Test
    fun deeplyNestedValueInATextFieldIsRefusedWithoutStackOverflow() {
        assertTrue(errors(department("[".repeat(deep) + "]".repeat(deep))).isNotEmpty())
    }

    @Test
    fun deeplyNestedValueInsideChecklistSectionsIsRefusedWithoutStackOverflow() {
        val nested = "[".repeat(deep) + "]".repeat(deep)
        val text =
            """{"version":1,"checklistTemplates":[{"name":"M","context":"HOUSEKEEPING","applicability":[],""" +
                """"sections":[{"title":"T","items":$nested}]}]}"""
        assertTrue(errors(text).isNotEmpty())
    }

    @Test
    fun integerWrittenWithExponentIsRefused() {
        assertEquals(
            listOf("$.cleaningTypes[0].credits[0].credits"),
            errors(cleaningType("1e1")).map { it.path },
        )
    }

    @Test
    fun integerWrittenWithTrailingZeroFractionIsRefused() {
        assertEquals(
            listOf("$.cleaningTypes[0].credits[0].credits"),
            errors(cleaningType("3.0")).map { it.path },
        )
    }

    @Test
    fun integerWithThousandsOfDigitsIsARangeErrorWithoutOverflow() {
        assertEquals(
            listOf("$.cleaningTypes[0].credits[0].credits"),
            errors(cleaningType("9".repeat(5_000))).map { it.path },
        )
    }

    @Test
    fun integerOutsideIntIsNotTruncatedIntoTheRange() {
        // 2^32 + 5 truncado para Int daria 5, que estaria dentro de 1..100.
        assertEquals(
            listOf("$.cleaningTypes[0].credits[0].credits"),
            errors(cleaningType("4294967301")).map { it.path },
        )
    }

    @Test
    fun negativeZeroIsOutOfTheCreditsRange() {
        assertEquals(1, errors(cleaningType("-0")).size)
    }

    @Test
    fun nanAndInfinityLiteralsAreRefused() {
        listOf("NaN", "Infinity", "-Infinity").forEach { literal ->
            assertTrue(errors(cleaningType(literal)).isNotEmpty(), literal)
        }
    }

    @Test
    fun trailingCommaInArrayOrObjectIsRefused() {
        assertTrue(errors("""{"version":1,"departments":[{"name":"A"},]}""").isNotEmpty())
        assertTrue(errors("""{"version":1,"departments":[{"name":"A",}]}""").isNotEmpty())
    }

    @Test
    fun commentsAreRefused() {
        assertTrue(errors("{\"version\":1 // comentário\n}").isNotEmpty())
        assertTrue(errors("{\"version\":1 /* comentário */}").isNotEmpty())
    }

    @Test
    fun rawNulCharacterInsideAStringIsRefused() {
        // RFC 8259 §7: caracteres de controle (U+0000 a U+001F) só entram em texto escapados.
        assertIs<LoadFileResult.Invalid>(result(department("\"A\u0000B\"")))
    }

    @Test
    fun rawLineBreakInsideAStringIsRefused() {
        assertIs<LoadFileResult.Invalid>(result(department("\"A\nB\"")))
    }

    @Test
    fun rawTabInsideAStringIsRefused() {
        assertIs<LoadFileResult.Invalid>(result(department("\"A\tB\"")))
    }

    @Test
    fun escapedQuotesAndStructureCharactersInsideStringsAreJustText() {
        val file = assertIs<LoadFileResult.Ok>(result(department("\"a\\\"}{,:[]\\\\\""))).file
        assertEquals("a\"}{,:[]\\", file.departments.single().name)
    }

    @Test
    fun repeatedKeyAfterANestedObjectValueIsStillRepeated() {
        val text = """{"version":1,"departments":[{"name":"A"}],"departments":[]}"""
        assertTrue(errors(text).any { it.path == "$.departments" })
    }

    @Test
    fun repeatedKeyDeepInsideAnArrayHasTheItemPath() {
        val text = """{"version":1,"departments":[{"name":"A"},{"name":"B","name":"C"}]}"""
        assertEquals(listOf("$.departments[1].name"), errors(text).map { it.path })
    }

    @Test
    fun giantStringInATextFieldIsALengthErrorWithoutEchoingIt() {
        val marker = "SEGREDO-NAO-ECOAR-"
        val giant = marker + "x".repeat(900_000)
        val errors = errors(department("\"$giant\""))
        assertEquals(listOf("$.departments[0].name"), errors.map { it.path })
        assertFalse(errors.any { marker in it.message || marker in it.path })
    }

    @Test
    fun giantUnknownKeyIsNotEchoedWholeInTheError() {
        val key = "k".repeat(500_000)
        val errors = errors("""{"version":1,"$key":1}""")
        assertTrue(errors.isNotEmpty())
        assertTrue(errors.all { it.path.length + it.message.length < 1_000 }, "erro com ${errors.first().path.length}")
    }

    @Test
    fun fileOfExactlyOneMebibyteIsReadAndOneByteMoreIsRefused() {
        val head = """{"version":1,"departments":[{"name":"A"}]}"""
        val exact = head + " ".repeat(LoadFileReader.MAX_BYTES - head.length)
        assertIs<LoadFileResult.Ok>(LoadFileReader.read(exact.toByteArray()))
        val over = errors("$exact ")
        assertEquals(listOf("$"), over.map { it.path })
    }

    @Test
    fun byteOrderMarkTwiceIsRefused() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        assertIs<LoadFileResult.Invalid>(LoadFileReader.read(bom + bom + """{"version":1}""".toByteArray()))
    }

    @Test
    fun overlongUtf8EncodingIsRefused() {
        // "/" codificado em dois bytes (0xC0 0xAF): UTF-8 inválido que decoders frouxos aceitam.
        val bytes =
            """{"version":1,"departments":[{"name":"""".toByteArray() +
                byteArrayOf(0xC0.toByte(), 0xAF.toByte()) + """"}]}""".toByteArray()
        assertIs<LoadFileResult.Invalid>(LoadFileReader.read(bytes))
    }

    @Test
    fun loneSurrogateEncodedAsUtf8IsRefused() {
        // U+D800 em UTF-8 (CESU): 0xED 0xA0 0x80 não é UTF-8 válido.
        val bytes =
            """{"version":1,"departments":[{"name":"""".toByteArray() +
                byteArrayOf(0xED.toByte(), 0xA0.toByte(), 0x80.toByte()) + """"}]}""".toByteArray()
        assertIs<LoadFileResult.Invalid>(LoadFileReader.read(bytes))
    }

    @Test
    fun versionWithFractionOrQuotesIsRefused() {
        assertTrue(errors("""{"version":1.0}""").any { it.path == "$.version" })
        assertTrue(errors("""{"version":"1"}""").any { it.path == "$.version" })
        assertTrue(errors("""{"version":null}""").any { it.path == "$.version" })
    }

    @Test
    fun booleanAsTextOrNumberIsRefused() {
        listOf("\"true\"", "1", "TRUE").forEach { value ->
            val text = """{"version":1,"cashPoints":[{"name":"Caixa","blindClose":$value}]}"""
            assertTrue(errors(text).isNotEmpty(), value)
        }
    }

    @Test
    fun nullForARequiredBooleanIsRefusedInsteadOfDefaulting() {
        val text = """{"version":1,"cashPoints":[{"name":"Caixa","blindClose":null}]}"""
        assertTrue(errors(text).any { it.path == "$.cashPoints[0].blindClose" })
    }

    @Test
    fun duplicateEmployeeByDepartmentAndNameIsRefusedWithoutEchoingTheName() {
        val person = "Fulana Marcada"
        val employee = """{"department":"HOUSEKEEPING","name":"$person","position":"Camareira"}"""
        val errors = errors("""{"version":1,"employees":[$employee,$employee]}""")
        assertEquals(listOf("$.employees[1]"), errors.map { it.path })
        assertFalse(errors.any { "Fulana" in it.message || "Marcada" in it.message })
    }

    @Test
    fun userAndEmployeeToStringCarryNeitherNameNorLogin() {
        val file = assertIs<LoadFileResult.Ok>(result(LoadSamples.full)).file
        val text = file.toString() + file.users.toString() + file.employees.toString()
        assertFalse("governanta.exemplo" in text, text)
        assertFalse("Pessoa Exemplo" in text, text)
    }

    @Test
    fun serviceChargeOutsideAChargeCodeIsRefusedBeforeAnyWrite() {
        // Contrato (TransactionCodeRequest.serviceChargeApplies): "só em `CHARGE`"; sem a conferência local, o 422
        // chega na fase 3, depois de gravar setores, turnos, modelos, tipos, faxinas, roles, usuários e colaboradores.
        val code =
            """{"code":"ISS","name":"ISS","kind":"TAX","revenueGroup":"TAXES","serviceChargeApplies":true,""" +
                """"serviceChargeRate":"10"}"""
        val errors = errors("""{"version":1,"transactionCodes":[$code]}""")
        assertEquals(listOf("$.transactionCodes[0].serviceChargeApplies"), errors.map { it.path })
    }
}
