package com.zeny.desktop.app.management

import com.sun.net.httpserver.HttpServer
import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.PreferencesSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CreateUserInput
import com.zeny.desktop.core.facade.PasswordReset
import com.zeny.desktop.core.facade.PinReset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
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

private const val MARK_PASSWORD = "Marcador#Senha-7741"
private const val MARK_PASSWORD_2 = "Marcador#Senha-9902"
private const val MARK_PIN = "73519264"
private const val MARK_PIN_2 = "58120473"

@OptIn(ExperimentalCoroutinesApi::class)
class UsersStateTest {
    private fun TestScope.users(
        source: AccessSource,
        permissions: Set<String> = MANAGER_SESSION,
        approve: UserApprove = { it.run(null) },
        approveReset: ResetApprove = { it.run(null) },
    ) = UsersState(source, backgroundScope, permissions, approve, approveReset).also { runCurrent() }

    private fun UsersState.user(id: String) = items.first { it.id.toString() == id }

    @Test
    fun listShowsActiveByDefaultAndInactiveOnDemand() =
        runTest {
            val state = users(FakeAccessSource())
            assertEquals(listOf(USER_ADMIN, USER_BIA), state.visible.map { it.id.toString() })
            state.showInactive = true
            assertEquals(listOf(USER_ADMIN, USER_BIA, USER_OLD), state.visible.map { it.id.toString() })

            assertEquals(listOf("administrador", "PIN definido"), state.badgesOf(state.user(USER_ADMIN)))
            val bia = state.badgesOf(state.user(USER_BIA))
            assertEquals("troca de senha pendente", bia[0])
            assertEquals("bloqueado até 28/11/2026 12:30", bia[1])
            assertEquals("Gerente, Recepção antiga (inativo)", state.rolesOf(state.user(USER_BIA)))
            assertEquals("Sem perfis", state.rolesOf(state.user(USER_OLD)))
            assertEquals(emptyList(), state.badgesOf(state.user(USER_OLD)))
        }

    @Test
    fun createSendsEveryFieldAndReloads() =
        runTest {
            val source = FakeAccessSource()
            val state = users(source)
            state.startCreate()
            runCurrent()
            val form = assertNotNull(state.form)
            // Só os perfis ativos são oferecidos na criação.
            assertEquals(listOf(ROLE_ADMIN, ROLE_MANAGER), form.roleChoices.map { it.id })
            form.login = "carla.dias"
            form.name = " Carla Dias "
            form.password = MARK_PASSWORD
            form.passwordConfirm = MARK_PASSWORD
            form.toggleRole(ROLE_MANAGER)
            val reads = source.userListReads
            form.create()
            runCurrent()

            val call = source.userCalls.single()
            assertEquals("create", call.kind)
            assertEquals("carla.dias", call.create?.login)
            assertEquals("Carla Dias", call.create?.name)
            assertEquals(MARK_PASSWORD, call.create?.password)
            assertNull(call.create?.pin)
            assertEquals(listOf(ROLE_MANAGER), call.create?.roleIds)
            assertNull(state.form)
            assertEquals(UsersText.CREATED, state.message)
            assertEquals(reads + 1, source.userListReads)
            assertTrue(state.items.any { it.login == "carla.dias" })

            state.startCreate()
            runCurrent()
            val withPin = assertNotNull(state.form)
            withPin.login = "dani"
            withPin.name = "Dani"
            withPin.password = MARK_PASSWORD
            withPin.passwordConfirm = MARK_PASSWORD
            withPin.pin = "4829"
            withPin.pinConfirm = "4829"
            withPin.create()
            runCurrent()
            assertEquals(
                "4829",
                source.userCalls
                    .last()
                    .create
                    ?.pin,
            )
            assertEquals(
                emptyList(),
                source.userCalls
                    .last()
                    .create
                    ?.roleIds,
            )
        }

    @Test
    fun deactivatingTheLastAdministratorShowsTheRefusal() =
        runTest {
            val source = FakeAccessSource()
            val state = users(source)
            state.askToggle(state.user(USER_ADMIN))
            source.failWith = ApiError.Problem(409, "LAST_ADMINISTRATOR", null, emptyList())
            state.confirmToggle()
            runCurrent()
            assertEquals("Não é possível remover o último administrador.", state.message)
            assertTrue(state.user(USER_ADMIN).active)
            assertTrue(state.visible.any { it.id.toString() == USER_ADMIN })
            assertFalse(state.busy)
        }

    @Test
    fun deactivateAndReactivateAskConfirmationAndReload() =
        runTest {
            val source = FakeAccessSource()
            val state = users(source)
            state.askToggle(state.user(USER_BIA))
            assertNotNull(state.pendingToggle)
            state.cancelToggle()
            runCurrent()
            assertEquals(emptyList(), source.userCalls)

            state.askToggle(state.user(USER_BIA))
            state.confirmToggle()
            runCurrent()
            assertEquals("deactivate", source.userCalls.single().kind)
            assertEquals(UsersText.DEACTIVATED, state.message)
            assertFalse(state.visible.any { it.id.toString() == USER_BIA })

            state.showInactive = true
            state.askToggle(state.user(USER_BIA))
            state.confirmToggle()
            runCurrent()
            assertEquals("reactivate", source.userCalls.last().kind)
            assertTrue(state.user(USER_BIA).active)
        }

