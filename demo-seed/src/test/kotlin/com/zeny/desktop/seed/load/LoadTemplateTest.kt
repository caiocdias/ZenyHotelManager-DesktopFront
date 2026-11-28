package com.zeny.desktop.seed.load

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LoadTemplateTest {
    private val text = LoadTemplate.render()

    @Test
    fun templateIsReadWithoutErrors() {
        assertIs<LoadFileResult.Ok>(
            LoadFileReader.read(text.toByteArray()),
            LoadFileReader.read(text.toByteArray()).toString(),
        )
    }

    @Test
    fun templateHasAnExampleOfEverySection() {
        val f = assertIs<LoadFileResult.Ok>(LoadFileReader.read(text.toByteArray())).file
        val sizes =
            listOf(
                f.departments,
                f.shifts,
                f.checklistTemplates,
                f.cleaningTypes,
                f.scheduledCleanings,
                f.roles,
                f.users,
                f.employees,
                f.cashPoints,
                f.transactionCodes,
            ).map { it.size }
        assertTrue(sizes.all { it >= 1 }, sizes.toString())
        val root = Json.parseToJsonElement(text).jsonObject
        assertEquals(11, root.keys.size, root.keys.toString())
    }

    @Test
    fun templateCarriesNoSecretValueOnlyVariableNames() {
        val f = assertIs<LoadFileResult.Ok>(LoadFileReader.read(text.toByteArray())).file
        f.users.forEach { u ->
            assertTrue(u.passwordEnv.startsWith("ZENY_LOAD_USER_"), u.passwordEnv)
            u.pinEnv?.let { assertTrue(it.startsWith("ZENY_LOAD_USER_"), it) }
        }
        val keys = mutableListOf<String>()

        fun walk(e: JsonElement) {
            if (e is JsonObject) {
                keys += e.keys
                e.values.forEach(::walk)
            }
            if (e is JsonArray) e.forEach(::walk)
        }
        walk(Json.parseToJsonElement(text))
        val secretish = keys.filter { k -> listOf("password", "pin", "secret", "senha").any { it in k.lowercase() } }
        assertEquals(setOf("passwordEnv", "pinEnv"), secretish.toSet())
        assertTrue("ZENY_LOAD_ADMIN" !in text && "ZENY_SEED" !in text, text)
    }

    @Test
    fun templateEndsWithNewline() {
        assertTrue(text.endsWith("\n"))
    }
}
