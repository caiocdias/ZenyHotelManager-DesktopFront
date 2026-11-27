package com.zeny.desktop.app.session

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.LocalValidationException
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class CoreNotificationsSourceTest {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private class Bare : ServerConnection {
        override val state get() = error("não usado")

        override suspend fun login(
            login: String,
            password: String,
        ) = error("não usado")

        override suspend fun changePassword(
            current: String,
            new: String,
        ) = error("não usado")

        override suspend fun retryPasswordChangeRefresh() = error("não usado")

        override suspend fun logout() = error("não usado")

        override suspend fun me() = error("não usado")

        override suspend fun hotel() = error("não usado")

        override suspend fun businessDate() = error("não usado")

        override suspend fun grant(
            required: com.zeny.desktop.core.error.ApiError.ApprovalRequired,
            input: com.zeny.desktop.core.facade.ApprovalInput,
        ) = error("não usado")

        override fun close() = Unit
    }

    @Test
    fun notificationsSourceIsWiredToTheNotificationsFacade() =
        runTest {
            val core = ZenyCore(checkNotNull(ServerUrl.parse("http://servidor.teste")), MemorySettings())
            CoreConnection(core).use { connection ->
                val source = assertNotNull(connection.notificationsSource())

                // O id é validado pela fachada do `core`, antes de ir à rede.
                assertFailsWith<IllegalArgumentException> { source.notification("não-é-uuid") }
                assertFailsWith<IllegalArgumentException> { source.read("não-é-uuid") }
                // A gravação também: a lista vazia é recusada pela fachada antes da rede.
                assertFailsWith<LocalValidationException> { source.updatePreferences(emptyList()) }
            }
        }

    @Test
    fun connectionWithoutThePortHasNoBell() {
        assertNull(Bare().notificationsSource())
    }
}
