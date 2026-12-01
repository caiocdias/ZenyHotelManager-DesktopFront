package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.RawSdkAccess
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.sdk.model.CardRequest
import com.zeny.desktop.sdk.model.CardResultRequest
import com.zeny.desktop.sdk.model.FolioOwnerDto
import com.zeny.desktop.sdk.model.ReceiptRequestResponse
import com.zeny.desktop.sdk.model.RequestReceiptRequest
import com.zeny.desktop.seed.cli.ParseResult
import com.zeny.desktop.seed.cli.SeedArgs
import com.zeny.desktop.seed.cli.SeedConfig
import com.zeny.desktop.seed.people.SignIn
import com.zeny.desktop.seed.people.shutDown
import de.quati.kotlin.util.Option
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

private const val TAG = "LiveFakePspCardCheck"
private const val RECEPTIONIST = "recepcao"
private const val ACTION_SCRIPT = "tools/server-env/fake-psp.sh"
private const val ACTION_TIMEOUT_SECONDS = 120L
private const val OPEN_PAGE_SIZE = 50
private const val TERMINAL_APPROVED = "RECEPCAO_01"
private const val TERMINAL_REFUSED = "RECEPCAO_02"
private const val TEF_REFUSED_BY_THE_SERVER = "PAYMENT_TEF_NOT_ENABLED"
private const val MIN_CENTS = 4_000
private const val CENTS_RANGE = 4_000

/** O maior intervalo dos jobs de pagamento do `zeny-front` (override: `PT10S`) mais 60 s: o teto de toda espera. */
private const val CEILING_SECONDS = 70L
private val PAUSE = 3.seconds
private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1")

/**
 * Verificação ao vivo do cartão com o provedor falso (M8 E01) contra o `zeny-front` recriado e semeado, pela API
 * (`SeedCore.apis`, como a Recepcionista): (b) `GET /card-terminals` lista `RECEPCAO_01` e `RECEPCAO_02`; (d) uma
 * order Smart POS pedida pela API e aprovada pela ação do operador (`tools/server-env/fake-psp.sh aprovar terminal
 * <id>`) chega a `RECORDED`, e outra, recusada, fica com `card.chargeStatus` `FAILED`; (e) um pedido TEF cria a
 * intenção sem `PAYMENT_TEF_NOT_ENABLED` (e o check reporta a venda como recusada, para não deixar a intenção
 * pendente na demo).
 *
 * Só roda com `ZENY_SEED_SERVER` (local), `ZENY_LIVE_PAYMENTS=1` e as senhas `ZENY_SEED_*` no ambiente (sem o opt-in,
 * pula); credenciais nunca impressas. Toda espera tem teto de ${CEILING_SECONDS}s e falha com a última situação
 * lida. Deixa um turno aberto na Recepção quando precisa abri-lo. Comando, só num subshell:
 * `(set -a; . <arquivo 600>; set +a; ZENY_LIVE_PAYMENTS=1 ./gradlew :demo-seed:test --tests '*LiveFakePspCardCheck*'
 * --rerun)`
 */
@OptIn(RawSdkAccess::class)
class LiveFakePspCardCheck {
    private fun config(): SeedConfig {
        assumeTrue(System.getenv("ZENY_SEED_SERVER") != null && System.getenv("ZENY_LIVE_PAYMENTS") == "1")
        val parsed = SeedArgs.parse(emptyList(), System.getenv())
        assertTrue(parsed is ParseResult.Ok, "variáveis ZENY_SEED_* incompletas")
        assumeTrue(
            runCatching { URI(parsed.config.server.value).host }.getOrNull() in LOCAL_HOSTS,
            "ZENY_SEED_SERVER não é local: pulada, a ação do operador é a do notebook",
        )
        return parsed.config
    }

    private fun <T> asReceptionist(block: suspend (SeedCore) -> T): T {
        val config = config()
        return runBlocking {
            val session = SdkSessionFactory(config.server).open()
            try {
                assertEquals(
                    SignIn.Active,
                    session.signIn(RECEPTIONIST, config.receptionistPassword),
                    "o login da Recepcionista não ficou ativo",
                )
                block(session.seed)
            } finally {
                session.shutDown()
            }
        }
    }

