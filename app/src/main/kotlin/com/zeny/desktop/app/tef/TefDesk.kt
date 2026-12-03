package com.zeny.desktop.app.tef

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.zeny.desktop.design.input.MoneyInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import java.util.prefs.Preferences

/**
 * O TEF da estação, criado uma vez por abertura do app, no escopo da aplicação e fora da conexão (ADR 0017): a
 * configuração ([station]), o terminal simulado ([simulator]) e a venda ([flow]). Só existe com o simulador ligado
 * (`-Dzeny.tef.simulator=true`). Com a trava de instância ([lock]), roda a recuperação uma vez ([recoverOnce]); sem
 * ela, outra instância pode estar no meio de uma venda e esta não mexe no diário.
 */
class TefDesk(
    val station: TefStation,
    val simulator: TefSimulator,
    val flow: TefSaleFlow,
    private val scope: CoroutineScope,
    private val lock: TefInstanceLock? = null,
) : AutoCloseable {
    private val recovering = AtomicBoolean(false)

    /** As operações interrompidas achadas na abertura que a tela ainda não deu por vistas. */
    var notices by mutableStateOf<List<TefInterruptedSale>>(emptyList())
        private set

    /** Roda a recuperação uma vez por abertura, antes do login; o aviso aparece depois dele. */
    fun recoverOnce() {
        if (lock == null || !recovering.compareAndSet(false, true)) return
        scope.launch {
            notices =
                try {
                    flow.recover()
                } catch (e: CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                ) {
                    emptyList()
                }
        }
    }

    /** "Conferido" (operação para conferência: sai do diário) ou "Entendi" (operação desfeita: só some da tela). */
    fun dismiss(sale: TefInterruptedSale) {
        if (!sale.undone) flow.acknowledge(sale.saleId)
        notices = notices - sale
    }

    override fun close() {
        lock?.close()
    }
}

/** O TEF da estação para as telas; nulo sem o simulador (a conta fica como antes). */
val LocalTefDesk = staticCompositionLocalOf<TefDesk?> { null }

/**
 * O texto do aviso de uma operação interrompida, com a operação ("venda no cartão", "caução (pré-autorização)",
 * "captura da caução" ou "liberação da caução"); o valor e o terminal são da operação, nunca do cartão.
 */
fun TefInterruptedSale.noticeText(): String {
    val value = MoneyInput.format(amount)
    val (name, again) =
        when (kind) {
            TefOperationKind.SALE -> "Uma venda no cartão" to "cobrar de novo"
            TefOperationKind.PRE_AUTHORIZATION -> "Uma caução (pré-autorização)" to "pedir a caução de novo"
            TefOperationKind.CAPTURE -> "Uma captura da caução" to "capturar de novo"
            TefOperationKind.RELEASE -> "Uma liberação da caução" to "liberar de novo"
            TefOperationKind.REFUND -> "Um estorno de venda no cartão" to "pedir a devolução de novo"
        }
    val head = "$name de $value no terminal $terminalId"
    return if (undone) {
        "$head ficou sem resposta do servidor e foi desfeita no terminal. Confira a conta antes de $again."
    } else {
        "$head ficou para conferência e não foi desfeita. Confira a conta com o gerente."
    }
}

private const val HOME_DIR = ".zeny-desktop"

/**
 * Abre o TEF desta instância: nulo sem o simulador ligado; com ele, toma a trava de instância em `~/.zeny-desktop`
 * ([home]) e monta a estação, o simulador e o `TefSaleFlow` sobre as preferências do TEF.
 */
fun openTefDesk(
    scope: CoroutineScope,
    prop: (String) -> String? = System::getProperty,
    home: Path = Path.of(System.getProperty("user.home"), HOME_DIR),
    prefs: Preferences = Preferences.userRoot().node(TEF_PREFERENCES_NODE),
): TefDesk? {
    if (prop(TEF_SIMULATOR_PROPERTY) != "true") return null
    val lock = TefInstanceLock.acquire(home)
    val simulator = TefSimulator(PreferencesTefSimulatorStore(prefs.node("simulator")))
    val flow = TefSaleFlow(simulator, PreferencesTefJournal(prefs.node("journal")), scope)
    return TefDesk(TefStation(prefs, prop, lock), simulator, flow, scope, lock)
}
