package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
@Suppress("InjectDispatcher") // o escopo do teste de tela roda no Unconfined, sem relógio virtual
class HotelDataScreenTest {
    private fun state(
        source: FakeHotelSettingsSource,
        permissions: Set<String>,
    ) = HotelDataState(source, kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined), permissions, {
        LogoPick.Cancelled
    }, {}, { "client-file" })

    @Test
    fun editorSeesTheFormAndSaves() =
        runComposeUiTest {
            val source = FakeHotelSettingsSource()
            val state = state(source, setOf(HOTEL_SETTINGS_READ, HOTEL_SETTINGS_MANAGE))
            setContent { ZenyTheme { HotelDataScreen(state) } }

            onNodeWithText("Nome fantasia").assertExists()
            onNodeWithTag("hotel-choose-logo").assertExists()
            onNodeWithTag("hotel-save").performScrollTo().assertIsEnabled().performClick()
            waitForIdle()

            assertEquals(1, source.updates.size)
        }

    @Test
    fun readerSeesTheFormWithoutSavingOrChoosingTheLogo() =
        runComposeUiTest {
            val state = state(FakeHotelSettingsSource(), setOf(HOTEL_SETTINGS_READ))
            setContent { ZenyTheme { HotelDataScreen(state) } }

            onNodeWithText("Nome fantasia").assertExists()
            onNodeWithTag("hotel-read-only").assertExists()
            onNodeWithTag("hotel-save").assertDoesNotExist()
            onNodeWithTag("hotel-choose-logo").assertDoesNotExist()
        }

    @Test
    fun staleVersionOffersReloadInsteadOfSave() =
        runComposeUiTest {
            val source =
                FakeHotelSettingsSource().apply {
                    update = {
                        _,
                        _,
                        ->
                        throw ApiError.PreconditionFailed(null)
                    }
                }
            val state = state(source, setOf(HOTEL_SETTINGS_READ, HOTEL_SETTINGS_MANAGE))
            setContent { ZenyTheme { HotelDataScreen(state) } }

            onNodeWithTag("hotel-save").performScrollTo().performClick()
            waitForIdle()

            onNodeWithTag("hotel-reload").assertExists()
            onNodeWithTag("hotel-save").assertDoesNotExist()
            onNodeWithText("Alguém alterou este registro. Recarregue e tente de novo.").assertExists()
        }
}
