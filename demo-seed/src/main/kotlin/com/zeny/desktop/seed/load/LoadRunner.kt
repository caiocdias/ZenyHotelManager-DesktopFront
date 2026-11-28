package com.zeny.desktop.seed.load

import com.zeny.desktop.core.error.ApiError

sealed interface LoadOutcome {
    /** A fase 3 terminou; [report] tem uma linha por item. */
    data class Done(
        val report: LoadReport,
    ) : LoadOutcome

    /** `--check`: as referências conferem com o servidor; nada foi gravado. */
    data object Checked : LoadOutcome

    /** A fase 2 recusou o arquivo, com todos os erros; nada foi gravado. */
    data class Refused(
        val errors: List<LoadError>,
    ) : LoadOutcome
}

/** A escrita do item em [path] falhou com [error]; o que veio antes dele ficou gravado. */
class LoadWriteFailure(
    val path: String,
    val error: ApiError,
) : Exception(error) {
    override val message: String get() = "Falha na escrita de $path"
}

/**
 * A carga do arquivo já validado (fase 1): a fase 2 lê o servidor (ativos e inativos) e resolve todas as referências
 * do arquivo, sem escrever; com algum erro, recusa o arquivo inteiro. Sem erro, e fora do `--check`, a fase 3 grava
 * na ordem das dependências o que ainda não existe. As seções de acesso, pessoal e financeiro entram como mais uma
 * resolução e mais um escritor (os segredos dos usuários vêm em [run]).
 */
class LoadRunner(
    private val gateway: LoadGateway,
    private val report: LoadReport,
) {
    @Suppress("UnusedParameter") // os segredos são das seções de usuários, que entram na próxima fatia
    suspend fun run(
        file: LoadFile,
        secrets: LoadSecretsResult.Ok,
        checkOnly: Boolean,
    ): LoadOutcome {
        val server = ServerSnapshot.read(gateway)
        val errors = HousekeepingResolution(file, server).errors()
        return when {
            errors.isNotEmpty() -> {
                LoadOutcome.Refused(errors)
            }

            checkOnly -> {
                LoadOutcome.Checked
            }

            else -> {
                HousekeepingWriter(gateway, server, report).write(file)
                LoadOutcome.Done(report)
            }
        }
    }
}
