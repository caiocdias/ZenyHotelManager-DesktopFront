package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.RawSdkAccess
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.ProviderRefundInput
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.model.CardRequest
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

private const val TAG = "LiveFakePspCardRefundCheck"
private const val RECEPTIONIST = "recepcao"
private const val MANAGER = "gerente"
private const val ACTION_SCRIPT = "tools/server-env/fake-psp.sh"
private const val ACTION_TIMEOUT_SECONDS = 120L
private const val OPEN_PAGE_SIZE = 50
private const val TERMINAL = "RECEPCAO_01"
private const val REASON = "Verificação ao vivo do estorno"
private val DECISION_PREFIXES = listOf("Order", "Estorno")
private const val MIN_CENTS = 4_000
private const val CENTS_RANGE = 4_000

/** O maior intervalo dos jobs de pagamento do `zeny-front` (override: `PT10S`) mais 60 s: o teto de toda espera. */
private const val CEILING_SECONDS = 90L
private val PAUSE = 3.seconds
private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1")

/**
 * Verificação ao vivo do estorno da venda Smart POS com o provedor falso (M8 E09) contra o `zeny-front` recriado e
 * semeado, pela API (`SeedCore.apis`, como a Recepcionista): duas vendas Smart POS são pedidas e aprovadas pela ação
 * (`tools/server-env/fake-psp.sh aprovar terminal <id>`, o fluxo da E02) e ficam `RECORDED`; o estorno de cada uma
 * (`POST /folios/{id}/refund-requests`) chega ao mock como `POST /v1/orders/{id}/refund` e aparece em "Estornos
 * pendentes". A primeira é aprovada pela ação (`aprovar estorno <id>`) e o pedido de devolução fica `RECORDED`; a
 * segunda é recusada (`recusar estorno <id>`) e fica `FAILED`.
 *
 * Só roda com `ZENY_SEED_SERVER` (local), `ZENY_LIVE_PAYMENTS=1` e as senhas `ZENY_SEED_*` no ambiente (sem o opt-in,
 * pula); credenciais nunca impressas. Toda espera tem teto de ${CEILING_SECONDS}s e falha com a última situação lida.
 * Deixa um turno aberto na Recepção quando precisa abri-lo. Comando, só num subshell:
 * `(set -a; . <arquivo 600>; set +a; ZENY_LIVE_PAYMENTS=1 ./gradlew :demo-seed:test
 * --tests '*LiveFakePspCardRefundCheck*' --rerun)`
 */
@OptIn(RawSdkAccess::class)
class LiveFakePspCardRefundCheck {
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

    @Test
    fun aSmartPosSaleRefundIsApprovedAndRefusedByTheOperatorAction() {
        val config = config()
        runBlocking {
            val session = SdkSessionFactory(config.server).open()
            try {
                assertEquals(SignIn.Active, session.signIn(RECEPTIONIST, config.receptionistPassword))
                val seed = session.seed
                val folio = prepare(seed)

                val approved = refundOfNewSale(seed, config, folio, "aprovar")
                assertEquals("RECORDED", approved.status, "o estorno aprovado devia ficar RECORDED")
                assertTrue(approved.refundPaymentId != null, "o estorno RECORDED devia trazer o reembolso na conta")
                val refused = refundOfNewSale(seed, config, folio, "recusar")
                assertEquals("FAILED", refused.status, "o estorno recusado devia ficar FAILED")
                assertEquals(
                    "PROVIDER_NOT_DONE",
                    refused.failureCode,
                    "o estorno recusado devia falhar por PROVIDER_NOT_DONE (a recusa do provedor)",
                )
            } finally {
                session.shutDown()
            }
        }
    }

