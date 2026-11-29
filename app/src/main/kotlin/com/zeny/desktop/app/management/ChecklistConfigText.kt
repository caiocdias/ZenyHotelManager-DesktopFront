package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ErrorCatalog
import java.time.DayOfWeek

private const val SHORT_ID = 8

/** Os textos de pessoa da seção "Checklists" da "Gestão". */
@Suppress("TooManyFunctions") // um rótulo ou uma recusa por função
object ChecklistConfigText {
    const val SECTION = "Checklists"
    const val TAB_TEMPLATES = "Modelos"
    const val TAB_ROUTINES = "Rotinas"
    const val NO_TAB = "Sem permissão para ver os modelos e as rotinas de checklist."

    const val TEMPLATE_NEW = "Novo modelo"
    const val TEMPLATE_READ_ONLY = "Você pode ver os modelos de checklist, mas não alterá-los."
    const val TEMPLATE_CREATED = "Modelo cadastrado como rascunho."
    const val TEMPLATE_SAVED = "Rascunho salvo."
    const val TEMPLATE_DEACTIVATED = "Modelo desativado."
    const val TEMPLATE_REACTIVATED = "Modelo reativado."
    const val TEMPLATE_INACTIVE_READ_ONLY = "Este modelo está desativado: reative-o para alterar o rascunho."

    const val NAME = "Nome do modelo (até 120)"
    const val CONTEXT = "Contexto"
    const val CONTEXT_FIXED = "O contexto não muda depois de criado."
    const val NOT_PUBLISHED = "sem versão publicada"
    const val PUBLISHED = "versão publicada"
    const val UNPUBLISHED_CHANGES = "alterações não publicadas"

    const val SECTION_ADD = "Adicionar seção"
    const val SECTION_REMOVE = "Remover seção"
    const val SECTION_TITLE = "Título da seção (até 120)"
    const val ITEM_ADD = "Adicionar item"
    const val ITEM_REMOVE = "Remover item"
    const val ITEM_LABEL = "Pergunta do item (até 200)"
    const val ITEM_TYPE = "Tipo de resposta"
    const val ITEM_REQUIRED = "Resposta obrigatória"
    const val ITEM_UNIT = "Unidade (até 20)"
    const val OPTION_ADD = "Adicionar opção"
    const val OPTION_REMOVE = "Remover opção"
    const val OPTION_LABEL = "Opção (até 120)"
    const val MOVE_UP = "Subir"
    const val MOVE_DOWN = "Descer"

    const val READ_ONLY_TITLE = "Só para leitura neste momento"
    const val APPLICABILITY = "Aplica-se a"
    const val APPLICABILITY_GENERAL = "Modelo geral do contexto (sem regra de aplicabilidade)."
    const val ACTIONS = "Ações ao concluir"
    const val CONDITION = "Aparece se"
    const val EMPTY_SECTIONS = "Nenhuma seção ainda."
    const val EMPTY_ITEMS = "Nenhum item ainda."

    const val NAME_REQUIRED = "Dê um nome ao modelo."
    const val NAME_TOO_LONG = "O nome vai até 120 caracteres."
    const val SECTION_TITLE_REQUIRED = "Dê um título à seção."
    const val SECTION_TITLE_TOO_LONG = "O título da seção vai até 120 caracteres."
    const val TOO_MANY_SECTIONS = "O modelo vai até 30 seções."
    const val TOO_MANY_ITEMS = "A seção vai até 100 itens."
    const val ITEM_LABEL_REQUIRED = "Escreva a pergunta do item."
    const val ITEM_LABEL_TOO_LONG = "A pergunta do item vai até 200 caracteres."
    const val UNIT_TOO_LONG = "A unidade vai até 20 caracteres."
    const val OPTIONS_COUNT = "Um item de escolha precisa de 2 a 50 opções."
    const val OPTION_LABEL_REQUIRED = "Escreva o texto de cada opção."
    const val OPTION_LABEL_TOO_LONG = "O texto da opção vai até 120 caracteres."
    const val SECTIONS_REQUIRED = "Adicione ao menos uma seção."
    const val ITEMS_REQUIRED = "A seção precisa de ao menos um item."
    const val TOO_MANY_ITEMS_TOTAL = "O modelo vai até 300 itens no total."
    const val REMOVE_WITH_ACTIONS = "Há ações ao concluir neste item (ou na seção): não dá para removê-lo."
    const val CONDITION_FORWARD = "A condição só pode citar um item que vem antes."
    const val REMOVE_CITED = "Este item é citado pela condição de outro item: retire a condição antes de removê-lo."
    const val REMOVE_CITED_OPTION =
        "Esta opção é citada pela condição de outro item: retire a condição antes de removê-la."
    const val RETYPE_CITED = "Este item é citado pela condição de outro item: não dá para mudar o tipo dele."
    const val RETYPE_WITH_ACTIONS = "Este item tem ações ao concluir: não dá para mudar o tipo dele."
    const val DRAFT_HAS_PROBLEMS = "Corrija os itens marcados antes de salvar."

