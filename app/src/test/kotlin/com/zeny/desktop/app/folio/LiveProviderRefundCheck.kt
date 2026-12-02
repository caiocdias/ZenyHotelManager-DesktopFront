package com.zeny.desktop.app.folio

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.ProviderRefundInput
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.ReceiptRequestInput
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.model.FolioOwnerDto
import com.zeny.desktop.sdk.model.FolioResponse
import com.zeny.desktop.sdk.model.PaymentResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.math.BigDecimal
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1")
private const val LIVE_TAG = "LiveProviderRefundCheck"
private const val OPEN_PAGE_SIZE = 50
private const val CEILING_SECONDS = 120L
private const val PAUSE_MILLIS = 5_000L
private const val CENTS_PER_UNIT = 100
private const val NO_FOLIO = "NEED_SEED: nenhuma conta aberta de reserva; rode o demo-seed"
private const val NO_POINT = "NEED_SEED: sem o ponto de caixa \"Recepção\" ativo; rode o demo-seed"
private const val REASON = "Verificacao ao vivo da devolucao pelo provedor"

/**
 * Verificação ao vivo da devolução Pix pelo provedor (M8 E04) contra o `zeny-front` com o provedor falso, como a
 * Recepcionista (`ZENY_LIVE_VIEWER_*`), numa conta aberta de reserva: pede um Pix, aprova pela ação do mock
 * (`fake-psp.sh aprovar pix <txid>`) e espera `RECORDED`; pede a devolução de parte do valor pelo
 * `RefundRequestsFacade`, confere `AWAITING_REFUND` e o saldo igual, aprova pela ação (`aprovar devolucao <id>`) e
 * espera `RECORDED` (teto de 120 s, consultas a cada 5 s): o reembolso está na conta e o saldo subiu do valor
 * devolvido. Um segundo pedido, recusado pela ação, fica `FAILED` com o `failureCode` traduzido sem código cru e o
 * reembolsável de volta ao de antes. Se o servidor pede aprovação (a Recepcionista sem `billing.payments.refund`), a
 * verificação aprova com o aprovador das variáveis `ZENY_LIVE_APPROVER_*` e o diz na saída.
 *
 * **Grava na demonstração:** um Pix e dois pedidos de devolução (um devolvido, um recusado) na última conta aberta
 * de reserva e, se não houver, um turno de caixa aberto (deixado aberto). Só contra endereço local. Pulada sem o
 * opt-in `ZENY_LIVE_PROVIDER_REFUND=1`; com ele, a falta de credencial **falha**. Credenciais só do ambiente, nunca
 * impressas. Comando, só num subshell: `(set -a; . <arquivo 600>; set +a; ZENY_LIVE_PROVIDER_REFUND=1 timeout 900
 * ./gradlew :app:test --tests '*LiveProviderRefundCheck*' --rerun)`
 */
class LiveProviderRefundCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_PROVIDER_REFUND") == "1", "sem ZENY_LIVE_PROVIDER_REFUND=1: pulada")
        assumeTrue(
            runCatching { URI(url.value).host }.getOrNull() in LOCAL_HOSTS,
            "ZENY_LIVE_URL não é local (localhost/127.0.0.1): pulada, a ação do operador é a do notebook",
        )
    }

    @Test
    fun aProviderRefundIsRecordedAndARefusedOneReturnsTheRefundable() {
        val connection = login()
        try {
            val receipts = checkNotNull(connection.receiptRequestSource()) { "a conexão não tem pedidos" }
            val refunds = checkNotNull(connection.refundRequestSource()) { "a conexão não tem devoluções" }
            val payments = checkNotNull(connection.paymentSource()) { "a conexão não tem pagamentos" }
            val folios = checkNotNull(connection.folioSource()) { "a conexão não tem contas" }
            val folioId = prepare(connection)

            val paymentId = receivePix(receipts, folioId)
            val refundableBefore = refundable(payments, folioId, paymentId)
            val balanceBefore = BigDecimal(runBlocking { folios.folio(folioId) }.balance)

            val partial = uniqueAmount(MIN_REFUND_CENTS)
            val approved = requestRefund(connection, refunds, folioId, paymentId, partial)
            assertEquals("AWAITING_REFUND", approved.status, "um pedido recém-feito espera o provedor")
            assertEquals(balanceBefore, BigDecimal(runBlocking { folios.folio(folioId) }.balance), "o saldo não muda")
            val startedAt = System.nanoTime()
            FakePspAction.decide("aprovar", "devolucao", pendingRefundId(partial))
            val recorded = await(refunds, folioId, approved.id, "devolução aprovada") { it.status == "RECORDED" }
            println("$LIVE_TAG: devolução RECORDED ${seconds(startedAt)}s depois da aprovação")
            assertNotNull(recorded.refundPaymentId, "o pedido RECORDED devia trazer o reembolso")
            val listed = runBlocking { payments.payments(folioId) }
            assertTrue(listed.any { it.id.toString() == recorded.refundPaymentId }, "o reembolso não está na conta")
            assertEquals(
                refundableBefore - BigDecimal(partial),
                refundable(payments, folioId, paymentId),
                "o reembolsável cai do valor devolvido",
            )
            assertEquals(
                balanceBefore + BigDecimal(partial),
                BigDecimal(runBlocking { folios.folio(folioId) }.balance),
                "o saldo sobe do valor devolvido",
            )
            println("$LIVE_TAG: o reembolso está na conta e o saldo subiu $partial")

            val refundableAfterFirst = refundable(payments, folioId, paymentId)
            val refusedAmount = uniqueAmount(MIN_REFUSED_CENTS)
            val refused = requestRefund(connection, refunds, folioId, paymentId, refusedAmount)
            FakePspAction.decide("recusar", "devolucao", pendingRefundId(refusedAmount))
            val failed = await(refunds, folioId, refused.id, "devolução recusada") { it.status == "FAILED" }
            val text = assertNotNull(RefundRequestText.failure(failed.failureCode), "a recusa devia ter texto")
            assertFalse(failed.failureCode.orEmpty().let { it.isNotEmpty() && it in text }, "código cru na tela: $text")
            assertEquals(refundableAfterFirst, refundable(payments, folioId, paymentId), "o reembolsável volta")
            println("$LIVE_TAG: devolução recusada FAILED: $text")
        } finally {
            close(connection)
        }
    }

    /** Pede a devolução pelo `RefundRequestsFacade`; se o servidor pede aprovação, aprova com o aprovador. */
    private fun requestRefund(
        connection: CoreConnection,
        refunds: RefundRequestSource,
        folioId: String,
        paymentId: String,
        amount: String,
    ): RefundRequest {
        val action = refunds.request(folioId, paymentId, ProviderRefundInput(Money.parse(amount), REASON), Intent())
        val response =
            runBlocking {
                try {
                    action.run(null)
                } catch (required: ApiError.ApprovalRequired) {
                    println("$LIVE_TAG: o pedido exigiu aprovação; aprovando com o aprovador do ambiente")
                    val input = ApprovalInput(env("ZENY_LIVE_APPROVER_LOGIN"), env("ZENY_LIVE_APPROVER_PIN"), REASON)
                    action.run(connection.grant(required, input))
                }
            }
        println("$LIVE_TAG: devolução de $amount pedida (${response.value.status})")
        return response.value
    }

    /** Pede um Pix, aprova pela ação do mock e devolve o id do pagamento do pedido `RECORDED`. */
    private fun receivePix(
        receipts: ReceiptRequestSource,
        folioId: String,
    ): String {
        val amount = uniqueAmount(MIN_PIX_CENTS)
        val requested = runBlocking { receipts.request(folioId, ReceiptRequestInput(Money.parse(amount)), Intent()) }
        val txid = assertNotNull(requested.pix, "o pedido não trouxe o Pix").txid
        FakePspAction.decide("aprovar", "pix", txid)
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var last: ReceiptRequest = requested
        while (last.status != "RECORDED") {
            if (System.nanoTime() >= end) fail("Pix $txid: sem RECORDED em ${CEILING_SECONDS}s; última: ${last.status}")
            Thread.sleep(PAUSE_MILLIS)
            last = runBlocking { receipts.get(folioId, requested.id) }
        }
        println("$LIVE_TAG: Pix de $amount RECORDED")
        return assertNotNull(last.paymentId, "o pedido RECORDED devia trazer o pagamento")
    }

    private fun refundable(
        payments: PaymentSource,
        folioId: String,
        paymentId: String,
    ): BigDecimal {
        val payment: PaymentResponse =
            assertNotNull(
                runBlocking { payments.payments(folioId) }.firstOrNull { it.id.toString() == paymentId },
                "o pagamento $paymentId não apareceu na conta",
            )
        return BigDecimal(assertNotNull((payment.refundableAmount as? Option.Some)?.value, "sem reembolsável"))
    }

    /** Relê o pedido a cada [PAUSE_MILLIS] até [done], no teto de [CEILING_SECONDS] s; falha com a última leitura. */
    private fun await(
        refunds: RefundRequestSource,
        folioId: String,
        id: String,
        what: String,
        done: (RefundRequest) -> Boolean,
    ): RefundRequest {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var last = runBlocking { refunds.get(folioId, id) }
        while (!done(last)) {
            if (System.nanoTime() >=
                end
            ) {
                fail("$what: sem a situação final em ${CEILING_SECONDS}s; última: ${last.status}")
            }
            Thread.sleep(PAUSE_MILLIS)
            last = runBlocking { refunds.get(folioId, id) }
        }
        return last
    }

    /** O id da devolução pendente no mock com este valor (único por execução), assim que o job do servidor a envia. */
    private fun pendingRefundId(amount: String): String {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var listed = ""
        while (System.nanoTime() < end) {
            listed = FakePspAction.run("listar").second
            val section = listed.substringAfter("Devoluções pendentes", "")
            val line =
                section.lines().drop(1).takeWhile { it.startsWith(" ") }.firstOrNull {
                    Regex("""\bvalor ${Regex.escape(amount)}\b""").containsMatchIn(it)
                }
            if (line != null) return line.trim().substringBefore(' ')
            Thread.sleep(PAUSE_MILLIS)
        }
        fail("a devolução de $amount não chegou ao mock em ${CEILING_SECONDS}s; a ação lista:\n$listed")
    }

    private fun seconds(startedAt: Long) = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAt)

    /** Garante o turno e devolve a **última** conta aberta de reserva (as outras verificações usam a primeira). */
    private fun prepare(connection: CoreConnection): String {
        val cashier = checkNotNull(connection.cashierSource()) { "a conexão não tem caixa" }
        if (runBlocking { cashier.currentShift() } == null) {
            val point = runBlocking { cashier.cashPoints() }.firstOrNull { it.name == "Recepção" } ?: fail(NO_POINT)
            val shift = runBlocking { cashier.openShift(point.id.toString(), Money.parse("0.00"), Intent()) }
            println("$LIVE_TAG: turno ${shift.number} aberto com fundo zero")
        }
        val folios = checkNotNull(connection.folioSource()) { "a conexão não tem contas" }
        return runBlocking {
            val pager = CursorPager(OPEN_PAGE_SIZE) { cursor, limit -> folios.openFolioPage(cursor, limit) }
            var last: FolioResponse? = null
            while (pager.hasMore) {
                last = pager.next().lastOrNull { it.owner.type == FolioOwnerDto.Type.RESERVATION } ?: last
            }
            (last ?: fail(NO_FOLIO)).id.toString()
        }
    }

    /** Um valor com centavos aleatórios, de [minCents] a [minCents] + 999 centavos, para achar o pedido no mock. */
    private fun uniqueAmount(minCents: Int): String {
        val cents = minCents + Random.nextInt(CENTS_SPREAD)
        return "${cents / CENTS_PER_UNIT}.${(cents % CENTS_PER_UNIT).toString().padStart(2, '0')}"
    }

    private fun login(): CoreConnection {
        val connection = CoreConnection(ZenyCore(url, MemorySettings()))
        val refused =
            runCatching {
                runBlocking { connection.login(env("ZENY_LIVE_VIEWER_LOGIN"), env("ZENY_LIVE_VIEWER_PASSWORD")) }
            }.exceptionOrNull()
        if (connection.state.value is SessionState.Active) return connection
        connection.close()
        fail("o login da Recepcionista foi recusado (${refused?.javaClass?.simpleName}: ${refused?.message})")
    }

    private fun close(connection: CoreConnection) {
        runCatching { runBlocking { connection.logout() } }
        connection.close()
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}

private const val CENTS_SPREAD = 1_000
private const val MIN_PIX_CENTS = 5_000
private const val MIN_REFUND_CENTS = 1_000
private const val MIN_REFUSED_CENTS = 2_000
