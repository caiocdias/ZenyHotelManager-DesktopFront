package com.zeny.desktop.app.folio

import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.fail

private const val ACTION_SCRIPT = "tools/server-env/fake-psp.sh"
private const val ACTION_TIMEOUT_SECONDS = 120L
private const val RETRY_PAUSE_MILLIS = 3_000L

/** O maior intervalo dos jobs de pagamento do `zeny-front` (override: `PT10S`) mais 60 s: o teto de toda espera. */
internal const val FINAL_STATE_CEILING_SECONDS = 70L

private const val COMPOSE_PREFIX_ENV = "ZENY_FAKE_PSP_COMPOSE"

/**
 * A ação do operador do provedor falso (`tools/server-env/fake-psp.sh`, M8 E01) chamada pelas verificações ao vivo:
 * é o mesmo comando do operador da demonstração, por `ProcessBuilder` com `timeout`. Com `ZENY_FAKE_PSP_COMPOSE`
 * (as palavras de `docker compose -p zeny-front -f ... --profile zeny-front-acoes run --rm fake-psp-acao`, sem
 * espaço em caminho), roda esse comando no lugar do atalho: é o do `LEIA-ME` do pacote, para provar que a demonstração
 * sobe e aprova só com ele. A saída da ação não traz o `Authorization` do mock (só id, valor e hora), então pode ir
 * à mensagem de falha.
 */
internal object FakePspAction {
    private fun script(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, ACTION_SCRIPT)
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        fail("não achei $ACTION_SCRIPT acima de ${System.getProperty("user.dir")}")
    }

    /** Roda `fake-psp.sh <args>` e devolve o código de saída e o texto (stdout e stderr juntos). */
    fun run(vararg args: String): Pair<Int, String> {
        val prefix = System.getenv(COMPOSE_PREFIX_ENV).orEmpty().trim()
        val command = if (prefix.isEmpty()) listOf("bash", script().path) else prefix.split(Regex("\\s+"))
        val process =
            ProcessBuilder(listOf("timeout", ACTION_TIMEOUT_SECONDS.toString()) + command + args)
                .redirectErrorStream(true)
                .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor(ACTION_TIMEOUT_SECONDS + 10, TimeUnit.SECONDS)) { "a ação do operador não terminou" }
        return process.exitValue() to output.trim()
    }

    /**
     * Decide ([verb] `aprovar` ou `recusar`) o pedido [id] do tipo [kind] (`pix`, `devolucao` ou `terminal`). O
     * pedido só aparece no mock depois que o job do servidor o envia: repete até o teto e falha com a última saída.
     */
    fun decide(
        verb: String,
        kind: String,
        id: String,
    ) {
        var last = ""
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(FINAL_STATE_CEILING_SECONDS)
        while (System.nanoTime() < end) {
            val (code, output) = run(verb, kind, id)
            if (code == 0) {
                println("FakePspAction: ${output.lines().last { it.isNotBlank() }}")
                return
            }
            last = output
            Thread.sleep(RETRY_PAUSE_MILLIS)
        }
        fail("a ação $verb $kind $id não pegou em ${FINAL_STATE_CEILING_SECONDS}s; última saída: $last")
    }

    /** Espera [read] satisfazer [done] até o teto; falha com a última leitura. */
    fun <T> await(
        what: String,
        read: () -> T,
        done: (T) -> Boolean,
    ): T {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(FINAL_STATE_CEILING_SECONDS)
        var last = read()
        while (!done(last)) {
            val expired = System.nanoTime() >= end
            if (expired) fail("$what: sem a situação final em ${FINAL_STATE_CEILING_SECONDS}s; última: $last")
            Thread.sleep(RETRY_PAUSE_MILLIS)
            last = read()
        }
        return last
    }
}