    const val PUBLISH = "Publicar"
    const val NOT_REREAD =
        "Não deu para reler o modelo: use Recarregar para ver a versão nova."
    const val PUBLISH_FIRST_SAVE = "Salve o rascunho antes de publicar."
    const val PUBLISH_INACTIVE = "Reative o modelo para publicar."

    const val VERSIONS = "Versões"
    const val VERSIONS_TITLE = "Versões publicadas"
    const val VERSIONS_NONE = "Nenhuma versão publicada"
    const val VERSIONS_CLOSE = "Fechar"
    const val VERSIONS_RETRY = "Tentar de novo"
    const val VERSION_LOADING = "Carregando…"
    const val VERSION_FROZEN = "Conteúdo congelado na publicação, só para leitura."
    const val VERSION_REQUIRED = "obrigatório"
    const val VERSION_NO_SECTIONS = "Esta versão não tem seções."

    const val ROUTINE_NEW = "Nova rotina"
    const val ROUTINE_READ_ONLY = "Você pode ver as rotinas de checklist, mas não alterá-las."
    const val ROUTINE_CREATED = "Rotina cadastrada."
    const val ROUTINE_SAVED = "Rotina salva."
    const val ROUTINE_DEACTIVATED = "Rotina desativada."
    const val ROUTINE_REACTIVATED = "Rotina reativada."

    const val ROUTINE_NAME = "Nome da rotina (até 120)"
    const val ROUTINE_NAME_REQUIRED = "Dê um nome à rotina."
    const val ROUTINE_NAME_TOO_LONG = "O nome vai até 120 caracteres."
    const val TEMPLATE = "Modelo"
    const val TEMPLATE_REQUIRED = "Escolha o modelo."
    const val DEPARTMENT = "Setor"
    const val DEPARTMENT_REQUIRED = "Escolha o setor."
    const val FREQUENCY = "Frequência"
    const val FREQUENCY_DAILY = "Diária"
    const val FREQUENCY_WEEKLY = "Semanal"
    const val WEEKDAYS = "Dias da semana"
    const val WEEKDAYS_REQUIRED = "Escolha ao menos um dia da semana."
    const val DUE_AT = "Horário (HH:mm)"
    const val LOCATION = "Local (opcional)"
    const val LOCATION_ROOMS = "UHs"
    const val LOCATION_AREAS = "Áreas"
    const val LOCATION_NONE = "Sem local"
    const val LOCATION_CURRENT = "Local atual"
    const val OTHER_LOCATION = "Outro local"
    const val ROOM_PREFIX = "UH"
    const val AREA_PREFIX = "Área"
    const val TEMPLATES_NO_READ =
        "Sem a permissão de ver os modelos, a tela não lista os modelos; o modelo aparece pelo identificador curto."
    const val DEPARTMENTS_NO_READ =
        "Sem a permissão de ver os colaboradores e setores, a tela não lista os setores; o setor aparece pelo identificador curto."
    const val LOCATIONS_NO_READ =
        "Sem a permissão de ver as UHs e as áreas, a tela não lista os locais; o local aparece pelo identificador curto."

    /** O começo do identificador, quando o nome não pôde ser lido. */
    fun shortId(id: String): String = id.take(SHORT_ID)

    /** "seg", "ter", … "dom". */
    fun weekday(day: DayOfWeek): String =
        when (day) {
            DayOfWeek.MONDAY -> "seg"
            DayOfWeek.TUESDAY -> "ter"
            DayOfWeek.WEDNESDAY -> "qua"
            DayOfWeek.THURSDAY -> "qui"
            DayOfWeek.FRIDAY -> "sex"
            DayOfWeek.SATURDAY -> "sáb"
            DayOfWeek.SUNDAY -> "dom"
        }

