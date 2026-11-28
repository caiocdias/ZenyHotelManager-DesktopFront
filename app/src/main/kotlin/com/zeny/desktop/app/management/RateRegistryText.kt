package com.zeny.desktop.app.management

import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.input.MoneyInput
import com.zeny.desktop.sdk.model.RatePlanDerivationDto
import com.zeny.desktop.sdk.model.RatePlanResponse
import java.math.BigDecimal

/** Os textos de pessoa da área "Gestão", seção "Tarifas". */
object RateRegistryText {
    const val SECTION_RATES = "Tarifas"
    const val TAB_SEASONS = "Temporadas"
    const val TAB_PLANS = "Planos"
    const val TAB_CANCELLATION = "Cancelamento"
    const val TAB_GUARANTEE = "Garantia"
    const val TAB_PRICES = "Preços"

    const val PRICES_READ_ONLY = "Você pode ver os preços, mas não alterá-los."
    const val PRICES_DERIVED = "Plano derivado: os preços vêm do plano base."
    const val PRICES_PLAN = "Plano"
    const val PRICES_ROOM_TYPE = "Tipo de UH"
    const val PRICES_PREVIOUS_MONTH = "Mês anterior"
    const val PRICES_NEXT_MONTH = "Próximo mês"
    const val PRICES_LOAD_FAILED = "Não foi possível ler os preços."
    const val PRICES_NO_PLANS = "Não há planos para mostrar preços."
    const val NO_PRICE = "Sem preço"
    const val UNPRICED_BY_DERIVATION = "Sem preço pela derivação"
    const val OBSOLETE_NOT_VALID = "não valem"
    const val OBSOLETE_BANDS = "Faixas que não valem mais"
    const val ONE_ADULT = "1 adulto"
    const val TWO_ADULTS = "2 adultos"
    const val EXTRA_ADULT = "Adulto extra"

    const val BULK_OPEN = "Alterar preços em massa"
    const val BULK_TITLE = "Preços em massa"
    const val BULK_SAVE = "Gravar preços"
    const val BULK_REMOVE = "Retirar preços"
    const val BULK_REMOVE_CONFIRM = "Retirar"
    const val BULK_REMOVE_QUESTION =
        "Retirar os preços dos tipos de UH, do período e dos dias escolhidos? As datas ficam sem preço."
    const val BULK_CLOSE = "Fechar"
    const val BULK_PERIOD_DATES = "Datas"
    const val BULK_PERIOD_SEASON = "Temporada"
    const val BULK_WEEKDAYS = "Dias da semana"
    const val BULK_FROM = "De (dd/mm/aaaa)"
    const val BULK_TO = "Até (dd/mm/aaaa)"
    const val BULK_ALL_DAYS = "Todos os dias"
    const val BULK_NO_SEASONS = "Não há temporada ativa."
    const val BULK_CHILD_WARNING = "As datas selecionadas passam a ter só as faixas de criança preenchidas."
    const val BULK_CHILD_EMPTY = "Sem preço de criança nas faixas: "
    const val BULK_CHILD_BANDS_UNREAD =
        "Para gravar preços, é preciso ler as faixas de criança do hotel; peça a permissão de leitura dos dados do hotel."
    const val BULK_ROOM_TYPES_REQUIRED = "Escolha ao menos um tipo de UH."
    const val BULK_WEEKDAYS_REQUIRED = "Marque ao menos um dia da semana ou escolha Todos os dias."
    const val BULK_SEASON_REQUIRED = "Escolha uma temporada."
    const val BULK_PERIOD_ORDER = "O fim não pode ser antes do início."
    const val BULK_PERIOD_TOO_LONG = "O período pode ter no máximo 366 dias."
    const val BULK_PRICE_REQUIRED = "Informe o preço de 1 adulto."
    const val BULK_PRICE_INVALID = "Valor inválido. Use o formato 1.234,56, de 0,00 a 1.000.000,00."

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

    const val NO_ROOM_TYPES_PERMISSION =
        "Sem permissão para ver os tipos de UH; peça a quem administra os acessos."
    const val PLAN_WITHOUT_ROOM_TYPES = "Este plano não tem tipos de UH para mostrar."
    const val ROOM_TYPES_FAILED = "Não foi possível ler os tipos de UH. Recarregue a aba."
    const val CANCELLATION_FAILED = "Não foi possível ler as políticas de cancelamento. Recarregue a aba."
    const val GUARANTEE_FAILED = "Não foi possível ler as políticas de garantia. Recarregue a aba."
    const val PACKAGES_FAILED = "Não foi possível ler os pacotes. Recarregue a aba."
    const val CANCELLATION_READ_ONLY = "Você pode ver as políticas de cancelamento, mas não alterá-las."
    const val CANCELLATION_NEW = "Nova política de cancelamento"
    const val CANCELLATION_CREATED = "Política de cancelamento cadastrada."
    const val CANCELLATION_SAVED = "Política de cancelamento salva."
    const val CANCELLATION_DEACTIVATED = "Política de cancelamento desativada."
    const val CANCELLATION_REACTIVATED = "Política de cancelamento reativada."
    const val DEADLINE_HOURS = "Prazo para cancelar sem multa (horas, de 0 a 8760)"
    const val PENALTY_TYPE = "Multa"
    const val PENALTY_PERCENT = "Percentual da estadia (de 0 a 100)"
    const val PENALTY_NIGHTS = "Diárias (de 0 a 365)"
    const val PENALTY_AMOUNT = "Valor da multa (R$)"
    const val INVALID_DEADLINE_HOURS = "Prazo inválido. Use um número inteiro de 0 a 8760."
    const val INVALID_PENALTY_PERCENT = "Percentual inválido. Use de 0 a 100, com até 4 casas decimais."
    const val INVALID_PENALTY_NIGHTS = "Diárias inválidas. Use um número inteiro de 0 a 365."
    const val INVALID_PENALTY_AMOUNT = "Valor inválido. Use de 0,00 a 1.000.000,00, com até 2 casas decimais."

