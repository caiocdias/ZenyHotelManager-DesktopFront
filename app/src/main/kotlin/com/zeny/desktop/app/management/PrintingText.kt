package com.zeny.desktop.app.management

import com.zeny.desktop.app.account.AccessText
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.types.ExtensibleEnumLabels
import java.time.ZoneId

/**
 * Os textos da seção "Impressão". Valor desconhecido do servidor (tipo da impressora, situação, documento) aparece
 * como "Outro (VALOR)"; nunca o código cru.
 */
object PrintingText {
    const val SECTION = "Impressão"
    const val TAB_AGENTS = "Agentes"
    const val TAB_PRINTERS = "Impressoras"
    const val TAB_JOBS = "Fila"
    const val NEVER_CONNECTED = "Nunca conectado"
    const val EMPTY_AGENTS = "Nenhum agente de impressão cadastrado."
    const val INACTIVE = "Desativado"
    const val ACTIVE = "Ativo"
    const val AGENT_NAME = "Nome do agente"
    const val CREATE_AGENT = "Cadastrar agente"
    const val ROTATE_TOKEN = "Trocar token"
    const val DEACTIVATE = "Desativar"
    const val REFRESH = "Atualizar"
    const val CANCEL = "Cancelar"
    const val NAME_INVALID = "O nome precisa ter de 1 a 100 caracteres, sem caracteres de controle."
    const val CREATE_UNCONFIRMED = "Não foi possível confirmar o cadastro; confira a lista antes de tentar de novo."
    const val AGENT_DEACTIVATED = "Agente desativado."
    const val ROTATE_TITLE = "Trocar o token do agente"
    const val ROTATE_WARNING = "O token atual deixa de valer na hora: o agente para de imprimir até receber o novo."
    const val DEACTIVATE_TITLE = "Desativar o agente"
    const val DEACTIVATE_WARNING = "O agente deixa de receber trabalhos de impressão. Não há como reativá-lo."
    const val TOKEN_TITLE = "Token do agente"
    const val TOKEN_WARNING = "Guarde este token agora: ele não aparece de novo."
    const val COPY = "Copiar"
    const val COPY_WARNING = "Copiar envia o token para a área de transferência, onde outros programas podem lê-lo."
    const val CLOSE = "Fechar"
    const val EMPTY_PRINTERS = "Nenhuma impressora cadastrada."
    const val EMPTY_JOBS = "Nenhum trabalho de impressão na fila."
    const val PRINTER_ACTIVE = "Ativa"
    const val PRINTER_INACTIVE = "Desativada"
    const val UNKNOWN_AGENT = "Agente não identificado"
    const val NEW_PRINTER = "Nova impressora"
    const val EDIT = "Alterar"
    const val SAVE = "Salvar"
    const val PRINTER_NAME = "Nome da impressora"
    const val PRINTER_KIND = "Tipo"
    const val PRINTER_ADDRESS = "Endereço (por exemplo, tcp://10.0.0.5:9100)"
    const val PRINTER_AGENT = "Agente"
    const val ADDRESS_INVALID = "O endereço precisa ter de 1 a 255 caracteres, sem espaços nem caracteres de controle."
    const val AGENTS_UNAVAILABLE = "Não foi possível ler os agentes de impressão; use Atualizar e tente de novo."
    const val UNKNOWN_PRINTER = "Impressora não identificada"
    const val ROTATE_UNCONFIRMED =
        "Não foi possível confirmar a troca; o token antigo pode já ter sido revogado. Troque o token de novo."
    const val AGENT_REQUIRED = "Escolha um agente ativo."
    const val PRINTER_CHANGED = "A impressora mudou; relida."
    const val PRINTER_SAVED = "Impressora salva."
    const val PRINTER_CREATED = "Impressora cadastrada."
    const val PRINTER_DEACTIVATED = "Impressora desativada."
    const val DEACTIVATE_PRINTER_TITLE = "Desativar a impressora"
    const val DEACTIVATE_PRINTER_WARNING = "A impressora deixa de receber documentos. Não há como reativá-la."
    const val ALL_STATUSES = "Todas as situações"
    const val ALL_PRINTERS = "Todas as impressoras"
    const val LOAD_MORE = "Carregar mais"
    const val REMOVED_PRINTER = "Impressora removida"
    const val WAITING_FOR_AGENT = "Aguardando o agente de impressão"
    const val SEND_TO_HOTEL_PRINTER = "Enviar à impressora do hotel"
    const val CHOOSE_PRINTER = "Escolha a impressora"
    const val TRY_AGAIN = "Tentar de novo"
    const val SEND_UNCERTAIN =
        "Não foi possível confirmar o envio; confira na Fila de impressão antes de enviar de novo."
    const val PRINTERS_UNAVAILABLE = "Não foi possível ler as impressoras do hotel."

    private val kinds =
        ExtensibleEnumLabels(mapOf("THERMAL_ESCPOS" to "Térmica (ESC/POS)", "A4_PDF" to "A4 (PDF)"))

    private val statuses =
        ExtensibleEnumLabels(
            mapOf(
                "PENDING" to "Pendente",
                "SENT" to "Enviado ao agente",
                "PRINTED" to "Impresso",
                "FAILED" to "Falhou",
            ),
        )

    private val documents =
        ExtensibleEnumLabels(
            mapOf(
                "frontdesk.registration-card" to "Ficha de registro",
                "reservations.confirmation" to "Confirmação da reserva",
                "billing.statement" to "Extrato da conta",
            ),
        )

    /** O tipo da impressora em pt-BR ("Térmica (ESC/POS)", "A4 (PDF)" ou "Outro (X)"). */
    fun kind(value: String): String = kinds.label(value)

    /** A situação de um trabalho de impressão em pt-BR. */
    fun status(value: String): String = statuses.label(value)

    /** A falha de um trabalho: a mensagem do catálogo do código ou "Falhou (CÓDIGO)". */
    fun failure(code: String): String = ErrorCatalog.message(code) ?: "Falhou ($code)"

    /** O documento de um trabalho de impressão em pt-BR. */
    fun document(value: String): String = documents.label(value)

    /** "dd/MM/aaaa HH:mm" no fuso do hotel, ou "Nunca conectado" sem data. */
    fun lastSeen(
        iso: String?,
        zone: ZoneId?,
    ): String = iso?.let { AccessText.dateTime(it, zone) } ?: NEVER_CONNECTED

    /** O sucesso do envio de um documento: entrou na fila, e sem agente conectado ele espera. */
    fun documentQueued(printerName: String): String =
        "Enviado à fila da impressora $printerName. Sem agente conectado, o trabalho fica pendente."

    fun tokenFor(agentName: String): String = "$TOKEN_TITLE: $agentName"
}
