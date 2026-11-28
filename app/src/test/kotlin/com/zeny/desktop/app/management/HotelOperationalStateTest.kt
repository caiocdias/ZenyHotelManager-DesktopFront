package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.HotelVersion
import com.zeny.desktop.sdk.model.OperationalSettingsDto
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HotelOperationalStateTest {
    private fun TestScope.state(
        source: FakeHotelSettingsSource,
        permissions: Set<String> = setOf(HOTEL_SETTINGS_READ, HOTEL_SETTINGS_MANAGE),
    ) = HotelOperationalState(source, backgroundScope, permissions).also { runCurrent() }

    private fun TestScope.saved(
        state: HotelOperationalState,
        source: FakeHotelSettingsSource,
    ): Pair<OperationalSettingsDto, String> {
        val before = source.operationalUpdates.size
        state.save()
        runCurrent()
        assertEquals(before + 1, source.operationalUpdates.size, "esperava uma requisição")
        return source.operationalUpdates.last()
    }

    @Test
    fun endOfDayTimeIsSentAsHourMinute() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            assertEquals("03:00", state.endOfDayTime, "a tela não mostra os segundos")
            assertTrue(
                "fecha sozinho" in HotelSettingsText.END_OF_DAY_NOTICE,
                "o aviso diz que o horário muda quando o dia fecha sozinho",
            )

            state.endOfDayTime = "04:30"
            val (sent, etag) = saved(state, source)

            assertEquals("\"o1\"", etag)
            assertEquals("04:30", sent.endOfDayTime)
            assertEquals(
                operationalValue().copy(endOfDayTime = "04:30"),
                sent,
                "o resto dos parâmetros lidos vai de volta",
            )

            for (bad in listOf("25:00", "0430", "04:30:15", "")) {
                state.endOfDayTime = bad
                state.save()
                runCurrent()
                assertEquals(1, source.operationalUpdates.size, "'$bad' não vai à rede")
                assertEquals(HotelSettingsText.INVALID_TIME, state.fieldErrors[END_OF_DAY_TIME])
            }
        }

    @Test
    fun invalidWholeNumbersAreLocalErrors() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            val fields =
                listOf<Pair<String, (HotelOperationalState, String) -> Unit>>(
                    LOST_AND_FOUND_DAYS to { s, v -> s.retentionDays = v },
                    ALERT_LEAD_HOURS to { s, v -> s.alertLeadHours = v },
                    EXPIRY_HOURS to { s, v -> s.expiryHours = v },
                )
            for ((field, set) in fields) {
                for (bad in listOf("-1", "abc", "")) {
                    state.reload()
                    runCurrent()
                    set(state, bad)
                    state.save()
                    runCurrent()
                    assertEquals(HotelSettingsText.INVALID_NUMBER, state.fieldErrors[field], "$field '$bad'")
                }
            }
            assertTrue(source.operationalUpdates.isEmpty(), "nenhum inválido vai à rede")
        }

    @Test
    fun serverRefusalMarksTheFieldFromErrors() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            source.updateOperational = { _, _ ->
                throw ApiError.Problem(
                    400,
                    "OPERATIONAL_SETTING_INVALID",
                    null,
                    listOf(
                        FieldError(
                            "preReservationAlertLeadHours",
                            "OPERATIONAL_SETTING_INVALID",
                            "O alerta vem antes do vencimento.",
                        ),
                    ),
                )
            }
            state.alertLeadHours = "60"
            state.save()
            runCurrent()

            assertEquals("O alerta vem antes do vencimento.", state.fieldErrors[ALERT_LEAD_HOURS])
            assertEquals("60", state.alertLeadHours, "o digitado fica")
            assertFalse(state.staleOffered)

            source.updateOperational = { _, _ ->
                throw ApiError.Problem(400, "OPERATIONAL_SETTING_INVALID", null, emptyList())
            }
            state.save()
            runCurrent()
            assertEquals("A configuração operacional é inválida.", state.message)
        }

    @Test
    fun preconditionFailedOffersReload() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            source.updateOperational = { _, _ -> throw ApiError.PreconditionFailed(null) }
            state.retentionDays = "30"
            state.save()
            runCurrent()

            assertEquals("Alguém alterou este registro. Recarregue e tente de novo.", state.message)
            assertTrue(state.staleOffered)
            assertFalse(state.canSave)
            state.save()
            runCurrent()
            assertEquals(1, source.operationalUpdates.size, "a edição não é reenviada")

            source.readOperational = {
                HotelVersion(operationalValue().copy(lostAndFoundRetentionDays = 365), "\"o9\"")
            }
            state.reload()
            runCurrent()
            assertEquals("365", state.retentionDays, "a edição é descartada")
            assertFalse(state.staleOffered)
            assertNull(state.message)

            source.updateOperational = { value, _ -> HotelVersion(value, "\"o10\"") }
            val (_, etag) = saved(state, source)
            assertEquals("\"o9\"", etag)
        }

    @Test
    fun readOnlyWithoutManagePermission() =
        runTest {
            val state = state(FakeHotelSettingsSource(), setOf(HOTEL_SETTINGS_READ))
            assertFalse(state.canEdit)
            assertFalse(state.canSave)
        }
}
