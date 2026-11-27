package com.zeny.desktop.app.endofday

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.AreaContent
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.app.shell.Area
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.HotelInfo
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Ataque do testador de etapa ao ciclo de vida da área (lacuna d): sair da área fecha também a aba "Execuções" (a
 * assinatura do tópico `end-of-day` e a leitura em voo), não só a das pendências.
 */
@OptIn(ExperimentalTestApi::class)
class EndOfDayShellAtaqueTest {
    private class Fake(
        private val endOfDay: EndOfDaySource,
    ) : ServerConnection {
        override val state = MutableStateFlow(SessionState.Active(ME_ID, "s-1", false))

        override suspend fun login(
            login: String,
            password: String,
        ) = Unit

        override suspend fun changePassword(
            current: String,
            new: String,
        ) = error("não usado")

        override suspend fun retryPasswordChangeRefresh() = Unit

        override suspend fun logout() = Unit

        override suspend fun me(): Me = Me(ME_ID, "ana", "Ana Souza", MANAGER)

        override suspend fun hotel(): HotelInfo = HotelInfo("Hotel Mar Azul", configured = true)

        override suspend fun businessDate(): BusinessDate = BusinessDate(LocalDate.of(2026, 11, 27))

        override suspend fun grant(
            required: ApiError.ApprovalRequired,
            input: ApprovalInput,
        ): String = error("não usado")

        override fun endOfDaySource(): EndOfDaySource = endOfDay

        override fun close() = Unit
    }

    @Test
    fun leavingTheAreaClosesTheRunsTabToo() =
        runComposeUiTest {
            val source = FakeEndOfDaySource()
            source.heldRunPages += CompletableDeferred()
            var area by mutableStateOf(Area.END_OF_DAY)
            setContent {
                ZenyTheme { AreaContent(area, Fake(source), "s-1", MANAGER, user = SessionUser(ME_ID, "Ana Souza")) }
            }
            waitForIdle()
            assertEquals(1, source.activeSubscriptions, "a aba \"Execuções\" não assinou o tópico")
            assertEquals(listOf(setOf(EOD_TOPIC)), source.subscribedTopics)

            area = Area.SCHEDULE
            waitForIdle()

            assertEquals(0, source.activeSubscriptions, "a assinatura de end-of-day seguiu depois de sair da área")
            val reads = source.runsRequests.size
            source.emit(runEvent(RUN_NEW, 9))
            waitForIdle()
            assertEquals(reads, source.runsRequests.size, "o evento releu a lista com a área fechada")
        }
}
