package com.zeny.desktop.seed.load

import com.zeny.desktop.seed.cli.Secret

sealed interface LoadSecretsResult {
    /** Senhas provisórias e PINs pelo login normalizado (minúsculas); o `toString` não cita login nem valor. */
    class Ok(
        val passwords: Map<String, Secret>,
        val pins: Map<String, Secret>,
    ) : LoadSecretsResult {
        override fun toString() = "Ok(passwords=${passwords.size}, pins=${pins.size})"
    }

    data class Invalid(
        val errors: List<LoadError>,
    ) : LoadSecretsResult
}

/**
 * Lê das variáveis de ambiente que o arquivo nomeia a senha provisória (de 12 a 128 caracteres) e o PIN (de 4 a 8
 * dígitos) de cada usuário. As mensagens citam o caminho e o nome da variável, nunca o valor, o login nem o nome.
 */
object LoadSecrets {
    private val PASSWORD_LENGTH = 12..128
    private val PIN = Regex("^\\d{4,8}$")

    fun resolve(
        file: LoadFile,
        env: Map<String, String>,
    ): LoadSecretsResult {
        val errors = LoadErrors()

        fun read(
            path: String,
            name: String,
            valid: (String) -> Boolean,
            rule: String,
        ): Secret? {
            val value = env[name]
            val problem =
                when {
                    value == null -> "A variável $name não está definida."
                    value.isEmpty() -> "A variável $name está vazia."
                    !valid(value) -> rule
                    else -> null
                }
            problem?.let { errors.add(path, it) }
            return value?.takeIf { problem == null }?.let(::Secret)
        }
        val passwords = mutableMapOf<String, Secret>()
        val pins = mutableMapOf<String, Secret>()
        file.users.forEach { u ->
            val login = LoadRules.normalized(u.login)
            val passwordRule = "A senha em ${u.passwordEnv} deve ter de 12 a 128 caracteres."
            read("${u.path}.passwordEnv", u.passwordEnv, { it.length in PASSWORD_LENGTH }, passwordRule)
                ?.let { passwords[login] = it }
            u.pinEnv?.let { pinEnv ->
                read("${u.path}.pinEnv", pinEnv, PIN::matches, "O PIN em $pinEnv deve ter de 4 a 8 dígitos.")
                    ?.let { pins[login] = it }
            }
        }
        val found = errors.toList()
        return if (found.isEmpty()) LoadSecretsResult.Ok(passwords, pins) else LoadSecretsResult.Invalid(found)
    }
}
