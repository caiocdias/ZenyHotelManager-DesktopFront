package com.zeny.desktop.app.management

import com.zeny.desktop.app.account.AccessText
import com.zeny.desktop.core.types.ExtensibleEnumLabels
import java.time.ZoneId

/** Os provedores que o front conhece; o contrato não os lista. No pin, só o `FAKE_PSP` tem adaptador no servidor. */
internal val KNOWN_PAYMENT_PROVIDER_CODES: List<String> = listOf("FAKE_PSP")

/** O padrão do código de um provedor no contrato. */
internal val PAYMENT_PROVIDER_CODE = Regex("^[A-Z][A-Z0-9_]{0,29}$")

/**
 * Os textos da seção "Pagamentos". Valor desconhecido do servidor aparece como "Outro (VALOR)"; nunca o código cru.
 */
@Suppress("TooManyFunctions") // um texto por linha que a seção mostra
object PaymentProvidersText {
    const val SECTION = "Pagamentos"
    const val UNAVAILABLE = "Pagamentos indisponíveis nesta conexão."
    const val TAB_SETTINGS = "Configuração"
    const val PROVIDER = "Provedor"
    const val OTHER_CODE = "Outro código"
    const val OPEN_OTHER = "Abrir"
    const val INVALID_CODE = "Informe um código com letras maiúsculas, números e _ (até 30), começando por letra."
    const val NOT_FOUND_TITLE = "O provedor de pagamento não foi encontrado."
    const val REFRESH = "Atualizar"
    const val ENABLED = "Ligado"
    const val ENVIRONMENT = "Ambiente"
    const val CLIENT_ID = "Identificador do cliente"
    const val CLIENT_SECRET = "Segredo do cliente"
    const val SECRET_SET = "Segredo: configurado"
    const val SECRET_UNSET = "Segredo: não configurado"
    const val CURRENT_PREFIX = "Atual: "
    const val ENVIRONMENT_REQUIRED = "Escolha o ambiente."
    const val SECRET_BLANK = "Informe o segredo ou deixe o campo vazio para manter o atual."
    const val SECRET_TOO_LONG = "O segredo pode ter até 500 caracteres."
    const val SAVE = "Gravar"
    const val CLEAR = "Limpar credencial"
    const val CANCEL = "Cancelar"
    const val CLEAR_WARNING =
        "Apaga o identificador e o segredo do cliente e o segredo do webhook, e desliga o provedor. " +
            "O ambiente é mantido."
    const val WEBHOOK_GENERATE = "Gerar segredo do webhook"
    const val WEBHOOK_REPLACE_WARNING = "O segredo atual deixa de valer na hora, e o provedor precisa receber o novo."
    const val WEBHOOK_SECRET_TITLE = "Segredo do webhook"
    const val WEBHOOK_PENDING_EDITS = "Grave ou descarte as alterações antes de gerar o segredo do webhook."
    const val WEBHOOK_SECRET_WARNING = "Guarde este segredo agora: ele não aparece de novo."
    const val WEBHOOK_UNCONFIRMED =
        "Não foi possível confirmar a geração do segredo. Se o provedor já usava um segredo, ele pode ter deixado " +
            "de valer: gere um novo."
    const val WEBHOOK_NOT_GENERATED = "Nenhum segredo novo foi gerado; tente de novo."
    const val COPY = "Copiar"
    const val COPY_WARNING =
        "Copiar envia o segredo para a área de transferência, onde outros programas podem lê-lo."
    const val CLOSE = "Fechar"
    const val SETTINGS_CHANGED = "A configuração do provedor mudou; relida."
    const val SETTINGS_SAVED = "Configuração gravada."
    const val CREDENTIAL_CLEARED = "Credencial removida; o provedor está desligado."
    const val NOT_CONFIGURED = "Não configurado"
    const val CONFIGURED_OFF = "Configurado, desligado"
    const val ON = "Ligado"
    const val NONE = "nenhum"
    const val TAB_STATUS = "Status"
    const val NO_CALLS = "Nenhuma chamada registrada"
    const val IN_FLIGHT = "Em envio"
    const val TAB_REQUESTS = "Pedidos ao provedor"
    const val TAB_AUTHORIZATION_REQUESTS = "Pré-autorizações"
    const val ALL_STATUSES = "Todos"
    const val LOAD_MORE = "Carregar mais"
    const val RETRY = "Reenviar"
    const val DISMISS = "Encerrar"
    const val DISMISS_WARNING = "O pedido não será mais enviado ao provedor."
    const val NO_REQUESTS = "Nenhum pedido ao provedor."
    const val IN_FLIGHT_NOTE = "Escrita em curso: o próximo envio consulta o provedor antes de repetir."
    const val REQUEST_INVALID_TRANSITION = "Só um pedido que falhou pode ser reenviado ou encerrado."
    const val REQUEST_NOT_FOUND = "O pedido ao provedor não foi encontrado."
    const val REQUEST_UNCONFIRMED =
        "Não foi possível confirmar o resultado. A lista foi relida; confira a situação do pedido antes de agir."
    const val NOT_SENT = "ainda não enviado"
    private const val SEPARATOR = " · "

    private val environments =
        ExtensibleEnumLabels(mapOf("HOMOLOGATION" to "Homologação", "PRODUCTION" to "Produção"))

