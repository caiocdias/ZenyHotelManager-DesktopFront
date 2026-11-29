package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ErrorCatalog

private const val SHORT_ID = 8

/** Os textos de pessoa da seção "Governança" da "Gestão". */
object HousekeepingConfigText {
    const val SECTION = "Governança"
    const val TAB_TYPES = "Tipos de limpeza"
    const val TAB_SCHEDULES = "Faxinas programadas"

    const val TYPE_NEW = "Novo tipo de limpeza"
    const val TYPE_READ_ONLY = "Você pode ver os tipos de limpeza, mas não alterá-los."
    const val TYPE_CREATED = "Tipo de limpeza cadastrado."
    const val TYPE_SAVED = "Tipo de limpeza salvo."
    const val TYPE_DEACTIVATED = "Tipo de limpeza desativado."
    const val TYPE_REACTIVATED = "Tipo de limpeza reativado."

    const val CODE_FIELD = "Código (até 20: letras, números, _ e -)"
    const val CODE_INVALID = "Use até 20 caracteres: letras, números, _ e -."
    const val KEY = "Tipo de sistema (não muda)"
    const val PRIORITY = "Prioridade padrão (1 a 5, a 5 é a mais alta)"
    const val PRIORITY_INVALID = "A prioridade é um número inteiro de 1 a 5."
    const val REQUIRES_INSPECTION = "Exige inspeção da governanta"
    const val LINEN = "Trocar o enxoval a cada quantas noites (1 a 60; vazio: só a pedido)"
    const val LINEN_INVALID = "A troca de enxoval é um número inteiro de 1 a 60, ou fica vazia."

    const val TEMPLATE = "Modelo de checklist"
    const val TEMPLATE_NONE = "Sem modelo"
    const val TEMPLATE_UNLISTED = "Modelo vinculado (fora da lista)"
    const val TEMPLATE_NO_READ =
        "Sem permissão para ver os modelos de checklist: o vínculo atual fica como está e não pode ser trocado."
    const val TEMPLATES_UNAVAILABLE =
        "Não foi possível ler os modelos de checklist: o vínculo atual fica como está. Recarregue a aba."
    const val TEMPLATE_NO_OPTIONS = "Nenhum modelo de governança publicado."

    const val CREDITS = "Créditos por tipo de UH (1 a 100)"
    const val CREDIT_ADD = "Adicionar crédito"
    const val CREDIT_REMOVE = "Remover"
    const val CREDIT_ROOM_TYPE = "Tipo de UH"
    const val CREDIT_VALUE = "Créditos"
    const val CREDIT_INVALID = "Os créditos são um número inteiro de 1 a 100."
    const val CREDIT_ROOM_TYPE_REQUIRED = "Escolha o tipo de UH de cada crédito."
    const val CREDIT_ROOM_TYPE_REPEATED = "Cada tipo de UH só pode aparecer uma vez nos créditos."
    const val CREDITS_TOO_MANY = "Os créditos vão até 200 linhas."
    const val CREDITS_NO_READ =
        "Sem permissão para ver os tipos de UH: os créditos lidos ficam como estão e não dá para trocar o tipo de UH."
    const val CREDITS_UNAVAILABLE =
        "Não foi possível ler os tipos de UH: os créditos lidos ficam como estão. Recarregue a aba para tentar de novo."
    const val CLEANING_TYPES_UNAVAILABLE =
        "Não foi possível ler os tipos de limpeza: não dá para escolher o tipo. Recarregue a aba para tentar de novo."
    const val CREDITS_KEPT = "Os créditos de tipos de UH inativos ficam como estão."

    const val INSPECTION_SHORT = "exige inspeção"
    const val PRIORITY_SHORT = "prioridade"
    const val CREDITS_SHORT = "créditos"
    const val MISSING_CREDITS = "Sem crédito para"

