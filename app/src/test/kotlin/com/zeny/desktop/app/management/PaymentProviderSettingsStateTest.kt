package com.zeny.desktop.app.management

import com.sun.net.httpserver.HttpServer
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.PreferencesSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.PaymentEnvironment
import com.zeny.desktop.core.facade.PaymentProviderUpdate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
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

private const val MARK_SECRET = "Marcador#Cliente-9021"
private const val FIELD_SECRET = "clientSecret"
private const val ENVIRONMENT_CHANGE = "PAYMENT_PROVIDER_SECRET_REQUIRED_FOR_ENVIRONMENT_CHANGE"
private const val SETTINGS_BODY =
    """{"clientId":"cli-1","code":"FAKE_PSP","enabled":true,"environment":"HOMOLOGATION","secretSet":true,"webhookSecretSet":true}"""
private val MANAGER = setOf(PAYMENTS_SETTINGS_MANAGE)
private val BOTH = setOf(PAYMENTS_SETTINGS_MANAGE, PAYMENTS_INTEGRATION_MANAGE)

/** A aba "Configuração" dos pagamentos: o segredo do cliente, `If-Match`, o código do provedor e a limpeza. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass") // um teste por critério da aba
class PaymentProviderSettingsStateTest {
    private fun TestScope.state(
        source: FakePaymentProvidersSource,
        permissions: Set<String> = MANAGER,
    ) = PaymentProviderSettingsState(source, backgroundScope, permissions).also { runCurrent() }

    private fun TestScope.saved(state: PaymentProviderSettingsState) {
        state.save()
        runCurrent()
    }

    private fun TestScope.cleared(state: PaymentProviderSettingsState) {
        state.requestClear()
        state.confirm()
        runCurrent()
    }

    private fun problem(
        status: Int,
        code: String,
        vararg fields: String,
    ) = ApiError.Problem(status, code, null, fields.map { FieldError(it, "INVALID_FORMAT", "Recusado em $it.") })

    @Test
    fun saveShowsWhatTheServerReturned() =
        runTest {
            val source = FakePaymentProvidersSource(settings = paymentSettings(enabled = false, clientId = null))
            source.status = paymentStatus(enabled = false)
            val state = state(source, BOTH)
            state.enabled = true
            state.clientId = "novo-id"
            state.clientSecret = MARK_SECRET
            saved(state)
            assertEquals(PaymentProvidersText.SETTINGS_SAVED, state.message)
            assertTrue(state.enabled)
            assertEquals("novo-id", state.clientId)
            assertEquals(PaymentProvidersText.SECRET_SET, state.secretSummary)
            assertEquals("Ligado", state.status?.integration)
            assertEquals("Homologação", state.status?.environment)
            assertEquals("Última falha: 10/11/2026 10:00 · Provedor fora do ar", state.status?.lastFailure)
        }

    @Test
    fun statusIsReadOnlyWithTheIntegrationPermission() =
        runTest {
            assertNull(state(FakePaymentProvidersSource(), MANAGER).status)
            assertNotNull(state(FakePaymentProvidersSource(), BOTH).status)
        }

    @Test
    fun notFoundIsAnExpectedState() =
        runTest {
            val source = FakePaymentProvidersSource()
            source.readFailure = ApiError.Problem(404, "PAYMENT_PROVIDER_NOT_FOUND", null, emptyList())
            val state = state(source)
            assertNull(state.error, "sem tom de erro")
            assertEquals("Este servidor não tem integração com o provedor FAKE_PSP.", state.notFound)
            assertFalse(state.hasForm)
            assertFalse(state.canSave)
        }

    @Test
    fun unknownCodeIsRefusedInTheField() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            state.otherCode = "fake psp"
            state.openOther()
            runCurrent()
            assertEquals(PaymentProvidersText.INVALID_CODE, state.fieldErrors["code"])
            assertEquals(listOf(PSP), source.reads, "recusado sem rede")
            assertFalse(state.hasForm)
            state.otherCode = "MANUAL"
            state.openOther()
            runCurrent()
            assertEquals(listOf(PSP, "MANUAL"), source.reads)
            assertNull(state.fieldErrors["code"])
            assertEquals("MANUAL", state.code)
        }

    @Test
    fun secretIsNeverPrefilled() =
        runTest {
            val state = state(FakePaymentProvidersSource(settings = paymentSettings(secretSet = true)))
            assertEquals("", state.clientSecret)
            assertEquals(PaymentProvidersText.SECRET_SET, state.secretSummary)
            assertEquals("cli-1", state.clientId)
            val bare = state(FakePaymentProvidersSource(settings = paymentSettings(secretSet = false)))
            assertEquals(PaymentProvidersText.SECRET_UNSET, bare.secretSummary)
            assertEquals("", bare.clientSecret)
        }

    @Test
    fun editWithoutSecretSendsNoSecret() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            state.enabled = false
            saved(state)
            assertNull(
                source.updates
                    .single()
                    .second.clientSecret,
            )
            state.clientId = "outro-id"
            saved(state)
            assertNull(
                source.updates
                    .last()
                    .second.clientSecret,
            )
            assertEquals(
                "outro-id",
                source.updates
                    .last()
                    .second.clientId,
            )
        }

    @Test
    fun blankSecretIsRefusedInTheFieldWithoutNetwork() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            state.clientSecret = "   "
            saved(state)
            assertEquals(PaymentProvidersText.SECRET_BLANK, state.fieldErrors[FIELD_SECRET])
            assertTrue(source.updates.isEmpty())
            state.clientSecret = "x".repeat(501)
            saved(state)
            assertEquals(PaymentProvidersText.SECRET_TOO_LONG, state.fieldErrors[FIELD_SECRET])
            assertTrue(source.updates.isEmpty())
        }

    @Test
    fun environmentChangeWithoutSecretShowsRefusalInTheSecretField() =
        runTest {
            val source = FakePaymentProvidersSource()
            source.writeFailure = problem(422, ENVIRONMENT_CHANGE)
            val state = state(source)
            state.environment = PaymentEnvironment.PRODUCTION
            state.clientSecret = ""
            saved(state)
            assertEquals(
                "Informe o segredo do cliente para trocar o ambiente.",
                state.fieldErrors[FIELD_SECRET],
            )
            assertNull(state.message)
            assertNull(
                source.updates
                    .single()
                    .second.clientSecret,
            )
            assertEquals("", state.clientSecret)
        }

    @Test
    fun otherRefusalsGoToTheirFields() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            source.writeFailure = problem(422, "PAYMENT_PROVIDER_SETTINGS_INCOMPLETE")
            saved(state)
            assertNotNull(state.fieldErrors["enabled"])
            source.writeFailure = problem(422, "PAYMENT_PROVIDER_ENVIRONMENT_NOT_ALLOWED")
            saved(state)
            assertNotNull(state.fieldErrors["environment"])
            source.writeFailure = problem(400, "VALIDATION_FAILED", "clientId")
            saved(state)
            assertEquals("Recusado em clientId.", state.fieldErrors["clientId"])
        }

    @Test
    fun typedSecretIsClearedAfterSaveSuccessFailureAndCancel() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            state.clientSecret = MARK_SECRET
            saved(state)
            assertEquals(
                MARK_SECRET,
                source.updates
                    .single()
                    .second.clientSecret,
            )
            assertEquals("", state.clientSecret, "depois de gravar")

            source.writeFailure = problem(422, "PAYMENT_PROVIDER_SETTINGS_INCOMPLETE")
            state.clientSecret = MARK_SECRET
            saved(state)
            assertEquals("", state.clientSecret, "depois da falha")

            state.clientSecret = MARK_SECRET
            state.requestClear()
            state.cancel()
            assertEquals("", state.clientSecret, "ao cancelar")
        }

    @Test
    fun stateToStringHidesTheSecret() =
        runTest {
            val state = state(FakePaymentProvidersSource())
            state.clientSecret = MARK_SECRET
            assertFalse(MARK_SECRET in state.toString())
            val update = PaymentProviderUpdate(true, PaymentEnvironment.PRODUCTION, null, MARK_SECRET)
            assertFalse(MARK_SECRET in update.toString())
        }

    @Test
    fun updateResendsReadValuesAndIfMatch() =
        runTest {
            val source = FakePaymentProvidersSource(settings = paymentSettings(enabled = true, clientId = "cli-9"))
            source.etag = "\"7\""
            val state = state(source)
            saved(state)
            val (code, update, ifMatch) = source.updates.single()
            assertEquals(PSP, code)
            assertEquals("\"7\"", ifMatch)
            assertTrue(update.enabled)
            assertEquals(PaymentEnvironment.HOMOLOGATION, update.environment)
            assertEquals("cli-9", update.clientId)
            assertNull(update.clientSecret)
            saved(state)
            assertEquals("\"8\"", source.updates.last().third, "o ETag da resposta substitui o lido")
        }

    @Test
    fun preconditionFailedRereadsAndWarns() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            state.clientId = "digitado"
            state.clientSecret = MARK_SECRET
            source.writeFailure = ApiError.PreconditionFailed(null)
            source.etag = "\"9\""
            saved(state)
            assertEquals(2, source.reads.size, "relê a configuração")
            assertEquals(PaymentProvidersText.SETTINGS_CHANGED, state.message)
            assertEquals("digitado", state.clientId, "o que foi digitado fica")
            assertEquals("", state.clientSecret, "salvo o segredo")
            source.writeFailure = null
            saved(state)
            assertEquals("\"9\"", source.updates.last().third, "regrava com a versão relida")
        }

    @Test
    fun unknownEnvironmentShowsOtherAndRequiresAChoice() =
        runTest {
            val source = FakePaymentProvidersSource(settings = paymentSettings(environment = "STAGING"))
            val state = state(source)
            assertNull(state.environment)
            assertEquals("Atual: Outro (STAGING)", state.unknownEnvironment)
            saved(state)
            assertEquals(PaymentProvidersText.ENVIRONMENT_REQUIRED, state.fieldErrors["environment"])
            assertTrue(source.updates.isEmpty())
            state.environment = PaymentEnvironment.PRODUCTION
            saved(state)
            assertEquals(
                PaymentEnvironment.PRODUCTION,
                source.updates
                    .single()
                    .second.environment,
            )
        }

    @Test
    fun clearAsksConfirmationAndCancelSendsNothing() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            state.requestClear()
            assertTrue(state.confirmingClear)
            state.cancel()
            runCurrent()
            assertFalse(state.confirmingClear)
            assertTrue(source.clears.isEmpty())
        }

    @Test
    fun clearSendsIfMatch() =
        runTest {
            val source = FakePaymentProvidersSource(settings = paymentSettings(webhookSecretSet = true))
            source.etag = "\"4\""
            val state = state(source)
            cleared(state)
            assertEquals(PSP to "\"4\"", source.clears.single())
            assertEquals(PaymentProvidersText.CREDENTIAL_CLEARED, state.message)
            assertEquals("", state.clientId)
            assertEquals(PaymentProvidersText.SECRET_UNSET, state.secretSummary)
            assertFalse(state.enabled)
        }

    @Test
    fun clearPreconditionFailedRereadsAndWarns() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            source.writeFailure = ApiError.PreconditionFailed(null)
            cleared(state)
            assertEquals(2, source.reads.size)
            assertEquals(PaymentProvidersText.SETTINGS_CHANGED, state.message)
        }

    @Test
    fun afterClearStatusShowsDisabled() =
        runTest {
            val state = state(FakePaymentProvidersSource(), BOTH)
            assertEquals("Ligado", state.status?.integration)
            cleared(state)
            assertEquals(PaymentProvidersText.CONFIGURED_OFF, state.status?.integration)
        }

    @Test
    fun doubleClickSavesOnce() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            source.writeGate = CompletableDeferred()
            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.updates.size)
            source.writeGate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.updates.size)
        }

    @Test
    fun doubleClickClearsOnce() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            source.writeGate = CompletableDeferred()
            state.requestClear()
            state.confirm()
            state.confirm()
            state.requestClear()
            state.confirm()
            runCurrent()
            assertEquals(1, source.clears.size)
            source.writeGate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.clears.size)
        }

    @Test
    fun staleReadOfPreviousCodeIsDiscarded() =
        runTest {
            val source = FakePaymentProvidersSource(settings = paymentSettings(clientId = "do-psp"))
            val gate = CompletableDeferred<Unit>()
            source.readGates[PSP] = gate
            val state = PaymentProviderSettingsState(source, backgroundScope, MANAGER)
            runCurrent()
            source.settings = paymentSettings(clientId = "do-outro", environment = "PRODUCTION")
            source.etag = "\"5\""
            state.otherCode = "OUTRO"
            state.openOther()
            runCurrent()
            assertEquals("do-outro", state.clientId)
            gate.complete(Unit)
            runCurrent()
            assertEquals("OUTRO", state.code)
            assertEquals("do-outro", state.clientId, "a leitura do código anterior não preenche o novo")
            assertEquals(PaymentEnvironment.PRODUCTION, state.environment)
            assertFalse(state.loading)
            saved(state)
            assertEquals("OUTRO", source.updates.single().first)
            assertEquals("\"5\"", source.updates.single().third)
        }

    @Test
    fun forbiddenReadShowsThePortugueseMessage() =
        runTest {
            val denied = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val state = state(FakePaymentProvidersSource().also { it.readFailure = denied })
            assertEquals(denied.userMessage, state.error)
            assertNull(state.notFound)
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
        val bodies = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/payment-providers") { exchange ->
            synchronized(bodies) { bodies += exchange.requestBody.use { it.readBytes().decodeToString() } }
            val webhook = exchange.requestURI.path.endsWith("webhook-secret")
            val bytes =
                if (webhook) {
                    """{"secret":"$WEBHOOK_SECRET"}"""
                } else {
                    SETTINGS_BODY
                }.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.responseHeaders.add("ETag", "\"2\"")
            exchange.sendResponseHeaders(if (webhook) 201 else 200, bytes.size.toLong())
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
                        val source = checkNotNull(connection.paymentProvidersSource())
                        runBlocking {
                            val read = source.settings(PSP)
                            val update =
                                PaymentProviderUpdate(true, PaymentEnvironment.HOMOLOGATION, "cli-1", MARK_SECRET)
                            source.updateSettings(PSP, update, read.etag)
                            source.generateWebhookSecret(PSP, read.etag)
                        }
                    }
                }
            val stored = node.keys().joinToString(" ") { "$it=${node.get(it, "")}" } + node.keys().joinToString()
            assertTrue(node.keys().isNotEmpty(), "o nó de preferências recebeu gravações")
            assertTrue(synchronized(bodies) { bodies.any { MARK_SECRET in it } }, "o servidor recebeu o segredo")
            listOf(MARK_SECRET, WEBHOOK_SECRET).forEach {
                assertFalse(it in logged, "segredo no log")
                assertFalse(it in stored, "segredo nas preferências")
            }
        } finally {
            server.stop(0)
            node.removeNode()
        }
    }

    private fun TestScope.generated(state: PaymentProviderSettingsState) {
        state.requestWebhookSecret()
        runCurrent()
    }

    @Test
    fun webhookSecretShownOnceAndCloseClearsIt() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            generated(state)
            assertEquals(WEBHOOK_SECRET, state.webhookSecret?.value)
            assertEquals(listOf(PSP to "\"1\""), source.webhookGenerations)
            var copied: String? = null
            state.copyWebhookSecret { copied = it }
            assertEquals(WEBHOOK_SECRET, copied)
            state.closeWebhookSecret()
            assertNull(state.webhookSecret)
            copied = null
            state.copyWebhookSecret { copied = it }
            assertNull(copied, "depois de fechar, não há o que copiar")
        }

    @Test
    fun closingTheStateDropsTheWebhookSecret() =
        runTest {
            val state = state(FakePaymentProvidersSource())
            generated(state)
            state.close()
            assertNull(state.webhookSecret)
        }

    @Test
    fun stateToStringHidesTheWebhookSecret() =
        runTest {
            val state = state(FakePaymentProvidersSource())
            generated(state)
            assertFalse(WEBHOOK_SECRET in state.toString())
            assertFalse(WEBHOOK_SECRET in state.webhookSecret.toString())
        }

    @Test
    fun nextSaveUsesTheETagFromTheWebhookResponse() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            generated(state)
            state.closeWebhookSecret()
            saved(state)
            assertEquals("\"2\"", source.updates.single().third)
        }

    @Test
    fun regenerateWarnsThePreviousStopsWorking() =
        runTest {
            val source = FakePaymentProvidersSource(settings = paymentSettings(webhookSecretSet = true))
            val state = state(source)
            state.requestWebhookSecret()
            runCurrent()
            assertTrue(state.confirmingWebhook)
            assertTrue(source.webhookGenerations.isEmpty())
            state.cancel()
            runCurrent()
            assertFalse(state.confirmingWebhook)
            assertTrue(source.webhookGenerations.isEmpty(), "cancelar não envia nada")
            state.requestWebhookSecret()
            state.confirmWebhook()
            runCurrent()
            assertEquals(1, source.webhookGenerations.size)
            assertEquals(WEBHOOK_SECRET, state.webhookSecret?.value)
        }

    @Test
    fun firstGenerationNeedsNoConfirmation() =
        runTest {
            val source = FakePaymentProvidersSource(settings = paymentSettings(webhookSecretSet = false))
            val state = state(source)
            generated(state)
            assertFalse(state.confirmingWebhook)
            assertEquals(1, source.webhookGenerations.size)
        }

    @Test
    fun doubleClickGeneratesOnce() =
        runTest {
            val source = FakePaymentProvidersSource()
            source.webhookGate = CompletableDeferred()
            val state = state(source)
            state.requestWebhookSecret()
            state.requestWebhookSecret()
            runCurrent()
            source.webhookGate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.webhookGenerations.size)
        }

    @Test
    fun networkFailureOnWebhookSecretDoesNotRetryAndRereads() =
        runTest {
            val source = FakePaymentProvidersSource()
            source.writeFailure = ApiError.Network(RuntimeException("caiu"))
            val state = state(source)
            generated(state)
            assertEquals(1, source.webhookGenerations.size, "não repete sozinha")
            assertNull(state.webhookSecret)
            assertEquals(PaymentProvidersText.WEBHOOK_NOT_GENERATED, state.message)
            assertEquals(2, source.reads.size, "relê a configuração")
            source.webhookFailureAfterWrite = true
            generated(state)
            assertEquals(2, source.webhookGenerations.size)
            assertEquals(PaymentProvidersText.WEBHOOK_UNCONFIRMED, state.message)
            assertNull(state.webhookSecret)
        }

    @Test
    fun preconditionFailedOnWebhookSecretRereadsAndWarns() =
        runTest {
            val source = FakePaymentProvidersSource()
            source.writeFailure = ApiError.PreconditionFailed(null)
            val state = state(source)
            generated(state)
            assertEquals(PaymentProvidersText.SETTINGS_CHANGED, state.message)
            assertNull(state.webhookSecret)
            assertEquals(2, source.reads.size)
        }

    @Test
    fun supersededRereadAfterUncertainWebhookFailureIsDiscarded() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            source.writeFailure = ApiError.Network(RuntimeException("caiu"))
            val gate = CompletableDeferred<Unit>()
            source.readGates[PSP] = gate
            generated(state)
            source.writeFailure = null
            source.settings = paymentSettings(clientId = "do-outro", environment = "PRODUCTION")
            source.etag = "\"5\""
            state.otherCode = "OUTRO"
            state.openOther()
            runCurrent()
            gate.complete(Unit)
            runCurrent()
            assertEquals("OUTRO", state.code)
            assertEquals("do-outro", state.clientId, "a releitura do código anterior não preenche o novo")
            assertNull(state.message, "o aviso do código anterior não aparece no novo")
            saved(state)
            assertEquals("OUTRO", source.updates.single().first)
            assertEquals("\"5\"", source.updates.single().third)
        }

    @Test
    fun webhookSecretDialogSaysWhichProvider() =
        runTest {
            val state = state(FakePaymentProvidersSource())
            generated(state)
            assertEquals(PSP, state.webhookSecret?.provider)
            assertFalse(WEBHOOK_SECRET in state.webhookSecret.toString())
        }

    @Test
    fun pendingEditsBlockWebhookGenerationAndKeepWhatWasTyped() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            assertNull(state.webhookBlockedReason)
            state.clientSecret = MARK_SECRET
            assertEquals(PaymentProvidersText.WEBHOOK_PENDING_EDITS, state.webhookBlockedReason)
            generated(state)
            assertTrue(source.webhookGenerations.isEmpty())
            assertEquals(MARK_SECRET, state.clientSecret, "o segredo digitado não some sem aviso")
            state.clientSecret = ""
            state.enabled = !state.enabled
            assertEquals(PaymentProvidersText.WEBHOOK_PENDING_EDITS, state.webhookBlockedReason)
            state.enabled = !state.enabled
            state.clientId = "outro"
            assertEquals(PaymentProvidersText.WEBHOOK_PENDING_EDITS, state.webhookBlockedReason)
        }

    @Test
    fun webhookResponseWithoutETagRereadsTheVersion() =
        runTest {
            val source = FakePaymentProvidersSource()
            source.webhookEtagMissing = true
            val state = state(source)
            generated(state)
            assertEquals(WEBHOOK_SECRET, state.webhookSecret?.value, "o segredo gerado não se perde")
            assertEquals(2, source.reads.size, "relê a versão")
            state.closeWebhookSecret()
            saved(state)
            assertEquals("\"2\"", source.updates.single().third)
        }

    @Test
    fun webhookSecretNeverReachesLogsOrPreferences() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/payment-providers") { exchange ->
            val webhook = exchange.requestURI.path.endsWith("webhook-secret")
            val bytes = if (webhook) """{"secret":"$WEBHOOK_SECRET"}""" else SETTINGS_BODY
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.responseHeaders.add("ETag", "\"2\"")
            exchange.sendResponseHeaders(if (webhook) 201 else 200, bytes.toByteArray().size.toLong())
            exchange.responseBody.use { it.write(bytes.toByteArray()) }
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
                        val source = checkNotNull(connection.paymentProvidersSource())
                        runBlocking {
                            val state = PaymentProviderSettingsState(source, this, MANAGER)
                            settle()
                            state.requestWebhookSecret()
                            state.confirmWebhook()
                            settle()
                            received = state.webhookSecret?.value
                            state.closeWebhookSecret()
                            state.close()
                        }
                    }
                }
            val stored = node.keys().joinToString(" ") { "$it=${node.get(it, "")}" } + node.keys().joinToString()
            assertEquals(WEBHOOK_SECRET, received, "o estado recebeu o segredo")
            assertTrue(node.keys().isNotEmpty(), "o nó de preferências recebeu gravações")
            assertFalse(WEBHOOK_SECRET in logged, "segredo no log")
            assertFalse(WEBHOOK_SECRET in stored, "segredo nas preferências")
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
}
