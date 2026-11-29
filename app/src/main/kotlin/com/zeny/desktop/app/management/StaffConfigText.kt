package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ErrorCatalog

/** Os textos de pessoa da seção "Pessoal" da "Gestão". */
object StaffConfigText {
    const val SECTION = "Pessoal"
    const val TAB_DEPARTMENTS = "Setores"
    const val TAB_SHIFTS = "Turnos"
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

    /** A recusa [code] em pt-BR, ou `null` quando não é uma recusa desta seção. */
    fun refusal(code: String): String? = code.takeIf { it in REFUSALS }?.let(ErrorCatalog::message)
}
