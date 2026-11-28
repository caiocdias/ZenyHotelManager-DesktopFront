package com.zeny.desktop.app.session

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class CoreMySessionsSourceTest {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    @Test
    fun mySessionsSourceIsWiredToTheAccessFacade() =
        runTest {
            val core = ZenyCore(checkNotNull(ServerUrl.parse("http://servidor.teste")), MemorySettings())
            CoreConnection(core).use { connection ->
                val source = assertNotNull(connection.mySessionsSource())

                // O id é validado pela fachada do `core`, antes de ir à rede.
                assertFailsWith<IllegalArgumentException> { source.revokeMySession("não-é-uuid") }
            }
        }
}
