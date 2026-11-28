package com.zeny.desktop.seed.load

import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.config.ServerUrlProblem
import com.zeny.desktop.seed.cli.Secret
import java.net.URI
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** O que a carga precisa para abrir a sessão do administrador e ler o arquivo; [checkOnly] valida sem gravar. */
data class LoadConfig(
    val server: ServerUrl,
    val adminLogin: String,
    val adminPassword: Secret,
    val adminNewPassword: Secret?,
    val file: Path,
    val checkOnly: Boolean,
)

sealed interface LoadParse {
    data class Ok(
        val config: LoadConfig,
    ) : LoadParse

    /** Gravar o modelo do arquivo em [path], sem abrir sessão. */
    data class Template(
        val path: Path,
    ) : LoadParse

    data object Help : LoadParse

    data class Invalid(
        val message: String,
    ) : LoadParse
}

/**
 * Lê a linha de comando da carga. O endereço e o login vêm do argumento ou da variável (`ZENY_LOAD_SERVER`,
 * `ZENY_LOAD_ADMIN_LOGIN`; o argumento vence); as senhas só das variáveis, nunca da linha de comando. O endereço passa
 * pelo `ServerUrl.check`: `https://`, ou `http://` só na rede local. Nenhuma mensagem ecoa um valor.
 */
object LoadArgs {
    private const val PASSWORD_ENV = "ZENY_LOAD_ADMIN_PASSWORD"
    private const val NEW_PASSWORD_ENV = "ZENY_LOAD_ADMIN_NEW_PASSWORD"
    private const val INVALID_SERVER = "Endereço inválido. Use https://endereço ou http://endereço:porta na rede local."
    private const val PLAIN_HTTP_SERVER = "Endereço sem criptografia fora da rede local. Use https://endereço."
    private const val NO_FILE = "Informe --file ARQUIVO (ou --template ARQUIVO para gerar o modelo)."
    private const val SERVER_WITH_PATH = "Informe só o endereço e a porta, sem caminho."
    private val PASSWORD_LENGTH = 12..128
    private val VALUE_OPTIONS = setOf("server", "admin-login", "file", "template")
    private val FLAG_OPTIONS = setOf("check")
    private val SECRET_OPTIONS = setOf("admin-password", "admin-new-password")
    private val ENV = mapOf("server" to "ZENY_LOAD_SERVER", "admin-login" to "ZENY_LOAD_ADMIN_LOGIN")

    val usage: String =
        """
        Uso: zeny-load --template ARQUIVO
             zeny-load --file ARQUIVO [--check] [--server URL] [--admin-login LOGIN]

        Carga inicial de implantação: gera o modelo do arquivo de carga ou carrega no servidor o arquivo preenchido.
        O arquivo inteiro é validado antes da primeira gravação; rodar de novo com o mesmo arquivo não duplica nada.

          --template ARQUIVO     grava o modelo do arquivo de carga (nunca sobrescreve) e sai, sem falar com o servidor
          --file ARQUIVO         valida o arquivo, confere as referências no servidor e grava o que falta
          --check                com --file: valida o arquivo e as referências no servidor, sem gravar nada
          --server URL           ZENY_LOAD_SERVER (https://endereço; http://endereço:porta só na rede local)
          --admin-login LOGIN    ZENY_LOAD_ADMIN_LOGIN
          -h, --help             mostra esta ajuda

        Senhas só por variável de ambiente, nunca na linha de comando:
          ZENY_LOAD_ADMIN_PASSWORD       senha do administrador (de 12 a 128 caracteres)
          ZENY_LOAD_ADMIN_NEW_PASSWORD   senha nova, se o servidor exigir a troca (opcional)
          ZENY_LOAD_USER_*               senha provisória e PIN de cada usuário, nos nomes que o arquivo indica
        """.trimIndent()

    fun parse(
        args: List<String>,
        env: Map<String, String>,
    ): LoadParse =
        if (args.any { it == "--help" || it == "-h" }) {
            LoadParse.Help
        } else {
            try {
                build(readOptions(args), env)
            } catch (e: Failure) {
                LoadParse.Invalid(e.message)
            }
        }

