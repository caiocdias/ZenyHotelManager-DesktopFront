package com.zeny.desktop.app.management

import com.zeny.desktop.app.account.AccessText
import com.zeny.desktop.core.types.ExtensibleEnumLabels
import java.time.ZoneId

/**
 * Os textos da seção "FNRH" e dos envios à FNRH que o fechamento do dia também mostra. Valor desconhecido do servidor
 * aparece como "Outro (VALOR)"; nunca o código cru.
 */
@Suppress("TooManyFunctions") // um texto por linha que a seção mostra
object FnrhText {
    const val SECTION_FNRH = "FNRH"
    const val UNAVAILABLE = "FNRH indisponível nesta conexão."
    const val TAB_QUEUE = "Fila de envio"
    const val ALL_STATUSES = "Todas"
    const val EMPTY = "Nenhum envio à FNRH nesta situação."
    const val LOAD_MORE = "Carregar mais"
    const val RETRY = "Reenviar"
    const val DISMISS = "Descartar"
    const val REFRESH = "Atualizar"
    const val REMOVED_RESERVATION = "Reserva removida"
    const val SENSITIVE_DATA =
        "Dados sensíveis do hóspede incompletos ou inválidos: abra o perfil do hóspede pela reserva"
    const val NOT_CONFIGURED = "Não configurada"
    const val CONFIGURED_OFF = "Configurada, desligada"
    const val ON = "Ligada"
    const val NONE = "nenhum"
    const val TAB_SETTINGS = "Configuração"
    const val TAB_REQUESTERS = "Solicitantes"
    const val TAB_DOMAINS = "Domínios"
    const val PASSWORD_SET = "Senha configurada"
    const val PASSWORD_UNSET = "Senha não configurada"
    const val ENABLE_WARNING = "Ao ligar, todos os envios acumulados na fila serão enviados à FNRH"
    const val CLEAR_WARNING =
        "Limpar a credencial apaga o usuário, a senha do Serpro e o CPF solicitante padrão e desliga a integração. " +
            "O ambiente e os CPFs por usuário ficam, e os envios ficam na fila."
    const val SETTINGS_CHANGED = "A configuração mudou; relida."
    const val SETTINGS_SAVED = "Configuração gravada."
    const val CREDENTIAL_CLEARED = "Credencial e CPF padrão removidos; a integração está desligada."
    const val RETYPE_OR_REMOVE_CPF =
        "O CPF padrão gravado não pode ser reenviado: digite-o de novo ou marque “Remover o CPF padrão”."
    const val INVALID_CPF = "Informe um CPF válido (11 dígitos, com ou sem pontuação)."
    const val USERNAME_COLON = "O usuário do Serpro não pode ter dois-pontos (:)."
    const val ENVIRONMENT_REQUIRED = "Escolha o ambiente."
    const val USER_REQUIRED = "Escolha o usuário."
    const val REQUESTER_SAVED = "CPF do solicitante gravado."
    const val REQUESTER_DEACTIVATED = "CPF do solicitante desativado."
    const val DISMISS_WARNING =
        "O envio não será mais tentado e deixa de segurar os envios seguintes da reserva. Descartar não pode ser desfeito."
    const val DEACTIVATE_WARNING = "Desativar apaga o CPF deste usuário. Confirmar?"
    const val CLEAR = "Limpar credencial"
    const val SAVE = "Gravar"
    const val CANCEL = "Cancelar"
    const val CONFIRM = "Confirmar"
    const val DEACTIVATE = "Desativar"
    const val REFRESH_DOMAINS = "Atualizar do Serpro"
    const val USERNAME = "Usuário do Serpro"
    const val PASSWORD = "Senha do Serpro"
    const val DEFAULT_CPF = "CPF solicitante padrão"
    const val CPF = "CPF"
    const val REMOVE_DEFAULT_CPF = "Remover o CPF padrão"
    const val CURRENT_PREFIX = "Atual: "
    const val ENABLED = "Integração ligada"
    const val NO_REQUESTERS = "Nenhum CPF de solicitante cadastrado."
    const val DEFINE_REQUESTER = "Definir ou trocar o CPF de um usuário"
    const val DOMAINS_NO_READ = "Seu perfil não pode ver os valores dos domínios."
    private const val SENSITIVE_FIELD = "person.sensitiveData"
    private const val SEPARATOR = " · "

    private val operations =
        ExtensibleEnumLabels(
            mapOf(
                "REGISTER_RESERVATION" to "Registro da reserva",
                "UPDATE_RESERVATION" to "Alteração da reserva",
                "CANCEL_RESERVATION" to "Cancelamento da reserva",
                "CHECK_IN" to "Check-in",
                "UNDO_CHECK_IN" to "Check-in desfeito",
                "CHECK_OUT" to "Check-out",
                "NO_SHOW" to "Não comparecimento",
            ),
        )

    private val statuses =
        ExtensibleEnumLabels(
            mapOf(
                "PENDING" to "Não enviada",
                "SENT" to "Enviada",
                "FAILED" to "Com falha",
                "INVALID" to "Inválida",
                "CANCELLED" to "Cancelada",
                "DISMISSED" to "Descartada",
            ),
        )

