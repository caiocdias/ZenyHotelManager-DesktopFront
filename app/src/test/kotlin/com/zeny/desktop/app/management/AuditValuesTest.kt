package com.zeny.desktop.app.management

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuditValuesTest {
    private fun flat(json: String) = AuditValues.flatten(Json.parseToJsonElement(json))

    @Test
    fun nestedObjectsAndListsBecomeDottedPaths() {
        val lines = flat("""{"guest":{"name":"Bia","phones":["1","2"],"address":{"city":"Rio"}},"active":true}""")
        assertEquals(
            listOf("guest.name", "guest.phones[0]", "guest.phones[1]", "guest.address.city", "active"),
            lines.map { it.path },
        )
        assertEquals(listOf("Bia", "1", "2", "Rio", "true"), lines.map { it.text })
        assertEquals("guest.name: Bia", lines.first().display)
    }

    @Test
    fun maskedValueStaysMasked() {
        val lines = flat("""{"password":"***","note":"a"}""")
        assertTrue(lines[0].masked)
        assertEquals("•••", lines[0].text)
        assertEquals("password: •••", lines[0].display)
        assertFalse(lines[1].masked)
    }

    @Test
    fun nullAndNumbersAreShownAsText() {
        val lines = flat("""{"a":null,"b":12.50,"c":[],"d":{}}""")
        assertEquals(listOf("nulo", "12.50", "vazio", "vazio"), lines.map { it.text })
        assertTrue(AuditValues.flatten(null).isEmpty())
        assertEquals("[0]", flat("""["x"]""").single().path)
    }

    @Test
    fun deepOrHugeObjectsAreTruncated() {
        val deep = "{\"a\":".repeat(20) + "1" + "}".repeat(20)
        val deepLines = flat(deep)
        assertEquals(AuditValues.MORE, deepLines.last().text)
        assertTrue(deepLines.size <= 2)

        val huge = (1..500).joinToString(",", "{", "}") { "\"k$it\":$it" }
        val hugeLines = flat(huge)
        assertEquals(AuditValues.MAX_LINES + 1, hugeLines.size)
        assertEquals(AuditValues.MORE, hugeLines.last().text)
        assertEquals("k1", hugeLines.first().path)

        val long = flat("""{"t":"${"x".repeat(5000)}"}""").single()
        assertTrue(long.text.length < 1000)
        assertNull(AuditValues.flatten(Json.parseToJsonElement("{}")).firstOrNull())
    }
}
