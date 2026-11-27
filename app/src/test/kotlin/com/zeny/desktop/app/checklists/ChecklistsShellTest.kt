package com.zeny.desktop.app.checklists

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.AppController
import com.zeny.desktop.app.AppRoot
import com.zeny.desktop.app.LocalGuestFileToolsFactory
import com.zeny.desktop.app.guests.GuestFileTools
import com.zeny.desktop.app.guests.samplePng
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.HotelInfo
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.facade.ProbeResult
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.pdf.SaveLocationChooser
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.ChecklistItemDto.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import java.nio.file.Path
import java.time.LocalDate
import kotlin.io.path.createTempFile
import kotlin.io.path.deleteIfExists
import kotlin.io.path.writeBytes
import kotlin.test.Test
import kotlin.test.assertEquals

/** A área "Checklists" ligada à casca: aparece com a leitura das execuções, recebe o usuário e a foto da casca. */
@OptIn(ExperimentalTestApi::class)
class ChecklistsShellTest {
    private class Settings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "device-1"
    }

    private class Fake(
        private val permissions: Set<String>,
        private val checklists: ChecklistsSource?,
    ) : ServerConnection {
        override val state = MutableStateFlow<SessionState>(SessionState.LoggedOut)

        override suspend fun login(
            login: String,
            password: String,
        ) {
            state.value = SessionState.Active(ME_ID, "s-1", false)
        }

        override suspend fun changePassword(
            current: String,
            new: String,
        ) = error("não usado")

        override suspend fun retryPasswordChangeRefresh() = Unit

        override suspend fun logout() {
            state.value = SessionState.LoggedOut
        }

        override suspend fun me(): Me = Me(ME_ID, "ana", "Ana Souza", permissions)

        override suspend fun hotel(): HotelInfo = HotelInfo("Hotel Mar Azul", configured = true)

        override suspend fun businessDate(): BusinessDate = BusinessDate(LocalDate.of(2026, 11, 27))

        override suspend fun grant(
            required: ApiError.ApprovalRequired,
            input: ApprovalInput,
        ): String = error("não usado")

        override fun checklistsSource(): ChecklistsSource? = checklists

        override fun close() = Unit
    }

    private fun shell(
        fake: Fake,
        photo: Path? = null,
        after: ComposeUiTest.() -> Unit,
    ) = runComposeUiTest {
        // O seletor falso e a leitura correm na hora, no quadro da tela (o `FileDialog` sem tela lança).
        @Suppress("InjectDispatcher")
        val tools =
            GuestFileTools(
                open = { photo },
                save = SaveLocationChooser { null },
                io = Dispatchers.Unconfined,
                ui = Dispatchers.Unconfined,
            )
        setContent {
            val scope = rememberCoroutineScope()
            val controller = remember { AppController(Settings(), { fake }, { ProbeResult.Ok("1.0") }, scope) }
            CompositionLocalProvider(LocalGuestFileToolsFactory provides { tools }) {
                ZenyTheme { AppRoot(controller, devMode = false) }
            }
        }
        onNodeWithTag("login-user").performTextInput("ana")
        onNodeWithTag("login-password").performTextInput("segredo-123")
        onNodeWithText("Entrar").performClick()
        waitForIdle()
        after()
    }

    @Test
    fun checklistsAreaFollowsTheExecutionsPermission() {
        val source = FakeChecklistsSource()
        source.put(detail(execution(1, executor = ME_ID), versionOf(item("photo", Type.PHOTO, required = true))))
        val photo = createTempFile("vistoria", ".png").also { it.writeBytes(samplePng()) }
        try {
            shellsOf(source, photo)
        } finally {
            photo.deleteIfExists()
        }
    }

    private fun shellsOf(
        source: FakeChecklistsSource,
        photo: Path,
    ) {
        shell(Fake(setOf("rooms.status.read"), source)) {
            onNodeWithText("Checklists").assertDoesNotExist()
            assertEquals(0, source.executionRequests.size, "leu sem a permissão")
        }

        shell(Fake(setOf(EXECUTIONS_READ, EXECUTIONS_EXECUTE), source), photo) {
            assertEquals(0, source.executionRequests.size, "leu antes de a área abrir")
            onNodeWithText("Checklists").performClick()
            waitForIdle()

            assertEquals(1, source.executionRequests.size)
            onNodeWithTag("checklists-filter-IN_PROGRESS").performClick()
            waitForIdle()
            onNodeWithTag("checklist-row-0").assertTextContains("Executor: Ana Souza", substring = true)

            onNodeWithTag("checklist-open-0").performClick()
            waitForIdle()
            onNodeWithTag("checklist-photo-photo").performScrollTo().performClick()
            waitForIdle()

            assertEquals(1, source.uploads.size, "a foto não subiu pela porta da área")
            onNodeWithTag("checklist-photo-image-photo").performScrollTo().assertExists()
        }
    }

    @Test
    fun reportsTabFollowsTheReportsPermission() {
        val source = FakeChecklistsSource()
        source.complianceRows += compliance()
        shell(Fake(setOf(EXECUTIONS_READ), source)) {
            onNodeWithText("Checklists").performClick()
            waitForIdle()

            onNodeWithTag("checklists-tab-reports").assertDoesNotExist()
        }

        shell(Fake(setOf(EXECUTIONS_READ, REPORTS_READ), source)) {
            onNodeWithText("Checklists").performClick()
            waitForIdle()
            onNodeWithTag("checklists-tab-executions").assertIsSelected()
            assertEquals(0, source.complianceRequests.size, "os relatórios foram lidos antes de a aba abrir")

            onNodeWithTag("checklists-tab-reports").performClick()
            waitForIdle()

            assertEquals(1, source.complianceRequests.size)
            onNodeWithTag("compliance-row-0").assertTextContains(SECRET_MODEL, substring = true)
        }
    }

    @Test
    fun withoutThePortTheAreaWarns() {
        shell(Fake(setOf(EXECUTIONS_READ), null)) {
            onNodeWithText("Checklists").performClick()
            waitForIdle()

            onNodeWithText(ChecklistText.UNAVAILABLE).assertExists()
        }
    }
}
