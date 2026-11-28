package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.HotelVersion
import com.zeny.desktop.sdk.model.EarlyLateDto
import com.zeny.desktop.sdk.model.PolicySettingsDto
import com.zeny.desktop.sdk.model.TaxSettingsDto
import de.quati.kotlin.util.Option
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ataque aos valores: pontos percentuais, dinheiro sem `Double`, `HH:mm` e os nomes de campo do servidor. */
@OptIn(ExperimentalCoroutinesApi::class)
class HotelValoresAtaqueTest {
    private fun TestScope.taxes(source: FakeHotelSettingsSource) =
        HotelTaxState(source, backgroundScope, setOf(HOTEL_SETTINGS_READ, HOTEL_SETTINGS_MANAGE)).also { runCurrent() }

    private fun TestScope.policies(source: FakeHotelSettingsSource) =
        HotelPoliciesState(source, backgroundScope, setOf(HOTEL_SETTINGS_READ, HOTEL_SETTINGS_MANAGE))
            .also { runCurrent() }

    private fun TestScope.sendTaxes(
        state: HotelTaxState,
        source: FakeHotelSettingsSource,
    ): TaxSettingsDto? {
        val before = source.taxUpdates.size
        state.save()
        runCurrent()
        return if (source.taxUpdates.size > before) source.taxUpdates.last().first else null
    }

    private fun TestScope.sendPolicies(
        state: HotelPoliciesState,
        source: FakeHotelSettingsSource,
    ): PolicySettingsDto? {
        val before = source.policyUpdates.size
        state.save()
        runCurrent()
        return if (source.policyUpdates.size > before) source.policyUpdates.last().first else null
    }

    private fun refused(
        field: String,
        code: String,
    ) = ApiError.Problem(400, code, null, listOf(FieldError(field, code, "msg $field")))

