package com.zeny.desktop.seed.load

import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.io.PrintStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import kotlin.system.exitProcess

private const val FAILURE = 1
private const val USAGE_ERROR = 2

/**
 * A casca da carga inicial de implantação. Códigos: 0 concluído, ajuda ou modelo gravado; 1 falha da carga ou arquivo
 * recusado (os erros no `err`, nada gravado); 2 uso inválido (mensagem e uso no `err`). [load] recebe o arquivo já
 * validado (fase 1) e os segredos dos usuários já lidos, e faz as fases 2 e 3, relatando cada linha pelo primeiro
 * callback (`out`) e a recusa da fase 2 pelo segundo (`err`).
 */
fun runLoadCli(
    args: List<String>,
    env: Map<String, String>,
    out: PrintStream,
    err: PrintStream,
    load: suspend (LoadConfig, LoadFile, LoadSecretsResult.Ok, (String) -> Unit, (String) -> Unit) -> Int,
): Int =
    when (val parsed = LoadArgs.parse(args, env)) {
        LoadParse.Help -> {
            out.println(LoadArgs.usage)
            0
        }

        is LoadParse.Invalid -> {
            err.println(parsed.message)
            err.println()
            err.println(LoadArgs.usage)
            USAGE_ERROR
        }

        is LoadParse.Template -> {
            writeTemplate(parsed.path, out, err)
        }

        is LoadParse.Ok -> {
            val file = readFile(parsed.config.file, err)?.let { validated(it, err) }
            val secrets = file?.let { resolved(it, env, err) }
            if (file == null ||
                secrets == null
            ) {
                FAILURE
            } else {
                runBlocking { load(parsed.config, file, secrets, out::println, err::println) }
            }
        }
    }

private fun writeTemplate(
    path: Path,
    out: PrintStream,
    err: PrintStream,
): Int =
    try {
        Files.writeString(path, LoadTemplate.render(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        out.println("Modelo gravado em $path. Preencha, apague as seções que não usa e rode com --file.")
        0
    } catch (
        @Suppress("SwallowedException") e: FileAlreadyExistsException,
    ) {
        err.println("O arquivo $path já existe; o modelo não foi gravado. Escolha outro nome.")
        FAILURE
    } catch (
        @Suppress("SwallowedException") e: IOException,
    ) {
        err.println("Não foi possível gravar o modelo em $path.")
        FAILURE
    }

/** Lê no máximo um byte além do limite: o leitor recusa o arquivo grande sem que o resto seja lido. */
private fun readFile(
    path: Path,
    err: PrintStream,
): ByteArray? =
    try {
        Files.newInputStream(path).use { it.readNBytes(LoadFileReader.MAX_BYTES + 1) }
    } catch (
        @Suppress("SwallowedException") e: IOException,
    ) {
        null.also { err.println("Não foi possível ler o arquivo de carga.") }
    }

private fun validated(
    bytes: ByteArray,
    err: PrintStream,
): LoadFile? =
    when (val result = LoadFileReader.read(bytes)) {
        is LoadFileResult.Ok -> result.file
        is LoadFileResult.Invalid -> null.also { refused(result.errors, err) }
    }

private fun resolved(
    file: LoadFile,
    env: Map<String, String>,
    err: PrintStream,
): LoadSecretsResult.Ok? =
    when (val result = LoadSecrets.resolve(file, env)) {
        is LoadSecretsResult.Ok -> result
        is LoadSecretsResult.Invalid -> null.also { refused(result.errors, err) }
    }

private fun refused(
    errors: List<LoadError>,
    err: PrintStream,
) = refusalLines(errors).forEach(err::println)

/** O arquivo recusado (na fase 1 ou na 2): a contagem e uma linha `caminho: mensagem` por erro. */
internal fun refusalLines(errors: List<LoadError>): List<String> {
    val count = if (errors.size == 1) "1 erro" else "${errors.size} erros"
    return listOf("Arquivo de carga recusado; nada foi gravado ($count):") +
        errors.map { "  ${it.path}: ${it.message}" }
}

fun main(args: Array<String>) {
    val load: suspend (LoadConfig, LoadFile, LoadSecretsResult.Ok, (String) -> Unit, (String) -> Unit) -> Int =
        { config, file, secrets, out, err -> LoadProgram.run(config, file, secrets, out, err) }
    exitProcess(runLoadCli(args.toList(), System.getenv(), System.out, System.err, load))
}
