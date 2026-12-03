package com.zeny.desktop.app.management

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.theme.ZenyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

/** A "Gestão" com e sem `guests.purge.simulate`, com outras portas presentes. */
@OptIn(ExperimentalTestApi::class)
class ManagementAreaPurgeSimulationEdgeTest {
    private class Connection(
        val audit: AuditSource?,
        val purge: PurgeSimulationSource?,
    ) {
        var purgeAsked = 0

        val proxy: ServerConnection =
            MutableStateFlow<SessionState>(SessionState.Active("u-1", "s-1", false)).let { flow ->
                Proxy.newProxyInstance(
                    ServerConnection::class.java.classLoader,
                    arrayOf(ServerConnection::class.java),
                ) { _, method, _ ->
                    when (method.name) {
                        "getState" -> {
                            flow
                        }

                        "auditSource" -> {
                            audit
                        }

                        "purgeSimulationSource" -> {
                            purgeAsked++
                            purge
                        }

                        "close" -> {
                            Unit
                        }

                        else -> {
                            if (method.name.endsWith("Source")) null else error("chamada inesperada: ${method.name}")
                        }
                    }
                } as ServerConnection
            }
    }

    @Test
    fun oldManagerWithAuditOnlySeesTheAuditSectionAndTheSourceIsNotAsked() =
        runComposeUiTest {
            val purge = FakePurgeSimulationSource()
            val connection = Connection(FakeAuditSource(), purge)
            setContent { ZenyTheme { ManagementArea(connection.proxy, "s-1", setOf(AUDIT_READ), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-AUDIT").assertExists()
            onNodeWithTag("management-section-PURGE_SIMULATION").assertDoesNotExist()
            onNodeWithText(PurgeSimulationText.SECTION, substring = true).assertDoesNotExist()
            assertEquals(0, connection.purgeAsked)
            assertEquals(0, purge.reads)
        }

    @Test
    fun permissionWithoutTheConnectionOfferingTheSourceShowsNoSection() =
        runComposeUiTest {
            val connection = Connection(null, null)
            setContent { ZenyTheme { ManagementArea(connection.proxy, "s-1", setOf(GUESTS_PURGE_SIMULATE), {}) } }
            waitForIdle()
            onNodeWithTag("management-section-PURGE_SIMULATION").assertDoesNotExist()
            onNodeWithText(PurgeSimulationText.TITLE).assertDoesNotExist()
            assertEquals(1, connection.purgeAsked)
        }

    @Test
    fun auditAndPurgeTogetherOpenOnAuditAndDoNotReadThePurgeYet() =
        runComposeUiTest {
            val purge = FakePurgeSimulationSource()
            val connection = Connection(FakeAuditSource(), purge)
            setContent {
                ZenyTheme { ManagementArea(connection.proxy, "s-1", setOf(AUDIT_READ, GUESTS_PURGE_SIMULATE), {}) }
            }
            waitForIdle()
            onNodeWithTag("management-section-PURGE_SIMULATION").assertExists()
            assertEquals(0, purge.reads, "a simulação grava na trilha; só se lê ao abrir a seção")
        }
}
