package com.zeny.desktop.app.management

import com.sun.net.httpserver.HttpServer
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.PreferencesSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.FnrhEnvironment
import com.zeny.desktop.core.facade.FnrhSettingsInput
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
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

private const val MARK_PASSWORD = "Marcador#Serpro-5513"
private const val MARK_CPF = "52998224725"
private const val MASKED_CPF = "***.***.***-25"
private val MANAGER = setOf(FNRH_SETTINGS_MANAGE)

/** A aba "Configuração" da FNRH: o CPF padrão apagado pelo `PUT`, o liga e desliga, a limpeza e os segredos. */
@OptIn(ExperimentalCoroutinesApi::class)
class FnrhSettingsStateTest {
    private fun TestScope.state(
        source: FakeFnrhSource,
        permissions: Set<String> = MANAGER,
    ) = FnrhSettingsState(source, backgroundScope, permissions).also { runCurrent() }

    private fun TestScope.saved(state: FnrhSettingsState) {
        state.save()
        runCurrent()
    }

    private fun problem(
        status: Int,
        code: String,
        vararg fields: String,
    ) = ApiError.Problem(status, code, null, fields.map { FieldError(it, "INVALID_FORMAT", "Recusado em $it.") })

    @Test
    fun passwordIsNeverPrefilled() =
        runTest {
            val state = state(FakeFnrhSource(settings = fnrhSettings(passwordSet = true)))
            assertEquals("", state.password)
            assertEquals("", state.defaultCpf)
            assertEquals(FnrhText.PASSWORD_SET, state.passwordSummary)
            assertEquals("configurado (final 25)", state.cpfSummary)
            assertEquals("hotel", state.username)
            assertEquals(FnrhEnvironment.HOMOLOGATION, state.environment)
            val bare = state(FakeFnrhSource(settings = fnrhSettings(passwordSet = false, cpfTail = null)))
            assertEquals(FnrhText.PASSWORD_UNSET, bare.passwordSummary)
            assertNull(bare.cpfSummary)
        }

    @Test
    fun readCpfMustBeRetypedOrRemoved() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            saved(state)
            assertNotNull(state.fieldErrors[DEFAULT_REQUESTER_CPF])
            assertTrue(source.updates.isEmpty(), "recusado no campo, sem rede")

            state.removeDefaultCpf = true
            saved(state)
            assertNull(
                source.updates
                    .single()
                    .second.defaultRequesterCpf,
                "Remover manda null",
            )

