package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SECRET = "Senha#Ataque-7781"
private const val VALID_CPF = "52998224725"

/** Ataques à aba "Configuração" da FNRH: duplo disparo, CPF mascarado ou CNPJ digitado, segredos na falha. */
@OptIn(ExperimentalCoroutinesApi::class)
class FnrhSettingsAtaqueTest {
    private fun TestScope.state(source: FakeFnrhSource) =
        FnrhSettingsState(source, backgroundScope, setOf(FNRH_SETTINGS_MANAGE)).also { runCurrent() }

    @Test
    fun doubleSaveBeforeTheResponseSendsOnePut() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.defaultCpf = VALID_CPF
            state.save()
            state.defaultCpf = VALID_CPF
            state.save()
            runCurrent()
            assertEquals(1, source.updates.size)
        }

    @Test
    fun doubleConfirmOfClearSendsOneRequest() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.requestClear()
            state.confirm()
            state.confirm()
            state.requestClear()
            runCurrent()
            assertEquals(1, source.clears.size)
        }

    @Test
    fun maskedCpfTypedBackIsRefusedAndNeverSent() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.defaultCpf = "***.***.***-25"
            state.save()
            runCurrent()
            assertNotNull(state.fieldErrors[DEFAULT_REQUESTER_CPF])
            assertTrue(source.updates.isEmpty())
        }

    @Test
    fun cnpjTypedAsDefaultCpfIsRefused() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.defaultCpf = "11.222.333/0001-81"
            state.save()
            runCurrent()
            assertNotNull(state.fieldErrors[DEFAULT_REQUESTER_CPF])
            assertTrue(source.updates.isEmpty())
        }

    @Test
    fun removeCheckedWinsOverATypedCpfAndNothingTypedIsSent() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.removeDefaultCpf = true
            state.defaultCpf = VALID_CPF
            state.save()
            runCurrent()
            assertNull(
                source.updates
                    .single()
                    .second.defaultRequesterCpf,
            )
            assertEquals("", state.defaultCpf)
        }

    @Test
    fun refusedLocalValidationKeepsNoServerRequestAndDoesNotLeakPasswordToMessages() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.password = SECRET
            state.defaultCpf = "123"
            state.save()
            runCurrent()
            assertTrue(source.updates.isEmpty())
            val shown = listOfNotNull(state.message, state.error) + state.fieldErrors.values
            assertTrue(shown.none { it.contains(SECRET) })
        }

    @Test
    fun staleOnClearAlsoDropsTypedSecretsAndRereadsOnce() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.password = SECRET
            state.defaultCpf = VALID_CPF
            source.writeFailure = ApiError.PreconditionFailed(null)
            state.requestClear()
            state.confirm()
            runCurrent()
            assertEquals("", state.password)
            assertEquals("", state.defaultCpf)
            assertEquals(2, source.settingsReads)
            assertEquals(FnrhText.SETTINGS_CHANGED, state.message)
        }

    @Test
    fun saveSendsTheEtagReadAndAfterStaleTheNewOne() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.defaultCpf = VALID_CPF
            source.writeFailure = ApiError.PreconditionFailed(null)
            state.save()
            runCurrent()
            source.etag = "\"9\""
            state.reload()
            runCurrent()
            source.writeFailure = null
            state.defaultCpf = VALID_CPF
            state.save()
            runCurrent()
            assertEquals("\"1\"", source.updates.first().first)
            assertEquals("\"9\"", source.updates.last().first)
        }

    @Test
    fun whitespacePasswordIsNeverSent() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.defaultCpf = VALID_CPF
            state.password = "   "
            state.save()
            runCurrent()
            assertNull(
                source.updates
                    .single()
                    .second.password,
            )
        }
}
