package com.zeny.desktop.app.checklists

import com.zeny.desktop.core.facade.ChecklistCheck
import com.zeny.desktop.core.facade.ExecutionStatus
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse
import java.math.BigDecimal
import java.math.RoundingMode

/** A taxa cheia, em pontos: a barra vai de 0 a 100. */
private val FULL_RATE = BigDecimal(100)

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
    const val NOTE_NEEDS_ANSWER = "Responda o item para guardar a observação."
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

    const val AREA = "Checklists"
    const val UNAVAILABLE = "Checklists indisponíveis nesta conexão."
    const val EMPTY = "Nenhuma execução."
    const val NO_TEMPLATE = "Checklist"
    const val NO_EXECUTOR = "Sem executor"
    const val NO_DATE = "—"
    const val NEW_EXECUTION = "Nova execução"
    const val TEMPLATE = "Modelo"
    const val NO_PUBLISHED_TEMPLATE = "Nenhum modelo publicado."
    const val START = "Iniciar"
    const val CANCEL = "Cancelar"
    const val ASSUME = "Assumir"
    const val OPEN = "Abrir"
    const val SAVE = "Salvar"
    const val COMPLETE = "Concluir"
    const val BACK = "Voltar"
    const val MORE = "Carregar mais"
    const val REFRESH = "Atualizar"

    const val START_UNCONFIRMED = "Não foi possível confirmar o início. Confira a lista antes de iniciar de novo."
    const val ASSUME_UNCONFIRMED = "Não foi possível confirmar se você assumiu a execução. Confira a lista."
    const val TAKEN = "Outra pessoa já assumiu esta execução."
    const val CHANGED_ELSEWHERE =
        "O checklist foi alterado em outra sessão. As respostas foram recarregadas; confira e salve de novo."
    const val COMPLETION_UNCONFIRMED = "Não foi possível confirmar a conclusão."
    const val SAVED = "Respostas salvas."
    const val COMPLETED = "Checklist concluído."
    const val COMPLETED_ELSEWHERE =
        "Checklist concluído em outra sessão; as respostas não gravadas aqui foram descartadas."

    const val TAB_EXECUTIONS = "Execuções"
    const val TAB_REPORTS = "Relatórios"
    const val FROM = "De"
    const val TO = "Até"
    const val APPLY = "Aplicar"
    const val COMPLIANCE = "Conformidade por modelo"
    const val FAILED_ITEMS = "Itens mais reprovados"
    const val ROOM_HISTORY = "Histórico por UH"
    const val COLUMN_TEMPLATE = "Modelo"
    const val COLUMN_EXECUTIONS = "Execuções"
    const val COLUMN_OK = "OK"
    const val COLUMN_NOT_OK = "Não OK"
    const val COLUMN_NOT_APPLICABLE = "Não se aplica"
    const val COLUMN_COMPLIANCE = "Conformidade"
    const val COLUMN_ITEM = "Item"
    const val COLUMN_FAILURES = "Reprovações"
    const val COLUMN_FAILURE_RATE = "Taxa de reprovação"
    const val COLUMN_DATE = "Data"
    const val COLUMN_SITUATION = "Situação"
    const val COLUMN_EXECUTOR = "Executor"
    const val ROOM = "UH"
    const val NO_COMPLETED = "Nenhuma execução concluída no período."
    const val NO_FAILED = "Nenhum item reprovado no período."
    const val NO_ROOM_HISTORY = "Nenhuma execução nesta UH no período."
    const val CHOOSE_ROOM = "Escolha uma UH."
    const val NO_ROOMS_ACCESS = "Sem acesso à lista de UHs."
    const val NO_RATE = "—"

    /** A taxa do servidor (em pontos) com vírgula e no máximo uma casa: "12,5%", "100%", "0%"; nula, "—". */
    fun rate(value: BigDecimal?): String {
        if (value == null) return NO_RATE
        val shown = value.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        return shown.replace('.', ',') + "%"
    }

    /** A fração da barra da taxa, de 0 a 1; a nula é a barra vazia. */
    fun bar(value: BigDecimal?): Float =
        value
            ?.coerceIn(BigDecimal.ZERO, FULL_RATE)
            ?.divide(FULL_RATE)
            ?.toFloat() ?: 0f

    /** "Executor: <nome>", ou "Sem executor" na pendente de rotina. */
    fun executor(name: String?): String = name?.let { "Executor: $it" } ?: NO_EXECUTOR

    fun filter(status: ExecutionStatus): String =
        when (status) {
            ExecutionStatus.PENDING -> "Pendentes"
            ExecutionStatus.IN_PROGRESS -> "Em andamento"
            ExecutionStatus.COMPLETED -> "Concluídas"
        }

    fun situation(status: ChecklistExecutionSummaryResponse.Status): String =
        when (status) {
            ChecklistExecutionSummaryResponse.Status.PENDING -> "Pendente"
            ChecklistExecutionSummaryResponse.Status.IN_PROGRESS -> "Em andamento"
            ChecklistExecutionSummaryResponse.Status.COMPLETED -> "Concluída"
        }

    fun situation(status: ExecutionStatus): String =
        when (status) {
            ExecutionStatus.PENDING -> "Pendente"
            ExecutionStatus.IN_PROGRESS -> "Em andamento"
            ExecutionStatus.COMPLETED -> "Concluída"
        }

    fun check(value: ChecklistCheck): String =
        when (value) {
            ChecklistCheck.OK -> "OK"
            ChecklistCheck.NOT_OK -> "Não OK"
            ChecklistCheck.NOT_APPLICABLE -> "Não se aplica"
        }

    /** O contador da observação: `12/500`. */
    fun noteCount(length: Int): String = "$length/$MAX_NOTE_LENGTH"
}
