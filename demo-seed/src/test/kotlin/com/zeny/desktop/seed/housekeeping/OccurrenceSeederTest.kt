package com.zeny.desktop.seed.housekeeping

import com.zeny.desktop.core.types.Money
import com.zeny.desktop.seed.config.SeededConfig
import com.zeny.desktop.seed.data.DemoCatalog
import com.zeny.desktop.seed.data.SeedReport
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A porta das ocorrências num teste: guarda o que foi registrado, como o servidor, e lista só as descrições. */
internal class FakeOccurrenceGateway : OccurrenceGateway {
    val found = mutableListOf<FoundItemSpec>()
    val damages = mutableListOf<DamageSpec>()

    override suspend fun foundDescriptions(): Set<String> = found.map { it.description }.toSet()

    override suspend fun damageDescriptions(): Set<String> = damages.map { it.description }.toSet()

    override suspend fun registerFound(item: FoundItemSpec) {
        found += item
    }

    override suspend fun registerDamage(damage: DamageSpec) {
        damages += damage
    }
}

class OccurrenceSeederTest {
    private val date = LocalDate.of(2026, 11, 27)
    private val data = DemoCatalog.build(date)
    private val config =
        SeededConfig(
            roomTypeIds = emptyMap(),
            roomIds = data.rooms.associate { it.number to "room-${it.number}" },
            ratePlanId = "plan-1",
            activeRoomsByType = emptyMap(),
            outOfOrderRoomsByType = emptyMap(),
        )
    private val gateway = FakeOccurrenceGateway()
    private val reserved = data.reservations.mapNotNull { it.roomNumber }.toSet()
    private val inHouse =
        data.reservations
            .filter { it.checkIn }
            .mapNotNull { it.roomNumber }
            .toSet()

    private suspend fun seed(
        spec: com.zeny.desktop.seed.data.DemoData = data,
        report: SeedReport = SeedReport(),
    ) = report.also { OccurrenceSeeder(gateway, it).seed(spec, config) }

    @Test
    fun seedsAFoundItemOnAVacantRoomAndADamageOnAnInHouseRoom() =
        runTest {
            val report = seed()

            val item = gateway.found.single()
            assertEquals("Guarda-chuva preto (demonstração)", item.description)
            assertEquals("Recepção, armário 1", item.storagePlace)
            assertTrue(item.roomId.removePrefix("room-") !in reserved, "a UH do achado é vaga")
            val damage = gateway.damages.single()
            assertEquals("Mancha no carpete (demonstração)", damage.description)
            assertEquals(Money.parse("150.00"), damage.estimatedCost)
            assertTrue(damage.roomId.removePrefix("room-") in inHouse, "a UH do dano tem hospedagem do seed")
            assertEquals(listOf("Achados e danos: 2 criados, 0 já existiam"), report.lines())
        }

    @Test
    fun occurrenceSeedIsIdempotent() =
        runTest {
            seed()
            val again = seed()

            assertEquals(1, gateway.found.size)
            assertEquals(1, gateway.damages.size)
            assertEquals(listOf("Achados e danos: 0 criados, 2 já existiam"), again.lines())
        }

    @Test
    fun withoutAnInHouseStayTheDamageFallsBackToAVacantRoomAndWarns() =
        runTest {
            val noStays = data.copy(reservations = data.reservations.filter { !it.checkIn })
            val report = seed(noStays)

            val stillReserved = noStays.reservations.mapNotNull { it.roomNumber }.toSet()
            val damageRoom =
                gateway.damages
                    .single()
                    .roomId
                    .removePrefix("room-")
            assertTrue(damageRoom !in stillReserved)
            assertEquals(2, report.lines().size)
            assertTrue(report.warnings().single().startsWith("sem hospedagem do seed"))
        }

    @Test
    fun reportLineAndToStringCarryNoDescriptions() =
        runTest {
            val report = seed()

            assertFalse(report.toString().contains("Guarda-chuva"))
            assertFalse(report.toString().contains("carpete"))
            assertFalse(
                gateway.found
                    .single()
                    .toString()
                    .contains("Guarda-chuva"),
            )
            assertFalse(
                gateway.damages
                    .single()
                    .toString()
                    .contains("carpete"),
            )
        }
}
