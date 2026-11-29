package com.zeny.desktop.design.export

import com.zeny.desktop.design.pdf.SaveLocationChooser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.file.Files

/** O resultado de [FileExport.save]; [Saved] traz a pasta escolhida, [Failed] uma mensagem em pt-BR sem detalhes. */
sealed interface ExportSaveResult {
    data class Saved(
        val folder: String,
    ) : ExportSaveResult {
        /** O aviso para a tela: o arquivo sai do controle do app. */
        val message: String
            get() = "Arquivo salvo em $folder. Ele fica fora do controle do app: guarde-o em local seguro."
    }

    data object Cancelled : ExportSaveResult

    data class Failed(
        val message: String,
    ) : ExportSaveResult
}

/**
 * "Salvar como…" de uma exportação (ADR 0009): o disco só recebe os bytes, exatamente como vieram, no destino que o
 * usuário escolheu, sem arquivo temporário. O diálogo roda no [uiDispatcher] e a escrita no [ioDispatcher]. Os bytes
 * e o nome nunca saem daqui em log, mensagem ou `toString`.
 */
class FileExport(
    private val chooser: SaveLocationChooser,
    private val uiDispatcher: CoroutineDispatcher,
    private val ioDispatcher: CoroutineDispatcher,
) {
    /**
     * Grava [bytes] no destino que o usuário escolher, sugerindo [suggestedName]. O nome não é saneado aqui: quem
     * chama compõe um nome seguro (prefixo fixo e datas ISO), nunca um texto vindo do servidor ou do usuário.
     * Dois "Salvar como…" não se misturam: o segundo espera o primeiro.
     */
    suspend fun save(
        bytes: ByteArray,
        suggestedName: String,
    ): ExportSaveResult = saveLock.withLock { saveLocked(bytes, suggestedName) }

    private suspend fun saveLocked(
        bytes: ByteArray,
        suggestedName: String,
    ): ExportSaveResult =
        try {
            val target = withContext(uiDispatcher) { chooser.choose(suggestedName) }
            if (target == null) {
                ExportSaveResult.Cancelled
            } else {
                withContext(ioDispatcher) { Files.write(target, bytes) }
                ExportSaveResult.Saved(
                    target
                        .toAbsolutePath()
                        .parent
                        ?.toString()
                        .orEmpty(),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ExportSaveResult.Failed(SAVE_ERROR)
        }

    override fun toString() = "FileExport"

    private companion object {
        val saveLock = Mutex()
        const val SAVE_ERROR = "Não foi possível salvar o arquivo."
    }
}