    private fun build(
        given: Map<String, String?>,
        env: Map<String, String>,
    ): LoadParse {
        val template = given["template"]
        val file = given["file"]
        val checkOnly = "check" in given
        val problem =
            when {
                template != null && (file != null || checkOnly) -> "Use --template ou --file, um só."
                template == null && file == null && checkOnly -> "--check só vale com --file."
                template == null && file == null -> NO_FILE
                else -> null
            }
        problem?.let { throw Failure(it) }
        return template?.let { LoadParse.Template(path(it)) }
            ?: LoadParse.Ok(config(given, env, path(file.orEmpty()), checkOnly))
    }

    private fun config(
        given: Map<String, String?>,
        env: Map<String, String>,
        file: Path,
        checkOnly: Boolean,
    ): LoadConfig {
        fun required(name: String) =
            (given[name] ?: env[ENV.getValue(name)])?.takeIf { it.isNotBlank() }
                ?: throw Failure("Falta --$name (ou ${ENV.getValue(name)}).")
        val server = server(required("server"))
        val login = required("admin-login")
        val password =
            password(
                PASSWORD_ENV,
                env[PASSWORD_ENV] ?: throw Failure("Falta a senha do administrador em $PASSWORD_ENV."),
            )
        val newPassword = env[NEW_PASSWORD_ENV]?.let { password(NEW_PASSWORD_ENV, it) }
        return LoadConfig(server, login, password, newPassword, file, checkOnly)
    }

    private fun password(
        name: String,
        value: String,
    ): Secret =
        value.takeIf { it.length in PASSWORD_LENGTH }?.let(::Secret)
            ?: throw Failure("A senha em $name deve ter de 12 a 128 caracteres.")

    private fun server(raw: String): ServerUrl {
        val problem =
            when (ServerUrl.check(raw)) {
                ServerUrlProblem.MALFORMED -> INVALID_SERVER
                ServerUrlProblem.PLAIN_HTTP_OUTSIDE_LAN -> PLAIN_HTTP_SERVER
                null -> null
            }
        val url = ServerUrl.parse(raw)?.takeIf { problem == null } ?: throw Failure(problem.orEmpty())
        if (URI(url.value).rawPath.orEmpty().isNotEmpty()) throw Failure(SERVER_WITH_PATH)
        return url
    }

    private fun path(raw: String): Path =
        try {
            Path.of(raw)
        } catch (
            @Suppress("SwallowedException") e: InvalidPathException,
        ) {
            throw Failure("Caminho de arquivo inválido.")
        }

    /** As opções dadas; uma opção de valor leva o valor, `--check` leva `null`. */
    private fun readOptions(args: List<String>): Map<String, String?> {
        val given = mutableMapOf<String, String?>()
        var i = 0
        while (i < args.size) {
            val arg = args[i]
            val name = optionName(arg)
            val inline = if ('=' in arg) arg.substringAfter('=') else null
            when {
                name in FLAG_OPTIONS && inline != null -> {
                    throw Failure("--$name não leva valor.")
                }

                name in FLAG_OPTIONS -> {
                    given[name] = null
                }

                inline != null -> {
                    given[name] = inline
                }

                else -> {
                    val next =
                        args.getOrNull(i + 1)?.takeIf { !it.startsWith("--") }
                            ?: throw Failure("Falta o valor de --$name.")
                    given[name] = next
                    i++
                }
            }
            i++
        }
        return given
    }

    /** Só um token que começa com "--" pode ser citado; qualquer outro pode ser um segredo solto. */
    private fun optionName(arg: String): String {
        val name = arg.substringBefore('=').removePrefix("--")
        val problem =
            when {
                !arg.startsWith("--") -> "Argumento inesperado; use --opção valor ou --opção=valor."
                name in SECRET_OPTIONS -> "Senhas só por variável de ambiente ($PASSWORD_ENV, $NEW_PASSWORD_ENV)."
                name !in VALUE_OPTIONS && name !in FLAG_OPTIONS -> "Opção desconhecida: --$name."
                else -> null
            }
        return name.takeIf { problem == null } ?: throw Failure(problem.orEmpty())
    }

    private class Failure(
        override val message: String,
    ) : Exception(message)
}
