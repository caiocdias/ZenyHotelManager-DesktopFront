package com.zeny.desktop.seed.load

import com.zeny.desktop.seed.load.LoadRunnerFixtures.file
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Ataques do testador aos segredos dos usuários: nomes de variável e valores fora da regra, sem eco do valor. */
class LoadSecretsAttackTest {
    private fun user(
        passwordEnv: String,
        pinEnv: String? = null,
    ): String {
        val pin = pinEnv?.let { ""","pinEnv":"$it"""" }.orEmpty()
        return """{"version":1,"users":[{"login":"pessoa.exemplo","name":"Pessoa","roles":[],""" +
            """"passwordEnv":"$passwordEnv"$pin}]}"""
    }

    private fun readerErrors(json: String) =
        assertIs<LoadFileResult.Invalid>(LoadFileReader.read(json.toByteArray())).errors

    @Test
    fun sameVariableForPasswordAndPinOfOneUserIsRefused() {
        val errors = readerErrors(user("ZENY_LOAD_USER_A", "ZENY_LOAD_USER_A"))
        assertEquals(listOf("$.users[0].pinEnv"), errors.map { it.path })
    }

    @Test
    fun variableNamesCloseToThePatternAreRefused() {
        listOf(
            "zeny_load_user_a",
            "ZENY_LOAD_USER_",
            "ZENY_LOAD_USER_a",
            "ZENY_LOAD_USER_A-B",
            "ZENY_LOAD_USER_A\n",
            " ZENY_LOAD_USER_A",
            "ZENY_LOAD_USER_" + "A".repeat(61),
            "ZENY_LOAD_USERS_A",
        ).forEach { name ->
            val json = user(name.replace("\n", "\\n"))
            assertTrue(readerErrors(json).any { it.path == "$.users[0].passwordEnv" }, name)
        }
    }

    @Test
    fun pinWithNonAsciiDigitsIsRefusedWithoutTheValue() {
        val value = "١٢٣٤"
        val loaded = file(user("ZENY_LOAD_USER_P", "ZENY_LOAD_USER_N"))
        val env = mapOf("ZENY_LOAD_USER_P" to "senha-ficticia-12", "ZENY_LOAD_USER_N" to value)
        val errors = assertIs<LoadSecretsResult.Invalid>(LoadSecrets.resolve(loaded, env)).errors
        assertEquals(listOf("$.users[0].pinEnv"), errors.map { it.path })
        assertFalse(errors.toString().contains(value))
    }

    @Test
    fun pinWithSurroundingSpacesIsRefusedWithoutTheValue() {
        val loaded = file(user("ZENY_LOAD_USER_P", "ZENY_LOAD_USER_N"))
        val env = mapOf("ZENY_LOAD_USER_P" to "senha-ficticia-12", "ZENY_LOAD_USER_N" to " 1234 ")
        val errors = assertIs<LoadSecretsResult.Invalid>(LoadSecrets.resolve(loaded, env)).errors
        assertEquals(listOf("$.users[0].pinEnv"), errors.map { it.path })
    }

    @Test
    fun okResultAndItsSecretsNeverPrintTheValues() {
        val password = "MARCA-SENHA-FICTICIA"
        val pin = "975310"
        val loaded = file(user("ZENY_LOAD_USER_P", "ZENY_LOAD_USER_N"))
        val ok =
            assertIs<LoadSecretsResult.Ok>(
                LoadSecrets.resolve(loaded, mapOf("ZENY_LOAD_USER_P" to password, "ZENY_LOAD_USER_N" to pin)),
            )
        val printed = "$ok ${ok.passwords} ${ok.pins} ${ok.passwords.values} ${ok.pins.values}"
        assertFalse(password in printed, printed)
        assertFalse(pin in printed, printed)
        assertFalse("pessoa.exemplo" in ok.toString())
    }
}
