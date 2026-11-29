package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ErrorCatalog
import java.time.DayOfWeek

/** Os textos de pessoa da seção "Pessoal" da "Gestão". */
object StaffConfigText {
    const val SECTION = "Pessoal"
    const val TAB_DEPARTMENTS = "Setores"
    const val TAB_SHIFTS = "Turnos"
    const val TAB_EMPLOYEES = "Colaboradores"
    const val TAB_PATTERNS = "Padrões"
    const val NO_TAB = "Nenhuma aba de pessoal está disponível para o seu perfil."

    const val DEPARTMENT_NEW = "Novo setor"
    const val DEPARTMENT_READ_ONLY = "Você pode ver os setores, mas não alterá-los."
    const val DEPARTMENT_CREATED = "Setor cadastrado."
    const val DEPARTMENT_SAVED = "Setor salvo."
    const val KEY = "Setor de sistema (não muda)"

    const val SHIFT_NEW = "Novo turno"
    const val SHIFT_READ_ONLY = "Você pode ver os turnos, mas não alterá-los."
    const val SHIFT_CREATED = "Turno cadastrado."
    const val SHIFT_SAVED = "Turno salvo."
    const val SHIFT_NAME_TOO_LONG = "O nome do turno pode ter no máximo 60 caracteres."
    const val DEPARTMENT = "Setor"
    const val DEPARTMENT_REQUIRED = "Escolha o setor do turno."
    const val DEPARTMENT_FIXED = "O setor não muda; para trocar, cadastre um turno novo no outro setor."
    const val DEPARTMENTS_UNAVAILABLE =
        "Não foi possível ler os setores: não dá para escolher o setor. Recarregue a aba para tentar de novo."
    const val START = "Início (HH:mm)"
    const val END = "Fim (HH:mm; antes do início, termina no dia seguinte)"
    const val TIMES_EQUAL = "O início e o fim não podem ser iguais."
    const val CROSSES_MIDNIGHT = "atravessa a meia-noite"

    const val EMPLOYEE_NEW = "Novo colaborador"
    const val EMPLOYEE_READ_ONLY = "Você pode ver os colaboradores, mas não alterá-los."
    const val EMPLOYEE_CREATED = "Colaborador cadastrado."
    const val EMPLOYEE_SAVED = "Colaborador salvo."
    const val EMPLOYEE_DEACTIVATED = "Colaborador desativado."
    const val EMPLOYEE_REACTIVATED = "Colaborador reativado."
    const val EMPLOYEE_NAME_TOO_LONG = "O nome pode ter no máximo 120 caracteres."
    const val POSITION = "Cargo"
    const val POSITION_TOO_LONG = "O cargo pode ter no máximo 80 caracteres."
    const val EMAIL = "E-mail (opcional)"
    const val EMAIL_INVALID = "Informe um e-mail válido, como nome@hotel.com."
    const val PHONE = "Telefone (opcional)"
    const val PHONE_INVALID = "Use só números, espaços e os símbolos + ( ) -, com até 30 caracteres."
    const val EMPLOYEE_DEPARTMENT_REQUIRED = "Escolha o setor do colaborador."
    const val ALL_DEPARTMENTS = "Todos os setores"
    const val USER_LINK = "Usuário vinculado"
    const val NO_LINK = "Sem vínculo"
    const val CURRENT_LINK = "Vínculo atual (mantido)"
    const val LINK_WITHOUT_USERS_READ =
        "Sem permissão para listar usuários: o vínculo atual fica como está e não dá para mudá-lo aqui."
    const val LINK_USERS_UNAVAILABLE =
        "Não foi possível ler os usuários: o vínculo atual fica como está. Recarregue a aba para tentar de novo."