    @Test
    fun approvalRequiredRetriesOnceWithTheToken() =
        runTest {
            val source = FakeAccessSource().apply { needsApproval = true }
            val coordinator = ApprovalCoordinator({ _, _ -> "tok" }, emptyFlow(), backgroundScope)
            val state = users(source, approve = { coordinator.run(it) }, approveReset = { coordinator.run(it) })
            state.askToggle(state.user(USER_BIA))
            state.confirmToggle()
            runCurrent()
            assertNotNull(coordinator.dialog)
            coordinator.login = "admin"
            coordinator.pin = "1234"
            coordinator.reason = "Saída da funcionária"
            coordinator.confirm()
            runCurrent()
            assertEquals(listOf<String?>(null, "tok"), source.userCalls.map { it.token })
            assertFalse(state.user(USER_BIA).active)

            state.askReset(state.user(USER_ADMIN), SecretKind.PIN)
            val reset = assertNotNull(state.reset)
            reset.secret = MARK_PIN
            reset.confirmation = MARK_PIN
            reset.submit()
            runCurrent()
            assertNotNull(coordinator.dialog)
            coordinator.cancel()
            runCurrent()
            assertEquals(listOf<String?>(null, "tok", null), source.userCalls.map { it.token })
            assertNotNull(state.reset)
        }

    @Test
    fun resetPasswordAndPinValidateAndConfirm() =
        runTest {
            val source = FakeAccessSource()
            val state = users(source)
            state.askReset(state.user(USER_BIA), SecretKind.PASSWORD)
            val password = assertNotNull(state.reset)
            password.secret = "onzeletras1"
            password.confirmation = "onzeletras1"
            password.submit()
            assertEquals(UsersText.PASSWORD_INVALID, password.error)
            password.secret = MARK_PASSWORD
            password.confirmation = MARK_PASSWORD_2
            password.submit()
            assertEquals(UsersText.PASSWORD_MISMATCH, password.error)
            runCurrent()
            assertEquals(emptyList(), source.userCalls)
            password.confirmation = MARK_PASSWORD
            password.submit()
            runCurrent()
            assertEquals("password" to MARK_PASSWORD, source.userCalls.single().let { it.kind to it.secret })
            assertEquals(UsersText.PASSWORD_RESET_DONE, state.message)
            assertNull(state.reset)
            assertEquals("", password.secret)

            state.askReset(state.user(USER_BIA), SecretKind.PIN)
            val pin = assertNotNull(state.reset)
            pin.secret = "12a4"
            pin.confirmation = "12a4"
            pin.submit()
            assertEquals(UsersText.PIN_INVALID, pin.error)
            assertFalse(pin.error.orEmpty().contains("12a4"))
            pin.secret = MARK_PIN
            pin.confirmation = "00000000"
            pin.submit()
            assertEquals(UsersText.PIN_MISMATCH, pin.error)
            pin.confirmation = MARK_PIN
            pin.submit()
            runCurrent()
            assertEquals("pin" to MARK_PIN, source.userCalls.last().let { it.kind to it.secret })
            assertEquals(UsersText.PIN_RESET_DONE, state.message)
            assertEquals(2, source.userCalls.size)
        }

    @Test
    fun secretFieldsAreClearedAfterRefusalAndClose() =
        runTest {
            val source = FakeAccessSource()
            val state = users(source)
            state.askReset(state.user(USER_BIA), SecretKind.PASSWORD)
            val reset = assertNotNull(state.reset)
            reset.secret = MARK_PASSWORD
            reset.confirmation = MARK_PASSWORD
            source.failWith = ApiError.Problem(403, "ADMINISTRATOR_REQUIRED", null, emptyList())
            reset.submit()
            runCurrent()
            assertEquals("Esta ação exige um administrador.", reset.message)
            assertEquals("" to "", reset.secret to reset.confirmation)

            reset.secret = MARK_PASSWORD
            state.closeReset()
            assertNull(state.reset)
            assertEquals("", reset.secret)

            // Reabrir, e depois a troca de sessão (o state inteiro fecha): nada vem preenchido.
            state.askReset(state.user(USER_BIA), SecretKind.PIN)
            val reopened = assertNotNull(state.reset)
            assertEquals("" to "", reopened.secret to reopened.confirmation)
            reopened.secret = MARK_PIN
            state.startCreate()
            runCurrent()
            val form = assertNotNull(state.form)
            form.password = MARK_PASSWORD
            form.pin = MARK_PIN
            state.close()
            assertEquals("", reopened.secret)
            assertEquals(listOf("", ""), listOf(form.password, form.pin))
        }

