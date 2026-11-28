package com.zeny.desktop.app.management

/** Os textos de pessoa da área "Gestão", seção "Tarifas". */
object RateRegistryText {
    const val SECTION_RATES = "Tarifas"
    const val TAB_SEASONS = "Temporadas"
    const val TAB_PLANS = "Planos"
    const val PLANS_SOON = "Os planos tarifários chegam na próxima entrega."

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
}
