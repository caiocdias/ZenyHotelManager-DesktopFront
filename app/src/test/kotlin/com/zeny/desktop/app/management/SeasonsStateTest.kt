package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SeasonsStateTest {
    private val manage = setOf(RATES_PLANS_READ, RATES_PRICES_MANAGE)

    private fun TestScope.state(
        source: FakeRateRegistrySource,
        permissions: Set<String> = manage,
    ) = SeasonsState(source, backgroundScope, permissions).also { runCurrent() }

    private fun SeasonsState.fill(
        name: String = "Réveillon",
        from: String = "29/12/2026",
        to: String = "02/01/2027",
    ) {
        startCreate()
        this.name = name
        startsOn = from
        endsOn = to
    }

    @Test
    fun createSendsIsoDatesOnceAndRereadsTheList() =
        runTest {
            val source = FakeRateRegistrySource().apply { createGate = CompletableDeferred() }
            val state = state(source)
            state.fill()

            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.seasonCreates.size, "um clique, uma requisição")
            assertTrue(state.saving)

            source.createGate?.complete(Unit)
            runCurrent()
            val sent = source.seasonCreates.single()
            assertEquals("Réveillon", sent.name)
            assertEquals(LocalDate.of(2026, 12, 29), sent.startsOn)
            assertEquals(LocalDate.of(2027, 1, 2), sent.endsOn)
            assertEquals(2, source.seasonReads, "depois do sucesso a lista é relida")
            assertFalse(state.formOpen)
            assertTrue(state.visible.any { it.name == "Réveillon" })
        }

    @Test
    fun listShowsActiveByDefaultAndInactiveOnDemand() =
        runTest {
            val source = FakeRateRegistrySource()
            source.seasons += seasonResponse(SEASON_3, "Velha", active = false)
            val state = state(source)
            assertEquals(listOf("Alta temporada", "Baixa"), state.visible.map { it.name })
            state.showInactive = true
            assertEquals(3, state.visible.size)
            assertEquals(1, source.seasonReads)
        }

    @Test
    fun editSendsTheReadEtagAndTheDatesAsTyped() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.edit(source.seasons.first())
            runCurrent()
            assertEquals("01/12/2026", state.startsOn)
            assertEquals("31/01/2027", state.endsOn)

            state.endsOn = "15/02/2027"
            state.save()
            runCurrent()
            val (id, etag, input) = source.seasonUpdates.single()
            assertEquals(SEASON_1, id)
            assertEquals("\"s1\"", etag)
            assertEquals(LocalDate.of(2027, 2, 15), input.endsOn)
        }

    @Test
    fun duplicateNameMarksTheNameAndKeepsTheForm() =
        runTest {
            val source =
                FakeRateRegistrySource().apply {
                    failWith = ApiError.Problem(409, "SEASON_NAME_ALREADY_IN_USE", null, emptyList())
                }
            val state = state(source)
            state.fill(name = "Baixa")
            state.save()
            runCurrent()

            assertEquals(
                ApiError.Problem(409, "SEASON_NAME_ALREADY_IN_USE", null, emptyList()).userMessage,
                state.fieldErrors["name"],
            )
            assertTrue(state.formOpen)
            assertEquals("Baixa", state.name)
            assertEquals("29/12/2026", state.startsOn)
        }

    @Test
    fun seasonInvalidFromTheServerMarksTheEnd() =
        runTest {
            val invalid =
                ApiError.Problem(
                    400,
                    "SEASON_INVALID",
                    null,
                    listOf(FieldError("endsOn", "SEASON_INVALID", "A temporada termina no dia do início ou depois.")),
                )
            val source = FakeRateRegistrySource().apply { failWith = invalid }
            val state = state(source)
            state.fill()
            state.save()
            runCurrent()

            assertEquals("A temporada termina no dia do início ou depois.", state.fieldErrors["endsOn"])
            assertTrue(state.formOpen)
        }

    @Test
    fun preconditionFailedOffersReloadAndDoesNotRewrite() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.edit(source.seasons.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.name = "Outro nome"
            state.save()
            runCurrent()

            assertTrue(state.staleOffered)
            assertEquals(ApiError.PreconditionFailed(null).userMessage, state.message)
            state.save()
            runCurrent()
            assertEquals(1, source.seasonUpdates.size, "nada é regravado sozinho")

            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            assertFalse(state.formOpen)
            assertEquals(2, source.seasonReads)
        }

    @Test
    fun periodOf366DaysPassesAnd367IsRefusedLocally() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.fill(from = "01/01/2027", to = "01/01/2028")
            state.save()
            runCurrent()
            assertEquals(1, source.seasonCreates.size, "01/01/2027 a 01/01/2028 são 366 dias")
            assertEquals(emptyMap(), state.fieldErrors)

            state.fill(from = "01/01/2027", to = "02/01/2028")
            state.save()
            runCurrent()
            assertEquals(1, source.seasonCreates.size, "367 dias não vão à rede")
            assertEquals(RateRegistryText.SEASON_TOO_LONG, state.fieldErrors["endsOn"])
            assertTrue(state.formOpen)
        }

    @Test
    fun endEqualToStartPassesAndEndBeforeStartIsRefusedLocally() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.fill(from = "10/05/2027", to = "10/05/2027")
            state.save()
            runCurrent()
            assertEquals(1, source.seasonCreates.size)

            state.fill(from = "10/05/2027", to = "09/05/2027")
            state.save()
            runCurrent()
            assertEquals(1, source.seasonCreates.size)
            assertEquals(RateRegistryText.SEASON_ENDS_BEFORE_START, state.fieldErrors["endsOn"])
        }

    @Test
    fun invalidDatesAndBlankOrLongNameAreRefusedLocallyWithoutTheValue() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.fill(name = " ", from = "31/02/2027", to = "")
            state.save()
            runCurrent()
            assertTrue(source.seasonCreates.isEmpty())
            assertEquals(RoomRegistryText.REQUIRED, state.fieldErrors["name"])
            assertEquals(RateRegistryText.INVALID_DATE, state.fieldErrors["startsOn"])
            assertEquals(RateRegistryText.INVALID_DATE, state.fieldErrors["endsOn"])

            state.name = "x".repeat(81)
            state.save()
            runCurrent()
            assertEquals(RoomRegistryText.NAME_TOO_LONG, state.fieldErrors["name"])
            assertFalse(state.fieldErrors.values.any { "31/02/2027" in it })
        }

    @Test
    fun withoutRatesPricesManageItIsReadOnly() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source, permissions = setOf(RATES_PLANS_READ, RATES_PLANS_MANAGE))
            assertFalse(state.canManage)
            state.startCreate()
            assertFalse(state.formOpen)
            state.edit(source.seasons.first())
            state.askToggle(source.seasons.first())
            runCurrent()
            assertNull(state.pendingToggle)
            assertTrue(source.seasonOneReads.isEmpty())
            assertTrue(source.seasonCreates.isEmpty())
        }

    @Test
    fun toggleConfirmsThenRereads() =
        runTest {
            val source = FakeRateRegistrySource()
            val state = state(source)
            state.askToggle(source.seasons.first())
            assertTrue(source.toggles.isEmpty(), "pede confirmação antes")
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf("deactivate:$SEASON_1"), source.toggles)
            assertEquals(2, source.seasonReads)
            assertEquals(listOf("Baixa"), state.visible.map { it.name })
        }
}
