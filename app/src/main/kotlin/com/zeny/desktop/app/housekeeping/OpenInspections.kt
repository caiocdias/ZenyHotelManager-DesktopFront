package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.facade.HousekeepingInspection

/**
 * As inspeções que esta sessão abriu, por id da tarefa. O contrato não lê a inspeção aberta (pedido PF-08): o
 * checklist dela só se acha pela resposta do início. O registro sobrevive ao fechar o detalhe e ao sair da área, e é
 * limpo na conclusão da inspeção, quando a tarefa sai de `AWAITING_INSPECTION` e na troca de sessão
 * ([forSession]). Corre na thread da UI. Só a contagem no `toString`.
 */
class OpenInspections {
    private val byTask = mutableMapOf<String, HousekeepingInspection>()

    fun opened(
        taskId: String,
        inspection: HousekeepingInspection,
    ) {
        byTask[taskId] = inspection
    }

    fun of(taskId: String): HousekeepingInspection? = byTask[taskId]

    fun clear(taskId: String) {
        byTask.remove(taskId)
    }

    fun clearAll() = byTask.clear()

    override fun toString(): String = "OpenInspections(${byTask.size})"

    companion object {
        private var session: String? = null
        private var current = OpenInspections()

        /** O registro da sessão [sessionId]; outra sessão começa com um registro vazio (o anterior é limpo). */
        fun forSession(sessionId: String): OpenInspections {
            if (session != sessionId) {
                current.clearAll()
                current = OpenInspections()
                session = sessionId
            }
            return current
        }
    }
}
