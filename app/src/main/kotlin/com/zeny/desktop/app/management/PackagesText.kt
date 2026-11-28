package com.zeny.desktop.app.management

/** Os textos de pessoa da aba "Pacotes" da seção "Tarifas" e da escolha de pacotes no plano. */
object PackagesText {
    const val TAB = "Pacotes"

    const val NEW = "Novo pacote"
    const val READ_ONLY = "Você pode ver os pacotes, mas não alterá-los."
    const val CREATED = "Pacote cadastrado."
    const val SAVED = "Pacote salvo."
    const val DEACTIVATED = "Pacote desativado."
    const val REACTIVATED = "Pacote reativado."

    const val CODE_FIELD = "Código (até 20: letras, números, _ e -)"
    const val CODE_INVALID = "Use até 20 caracteres: letras, números, _ e -."
    const val PRICE = "Preço (R$)"
    const val PRICE_INVALID = "Informe um valor em reais, como 35,50."
    const val PRICING = "Cobrança"
    const val POSTING_RHYTHM = "Lançamento"
    const val INCLUDED_IN_RATE = "Incluso na diária"
    const val INCLUDED_YES = "incluso na diária"
    const val INCLUDED_NO = "adicional"
    const val TRANSACTION_CODE = "Código de lançamento (cobranças ativas)"
    const val TRANSACTION_CODE_REQUIRED = "Escolha o código de lançamento."
    const val CODE_KEPT = "O código de lançamento atual é mantido."
    const val NO_CHARGE_CODES = "Não há código de cobrança ativo. Cadastre um em Financeiro, aba Códigos."
    const val PER_STAY_ON_ARRIVAL = "Pacote por estadia é lançado só na chegada."
    const val NO_CODES_PERMISSION =
        "Você não tem permissão para ver os códigos de lançamento; sem eles não dá para escolher o do pacote."
    const val CODES_FAILED = "Não foi possível ler os códigos de lançamento. Recarregue a aba."

    const val UNKNOWN_VALUE =
        "Este pacote tem um valor que esta versão do app não conhece; atualize o app para editá-lo."

    fun pricing(value: String): String =
        when (value) {
            "PER_NIGHT" -> "Por diária"
            "PER_STAY" -> "Por estadia"
            "PER_PERSON_PER_NIGHT" -> "Por pessoa por diária"
            else -> RateRegistryText.other(value)
        }

    fun postingRhythm(value: String): String =
        when (value) {
            "DAILY" -> "Todo dia"
            "ON_ARRIVAL" -> "Na chegada"
            else -> RateRegistryText.other(value)
        }
}