    private val failures =
        ExtensibleEnumLabels(
            mapOf(
                "NOT_CONFIGURED" to "Integração não configurada",
                "VALIDATION" to "Dados recusados",
                "UNAUTHORIZED" to "Credencial recusada",
                "FORBIDDEN" to "Acesso negado",
                "NOT_FOUND" to "Não encontrada no serviço",
                "SERVER_ERROR" to "Erro no serviço",
                "UNAVAILABLE" to "Serviço indisponível",
                "UNKNOWN_OUTCOME" to "Resultado desconhecido",
                "INTERNAL_ERROR" to "Erro interno",
                "REMOTE_CANCELLED" to "Cancelada no serviço",
                "NO_REMOTE_OPERATION" to "Sem operação no serviço",
                "REMOTE_NO_SHOW" to "Não comparecimento no serviço",
            ),
        )

    private val domainNames =
        ExtensibleEnumLabels(
            mapOf(
                "transport-modes" to "Meios de transporte",
                "travel-reasons" to "Motivos da viagem",
                "guest-statuses" to "Situações do hóspede",
                "genders" to "Gêneros",
                "disability-options" to "Opções de deficiência",
                "races" to "Raças ou cores",
                "disability-types" to "Tipos de deficiência",
                "document-types" to "Tipos de documento",
                "booking-statuses" to "Situações da reserva",
                "record-statuses" to "Situações da ficha",
            ),
        )

    /** Os dez domínios oficiais, pelo nome da API, na ordem da tela. */
    val domainApiNames =
        listOf(
            "transport-modes",
            "travel-reasons",
            "guest-statuses",
            "genders",
            "disability-options",
            "races",
            "disability-types",
            "document-types",
            "booking-statuses",
            "record-statuses",
        )

    private val environments =
        ExtensibleEnumLabels(mapOf("HOMOLOGATION" to "Homologação", "PRODUCTION" to "Produção"))

    private val errorFields =
        ExtensibleEnumLabels(
            mapOf(
                "person.name" to "Nome",
                "person.document" to "Documento",
                "person.nationality" to "Nacionalidade",
                "person.birthDate" to "Data de nascimento",
                "person.gender" to "Gênero",
                "person.genderDescription" to "Descrição do gênero",
                "person.race" to "Raça ou cor",
                "person.disabilityOption" to "Pessoa com deficiência",
                "person.disabilityType" to "Tipo de deficiência",
                "person.residenceCountry" to "País de residência",
                "person.cityIbge" to "Município de residência",
                "person.state" to "UF de residência",
                "person.postalCode" to "CEP",
                "person.street" to "Logradouro",
                "person.number" to "Número do endereço",
                "person.neighborhood" to "Bairro",
                "guest.travelReason" to "Motivo da viagem",
                "guest.transportMode" to "Meio de transporte",
                "guest.responsibleGuestId" to "Responsável pelo menor",
            ),
        )

    private val errorCodes =
        ExtensibleEnumLabels(
            mapOf(
                "REQUIRED" to "obrigatório",
                "INVALID_VALUE" to "valor inválido",
                "INVALID_FORMAT" to "formato inválido",
                "NOT_IN_DOMAIN" to "valor fora da lista oficial",
                "INCONSISTENT" to "incoerente com outro campo",
            ),
        )

    fun operation(value: String): String = operations.label(value)

    /** O nome pt-BR do domínio ("Meios de transporte" ou "Outro (X)"). */
    fun domain(apiName: String): String = domainNames.label(apiName)

    /** "configurado (final NN)" com os 2 últimos caracteres do CPF mascarado que o servidor manda. */
    fun cpfSummary(masked: String): String = "configurado (final ${masked.takeLast(2)})"

    fun status(value: String): String = statuses.label(value)

    fun failure(value: String): String = failures.label(value)

    /** O ambiente em pt-BR ("Homologação", "Produção" ou "Outro (X)"). */
    fun environment(value: String): String = environments.label(value)

    /** O resultado da última falha da integração. */
    fun outcome(value: String): String = failures.label(value)

    fun errorField(value: String): String = errorFields.label(value)

    fun errorCode(value: String): String = errorCodes.label(value)

    /** "<campo>: <motivo>"; o erro neutro dos dados sensíveis não adivinha o campo. */
    fun error(
        field: String,
        code: String,
    ): String = if (field == SENSITIVE_FIELD) SENSITIVE_DATA else "${errorField(field)}: ${errorCode(code)}"

    /** "Não configurada", "Configurada, desligada" ou "Ligada". */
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
                    listOfNotNull(
                        AccessText.dateTime(it, zone),
                        outcome?.let(::outcome),
                    ).joinToString(SEPARATOR)
                }
                    ?: "nenhuma"
            )

    /** A operação, a situação, as tentativas e, se houver, a última falha. */
    fun submission(
        operation: String,
        status: String,
        attempts: Int,
        lastFailure: String?,
    ): String =
        listOfNotNull(
            "Operação: ${operation(operation)}",
            "Situação: ${status(status)}",
            "Tentativas: $attempts",
            lastFailure?.let { "Última falha: ${failure(it)}" },
        ).joinToString(SEPARATOR)
}
