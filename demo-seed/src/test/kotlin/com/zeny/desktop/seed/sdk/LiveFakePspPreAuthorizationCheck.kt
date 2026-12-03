package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.RawSdkAccess
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.sdk.model.CaptureCardAuthorizationRequest
import com.zeny.desktop.sdk.model.CardAuthorizationRequestResponse
import com.zeny.desktop.sdk.model.CardRequest
import com.zeny.desktop.sdk.model.FolioOwnerDto
import com.zeny.desktop.sdk.model.ListCardAuthorizationProviderRequestsParamStatus
import com.zeny.desktop.sdk.model.ListPaymentProviderRequestsParamStatus
import com.zeny.desktop.sdk.model.ReceiptRequestResponse
import com.zeny.desktop.sdk.model.RequestCardAuthorizationRequest
import com.zeny.desktop.seed.cli.ParseResult
import com.zeny.desktop.seed.cli.SeedArgs
import com.zeny.desktop.seed.cli.SeedConfig
import com.zeny.desktop.seed.people.AdminSignIn
import com.zeny.desktop.seed.people.SignIn
import com.zeny.desktop.seed.people.shutDown
import de.quati.kotlin.util.Option
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

private const val TAG = "LiveFakePspPreAuthorizationCheck"
private const val RECEPTIONIST = "recepcao"
private const val ACTION_SCRIPT = "tools/server-env/fake-psp.sh"
private const val ACTION_TIMEOUT_SECONDS = 120L
private const val OPEN_PAGE_SIZE = 50
private const val PROVIDER_PAGE_SIZE = 100
private const val MAX_PROVIDER_PAGES = 20
private const val TERMINAL = "RECEPCAO_01"
private const val MIN_CENTS = 8_000
private const val CENTS_RANGE = 4_000
private const val CAPTURE_PERCENT = 60
private val DECISION_PREFIXES = listOf("Pré-autorização", "Captura", "Liberação")

/** O maior intervalo dos jobs de pagamento do `zeny-front` (override: `PT10S`) mais 60 s: o teto de toda espera. */
private const val CEILING_SECONDS = 90L
private val PAUSE = 3.seconds
private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1")

/**
 * Verificação ao vivo da pré-autorização Smart POS com o provedor falso (M8 E09) contra o `zeny-front` recriado e
 * semeado, pela API (`SeedCore.apis`, como a Recepcionista): três cauções `POST …/card-authorization-requests` com
 * `SMART_POS`. A primeira é aprovada pela ação (`tools/server-env/fake-psp.sh aprovar preautorizacao <id>`) e fica
 * `AUTHORIZED`; a captura parcial dela é decidida pela ação (`aprovar captura <id>`) e leva a `CAPTURED`, com capturado
 * mais liberado igual ao pré-autorizado e o pagamento do capturado `RECORDED` na conta. A segunda é recusada e fica
 * `DECLINED`. A terceira é aprovada e liberada pela API, e fica `RELEASED`. Por fim, a fila
 * `GET /card-authorization-provider-requests` (como o Administrador) não tem pedido `FAILED` das três cauções (a rota
 * ausente do mock leva o pedido a `FAILED`).
 *
 * Só roda com `ZENY_SEED_SERVER` (local), `ZENY_LIVE_PAYMENTS=1` e as senhas `ZENY_SEED_*` no ambiente (sem o opt-in,
 * pula); credenciais nunca impressas. Toda espera tem teto de ${CEILING_SECONDS}s e falha com a última situação lida.
 * Deixa um turno aberto na Recepção quando precisa abri-lo. Comando, só num subshell:
 * `(set -a; . <arquivo 600>; set +a; ZENY_LIVE_PAYMENTS=1 ./gradlew :demo-seed:test
 * --tests '*LiveFakePspPreAuthorizationCheck*' --rerun)`
 */
