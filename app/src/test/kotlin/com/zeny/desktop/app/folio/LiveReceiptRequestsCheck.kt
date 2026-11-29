package com.zeny.desktop.app.folio

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ReceiptRequestInput
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.model.FolioOwnerDto
import com.zeny.desktop.sdk.model.FolioResponse
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.net.URI
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.fail

private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1")
private const val LIVE_TAG = "LiveReceiptRequestsCheck"
private const val OPEN_PAGE_SIZE = 50
private const val SHIFT_REQUIRED = "CASHIER_SHIFT_REQUIRED"
private const val NOT_CONFIGURED = "PAYMENT_PIX_NOT_CONFIGURED"
private const val NO_FOLIO = "NEED_SEED: nenhuma conta aberta de reserva; rode o demo-seed"
private const val NO_POINT = "NEED_SEED: sem o ponto de caixa \"Recepção\" ativo; rode o demo-seed"

/**
 * Verificação ao vivo do pedido de Pix (M7 E15) contra o `zeny-front`, onde nenhum provedor Pix está configurado
 * (H4), com a Recepcionista, pela conexão real: numa conta aberta de reserva, `requestReceipt` dá `422
 * PAYMENT_PIX_NOT_CONFIGURED`, o saldo e os pagamentos da conta não mudam e a lista de pedidos vem sem o pedido.
 * Sem turno aberto, o servidor pode recusar antes pelo turno (`CASHIER_SHIFT_REQUIRED`): o check registra qual
 * recusa vem primeiro e, se foi o turno, abre um no ponto "Recepção" (fundo zero) e repete. A resposta nunca é
 * impressa (pode trazer o copia e cola).
 *
 * Usa a Recepcionista (`ZENY_LIVE_VIEWER_LOGIN` e `ZENY_LIVE_VIEWER_PASSWORD`, o padrão do `LiveCashierCheck`) e
 * deixa um turno aberto no `zeny-front` quando precisa abri-lo. Contra um servidor com Pix ligado criaria uma cobrança
 * real pendente: por isso só roda contra endereço local (`localhost` ou `127.0.0.1`) e pula com mensagem nos outros.
 *
 * Pulada sem o opt-in `ZENY_LIVE_PIX=1`; com ele, a falta de credencial **falha**. Credenciais só do ambiente,
 * nunca impressas. Comando, só num subshell: `(set -a; . <arquivo 600>; set +a; ZENY_LIVE_PIX=1 ./gradlew
 * :app:test --tests '*LiveReceiptRequestsCheck*' --rerun --max-workers=2)`
 */
class LiveReceiptRequestsCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_PIX") == "1", "sem ZENY_LIVE_PIX=1: verificação real pulada")
    }

    @Test
    fun pixNotConfiguredIsRefusedAndTheAccountDoesNotChange() {
        val url = ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida")
        assumeTrue(
            runCatching { URI(url.value).host }.getOrNull() in LOCAL_HOSTS,
            "ZENY_LIVE_URL não é local (localhost/127.0.0.1): pulada, para não criar cobrança real",
        )
        val connection = CoreConnection(ZenyCore(url, MemorySettings()))
        try {
            runBlocking { connection.login(env("ZENY_LIVE_VIEWER_LOGIN"), env("ZENY_LIVE_VIEWER_PASSWORD")) }
            assertIs<SessionState.Active>(connection.state.value, "o login da Recepcionista foi recusado")
            val folios = checkNotNull(connection.folioSource()) { "a conexão não tem contas" }
            val payments = checkNotNull(connection.paymentSource()) { "a conexão não tem pagamentos" }
            val receipts = checkNotNull(connection.receiptRequestSource()) { "a conexão não tem pedidos Pix" }
            val folioId = openReservationFolio(folios).id.toString()

            val balanceBefore = runBlocking { folios.folio(folioId) }.balance
            val paymentsBefore = runBlocking { payments.payments(folioId) }.map { it.id }.toSet()
            val requestsBefore = runBlocking { receipts.page(folioId, null, null) }.items.size

            val input = ReceiptRequestInput(Money.parse("10.00"))
            var refusal = refusalOf(receipts, folioId, input)
            if (refusal == SHIFT_REQUIRED) {
                println("$LIVE_TAG: sem turno, a recusa do turno veio ANTES da do Pix; abrindo turno e repetindo")
                openShift(connection)
                refusal = refusalOf(receipts, folioId, input)
            } else {
                println("$LIVE_TAG: a recusa do Pix veio sem exigir turno (ou o turno já estava aberto)")
            }
            assertEquals(NOT_CONFIGURED, refusal, "o pedido devia dar 422 $NOT_CONFIGURED")
            println("$LIVE_TAG: requestReceipt deu 422 $NOT_CONFIGURED")

            assertEquals(balanceBefore, runBlocking { folios.folio(folioId) }.balance, "o saldo mudou")
            assertEquals(paymentsBefore, runBlocking { payments.payments(folioId) }.map { it.id }.toSet(), "pagamentos")
            assertEquals(requestsBefore, runBlocking { receipts.page(folioId, null, null) }.items.size, "a lista mudou")
            println("$LIVE_TAG: saldo, pagamentos e lista de pedidos ($requestsBefore) iguais depois da recusa")
        } finally {
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    /** O código da recusa 422 do pedido; qualquer outro desfecho (inclusive sucesso) falha o check. */
    private fun refusalOf(
        receipts: ReceiptRequestSource,
        folioId: String,
        input: ReceiptRequestInput,
    ): String {
        val failure = runCatching { runBlocking { receipts.request(folioId, input, Intent()) } }.exceptionOrNull()
        val problem = failure as? ApiError.Problem ?: fail("o pedido devia ser recusado, deu: ${failure?.javaClass}")
        assertEquals(422, problem.status, "status da recusa")
        return assertNotNull(problem.code, "recusa sem código")
    }

    private fun openShift(connection: CoreConnection) {
        val cashier = checkNotNull(connection.cashierSource()) { "a conexão não tem caixa" }
        val point = runBlocking { cashier.cashPoints() }.firstOrNull { it.name == "Recepção" } ?: fail(NO_POINT)
        val shift = runBlocking { cashier.openShift(point.id.toString(), Money.parse("0.00"), Intent()) }
        println("$LIVE_TAG: turno ${shift.number} aberto com fundo zero")
    }

    private fun openReservationFolio(source: FolioSource): FolioResponse =
        runBlocking {
            val pager = CursorPager(OPEN_PAGE_SIZE) { cursor, limit -> source.openFolioPage(cursor, limit) }
            while (pager.hasMore) {
                pager.next().firstOrNull { it.owner.type == FolioOwnerDto.Type.RESERVATION }?.let {
                    return@runBlocking it
                }
            }
            fail(NO_FOLIO)
        }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
