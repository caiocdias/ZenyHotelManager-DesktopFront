package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

/** Ataque à autorização e à sessão da área "Gestão" (sem teste próprio até aqui). */
@OptIn(ExperimentalTestApi::class)
class ManagementAreaAtaqueTest {
    private val read = "hotel.settings.read"
    private val manage = "hotel.settings.manage"

    /** Uma conexão que só responde `state`, `hotelSettingsSource` e `close`; qualquer outra chamada explode. */
    private fun connection(
        source: HotelSettingsSource?,
        active: String? = "s-1",
    ): ServerConnection {
        val flow =
            MutableStateFlow<SessionState>(
                if (active == null) SessionState.LoggedOut else SessionState.Active("u-1", active, false),
            )
        return Proxy.newProxyInstance(
            ServerConnection::class.java.classLoader,
            arrayOf(ServerConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getState" -> flow
                "hotelSettingsSource" -> source
                "close" -> Unit
                else -> error("chamada inesperada: ${method.name}")
            }
        } as ServerConnection
    }

    @Test
    fun userAdminWithoutHotelReadSeesTheNoSectionNoticeAndNoTabs() =
        runComposeUiTest {
            val source = FakeHotelSettingsSource()
            setContent {
                ZenyTheme { ManagementArea(connection(source), "s-1", setOf("iam.users.manage"), {}) }
            }
            onNodeWithText(HotelSettingsText.NO_SECTION).assertExists()
            onNodeWithTag("management-tab-DATA").assertDoesNotExist()
            assertEquals(0, source.reads, "sem hotel.settings.read nenhuma leitura sai")
        }

    @Test
    fun manageWithoutReadDoesNotOpenTheHotelSection() =
        runComposeUiTest {
            val source = FakeHotelSettingsSource()
            setContent { ZenyTheme { ManagementArea(connection(source), "s-1", setOf(manage), {}) } }
            onNodeWithText(HotelSettingsText.NO_SECTION).assertExists()
            onNodeWithTag("hotel-save").assertDoesNotExist()
            assertEquals(0, source.reads)
            assertEquals(0, source.policyReads)
        }

    @Test
    fun ratesManagerWithReadSeesEveryHotelTabReadOnly() =
        runComposeUiTest {
            val source = FakeHotelSettingsSource()
            setContent {
                ZenyTheme { ManagementArea(connection(source), "s-1", setOf("rates.plans.manage", read), {}) }
            }
            onNodeWithTag("hotel-read-only").assertExists()
            onNodeWithTag("hotel-save").assertDoesNotExist()
            onNodeWithTag("hotel-choose-logo").assertDoesNotExist()
            for (tab in listOf("POLICIES", "PARAMETERS", "TAXES")) {
                onNodeWithTag("management-tab-$tab").performClick()
                waitForIdle()
                for (save in listOf("policies-save", "operational-save", "tax-save", "hotel-save")) {
                    onNodeWithTag(save).assertDoesNotExist()
                }
            }
            onNodeWithTag("tax-read-only").assertExists()
        }

    @Test
    fun sessionDifferentFromTheConnectionOneRendersAnEmptyFrameWithoutReading() =
        runComposeUiTest {
            val source = FakeHotelSettingsSource()
            setContent {
                ZenyTheme { ManagementArea(connection(source, active = "s-2"), "s-1", setOf(read, manage), {}) }
            }
            onNodeWithTag("management-tab-DATA").assertDoesNotExist()
            onNodeWithText(HotelSettingsText.NO_SECTION).assertDoesNotExist()
            assertEquals(0, source.reads)
        }

    @Test
    fun loggedOutAndMissingShellSessionRenderNothingEither() =
        runComposeUiTest {
            val source = FakeHotelSettingsSource()
            setContent {
                ZenyTheme {
                    ManagementArea(connection(source, active = null), "s-1", setOf(read, manage), {})
                    ManagementArea(connection(source), null, setOf(read, manage), {})
                }
            }
            onNodeWithTag("management-tab-DATA").assertDoesNotExist()
            assertEquals(0, source.reads)
        }

    @Test
    fun connectionWithoutTheDoorShowsOnlyTheNotice() =
        runComposeUiTest {
            setContent { ZenyTheme { ManagementArea(connection(null), "s-1", setOf(read, manage), {}) } }
            onNodeWithText(HotelSettingsText.UNAVAILABLE).assertExists()
            onNodeWithTag("management-tab-DATA").assertDoesNotExist()
        }

    @Test
    fun savingTheHotelDataNotifiesTheShellOnceAndAFailedSaveDoesNot() =
        runComposeUiTest {
            val source = FakeHotelSettingsSource()
            var changed = 0
            setContent {
                ZenyTheme { ManagementArea(connection(source), "s-1", setOf(read, manage)) { changed++ } }
            }
            onNodeWithTag("hotel-save").performScrollTo().performClick()
            waitForIdle()
            assertEquals(1, source.updates.size)
            assertEquals(1, changed, "salvar avisa a casca para reler o topo")

            source.update = { _, _ ->
                throw com.zeny.desktop.core.error.ApiError
                    .PreconditionFailed(null)
            }
            onNodeWithTag("hotel-save").performScrollTo().performClick()
            waitForIdle()
            assertEquals(2, source.updates.size)
            assertEquals(1, changed, "salvar que falhou (412) não avisa a casca")
        }
}
