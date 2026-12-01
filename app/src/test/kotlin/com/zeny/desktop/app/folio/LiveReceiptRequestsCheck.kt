package com.zeny.desktop.app.folio

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ReceiptRequest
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
import kotlin.test.assertTrue
import kotlin.test.fail

private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1")
private const val LIVE_TAG = "LiveReceiptRequestsCheck"
private const val OPEN_PAGE_SIZE = 50
private const val SHIFT_REQUIRED = "CASHIER_SHIFT_REQUIRED"
private const val NO_FOLIO = "NEED_SEED: nenhuma conta aberta de reserva; rode o demo-seed"
private const val NO_POINT = "NEED_SEED: sem o ponto de caixa \"Recepção\" ativo; rode o demo-seed"

/**
 * Verificação ao vivo do pedido de Pix (M7 E15, acertada ao provedor ligado na M8 E01) contra o `zeny-front` semeado,
 * onde o `FAKE_PSP` é o provedor Pix, com a Recepcionista, pela conexão real: numa conta aberta de reserva,
 * `requestReceipt` é aceito (`AWAITING_PAYMENT`, com o Pix), o saldo e os pagamentos da conta não mudam enquanto ele
 * não é pago e a lista de pedidos ganha o pedido. No fim o check recusa a cobrança pela ação do operador, para não
 * deixar um Pix pendente na demo. Sem turno aberto, o servidor recusa pelo turno (`CASHIER_SHIFT_REQUIRED`): o check
 * abre um no ponto "Recepção" (fundo zero) e repete. A recusa sem provedor ligado (`PAYMENT_PIX_NOT_CONFIGURED`)
 * fica nos testes de unidade do `core` e do `app`. O copia e cola nunca é impresso.
 *
 * Usa a Recepcionista (`ZENY_LIVE_VIEWER_LOGIN` e `ZENY_LIVE_VIEWER_PASSWORD`, o padrão do `LiveCashierCheck`) e
 * deixa um turno aberto no `zeny-front` quando precisa abri-lo. Cria uma cobrança no provedor: por isso só roda
 * contra endereço local (`localhost` ou `127.0.0.1`) e pula com mensagem nos outros.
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
    fun aPixRequestIsAcceptedAndTheAccountDoesNotChangeUntilItIsPaid() {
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
            var outcome = attempt(receipts, folioId, input)
            if (outcome.refusal == SHIFT_REQUIRED) {
                println("$LIVE_TAG: sem turno, a recusa do turno veio ANTES do pedido; abrindo turno e repetindo")
                openShift(connection)
                outcome = attempt(receipts, folioId, input)
            }
            val requested = outcome.request ?: fail("o pedido devia ser aceito, foi recusado: ${outcome.refusal}")
            println("$LIVE_TAG: requestReceipt aceito (${requested.status}, ${requested.method})")
            try {
                assertEquals("AWAITING_PAYMENT", requested.status, "um Pix recém-pedido espera o pagamento")
                assertNotNull(requested.pix, "o pedido não trouxe o Pix")
                assertEquals(balanceBefore, runBlocking { folios.folio(folioId) }.balance, "o saldo mudou")
                assertEquals(
                    paymentsBefore,
                    runBlocking { payments.payments(folioId) }.map { it.id }.toSet(),
                    "pagamentos",
                )
                val listed = runBlocking { receipts.page(folioId, null, null) }.items
                assertEquals(requestsBefore + 1, listed.size, "a lista devia ganhar o pedido")
                assertTrue(listed.any { it.id == requested.id }, "o pedido não está na lista")
                println(
                    "$LIVE_TAG: saldo e pagamentos iguais; lista de $requestsBefore para ${listed.size}",
                )
            } catch (failure: Throwable) {
                // A falha original é a que vale: se a limpeza também falhar, ela vai junto como suprimida.
                runCatching { refuse(requested) }.exceptionOrNull()?.let(failure::addSuppressed)
                throw failure
            }
            refuse(requested)
        } finally {
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    /** Recusa a cobrança pela ação do operador, para não deixar um Pix pendente na demonstração. */
    private fun refuse(request: ReceiptRequest) {
        val txid = request.pix?.txid ?: fail("sem txid para recusar")
        FakePspAction.decide("recusar", "pix", txid)
    }

    private class Attempt(
        val request: ReceiptRequest?,
        val refusal: String?,
    )

    /** O pedido aceito, ou o código da recusa 422; qualquer outra falha falha o check. */
    private fun attempt(
        receipts: ReceiptRequestSource,
        folioId: String,
        input: ReceiptRequestInput,
    ): Attempt {
        val result = runCatching { runBlocking { receipts.request(folioId, input, Intent()) } }
        result.getOrNull()?.let { return Attempt(it, null) }
        val problem =
            result.exceptionOrNull() as? ApiError.Problem
                ?: fail("falha inesperada: ${result.exceptionOrNull()?.javaClass}")
        assertEquals(422, problem.status, "status da recusa")
        return Attempt(null, assertNotNull(problem.code, "recusa sem código"))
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
