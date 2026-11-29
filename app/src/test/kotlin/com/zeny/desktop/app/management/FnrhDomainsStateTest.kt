package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private val READER = setOf(FNRH_DOMAINS_READ)
private val BOTH = setOf(FNRH_DOMAINS_READ, FNRH_SETTINGS_MANAGE)

/** A aba "Domínios": os dez domínios, os rótulos e o "Atualizar do Serpro". */
@OptIn(ExperimentalCoroutinesApi::class)
class FnrhDomainsStateTest {
    private fun TestScope.state(
        source: FakeFnrhSource,
        permissions: Set<String> = BOTH,
    ) = FnrhDomainsState(source, backgroundScope, permissions).also { runCurrent() }

    private fun source() =
        FakeFnrhSource().also {
            it.domainValues =
                mapOf(
                    "transport-modes" to listOf(fnrhDomainValue("1", "Aéreo"), fnrhDomainValue("2", "Rodoviário")),
                    "genders" to listOf(fnrhDomainValue("M", "Masculino")),
                )
        }

    @Test
    fun tenDomainsWithPortugueseNames() =
        runTest {
            val state = state(source())
            assertEquals(10, state.domains.size)
            assertEquals("Meios de transporte", state.domains.first { it.apiName == "transport-modes" }.label)
            assertEquals("Motivos da viagem", state.domains.first { it.apiName == "travel-reasons" }.label)
        }

    @Test
    fun chooseShowsTheLabelOfEachValue() =
        runTest {
            val state = state(source())
            state.choose("transport-modes")
            runCurrent()
            assertEquals(listOf("Aéreo", "Rodoviário"), state.values)
            state.choose("genders")
            runCurrent()
            assertEquals(listOf("Masculino"), state.values)
        }

    @Test
    fun refreshShowsCountsPerDomain() =
        runTest {
            val source = source()
            source.refresh = fnrhRefresh("transport-modes" to 2, "genders" to 5, "novo-dominio" to 1)
            val state = state(source)
            state.choose("transport-modes")
            runCurrent()
            state.refresh()
            runCurrent()
            assertEquals(
                listOf("Meios de transporte: 2", "Gêneros: 5", "Outro (novo-dominio): 1"),
                state.counts,
            )
            assertEquals(2, source.domainReads.count { it == "transport-modes" }, "relê a lista aberta")
        }

    @Test
    fun refreshRefusalKeepsTheValues() =
        runTest {
            val source = source()
            val state = state(source)
            state.choose("transport-modes")
            runCurrent()
            val cases =
                mapOf(
                    422 to ("FNRH_NOT_CONFIGURED" to "A integração com a FNRH não está configurada."),
                    -1 to ("FNRH_CREDENTIALS_REJECTED" to "A FNRH recusou as credenciais configuradas."),
                    503 to ("FNRH_UNAVAILABLE" to "A FNRH está indisponível no momento. Tente de novo em instantes."),
                    502 to ("FNRH_REJECTED" to "A FNRH recusou o envio."),
                )
            cases.forEach { (status, case) ->
                source.refreshFailure =
                    ApiError.Problem(if (status == -1) 422 else status, case.first, null, emptyList())
                state.refresh()
                runCurrent()
                assertEquals(case.second, state.message)
                assertEquals(listOf("Aéreo", "Rodoviário"), state.values)
                assertTrue(state.counts.isEmpty())
            }
        }

    @Test
    fun refreshNeedsSettingsManage() =
        runTest {
            val source = source()
            val state = state(source, READER)
            state.refresh()
            runCurrent()
            assertEquals(0, source.refreshes)
            assertEquals(false, state.canRefresh)
        }

    @Test
    fun withoutDomainsReadTheListIsNotRead() =
        runTest {
            val source = source()
            val state = state(source, setOf(FNRH_SETTINGS_MANAGE))
            state.choose("transport-modes")
            runCurrent()
            assertTrue(source.domainReads.isEmpty())
            assertEquals(true, state.canRefresh)
        }
}
