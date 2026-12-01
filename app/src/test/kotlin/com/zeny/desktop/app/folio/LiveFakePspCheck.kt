package com.zeny.desktop.app.folio

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1")
private const val LIVE_TAG = "LiveFakePspCheck"
private const val OPEN_PAGE_SIZE = 50
private const val PIX_AMOUNT = "13.37"
private const val NO_FOLIO = "NEED_SEED: nenhuma conta aberta de reserva; rode o demo-seed"
private const val NO_POINT = "NEED_SEED: sem o ponto de caixa \"Recepção\" ativo; rode o demo-seed"

/**
 * Verificação ao vivo do provedor falso (M8 E01) contra o `zeny-front` recriado e semeado: (a) o `FAKE_PSP` está
 * configurado e ligado; (c) um Pix pedido pelo `ReceiptRequestsFacade` (o caminho da tela "Pedir Pix" da M7 E15)
 * fica `AWAITING_PAYMENT`, é aprovado pela ação do operador (`tools/server-env/fake-psp.sh aprovar pix <txid>`) e
 * chega a `RECORDED`, com o pagamento na conta. Os terminais (b) ficam na verificação do `demo-seed`: o `core` não
 * lê `GET /card-terminals`.
 *
 * O administrador faz a leitura (`ZENY_LIVE_ADMIN_*`) e a Recepcionista o pedido (`ZENY_LIVE_VIEWER_*`, deixa um
 * turno aberto se precisar abri-lo). Só contra endereço local: a ação aprova pelo mock do notebook. Pulada sem o
 * opt-in `ZENY_LIVE_PAYMENTS=1`; com ele, a falta de credencial **falha**. Credenciais só do ambiente, nunca
 * impressas; o copia e cola nunca é impresso. Comando, só num subshell: `(set -a; . <arquivo 600>; set +a;
 * ZENY_LIVE_PAYMENTS=1 ./gradlew :app:test --tests '*LiveFakePspCheck*' --rerun --max-workers=2)`
 */
class LiveFakePspCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_PAYMENTS") == "1", "sem ZENY_LIVE_PAYMENTS=1: verificação pulada")
        assumeTrue(
            runCatching { URI(url.value).host }.getOrNull() in LOCAL_HOSTS,
            "ZENY_LIVE_URL não é local (localhost/127.0.0.1): pulada, a ação do operador é a do notebook",
        )
    }

    @Test
    fun theFakeProviderIsConfiguredAndEnabled() {
        val connection =
            login(env("ZENY_LIVE_ADMIN_LOGIN"), env("ZENY_LIVE_ADMIN_PASSWORD"), env("ZENY_LIVE_ADMIN_NEW_PASSWORD"))
        try {
            val payments = assertNotNull(connection.paymentProvidersSource(), "a conexão não tem os pagamentos")
            val status = runBlocking { payments.status("FAKE_PSP") }
            assertTrue(status.configured, "o FAKE_PSP devia estar configurado")
            assertTrue(status.enabled, "o FAKE_PSP devia estar ligado")
            println("$LIVE_TAG: FAKE_PSP configurado e ligado (ambiente ${status.environment})")
        } finally {
            close(connection)
        }
    }

    @Test
    fun aPixRequestApprovedByTheOperatorActionIsRecordedOnTheAccount() {
        val connection = login(env("ZENY_LIVE_VIEWER_LOGIN"), env("ZENY_LIVE_VIEWER_PASSWORD"), null)
        try {
            val folios = checkNotNull(connection.folioSource()) { "a conexão não tem contas" }
            val payments = checkNotNull(connection.paymentSource()) { "a conexão não tem pagamentos" }
            val receipts = checkNotNull(connection.receiptRequestSource()) { "a conexão não tem pedidos Pix" }
            ensureShift(connection)
            val folioId = lastOpenReservationFolio(folios).id.toString()
            val paymentsBefore = runBlocking { payments.payments(folioId) }.map { it.id.toString() }.toSet()

            val requested =
                runBlocking { receipts.request(folioId, ReceiptRequestInput(Money.parse(PIX_AMOUNT)), Intent()) }
            val txid = assertNotNull(requested.pix, "o pedido não trouxe o Pix").txid
            assertEquals("AWAITING_PAYMENT", requested.status, "um Pix recém-pedido espera o pagamento")
            println("$LIVE_TAG: Pix pedido (${requested.status}); aprovando pela ação do operador")

            val startedAt = System.nanoTime()
            FakePspAction.decide("aprovar", "pix", txid)
            val recorded =
                FakePspAction.await(
                    "Pix $txid",
                    { runBlocking { receipts.get(folioId, requested.id) } },
                    { it.status == "RECORDED" },
                )
            val waited = (System.nanoTime() - startedAt) / NANOS_PER_SECOND
            println("$LIVE_TAG: Pix RECORDED ${waited}s depois da aprovação")

            val paymentId = assertNotNull(recorded.paymentId, "o pedido RECORDED devia trazer o pagamento")
            val onAccount = runBlocking { payments.payments(folioId) }.map { it.id.toString() }.toSet()
            assertTrue(paymentId in onAccount, "o pagamento $paymentId não apareceu na conta")
            assertEquals(paymentsBefore + paymentId, onAccount, "só o pagamento do Pix devia entrar na conta")
            println("$LIVE_TAG: o pagamento do Pix está na conta")
        } finally {
            close(connection)
        }
    }

    private fun ensureShift(connection: CoreConnection) {
        val cashier = checkNotNull(connection.cashierSource()) { "a conexão não tem caixa" }
        if (runBlocking { cashier.currentShift() } != null) return
        val point = runBlocking { cashier.cashPoints() }.firstOrNull { it.name == "Recepção" } ?: fail(NO_POINT)
        val shift = runBlocking { cashier.openShift(point.id.toString(), Money.parse("0.00"), Intent()) }
        println("$LIVE_TAG: turno ${shift.number} aberto com fundo zero")
    }

    /**
     * A **última** conta aberta de reserva: o pagamento do Pix fica nela, e não na primeira, que o `LivePaymentCheck`
     * e os outros usam e precisam com saldo positivo.
     */
    private fun lastOpenReservationFolio(source: FolioSource): FolioResponse =
        runBlocking {
            val pager = CursorPager(OPEN_PAGE_SIZE) { cursor, limit -> source.openFolioPage(cursor, limit) }
            var last: FolioResponse? = null
            while (pager.hasMore) {
                last = pager.next().lastOrNull { it.owner.type == FolioOwnerDto.Type.RESERVATION } ?: last
            }
            last ?: fail(NO_FOLIO)
        }

    /** Entra com a senha dada; se [changed] vier e a senha for provisória, troca por ela. */
    private fun login(
        login: String,
        password: String,
        changed: String?,
    ): CoreConnection {
        for (candidate in listOfNotNull(password, changed)) {
            val connection = CoreConnection(ZenyCore(url, MemorySettings()))
            runCatching { runBlocking { connection.login(login, candidate) } }
            val session = connection.state.value
            if (session is SessionState.Active && session.passwordChangeRequired && changed != null) {
                runBlocking { connection.changePassword(candidate, changed) }
            }
            if (connection.state.value is SessionState.Active) return connection
            connection.close()
        }
        fail("o login de $login foi recusado")
    }

    private fun close(connection: CoreConnection) {
        runCatching { runBlocking { connection.logout() } }
        connection.close()
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}

private const val NANOS_PER_SECOND = 1_000_000_000L
