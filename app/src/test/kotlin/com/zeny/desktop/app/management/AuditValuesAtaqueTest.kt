package com.zeny.desktop.app.management

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Ataques ao `AuditValues.flatten`: o `before`/`after` livre do servidor é entrada não confiável. */
class AuditValuesAtaqueTest {
    private fun nestedObjects(
        containers: Int,
        leaf: JsonElement,
    ): JsonElement {
        var node: JsonElement = leaf
        repeat(containers) { node = JsonObject(mapOf("a" to node)) }
        return node
    }

    @Test
    fun nonObjectRootsNeverCrash() {
        assertEquals(listOf("nulo"), AuditValues.flatten(JsonNull).map { it.text })
        assertEquals(listOf("12"), AuditValues.flatten(JsonPrimitive(12)).map { it.text })
        assertEquals(listOf("texto"), AuditValues.flatten(JsonPrimitive("texto")).map { it.text })
        assertEquals(listOf("true"), AuditValues.flatten(JsonPrimitive(true)).map { it.text })
        assertTrue(AuditValues.flatten(JsonArray(emptyList())).isEmpty())
    }

    @Test
    fun maskedStringAsRootStaysMasked() {
        val line = AuditValues.flatten(JsonPrimitive("***")).single()
        assertTrue(line.masked)
        assertEquals("•••", line.display)
    }

    @Test
    fun maskedValuesInsideListsAndNestedObjectsStayMasked() {
        val json =
            buildJsonObject {
                put("docs", buildJsonArray { add(JsonPrimitive("***")) })
                put("a", buildJsonObject { put("b", buildJsonObject { put("cpf", "***") }) })
            }
        val lines = AuditValues.flatten(json)
        assertEquals(listOf("docs[0]", "a.b.cpf"), lines.map { it.path })
        assertTrue(lines.all { it.masked && it.text == "•••" })
        assertFalse(lines.any { it.display.contains("***") })
    }

    @Test
    fun onlyTheExactMaskIsTreatedAsMasked() {
        val lines =
            AuditValues.flatten(
                buildJsonObject {
                    put("a", "****")
                    put("b", " *** ")
                    put("c", "x***")
                },
            )
        assertTrue(lines.none { it.masked })
        assertEquals(listOf("****", " *** ", "x***"), lines.map { it.text })
    }

    @Test
    fun depthBoundaryShowsEightContainersAndTruncatesTheNinth() {
        val within = AuditValues.flatten(nestedObjects(AuditValues.MAX_DEPTH, JsonPrimitive(1)))
        assertEquals(listOf("a.a.a.a.a.a.a.a"), within.map { it.path })
        assertEquals("1", within.single().text)

        val beyond = AuditValues.flatten(nestedObjects(AuditValues.MAX_DEPTH + 1, JsonPrimitive(1)))
        assertEquals(AuditValues.MORE, beyond.last().text)
        assertTrue(beyond.none { it.text == "1" })
    }

    @Test
    fun veryDeepStructureTruncatesWithoutStackProblems() {
        val deep = nestedObjects(50_000, JsonPrimitive("x"))
        val lines = AuditValues.flatten(deep)
        assertEquals(AuditValues.MORE, lines.last().text)
        assertTrue(lines.size <= AuditValues.MAX_LINES + 1)
    }

    @Test
    fun exactlyMaxLinesHasNoTruncationMarkerAndOneMoreHas() {
        val exact = JsonArray((1..AuditValues.MAX_LINES).map { JsonPrimitive(it) })
        val exactLines = AuditValues.flatten(exact)
        assertEquals(AuditValues.MAX_LINES, exactLines.size)
        assertTrue(exactLines.none { it.text == AuditValues.MORE })

        val over = AuditValues.flatten(JsonArray((1..AuditValues.MAX_LINES + 1).map { JsonPrimitive(it) }))
        assertEquals(AuditValues.MAX_LINES + 1, over.size)
        assertEquals(AuditValues.MORE, over.last().text)
    }

    @Test
    fun hugeListOfEmptyContainersIsBounded() {
        val huge = JsonArray((1..100_000).map { JsonObject(emptyMap()) })
        val lines = AuditValues.flatten(huge)
        assertEquals(AuditValues.MAX_LINES + 1, lines.size)
        assertEquals(AuditValues.MORE, lines.last().text)
    }

    @Test
    fun keysWithDotsBracketsAndEmptyNamesDoNotCrashAndKeepTheirValue() {
        val json =
            buildJsonObject {
                put("a.b", "1")
                put("c[0]", "2")
                put("", "3")
            }
        val lines = AuditValues.flatten(json)
        assertEquals(3, lines.size)
        assertEquals(listOf("1", "2", "3"), lines.map { it.text })
        assertEquals("a.b: 1", lines[0].display)
    }

    @Test
    fun veryLongKeysAndValuesAreCut() {
        val json = buildJsonObject { put("k".repeat(10_000), "v".repeat(100_000)) }
        val line = AuditValues.flatten(json).single()
        assertTrue(line.path.length <= 200, "caminho ${line.path.length}")
        assertTrue(line.text.length <= 501, "texto ${line.text.length}")
    }

    @Test
    fun cuttingALongTextNeverLeavesALoneSurrogate() {
        val emoji = "😀"
        val text = "a".repeat(499) + emoji + "tail"
        val line = AuditValues.flatten(buildJsonObject { put("t", text) }).single()
        val cut = line.text.removeSuffix("…")
        assertFalse(cut.isNotEmpty() && Character.isHighSurrogate(cut.last()), "surrogate solto no corte")
    }

    @Test
    fun nullInsideListAndNumbersKeepTheirText() {
        val lines =
            AuditValues.flatten(
                buildJsonArray {
                    add(JsonNull)
                    add(JsonPrimitive(7))
                    add(JsonPrimitive(-0.5))
                },
            )
        assertEquals(listOf("nulo", "7", "-0.5"), lines.map { it.text })
    }
}