@OptIn(RawSdkAccess::class)
class LiveFakePspPreAuthorizationCheck {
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
    fun preAuthorizationsAreAuthorizedDeclinedCapturedAndReleasedWithoutFailedProviderRequests() {
        val config = config()
        runBlocking {
            val ids = mutableListOf<Uuid>()
            val intents = mutableListOf<Uuid>()
            val session = SdkSessionFactory(config.server).open()
            try {
                assertEquals(SignIn.Active, session.signIn(RECEPTIONIST, config.receptionistPassword))
                val seed = session.seed
                val folio = prepare(seed)

                val capturedId = authorize(seed, folio, "aprovar").also { ids += it }
                val declinedId = authorize(seed, folio, "recusar").also { ids += it }
                val releasedId = authorize(seed, folio, "aprovar").also { ids += it }

                val (captured, captureAmount, captureReceipt) = capture(seed, folio, capturedId)
                intents += captureReceipt
                println(
                    "$TAG: captura ${captured.status}: capturado ${captured.capturedAmount}, " +
                        "liberado ${captured.releasedAmount}, pré-autorizado ${captured.amount}",
                )
                assertEquals(
                    BigDecimal(captureAmount),
                    BigDecimal(captured.capturedAmount),
                    "o capturado devia ser o valor pedido na captura",
                )
                assertTrue(
                    BigDecimal(captured.releasedAmount) > BigDecimal.ZERO,
                    "a captura parcial devia liberar a sobra",
                )
                assertEquals(
                    BigDecimal(captured.amount),
                    BigDecimal(captured.capturedAmount) + BigDecimal(captured.releasedAmount),
                    "capturado + liberado devia somar o pré-autorizado",
                )
                val declined = read(seed, folio, declinedId)
                assertEquals("DECLINED", declined.status, "a recusada devia ficar DECLINED")

                seed.executor
                    .execute(Intent()) {
                        seed.apis.billing.releaseCardAuthorization(
                            folio,
                            releasedId,
                            it.requireIdempotencyKey(),
                            it.headers,
                        )
                    }
                val releasedAmount = read(seed, folio, releasedId).amount
                val releaseId = awaitListed("LIB", releasedAmount)
                action("aprovar", "liberacao", releaseId)
                val released = await(seed, folio, releasedId, "liberação") { it.status == "RELEASED" }
                println("$TAG: liberação ${released.status}: liberado ${released.releasedAmount} de ${released.amount}")
            } finally {
                session.shutDown()
            }
            assertNoFailedProviderRequests(config, ids, intents)
        }
    }

    /** Pede a caução Smart POS, a ação decide ([verb]) a order dela e espera o `AUTHORIZED` ou o `DECLINED`. */
    private suspend fun authorize(
        seed: SeedCore,
        folio: Uuid,
        verb: String,
    ): Uuid {
        val amount = randomAmount()
        val body =
            RequestCardAuthorizationRequest(
                amount = amount,
                card = CardRequest(CardRequest.Mode.SMART_POS, Option.Some(TERMINAL)),
            )
        val requested =
            seed.executor
                .execute(Intent()) {
                    seed.apis.billing.requestCardAuthorization(folio, it.requireIdempotencyKey(), body, it.headers)
                }.value
        println("$TAG: caução $amount pedida (${requested.status})")
        val orderId = awaitListed("ORD", amount)
        action(verb, "preautorizacao", orderId)
        val wanted = if (verb == "aprovar") "AUTHORIZED" else "DECLINED"
        val decided = await(seed, folio, requested.id, "caução $verb") { it.status == wanted }
        println("$TAG: caução ${decided.status} depois de $verb")
        return requested.id
    }

    /** Captura parcial (60%) da caução aprovada, decidida pela ação, e espera o `CAPTURED` e o pagamento `RECORDED`. */
    private suspend fun capture(
        seed: SeedCore,
        folio: Uuid,
        id: Uuid,
    ): Triple<CardAuthorizationRequestResponse, String, Uuid> {
        val authorized = read(seed, folio, id)
        val amount =
            BigDecimal(authorized.amount)
                .multiply(BigDecimal(CAPTURE_PERCENT))
                .divide(BigDecimal(100), 2, RoundingMode.DOWN)
                .toPlainString()
        val receipt =
            seed.executor
                .execute(Intent()) {
                    seed.apis.billing.captureCardAuthorization(
                        folio,
                        id,
                        it.requireIdempotencyKey(),
                        CaptureCardAuthorizationRequest(amount),
                        it.headers,
                    )
                }.value
        println("$TAG: captura de $amount pedida (pedido de recebimento ${receipt.status})")
        val captureId = awaitListed("CAP", amount)
        action("aprovar", "captura", captureId)
        val done = await(seed, folio, id, "captura") { it.status == "CAPTURED" }
        val receiptId = (done.captureReceiptRequestId as? Option.Some)?.value ?: receipt.id
        val recorded = awaitRecorded(seed, folio, receiptId)
        assertTrue((recorded.paymentId as? Option.Some)?.value != null, "o pedido RECORDED devia trazer o pagamento")
        println("$TAG: pagamento do capturado ${recorded.status} na conta")
        return Triple(done, amount, receiptId)
    }

