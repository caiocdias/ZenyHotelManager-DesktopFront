package com.zeny.desktop.app.management

import com.zeny.desktop.app.folio.CardAuthorizationSource
import com.zeny.desktop.app.folio.FakePspAction
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.CardAuthorizationInput
import com.zeny.desktop.core.facade.PaymentProviderRequest
import com.zeny.desktop.core.facade.PaymentRequestStatus
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.model.FolioOwnerDto
import com.zeny.desktop.sdk.model.FolioResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1")
private const val LIVE_TAG = "LiveAuthorizationProviderRequestsCheck"
private const val TERMINAL = "RECEPCAO_01"
private const val START = "START_TERMINAL_AUTHORIZATION"
private const val OPEN_PAGE_SIZE = 50
private const val CEILING_SECONDS = 150L
private const val PAUSE_MILLIS = 3_000L
private const val MIN_CENTS = 20_000
private const val CENTS_RANGE = 60_000
private const val CENTS_PER_UNIT = 100
private const val NO_FOLIO = "NEED_SEED: nenhuma conta aberta de reserva; rode o demo-seed"

/**
 * Verificação ao vivo dos pedidos ao provedor das pré-autorizações (M8 E15) contra o `zeny-front` com o provedor
 * falso. A ação `falhar preautorizacao` arma duas falhas de uso único no mock; a Recepcionista (`ZENY_LIVE_VIEWER_*`)
 * pede duas cauções Smart POS, e os dois pedidos `START_TERMINAL_AUTHORIZATION` ficam `FAILED`. O administrador
 * (`ZENY_LIVE_ADMIN_*`, com `payments.integration.manage`) os vê pela fila da aba "Pré-autorizações", em pt-BR e com
 * as ações; "Reenviar" leva um a `PENDING`, "Encerrar" leva o outro a `DISMISSED`, e encerrar de novo dá a recusa
 * de transição em pt-BR na tela.
 *
 * **Grava na demonstração:** duas cauções na última conta aberta de reserva (a reenviada fica pendente no mock, a
 * encerrada fica pendente até vencer). Só contra endereço local: a ação arma o mock do notebook. Pulada sem o opt-in
 * `ZENY_LIVE_AUTH_REQUESTS=1`; com ele, a falta de credencial **falha**. O login do administrador **pode trocar a
 * senha dele** (a inicial, se pendente, passa a `ZENY_LIVE_ADMIN_NEW_PASSWORD`). Comando, só num subshell: `(set -a;
 * . <arquivo 600>; set +a; ZENY_LIVE_AUTH_REQUESTS=1 timeout 900 ./gradlew :app:test --tests
 * '*LiveAuthorizationProviderRequestsCheck*' --rerun)`
 */
class LiveAuthorizationProviderRequestsCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_AUTH_REQUESTS") == "1", "sem ZENY_LIVE_AUTH_REQUESTS=1: verificação pulada")
        assumeTrue(
            runCatching { URI(url.value).host }.getOrNull() in LOCAL_HOSTS,
            "ZENY_LIVE_URL não é local (localhost/127.0.0.1): pulada, a ação do operador é a do notebook",
        )
    }

    @Test
    fun aFailedAuthorizationRequestIsRetriedAndAnotherIsDismissed() {
        val admin = adminLogin()
        val reception = receptionLogin()
        try {
            val permissions = runBlocking { admin.me() }.permissions
            assertTrue(PAYMENTS_INTEGRATION_MANAGE in permissions, "o administrador devia ter a permissão")
            val payments = checkNotNull(admin.paymentProvidersSource()) { "a conexão não tem os pagamentos" }
            val before = failedStarts(payments).map { it.id }.toSet()

            repeat(2) {
                val (code, output) = FakePspAction.run("falhar", "preautorizacao")
                assertEquals(0, code, "a ação falhar preautorizacao devia sair com 0: $output")
                println("FakePspAction: ${output.lines().last { it.isNotBlank() }}")
            }
            requestTwoAuthorizations(reception)

            val fresh = awaitNewFailures(payments, before)
            fresh.forEach { assertEquals("VALIDATION", it.lastFailure, "a falha veio do 400 armado no mock") }
            val (toRetry, toDismiss) = fresh[0].id to fresh[1].id
            println("$LIVE_TAG: dois pedidos $START FAILED pela ação do mock")

            withState(payments, permissions) { state ->
                assertTheScreenShows(state, setOf(toRetry, toDismiss))

                val retried = runBlocking { payments.retryAuthorizationRequest(toRetry) }
                assertEquals("PENDING", retried.status, "Reenviar leva o pedido a PENDING")
                println("$LIVE_TAG: Reenviar levou um pedido a PENDING")
                val dismissed = runBlocking { payments.dismissAuthorizationRequest(toDismiss) }
                assertEquals("DISMISSED", dismissed.status, "Encerrar leva o pedido a DISMISSED")
                println("$LIVE_TAG: Encerrar levou o outro a DISMISSED")

                assertStaleDismissIsRefusedInPortuguese(state, toDismiss)
            }
        } finally {
            close(reception)
            close(admin)
        }
    }

    /** A aba lê a fila das pré-autorizações: os dois `FAILED` em pt-BR, com Reenviar e Encerrar. */
    private fun assertTheScreenShows(
        state: PaymentProviderRequestsState,
        ids: Set<String>,
    ) {
        state.chooseFilter(PaymentRequestStatus.FAILED)
        val rows = awaitRows(state) { rows -> ids.all { id -> rows.any { it.id == id } } }.filter { it.id in ids }
        rows.forEach {
            assertEquals("Pré-autorização no terminal", it.operation)
            assertEquals("Falhou", it.status)
            assertTrue(it.canAct, "Reenviar e Encerrar aparecem no FAILED")
        }
        println("$LIVE_TAG: a aba mostra os dois \"Pré-autorização no terminal\" \"Falhou\", com as ações")
    }

    /**
     * A tela com a linha ainda `FAILED` (outro operador a encerrou) encerra de novo: o servidor recusa com `409
     * PAYMENT_REQUEST_INVALID_TRANSITION`, a tela diz isso em pt-BR e relê a lista, já sem a linha.
     */
    private fun assertStaleDismissIsRefusedInPortuguese(
        state: PaymentProviderRequestsState,
        id: String,
    ) {
        state.dismiss(id)
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        while (state.notice == null && System.nanoTime() < end) Thread.sleep(PAUSE_MILLIS / 10)
        assertEquals(PaymentProvidersText.REQUEST_INVALID_TRANSITION, state.notice)
        awaitRows(state) { rows -> rows.none { it.id == id } }
        println("$LIVE_TAG: encerrar de novo pela tela deu a recusa de transição em pt-BR, e a lista foi relida")
    }

    private fun requestTwoAuthorizations(reception: CoreConnection) {
        val source: CardAuthorizationSource =
            checkNotNull(reception.cardAuthorizationSource()) { "a conexão não tem cauções" }
        val folioId = lastReservationFolio(reception)
        repeat(2) {
            val amount = randomAmount()
            val requested =
                runBlocking {
                    source.requestSmartPos(folioId, CardAuthorizationInput(Money.parse(amount), TERMINAL), Intent())
                }
            println("$LIVE_TAG: caução de $amount pedida (${requested.status})")
        }
    }

    private fun awaitNewFailures(
        payments: PaymentProvidersSource,
        before: Set<String>,
    ): List<PaymentProviderRequest> {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var fresh = emptyList<PaymentProviderRequest>()
        while (System.nanoTime() < end) {
            fresh = failedStarts(payments).filter { it.id !in before }
            if (fresh.size >= 2) return fresh
            Thread.sleep(PAUSE_MILLIS)
        }
        fail("os pedidos $START não ficaram FAILED em ${CEILING_SECONDS}s (novos: ${fresh.size})")
    }

    /** Todos os `FAILED` de início da order, lendo todas as páginas pelo cursor. */
    private fun failedStarts(payments: PaymentProvidersSource): List<PaymentProviderRequest> =
        runBlocking {
            val all = mutableListOf<PaymentProviderRequest>()
            var cursor: String? = null
            do {
                val page = payments.authorizationRequests(PaymentRequestStatus.FAILED, cursor)
                all += page.items
                cursor = page.nextCursor
            } while (cursor != null)
            all.filter { it.operation == START }
        }

    private fun <T> withState(
        payments: PaymentProvidersSource,
        permissions: Set<String>,
        body: (PaymentProviderRequestsState) -> T,
    ): T {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val state =
            PaymentProviderRequestsState(payments, scope, permissions, ProviderRequestQueue.CARD_AUTHORIZATIONS)
        try {
            return body(state)
        } finally {
            state.close()
            scope.cancel()
        }
    }

    /** Lê as páginas da tela até [done] (com "Carregar mais"), no teto de [CEILING_SECONDS] s. */
    private fun awaitRows(
        state: PaymentProviderRequestsState,
        done: (List<PaymentRequestRow>) -> Boolean,
    ): List<PaymentRequestRow> {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        while (System.nanoTime() < end) {
            if (!state.loading) {
                state.error?.let { fail("a tela não leu os pedidos: $it") }
                if (done(state.rows)) return state.rows
                if (state.hasMore) state.loadMore() else state.refresh()
            }
            Thread.sleep(PAUSE_MILLIS)
        }
        fail("a tela não mostrou os pedidos em ${CEILING_SECONDS}s")
    }

    private fun lastReservationFolio(connection: CoreConnection): String {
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

    private fun randomAmount(): String {
        val cents = MIN_CENTS + Random.nextInt(CENTS_RANGE)
        return "${cents / CENTS_PER_UNIT}.${(cents % CENTS_PER_UNIT).toString().padStart(2, '0')}"
    }

    private fun receptionLogin(): CoreConnection {
        val connection = CoreConnection(ZenyCore(url, MemorySettings()))
        runCatching {
            runBlocking { connection.login(env("ZENY_LIVE_VIEWER_LOGIN"), env("ZENY_LIVE_VIEWER_PASSWORD")) }
        }
        if (connection.state.value is SessionState.Active) return connection
        connection.close()
        fail("o login da Recepcionista foi recusado")
    }

    /** Entra com a senha inicial (trocando-a se pendente) ou, se recusada (ambiente já usado), com a nova. */
    private fun adminLogin(): CoreConnection {
        val login = env("ZENY_LIVE_ADMIN_LOGIN")
        val initial = env("ZENY_LIVE_ADMIN_PASSWORD")
        val changed = env("ZENY_LIVE_ADMIN_NEW_PASSWORD")
        for (password in listOf(initial, changed)) {
            val candidate = CoreConnection(ZenyCore(url, MemorySettings()))
            runCatching { runBlocking { candidate.login(login, password) } }
            val session = candidate.state.value
            if (session is SessionState.Active && session.passwordChangeRequired) {
                runBlocking { candidate.changePassword(password, changed) }
            }
            if (candidate.state.value is SessionState.Active) return candidate
            candidate.close()
        }
        fail("o login do administrador foi recusado")
    }

    private fun close(connection: CoreConnection) {
        runCatching { runBlocking { connection.logout() } }
        connection.close()
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
