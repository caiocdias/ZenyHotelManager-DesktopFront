package com.zeny.desktop.app.notifications

import com.zeny.desktop.app.cashier.CashierSource
import com.zeny.desktop.app.cashier.CashierState
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.CashCount
import com.zeny.desktop.core.facade.PaymentMethod
import com.zeny.desktop.core.facade.PreferenceChange
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.sdk.model.CashierShiftReportResponse
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.TimeSource

private const val LOAD_TIMEOUT_MILLIS = 30_000L
private const val SETTLE_TIMEOUT_MILLIS = 10_000L
private const val POLL_MILLIS = 20L
private const val LIMIT_MILLIS = 2_000L
private const val OPENING_FLOAT = "100,00"

/**
 * Verificação ao vivo das notificações (M6 E05), com sessões reais sobre o `CoreConnection` e os estados reais numa
 * thread só, como na UI:
 *
 * 1. a Recepcionista (`ZENY_LIVE_VIEWER_*`) abre um turno de caixa pelo `CashierState` real e o fecha com o dinheiro
 *    declarado zero (diferença do fundo); o `NotificationsState` real do administrador (`ZENY_LIVE_ADMIN_LOGIN` com
 *    `ZENY_LIVE_ADMIN_NEW_PASSWORD` ou `ZENY_LIVE_ADMIN_PASSWORD`; tem `billing.shifts.review`) mostra o contador
 *    subir em até 2 s depois da resposta do fechamento, sem recarregar (critério 1, pela
 *    `billing.cashier-shift-difference`); em seguida, "Marcar todas como lidas" zera o contador relido (critério 2);
 * 2. as preferências gravadas pelo diálogo reaparecem ao reabrir, e a verificação as devolve ao que eram (critério 3).
 *
 * Se a Recepcionista já tiver turno aberto, a verificação **falha** sem fechá-lo (o turno é dela, não da verificação).
 * Escreve na demo: abre e fecha um turno novo da Recepcionista e marca como lidas as notificações do administrador.
 *
 * Pulada sem o opt-in `ZENY_LIVE_HOUSEKEEPING=1`; o turno de caixa (critérios 1 e 2) pede também o opt-in das
 * escritas no caixa, `ZENY_LIVE_CASHIER=1`. Com eles, a falta de credencial **falha**. A senha do administrador é
 * tentada primeiro a nova (`ZENY_LIVE_ADMIN_NEW_PASSWORD`). Se a verificação falhar antes do fechamento, a saída avisa
 * qual turno pode ter ficado aberto (ela não o fecha à força). Credenciais só do ambiente, nunca impressas; na saída,
 * só números de turno, tipos e contadores (título e corpo nunca). Comando, só num subshell:
 * `(set -a; . <arquivo>; set +a; ZENY_LIVE_HOUSEKEEPING=1 ZENY_LIVE_CASHIER=1 ./gradlew :app:test --tests
 * '*LiveNotificationsCheck' --rerun)`
 */
class LiveNotificationsCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    /** A porta real do caixa, anotando quando chegou a resposta do fechamento (o relógio do critério 1). */
    private class TimedCashier(
        private val real: CashierSource,
    ) : CashierSource by real {
        @Volatile var closedAt: TimeSource.Monotonic.ValueTimeMark? = null

        override suspend fun closeShift(
            shiftId: String,
            counts: List<CashCount>,
            intent: Intent,
        ): CashierShiftReportResponse =
            real.closeShift(shiftId, counts, intent).also { closedAt = TimeSource.Monotonic.markNow() }
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_HOUSEKEEPING") == "1", "sem ZENY_LIVE_HOUSEKEEPING=1: verificação pulada")
    }

    @Test
    fun shiftClosedWithDifferenceRaisesTheReviewerCountWithinTwoSecondsAndReadAllZeroesIt() {
        // Abre e fecha um turno de caixa com diferença (não se desfaz): só com o opt-in das escritas no caixa.
        assumeTrue(System.getenv("ZENY_LIVE_CASHIER") == "1", "sem ZENY_LIVE_CASHIER=1: turno de caixa pulado")
        withSession("o administrador", "ZENY_LIVE_ADMIN_LOGIN", ADMIN_PASSWORDS) { admin ->
            val adminPermissions = runBlocking { admin.me().permissions }
            assertTrue(SHIFTS_REVIEW in adminPermissions, "o administrador não tem $SHIFTS_REVIEW")
            val bell = assertNotNull(admin.notificationsSource(), "o CoreConnection não oferece as notificações")
            val difference = runBlocking { bell.preferences() }.first { it.type == CASHIER_DIFFERENCE }
            assertTrue(difference.inApp, "o administrador desligou \"No painel\" de $CASHIER_DIFFERENCE")
            withSession("a Recepcionista", "ZENY_LIVE_VIEWER_LOGIN", listOf("ZENY_LIVE_VIEWER_PASSWORD")) { desk ->
                val deskPermissions = runBlocking { desk.me().permissions }
                val cashier = TimedCashier(assertNotNull(desk.cashierSource(), "a conexão não tem caixa"))
                withUi { ui, scope ->
                    val state = runBlocking(ui) { NotificationsState(bell, scope) }
                    val shift = runBlocking(ui) { CashierState(cashier, scope, deskPermissions) {} }
                    try {
                        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { state.count != null }
                        closeWithDifference(ui, state, shift, cashier)
                        readAllZeroes(ui, state, bell)
                    } finally {
                        runBlocking(ui) {
                            state.close()
                            shift.close()
                        }
                    }
                }
            }
        }
    }

    /**
     * Abre o turno da Recepcionista (falha se ela já tiver um), fecha com o dinheiro zero e espera o contador do
     * administrador passar do valor assentado de antes, medindo da resposta do fechamento.
     */
    private fun closeWithDifference(
        ui: CoroutineDispatcher,
        state: NotificationsState,
        shift: CashierState,
        cashier: TimedCashier,
    ) {
        runBlocking(ui) { shift.start() }
        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { !shift.loading && (shift.shift != null || shift.showsOpenForm) }
        runBlocking(ui) { shift.shift }?.let {
            fail(
                "a Recepcionista já tem o turno ${it.number} aberto: feche-o pela tela e repita " +
                    "(a verificação não o fecha)",
            )
        }
        val point = runBlocking(ui) { shift.cashPoints.firstOrNull() } ?: fail("sem ponto de caixa ativo")
        val (number, before, closedAt) =
            warningIfLeftOpen(ui, shift, cashier) { opened ->
                openAndClose(ui, state, shift, cashier, point.id, opened)
            }
        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { (state.count ?: -1) > before }
        val elapsed = closedAt.elapsedNow().inWholeMilliseconds
        val after = runBlocking(ui) { state.count }
        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { shift.report != null }
        assertEquals(true, runBlocking(ui) { shift.report?.hasDifference }, "o fechamento não teve diferença")
        println("LiveNotificationsCheck: turno $number fechado com diferença; contador do admin $before -> $after")
        println("LiveNotificationsCheck: o contador subiu em até $elapsed ms depois da resposta do fechamento")
        assertTrue(elapsed <= LIMIT_MILLIS, "o contador levou $elapsed ms (limite $LIMIT_MILLIS ms)")
    }

    /** O turno aberto e fechado pela verificação: o número, o contador assentado antes e a resposta do fechamento. */
    private data class Closed(
        val number: String,
        val countBefore: Int,
        val closedAt: TimeSource.Monotonic.ValueTimeMark,
    )

    /**
     * Roda [block] (abrir e fechar); se ele falhar antes da resposta do fechamento, avisa na saída que o turno da
     * Recepcionista pode ter ficado aberto (a rodada seguinte falharia por isso). Não fecha à força: geraria outra
     * diferença.
     */
    private fun warningIfLeftOpen(
        ui: CoroutineDispatcher,
        shift: CashierState,
        cashier: TimedCashier,
        block: (MutableList<String>) -> Closed,
    ): Closed {
        val opened = mutableListOf<String>()
        try {
            return block(opened)
        } catch (
            @Suppress("TooGenericExceptionCaught") failure: Throwable,
        ) {
            if (cashier.closedAt == null) {
                val number =
                    opened.firstOrNull() ?: runCatching { runBlocking(ui) { shift.shift?.number } }.getOrNull()
                println(
                    "LiveNotificationsCheck: ATENÇÃO: a verificação falhou antes do fechamento; o turno " +
                        "${number ?: "(número desconhecido)"} da Recepcionista pode ter ficado aberto. Confira e " +
                        "feche-o pela tela antes de repetir (a verificação não o fecha à força).",
                )
            }
            throw failure
        }
    }

    /** Abre o turno no ponto [pointId] (anota o número em [opened]) e o fecha com o dinheiro declarado zero. */
    @Suppress("LongParameterList") // os dois estados, a porta, o ponto e o registro do turno aberto
    private fun openAndClose(
        ui: CoroutineDispatcher,
        state: NotificationsState,
        shift: CashierState,
        cashier: TimedCashier,
        pointId: String,
        opened: MutableList<String>,
    ): Closed {
        runBlocking(ui) {
            shift.cashPointId = pointId
            shift.openingFloat = OPENING_FLOAT
            shift.open()
        }
        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { !shift.busy && (shift.shift != null || shift.message != null) }
        val number = assertNotNull(runBlocking(ui) { shift.shift }, "abrir o turno falhou: ${shift.message}").number
        opened += number
        println("LiveNotificationsCheck: turno $number aberto pela Recepcionista")

        val before = settledCount(ui, state)
        val form =
            assertNotNull(
                runBlocking(ui) {
                    shift.startClose()
                    shift.closing
                },
                "o fechamento não abriu",
            )
        runBlocking(ui) {
            form.setCount(PaymentMethod.CASH, "0,00")
            form.confirm()
        }
        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { cashier.closedAt != null || (!form.busy && form.message != null) }
        val closedAt = assertNotNull(cashier.closedAt, "o fechamento falhou: ${form.message}")
        return Closed(number, before, closedAt)
    }

    /** "Marcar todas como lidas" pelo estado: com não lidas antes, o contador relido é zero, e o servidor confirma. */
    private fun readAllZeroes(
        ui: CoroutineDispatcher,
        state: NotificationsState,
        source: NotificationsSource,
    ) {
        val before = settledCount(ui, state)
        assertTrue(before > 0, "sem não lidas antes de \"marcar todas\": o critério 2 não fica provado")
        runBlocking(ui) { state.openPanel() }
        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { !state.loading && state.rows.isNotEmpty() }
        val newest = runBlocking(ui) { state.rows.first() }
        assertEquals(CASHIER_DIFFERENCE, newest.notification.type, "a mais nova não é a da diferença de caixa")
        assertTrue(newest.unread, "a da diferença de caixa já chegou lida")
        println("LiveNotificationsCheck: a mais nova do painel é ${newest.notification.type} (\"${newest.typeLabel}\")")
        runBlocking(ui) { state.readAll() }
        awaitOn(ui, SETTLE_TIMEOUT_MILLIS) { !state.busy && state.count == 0 }
        assertNull(runBlocking(ui) { state.message }, "\"marcar todas\" avisou: ${state.message}")
        assertEquals(0, runBlocking { source.unreadCount() }, "o servidor ainda tem não lidas")
        assertTrue(runBlocking(ui) { state.rows.none { it.unread } }, "o painel ainda mostra \"Nova\"")
        assertNull(runBlocking(ui) { state.badge }, "o sino ainda mostra número")
        println("LiveNotificationsCheck: \"marcar todas\": $before -> 0 (relido)")
    }

    @Test
    fun savedPreferencesComeBackOnReopen() {
        withSession("a Recepcionista", "ZENY_LIVE_VIEWER_LOGIN", listOf("ZENY_LIVE_VIEWER_PASSWORD")) { desk ->
            val source = assertNotNull(desk.notificationsSource(), "o CoreConnection não oferece as notificações")
            withUi { ui, scope ->
                val state = runBlocking(ui) { NotificationPreferencesState(source, scope) }
                val original = runBlocking { source.preferences() }
                val index = original.indexOfFirst { !it.mandatory }
                assertTrue(index >= 0, "nenhum tipo opcional no catálogo")
                val row = original[index]
                println("LiveNotificationsCheck: preferência ${row.type}: painel ${row.inApp}, push ${row.push}")
                try {
                    open(ui, state)
                    // Liga o painel, se desligado; senão inverte o push.
                    runBlocking(ui) {
                        if (!row.inApp) state.setInApp(index, true) else state.setPush(index, !row.push)
                    }
                    val wanted = runBlocking(ui) { state.rows[index].inApp to state.rows[index].push }
                    assertTrue(wanted != (row.inApp to row.push), "a mudança não pegou no diálogo")
                    runBlocking(ui) { state.save() }
                    awaitOn(ui, SETTLE_TIMEOUT_MILLIS) { !state.saving }
                    assertNull(runBlocking(ui) { state.message }, "a gravação avisou: ${state.message}")
                    assertTrue(!runBlocking(ui) { state.visible }, "o diálogo não fechou ao gravar")
                    open(ui, state)
                    val reopened = runBlocking(ui) { state.rows[index] }
                    assertEquals(row.type, reopened.type)
                    assertEquals(wanted, reopened.inApp to reopened.push, "ao reabrir, o diálogo não mostra o gravado")
                    assertEquals(
                        wanted,
                        runBlocking { source.preferences() }[index].let { it.inApp to it.push },
                        "o servidor não tem o gravado",
                    )
                    println("LiveNotificationsCheck: reaberto com painel ${wanted.first}, push ${wanted.second}")
                    runBlocking(ui) { state.cancel() }
                } finally {
                    runBlocking(ui) { state.close() }
                    val back =
                        runBlocking {
                            source.updatePreferences(listOf(PreferenceChange(row.type, row.inApp, row.push)))
                        }
                    val restored = back.first { it.type == row.type }
                    check(restored.inApp == row.inApp && restored.push == row.push) {
                        "a preferência ${row.type} não voltou ao que era"
                    }
                    println("LiveNotificationsCheck: preferência ${row.type} devolvida")
                }
            }
        }
    }

    private fun open(
        ui: CoroutineDispatcher,
        state: NotificationPreferencesState,
    ) {
        runBlocking(ui) { state.open() }
        awaitOn(ui, LOAD_TIMEOUT_MILLIS) { !state.loading && state.rows.isNotEmpty() }
        assertNull(runBlocking(ui) { state.message }, "a leitura das preferências avisou")
    }

    /** O contador depois de 300 ms sem mudar (as leituras pedidas por mensagens anteriores já voltaram). */
    private fun settledCount(
        ui: CoroutineDispatcher,
        state: NotificationsState,
    ): Int {
        var last = runBlocking(ui) { state.count }
        var stableSince = TimeSource.Monotonic.markNow()
        val started = TimeSource.Monotonic.markNow()
        while (stableSince.elapsedNow().inWholeMilliseconds < SETTLE_MILLIS) {
            check(started.elapsedNow().inWholeMilliseconds < SETTLE_TIMEOUT_MILLIS) { "o contador não assentou" }
            Thread.sleep(POLL_MILLIS)
            val now = runBlocking(ui) { state.count }
            if (now != last) {
                last = now
                stableSince = TimeSource.Monotonic.markNow()
            }
        }
        return assertNotNull(last, "o contador nunca foi lido")
    }

    /**
     * Entra pelo `CoreConnection` real com o login de [loginVariable] e a primeira senha aceita de [passwordVariables]
     * (o administrador pode estar com a senha nova); a sessão tem de seguir ativa no fim; fecha tudo.
     */
    private fun withSession(
        who: String,
        loginVariable: String,
        passwordVariables: List<String>,
        block: (CoreConnection) -> Unit,
    ) {
        val login = env(loginVariable)
        val passwords = passwordVariables.mapNotNull { System.getenv(it)?.takeIf(String::isNotEmpty) }
        if (passwords.isEmpty()) fail("defina ${passwordVariables.first()} para a verificação real")
        var connection: CoreConnection? = null
        for (password in passwords) {
            val candidate = CoreConnection(ZenyCore(url, MemorySettings()))
            if (runCatching { runBlocking { candidate.login(login, password) } }.isSuccess &&
                candidate.state.value is SessionState.Active
            ) {
                connection = candidate
                break
            }
            candidate.close()
        }
        val session = connection ?: fail("o login de $who foi recusado")
        try {
            block(session)
            assertIs<SessionState.Active>(session.state.value, "a sessão de $who caiu")
        } finally {
            runCatching { runBlocking { session.logout() } }
            session.close()
        }
    }

    private fun withUi(block: (CoroutineDispatcher, CoroutineScope) -> Unit) =
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { ui ->
            val scope = CoroutineScope(SupervisorJob() + ui)
            try {
                block(ui, scope)
            } finally {
                scope.cancel()
            }
        }

    private fun awaitOn(
        ui: CoroutineDispatcher,
        timeoutMillis: Long,
        condition: () -> Boolean,
    ) = runBlocking {
        withTimeout(timeoutMillis) { while (!withContext(ui) { condition() }) delay(POLL_MILLIS) }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")

    private companion object {
        const val CASHIER_DIFFERENCE = "billing.cashier-shift-difference"
        const val SHIFTS_REVIEW = "billing.shifts.review"
        const val SETTLE_MILLIS = 300L
        val ADMIN_PASSWORDS = listOf("ZENY_LIVE_ADMIN_NEW_PASSWORD", "ZENY_LIVE_ADMIN_PASSWORD")
    }
}
