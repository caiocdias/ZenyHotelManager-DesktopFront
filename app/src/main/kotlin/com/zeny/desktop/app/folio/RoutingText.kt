package com.zeny.desktop.app.folio

import com.zeny.desktop.app.management.FinanceText
import com.zeny.desktop.sdk.model.RoutingRuleResponse

/** Os textos do roteamento da conta. Os ids nunca aparecem: a conta de destino é pelo número. */
object RoutingText {
    const val TITLE = "Roteamento"
    const val NO_RULES = "Nenhuma regra de roteamento nesta conta."
    const val READ_ONLY = "Você pode ver as regras de roteamento, mas não alterá-las."
    const val FOLIO_CLOSED_READ_ONLY = "A conta está encerrada: as regras só podem ser vistas."
    const val ACTIVE = "Ativa"
    const val INACTIVE = "Desativada"
    const val NO_END = "sem fim"
    const val TARGET_UNKNOWN = "Conta de destino"
    const val CODES_UNKNOWN = "Códigos de lançamento"

    const val PICK_TARGET = "Escolha a conta de destino."
    const val PICK_CRITERION = "Escolha um grupo de receita ou ao menos um código de lançamento."
    const val TOO_MANY_CODES = "Uma regra leva até 50 códigos de lançamento."
    const val NO_TARGETS = "Esta reserva não tem outra conta aberta. Abra a conta da empresa para ser o destino."
    const val CODES_FORBIDDEN = "Seu perfil não pode listar os códigos de lançamento; use o grupo de receita."
    const val CODES_UNREAD = "Não foi possível ler os códigos de lançamento."
    const val COMPANIES_FORBIDDEN = "Seu perfil não pode listar as empresas: a conta da empresa não abre aqui."
    const val OPEN_FOLIO_FORBIDDEN = "Seu perfil não pode abrir contas."
    const val OPEN_UNCONFIRMED =
        "Não foi possível confirmar a abertura da conta. Escolha a empresa de novo para repetir a mesma abertura."
    const val OPEN_SERVER_UNCONFIRMED =
        "O servidor não confirmou a abertura da conta. Feche e confira as contas da reserva."
    const val SAVE_UNCONFIRMED =
        "Não foi possível confirmar a regra. Toque em \"Tentar de novo\" para repetir a mesma."
    const val SAVE_SERVER_UNCONFIRMED =
        "O servidor não confirmou a regra. Feche e confira as regras da conta."
    const val STALE = "O cadastro mudou; relido. Confira e salve de novo."
    const val UNCONFIRMED_EDIT =
        "Não foi possível confirmar a alteração. A regra foi relida; confira antes de salvar de novo."
    const val END_BEFORE_START = "O fim não pode ser antes do início."
    const val START_REQUIRED = "Informe o início."
    const val CREATED = "Regra de roteamento criada."
    const val SAVED = "Regra de roteamento salva."
    const val DEACTIVATED = "Regra de roteamento desativada."
    const val REACTIVATED = "Regra de roteamento reativada."

    /** O período: "A partir de 01/12/2026, sem fim" ou "De 01/12/2026 a 05/12/2026". */
    fun period(
        startsOn: String,
        endsOn: String?,
    ): String {
        val start = FolioText.date(startsOn)
        return if (endsOn == null) "A partir de $start, $NO_END" else "De $start a ${FolioText.date(endsOn)}"
    }

    /** A regra por códigos mostra a quantidade; os nomes dos códigos exigem a leitura deles. */
    fun codes(count: Int): String = if (count == 1) "1 código de lançamento" else "$count códigos de lançamento"

    fun opened(
        number: String,
        company: String,
    ): String = "Conta $number aberta para $company."

    fun status(active: Boolean): String = if (active) ACTIVE else INACTIVE

    /** O grupo da regra lido, em pt-BR; valor que esta versão não conhece aparece como "Outro (<valor>)". */
    fun group(group: RoutingRuleResponse.RevenueGroup): String = FinanceText.revenueGroup(group.value)
}
