package com.zeny.desktop.app.management

import com.sun.net.httpserver.HttpServer
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.PreferencesSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.PrintStream
import java.net.InetSocketAddress
import java.util.UUID
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val MANAGER = setOf(PRINTING_AGENTS_MANAGE)

/** A aba "Agentes": o token que aparece uma vez, o duplo clique, a falha de rede e as confirmações. */
@OptIn(ExperimentalCoroutinesApi::class)
class PrintAgentsStateTest {
    private fun TestScope.state(
        source: FakePrintingSource,
        permissions: Set<String> = MANAGER,
    ) = PrintAgentsState(source, backgroundScope, permissions).also { runCurrent() }

    private fun TestScope.create(
        state: PrintAgentsState,
        name: String = "Balcão",
    ) {
        state.name = name
        state.create()
        runCurrent()
    }

    @Test
    fun listShowsNamesAndLastSeen() =
        runTest {
            val state = state(FakePrintingSource())
            val first = state.rows.first()
            assertEquals("Recepção", first.name)
            assertEquals("10/11/2026 12:00", first.lastSeen)
            assertEquals(PrintingText.NEVER_CONNECTED, state.rows[1].lastSeen)
        }

    @Test
    fun createShowsTokenOnceAndCloseClearsIt() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source)
            create(state)
            assertEquals(listOf("Balcão"), source.created)
            assertEquals(PRINT_TOKEN, state.token?.value)
            assertEquals("Balcão", state.token?.agentName)
            assertEquals("", state.name, "o campo esvazia")
            assertEquals(2, source.reads, "relê a lista")
            state.closeToken()
            assertNull(state.token)
            assertFalse(PRINT_TOKEN in state.toString())
        }

    @Test
    fun copyOnlyOnExplicitAction() =
        runTest {
            val state = state(FakePrintingSource())
            val copied = mutableListOf<String>()
            create(state)
            assertTrue(copied.isEmpty(), "nada vai à área de transferência sozinho")
            state.copyToken { copied += it }
            assertEquals(listOf(PRINT_TOKEN), copied)
            state.closeToken()
            state.copyToken { copied += it }
            assertEquals(1, copied.size, "sem token, nada a copiar")
        }

    @Test
    fun invalidNameIsRefusedWithoutNetwork() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source)
            listOf("", "  ", "x".repeat(101), "a\nb").forEach {
                create(state, it)
                assertEquals(PrintingText.NAME_INVALID, state.nameError, it)
            }
            assertTrue(source.created.isEmpty())
            assertNull(state.token)
        }

    @Test
    fun rotateAsksConfirmationAndCancelSendsNothing() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source)
            state.requestRotate(printAgentId(1))
            assertEquals(printAgentId(1), state.pendingRotate)
            state.cancel()
            runCurrent()
            assertNull(state.pendingRotate)
            assertTrue(source.rotated.isEmpty())
            state.requestRotate(printAgentId(1))
            state.confirmRotate()
            runCurrent()
            assertEquals(listOf(printAgentId(1)), source.rotated)
            assertEquals(PRINT_TOKEN, state.token?.value)
            assertEquals("Recepção", state.token?.agentName)
        }

    @Test
    fun deactivateAsksConfirmation() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source)
            state.requestDeactivate(printAgentId(2))
            runCurrent()
            assertTrue(source.deactivated.isEmpty())
            state.cancel()
            assertNull(state.pendingDeactivate)
            state.requestDeactivate(printAgentId(2))
            state.confirmDeactivate()
            runCurrent()
            assertEquals(listOf(printAgentId(2)), source.deactivated)
            assertFalse(state.rows.first { it.id == printAgentId(2) }.active)
            assertEquals(PrintingText.AGENT_DEACTIVATED, state.message)
        }

    @Test
    fun doubleClickCreatesOneAgent() =
        runTest {
            val source = FakePrintingSource().apply { gate = CompletableDeferred() }
            val state = state(source)
            state.name = "Balcão"
            state.create()
            state.create()
            runCurrent()
            assertEquals(1, source.created.size)
            source.gate?.complete(Unit)
            runCurrent()
            state.create()
            runCurrent()
            assertEquals(1, source.created.size, "o nome esvaziou: nada a criar")
        }

    @Test
    fun doubleClickRotatesOnce() =
        runTest {
            val source = FakePrintingSource().apply { gate = CompletableDeferred() }
            val state = state(source)
            state.requestRotate(printAgentId(1))
            state.confirmRotate()
            state.confirmRotate()
            state.requestRotate(printAgentId(1))
            state.confirmRotate()
            runCurrent()
            assertEquals(1, source.rotated.size)
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.rotated.size)
        }

    @Test
    fun networkFailureOnCreateDoesNotRetryAndRereadsTheList() =
        runTest {
            val source = FakePrintingSource().apply { writeFailure = ApiError.Network(IOException("caiu")) }
            val state = state(source)
            create(state)
            assertEquals(1, source.created.size, "não repete sozinho")
            assertEquals(PrintingText.CREATE_UNCONFIRMED, state.message)
            assertEquals(2, source.reads, "relê a lista")
            assertNull(state.token)
            assertFalse(state.busy)
        }

    @Test
    fun rotateInactiveShowsPortuguese() =
        runTest {
            val source =
                FakePrintingSource().apply {
                    writeFailure = ApiError.Problem(409, "PRINT_AGENT_INACTIVE", null, emptyList())
                }
            val state = state(source)
            state.requestRotate(printAgentId(2))
            state.confirmRotate()
            runCurrent()
            assertEquals("O agente de impressão está desativado.", state.message)
            assertNull(state.token)
        }

    @Test
    fun forbiddenShowsPortugueseAndReadFailureShowsError() =
        runTest {
            val source =
                FakePrintingSource().apply { readFailure = ApiError.Problem(403, "FORBIDDEN", null, emptyList()) }
            val state = state(source)
            assertNotNull(state.error)
            assertTrue(state.rows.isEmpty())
            assertFalse(state.error.orEmpty().contains("FORBIDDEN"))
        }

    @Test
    fun withoutManagePermissionNothingIsSent() =
        runTest {
            val source = FakePrintingSource()
            val state = state(source, setOf(PRINTING_JOBS_READ))
            assertFalse(state.canManage)
            create(state)
            state.requestRotate(printAgentId(1))
            state.requestDeactivate(printAgentId(1))
            assertTrue(source.created.isEmpty())
            assertNull(state.pendingRotate)
            assertNull(state.pendingDeactivate)
        }

    @Test
    fun stateToStringHidesTheToken() =
        runTest {
            val state = state(FakePrintingSource())
            create(state)
            assertNotNull(state.token)
            assertFalse(PRINT_TOKEN in state.toString())
            assertFalse(PRINT_TOKEN in state.token.toString())
            assertFalse("Marcador" in state.rows.joinToString())
        }

    private class Capture : Handler() {
        val lines = mutableListOf<String>()

        override fun publish(record: LogRecord) {
            lines += listOfNotNull(record.message, record.thrown?.stackTraceToString()).joinToString(" ")
        }

        override fun flush() = Unit

        override fun close() = Unit
    }

    private fun captured(block: () -> Unit): String {
        val root = Logger.getLogger("")
        val capture = Capture().apply { level = Level.ALL }
        val previousLevel = root.level
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val (oldOut, oldErr) = System.out to System.err
        root.addHandler(capture)
        root.level = Level.ALL
        System.setOut(PrintStream(out, true))
        System.setErr(PrintStream(err, true))
        try {
            block()
        } finally {
            System.setOut(oldOut)
            System.setErr(oldErr)
            root.removeHandler(capture)
            root.level = previousLevel
        }
        return capture.lines.joinToString("\n") + out.toString() + err.toString()
    }

    @Test
    fun tokenNeverReachesLogsOrPreferences() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/print-agents") { exchange ->
            val agent = """"active":true,"id":"${printAgentId(3)}","name":"Balcão","version":1"""
            val bytes =
                if (exchange.requestMethod == "POST") {
                    """{$agent,"token":"$PRINT_TOKEN"}"""
                } else {
                    """[{$agent}]"""
                }.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(if (exchange.requestMethod == "POST") 201 else 200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val node = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
        try {
            val url = checkNotNull(ServerUrl.parse("http://127.0.0.1:${server.address.port}"))
            val settings = PreferencesSettings(node)
            settings.lastLogin = "admin"
            settings.serverUrl = url.value
            check(settings.deviceId.isNotBlank())
            var received: String? = null
            val logged =
                captured {
                    CoreConnection(ZenyCore(url, settings)).use { connection ->
                        val source = checkNotNull(connection.printingSource())
                        runBlocking {
                            val state = PrintAgentsState(source, this, MANAGER)
                            state.name = "Balcão"
                            settle()
                            state.create()
                            settle()
                            received = state.token?.value
                            state.closeToken()
                            state.close()
                        }
                    }
                }
            val stored = node.keys().joinToString(" ") { "$it=${node.get(it, "")}" } + node.keys().joinToString()
            assertTrue(node.keys().isNotEmpty(), "o nó de preferências recebeu gravações")
            assertEquals(PRINT_TOKEN, received, "o chamador recebeu o token")
            assertFalse(PRINT_TOKEN in logged, "token no log")
            assertFalse(PRINT_TOKEN in stored, "token nas preferências")
        } finally {
            server.stop(0)
            node.removeNode()
        }
    }

    /** Espera as corrotinas do state (e as que elas lançam) terminarem, sem laço de espera. */
    private suspend fun settle() {
        val root = currentCoroutineContext().job
        repeat(2) {
            root.children.toList().forEach { holder -> holder.children.toList().forEach { it.join() } }
        }
    }

    @Test
    fun gatewayErrorOnCreateShowsUnconfirmedAndRereads() =
        runTest {
            val source = FakePrintingSource().apply { writeFailure = ApiError.Unexpected(504) }
            val state = state(source)
            val before = source.reads
            create(state)
            runCurrent()
            assertEquals(PrintingText.CREATE_UNCONFIRMED, state.message)
            assertTrue(source.reads > before)
        }

    @Test
    fun uncertainRotateWarnsThatTheOldTokenMayBeRevoked() =
        runTest {
            val source = FakePrintingSource().apply { writeFailure = ApiError.Unexpected(502) }
            val state = state(source)
            state.requestRotate(printAgentId(1))
            state.confirmRotate()
            runCurrent()
            assertEquals(PrintingText.ROTATE_UNCONFIRMED, state.message)
        }
}
