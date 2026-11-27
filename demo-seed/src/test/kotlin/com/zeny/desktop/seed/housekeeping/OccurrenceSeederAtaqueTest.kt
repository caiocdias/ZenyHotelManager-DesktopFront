package com.zeny.desktop.seed.housekeeping

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.config.SeededConfig
import com.zeny.desktop.seed.data.DemoCatalog
import com.zeny.desktop.seed.data.DemoData
import com.zeny.desktop.seed.data.SeedReport
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A leitura das descrições falha: o seed não pode tomar a falha por "nada existe" e criar de novo. */
private class FailingReadGateway(
    private val failFound: Boolean,
) : OccurrenceGateway {
    val registered = mutableListOf<String>()

    override suspend fun foundDescriptions(): Set<String> =
        if (failFound) throw ApiError.Network(IOException("fora")) else emptySet()

    override suspend fun damageDescriptions(): Set<String> = throw ApiError.Network(IOException("fora"))

    override suspend fun registerFound(item: FoundItemSpec) {
        registered += "found"
    }

    override suspend fun registerDamage(damage: DamageSpec) {
        registered += "damage"
    }
}

/** Ataque do testador de etapa (M6 E11) ao seed do achado e do dano: sem UH vaga e com a leitura falhando. */
class OccurrenceSeederAtaqueTest {
    private val data = DemoCatalog.build(LocalDate.of(2026, 11, 27))
    private val config =
        SeededConfig(
            roomTypeIds = emptyMap(),
            roomIds = data.rooms.associate { it.number to "room-${it.number}" },
            ratePlanId = "plan-1",
            activeRoomsByType = emptyMap(),
            outOfOrderRoomsByType = emptyMap(),
        )

    private suspend fun seeded(
        spec: DemoData,
        gateway: OccurrenceGateway,
    ) = SeedReport().also { OccurrenceSeeder(gateway, it).seed(spec, config) }

    @Test
    fun withoutAVacantRoomNothingIsCreatedAndItWarns() =
        runTest {
            val gateway = FakeOccurrenceGateway()
            val allBlocked = data.copy(rooms = data.rooms.map { it.copy(outOfOrder = true) })

            val report = seeded(allBlocked, gateway)

            assertTrue(gateway.found.isEmpty())
            assertTrue(gateway.damages.isEmpty())
            assertTrue(report.warnings().single().startsWith("nenhuma UH vaga"), report.warnings().toString())
            assertTrue(report.lines().none { it.startsWith("Achados e danos") }, "contou o que não fez")
        }

    @Test
    fun aVacantRoomWithoutTheIdOfTheServerCountsAsNoVacantRoom() =
        runTest {
            val gateway = FakeOccurrenceGateway()
            val reserved = data.reservations.mapNotNull { it.roomNumber }.toSet()
            val onlyReserved = config.copy(roomIds = config.roomIds.filterKeys { it in reserved })

            val report = SeedReport().also { OccurrenceSeeder(gateway, it).seed(data, onlyReserved) }

            assertTrue(gateway.found.isEmpty(), "o achado foi para uma UH reservada")
            assertTrue(report.warnings().single().startsWith("nenhuma UH vaga"))
        }

    @Test
    fun aFailedReadOfTheDescriptionsCreatesNothing() =
        runTest {
            val foundFails = FailingReadGateway(failFound = true)
            assertFailsWith<ApiError> { seeded(data, foundFails) }
            assertEquals(emptyList(), foundFails.registered)

            val damagesFail = FailingReadGateway(failFound = false)
            assertFailsWith<ApiError> { seeded(data, damagesFail) }
            assertTrue("damage" !in damagesFail.registered, "registrou o dano sem saber se ele já existia")
        }
}