    @Test
    fun percentInputsAreInPercentagePointsAndNeverScaled() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = taxes(source)
            val cases =
                mapOf(
                    "10" to "10",
                    "10%" to "10",
                    " 10 % " to "10",
                    "10,5" to "10.5",
                    "0,0001" to "0.0001",
                    "999,9999" to "999.9999",
                    "0" to "0",
                    "007" to "7",
                    "100" to "100",
                )
            for ((typed, expected) in cases) {
                state.serviceChargeRate = typed
                val sent = sendTaxes(state, source)
                assertEquals(expected, sent?.serviceChargeRate, "'$typed' vai como ponto percentual")
            }
        }

    @Test
    fun ambiguousOrMalformedPercentNeverGoesToTheNetwork() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = taxes(source)
            for (bad in listOf(
                "10.5",
                "1.000,50",
                "-5",
                "+5",
                "",
                "  ",
                "%",
                "5,",
                ",5",
                "10,12345",
                "1e1",
                "dez",
                "1000",
                "10%%",
            )) {
                state.issRate = bad
                assertNull(sendTaxes(state, source), "'$bad' não pode ir à rede")
                assertEquals(HotelSettingsText.INVALID_PERCENT, state.fieldErrors[ISS_RATE], "'$bad'")
            }
            assertTrue(source.taxUpdates.isEmpty())
        }

    @Test
    fun readPercentWithOddScaleRoundTripsToTheSameNumber() =
        runTest {
            for (read in listOf("100.0000", "0.0000", "5.0500", "999.9999", "0.0001", "10", "-0.5000")) {
                val source = FakeHotelSettingsSource()
                source.readTaxes = {
                    HotelVersion(
                        TaxSettingsDto(
                            issRate = read,
                            serviceChargeRate = read,
                            tourismFeePerPersonNight = Option.Some(null),
                        ),
                        "\"t\"",
                    )
                }
                val state = taxes(source)
                val sent = sendTaxes(state, source)
                if (read.startsWith("-")) {
                    // O servidor nunca devolve negativo, mas se vier a tela não pode "consertar" em silêncio.
                    assertNull(sent, "negativo lido não é reenviado como se fosse válido")
                } else {
                    assertEquals(0, BigDecimal(read).compareTo(BigDecimal(sent!!.issRate)), "ISS $read")
                    assertEquals(0, BigDecimal(read).compareTo(BigDecimal(sent.serviceChargeRate)), "serviço $read")
                }
            }
        }

    @Test
    fun tourismFeeBlankIsExplicitNullAndMoneyIsExact() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = taxes(source)
            state.tourismFee = ""
            assertEquals(
                Option.Some(null),
                sendTaxes(state, source)?.tourismFeePerPersonNight,
                "vazio = null explícito",
            )
            state.tourismFee = "   "
            assertEquals(Option.Some(null), sendTaxes(state, source)?.tourismFeePerPersonNight)
            val cases =
                mapOf(
                    "1.000,50" to "1000.50",
                    "0,05" to "0.05",
                    "3,5" to "3.50",
                    "123.456.789,99" to "123456789.99",
                )
            for ((typed, expected) in cases) {
                state.tourismFee = typed
                assertEquals(Option.Some(expected), sendTaxes(state, source)?.tourismFeePerPersonNight, typed)
            }
            for (bad in listOf("abc", "1,234", "10%", "R$ 1,00,00")) {
                state.tourismFee = bad
                assertNull(sendTaxes(state, source), "'$bad'")
                assertTrue(TOURISM_FEE in state.fieldErrors)
            }
        }

    @Test
    fun tourismFeeReadAsNullShowsBlankAndRoundTripsAsNull() =
        runTest {
            val source = FakeHotelSettingsSource()
            source.readTaxes = {
                HotelVersion(TaxSettingsDto("2.5000", "10.0000", Option.Some(null)), "\"t\"")
            }
            val state = taxes(source)
            assertEquals("", state.tourismFee)
            assertEquals(Option.Some(null), sendTaxes(state, source)?.tourismFeePerPersonNight)
        }

    @Test
    fun earlyLateFeesRoundTripExactlyAndNegativeOrBlankAreRefusedLocally() =
        runTest {
            for (fee in listOf("0.00", "0.05", "1000.00", "123456789.99", "50.00")) {
                val source = FakeHotelSettingsSource()
                source.readPolicies = {
                    HotelVersion(
                        policySettings().copy(
                            earlyCheckIn = Option.Some(EarlyLateDto(fee = fee, limitTime = "08:00")),
                            lateCheckOut = Option.Some(EarlyLateDto(fee = fee, limitTime = "18:00")),
                        ),
                        "\"p\"",
                    )
                }
                val state = policies(source)
                val sent = sendPolicies(state, source)
                assertEquals(fee, (sent?.earlyCheckIn as Option.Some).value?.fee, "early $fee")
                assertEquals(fee, (sent.lateCheckOut as Option.Some).value?.fee, "late $fee")
            }
            val source = FakeHotelSettingsSource()
            val state = policies(source)
            for (bad in listOf("-0,01", "-1", "", "1,234", "abc", "10%")) {
                state.lateFee = bad
                assertNull(sendPolicies(state, source), "'$bad'")
                assertTrue(LATE_FEE in state.fieldErrors, "'$bad'")
            }
        }

    @Test
    fun hourMinuteIsStrictForEveryTimeField() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = policies(source)
            for (bad in listOf(
                "25:00",
                "24:00",
                "1300",
                "13:00:30",
                "13:00:00",
                "7:5",
                "7:05",
                "13:60",
                "13.00",
                "ab:cd",
                "-1:00",
                "13:0",
            )) {
                state.checkOutTime = bad
                state.earlyLimit = bad
                state.lateLimit = bad
                assertNull(sendPolicies(state, source), "'$bad'")
                assertEquals(
                    setOf(CHECK_OUT_TIME, EARLY_LIMIT, LATE_LIMIT),
                    state.fieldErrors.keys,
                    "'$bad' recusado nos três campos",
                )
            }
            state.checkOutTime = " 11:30 "
            state.earlyLimit = "00:00"
            state.lateLimit = "23:59"
            val sent = sendPolicies(state, source)
            assertEquals("11:30", sent?.checkOutTime)
            assertEquals("00:00", (sent?.earlyCheckIn as Option.Some).value?.limitTime)
            assertEquals("23:59", (sent.lateCheckOut as Option.Some).value?.limitTime)
        }

    @Test
    fun serverFieldNamesOfEarlyAndLateMapToTheirFields() =
        runTest {
            // Nomes reais do servidor: HotelPolicy.kt (checkEarlyLate) e HotelDomainTest ("lateCheckOut.limitTime").
            val names =
                mapOf(
                    "earlyCheckIn.limitTime" to EARLY_LIMIT,
                    "earlyCheckIn.fee" to EARLY_FEE,
                    "lateCheckOut.limitTime" to LATE_LIMIT,
                    "lateCheckOut.fee" to LATE_FEE,
                    "checkInTime" to CHECK_IN_TIME,
                    "cleaningWindowMinutes" to CLEANING_WINDOW,
                    "childMaxAge" to CHILD_MAX_AGE,
                )
            for ((server, local) in names) {
                assertEquals(server, local, "constante do app igual ao nome do contrato do servidor")
                val source = FakeHotelSettingsSource()
                val state = policies(source)
                source.updatePolicies = { _, _ -> throw refused(server, "EARLY_CHECK_IN_INVALID") }
                state.save()
                runCurrent()
                assertEquals(setOf(server), state.fieldErrors.keys, "o erro de '$server' vai ao campo dele")
                assertNull(state.message, "com todos os erros em campo conhecido não sobra mensagem solta")
                assertFalse(state.staleOffered)
            }
        }

    @Test
    fun unknownServerFieldKeepsTheMessageAndTheTypedValues() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = policies(source)
            state.stayText = "meu texto"
            source.updatePolicies = { _, _ -> throw refused("campoQueNaoExiste", "X") }
            state.save()
            runCurrent()
            assertTrue(state.fieldErrors.isEmpty())
            assertTrue(state.message != null, "erro sem campo conhecido aparece como mensagem")
            assertEquals("meu texto", state.stayText)
        }

    @Test
    fun staleOnEachResourceOffersReloadAndNeverResends() =
        runTest {
            val source = FakeHotelSettingsSource()
            source.updateTaxes = { _, _ -> throw ApiError.PreconditionFailed("x") }
            source.updatePolicies = { _, _ -> throw ApiError.PreconditionFailed("x") }
            source.updateOperational = { _, _ -> throw ApiError.PreconditionFailed("x") }
            val tax = taxes(source)
            val policy = policies(source)
            val operational =
                HotelOperationalState(source, backgroundScope, setOf(HOTEL_SETTINGS_READ, HOTEL_SETTINGS_MANAGE))
                    .also { runCurrent() }

            tax.save()
            policy.save()
            operational.save()
            runCurrent()
            assertTrue(tax.staleOffered && policy.staleOffered && operational.staleOffered)
            repeat(3) {
                tax.save()
                policy.save()
                operational.save()
                runCurrent()
            }
            assertEquals(1, source.taxUpdates.size, "412 não reenvia sozinho nem com novo save")
            assertEquals(1, source.policyUpdates.size)
            assertEquals(1, source.operationalUpdates.size)
            assertFalse(tax.canSave || policy.canSave || operational.canSave)
        }

    @Test
    fun staleEtagFromTheFirstReadIsNeverReusedAfterReload() =
        runTest {
            val source = FakeHotelSettingsSource()
            val tax = taxes(source)
            val policy = policies(source)
            source.updateTaxes = { _, _ -> throw ApiError.PreconditionFailed(null) }
            tax.save()
            runCurrent()
            assertEquals("\"t1\"", source.taxUpdates.single().second)
            // Outra pessoa alterou: a releitura traz a versão nova; o salvamento seguinte usa só ela.
            source.readTaxes = { HotelVersion(TaxSettingsDto("3.0000", "11.0000", Option.Some(null)), "\"t9\"") }
            source.updateTaxes = { value, _ -> HotelVersion(value, "\"t10\"") }
            tax.reload()
            runCurrent()
            assertEquals("11", tax.serviceChargeRate, "a releitura descarta a edição velha")
            assertEquals(sendTaxes(tax, source)?.serviceChargeRate, "11")
            assertEquals("\"t9\"", source.taxUpdates.last().second)
            sendTaxes(tax, source)
            assertEquals("\"t10\"", source.taxUpdates.last().second, "depois de salvar vale a versão devolvida")
            // A outra aba segue com a versão dela, independente da primeira.
            sendPolicies(policy, source)
            assertEquals("\"p1\"", source.policyUpdates.last().second)
        }
}