    @Test
    fun readOnlyWithoutManagePermission() =
        runTest {
            val source = FakeAccessSource()
            val state = users(source, permissions = setOf(P_USERS_READ))
            assertFalse(state.canManage)
            state.startCreate()
            state.askReset(state.user(USER_BIA), SecretKind.PASSWORD)
            state.askToggle(state.user(USER_BIA))
            assertNull(state.form)
            assertNull(state.reset)
            assertNull(state.pendingToggle)
            state.confirmToggle()
            runCurrent()
            assertEquals(emptyList(), source.userCalls)
            state.open(state.user(USER_BIA))
            runCurrent()
            assertTrue(assertNotNull(state.form).readOnly)
        }

    /** Guarda a saída de log do app e do `core` (o `java.util.logging`, o único logger do projeto) e a saída padrão. */
    private class Capture : Handler() {
        val lines = mutableListOf<String>()

        override fun publish(record: LogRecord) {
            val parts = listOfNotNull(record.message, record.parameters?.joinToString(), record.thrown?.toString())
            lines += parts.joinToString(" ")
        }

        override fun flush() = Unit

        override fun close() = Unit
    }

    /** Roda [block] guardando o que o app e o `core` mandam ao `java.util.logging` e à saída padrão. */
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
    fun secretStatesNeverPrintTheValuesAndTheFakeSourceRunStaysSilent() =
        runTest {
            val source = FakeAccessSource()
            val state = users(source)
            val printed = mutableListOf<Any>(state, PasswordReset(MARK_PASSWORD_2), PinReset(MARK_PIN_2))
            val logged =
                captured {
                    state.startCreate()
                    runCurrent()
                    val form = assertNotNull(state.form)
                    printed += form
                    form.login = "carla.dias"
                    form.name = "Carla Dias"
                    form.password = MARK_PASSWORD
                    form.passwordConfirm = MARK_PASSWORD
                    form.pin = MARK_PIN
                    form.pinConfirm = MARK_PIN
                    printed += form
                    form.create()
                    runCurrent()
                    printed += source.userCalls.single().create!!

                    for ((kind, value) in listOf(
                        SecretKind.PASSWORD to MARK_PASSWORD_2,
                        SecretKind.PIN to MARK_PIN_2,
                    )) {
                        state.askReset(state.user(USER_BIA), kind)
                        val reset = assertNotNull(state.reset)
                        printed += reset
                        reset.secret = value
                        reset.confirmation = value
                        printed += reset
                        reset.submit()
                        runCurrent()
                    }
                }
            val shown = printed.joinToString("\n") { it.toString() }
            listOf(MARK_PASSWORD, MARK_PASSWORD_2, MARK_PIN, MARK_PIN_2).forEach {
                assertFalse(it in logged, "segredo no log")
                assertFalse(it in shown, "segredo no toString")
            }
            assertEquals(listOf("password", "pin"), source.userCalls.drop(1).map { it.kind })
        }

    private val userJson =
        """{"active":true,"administrator":false,"createdAt":"2026-11-28T10:00:00Z","hasPin":true,
        "id":"$USER_NEW","login":"carla.dias","name":"Carla Dias","passwordChangeRequired":true,"roles":[],
        "updatedAt":"2026-11-28T10:00:00Z"}"""

    /**
     * Criar e redefinir senha e PIN pela conexão de verdade (`CoreConnection` -> `AccessFacade` -> HTTP, num servidor
     * local), com `PreferencesSettings` sobre um nó temporário de `java.util.prefs`: no fim, nem o log capturado nem o
     * nó (chaves e valores) têm os valores marcadores, e o servidor os recebeu (o teste não passa por não ter rodado).
     */
    @Test
    fun secretsNeverReachLogsOrPreferences() {
        val bodies = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/users") { exchange ->
            bodies += exchange.requestBody.use { it.readBytes().decodeToString() }
            val created = exchange.requestURI.path == "/api/v1/users"
            val bytes = if (created) userJson.toByteArray() else ByteArray(0)
            if (created) exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(if (created) 201 else 204, if (created) bytes.size.toLong() else -1)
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
                        val source = connection.accessSource()
                        runBlocking {
                            source
                                .createUser(
                                    CreateUserInput("carla.dias", "Carla Dias", MARK_PASSWORD, MARK_PIN, emptyList()),
                                ).run(null)
                            source.resetPassword(USER_NEW, PasswordReset(MARK_PASSWORD_2)).run(null)
                            source.resetPin(USER_NEW, PinReset(MARK_PIN_2)).run(null)
                        }
                    }
                }
            val stored = node.keys().joinToString(" ") { "$it=${node.get(it, "")}" } + node.keys().joinToString()
            assertTrue(node.keys().isNotEmpty(), "o nó de preferências recebeu gravações")
            val secrets = listOf(MARK_PASSWORD, MARK_PASSWORD_2, MARK_PIN, MARK_PIN_2)
            assertEquals(3, bodies.size)
            secrets.forEachIndexed { i, secret -> assertTrue(bodies.any { secret in it }, "servidor recebeu $i") }
            secrets.forEach {
                assertFalse(it in logged, "segredo no log")
                assertFalse(it in stored, "segredo nas preferências")
            }
        } finally {
            server.stop(0)
            node.removeNode()
        }
    }
}
