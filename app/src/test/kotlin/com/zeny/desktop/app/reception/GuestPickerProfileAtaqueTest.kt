package com.zeny.desktop.app.reception

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.guests.FakeGuestSource
import com.zeny.desktop.app.guests.GuestProfileDialog
import com.zeny.desktop.app.guests.guest
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.CheckInResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private const val ATQ_GUEST_ID = "30000000-0000-0000-0000-0000000000f1"
private val atqMaria = GuestPick(ATQ_GUEST_ID, HolderSummary("Maria Teste", "CPF ***.456.789-**"))

/** O ataque ao "Ver perfil" do seletor: travas do estado e o perfil por cima de um diálogo que muda de estado. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
class GuestPickerProfileAtaqueTest {
    private fun TestScope.picker(
        source: FakeReceptionSource,
        locked: () -> Boolean = { false },
    ) = GuestPickerState(source, backgroundScope, canSearch = true, canCreate = true, isLocked = locked) {}

    @Test
    fun profileIsLockedWhileASearchIsInFlight() =
        runTest {
            val source = FakeReceptionSource().apply { guestsByName["Maria"] = listOf(atqMaria) }
            val state = picker(source)
            assertFalse(state.profileLocked)
            source.holdSearch = true
            state.query = "Maria"

            state.searchByName()
            runCurrent()

            assertTrue(state.searching)
            assertTrue(state.profileLocked, "buscando: o perfil não abre")
            source.heldSearches.forEach { it.complete(Unit) }
            runCurrent()
            assertFalse(state.profileLocked)
            assertEquals(1, state.results.size)
        }

    @Test
    fun profileIsLockedWhileTheCreateIsInFlight() =
        runTest {
            val source =
                FakeReceptionSource().apply {
                    holdCreateGuest = true
                    createdGuest = atqMaria
                }
            val state = picker(source)
            val values =
                mapOf(
                    "fullName" to "Maria Teste",
                    "documentNumber" to "12345678909",
                    "birthDate" to "01/01/1990",
                )
            for ((name, text) in values) {
                state.form.fields
                    .first { it.name == name }
                    .onChange(text)
            }

            state.create()
            runCurrent()

            assertTrue(state.creating, "o cadastro está em voo")
            assertTrue(state.profileLocked, "cadastrando: o perfil não abre")
            source.heldCreateGuests.forEach { it.complete(Unit) }
            runCurrent()
            assertFalse(state.profileLocked)
        }

    @Test
    fun profileIsLockedOnceTheStateIsClosed() =
        runTest {
            val state = picker(FakeReceptionSource())
            assertFalse(state.profileLocked)

            state.close()

            assertTrue(state.profileLocked)
        }

    @Test
    fun profileFollowsTheHostDialogLock() =
        runTest {
            var hostBusy = false
            val state = picker(FakeReceptionSource()) { hostBusy }
            assertFalse(state.profileLocked)

            hostBusy = true
            assertTrue(state.profileLocked)
            hostBusy = false
            assertFalse(state.profileLocked)
        }

    @Test
    fun closingAProfileThatDidNotSaveNeverSearches() =
        runTest {
            val source = FakeReceptionSource().apply { guestsByName["Maria"] = listOf(atqMaria) }
            val state = picker(source)
            state.query = "Maria"
            state.searchByName()
            runCurrent()

            state.onProfileClosed(saved = false)
            runCurrent()

            assertEquals(listOf("Maria"), source.searchCalls)
        }

    @Test
    fun closingASavedProfileWithoutAnyEarlierSearchDoesNotSearchNorShowANotice() =
        runTest {
            val source = FakeReceptionSource()
            val state = picker(source)

            state.onProfileClosed(saved = true)
            runCurrent()

            assertTrue(source.searchCalls.isEmpty())
            assertTrue(source.documentSearchCalls.isEmpty())
            assertEquals(null, state.notice)
        }

    @Test
    fun closingASavedProfileAfterAFailedNameSearchRetriesTheSameName() =
        runTest {
            val source = FakeReceptionSource().apply { guestsByName["Maria"] = listOf(atqMaria) }
            val state = picker(source)
            state.query = "Maria"
            state.searchByName()
            runCurrent()
            // O recepcionista muda o texto do campo depois da busca: a releitura usa o nome buscado, não o digitado.
            state.query = "Outro"

            state.onProfileClosed(saved = true)
            runCurrent()

            assertEquals(listOf("Maria", "Maria"), source.searchCalls)
        }

    /** O abridor falso, como o do teste do painel: mostra um perfil com "Fechar". */
    private class Opener : GuestProfileOpener {
        @Composable
        override fun Show(
            guestId: String,
            onClosedAfterSave: () -> Unit,
            onClose: () -> Unit,
        ) {
            LaunchedEffect(guestId) {}
            Column {
                Text("Perfil aberto", modifier = Modifier.testTag("atq-profile"))
                Button(onClick = onClose, modifier = Modifier.testTag("atq-profile-close")) { Text("Fechar perfil") }
            }
        }
    }

    private fun checkInSource() =
        FakeReceptionSource().apply {
            permissions = setOf("guests.profiles.read", "reservations.assignments.manage")
            holders["h-1"] = HolderSummary("Ana Titular", "CPF ***.111.222-**")
            guestsByName["Maria"] = listOf(atqMaria)
        }

    private val seed = CheckInSeed("r-1", "h-1", "CONFIRMED", 1, 0, "room-a", "101", false)

    @Test
    fun theProfileStaysOpenWhenTheCheckInStartsConfirmingUnderIt() =
        runComposeUiTest {
            val source = checkInSource()
            val gate = CompletableDeferred<Unit>()
            lateinit var state: CheckInState
            setContent {
                val scope = rememberCoroutineScope()
                state =
                    remember {
                        CheckInState(
                            source,
                            scope,
                            seed,
                            source.permissions,
                            { _ ->
                                gate.await()
                                null as ApiResponse<CheckInResponse>?
                            },
                            { java.time.Instant.parse("2026-11-13T13:00:00Z") },
                        ) {}
                    }
                ZenyTheme { CheckInDialog(state, Opener(), onClose = {}) }
            }
            waitForIdle()
            onNodeWithTag("swap-guest").performScrollTo().performClick()
            onNodeWithTag("guest-query").performTextInput("Maria")
            onNodeWithTag("guest-search").performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag("guest-view-profile-0").performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag("atq-profile").assertExists()

            // Um evento do próprio diálogo de origem (aqui, o confirmar) muda o estado com o perfil por cima.
            state.confirm()
            waitForIdle()

            assertTrue(state.busy, "o check-in está confirmando")
            onNodeWithTag("atq-profile").assertExists()
            gate.complete(Unit)
            waitForIdle()
        }

    @Test
    fun aRestrictionWriteInFlightInTheProfileSurvivesTheHostDialogChangingState() =
        runComposeUiTest {
            val source = checkInSource()
            val guests = FakeGuestSource()
            val gate = CompletableDeferred<Unit>()
            guests.restrictGate = gate
            guests.profiles[ATQ_GUEST_ID] = GuestVersion(guest(id = Uuid.parse(ATQ_GUEST_ID)), "\"1\"")
            val perms = setOf("guests.profiles.read", "guests.restrictions.manage")
            val opener =
                GuestProfileOpener { id, afterSave, close ->
                    GuestProfileDialog(guests, id, perms, afterSave, files = null, approvals = null, onClose = close)
                }
            val hostGate = CompletableDeferred<Unit>()
            lateinit var state: CheckInState
            setContent {
                val scope = rememberCoroutineScope()
                state =
                    remember {
                        CheckInState(
                            source,
                            scope,
                            seed,
                            source.permissions,
                            { _ ->
                                hostGate.await()
                                null as ApiResponse<CheckInResponse>?
                            },
                            { java.time.Instant.parse("2026-11-13T13:00:00Z") },
                        ) {}
                    }
                ZenyTheme { CheckInDialog(state, opener, onClose = {}) }
            }
            waitForIdle()
            onNodeWithTag("swap-guest").performScrollTo().performClick()
            onNodeWithTag("guest-query").performTextInput("Maria")
            onNodeWithTag("guest-search").performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag("guest-view-profile-0").performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag("guest-restrict").performScrollTo().performClick()
            onNodeWithTag("guest-restriction-reason").performTextInput("Motivo")
            onNodeWithTag("guest-restriction-confirm").performScrollTo().performClick()
            waitForIdle()
            assertEquals(1, guests.restrictCalls.size, "a escrita da restrição está em voo")

            state.confirm()
            waitForIdle()

            onNodeWithTag("guest-profile").assertExists()
            gate.complete(Unit)
            hostGate.complete(Unit)
            waitForIdle()
        }

    @Test
    fun viewProfileStaysDisabledForEveryResultWhileTheHostIsBusyEvenAfterANewSearch() =
        runComposeUiTest {
            val source = checkInSource()
            val other = GuestPick("30000000-0000-0000-0000-0000000000f2", HolderSummary("Maria Dois", null))
            source.guestsByName["Maria"] = listOf(atqMaria, other)
            lateinit var state: GuestPickerState
            var hostBusy by mutableStateOf(false)
            setContent {
                val scope = rememberCoroutineScope()
                state =
                    remember {
                        GuestPickerState(source, scope, true, true, isLocked = { hostBusy }) {}
                    }
                ZenyTheme { GuestPickerPanel(state, Opener()) }
            }
            onNodeWithTag("guest-query").performTextInput("Maria")
            onNodeWithTag("guest-search").performClick()
            waitForIdle()

            hostBusy = true
            waitForIdle()

            onNodeWithTag("guest-view-profile-0").assertIsNotEnabled()
            onNodeWithTag("guest-view-profile-1").assertIsNotEnabled()
        }
}
