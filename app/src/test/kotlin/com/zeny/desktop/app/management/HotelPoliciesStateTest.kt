package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.HotelVersion
import com.zeny.desktop.sdk.model.PolicySettingsDto
import de.quati.kotlin.util.Option
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HotelPoliciesStateTest {
    private fun TestScope.state(
        source: FakeHotelSettingsSource,
        permissions: Set<String> = setOf(HOTEL_SETTINGS_READ, HOTEL_SETTINGS_MANAGE),
    ) = HotelPoliciesState(source, backgroundScope, permissions).also { runCurrent() }

    private fun TestScope.saved(
        state: HotelPoliciesState,
        source: FakeHotelSettingsSource,
    ): Pair<PolicySettingsDto, String> {
        val before = source.policyUpdates.size
        state.save()
        runCurrent()
        assertEquals(before + 1, source.policyUpdates.size, "esperava uma requisição")
        return source.policyUpdates.last()
    }

    private fun problem(
        code: String,
        status: Int = 400,
    ) = ApiError.Problem(status, code, null, emptyList())

    @Test
    fun checkInTimeChangeIsSentAsHourMinute() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            assertEquals("14:00", state.checkInTime)

            state.checkInTime = "13:00"
            val (sent, etag) = saved(state, source)

            assertEquals("\"p1\"", etag)
            assertEquals("13:00", sent.checkInTime)
            assertEquals(policySettings().copy(checkInTime = "13:00"), sent, "o resto da política lida vai de volta")

            for (bad in listOf("25:00", "1300", "13:00:30", "")) {
                state.checkInTime = bad
                state.save()
                runCurrent()
                assertEquals(1, source.policyUpdates.size, "'$bad' não vai à rede")
                assertEquals(HotelSettingsText.INVALID_TIME, state.fieldErrors["checkInTime"])
            }
        }

    @Test
    fun earlyAndLateCanBeTurnedOffAndOn() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            assertTrue(state.earlyOn)
            assertEquals("50,00", state.earlyFee)

            state.earlyOn = false
            state.lateOn = false
            val (off, _) = saved(state, source)
            assertEquals(Option.Some(null), off.earlyCheckIn, "desligado vai nulo explícito")
            assertEquals(Option.Some(null), off.lateCheckOut)

            state.earlyOn = true
            state.earlyLimit = ""
            state.earlyFee = ""
            state.save()
            runCurrent()
            assertEquals(1, source.policyUpdates.size, "ligar exige horário e preço")
            assertEquals(HotelSettingsText.INVALID_TIME, state.fieldErrors["earlyCheckIn.limitTime"])
            assertEquals(HotelSettingsText.REQUIRED, state.fieldErrors["earlyCheckIn.fee"])

            state.earlyLimit = "09:30"
            state.earlyFee = "60,5"
            val (on, _) = saved(state, source)
            assertEquals("09:30", (on.earlyCheckIn as Option.Some).value?.limitTime)
            assertEquals("60.50", (on.earlyCheckIn as Option.Some).value?.fee)
            assertEquals(Option.Some(null), on.lateCheckOut)
        }

    @Test
    fun feeInputUsesBrazilianDecimal() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)

            state.earlyFee = "50,00"
            state.lateFee = "1.234,56"
            val (sent, _) = saved(state, source)
            assertEquals("50.00", (sent.earlyCheckIn as Option.Some).value?.fee)
            assertEquals("1234.56", (sent.lateCheckOut as Option.Some).value?.fee)

            for (bad in listOf("abc", "50,001", "-5,00")) {
                state.earlyFee = bad
                state.save()
                runCurrent()
                assertEquals(1, source.policyUpdates.size, "'$bad' não vai à rede")
                assertTrue("earlyCheckIn.fee" in state.fieldErrors)
            }
        }

    @Test
    fun childAgeBandsAreSentAsTypedAndRefusalIsShown() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            assertEquals(2, state.bands.size)

            state.removeBand(0)
            state.addBand()
            state.bands.last().apply {
                label = "Pequeno"
                minAge = "0"
                maxAge = "5"
            }
            state.bands.first().apply {
                minAge = "7"
                maxAge = "11"
            }
            source.updatePolicies = { _, _ -> throw problem("CHILD_AGES_INVALID") }
            val (sent, _) = saved(state, source)

            assertEquals(listOf("Criança", "Pequeno"), sent.childAgeBands.map { it.label })
            assertEquals(listOf(7 to 11, 0 to 5), sent.childAgeBands.map { it.minAge to it.maxAge }, "sem reordenar")
            assertEquals("As idades das crianças estão inválidas.", state.fieldErrors["childAgeBands"])
            assertEquals(listOf("Criança", "Pequeno"), state.bands.map { it.label }, "mantém o digitado")
            assertFalse(state.staleOffered)
            assertTrue(state.canSave)

            state.bands.first().minAge = "x"
            state.save()
            runCurrent()
            assertEquals(1, source.policyUpdates.size, "idade que não é número não vai à rede")
            assertTrue("childAgeBands[0]" in state.fieldErrors)
        }

    @Test
    fun childAgesRefusalKeepsTheServerFieldAndMessage() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            val shapes =
                listOf(
                    "childMaxAge" to "Idade limite fora de 0 a 17.",
                    "childAgeBands[1]" to "Faixa fora do limite.",
                    "childAgeBands[0].label" to "Nome repetido.",
                    "childAgeBands" to "Faixas com buraco.",
                )
            for ((field, text) in shapes) {
                source.updatePolicies = { _, _ ->
                    throw ApiError.Problem(400, "CHILD_AGES_INVALID", null, listOf(FieldError(field, "INVALID", text)))
                }
                state.save()
                runCurrent()
                assertEquals(mapOf(field to text), state.fieldErrors, field)
                assertNull(state.message, field)
            }
        }

    @Test
    fun preconditionFailedOffersReload() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            source.updatePolicies = { _, _ -> throw ApiError.PreconditionFailed(null) }
            state.stayText = "Minha edição"
            state.save()
            runCurrent()

            assertEquals("Alguém alterou este registro. Recarregue e tente de novo.", state.message)
            assertTrue(state.staleOffered)
            assertFalse(state.canSave)
            state.save()
            runCurrent()
            assertEquals(1, source.policyUpdates.size, "a edição não é reenviada")

            source.readPolicies = { HotelVersion(policySettings().copy(stayPolicyText = "Do outro"), "\"p9\"") }
            state.reload()
            runCurrent()
            assertEquals("Do outro", state.stayText, "a edição é descartada")
            assertFalse(state.staleOffered)
            assertNull(state.message)

            source.updatePolicies = { value, _ -> HotelVersion(value, "\"p10\"") }
            val (_, etag) = saved(state, source)
            assertEquals("\"p9\"", etag)
        }

    @Test
    fun serverRefusalShowsTheMessage() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            val expected =
                mapOf(
                    "CHECK_TIMES_INCOHERENT" to "Os horários de entrada e saída são incoerentes.",
                    "CLEANING_WINDOW_TOO_LONG" to "A janela de limpeza é longa demais.",
                    "EARLY_CHECK_IN_INVALID" to "O check-in antecipado é inválido.",
                )
            expected.forEach { (code, text) ->
                source.updatePolicies = { _, _ -> throw problem(code) }
                state.save()
                runCurrent()
                assertEquals(text, state.message, code)
                assertFalse(state.staleOffered)
                assertTrue(state.canSave)
            }
        }

    @Test
    fun blankAdditionalTextGoesNullAndReadOnlyHasNoSave() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            state.additionalText = "  "
            val (sent, _) = saved(state, source)
            assertEquals(Option.Some(null), sent.additionalPolicyText, "texto adicional vazio vai nulo, nunca \"\"")

            val readOnly = state(source, setOf(HOTEL_SETTINGS_READ))
            assertFalse(readOnly.canSave)
            readOnly.save()
            runCurrent()
            assertEquals(1, source.policyUpdates.size)
        }

    @Test
    fun readFailureOffersRetry() =
        runTest {
            val source = FakeHotelSettingsSource().apply { readPolicies = { throw problem("X", 500) } }
            val state = state(source)
            assertTrue(state.error != null)
            source.readPolicies = { HotelVersion(policySettings(), "\"p1\"") }
            state.reload()
            runCurrent()
            assertNull(state.error)
            assertEquals("14:00", state.checkInTime)
        }
}