    /** "Diária" ou "Semanal: seg, qua, sex". */
    fun frequency(
        daily: Boolean,
        days: List<DayOfWeek>,
    ): String = if (daily) FREQUENCY_DAILY else "$FREQUENCY_WEEKLY: ${days.joinToString(", ", transform = ::weekday)}"

    /** "Versão 3 publicada." */
    fun published(number: Int?): String = if (number == null) "Versão publicada." else "Versão $number publicada."

    /** "Versão 3 · Limpeza de saída · 12/11/2026 10:00". */
    fun versionLine(
        number: Int,
        name: String,
        whenText: String,
    ): String = "Versão $number · $name · $whenText"

    /** "unidade: kg". */
    fun unit(unit: String): String = "unidade: $unit"

    /** "opções: A, B". */
    fun options(labels: List<String>): String = "opções: ${labels.joinToString(", ")}"

    private val CONTEXTS =
        mapOf(
            "HOUSEKEEPING" to "Governança",
            "INSPECTION" to "Inspeção",
            "MAINTENANCE" to "Manutenção",
            "COMMON_AREA" to "Área comum",
            "RESTAURANT" to "Restaurante",
            "EVENT" to "Evento",
            "OTHER" to "Diversos",
        )

    private val ITEM_TYPES =
        mapOf(
            "CHECK" to "Marcação (ok / não ok)",
            "QUANTITY" to "Quantidade",
            "NUMBER" to "Número",
            "TEXT" to "Texto",
            "SINGLE_CHOICE" to "Escolha única",
            "MULTI_CHOICE" to "Escolha múltipla",
            "PHOTO" to "Foto",
        )

    private val ACTION_TYPES =
        mapOf(
            "CONSUME_STOCK" to "Baixa de estoque",
            "LINEN_EXCHANGE" to "Troca de enxoval",
            "OPEN_OCCURRENCE" to "Abrir ocorrência",
        )

    /** As recusas do servidor nas abas "Modelos" e "Rotinas", que o catálogo de erros já traz em pt-BR. */
    private val REFUSALS =
        setOf(
            "CHECKLIST_DATA_INVALID",
            "CHECKLIST_ITEM_KEY_DUPLICATED",
            "CHECKLIST_ITEM_OPTIONS_INVALID",
            "CHECKLIST_CONDITION_UNKNOWN_ITEM",
            "CHECKLIST_CONDITION_FORWARD_REFERENCE",
            "CHECKLIST_CONDITION_INCOMPATIBLE",
            "CHECKLIST_ACTION_INVALID",
            "CHECKLIST_ACTION_ITEM_TYPE_MISMATCH",
            "CHECKLIST_APPLICABILITY_INVALID",
            "CHECKLIST_TEMPLATE_INACTIVE",
            "CHECKLIST_TEMPLATE_NOT_FOUND",
            "CHECKLIST_TEMPLATE_NOT_PUBLISHED",
            "CHECKLIST_NOTHING_TO_PUBLISH",
            "CHECKLIST_VERSION_NOT_FOUND",
            "CHECKLIST_ROUTINE_INVALID",
            "CHECKLIST_ROUTINE_NOT_FOUND",
            "UNKNOWN_CHECKLIST_TEMPLATE",
            "UNKNOWN_DEPARTMENT",
        )

    /** O contexto do modelo em pt-BR; valor desconhecido aparece como "Outro (<valor>)". */
    fun context(value: String?): String = labelOf(CONTEXTS, value)

    /** O tipo de resposta do item em pt-BR; valor desconhecido aparece como "Outro (<valor>)". */
    fun itemType(value: String?): String = labelOf(ITEM_TYPES, value)

    /** O tipo de ação ao concluir em pt-BR; valor desconhecido aparece como "Outro (<valor>)". */
    fun actionType(value: String?): String = labelOf(ACTION_TYPES, value)

    /** A recusa [code] em pt-BR, ou `null` quando não é uma recusa destas abas. */
    fun refusal(code: String): String? = code.takeIf { it in REFUSALS }?.let(ErrorCatalog::message)

    private fun labelOf(
        labels: Map<String, String>,
        value: String?,
    ): String =
        when {
            value.isNullOrBlank() -> "Outro"
            else -> labels[value] ?: "Outro ($value)"
        }
}
