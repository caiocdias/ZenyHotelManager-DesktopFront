package com.zeny.desktop.seed.load

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.SeedFailure
import com.zeny.desktop.seed.people.AdminSignIn
import com.zeny.desktop.seed.people.shutDown
import com.zeny.desktop.seed.sdk.SdkLoadGateway
import com.zeny.desktop.seed.sdk.SdkSessionFactory
import com.zeny.desktop.seed.sdk.withoutServerDetail
import kotlinx.coroutines.CancellationException

/** A sessão do administrador aberta para a carga: a porta ligada a ela e como encerrá-la. */
class LoadAdmin(
    val gateway: LoadGateway,
    val close: suspend () -> Unit,
)

/** Para onde vão as linhas da carga: o relatório e a falha ao [out], a recusa do arquivo ao [err]. */
class LoadOutput(
    val out: (String) -> Unit,
    val err: (String) -> Unit,
)

/**
 * O programa da carga (fases 2 e 3): abre o administrador, roda o [LoadRunner] e imprime o relatório. Códigos: 0
 * concluído ou conferido (`--check`); 1 arquivo recusado ou falha. A recusa do arquivo vai ao `err`, como a da fase 1;
 * o relatório e a falha, ao `out`. A falha vira uma linha em pt-BR, sem pilha, sem o
 * `detail` do servidor (que pode ecoar o que recebeu) e sem segredo; depois de uma falha no meio, o relatório mostra o
 * que já foi gravado e a re-execução com o mesmo arquivo completa o resto.
 */
object LoadProgram {
    private const val FAILURE = 1
    private const val NEW_PASSWORD_HINT = "ZENY_LOAD_ADMIN_NEW_PASSWORD"
    private const val RERUN = "Rode de novo com o mesmo arquivo para completar."
    private const val CHECKED = "Arquivo de carga válido; as referências conferem com o servidor. Nada foi gravado."

    suspend fun run(
        config: LoadConfig,
        file: LoadFile,
        secrets: LoadSecretsResult.Ok,
        out: (String) -> Unit,
        err: (String) -> Unit,
    ): Int = run(config, file, secrets, ::openSdkAdmin, LoadOutput(out, err))

    private suspend fun openSdkAdmin(config: LoadConfig): LoadAdmin {
        val session =
            AdminSignIn(SdkSessionFactory(config.server))
                .open(config.adminLogin, config.adminPassword, config.adminNewPassword, NEW_PASSWORD_HINT)
        return LoadAdmin(SdkLoadGateway(session.seed)) { session.shutDown() }
    }

    @Suppress("TooGenericExceptionCaught") // última fronteira: nenhum erro, nem Error, chega ao operador como pilha
    internal suspend fun run(
        config: LoadConfig,
        file: LoadFile,
        secrets: LoadSecretsResult.Ok,
        openAdmin: suspend (LoadConfig) -> LoadAdmin,
        output: LoadOutput,
    ): Int {
        val out = output.out
        val report = LoadReport()
        return try {
            val admin = openAdmin(config)
            val outcome =
                try {
                    LoadRunner(admin.gateway, report).run(file, secrets, config.checkOnly)
                } finally {
                    admin.close()
                }
            printed(outcome, output)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SeedFailure) {
            out(e.message.orEmpty())
            FAILURE
        } catch (e: LoadWriteFailure) {
            report.lines().forEach(out)
            out("Falha em ${e.path}: ${printable(e.error)}. $RERUN")
            FAILURE
        } catch (e: ApiError) {
            out("Falha: ${printable(e)}. Nada foi gravado.")
            FAILURE
        } catch (e: Throwable) {
            // sem a mensagem: pode ecoar segredo ou o que o servidor recebeu
            report.lines().forEach(out)
            out("Falha inesperada (${e::class.simpleName}). $RERUN")
            FAILURE
        }
    }

    private fun printed(
        outcome: LoadOutcome,
        output: LoadOutput,
    ): Int =
        when (outcome) {
            is LoadOutcome.Done -> {
                outcome.report.lines().forEach(output.out)
                output.out("Concluído.")
                0
            }

            LoadOutcome.Checked -> {
                output.out(CHECKED)
                0
            }

            is LoadOutcome.Refused -> {
                refusalLines(outcome.errors).forEach(output.err)
                FAILURE
            }
        }

    /** A mensagem do catálogo, sem o `detail` do servidor; o status HTTP acompanha a recusa do servidor. */
    private fun printable(e: ApiError): String {
        val clean = e.withoutServerDetail()
        val text = clean.userMessage.trimEnd('.')
        return if (clean is ApiError.Problem) "$text (HTTP ${clean.status})" else text
    }
}