    /** Vende no Smart POS (aprovada pela ação), pede o estorno e a ação o decide ([verb]); devolve o pedido final. */
    private suspend fun refundOfNewSale(
        seed: SeedCore,
        config: SeedConfig,
        folio: Uuid,
        verb: String,
    ): RefundRequest {
        val amount = randomAmount()
        val sale = requestSmartPos(seed, folio, amount)
        val orderId = awaitListed("ORD", amount)
        action("aprovar", "terminal", orderId)
        val recorded = awaitSale(seed, folio, sale.id)
        val paymentId = (recorded.paymentId as? Option.Some)?.value ?: fail("a venda RECORDED devia trazer o pagamento")
        println("$TAG: venda $amount RECORDED (pagamento aprovado pela ação)")

        val requested = requestRefund(seed, config, folio, paymentId.toString(), amount)
        println("$TAG: estorno de $amount pedido (${requested.status})")
        val refundId = awaitListed("EST", amount)
        val startedAt = System.nanoTime()
        action(verb, "estorno", refundId)
        val wanted = if (verb == "aprovar") "RECORDED" else "FAILED"
        val decided = awaitRefund(seed, folio, Uuid.parse(requested.id), wanted)
        val waited = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAt)
        println("$TAG: estorno ${decided.status} ${waited}s depois de $verb (falha: ${decided.failureCode})")
        return decided
    }

    /** Pede o estorno pela fachada; a Recepcionista precisa da aprovação do Gerente (PIN do seed), com o token. */
    private suspend fun requestRefund(
        seed: SeedCore,
        config: SeedConfig,
        folio: Uuid,
        paymentId: String,
        amount: String,
    ): RefundRequest {
        val action =
            seed.core.refundRequests.request(
                folio.toString(),
                paymentId,
                ProviderRefundInput(Money.parse(amount), REASON),
                Intent(),
            )
        return try {
            action.run(null).value
        } catch (required: ApiError.ApprovalRequired) {
            val token =
                seed.core.approvals.grant(required, ApprovalInput(MANAGER, config.managerPin.value, REASON))
            action.run(token).value
        }
    }

    private suspend fun requestSmartPos(
        seed: SeedCore,
        folio: Uuid,
        amount: String,
    ): ReceiptRequestResponse {
        val body =
            RequestReceiptRequest(
                amount = amount,
                card = Option.Some(CardRequest(CardRequest.Mode.SMART_POS, Option.Some(TERMINAL))),
                method = RequestReceiptRequest.Method.CREDIT_CARD,
            )
        return seed.executor
            .execute(Intent()) {
                seed.apis.billing.requestReceipt(folio, it.requireIdempotencyKey(), body, it.headers)
            }.value
    }

    /** O pedido de recebimento da venda até `RECORDED` (o pagamento na conta), ou falha com a última situação. */
    private suspend fun awaitSale(
        seed: SeedCore,
        folio: Uuid,
        id: Uuid,
    ): ReceiptRequestResponse {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var last = seed.executor.execute { seed.apis.billing.getReceiptRequest(folio, id, it.headers) }.value
        while (last.status != "RECORDED") {
            if (System.nanoTime() >= end) fail("venda: sem RECORDED em ${CEILING_SECONDS}s; última: ${last.status}")
            delay(PAUSE)
            last = seed.executor.execute { seed.apis.billing.getReceiptRequest(folio, id, it.headers) }.value
        }
        return last
    }

    /** O pedido de devolução até a situação [wanted], ou falha com a última situação lida. */
    private suspend fun awaitRefund(
        seed: SeedCore,
        folio: Uuid,
        id: Uuid,
        wanted: String,
    ): RefundRequest {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var last = seed.core.refundRequests.get(folio.toString(), id.toString())
        while (last.status != wanted) {
            if (System.nanoTime() >= end) {
                fail("estorno: sem $wanted em ${CEILING_SECONDS}s; última: ${last.status} (${last.failureCode})")
            }
            delay(PAUSE)
            last = seed.core.refundRequests.get(folio.toString(), id.toString())
        }
        return last
    }

    private fun randomAmount(): String {
        val cents = MIN_CENTS + Random.nextInt(CENTS_RANGE)
        return "${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
    }

    /** A **última** conta aberta de reserva, com turno aberto da Recepcionista (abre um no ponto "Recepção"). */
    private suspend fun prepare(seed: SeedCore): Uuid {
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
        return Uuid.parse(last ?: fail("NEED_SEED: nenhuma conta aberta de reserva; rode o demo-seed"))
    }

    /** O id (com o prefixo [prefix]) do pedido pendente com este valor, assim que o servidor o enviar ao mock. */
    private suspend fun awaitListed(
        prefix: String,
        amount: String,
    ): String {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var listed = ""
        while (System.nanoTime() < end) {
            listed = runAction("listar").second
            val line =
                listed.lines().firstOrNull {
                    it.trim().startsWith(prefix) && Regex("""\bvalor ${Regex.escape(amount)}\b""").containsMatchIn(it)
                }
            if (line != null) return line.trim().substringBefore(' ')
            delay(PAUSE)
        }
        fail("o pedido $prefix de $amount não chegou ao mock em ${CEILING_SECONDS}s; a ação lista:\n$listed")
    }

    private fun action(
        verb: String,
        kind: String,
        id: String,
    ) {
        val (code, output) = runAction(verb, kind, id)
        assertEquals(0, code, "a ação $verb $kind $id falhou: $output")
        val decision = output.lines().first { line -> DECISION_PREFIXES.any(line::startsWith) }
        println("$TAG: $decision")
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
