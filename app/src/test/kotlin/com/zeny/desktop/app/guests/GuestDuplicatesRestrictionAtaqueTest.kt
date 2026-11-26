package com.zeny.desktop.app.guests

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.GuestAddressDto
import com.zeny.desktop.sdk.model.GuestPreferencesDto
import com.zeny.desktop.sdk.model.GuestRestrictionResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** O ataque às costuras da E08 na comparação de duplicados: a tentativa da lista e o texto compartilhado. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
class GuestDuplicatesRestrictionAtaqueTest {
    private val ana = guest(fullName = "Ana Souza")
    private val bia = guest(fullName = "Bia Souza")
    private val carla = guest(fullName = "Carla Souza")
    private val dani = guest(fullName = "Dani Souza")

    private fun TestScope.state(source: FakeGuestSource) =
        GuestDuplicatesState(source, setOf("guests.profiles.read", "guests.profiles.merge"), backgroundScope)
            .also { runCurrent() }

    private fun pagedSource() =
        FakeGuestSource().apply {
            candidatePages[null] = Page(listOf(candidate(ana, bia)), "c-2")
            candidatePages["c-2"] = Page(listOf(candidate(carla, dani)), null)
            for (g in listOf(ana, bia, carla, dani)) profiles[g.id.toString()] = GuestVersion(g, "\"1\"")
        }

    @Test
    fun failedLoadMoreKeepsThePairsOffersRetryAndRetryRereadsWithoutDuplicates() =
        runTest {
            val source = pagedSource()
            val state = state(source)
            assertEquals(1, state.pairs.size)
            source.candidatesFailure = ApiError.Network(IOException("caiu"))

            state.loadMore()
            runCurrent()

            assertNotNull(state.error)
            assertEquals(1, state.pairs.size, "a primeira página continua na tela")
            assertTrue(state.canRetryList)

            state.reload()
            runCurrent()

            assertNull(state.error)
            assertFalse(state.canRetryList)
            assertEquals(1, state.pairs.size, "a releitura recomeça da primeira página, sem repetir par")
            assertTrue(state.hasMore)
        }

    @Test
    fun retryIsNotOfferedWhileTheListIsLoadingOrAfterTheStateClosed() =
        runTest {
            val source = pagedSource()
            val state = state(source)
            source.candidatesFailure = ApiError.Network(IOException("caiu"))
            state.loadMore()
            runCurrent()
            assertTrue(state.canRetryList)

            state.close()

            assertFalse(state.canRetryList, "fechado: nada a tentar de novo")
        }

    @Test
    fun withoutProfilesReadThereIsNoRetry() =
        runTest {
            val source = pagedSource()
            source.candidatesFailure = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val state = GuestDuplicatesState(source, emptySet(), backgroundScope)
            runCurrent()

            assertFalse(state.canRetryList)
        }

    private val rich =
        guest(
            fullName = "Rita Rica",
            address =
                GuestAddressDto(
                    city = "Florianópolis",
                    complement = Option.Some("Apto 12"),
                    district = "Centro",
                    ibgeCityCode = "4205407",
                    number = "100",
                    postalCode = "88010000",
                    state = GuestAddressDto.State.SC,
                    street = "Rua das Flores",
                ),
        ).copy(
            preferences =
                GuestPreferencesDto(
                    floor = Option.Some("Alto"),
                    bed = Option.Some("Casal"),
                    pillow = Option.Some("Firme"),
                ),
        )

    @Test
    fun addressAndPreferencesReadTheSameInTheDataTabAndInTheComparison() =
        runComposeUiTest {
            val row = GuestComparison(GuestVersion(rich, "\"1\""), GuestVersion(guest(), "\"2\""), true).rows
            val address = row.first { it.label == "Endereço" }.first
            val preferences = row.first { it.label == "Preferências" }.first
            assertEquals(
                "Rua das Flores, 100 - Apto 12, Centro, Florianópolis/SC, CEP 88010000",
                address,
            )
            assertEquals("Andar: Alto · Cama: Casal · Travesseiro: Firme", preferences)

            setContent { ZenyTheme { GuestDataView(rich, companyText = null) } }
            waitForIdle()

            onNodeWithText("Endereço: $address").assertExists()
            onNodeWithText("Preferências: $preferences").assertExists()
        }

    @Test
    fun blankReasonInTheComparisonShowsTheNoticeWithoutTheTrailingColon() {
        val blank =
            guest().copy(
                restriction = Option.Some(GuestRestrictionResponse(" ", Option.Undefined, "2026-11-20T13:00:00Z")),
            )

        assertEquals("Hóspede na lista de restrição", GuestText.restrictionOf(blank))
        assertEquals("—", GuestText.restrictionOf(guest()))
    }
}
