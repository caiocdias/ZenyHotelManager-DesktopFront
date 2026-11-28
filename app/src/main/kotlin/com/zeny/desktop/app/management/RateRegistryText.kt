package com.zeny.desktop.app.management

/** Os textos de pessoa da área "Gestão", seção "Tarifas". */
object RateRegistryText {
    const val SECTION_RATES = "Tarifas"
    const val TAB_SEASONS = "Temporadas"
    const val TAB_PLANS = "Planos"

    const val SEASONS_READ_ONLY = "Você pode ver as temporadas, mas não alterá-las."
    const val SEASON_NEW = "Nova temporada"
    const val SEASON_CREATED = "Temporada cadastrada."
    const val SEASON_SAVED = "Temporada salva."
    const val SEASON_DEACTIVATED = "Temporada desativada."
    const val SEASON_REACTIVATED = "Temporada reativada."
    const val SEASON_STARTS_ON = "Início (dd/mm/aaaa)"
    const val SEASON_ENDS_ON = "Fim (dd/mm/aaaa)"
    const val INVALID_DATE = "Data inválida. Use dd/mm/aaaa."
    const val SEASON_ENDS_BEFORE_START = "O fim não pode ser antes do início."
    const val SEASON_TOO_LONG = "A temporada pode ter no máximo 366 dias."

    fun period(
        start: String,
        end: String,
    ): String = "$start a $end"

    const val PLANS_READ_ONLY = "Você pode ver os planos, mas não alterá-los."
    const val PLAN_NEW = "Novo plano"
    const val PLAN_CREATED = "Plano cadastrado."
    const val PLAN_SAVED = "Plano salvo."
    const val PLAN_DEACTIVATED = "Plano desativado."
    const val PLAN_REACTIVATED = "Plano reativado."
    const val PLAN_DESCRIPTION = "Descrição"
    const val PLAN_DESCRIPTION_TOO_LONG = "A descrição pode ter no máximo 1000 caracteres."
    const val PLAN_CATEGORY = "Categoria"
    const val PLAN_CATEGORY_FIXED = "A categoria não muda depois que o plano é criado."
    const val PLAN_CHANNELS = "Canais"
    const val PLAN_MEAL_PLAN = "Regime"
    const val PLAN_ROOM_TYPES = "Tipos de UH"
    const val PLAN_CANCELLATION_POLICY = "Política de cancelamento"
    const val PLAN_GUARANTEE_POLICY = "Política de garantia"
    const val PLAN_PACKAGES = "Pacotes (mantidos como estão)"
    const val CHANNEL_REQUIRED = "Escolha ao menos um canal."
    const val ROOM_TYPE_REQUIRED = "Escolha ao menos um tipo de UH."
    const val NO_CANCELLATION_POLICY =
        "Não há política de cancelamento ativa. Cadastre uma antes de criar o plano."
    const val NO_GUARANTEE_POLICY = "Não há política de garantia ativa. Cadastre uma antes de criar o plano."
    const val UNKNOWN_VALUE =
        "Este plano tem um valor que esta versão do app não conhece; atualize o app para editá-lo."
    const val INACTIVE_MARK = "(inativo)"

    fun other(value: String): String = "Outro ($value)"

    fun categoryLabel(value: String): String =
        when (value) {
            "NORMAL" -> "Normal"
            "COURTESY" -> "Cortesia"
            "HOUSE_USE" -> "Uso da casa"
            else -> other(value)
        }

    fun channelLabel(value: String): String =
        when (value) {
            "DIRECT" -> "Direto"
            "WEBSITE" -> "Site"
            "OTA" -> "Agências online (OTA)"
            else -> other(value)
        }

    fun mealPlanLabel(value: String): String =
        when (value) {
            "ROOM_ONLY" -> "Somente hospedagem"
            "BREAKFAST" -> "Café da manhã"
            "HALF_BOARD" -> "Meia pensão"
            else -> other(value)
        }
}
