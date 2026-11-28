package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.RestrictionField

/** Os textos de pessoa da aba "Restrições" da seção "Tarifas" (campos por rótulo pt-BR, nunca o `code`). */
object RestrictionText {
    const val TAB = "Restrições"
    const val READ_ONLY = "Você pode ver as restrições, mas não alterá-las."
    const val NO_PLANS = "Não há planos para mostrar restrições."
    const val NO_RESTRICTIONS = "Sem restrições gravadas neste mês."
    const val GENERAL_COLUMN = "Geral do plano"
    const val TYPE_COLUMN = "Do tipo de UH"
    const val EFFECTIVE_COLUMN = "Vale para o tipo"
    const val INHERITED = "(do plano)"
    const val GENERAL_PLAN = "Geral do plano"
    const val TITLE = "Restrições em massa"
    const val OPEN = "Restrições em massa"
    const val SAVE = "Gravar"
    const val CLOSE = "Fechar"
    const val KEEP = "Manter"
    const val SET = "Definir"
    const val CLEAR = "Retirar"
    const val YES = "Sim"
    const val NO = "Não"
    const val NOTHING_TO_CHANGE = "Escolha ao menos um campo para definir ou retirar."
    const val RANGE_INVALID = "O mínimo não pode ser maior que o máximo."

    fun fieldLabel(field: RestrictionField): String =
        when (field) {
            RestrictionField.CLOSED -> "Fechado para venda"
            RestrictionField.CLOSED_TO_ARRIVAL -> "Fechado para chegada"
            RestrictionField.CLOSED_TO_DEPARTURE -> "Fechado para saída"
            RestrictionField.MIN_STAY -> "Estadia mínima (noites, de 1 a 365)"
            RestrictionField.MAX_STAY -> "Estadia máxima (noites, de 1 a 365)"
            RestrictionField.MIN_ADVANCE_DAYS -> "Antecedência mínima (dias, de 0 a 730)"
            RestrictionField.MAX_ADVANCE_DAYS -> "Antecedência máxima (dias, de 0 a 730)"
        }

    fun invalidNumber(field: RestrictionField): String =
        when (field) {
            RestrictionField.MIN_STAY, RestrictionField.MAX_STAY -> "Use um número inteiro de 1 a 365."
            else -> "Use um número inteiro de 0 a 730."
        }

    /** O que a grade mostra de um campo com [value] (`Boolean` ou `Int`). */
    fun cellText(
        field: RestrictionField,
        value: Any,
    ): String =
        when (field) {
            RestrictionField.CLOSED -> if (value == true) "Fechado" else "Aberto (exceção)"
            RestrictionField.CLOSED_TO_ARRIVAL -> if (value == true) "Sem chegada" else "Chegada aberta (exceção)"
            RestrictionField.CLOSED_TO_DEPARTURE -> if (value == true) "Sem saída" else "Saída aberta (exceção)"
            RestrictionField.MIN_STAY -> "Mínimo de $value noites"
            RestrictionField.MAX_STAY -> "Máximo de $value noites"
            RestrictionField.MIN_ADVANCE_DAYS -> "Antecedência mínima de $value dias"
            RestrictionField.MAX_ADVANCE_DAYS -> "Antecedência máxima de $value dias"
        }

    /** O resumo em pt-BR do que a gravação em massa fez. */
    fun resultText(
        created: Int,
        changed: Int,
        removed: Int,
    ): String = "Restrições: $created criadas, $changed alteradas, $removed retiradas."
}
