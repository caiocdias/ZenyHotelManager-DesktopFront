package com.zeny.desktop.app.management

import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val VALID_PASSWORD = "Provisoria#2026"
private const val MARK_SECRET_PASSWORD = "Marcador-Senha-9X7"
private const val MARK_SECRET_PIN = "73914"

/** Ataque do testador ao formulário de usuário e à redefinição de senha e PIN (M7 E05): bordas e segredos. */
@OptIn(ExperimentalCoroutinesApi::class)
class UserFormStateAtaqueTest {
    private fun TestScope.form(
        source: AccessSource,
        userId: String? = null,
        approve: UserApprove = { it.run(null) },
    ) = UserFormState(source, backgroundScope, MANAGER_SESSION, userId, approve).also { runCurrent() }

    private fun TestScope.reset(
        source: AccessSource,
        kind: SecretKind,
        approve: ResetApprove = { it.run(null) },
    ) = SecretResetState(source, backgroundScope, ResetTarget(kind, USER_BIA, "Bia"), MANAGER_SESSION, approve)

    private fun UserFormState.fill(
        login: String = "carla.dias",
        name: String = "Carla Dias",
        password: String = VALID_PASSWORD,
        confirm: String = password,
    ) {
        this.login = login
        this.name = name
        this.password = password
        this.passwordConfirm = confirm
    }

    private fun UserFormState.secrets() = listOf(password, passwordConfirm, pin, pinConfirm)

    @Test
    fun pinConfirmationWithoutPinIsALocalError() =
        runTest {
            val source = FakeAccessSource()
            val state = form(source)
            state.fill()
            state.pinConfirm = "1234"

            state.create()
            runCurrent()

            assertTrue(source.userCalls.isEmpty())
            assertNotNull(state.fieldErrors["pin"])
        }

    @Test
    fun createFieldEdgesAreCheckedBeforeTheNetwork() =
        runTest {
            val refused =
                listOf<UserFormState.() -> Unit>(
                    { fill(login = "a".repeat(101)) },
                    { fill(login = "joão") },
                    { fill(login = " carla") },
                    { fill(name = "   ") },
                    { fill(name = "n".repeat(201)) },
                    { fill(password = "p".repeat(129)) },
                    { fill(password = VALID_PASSWORD, confirm = "$VALID_PASSWORD ") },
                    {
                        fill()
                        pin = "123"
                        pinConfirm = "123"
                    },
                    {
                        fill()
                        pin = "123456789"
                        pinConfirm = "123456789"
                    },
                    {
                        fill()
                        pin = "１２３４"
                        pinConfirm = "１２３４"
                    },
                )
            refused.forEachIndexed { index, setup ->
                val source = FakeAccessSource()
                val state = form(source)
                state.setup()
                state.create()
                runCurrent()
                assertTrue(source.userCalls.isEmpty(), "caso $index foi à rede")
                assertTrue(state.fieldErrors.isNotEmpty(), "caso $index sem mensagem")
            }

            val source = FakeAccessSource()
            val state = form(source)
            state.fill(login = "a".repeat(100), name = "  ${"n".repeat(200)}  ", password = "p".repeat(128))
            state.pin = "12345678"
            state.pinConfirm = "12345678"
            state.create()
            runCurrent()
            val sent = assertNotNull(source.userCalls.single().create)
            assertEquals("a".repeat(100), sent.login)
            assertEquals("n".repeat(200), sent.name, "o nome vai sem os espaços das pontas")
            assertEquals("12345678", sent.pin)
        }

    @Test
    fun validationMessagesNeverRepeatTheSecrets() =
        runTest {
            val source = FakeAccessSource()
            val state = form(source)
            state.fill(password = MARK_SECRET_PASSWORD, confirm = "Outra-Coisa-123")
            state.pin = MARK_SECRET_PIN
            state.pinConfirm = "11111"
            state.create()
            runCurrent()

            val shown = state.fieldErrors.values.joinToString() + state.message.orEmpty() + state.toString()
            assertTrue(MARK_SECRET_PASSWORD !in shown)
            assertTrue(MARK_SECRET_PIN !in shown)
            assertTrue(source.userCalls.isEmpty())
        }