    fun penaltyLabel(value: String): String =
        when (value) {
            "PERCENT_OF_STAY" -> "Percentual da estadia"
            "NIGHTS" -> "Diárias"
            "FIXED_AMOUNT" -> "Valor fixo"
            else -> other(value)
        }

    const val GUARANTEE_READ_ONLY = "Você pode ver as políticas de garantia, mas não alterá-las."
    const val GUARANTEE_NEW = "Nova política de garantia"
    const val GUARANTEE_CREATED = "Política de garantia cadastrada."
    const val GUARANTEE_SAVED = "Política de garantia salva."
    const val GUARANTEE_DEACTIVATED = "Política de garantia desativada."
    const val GUARANTEE_REACTIVATED = "Política de garantia reativada."
    const val GUARANTEE_TYPE = "Tipo de garantia"
    const val DEPOSIT_PERCENT = "Percentual do depósito (de 0 a 100)"
    const val DUE_DAYS_BEFORE = "Dias antes da chegada para pagar o depósito (de 0 a 365)"
    const val INVALID_DEPOSIT_PERCENT = "Percentual inválido. Use de 0 a 100, com até 4 casas decimais."
    const val INVALID_DUE_DAYS = "Dias inválidos. Use um número inteiro de 0 a 365."
    const val UNKNOWN_POLICY_VALUE =
        "Esta política tem um valor que esta versão do app não conhece; atualize o app para editá-la."

    fun guaranteeLabel(value: String): String =
        when (value) {
            "NONE" -> "Sem garantia"
            "CARD" -> "Cartão"
            "DEPOSIT" -> "Depósito"
            else -> other(value)
        }

    const val DERIVATION = "Derivação"
    const val DERIVATION_DEFINE = "Definir ou retirar derivação"
    const val NO_DERIVATION = "Sem derivação: o plano tem preços próprios."
    const val DERIVATION_BASE = "Plano base"
    const val DERIVATION_TYPE_PERCENT = "Percentual"
    const val DERIVATION_TYPE_AMOUNT = "Valor"
    const val DERIVATION_PERCENT = "Percentual (negativo para desconto)"
    const val DERIVATION_AMOUNT = "Valor em R$ (negativo para desconto)"
    const val DERIVATION_PER_PERSON = "Por pessoa"
    const val DERIVATION_PER_ROOM = "Por UH"
    const val DERIVATION_SAVE = "Salvar derivação"
    const val DERIVATION_REMOVE = "Retirar derivação"
    const val DERIVATION_REMOVE_QUESTION = "Retirar a derivação deste plano? Ele passa a ter preços próprios."
    const val DERIVATION_REMOVE_CONFIRM = "Retirar"
    const val DERIVATION_RELOAD = "Recarregar"
    const val DERIVATION_CLOSE = "Fechar"
    const val DERIVATION_SAVED = "Derivação salva."
    const val DERIVATION_REMOVED = "Derivação retirada."
    const val DERIVATION_BASE_REQUIRED = "Escolha o plano base."
    const val INVALID_PERCENT =
        "Percentual inválido. Use um número acima de menos 100, com até 4 casas decimais."
    const val INVALID_AMOUNT =
        "Valor inválido. Use de menos 1 milhão a 1 milhão de reais, com até 2 casas decimais."

    private const val MINUS = "\u2212"

    /**
     * A regra de derivação do [plan] em pt-BR ("Deriva de BAR: −10%", "Deriva de BAR: + R$ 20,00 por pessoa"), com o
     * plano base achado em [all] pelo código; `null` se o plano não deriva.
     */
    fun derivationRule(
        plan: RatePlanResponse,
        all: List<RatePlanResponse>,
    ): String? {
        val derivation = derivationOf(plan) ?: return null
        val base = all.firstOrNull { it.id == derivation.basePlanId }?.code ?: "outro plano"
        val rule =
            if (derivation.type == RatePlanDerivationDto.Type.AMOUNT) {
                amountRule(derivation)
            } else {
                percentRule(derivation)
            }
        return "Deriva de $base: ${rule ?: "regra não reconhecida"}"
    }

    private fun percentRule(derivation: RatePlanDerivationDto): String? {
        val parsed = derivation.percent.known()?.toBigDecimalOrNull() ?: return null
        val value = parsed.stripTrailingZeros()
        val digits = value.abs().toPlainString().replace('.', ',')
        return "${signOf(value, "")}$digits%"
    }

    private fun amountRule(derivation: RatePlanDerivationDto): String? {
        val value = derivation.amount.known()?.toBigDecimalOrNull() ?: return null
        val money = MoneyInput.format(Money(value.abs()))
        val unit = if (derivation.perPerson.known() == false) "por UH" else "por pessoa"
        return "${signOf(value, " ")}$money $unit"
    }

    private fun signOf(
        value: BigDecimal,
        gap: String,
    ): String =
        when {
            value.signum() < 0 -> "$MINUS$gap"
            value.signum() > 0 -> "+$gap"
            else -> ""
        }
}
