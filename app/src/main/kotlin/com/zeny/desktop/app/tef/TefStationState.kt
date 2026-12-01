package com.zeny.desktop.app.tef

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** O diálogo "Terminal TEF desta estação": o identificador, "Salvar" e "Remover"; só existe com o simulador ligado. */
class TefStationState(
    private val station: TefStation,
) {
    var input by mutableStateOf(station.terminalId.orEmpty())

    /** O que o último "Salvar" recusou, em pt-BR. */
    var error by mutableStateOf<String?>(null)
        private set

    /** O terminal já guardado, para a tela dizer qual é. */
    val current: String? get() = station.terminalId

    /** Guarda o terminal (em maiúsculas); inválido não grava e diz por quê. Devolve se gravou. */
    fun save(): Boolean {
        val value = input.trim()
        return try {
            station.terminalId = value
            input = station.terminalId.orEmpty()
            error = null
            true
        } catch (
            @Suppress("SwallowedException") e: IllegalArgumentException,
        ) {
            error = INVALID
            false
        }
    }

    fun remove() {
        station.terminalId = null
        input = ""
        error = null
    }

    companion object {
        const val INVALID = "Terminal inválido: use de 1 a 32 letras, dígitos, _ ou -."
        const val TITLE = "Terminal TEF desta estação"
    }
}
