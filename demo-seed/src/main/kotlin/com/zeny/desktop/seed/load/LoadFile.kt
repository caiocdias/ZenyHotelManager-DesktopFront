package com.zeny.desktop.seed.load

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime

/**
 * O arquivo de carga já lido e validado (fase 1, sem rede). As referências a outros itens vão pela chave natural
 * (setor por nome ou pela `key` dos seis pré-carregados, tipo de UH e tipo de limpeza por `code`, UH por número, área
 * por nome); a fase 2 as resolve no próprio arquivo ou no servidor. Cada item guarda o próprio caminho no arquivo
 * (`$.users[2]`), que identifica o item nas mensagens sem citar nome de pessoa nem login.
 */
data class LoadFile(
    val version: Int,
    val departments: List<DepartmentLoad>,
    val shifts: List<ShiftLoad>,
    val checklistTemplates: List<ChecklistTemplateLoad>,
    val cleaningTypes: List<CleaningTypeLoad>,
    val scheduledCleanings: List<ScheduledCleaningLoad>,
    val roles: List<RoleLoad>,
    val users: List<UserLoad>,
    val employees: List<EmployeeLoad>,
    val cashPoints: List<CashPointLoad>,
    val transactionCodes: List<TransactionCodeLoad>,
)

/** Setor criado pela carga; chave natural: [name]. */
data class DepartmentLoad(
    val name: String,
    val path: String,
)

/** Turno; chave natural: ([department], [name]). [department] é o nome de um setor ou a `key` de um pré-carregado. */
data class ShiftLoad(
    val department: String,
    val name: String,
    val start: LocalTime,
    val end: LocalTime,
    val path: String,
)

/** Modelo de checklist, criado e publicado; chave natural: [name]. [context] e [applicability] sempre explícitos. */
data class ChecklistTemplateLoad(
    val name: String,
    val context: String,
    val applicability: List<ApplicabilityLoad>,
    val sections: List<ChecklistSectionLoad>,
    val path: String,
)

/** Regra de aplicabilidade, com as três listas explícitas (lista vazia não restringe; ao menos uma não vazia). */
data class ApplicabilityLoad(
    val roomTypes: List<String>,
    val cleaningTypes: List<String>,
    val areas: List<String>,
)

data class ChecklistSectionLoad(
    val title: String,
    val items: List<ChecklistItemLoad>,
)

/** Item do checklist: [unit] só em `QUANTITY` e `NUMBER`; [options] só (e sempre) nos itens de escolha. */
data class ChecklistItemLoad(
    val key: String,
    val label: String,
    val type: String,
    val required: Boolean,
    val unit: String?,
    val options: List<ChoiceOptionLoad>,
)

data class ChoiceOptionLoad(
    val value: String,
    val label: String,
)

/** Tipo de limpeza; chave natural: [code]. [checklistTemplate] é o nome de um modelo (`null`: o arquivo o omite). */
data class CleaningTypeLoad(
    val code: String,
    val name: String,
    val defaultPriority: Int,
    val requiresInspection: Boolean,
    val linenChangeEveryNights: Int?,
    val checklistTemplate: String?,
    val credits: List<CreditLoad>,
    val path: String,
)

/** Créditos de um tipo de UH (pelo `code` do tipo de UH). */
data class CreditLoad(
    val roomType: String,
    val credits: Int,
    val path: String,
)

/** Faxina programada numa UH ([room], o número) ou numa área ([area], o nome), exatamente um dos dois. */
data class ScheduledCleaningLoad(
    val room: String?,
    val area: String?,
    val cleaningType: String,
    val frequencyDays: Int,
    val lastDoneOn: LocalDate?,
    val path: String,
)

/** Role; chave natural: [name], sem diferenciar maiúsculas. As concessões e os limites são sempre explícitos. */
data class RoleLoad(
    val name: String,
    val description: String,
    val grants: List<GrantLoad>,
    val path: String,
)

data class GrantLoad(
    val permission: String,
    val scope: String,
    val limits: List<LimitLoad>,
)

/** Limite de uma concessão: um teto ([max]) ou sem teto ([unlimited]), exatamente um dos dois. */
data class LimitLoad(
    val key: String,
    val max: BigDecimal?,
    val unlimited: Boolean,
)

/**
 * Usuário; chave natural: [login], sem diferenciar maiúsculas. O arquivo nunca traz segredo: [passwordEnv] e [pinEnv]
 * nomeiam as variáveis de ambiente `ZENY_LOAD_USER_*` com a senha provisória e o PIN. O `toString` não cita nome nem
 * login.
 */
data class UserLoad(
    val login: String,
    val name: String,
    val roles: List<String>,
    val passwordEnv: String,
    val pinEnv: String?,
    val path: String,
) {
    override fun toString() = "UserLoad(path=$path)"
}

/**
 * Colaborador; chave natural: o [userLogin] vinculado ou ([department], [name]). O `toString` não cita dado pessoal.
 */
data class EmployeeLoad(
    val department: String,
    val name: String,
    val position: String,
    val email: String?,
    val phone: String?,
    val userLogin: String?,
    val path: String,
) {
    override fun toString() = "EmployeeLoad(path=$path)"
}

/** Ponto de caixa; chave natural: [name], sem diferenciar maiúsculas. */
data class CashPointLoad(
    val name: String,
    val blindClose: Boolean,
    val path: String,
)

/** Código de lançamento; chave natural: [code]. [serviceChargeRate] em pontos percentuais (12.5 = 12,5%). */
data class TransactionCodeLoad(
    val code: String,
    val name: String,
    val kind: String,
    val revenueGroup: String,
    val serviceChargeApplies: Boolean,
    val serviceChargeRate: BigDecimal?,
    val fiscalClassification: String?,
    val path: String,
)

/** Um erro do arquivo: o caminho JSON (`$.cleaningTypes[0].credits[0].credits`) e a mensagem em pt-BR. */
data class LoadError(
    val path: String,
    val message: String,
)

sealed interface LoadFileResult {
    data class Ok(
        val file: LoadFile,
    ) : LoadFileResult

    data class Invalid(
        val errors: List<LoadError>,
    ) : LoadFileResult
}
