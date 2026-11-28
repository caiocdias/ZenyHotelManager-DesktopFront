package com.zeny.desktop.app.management

/** O modelo de origem do perfil (`RoleResponse.template`) em pt-BR, como o servidor o nomeia. */
private val TEMPLATE_LABELS =
    mapOf(
        "ADMINISTRATOR" to "Administrador",
        "MANAGER" to "Gerente",
        "RECEPTIONIST" to "Recepcionista",
        "HOUSEKEEPER" to "Governanta",
        "ROOM_ATTENDANT" to "Camareira",
        "MAINTENANCE" to "Manutenção",
        "WAITER" to "Garçom",
        "FNB_CASHIER" to "Caixa A&B",
        "KITCHEN_BAR" to "Cozinha/Bar",
        "SALES_EVENTS" to "Comercial/Eventos",
        "STOREKEEPER" to "Almoxarife",
        "FINANCE" to "Financeiro",
    )

/** O módulo do catálogo de permissões (`PermissionResponse.module`, que vem como código) em pt-BR. */
private val MODULE_LABELS =
    mapOf(
        "audit" to "Auditoria",
        "billing" to "Faturamento",
        "checklists" to "Checklists",
        "endofday" to "Fechamento do dia",
        "fnrh" to "FNRH",
        "frontdesk" to "Recepção",
        "guests" to "Hóspedes",
        "hotel" to "Hotel",
        "housekeeping" to "Governança",
        "iam" to "Usuários e acesso",
        "maintenance" to "Manutenção",
        "notifications" to "Notificações",
        "payments" to "Pagamentos",
        "printing" to "Impressão",
        "rates" to "Tarifas",
        "reporting" to "Relatórios",
        "reservations" to "Reservas",
        "rooms" to "UHs",
        "staff" to "Equipe",
    )

/** O modelo de origem em pt-BR; um valor que esta versão não conhece aparece como "Outro (<valor>)". */
internal fun templateLabel(template: String): String = TEMPLATE_LABELS[template] ?: "Outro ($template)"

/** O módulo do catálogo em pt-BR; um módulo que esta versão não conhece aparece como "Outro (<módulo>)". */
internal fun moduleLabel(module: String): String = MODULE_LABELS[module] ?: "Outro ($module)"

/** O nome do perfil como as listas o mostram; o inativo leva "(inativo)". */
internal fun roleLabel(
    name: String,
    active: Boolean,
): String = if (active) name else "$name ${RolesText.INACTIVE_MARK}"

/** O escopo da concessão em pt-BR; um valor fora do contrato aparece como "Outro (<valor>)". */
internal fun scopeLabel(scope: String): String =
    when (scope) {
        "OWN" -> "Só os próprios registros"
        "ALL" -> "Todos"
        else -> "Outro ($scope)"
    }

/** A unidade do limite em pt-BR. */
internal fun limitUnitLabel(unit: String): String =
    when (unit) {
        "MONEY" -> "R$"
        "PERCENT" -> "%"
        "QUANTITY" -> "quantidade"
        else -> "Outro ($unit)"
    }

/** Os textos da seção "Perfis de acesso" e do editor de concessões. */
object RolesText {
    const val SECTION_ROLES = "Perfis de acesso"
    const val READ_ONLY = "Você pode ver os perfis de acesso, mas não alterá-los."
    const val NEW = "Novo perfil"
    const val VIEW = "Ver"
    const val DUPLICATE = "Duplicar"
    const val SYSTEM = "do sistema"
    const val TEMPLATE = "Modelo"
    const val INACTIVE_MARK = "(inativo)"
    const val EMPTY = "Nenhum perfil de acesso."

    const val CREATED = "Perfil criado."
    const val SAVED = "Perfil salvo."
    const val DUPLICATED = "Perfil duplicado."
    const val DEACTIVATED = "Perfil desativado."
    const val REACTIVATED = "Perfil reativado."

    const val NAME = "Nome"
    const val DESCRIPTION = "Descrição"
    const val NAME_REQUIRED = "Informe o nome do perfil."
    const val NAME_TOO_LONG = "O nome pode ter no máximo 100 caracteres."
    const val DESCRIPTION_TOO_LONG = "A descrição pode ter no máximo 500 caracteres."
    const val TOO_MANY_GRANTS = "Um perfil pode ter no máximo 500 permissões."

    const val EDITOR_NEW = "Novo perfil de acesso"
    const val EDITOR_EDIT = "Perfil de acesso"
    const val GRANTS = "Permissões"
    const val SENSITIVE = "sensível"
    const val NOT_OWN = "Você não tem esta permissão"
    const val NO_CATALOG = "Sem acesso ao catálogo de permissões"
    const val SYSTEM_READ_ONLY = "Perfil do sistema: não pode ser alterado."
    const val SCOPE = "Escopo"
    const val LIMIT_MAX = "Teto"
    const val UNLIMITED = "Sem teto"
    const val OTHER_PERMISSIONS = "Outras permissões"
    const val CLOSE = "Fechar"

    const val LIMIT_REQUIRED = "Informe o teto ou marque \"Sem teto\"."
    const val LIMIT_MONEY = "Informe um valor em reais com até 2 casas decimais."
    const val LIMIT_PERCENT = "Informe um percentual de 0 a 100, com até 4 casas decimais."
    const val LIMIT_QUANTITY = "Informe uma quantidade inteira."
    const val LIMIT_INVALID = "Informe um número com até 14 dígitos e até 4 casas decimais."

    const val OWN_EXECUTE_NOTICE =
        "No escopo 'Só os próprios registros', vale no app da camareira: no desktop, as tarefas não aparecem."

    const val DUPLICATE_TITLE = "Duplicar perfil"
    const val DUPLICATE_DESCRIPTION_HINT = "Descrição (vazia mantém a do original)"

    /** O aviso de `housekeeping.damages.manage`, com o rótulo de `billing.postings.create` (ou o código, sem ele). */
    fun damagesWarning(postingsLabel: String): String =
        "Esta permissão lança danos na conta do hóspede sem precisar de $postingsLabel."

    fun grantCount(count: Int): String = if (count == 1) "1 permissão concedida." else "$count permissões concedidas."

    fun deactivateQuestion(name: String): String = "Desativar o perfil \"$name\"? Quem o tem perde o acesso dele."

    fun reactivateQuestion(name: String): String = "Reativar o perfil \"$name\"?"

    fun templateOf(template: String): String = "$TEMPLATE: ${templateLabel(template)}"
}