    @Test
    fun serverRefusalOnNameSaveAlsoKeepsTheNameAndOffersNoSecret() =
        runTest {
            val source = FakeAccessSource()
            val state = form(source, USER_BIA)
            source.failWith = ApiError.Problem(403, "ADMINISTRATOR_REQUIRED", null, emptyList())
            state.name = "Bia Souza"
            state.saveName()
            runCurrent()

            assertEquals("Bia Souza", state.name)
            assertEquals("Esta ação exige um administrador.", state.message)
            assertEquals(listOf("", "", "", ""), state.secrets())
        }

    /**
     * O teste existente `UserFormStateTest.cancelledApprovalKeepsTheFormButNotTheSecrets` promete no nome que os
     * segredos não ficam depois da aprovação cancelada, mas não afirma isso. Aqui a promessa é conferida: a escrita foi
     * recusada pelo servidor (`APPROVAL_REQUIRED`) e o design manda esvaziar senha e PIN "na recusa do servidor".
     */
    @Test
    fun cancelledApprovalClearsThePasswordAndPinAsTheExistingTestNamePromises() =
        runTest {
            val source = FakeAccessSource().apply { needsApproval = true }
            val coordinator = ApprovalCoordinator({ _, _ -> "tok" }, emptyFlow(), backgroundScope)
            val state = form(source, approve = { coordinator.run(it) })
            state.fill(password = MARK_SECRET_PASSWORD)
            state.pin = MARK_SECRET_PIN
            state.pinConfirm = MARK_SECRET_PIN
            state.create()
            runCurrent()
            coordinator.cancel()
            runCurrent()

            assertEquals("carla.dias", state.login, "o resto do formulário fica")
            assertEquals(listOf("", "", "", ""), state.secrets(), "senha e PIN ficaram preenchidos após a recusa")
        }

    @Test
    fun cancelledApprovalOfAResetClearsTheSecret() =
        runTest {
            val source = FakeAccessSource().apply { needsApproval = true }
            val coordinator = ApprovalCoordinator({ _, _ -> "tok" }, emptyFlow(), backgroundScope)
            val state = reset(source, SecretKind.PIN) { coordinator.run(it) }
            state.secret = MARK_SECRET_PIN
            state.confirmation = MARK_SECRET_PIN
            state.submit()
            runCurrent()
            coordinator.cancel()
            runCurrent()

            assertEquals("" to "", state.secret to state.confirmation, "o PIN ficou preenchido após a recusa")
        }

    @Test
    fun resetEdgesAreCheckedBeforeTheNetwork() =
        runTest {
            val refused =
                listOf(
                    SecretKind.PASSWORD to ("p".repeat(11) to "p".repeat(11)),
                    SecretKind.PASSWORD to ("p".repeat(129) to "p".repeat(129)),
                    SecretKind.PASSWORD to (VALID_PASSWORD to VALID_PASSWORD.uppercase()),
                    SecretKind.PIN to ("123" to "123"),
                    SecretKind.PIN to ("1234 " to "1234 "),
                    SecretKind.PIN to ("" to ""),
                    SecretKind.PIN to ("1234" to "12345"),
                )
            for ((kind, values) in refused) {
                val source = FakeAccessSource()
                val state = reset(source, kind)
                state.secret = values.first
                state.confirmation = values.second
                state.submit()
                runCurrent()
                assertTrue(source.userCalls.isEmpty(), "$kind '${values.first}' foi à rede")
                val error = assertNotNull(state.error)
                if (values.first.isNotBlank()) assertTrue(values.first !in error)
            }
            val accepted = listOf(SecretKind.PASSWORD to "p".repeat(12), SecretKind.PIN to "12345678")
            for ((kind, value) in accepted) {
                val source = FakeAccessSource()
                val state = reset(source, kind)
                state.secret = value
                state.confirmation = value
                state.submit()
                runCurrent()
                assertEquals(value, source.userCalls.single().secret)
                assertNull(state.error)
                assertEquals("" to "", state.secret to state.confirmation, "o sucesso esvazia")
            }
        }

    @Test
    fun resetIsSentOncePerClickWhileInFlight() =
        runTest {
            val source = FakeAccessSource()
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            source.gate = gate
            val state = reset(source, SecretKind.PASSWORD)
            state.secret = VALID_PASSWORD
            state.confirmation = VALID_PASSWORD
            state.submit()
            runCurrent()
            state.submit()
            state.submit()
            gate.complete(Unit)
            runCurrent()

            assertEquals(1, source.userCalls.size)
        }
}
