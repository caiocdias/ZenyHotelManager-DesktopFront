package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.HotelVersion
import com.zeny.desktop.sdk.model.TaxSettingsDto
import de.quati.kotlin.util.Option
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HotelTaxStateTest {
    private fun TestScope.state(
        source: FakeHotelSettingsSource,
        permissions: Set<String> = setOf(HOTEL_SETTINGS_READ, HOTEL_SETTINGS_MANAGE),
    ) = HotelTaxState(source, backgroundScope, permissions).also { runCurrent() }

    private fun TestScope.saved(
        state: HotelTaxState,
        source: FakeHotelSettingsSource,
    ): Pair<TaxSettingsDto, String> {
        val before = source.taxUpdates.size
        state.save()
        runCurrent()
        assertEquals(before + 1, source.taxUpdates.size, "esperava uma requisição")
        return source.taxUpdates.last()
    }

    private fun problem(
        code: String,
        field: String? = null,
    ) = ApiError.Problem(
        400,
        code,
        null,
        listOfNotNull(field?.let { FieldError(it, code, "Recusado no campo $it.") }),
    )

    @Test
    fun percentInputRoundTripsWithoutScaleChange() =
        runTest {
            // Escala do contrato (openapi TaxSettingsDto; servidor Percent.kt): percentual em PONTOS, escala 4,
            // "10.0000" = 10% (não a fração 0.10). A tela mostra "10" e "2,5" e o envio volta ao mesmo valor.
            val source = FakeHotelSettingsSource()
            val state = state(source)
            assertEquals("10", state.serviceChargeRate)
            assertEquals("2,5", state.issRate)
            assertEquals("3,50", state.tourismFee)

            val (unchanged, etag) = saved(state, source)
            assertEquals("\"t1\"", etag)
            assertEquals(0, BigDecimal("10.0000").compareTo(BigDecimal(unchanged.serviceChargeRate)))
            assertEquals(0, BigDecimal("2.5000").compareTo(BigDecimal(unchanged.issRate)))
            assertEquals(Option.Some("3.50"), unchanged.tourismFeePerPersonNight)

            state.serviceChargeRate = "10,5"
            state.issRate = "5"
            val (comma, _) = saved(state, source)
            state.serviceChargeRate = "10,5%"
            val (percentSign, _) = saved(state, source)
            assertEquals("10.5", comma.serviceChargeRate)
            assertEquals(comma.serviceChargeRate, percentSign.serviceChargeRate, "10,5 e 10,5% são o mesmo decimal")
            assertEquals("5", comma.issRate, "5 não vira 0.05 nem 500")
        }

    @Test
    fun emptyAndOutOfRangePercentInputs() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)

            state.tourismFee = ""
            val (notCharged, _) = saved(state, source)
            assertEquals(Option.Some(null), notCharged.tourismFeePerPersonNight, "vazio é não cobrada (null explícito)")

            val sentBefore = source.taxUpdates.size
            for (bad in listOf("", "abc", "10,12345", "-1")) {
                state.serviceChargeRate = bad
                state.save()
                runCurrent()
                assertEquals(HotelSettingsText.INVALID_PERCENT, state.fieldErrors[SERVICE_CHARGE_RATE], "'$bad'")
            }
            state.serviceChargeRate = "10"
            state.issRate = ""
            state.save()
            runCurrent()
            assertEquals(HotelSettingsText.INVALID_PERCENT, state.fieldErrors[ISS_RATE])
            assertEquals(sentBefore, source.taxUpdates.size, "vazio e inválido não vão à rede")

            state.issRate = "150"
            val (outOfRange, _) = saved(state, source)
            assertEquals("150", outOfRange.issRate, "fora da faixa vai ao servidor, que recusa")
        }

    @Test
    fun serverRefusalShowsTheMessage() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            val messages =
                mapOf(
                    "SERVICE_CHARGE_RATE_INVALID" to "A taxa de serviço informada é inválida.",
                    "ISS_RATE_INVALID" to "A alíquota de ISS informada é inválida.",
                    "TOURISM_FEE_INVALID" to "A taxa de turismo informada é inválida.",
                )
            for ((code, message) in messages) {
                source.updateTaxes = { _, _ -> throw problem(code) }
                state.save()
                runCurrent()
                assertEquals(message, state.message, code)
                assertEquals("10", state.serviceChargeRate, "o digitado fica")
            }

            source.updateTaxes = { _, _ -> throw problem("ISS_RATE_INVALID", "issRate") }
            state.save()
            runCurrent()
            assertEquals("Recusado no campo issRate.", state.fieldErrors[ISS_RATE])
            assertFalse(state.staleOffered)
        }

    @Test
    fun preconditionFailedOffersReload() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            source.updateTaxes = { _, _ -> throw ApiError.PreconditionFailed(null) }
            state.serviceChargeRate = "12"
            state.save()
            runCurrent()

            assertEquals("Alguém alterou este registro. Recarregue e tente de novo.", state.message)
            assertTrue(state.staleOffered)
            assertFalse(state.canSave)
            state.save()
            runCurrent()
            assertEquals(1, source.taxUpdates.size, "a edição não é reenviada")

            source.readTaxes = { HotelVersion(taxValue().copy(serviceChargeRate = "7.0000"), "\"t9\"") }
            state.reload()
            runCurrent()
            assertEquals("7", state.serviceChargeRate, "a edição é descartada")
            assertFalse(state.staleOffered)
            assertNull(state.message)

            source.updateTaxes = { value, _ -> HotelVersion(value, "\"t10\"") }
            val (_, etag) = saved(state, source)
            assertEquals("\"t9\"", etag)
        }
}
