package com.zeny.desktop.seed.load

import com.zeny.desktop.seed.cli.Secret
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LoadSecretsTest {
    private val fakePassword = "FAKE-SENHA-TESTE-1"
    private val fakePin = "9876"

    private fun user(
        login: String,
        passwordEnv: String,
        pinEnv: String?,
        index: Int,
    ) = UserLoad(login, "Pessoa Fictícia", emptyList(), passwordEnv, pinEnv, "$.users[$index]")

    private val file =
        LoadFile(
            1,
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
            listOf(
                user("Ana.Exemplo", "ZENY_LOAD_USER_ANA_PASSWORD", "ZENY_LOAD_USER_ANA_PIN", 0),
                user("bia.exemplo", "ZENY_LOAD_USER_BIA_PASSWORD", null, 1),
            ),
            emptyList(),
            emptyList(),
            emptyList(),
        )

    private val env =
        mapOf(
            "ZENY_LOAD_USER_ANA_PASSWORD" to fakePassword,
            "ZENY_LOAD_USER_ANA_PIN" to fakePin,
            "ZENY_LOAD_USER_BIA_PASSWORD" to "$fakePassword-B",
        )

    private fun invalid(env: Map<String, String>) =
        assertIs<LoadSecretsResult.Invalid>(LoadSecrets.resolve(file, env)).errors

    private fun assertNoValue(
        errors: List<LoadError>,
        vararg values: String,
    ) {
        val text = errors.toString() + errors.joinToString { it.message }
        values.forEach { assertTrue(it !in text, text) }
    }

    @Test
    fun resolvesPasswordsAndPinsByNormalizedLogin() {
        val ok = assertIs<LoadSecretsResult.Ok>(LoadSecrets.resolve(file, env))
        assertEquals(Secret(fakePassword), ok.passwords["ana.exemplo"])
        assertEquals(Secret("$fakePassword-B"), ok.passwords["bia.exemplo"])
        assertEquals(mapOf("ana.exemplo" to Secret(fakePin)), ok.pins)
        listOf(
            fakePassword,
            fakePin,
            "ana.exemplo",
            "bia.exemplo",
        ).forEach { assertTrue(it !in ok.toString(), ok.toString()) }
    }

    /** A variável ausente ou vazia só é erro para o usuário novo, o que a fase 2 decide: aqui fica pendente. */
    private fun missing(env: Map<String, String>) =
        assertIs<LoadSecretsResult.Ok>(LoadSecrets.resolve(file, env)).missing

    @Test
    fun missingVariableIsPendingWithItsName() {
        assertEquals(
            mapOf(
                "bia.exemplo" to
                    listOf(
                        LoadError(
                            "$.users[1].passwordEnv",
                            "A variável ZENY_LOAD_USER_BIA_PASSWORD não está definida.",
                        ),
                    ),
            ),
            missing(env - "ZENY_LOAD_USER_BIA_PASSWORD"),
        )
    }

    @Test
    fun emptyVariableIsPendingWithItsName() {
        assertEquals(
            mapOf(
                "ana.exemplo" to
                    listOf(
                        LoadError("$.users[0].pinEnv", "A variável ZENY_LOAD_USER_ANA_PIN está vazia."),
                    ),
            ),
            missing(env + ("ZENY_LOAD_USER_ANA_PIN" to "")),
        )
    }

    @Test
    fun passwordOutsideTwelveTo128IsAnErrorWithoutTheValue() {
        val short = "FAKE-curta"
        val long = "F".repeat(129)
        val errors = invalid(env + ("ZENY_LOAD_USER_ANA_PASSWORD" to short) + ("ZENY_LOAD_USER_BIA_PASSWORD" to long))
        assertEquals(
            listOf(
                LoadError(
                    "$.users[0].passwordEnv",
                    "A senha em ZENY_LOAD_USER_ANA_PASSWORD deve ter de 12 a 128 caracteres.",
                ),
                LoadError(
                    "$.users[1].passwordEnv",
                    "A senha em ZENY_LOAD_USER_BIA_PASSWORD deve ter de 12 a 128 caracteres.",
                ),
            ),
            errors,
        )
        assertNoValue(errors, short, long)
        assertIs<LoadSecretsResult.Ok>(
            LoadSecrets.resolve(file, env + ("ZENY_LOAD_USER_ANA_PASSWORD" to "F".repeat(12))),
        )
        assertIs<LoadSecretsResult.Ok>(
            LoadSecrets.resolve(
                file,
                env + ("ZENY_LOAD_USER_ANA_PASSWORD" to "F".repeat(128)),
            ),
        )
    }

    @Test
    fun pinOutsideFourToEightDigitsIsAnErrorWithoutTheValue() {
        listOf("123", "123456789", "12a4", " 1234").forEach { bad ->
            val errors = invalid(env + ("ZENY_LOAD_USER_ANA_PIN" to bad))
            assertEquals(
                listOf(LoadError("$.users[0].pinEnv", "O PIN em ZENY_LOAD_USER_ANA_PIN deve ter de 4 a 8 dígitos.")),
                errors,
            )
            assertNoValue(errors, bad.trim())
        }
    }

    @Test
    fun allUsersAreCheckedAndNoMessageCarriesLoginOrName() {
        val errors = missing(emptyMap()).values.flatten()
        assertEquals(
            listOf("$.users[0].passwordEnv", "$.users[0].pinEnv", "$.users[1].passwordEnv"),
            errors.map { it.path },
        )
        assertNoValue(errors, "Exemplo", "exemplo", "Fictícia")
    }
}