    @Test
    fun theDemoTerminalsAreListed() {
        asReceptionist { seed ->
            val terminals =
                seed.executor
                    .execute { seed.apis.billing.listCardTerminals(it.headers) }
                    .value
                    .map { it.terminal }
            assertTrue(
                TERMINAL_APPROVED in terminals && TERMINAL_REFUSED in terminals,
                "faltam terminais de demonstração; o servidor lista: $terminals",
            )
            println("$TAG: terminais $terminals")
        }
    }

    @Test
    fun smartPosOrdersAreApprovedAndRefusedByTheOperatorAction() {
        asReceptionist { seed ->
            val folio = prepare(seed)
            val approvedAmount = randomAmount()
            val approved = requestSmartPos(seed, folio, approvedAmount, TERMINAL_APPROVED)
            println("$TAG: order Smart POS pedida (status ${approved.status}, ${chargeStatus(approved)})")
            val approvedId = awaitOrder(approvedAmount)
            val startedAt = System.nanoTime()
            action("aprovar", "terminal", approvedId)
            val recorded = await(seed, folio, approved.id, "order aprovada") { it.status == "RECORDED" }
            val waited = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAt)
            println("$TAG: order aprovada RECORDED ${waited}s depois da aprovação; pagamento ${recorded.paymentId}")
            assertTrue((recorded.paymentId as? Option.Some)?.value != null, "a order RECORDED devia trazer o pagamento")

            val refusedAmount = randomAmount()
            val refused = requestSmartPos(seed, folio, refusedAmount, TERMINAL_REFUSED)
            val refusedId = awaitOrder(refusedAmount)
            action("recusar", "terminal", refusedId)
            val failed = await(seed, folio, refused.id, "order recusada") { chargeStatus(it) == "FAILED" }
            println("$TAG: order recusada ficou ${chargeStatus(failed)} (situação do pedido: ${failed.status})")
        }
    }

    @Test
    fun aTefRequestCreatesTheIntentWithoutBeingRefusedAsDisabled() {
        asReceptionist { seed ->
            val folio = prepare(seed)
            val amount = randomAmount()
            val body =
                RequestReceiptRequest(
                    amount = amount,
                    card = Option.Some(CardRequest(CardRequest.Mode.TEF)),
                    method = RequestReceiptRequest.Method.CREDIT_CARD,
                )
            val response =
                runCatching {
                    seed.executor
                        .execute(Intent()) {
                            seed.apis.billing.requestReceipt(
                                Uuid.parse(folio),
                                it.requireIdempotencyKey(),
                                body,
                                it.headers,
                            )
                        }.value
                }.getOrElse { failure ->
                    val code = (failure as? com.zeny.desktop.core.error.ApiError.Problem)?.code
                    if (code == TEF_REFUSED_BY_THE_SERVER) fail("o TEF devia estar habilitado, o servidor deu $code")
                    throw failure
                }
            println("$TAG: pedido TEF criado (status ${response.status}, ${chargeStatus(response)})")
            val closed =
                runCatching {
                    seed.executor
                        .execute(Intent()) {
                            seed.apis.billing.reportCardResult(
                                Uuid.parse(folio),
                                response.id,
                                it.requireIdempotencyKey(),
                                CardResultRequest(amount = amount, approved = false, terminalId = "TEF-VERIF"),
                                it.headers,
                            )
                        }.value
                }
            println(
                "$TAG: intenção TEF encerrada como recusada: ${closed.map {
                    it.outcome
                }.getOrElse { "falhou (${it.javaClass.simpleName})" }}",
            )
        }
    }

    private fun chargeStatus(request: ReceiptRequestResponse): String? =
        (request.card as? Option.Some)?.value?.chargeStatus

    private fun randomAmount(): String {
        val cents = MIN_CENTS + Random.nextInt(CENTS_RANGE)
        return "${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
    }

    /**
     * A **última** conta aberta de reserva (os pagamentos ficam nela, não na primeira, que o `LivePaymentCheck` e os
     * outros usam com saldo positivo), com turno aberto da Recepcionista (abre um no ponto "Recepção").
     */
    private suspend fun prepare(seed: SeedCore): String {
        val cashier = seed.core.cashier
        if (cashier.currentShift() == null) {
            val point =
                cashier.cashPoints().firstOrNull { it.name == "Recepção" } ?: fail("NEED_SEED: sem o ponto Recepção")
            val shift =
                cashier.openShift(
                    point.id.toString(),
                    com.zeny.desktop.core.types.Money
                        .parse("0.00"),
                    Intent(),
                )
            println("$TAG: turno ${shift.number} aberto com fundo zero")
        }
        val pager = CursorPager(OPEN_PAGE_SIZE) { cursor, limit -> seed.core.folios.openFolioPage(cursor, limit) }
        var last: String? = null
        while (pager.hasMore) {
            val reservation = pager.next().lastOrNull { it.owner.type == FolioOwnerDto.Type.RESERVATION }
            if (reservation != null) last = reservation.id.toString()
        }
        return last ?: fail("NEED_SEED: nenhuma conta aberta de reserva; rode o demo-seed")
    }

    private suspend fun requestSmartPos(
        seed: SeedCore,
        folio: String,
        amount: String,
        terminal: String,
    ): ReceiptRequestResponse {
        val body =
            RequestReceiptRequest(
                amount = amount,
                card = Option.Some(CardRequest(CardRequest.Mode.SMART_POS, Option.Some(terminal))),
                method = RequestReceiptRequest.Method.CREDIT_CARD,
            )
        return seed.executor
            .execute(Intent()) {
                seed.apis.billing.requestReceipt(Uuid.parse(folio), it.requireIdempotencyKey(), body, it.headers)
            }.value
    }

    private suspend fun await(
        seed: SeedCore,
        folio: String,
        id: Uuid,
        what: String,
        done: (ReceiptRequestResponse) -> Boolean,
    ): ReceiptRequestResponse {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var last =
            seed.executor
                .execute {
                    seed.apis.billing.getReceiptRequest(
                        Uuid.parse(folio),
                        id,
                        it.headers,
                    )
                }.value
        while (!done(last)) {
            if (System.nanoTime() >= end) {
                fail(
                    "$what: sem a situação final em ${CEILING_SECONDS}s; última: ${last.status} / ${chargeStatus(
                        last,
                    )}",
                )
            }
            delay(PAUSE)
            last =
                seed.executor.execute { seed.apis.billing.getReceiptRequest(Uuid.parse(folio), id, it.headers) }.value
        }
        return last
    }

    /** O id da order pendente com este valor (único por execução), assim que o job do servidor a enviar ao mock. */
    private suspend fun awaitOrder(amount: String): String {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var listed = ""
        while (System.nanoTime() < end) {
            listed = runAction("listar").second
            val line =
                listed.lines().firstOrNull {
                    it.trim().startsWith("ORD") &&
                        Regex("""\bvalor $amount\b""").containsMatchIn(it)
                }
            if (line != null) return line.trim().substringBefore(' ')
            delay(PAUSE)
        }
        fail("a order de $amount não chegou ao mock em ${CEILING_SECONDS}s; a ação lista:\n$listed")
    }

    private fun action(
        verb: String,
        kind: String,
        id: String,
    ) {
        val (code, output) = runAction(verb, kind, id)
        assertEquals(0, code, "a ação $verb $kind $id falhou: $output")
        println("$TAG: ${output.lines().last { it.isNotBlank() }}")
    }

    /** `fake-psp.sh <args>` (o comando do operador), por `ProcessBuilder` com `timeout`; stdout e stderr juntos. */
    private fun runAction(vararg args: String): Pair<Int, String> {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null && !File(dir, ACTION_SCRIPT).isFile) dir = dir.parentFile
        val script =
            File(dir ?: fail("não achei $ACTION_SCRIPT acima de ${System.getProperty("user.dir")}"), ACTION_SCRIPT)
        val process =
            ProcessBuilder("timeout", ACTION_TIMEOUT_SECONDS.toString(), "bash", script.path, *args)
                .redirectErrorStream(true)
                .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor(ACTION_TIMEOUT_SECONDS + 10, TimeUnit.SECONDS)) { "a ação do operador não terminou" }
        return process.exitValue() to output.trim()
    }
}
