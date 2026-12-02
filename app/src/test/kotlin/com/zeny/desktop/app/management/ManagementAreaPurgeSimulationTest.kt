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

/** A seção "Expurgo de dados sensíveis" na "Gestão": só com `guests.purge.simulate`, sem pedir a porta sem ela. */
@OptIn(ExperimentalTestApi::class)
class ManagementAreaPurgeSimulationTest {
    private class Connection(
        val purge: PurgeSimulationSource,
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

                        "purgeSimulationSource" -> {
                            purgeAsked++
                            purge
                        }

                        "hotelSettingsSource", "roomRegistrySource", "rateRegistrySource", "rateCatalogSource",
                        "ratePricingSource", "accessSource", "financeRegistrySource", "groupsSource", "auditSource",
                        "housekeepingConfigSource", "checklistConfigSource", "staffConfigSource", "fnrhSource",
                        "printingSource", "paymentProvidersSource",
                        -> {
                            null
                        }

                        "close" -> {
                            Unit
                        }

                        else -> {
                            error("chamada inesperada: ${method.name}")
                        }
                    }
                } as ServerConnection
            }
    }

    @Test
    fun onlyThePurgePermissionOffersOnlyTheNewSection() =
        runComposeUiTest {
            val source = FakePurgeSimulationSource()
            val connection = Connection(source)
            setContent {
                ZenyTheme { ManagementArea(connection.proxy, "s-1", setOf(GUESTS_PURGE_SIMULATE), {}) }
            }
            waitForIdle()
            onNodeWithTag("management-section-PURGE_SIMULATION").assertExists()
            onNodeWithTag("management-section-AUDIT").assertDoesNotExist()
            onNodeWithTag("management-section-HOTEL").assertDoesNotExist()
            onNodeWithText("Gestão · Expurgo de dados sensíveis").assertExists()
            onNodeWithText("No prazo: 11").assertExists()
            assertEquals(1, source.reads)
        }

    @Test
    fun rolesWithoutThePermissionSeeTheSameSectionsAndTheSourceIsNotAsked() =
        runComposeUiTest {
            listOf(setOf("audit.read"), setOf("reservations.reservations.read", "frontdesk.stays.checkin")).forEach {
                val source = FakePurgeSimulationSource()
                val connection = Connection(source)
                setContent { ZenyTheme { ManagementArea(connection.proxy, "s-1", it, {}) } }
                waitForIdle()
                onNodeWithTag("management-section-PURGE_SIMULATION").assertDoesNotExist()
                assertEquals(0, connection.purgeAsked, it.toString())
                assertEquals(0, source.reads)
            }
        }

    @Test
    fun auditAndPurgeTogetherOfferBothInOrder() =
        runComposeUiTest {
            val connection = Connection(FakePurgeSimulationSource())
            val audit = FakeAuditSource()
            val withAudit =
                Proxy.newProxyInstance(
                    ServerConnection::class.java.classLoader,
                    arrayOf(ServerConnection::class.java),
                ) { _, method, args ->
                    if (method.name ==
                        "auditSource"
                    ) {
                        audit
                    } else {
                        method.invoke(connection.proxy, *(args ?: emptyArray()))
                    }
                } as ServerConnection
            setContent {
                ZenyTheme { ManagementArea(withAudit, "s-1", setOf(AUDIT_READ, GUESTS_PURGE_SIMULATE), {}) }
            }
            waitForIdle()
            onNodeWithTag("management-section-AUDIT").assertExists()
            onNodeWithTag("management-section-PURGE_SIMULATION").assertExists()
        }
}
