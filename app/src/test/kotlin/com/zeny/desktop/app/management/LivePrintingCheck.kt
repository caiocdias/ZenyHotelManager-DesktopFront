package com.zeny.desktop.app.management

import com.zeny.desktop.app.reception.DocumentPrintSource
import com.zeny.desktop.app.reception.DocumentPrintState
import com.zeny.desktop.app.reception.DocumentTarget
import com.zeny.desktop.app.reception.ReceptionSource
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.DayList
import com.zeny.desktop.core.facade.PrintJobStatus
import com.zeny.desktop.core.facade.Printer
import com.zeny.desktop.core.facade.PrinterKind
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.sdk.model.ReservationListItemResponse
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val LIVE_LOAD_MILLIS = 30_000L
private const val LIVE_POLL_MILLIS = 50L
private const val LIVE_TAG = "LivePrintingCheck"
private const val LIVE_PAGE = 50

/**
 * Verificação ao vivo da impressão (M7 E12): com o administrador do seed, cria um agente (o token chega uma vez e não
 * é impresso) e uma impressora `A4_PDF` para ele, envia a ficha de uma reserva hospedada pelo `DocumentPrintState`
 * real, lê o trabalho `PENDING` na fila (sem agente conectado ele espera), desativa a impressora e confere que ela
 * sai das ativas. Cria um agente e uma impressora no ambiente de demonstração; a impressora fica desativada no fim.
 *
 * Pulada sem o opt-in `ZENY_LIVE_PRINTING=1`; com ele, a falta de credencial **falha**. Credenciais só do ambiente,
 * nunca impressas; na saída, só contagens e rótulos. Comando, só num subshell: `(set -a; . <arquivo 600>; set +a;
 * ZENY_LIVE_PRINTING=1 ./gradlew :app:test --tests '*LivePrintingCheck*' --rerun --max-workers=2)`
 */
class LivePrintingCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_PRINTING") == "1", "sem ZENY_LIVE_PRINTING=1: verificação pulada")
    }

    @Test
    fun registrationCardReachesTheQueueAndInactivePrinterLeavesTheChoice() {
        val connection = login()
        try {
            val permissions = runBlocking { connection.me().permissions }
            assertTrue(PRINTING_AGENTS_MANAGE in permissions && PRINTING_JOBS_READ in permissions, "faltam permissões")
            val printing = assertNotNull(connection.printingSource(), "a conexão não tem a impressão")
            val reception = assertNotNull(connection.receptionSource(), "a conexão não tem a recepção")
            val documents = assertNotNull(connection.documentPrintSource(), "a conexão não envia documentos")
            val suffix = UUID.randomUUID().toString().take(8)
            val issued = runBlocking { printing.createAgent("Agente live $suffix") }
            var printerId: String? = null
            try {
                assertTrue(issued.token.isNotBlank(), "o token não veio")
                val printer =
                    runBlocking {
                        printing.createPrinter(
                            "Impressora live $suffix",
                            PrinterKind.A4_PDF,
                            "tcp://127.0.0.1:9100",
                            issued.agent.id,
                        )
                    }
                printerId = printer.id
                val reservation = firstInHouse(reception)
                sendAndConfirm(printing, documents, permissions, reservation, printer)
            } finally {
                // Cada execução cria um agente e uma impressora no ambiente: os dois saem de cena aqui.
                printerId?.let { id -> runCatching { runBlocking { printing.deactivatePrinter(id) } } }
                runCatching { runBlocking { printing.deactivateAgent(issued.agent.id) } }
            }
        } finally {
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    private fun sendAndConfirm(
        printing: PrintingSource,
        documents: DocumentPrintSource,
        permissions: Set<String>,
        reservation: ReservationListItemResponse,
        printer: Printer,
    ) {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { ui ->
            val scope = CoroutineScope(SupervisorJob() + ui)
            try {
                val state =
                    runBlocking(ui) {
                        DocumentPrintState(
                            documents,
                            scope,
                            permissions,
                            DocumentTarget.Registration(reservation.id.toString()),
                        ).also { it.start() }
                    }
                awaitOn(ui) { state.options.any { it.id == printer.id } }
                assertTrue(state.visible && state.enabled, "a ação não ficou disponível")
                runBlocking(ui) { state.choose(printer.id) }
                runBlocking(ui) { state.send() }
                awaitOn(ui) { !state.busy && (state.message != null || state.error != null) }
                assertEquals(null, runBlocking(ui) { state.error }, "o envio falhou")
                val shown = assertNotNull(runBlocking(ui) { state.message })
                assertEquals(PrintingText.documentQueued(printer.name), shown)
                val jobs = runBlocking { printing.jobs(PrintJobStatus.PENDING, printer.id, null) }.items
                assertEquals(1, jobs.size, "a fila da impressora não tem exatamente um trabalho")
                assertEquals("Pendente", PrintingText.status(jobs.single().status))
                assertEquals("Ficha de registro", PrintingText.document(jobs.single().documentType))
                println("$LIVE_TAG: ficha enfileirada, ${jobs.size} trabalho(s) PENDING na impressora nova")
                runBlocking { printing.deactivatePrinter(printer.id) }
                val active = runBlocking { documents.printers() }.filter { it.active }
                assertFalse(
                    active.any { it.id == printer.id },
                    "a impressora desativada continua entre as ativas",
                )
                println("$LIVE_TAG: impressora desativada saiu das ${active.size} ativa(s)")
            } finally {
                scope.cancel()
            }
        }
    }

    private fun firstInHouse(reception: ReceptionSource): ReservationListItemResponse =
        runBlocking {
            val date = reception.businessDay().date
            reception.dayPage(DayList.IN_HOUSE, date, null, LIVE_PAGE).items.firstOrNull()
        } ?: fail("sem reserva hospedada no seed")

    /** Entra com a senha inicial (trocando-a se pendente) ou, se recusada (ambiente já usado), com a nova. */
    private fun login(): CoreConnection {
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

    private fun awaitOn(
        ui: kotlinx.coroutines.CoroutineDispatcher,
        condition: () -> Boolean,
    ) = runBlocking {
        withTimeout(LIVE_LOAD_MILLIS) {
            while (!withContext(ui) { condition() }) delay(LIVE_POLL_MILLIS)
        }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
