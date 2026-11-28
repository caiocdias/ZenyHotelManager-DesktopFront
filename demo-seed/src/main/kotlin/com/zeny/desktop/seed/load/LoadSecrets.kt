package com.zeny.desktop.seed.load

import com.zeny.desktop.seed.cli.Secret

sealed interface LoadSecretsResult {
    /**
     * Senhas provisórias e PINs pelo login normalizado (minúsculas); [missing], também pelo login, são as variáveis
     * ausentes ou vazias, que só são erro para o usuário novo (a fase 2 decide). O `toString` não cita login nem valor.
     */
    class Ok(
        val passwords: Map<String, Secret>,
        val pins: Map<String, Secret>,
        val missing: Map<String, List<LoadError>> = emptyMap(),
    ) : LoadSecretsResult {
        override fun toString() = "Ok(passwords=${passwords.size}, pins=${pins.size}, missing=${missing.size})"
    }

    data class Invalid(
        val errors: List<LoadError>,
    ) : LoadSecretsResult
}

/**
 * Lê das variáveis de ambiente que o arquivo nomeia a senha provisória (de 12 a 128 caracteres) e o PIN (de 4 a 8
 * dígitos) de cada usuário. O valor fora da regra é erro já aqui; a variável ausente ou vazia fica pendente
 * ([LoadSecretsResult.Ok.missing]), porque o usuário que já existe no servidor não a usa. As mensagens citam o caminho
 * e o nome da variável, nunca o valor, o login nem o nome.
 */
object LoadSecrets {
    private val PASSWORD_LENGTH = 12..128
    private val PIN = Regex("^\\d{4,8}$")

    fun resolve(
        file: LoadFile,
        env: Map<String, String>,
    ): LoadSecretsResult {
        val errors = LoadErrors()
        val missing = mutableMapOf<String, MutableList<LoadError>>()

        fun read(
            login: String,
            path: String,
            name: String,
            valid: (String) -> Boolean,
            rule: String,
        ): Secret? {
            val value = env[name]
            val absent =
                when {
                    value == null -> "A variável $name não está definida."
                    value.isEmpty() -> "A variável $name está vazia."
                    else -> null
                }
            absent?.let { missing.getOrPut(login) { mutableListOf() } += LoadError(path, it) }
            if (value.isNullOrEmpty()) return null
            if (!valid(value)) errors.add(path, rule)
            return value.takeIf(valid)?.let(::Secret)
        }
        val passwords = mutableMapOf<String, Secret>()
        val pins = mutableMapOf<String, Secret>()
        file.users.forEach { u ->
            val login = LoadRules.normalized(u.login)
            val passwordRule = "A senha em ${u.passwordEnv} deve ter de 12 a 128 caracteres."
            read(login, "${u.path}.passwordEnv", u.passwordEnv, { it.length in PASSWORD_LENGTH }, passwordRule)
                ?.let { passwords[login] = it }
            u.pinEnv?.let { pinEnv ->
                read(login, "${u.path}.pinEnv", pinEnv, PIN::matches, "O PIN em $pinEnv deve ter de 4 a 8 dígitos.")
                    ?.let { pins[login] = it }
            }
        }
        val found = errors.toList()
        return if (found.isEmpty()) LoadSecretsResult.Ok(passwords, pins, missing) else LoadSecretsResult.Invalid(found)
    }
}