    private suspend fun read(
        seed: SeedCore,
        folio: Uuid,
        id: Uuid,
    ): CardAuthorizationRequestResponse =
        seed.executor.execute { seed.apis.billing.getCardAuthorizationRequest(folio, id, it.headers) }.value

    private suspend fun await(
        seed: SeedCore,
        folio: Uuid,
        id: Uuid,
        what: String,
        done: (CardAuthorizationRequestResponse) -> Boolean,
    ): CardAuthorizationRequestResponse {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var last = read(seed, folio, id)
        while (!done(last)) {
            if (System.nanoTime() >= end) {
                fail(
                    "$what: sem a situação final em ${CEILING_SECONDS}s; " +
                        "última: ${last.status} / ${last.requestStatus}",
                )
            }
            delay(PAUSE)
            last = read(seed, folio, id)
        }
        return last
    }

    /** O pedido de recebimento da captura até `RECORDED` (o pagamento na conta), ou falha com a última situação. */
    private suspend fun awaitRecorded(
        seed: SeedCore,
        folio: Uuid,
        id: Uuid,
    ): ReceiptRequestResponse {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var last = seed.executor.execute { seed.apis.billing.getReceiptRequest(folio, id, it.headers) }.value
        while (last.status != "RECORDED") {
            if (System.nanoTime() >=
                end
            ) {
                fail("pagamento do capturado: sem RECORDED em ${CEILING_SECONDS}s; última: ${last.status}")
            }
            delay(PAUSE)
            last = seed.executor.execute { seed.apis.billing.getReceiptRequest(folio, id, it.headers) }.value
        }
        return last
    }

    /** Sem pedido `FAILED` das cauções acima na fila do provedor (como o Administrador): a rota ausente o causaria. */
    private suspend fun assertNoFailedProviderRequests(
        config: SeedConfig,
        authorizations: List<Uuid>,
        intents: List<Uuid>,
    ) {
        val admin = AdminSignIn(SdkSessionFactory(config.server)).open(config)
        try {
            var cursor: String? = null
            var failed = 0
            var pages = 0
            do {
                val page =
                    admin.seed.executor
                        .execute {
                            admin.seed.apis.payments.listCardAuthorizationProviderRequests(
                                ListCardAuthorizationProviderRequestsParamStatus.FAILED,
                                cursor,
                                PROVIDER_PAGE_SIZE,
                                it.headers,
                            )
                        }.value
                val ours = page.items.filter { it.authorizationId in authorizations }
                failed += ours.size
                assertTrue(
                    ours.isEmpty(),
                    "pedidos FAILED ao provedor das cauções: ${ours.map { "${it.operation}: ${it.lastFailure}" }}",
                )
                cursor = (page.nextCursor as? Option.Some)?.value
                pages++
            } while (cursor != null && pages < MAX_PROVIDER_PAGES)
            println("$TAG: fila do provedor sem pedido FAILED das ${authorizations.size} cauções ($failed encontrados)")
            // A captura é uma intenção de recebimento: o pedido dela (`CAPTURE_TERMINAL_AUTHORIZATION`) não está na
            // fila das cauções, e sim na dos pedidos ao provedor (dono: a intenção).
            var intentFailed = 0
            cursor = null
            pages = 0
            do {
                val page =
                    admin.seed.executor
                        .execute {
                            admin.seed.apis.payments.listPaymentProviderRequests(
                                ListPaymentProviderRequestsParamStatus.FAILED,
                                cursor,
                                PROVIDER_PAGE_SIZE,
                                it.headers,
                            )
                        }.value
                val ours = page.items.filter { it.intentId in intents }
                intentFailed += ours.size
                assertTrue(
                    ours.isEmpty(),
                    "pedidos FAILED das intenções de captura: ${ours.map { "${it.operation}: ${it.lastFailure}" }}",
                )
                cursor = (page.nextCursor as? Option.Some)?.value
                pages++
            } while (cursor != null && pages < MAX_PROVIDER_PAGES)
            println("$TAG: sem pedido FAILED das ${intents.size} intenções de captura ($intentFailed encontrados)")
        } finally {
            admin.shutDown()
        }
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
        println("$TAG: ${output.lines().first { DECISION_PREFIXES.any(it::startsWith) }}")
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
