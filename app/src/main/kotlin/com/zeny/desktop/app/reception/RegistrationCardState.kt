package com.zeny.desktop.app.reception

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.design.feedback.errorMessage
import com.zeny.desktop.design.pdf.PdfActions
import com.zeny.desktop.design.pdf.PdfDocumentState
import com.zeny.desktop.design.pdf.suggestedPdfName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val CARD_UNAVAILABLE = "REGISTRATION_CARD_UNAVAILABLE"
private const val RESERVATION_NOT_FOUND = "RESERVATION_NOT_FOUND"
private const val UNAVAILABLE_TEXT = "A ficha só existe para reservas confirmadas, hospedadas ou encerradas."

/** O que muda por documento: prefixo do título (com o travessão), prefixo do nome de arquivo e textos de erro. */
enum class PdfKind(
    val titlePrefix: String,
    val filePrefix: String,
    val openError: String,
    val notFound: String,
) {
    REGISTRATION_CARD(
        "Ficha de registro — ",
        "ficha",
        "Não foi possível abrir a ficha.",
        "A reserva não foi encontrada. Atualize o painel.",
    ),
    CONFIRMATION(
        "Confirmação da reserva — ",
        "confirmacao",
        "Não foi possível abrir a confirmação.",
        "A reserva não foi encontrada. Refaça a busca.",
    ),
    FOLIO_STATEMENT_GUEST(
        "Extrato — ",
        "extrato",
        "Não foi possível abrir o extrato.",
        "A conta não foi encontrada. Atualize a conta.",
    ),
    FOLIO_STATEMENT_INTERNAL(
        "Extrato interno — ",
        "extrato-interno",
        "Não foi possível abrir o extrato interno.",
        "A conta não foi encontrada. Atualize a conta.",
    ),
    DAY_REPORT(
        "Relatório do dia — ",
        "relatorio-do-dia",
        "Não foi possível abrir o relatório do dia.",
        "O documento não foi encontrado. Atualize a lista.",
    ),
}

/** O que o visualizador mostra: um documento já aberto (nunca vazio) e as ações de salvar e imprimir. */
data class CardViewer(
    val document: PdfDocumentState,
    val actions: PdfActions,
)

/**
 * Estado da ficha de registro de uma reserva (ou, com [PdfKind.CONFIRMATION], da confirmação). Cada download cria um
 * [PdfDocumentState] novo (ele é de uso único), aberto aqui antes de expor o [viewer]; PDF que não abre vira [error].
 * O [close] fecha o documento, descarta um resultado tardio e fecha o documento tardio. Os bytes nunca saem daqui em [toString].
 */
@Suppress("LongParameterList") // assinatura fixada pelo plano (o `kind` entra por último, com padrão)
class RegistrationCardState(
    private val source: RegistrationCards,
    scope: CoroutineScope,
    private val reservationId: String,
    private val reservationCode: String,
    private val newDocument: (ByteArray, CoroutineScope) -> PdfDocumentState,
    private val newActions: (bytes: ByteArray, suggestedName: String) -> PdfActions,
    private val kind: PdfKind = PdfKind.REGISTRATION_CARD,
    /** "Enviar à impressora do hotel" deste documento; nulo sem a porta nesta conexão. */
    val hotelPrint: DocumentPrintState? = null,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    val title: String = "${kind.titlePrefix}$reservationCode"

    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var viewer by mutableStateOf<CardViewer?>(null)
        private set

    private var closed = false
    private var printStarted = false

    fun start() {
        if (closed || loading || viewer != null) return
        if (!printStarted) {
            printStarted = true
            hotelPrint?.start()
        }
        loading = true
        error = null
        ownScope.launch {
            try {
                val card = source.registrationCard(reservationId)
                currentCoroutineContext().ensureActive()
                show(card.bytes, card.fileName)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                error = failureText(e as? ApiError ?: ApiError.Network(e))
            } finally {
                loading = false
            }
        }
    }

    /** Baixa de novo, com um documento novo; o anterior (se houve) é fechado. */
    fun retry() {
        if (closed || loading) return
        viewer?.document?.close()
        viewer = null
        start()
    }

    fun close() {
        closed = true
        hotelPrint?.close()
        jobs.cancel()
        viewer?.document?.close()
        viewer = null
    }

    private suspend fun show(
        bytes: ByteArray,
        fileName: String?,
    ) {
        val document = newDocument(bytes, ownScope)
        var shown = false
        try {
            val opened = document.open()
            currentCoroutineContext().ensureActive()
            if (opened) {
                val name = suggestedPdfName(fileName, "${kind.filePrefix}-$reservationCode.pdf")
                viewer = CardViewer(document, newActions(bytes, name))
                shown = true
            } else {
                error = kind.openError
            }
        } finally {
            if (!shown) document.close()
        }
    }

    private fun failureText(failure: ApiError): String =
        when {
            failure is ApiError.Problem && failure.code == CARD_UNAVAILABLE -> UNAVAILABLE_TEXT
            failure is ApiError.Problem && failure.code == RESERVATION_NOT_FOUND -> kind.notFound
            else -> errorMessage(failure)
        }

    override fun toString() = "RegistrationCardState(loading=$loading, viewer=${viewer != null})"
}
