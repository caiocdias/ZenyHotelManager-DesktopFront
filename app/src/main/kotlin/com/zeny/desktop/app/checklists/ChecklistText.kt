package com.zeny.desktop.app.checklists

import com.zeny.desktop.core.facade.ChecklistCheck

/** Os textos de pessoa dos checklists. */
object ChecklistText {
    const val PHOTO_EXTENSION = "Escolha uma foto JPG, JPEG ou PNG."
    const val PHOTO_NOT_IMAGE = "O arquivo escolhido não é uma foto JPG ou PNG."
    const val PHOTO_TOO_LARGE = "A foto passa de 10 MB."
    const val PHOTO_EMPTY = "O arquivo está vazio."
    const val PHOTO_UNREADABLE = "Não foi possível ler o arquivo escolhido."
    const val PHOTO_NOT_OPENED = "Não foi possível abrir a foto."
    const val PHOTO_MISSING = "Foto do aparelho ainda não chegou."
    const val PHOTO_MISSING_LOST_ON_SAVE =
        "Se você salvar por aqui, esta resposta se perde: o desktop não reenvia a foto do aparelho."
    const val PHOTO_SENDING = "Enviando a foto…"

    const val REQUIRED = "Responda este item."
    const val QUANTITY_INVALID = "Informe a quantidade de 0 a 999999, com até 3 casas decimais."
    const val NUMBER_INVALID = "Informe um número até 9999999999 (positivo ou negativo), com até 4 casas decimais."
    const val MISSING_ELSEWHERE = "Há itens obrigatórios sem resposta que não aparecem aqui."

    const val NOTE = "Observação"
    const val NOTE_WARNING = "Não escreva dado de hóspede (nome, documento, contato): a manutenção vê a ordem."
    const val NO_ANSWER = "Sem resposta"
    const val ANSWER = "Resposta"
    const val CHOOSE_PHOTO = "Escolher foto"
    const val CHANGE_PHOTO = "Trocar foto"
    const val REMOVE_PHOTO = "Remover foto"
    const val RETRY = "Tentar de novo"

    /** O teto da observação e do texto no servidor (`ChecklistAnswers.kt`). */
    const val MAX_NOTE_LENGTH = 500
    const val MAX_TEXT_LENGTH = 2000

    fun check(value: ChecklistCheck): String =
        when (value) {
            ChecklistCheck.OK -> "OK"
            ChecklistCheck.NOT_OK -> "Não OK"
            ChecklistCheck.NOT_APPLICABLE -> "Não se aplica"
        }

    /** O contador da observação: `12/500`. */
    fun noteCount(length: Int): String = "$length/$MAX_NOTE_LENGTH"
}
