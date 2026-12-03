package com.zeny.desktop.app.tef

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CompletableDeferred
import java.util.prefs.Preferences
import kotlin.random.Random

/** Uma operação aprovada no simulador e ainda não confirmada nem desfeita: só o id, o valor e o terminal. */
data class TefSimulatorSale(
    val saleId: String,
    val amount: Money,
    val terminalId: String,
)

/** As operações pendentes do simulador, que sobrevivem ao fechamento do app (como num terminal de verdade). */
interface TefSimulatorStore {
    fun put(sale: TefSimulatorSale)

    fun remove(saleId: String)

    fun all(): List<TefSimulatorSale>
}

private const val STORE_FIELDS = 3
private const val MAX_STORED_SALES = 50

/** A loja em `Preferences`: uma chave por venda, com a ordem, o valor e o terminal; só as 50 mais novas ficam. */
class PreferencesTefSimulatorStore(
    private val node: Preferences = Preferences.userRoot().node("$TEF_PREFERENCES_NODE/simulator"),
) : TefSimulatorStore {
    private data class Stored(
        val order: Long,
        val sale: TefSimulatorSale,
    )

    override fun put(sale: TefSimulatorSale) {
        require(TEF_FIELD_SEPARATOR !in sale.terminalId) { "Terminal inválido." }
        val stored = read()
        val order = (stored.maxOfOrNull { it.order } ?: 0L) + 1
        node.put(sale.saleId, listOf(order, sale.amount.toApi(), sale.terminalId).joinToString("$TEF_FIELD_SEPARATOR"))
        (stored.filter { it.sale.saleId != sale.saleId } + Stored(order, sale))
            .sortedBy { it.order }
            .dropLast(MAX_STORED_SALES)
            .forEach { node.remove(it.sale.saleId) }
        node.flush()
    }

    override fun remove(saleId: String) {
        node.remove(saleId)
        node.flush()
    }

    override fun all(): List<TefSimulatorSale> = read().sortedBy { it.order }.map { it.sale }

    private fun read(): List<Stored> =
        node.keys().mapNotNull { key ->
            val fields = node.get(key, null)?.split(TEF_FIELD_SEPARATOR) ?: return@mapNotNull null
            if (fields.size != STORE_FIELDS) return@mapNotNull null
            val order = fields[0].toLongOrNull() ?: return@mapNotNull null
            val amount = fields[1].toMoneyOrNull() ?: return@mapNotNull null
            Stored(order, TefSimulatorSale(key, amount, fields[2]))
        }
}

private const val NSU_MIN_DIGITS = 6
private const val NSU_MAX_DIGITS = 12
private const val AUTHORIZATION_LENGTH = 6
private const val LAST4_LENGTH = 4
private const val DECLINE_CODE = "05"
private const val MAX_REMEMBERED_CANCELS = 50
private const val ACQUIRER = "SIMULADOR"
private val BRANDS = listOf("VISA", "MASTERCARD", "ELO")
private const val DIGITS = "0123456789"
private const val AUTHORIZATION_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ$DIGITS"

/** A operação à espera de "Aprovar" ou "Recusar" no simulador: id, tipo e valor; nada do cartão nem o terminal. */
data class TefPrompt(
    val operationId: String,
    val kind: TefOperationKind,
    val amount: Money,
)

/**
 * O terminal TEF simulado (ADR 0017 e ADR 0018): só existe com `-Dzeny.tef.simulator=true`. Cada operação (venda,
 * pré-autorização, captura ou liberação) suspende até o operador escolher "Aprovar" ou "Recusar" ([choose]) ou fechar o
 * diálogo ([cancel]); [prompt] é a operação à espera da escolha, para o diálogo. Os dados gerados seguem o contrato
 * (`nsu` de 6 a 12 dígitos, nunca 13 ou mais). A captura, a liberação e o estorno aceitam qualquer NSU de origem (o
 * simulador não o guarda) e devolvem um NSU próprio. A operação aprovada fica na loja até [confirm] ou [undo].
 */
