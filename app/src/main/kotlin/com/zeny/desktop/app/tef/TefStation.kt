package com.zeny.desktop.app.tef

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.util.Locale
import java.util.prefs.Preferences

private val TERMINAL_ID = Regex("[A-Za-z0-9_-]{1,32}")
private const val KEY_TERMINAL_ID = "terminalId"

/** A propriedade de JVM que liga o simulador TEF; nenhuma variável de ambiente o liga (ADR 0017 e ADR 0018). */
const val TEF_SIMULATOR_PROPERTY = "zeny.tef.simulator"

/**
 * A configuração TEF da estação: o simulador só com `-Dzeny.tef.simulator=true` e o terminal da estação nas
 * preferências ([prefs] é o nó `com/zeny/desktop/tef`). Sem a trava de instância ([lock]), não há TEF nesta instância.
 */
class TefStation(
    private val prefs: Preferences,
    prop: (String) -> String? = System::getProperty,
    private val lock: TefInstanceLock? = null,
) {
    // Estado do Compose: quem lê o terminal numa tela recompõe quando o diálogo da estação o muda.
    private var revision by mutableIntStateOf(0)

    val simulatorEnabled: Boolean = prop(TEF_SIMULATOR_PROPERTY) == "true"

    /** `[A-Za-z0-9_-]{1,32}`, guardado em maiúsculas; inválido lança `IllegalArgumentException` sem gravar. */
    var terminalId: String?
        get() = revision.let { prefs.get(KEY_TERMINAL_ID, null) }
        set(value) {
            if (value == null) {
                prefs.remove(KEY_TERMINAL_ID)
            } else {
                require(TERMINAL_ID.matches(value)) { "Terminal inválido: use de 1 a 32 letras, dígitos, _ ou -." }
                prefs.put(KEY_TERMINAL_ID, value.uppercase(Locale.ROOT))
            }
            prefs.flush()
            revision++
        }

    val available: Boolean
        get() = simulatorEnabled && terminalId != null && lock != null
}
