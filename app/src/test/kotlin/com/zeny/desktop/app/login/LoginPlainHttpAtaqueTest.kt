package com.zeny.desktop.app.login

import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.ProbeResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Ataque da M7 E18: "Entrar" e "Testar" não vão por `http://` a host fora da rede local, nem com host enganoso. */
class LoginPlainHttpAtaqueTest {
    private class Backend : LoginBackend {
        val probed = mutableListOf<String>()
        val logged = mutableListOf<String>()

        override suspend fun probe(url: ServerUrl): ProbeResult {
            probed += url.value
            return ProbeResult.Ok("1.0")
        }

        override suspend fun login(
            url: ServerUrl,
            login: String,
            password: String,
        ): LoginOutcome {
            logged += url.value
            return LoginOutcome.Success
        }
    }

    private val plainHttp = "Endereço sem criptografia fora da rede local. Use https://endereço."
    private val invalid = "Endereço inválido. Use https://endereço ou http://endereço:porta."

    /** Recusa por `http://` fora da rede ou por endereço inválido (a forma numérica que o `URI` não lê como host). */
    private val refusals = setOf(plainHttp, invalid)

    private val publicLookalikes =
        listOf(
            "http://localhost.exemplo.com",
            "http://192.168.0.10.exemplo.com:8088",
            "http://10.0.0.1.nip.io",
            "http://exemplo.local.com.br",
            "http://3232235530:8088",
            "http://0x7f.1",
            "http://127.1",
            "http://0177.0.0.1",
            "http://192.168.000.010",
            "http://[::ffff:192.168.0.1]",
            "http://[fe80::1]:8088",
            "HTTP://HOTEL.EXEMPLO.COM",
            "http://exemplo.com.",
            "  http://hotel.exemplo.com:8088  ",
            "http://172.32.0.1",
        )

    private fun TestScope.state(
        backend: Backend,
        server: String,
    ) = LoginState(backend, server, "ana", this).also { it.password = "segredo-1" }

    @Test
    fun enterNeverSendsThePasswordToALookalikeHost() =
        runTest {
            publicLookalikes.forEach { raw ->
                val backend = Backend()
                val state = state(backend, raw)
                var outcomes = 0
                state.submit { outcomes++ }
                advanceUntilIdle()
                assertTrue(backend.logged.isEmpty(), "a senha foi para <$raw>")
                assertTrue(state.message in refusals, "<$raw>: ${state.message}")
                assertEquals(0, outcomes)
            }
        }

    @Test
    fun testConnectionNeverProbesALookalikeHost() =
        runTest {
            publicLookalikes.forEach { raw ->
                val backend = Backend()
                val state = state(backend, raw)
                state.testConnection()
                advanceUntilIdle()
                assertTrue(backend.probed.isEmpty(), "sondou <$raw>")
                assertTrue(state.probeMessage in refusals, "<$raw>: ${state.probeMessage}")
            }
        }

    @Test
    fun correctingToAPrivateAddressLogsInOnceThere() =
        runTest {
            val backend = Backend()
            val state = state(backend, "http://192.168.0.10.exemplo.com:8088")
            state.submit {}
            advanceUntilIdle()
            state.server = " http://192.168.0.10:8088/ "
            state.submit {}
            advanceUntilIdle()
            assertEquals(listOf("http://192.168.0.10:8088"), backend.logged)
        }
}