@Suppress("TooManyFunctions") // as seis chamadas da porta, as três escolhas do diálogo e a espera
class TefSimulator(
    private val store: TefSimulatorStore,
    private val random: Random = Random.Default,
) : TefTerminal {
    private val lock = Any()
    private var waiting: CompletableDeferred<TefSaleResult>? = null
    private var operation: TefOperation? = null

    /** As operações fechadas na tela antes de chegar ao terminal (as mais recentes). */
    private val cancelled = LinkedHashSet<String>()

    var prompt: TefPrompt? by mutableStateOf(null)
        private set

    /** A escolha do operador; a segunda escolha da mesma operação (duplo clique) é ignorada. */
    fun choose(approve: Boolean) {
        val (op, deferred) = take() ?: return
        val result =
            if (approve) {
                store.put(TefSimulatorSale(op.operationId, op.amount, op.terminalId))
                approved()
            } else {
                TefSaleResult.Declined(DECLINE_CODE)
            }
        deferred.complete(result)
    }

    /** O operador fechou o diálogo antes de escolher. */
    fun cancel() {
        take()?.second?.complete(TefSaleResult.Cancelled)
    }

    /**
     * A tela da operação [operationId] fechou antes da escolha: cancela a operação se ela espera no simulador; se ainda
     * não chegou (espera a vez no terminal), lembra o id, e a operação devolve `Cancelled` sem mostrar nada.
     */
    fun cancel(operationId: String) {
        val deferred =
            synchronized(lock) {
                if (operation?.operationId == operationId) {
                    take()?.second
                } else {
                    cancelled += operationId
                    if (cancelled.size > MAX_REMEMBERED_CANCELS) cancelled.remove(cancelled.first())
                    null
                }
            }
        deferred?.complete(TefSaleResult.Cancelled)
    }

    override suspend fun sell(sale: TefSale): TefSaleResult =
        operate(TefOperation(sale.saleId, TefOperationKind.SALE, sale.amount, sale.terminalId))

    override suspend fun preAuthorize(op: TefOperation): TefSaleResult = operate(op)

    override suspend fun capture(
        op: TefOperation,
        authorizationNsu: String,
    ): TefSaleResult = operate(op)

    override suspend fun release(
        op: TefOperation,
        authorizationNsu: String,
    ): TefSaleResult = operate(op)

    override suspend fun refund(
        op: TefOperation,
        saleNsu: String,
    ): TefSaleResult = operate(op)

    override suspend fun confirm(saleId: String) = store.remove(saleId)

    override suspend fun undo(saleId: String) = store.remove(saleId)

    private suspend fun operate(op: TefOperation): TefSaleResult {
        val deferred = CompletableDeferred<TefSaleResult>()
        val immediate =
            synchronized(lock) {
                when {
                    cancelled.remove(op.operationId) -> {
                        TefSaleResult.Cancelled
                    }

                    waiting != null -> {
                        TefSaleResult.Failed("O terminal já tem uma operação em andamento.")
                    }

                    else -> {
                        waiting = deferred
                        operation = op
                        prompt = TefPrompt(op.operationId, op.kind, op.amount)
                        null
                    }
                }
            }
        return immediate ?: try {
            deferred.await()
        } finally {
            synchronized(lock) {
                if (waiting === deferred) clear()
            }
        }
    }

    private fun take(): Pair<TefOperation, CompletableDeferred<TefSaleResult>>? =
        synchronized(lock) {
            val op = operation
            val deferred = waiting
            clear()
            if (op == null || deferred == null) null else op to deferred
        }

    private fun clear() {
        waiting = null
        operation = null
        prompt = null
    }

    private fun approved() =
        TefSaleResult.Approved(
            nsu = digits(random.nextInt(NSU_MIN_DIGITS, NSU_MAX_DIGITS + 1)),
            authorizationCode = (1..AUTHORIZATION_LENGTH).map { AUTHORIZATION_CHARS.random(random) }.joinToString(""),
            brand = BRANDS.random(random),
            last4 = digits(LAST4_LENGTH),
            acquirer = ACQUIRER,
        )

    private fun digits(count: Int) = (1..count).map { DIGITS.random(random) }.joinToString("")
}