    private val statuses =
        ExtensibleEnumLabels(
            mapOf(
                "PENDING" to "Pendente",
                "SENT" to "Enviado",
                "FAILED" to "Falhou",
                "DISMISSED" to "Encerrado",
            ),
        )

    private val operations =
        ExtensibleEnumLabels(
            mapOf(
                "CREATE_PIX_CHARGE" to "Cobrança Pix",
                "REFUND" to "Devolução",
                "START_TERMINAL_OPERATION" to "Operação no terminal",
                "CANCEL_TERMINAL_OPERATION" to "Cancelamento no terminal",
                "CAPTURE_TERMINAL_AUTHORIZATION" to "Captura da pré-autorização",
                "START_TERMINAL_AUTHORIZATION" to "Pré-autorização no terminal",
                "CANCEL_TERMINAL_AUTHORIZATION" to "Cancelamento da pré-autorização",
            ),
        )

    private val failures =
        ExtensibleEnumLabels(
            mapOf(
                "NOT_CONFIGURED" to "Não configurado",
                "VALIDATION" to "Recusado pelo provedor (dados inválidos)",
                "UNAUTHORIZED" to "Credencial recusada",
                "FORBIDDEN" to "Acesso negado pelo provedor",
                "NOT_FOUND" to "Não encontrado no provedor",
                "SERVER_ERROR" to "Erro no provedor",
                "UNAVAILABLE" to "Provedor fora do ar",
                "UNKNOWN_OUTCOME" to "Resultado incerto",
                "INTERNAL_ERROR" to "Erro interno",
            ),
        )

    /** O título do diálogo do segredo do webhook, com o provedor de que ele é. */
    fun webhookTitle(provider: String): String = "$WEBHOOK_SECRET_TITLE — $provider"

    /** O ambiente em pt-BR ("Homologação", "Produção" ou "Outro (X)"). */
    fun environment(value: String): String = environments.label(value)

    /** A situação do pedido ao provedor. */
    fun status(value: String): String = statuses.label(value)

    /** A operação do pedido ao provedor. */
    fun operation(value: String): String = operations.label(value)

    /** O resultado da falha (da última do provedor ou a do pedido). */
    fun failure(value: String): String = failures.label(value)

    /** "Tentativas: N". */
    fun attempts(count: Int): String = "Tentativas: $count"

    /** "Próxima tentativa: dd/MM/aaaa HH:mm". */
    fun nextAttempt(
        at: String,
        zone: ZoneId?,
    ): String = "Próxima tentativa: ${AccessText.dateTime(at, zone)}"

    /** "Enviado em: dd/MM/aaaa HH:mm" ou "…: ainda não enviado". */
    fun sentAt(
        at: String?,
        zone: ZoneId?,
    ): String = "Enviado em: ${at?.let { AccessText.dateTime(it, zone) } ?: NOT_SENT}"

    /** "Última falha: <resultado>"; um texto que não é resultado conhecido vira "Outro (VALOR)". */
    fun requestFailure(value: String): String = "Última falha: ${failure(value)}"

    /** "Este servidor não tem integração com o provedor CÓDIGO." */
    fun notFoundDetail(code: String): String = "Este servidor não tem integração com o provedor $code."

    /** "Não configurado", "Configurado, desligado" ou "Ligado". */
    fun integration(
        configured: Boolean,
        enabled: Boolean,
    ): String =
        when {
            !configured -> NOT_CONFIGURED
            enabled -> ON
            else -> CONFIGURED_OFF
        }

    /** "Último sucesso: dd/MM/aaaa HH:mm" ou "…: nenhum". */
    fun lastSuccess(
        at: String?,
        zone: ZoneId?,
    ): String = "Último sucesso: ${at?.let { AccessText.dateTime(it, zone) } ?: NONE}"

    /** "Última falha: dd/MM/aaaa HH:mm · <resultado>" ou "…: nenhuma". */
    fun lastFailure(
        at: String?,
        outcome: String?,
        zone: ZoneId?,
    ): String =
        "Última falha: " +
            (
                at?.let {
                    listOfNotNull(AccessText.dateTime(it, zone), outcome?.let(::failure)).joinToString(SEPARATOR)
                } ?: "nenhuma"
            )

    /** As últimas chamadas ao provedor, ou "Nenhuma chamada registrada" quando não há sucesso nem falha. */
    fun calls(
        lastSuccessAt: String?,
        lastFailureAt: String?,
        lastFailureOutcome: String?,
        zone: ZoneId?,
    ): List<String> =
        if (lastSuccessAt == null && lastFailureAt == null) {
            listOf(NO_CALLS)
        } else {
            listOf(lastSuccess(lastSuccessAt, zone), lastFailure(lastFailureAt, lastFailureOutcome, zone))
        }

    /** A contagem dos pedidos ao provedor por situação ("Pendente: 1", ...). */
    fun counts(
        pending: Long,
        sent: Long,
        failed: Long,
        dismissed: Long,
        inFlight: Long,
    ): List<String> =
        listOf(
            "${status("PENDING")}: $pending",
            "${status("SENT")}: $sent",
            "${status("FAILED")}: $failed",
            "${status("DISMISSED")}: $dismissed",
            "$IN_FLIGHT: $inFlight",
        )
}