            state.removeDefaultCpf = false
            state.defaultCpf = "529.982.247-25"
            saved(state)
            assertEquals(
                MARK_CPF,
                source.updates
                    .last()
                    .second.defaultRequesterCpf,
            )
        }

    @Test
    fun usernameWithColonIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.username = "ho:tel"
            state.removeDefaultCpf = true
            saved(state)
            assertEquals(FnrhText.USERNAME_COLON, state.fieldErrors["username"])
            assertTrue(source.updates.isEmpty())
        }

    @Test
    fun unknownEnvironmentIsShownAsCurrentOther() =
        runTest {
            val state = state(FakeFnrhSource(settings = fnrhSettings(environment = "STAGING")))
            assertNull(state.environment)
            assertEquals("Atual: Outro (STAGING)", state.unknownEnvironment)
            assertNull(state(FakeFnrhSource()).unknownEnvironment)
        }

    @Test
    fun invalidTypedCpfIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.defaultCpf = "123"
            saved(state)
            assertNotNull(state.fieldErrors[DEFAULT_REQUESTER_CPF])
            assertTrue(source.updates.isEmpty())
        }

    @Test
    fun maskedCpfIsNeverSent() =
        runTest {
            val source = FakeFnrhSource(settings = fnrhSettings(cpfTail = null))
            val state = state(source)
            saved(state)
            val input = source.updates.single().second
            assertNull(input.defaultRequesterCpf, "sem CPF lido nem digitado, nada a manter")
            state.defaultCpf = MASKED_CPF
            saved(state)
            assertEquals(1, source.updates.size, "o mascarado digitado também é recusado")
            assertNotNull(state.fieldErrors[DEFAULT_REQUESTER_CPF])
        }

    @Test
    fun saveSendsReadFieldsExplicitlyAndOmitsBlankPassword() =
        runTest {
            val source = FakeFnrhSource(settings = fnrhSettings(enabled = true, environment = "PRODUCTION"))
            val state = state(source)
            state.defaultCpf = MARK_CPF
            saved(state)
            val (etag, input) = source.updates.single()
            assertEquals("\"1\"", etag)
            assertEquals(FnrhEnvironment.PRODUCTION, input.environment)
            assertEquals("hotel", input.username)
            assertNull(input.password, "senha em branco não é enviada")
            assertTrue(input.enabled)
            state.password = MARK_PASSWORD
            state.defaultCpf = MARK_CPF
            saved(state)
            assertEquals(
                MARK_PASSWORD,
                source.updates
                    .last()
                    .second.password,
            )
        }

    @Test
    fun typedSecretsAreClearedAfterSaveFailureAndCancel() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.password = MARK_PASSWORD
            state.defaultCpf = MARK_CPF
            saved(state)
            assertEquals("", state.password)
            assertEquals("", state.defaultCpf)
            assertEquals(1, source.updates.size)

            source.writeFailure = problem(422, "FNRH_SETTINGS_INCOMPLETE")
            state.password = MARK_PASSWORD
            state.defaultCpf = MARK_CPF
            saved(state)
            assertEquals("", state.password)
            assertEquals("", state.defaultCpf)

            source.writeFailure = null
            state.enabled = true
            state.password = MARK_PASSWORD
            state.defaultCpf = MARK_CPF
            state.save()
            assertEquals(FnrhConfirmation.ENABLE, state.confirmation)
            state.cancel()
            assertEquals("", state.password)
            assertEquals("", state.defaultCpf)
        }

    @Test
    fun enablingAsksConfirmationAboutTheBacklog() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.enabled = true
            state.defaultCpf = MARK_CPF
            saved(state)
            assertEquals(FnrhConfirmation.ENABLE, state.confirmation)
            assertEquals(
                "Ao ligar, todos os envios acumulados na fila serão enviados à FNRH",
                FnrhText.ENABLE_WARNING,
            )
            assertTrue(source.updates.isEmpty(), "nada vai antes da confirmação")
            state.cancel()
            runCurrent()
            assertNull(state.confirmation)
            assertTrue(source.updates.isEmpty(), "cancelar não envia")

            state.defaultCpf = MARK_CPF
            saved(state)
            state.confirm()
            runCurrent()
            assertTrue(
                source.updates
                    .single()
                    .second.enabled,
            )
        }

    @Test
    fun alreadyEnabledSavesWithoutConfirmation() =
        runTest {
            val source = FakeFnrhSource(settings = fnrhSettings(enabled = true))
            val state = state(source)
            state.defaultCpf = MARK_CPF
            saved(state)
            assertNull(state.confirmation)
            assertEquals(1, source.updates.size)
        }

    @Test
    fun incompleteAndEnvironmentChangeRefusalsInPortuguese() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            source.writeFailure = problem(422, "FNRH_SETTINGS_INCOMPLETE")
            state.removeDefaultCpf = true
            saved(state)
            assertEquals("As configurações da FNRH estão incompletas.", state.message)

            source.writeFailure = problem(422, "FNRH_PASSWORD_REQUIRED_FOR_ENVIRONMENT_CHANGE")
            state.environment = FnrhEnvironment.PRODUCTION
            state.removeDefaultCpf = true
            saved(state)
            assertEquals("Informe a senha para trocar o ambiente da FNRH.", state.fieldErrors[PASSWORD])
        }

    @Test
    fun fieldErrorsMarkTheField() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            source.writeFailure = problem(400, "VALIDATION_FAILED", DEFAULT_REQUESTER_CPF, "username", PASSWORD)
            state.defaultCpf = MARK_CPF
            saved(state)
            assertEquals("Recusado em defaultRequesterCpf.", state.fieldErrors[DEFAULT_REQUESTER_CPF])
            assertEquals("Recusado em username.", state.fieldErrors["username"])
            assertEquals("Recusado em password.", state.fieldErrors[PASSWORD])
            assertNull(state.message)
        }

    @Test
    fun preconditionFailedOnSaveRereadsAndWarns() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            source.writeFailure = ApiError.PreconditionFailed(null)
            source.settings = fnrhSettings(username = "outro")
            state.defaultCpf = MARK_CPF
            saved(state)
            assertEquals(FnrhText.SETTINGS_CHANGED, state.message)
            assertEquals("outro", state.username)
            assertEquals(2, source.settingsReads)
        }

    @Test
    fun saveRereadsTheStatus() =
        runTest {
            val source = FakeFnrhSource()
            source.status = fnrhStatus(configured = true, enabled = false)
            val state = state(source)
            state.defaultCpf = MARK_CPF
            saved(state)
            assertEquals(FnrhText.CONFIGURED_OFF, state.status?.integration)
            assertEquals(FnrhText.SETTINGS_SAVED, state.message)
            source.status = fnrhStatus(configured = false, enabled = false)
            state.defaultCpf = MARK_CPF
            saved(state)
            assertEquals(FnrhText.NOT_CONFIGURED, state.status?.integration)
        }

    @Test
    fun clearAsksConfirmationAndSendsIfMatch() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.requestClear()
            assertEquals(FnrhConfirmation.CLEAR, state.confirmation)
            assertTrue("CPF solicitante padrão" in FnrhText.CLEAR_WARNING)
            assertTrue("CPFs por usuário ficam" in FnrhText.CLEAR_WARNING)
            assertTrue(source.clears.isEmpty())
            state.cancel()
            assertTrue(source.clears.isEmpty())
            state.requestClear()
            state.confirm()
            runCurrent()
            assertEquals(listOf("\"1\""), source.clears)
            assertEquals(FnrhText.CREDENTIAL_CLEARED, state.message)
        }

    @Test
    fun clearPreconditionFailedRereadsAndWarns() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            source.writeFailure = ApiError.PreconditionFailed(null)
            state.requestClear()
            state.confirm()
            runCurrent()
            assertEquals(FnrhText.SETTINGS_CHANGED, state.message)
            assertEquals(2, source.settingsReads)
        }

    @Test
    fun afterClearStatusShowsDisabled() =
        runTest {
            val source = FakeFnrhSource(settings = fnrhSettings(enabled = true))
            source.afterWrite = fnrhSettings(enabled = false, username = null, passwordSet = false)
            source.status = fnrhStatus(configured = false, enabled = false)
            val state = state(source)
            state.requestClear()
            state.confirm()
            runCurrent()
            assertEquals(FnrhText.NOT_CONFIGURED, state.status?.integration)
            assertFalse(state.enabled)
            assertEquals(FnrhText.PASSWORD_UNSET, state.passwordSummary)
        }

    @Test
    fun withoutManageNothingIsSent() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source, emptySet())
            state.removeDefaultCpf = true
            saved(state)
            state.requestClear()
            assertTrue(source.updates.isEmpty())
            assertNull(state.confirmation)
        }

    @Test
    fun forbiddenReadShowsThePortugueseMessage() =
        runTest {
            val denied = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val state = state(FakeFnrhSource().also { it.settingsFailure = denied })
            assertEquals(denied.userMessage, state.error)
        }

    private class Capture : Handler() {
        val lines = mutableListOf<String>()

        override fun publish(record: LogRecord) {
            lines +=
                listOfNotNull(
                    record.message,
                    record.parameters?.joinToString(),
                    record.thrown?.toString(),
                ).joinToString(" ")
        }

        override fun flush() = Unit

        override fun close() = Unit
    }

    /** Roda [block] guardando o `java.util.logging` e a saída padrão. */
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
    fun secretsNeverReachLogsOrPreferences() {
        val bodies = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/fnrh") { exchange ->
            bodies += exchange.requestBody.use { it.readBytes().decodeToString() }
            val bytes =
                if (exchange.requestURI.path.contains("requesters")) {
                    """{"cpf":"***.***.***-25","userId":"$FNRH_USER_BIA"}"""
                } else {
                    """{"enabled":false,"environment":"HOMOLOGATION","passwordSet":true,"username":"hotel"}"""
                }.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.responseHeaders.add("ETag", "\"2\"")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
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
            val logged =
                captured {
                    CoreConnection(ZenyCore(url, settings)).use { connection ->
                        val source = checkNotNull(connection.fnrhSource())
                        runBlocking {
                            val read = source.settings()
                            source.updateSettings(
                                read.etag,
                                FnrhSettingsInput(
                                    FnrhEnvironment.HOMOLOGATION,
                                    "hotel",
                                    MARK_PASSWORD,
                                    MARK_CPF,
                                    false,
                                ),
                            )
                            source.setRequester(FNRH_USER_BIA, MARK_CPF)
                        }
                    }
                }
            val stored = node.keys().joinToString(" ") { "$it=${node.get(it, "")}" } + node.keys().joinToString()
            assertTrue(node.keys().isNotEmpty(), "o nó de preferências recebeu gravações")
            assertTrue(bodies.any { MARK_PASSWORD in it && MARK_CPF in it }, "o servidor recebeu os segredos")
            listOf(MARK_PASSWORD, MARK_CPF).forEach {
                assertFalse(it in logged, "segredo no log")
                assertFalse(it in stored, "segredo nas preferências")
            }
        } finally {
            server.stop(0)
            node.removeNode()
        }
    }
}