    const val PATTERN_NEW = "Novo padrão"
    const val PATTERN_READ_ONLY = "Você pode ver os padrões, mas não alterá-los."
    const val PATTERN_REMINDER =
        "A escala só muda ao gerar: depois de salvar padrões, use \"Montar escala\" (Gestão, Pessoal) para gerá-la."
    const val PATTERN_CREATED = "Padrão cadastrado. $PATTERN_REMINDER"
    const val PATTERN_SAVED = "Padrão salvo. $PATTERN_REMINDER"
    const val PATTERN_DEACTIVATED = "Padrão desativado. $PATTERN_REMINDER"
    const val PATTERN_DEACTIVATE_QUESTION_TAIL = "Nada é apagado, mas um padrão desativado não pode ser reativado."
    const val EMPLOYEE = "Colaborador"
    const val EMPLOYEE_REQUIRED = "Escolha o colaborador."
    const val EMPLOYEE_FIXED = "O colaborador não muda; para trocar, cadastre um padrão novo."
    const val EMPLOYEES_UNAVAILABLE =
        "Não foi possível ler os colaboradores: não dá para escolher o colaborador. Recarregue a aba."
    const val ALL_EMPLOYEES = "Todos os colaboradores"
    const val KIND = "Tipo"
    const val SHIFT = "Turno"
    const val SHIFT_REQUIRED = "Escolha o turno."
    const val SHIFTS_UNAVAILABLE = "Não foi possível ler os turnos. Recarregue a aba para tentar de novo."
    const val NO_SHIFTS = "Este setor ainda não tem turno cadastrado."
    const val STARTS_ON = "Início (dd/mm/aaaa)"
    const val ENDS_ON = "Fim (opcional, dd/mm/aaaa)"
    const val DATE_INVALID = "Data inválida. Use dd/mm/aaaa."
    const val ENDS_BEFORE_START = "O fim não pode ser antes do início."
    const val WEEKDAYS = "Dias da semana"
    const val WEEKDAYS_REQUIRED = "Escolha ao menos um dia da semana para o padrão fixo."
    const val OPEN_ENDED = "sem fim"

    private val DEPARTMENT_KEYS =
        mapOf(
            "RECEPTION" to "Recepção",
            "HOUSEKEEPING" to "Governança",
            "MAINTENANCE" to "Manutenção",
            "FOOD_AND_BEVERAGE" to "Alimentos e bebidas",
            "EVENTS" to "Eventos",
            "ADMINISTRATION" to "Administração",
        )

    /** As recusas do servidor em todas as abas da seção, que o catálogo de erros já traz em pt-BR. */
    private val REFUSALS =
        setOf(
            "DEPARTMENT_NAME_ALREADY_IN_USE",
            "DEPARTMENT_NOT_FOUND",
            "SHIFT_NAME_ALREADY_IN_USE",
            "SHIFT_NOT_FOUND",
            "SHIFT_TIMES_INVALID",
            "UNKNOWN_DEPARTMENT",
            "UNKNOWN_SHIFT",
            "EMPLOYEE_INACTIVE",
            "EMPLOYEE_NOT_FOUND",
            "UNKNOWN_EMPLOYEE",
            "UNKNOWN_USER",
            "USER_INACTIVE",
            "USER_ALREADY_LINKED",
            "SCHEDULE_ENTRY_INVALID",
            "SCHEDULE_PATTERN_INACTIVE",
            "SCHEDULE_PATTERN_INVALID",
            "SCHEDULE_PATTERN_NOT_FOUND",
            "SCHEDULE_PATTERN_OVERLAP",
            "SCHEDULE_PERIOD_INVALID",
            "SCHEDULE_PERIOD_IN_PAST",
        )

    /** A chave do setor de sistema em pt-BR; chave desconhecida aparece como "Outro (<valor>)"; sem chave, vazio. */
    fun departmentKey(key: String?): String =
        when {
            key.isNullOrBlank() -> ""
            else -> DEPARTMENT_KEYS[key] ?: "Outro ($key)"
        }

    private val PATTERN_KINDS =
        mapOf(
            "TWELVE_THIRTY_SIX" to "12x36",
            "SIX_ON_ONE_OFF" to "6x1",
            "FIXED" to "Fixo",
        )

    /** O tipo do padrão em pt-BR; tipo desconhecido aparece como "Outro (<valor>)", sem quebrar. */
    fun patternKind(kind: String): String = PATTERN_KINDS[kind] ?: "Outro ($kind)"

    private val WEEKDAYS_PT =
        mapOf(
            DayOfWeek.MONDAY to "Seg",
            DayOfWeek.TUESDAY to "Ter",
            DayOfWeek.WEDNESDAY to "Qua",
            DayOfWeek.THURSDAY to "Qui",
            DayOfWeek.FRIDAY to "Sex",
            DayOfWeek.SATURDAY to "Sáb",
            DayOfWeek.SUNDAY to "Dom",
        )

    /** O dia da semana abreviado em pt-BR. */
    fun weekday(day: DayOfWeek): String = WEEKDAYS_PT.getValue(day)

    /** A recusa [code] em pt-BR, ou `null` quando não é uma recusa desta seção. */
    fun refusal(code: String): String? = code.takeIf { it in REFUSALS }?.let(ErrorCatalog::message)
}