    const val SCHEDULE_NEW = "Programar faxina"
    const val SCHEDULE_READ_ONLY = "Você pode ver as faxinas programadas, mas não alterá-las."
    const val SCHEDULE_CREATED = "Faxina programada."
    const val SCHEDULE_SAVED = "Faxina salva."
    const val SCHEDULE_DEACTIVATED = "Faxina desativada."
    const val SCHEDULE_REACTIVATED = "Faxina reativada."

    const val LOCATION = "Local"
    const val LOCATION_ROOMS = "UHs"
    const val LOCATION_AREAS = "Áreas comuns"
    const val LOCATION_REQUIRED = "Escolha a UH ou a área comum da faxina, só uma."
    const val LOCATIONS_NO_READ =
        "Sem permissão para ver as UHs e as áreas: não dá para listar os locais, e o local aparece só pelo código."
    const val LOCATION_FIXED = "O local não muda; para trocar, desative esta faxina e programe outra."
    const val CLEANING_TYPE = "Tipo de limpeza"
    const val CLEANING_TYPE_REQUIRED = "Escolha o tipo de limpeza."
    const val FREQUENCY = "Repetir a cada quantos dias (1 a 365)"
    const val FREQUENCY_INVALID = "A frequência é um número inteiro de 1 a 365 dias."
    const val LAST_DONE = "Última faxina (dd/mm/aaaa; vazio: nunca foi feita)"
    const val LAST_DONE_FIXED = "Última faxina (não muda)"
    const val LAST_DONE_NEVER = "nunca feita"
    const val NEXT_DUE = "próxima"
    const val LAST_DONE_SHORT = "última"
    const val EVERY = "a cada"
    const val DAYS = "dias"
    const val ROOM_PREFIX = "UH"
    const val AREA_PREFIX = "Área"

    private val CLEANING_KEYS =
        mapOf(
            "CHECKOUT" to "Saída",
            "STAYOVER" to "Hóspede na casa",
            "TOUCH_UP" to "Retoque",
            "DEEP_CLEAN" to "Limpeza profunda",
            "PRE_ARRIVAL" to "Pré-chegada",
            "TURNDOWN" to "Abertura de cama",
        )

    /** As recusas do servidor nas duas abas da seção, que o catálogo de erros já traz em pt-BR. */
    private val REFUSALS =
        setOf(
            "CLEANING_TYPE_CODE_ALREADY_IN_USE",
            "CLEANING_TYPE_CREDIT_DUPLICATED",
            "CLEANING_TYPE_HAS_ACTIVE_SCHEDULES",
            "CLEANING_TYPE_INACTIVE",
            "CLEANING_TYPE_NOT_FOUND",
            "CLEANING_TYPE_UNKNOWN_ROOM_TYPE",
            "SCHEDULED_CLEANING_ALREADY_EXISTS",
            "SCHEDULED_CLEANING_LAST_DONE_IN_FUTURE",
            "SCHEDULED_CLEANING_LOCATION_INACTIVE",
            "SCHEDULED_CLEANING_LOCATION_INVALID",
            "SCHEDULED_CLEANING_NOT_FOUND",
            "SCHEDULED_CLEANING_UNKNOWN_CLEANING_TYPE",
            "SCHEDULED_CLEANING_UNKNOWN_LOCATION",
        )

    /** A chave de sistema do tipo em pt-BR; chave desconhecida aparece como "Outro (<valor>)"; sem chave, vazio. */
    fun cleaningKey(key: String?): String =
        when {
            key.isNullOrBlank() -> ""
            else -> CLEANING_KEYS[key] ?: "Outro ($key)"
        }

    /** O nome do local sem a leitura das UHs e das áreas: o prefixo e o começo do identificador. */
    fun shortId(id: String): String = id.take(SHORT_ID)

    /** A recusa [code] em pt-BR, ou `null` quando não é uma recusa destas abas. */
    fun refusal(code: String): String? = code.takeIf { it in REFUSALS }?.let(ErrorCatalog::message)
}
