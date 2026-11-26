package com.zeny.desktop.app.guests

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.design.theme.ZenyTheme
import de.quati.kotlin.util.Option
import kotlin.test.Test
import kotlin.uuid.Uuid

/** Ataque do testador (M5 E04): a linha "Empresa" da leitura do perfil nos três estados que a tela distingue. */
@OptIn(ExperimentalTestApi::class)
class GuestCompanyViewAtaqueTest {
    private val linked = guest().copy(companyId = Option.Some(Uuid.random()))

    @Test
    fun linkedGuestWhoseCompanyNameWasNotReadShowsTheFallbackNotTheId() =
        runComposeUiTest {
            setContent { ZenyTheme { GuestDataView(linked, "Empresa vinculada") } }
            waitForIdle()

            onNodeWithText("Empresa: Empresa vinculada").assertExists()
        }

    @Test
    fun guestWithoutCompanyShowsThePlaceholder() =
        runComposeUiTest {
            setContent { ZenyTheme { GuestDataView(guest(), companyText = null) } }
            waitForIdle()

            onNodeWithText("Empresa: ${GuestText.NOT_FILLED}").assertExists()
        }
}
