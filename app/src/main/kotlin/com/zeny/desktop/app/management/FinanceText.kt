package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.RevenueGroup
import com.zeny.desktop.core.facade.TransactionCodeKind
import com.zeny.desktop.sdk.model.TransactionCodeResponse

/** Os textos de pessoa da seção "Financeiro" da "Gestão" e os rótulos dos enums que os pacotes e o roteamento usam. */
object FinanceText {
    const val SECTION_FINANCE = "Financeiro"
    const val TAB_CASH_POINTS = "Caixas"
    const val TAB_CODES = "Códigos"

    const val CASH_POINT_NEW = "Novo ponto de caixa"
    const val CASH_POINT_READ_ONLY = "Você pode ver os pontos de caixa, mas não alterá-los."
    const val CASH_POINT_CREATED = "Ponto de caixa cadastrado."
    const val CASH_POINT_SAVED = "Ponto de caixa salvo."
    const val CASH_POINT_DEACTIVATED = "Ponto de caixa desativado."
    const val CASH_POINT_REACTIVATED = "Ponto de caixa reativado."
    const val BLIND_CLOSE = "Fechamento cego (quem fecha o turno não vê o valor esperado)"
    const val BLIND_CLOSE_ON = "Fechamento cego"
    const val BLIND_CLOSE_OFF = "Fechamento com o valor esperado à vista"

    const val CODE_NEW = "Novo código de lançamento"
    const val CODE_READ_ONLY = "Você pode ver os códigos de lançamento, mas não alterá-los."
    const val CODE_CREATED = "Código de lançamento cadastrado."
    const val CODE_SAVED = "Código de lançamento salvo."
    const val CODE_DEACTIVATED = "Código de lançamento desativado."
    const val CODE_REACTIVATED = "Código de lançamento reativado."
    const val CODE_FIELD = "Código (até 20: letras, números, _ e -)"
    const val CODE_INVALID = "Use até 20 caracteres: letras, números, _ e -."
    const val KIND = "Tipo"
    const val REVENUE_GROUP = "Grupo de receita"
    const val SERVICE_CHARGE_APPLIES = "Incide taxa de serviço"
    const val SERVICE_CHARGE_RATE = "Taxa de serviço própria (%; vazio vale a do hotel)"
    const val SERVICE_CHARGE_RATE_INVALID = "A taxa vai de 0 a 100, com até 4 casas depois da vírgula."
    const val FISCAL_CLASSIFICATION = "Classificação fiscal"
    const val FISCAL_CLASSIFICATION_TOO_LONG = "A classificação fiscal é longa demais."
    const val KIND_READ_ONLY = "O tipo e o grupo de receita não mudam depois de criado o código."
    const val SERVICE_CHARGE_ONLY_CHARGE = "A taxa de serviço só vale para cobranças."
    const val SERVICE_CHARGE_SHORT = "com taxa de serviço"
    const val SERVICE_CHARGE_OWN_RATE = "taxa própria"

    const val FISCAL_MAX = 60

    /** O tipo do código em pt-BR; valor que esta versão não conhece aparece como "Outro (<valor>)". */
    fun kind(kind: TransactionCodeKind): String = kind(kind.value)

    /** O tipo lido do servidor em pt-BR (a resposta tem o próprio enum). */
    fun kind(kind: TransactionCodeResponse.Kind): String = kind(kind.value)

    fun kind(value: String): String =
        when (value) {
            "CHARGE" -> "Cobrança"
            "PENALTY" -> "Multa"
            "SERVICE_CHARGE" -> "Taxa de serviço"
            "TAX" -> "Imposto"
            "CREDIT" -> "Crédito"
            else -> "Outro ($value)"
        }

    /** O grupo de receita em pt-BR; valor que esta versão não conhece aparece como "Outro (<valor>)". */
    fun revenueGroup(group: RevenueGroup): String = revenueGroup(group.value)

    /** O grupo de receita lido do servidor em pt-BR (a resposta tem o próprio enum). */
    fun revenueGroup(group: TransactionCodeResponse.RevenueGroup): String = revenueGroup(group.value)

    fun revenueGroup(value: String): String =
        when (value) {
            "ROOM" -> "Hospedagem"
            "FOOD_BEVERAGE" -> "Alimentos e bebidas"
            "SERVICE_CHARGE" -> "Taxa de serviço"
            "FEES" -> "Taxas"
            "TAXES" -> "Impostos"
            "LAUNDRY" -> "Lavanderia"
            "OTHER" -> "Outros"
            else -> "Outro ($value)"
        }
}
