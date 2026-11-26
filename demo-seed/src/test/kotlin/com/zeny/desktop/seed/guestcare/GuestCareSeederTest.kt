package com.zeny.desktop.seed.guestcare

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.data.GuestCareCatalog
import com.zeny.desktop.seed.data.SeedItem
import com.zeny.desktop.seed.data.SeedReport
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class GuestCareSeederTest {
    private val spec = GuestCareCatalog.build()
    private val fake = FakeGuestCareGateway()
    private val bytes = byteArrayOf(1, 2, 3)

    private fun seeder(report: SeedReport) = GuestCareSeeder(fake, report) { bytes }

    private fun restrictedId() = fake.guests.getValue(spec.restricted.cpf)

    @Test
    fun createsTheThreeItemsOnAFreshServer() =
        runTest {
            val report = SeedReport()
            seeder(report).seed(spec)
            assertEquals(setOf(spec.toAnonymize.cpf, spec.restricted.cpf), fake.guests.keys)
            assertEquals(setOf(restrictedId()), fake.restricted)
            assertEquals(spec.restrictionReason, fake.reasons[restrictedId()])
            assertEquals(1, fake.attachments.getValue(restrictedId()).size)
            assertEquals(spec.attachmentPurpose, fake.lastPurpose)
            assertEquals("png", fake.lastExtension)
            assertEquals(2, report.createdCount(SeedItem.GUEST))
        }

    @Test
    fun secondRunKeepsEverything() =
        runTest {
            seeder(SeedReport()).seed(spec)
            val report = SeedReport()
            seeder(report).seed(spec)
            assertEquals(2, fake.guests.size)
            assertEquals(1, fake.restrictCalls)
            assertEquals(1, fake.attachCalls)
            assertEquals(1, fake.attachments.getValue(restrictedId()).size)
            assertEquals(0, report.createdCount(SeedItem.GUEST))
            assertEquals(2, report.keptCount(SeedItem.GUEST))
        }

    @Test
    fun liftedRestrictionIsNotPutBack() =
        runTest {
            seeder(SeedReport()).seed(spec)
            fake.restricted.clear()
            seeder(SeedReport()).seed(spec)
            assertEquals(1, fake.restrictCalls)
            assertFalse(restrictedId() in fake.restricted)
        }

    @Test
    fun anonymizedGuestIsCreatedAgain() =
        runTest {
            seeder(SeedReport()).seed(spec)
            val first = fake.guests.getValue(spec.toAnonymize.cpf)
            fake.guests.remove(spec.toAnonymize.cpf)
            val report = SeedReport()
            seeder(report).seed(spec)
            assertNotEquals(first, fake.guests.getValue(spec.toAnonymize.cpf))
            assertTrue("hóspede para anonimizar: criado" in report.lines(), report.lines().toString())
            assertTrue("hóspede na lista de restrição: já existia" in report.lines(), report.lines().toString())
            assertEquals(1, fake.restrictCalls)
        }

    @Test
    fun refusedUploadWarnsAndGoesOn() =
        runTest {
            fake.attachFailure = ApiError.Problem(403, "FORBIDDEN", null, emptyList())
            val report = SeedReport()
            seeder(report).seed(spec)
            assertEquals(2, fake.guests.size)
            assertEquals(setOf(restrictedId()), fake.restricted)
            assertEquals(1, report.warnings().size)
            assertTrue(report.lines().none { it.startsWith("anexo de hóspede") }, report.lines().toString())
        }

    @Test
    fun refusedListingWarnsAndGoesOn() =
        runTest {
            val gateway =
                object : GuestCareGateway by fake {
                    override suspend fun attachmentCount(guestId: String): Int =
                        throw ApiError.Problem(403, "FORBIDDEN", "DETALHE-MARCADO", emptyList())
                }
            val report = SeedReport()
            GuestCareSeeder(gateway, report) { bytes }.seed(spec)
            assertEquals(2, fake.guests.size)
            assertEquals(setOf(restrictedId()), fake.restricted)
            assertEquals(0, fake.attachCalls)
            assertEquals(1, report.warnings().size)
            assertTrue(report.warnings().none { "DETALHE-MARCADO" in it }, report.warnings().toString())
            assertTrue(report.lines().none { it.startsWith("anexo de hóspede") }, report.lines().toString())
        }

    @Test
    fun imageGenerationFailureWarnsAndGoesOn() =
        runTest {
            val failures = listOf<Throwable>(java.awt.AWTError("sem fontes"), IllegalStateException("sem fontes"))
            failures.forEach { failure ->
                val gateway = FakeGuestCareGateway()
                val report = SeedReport()
                GuestCareSeeder(gateway, report) { throw failure }.seed(spec)
                assertEquals(2, gateway.guests.size)
                assertEquals(1, gateway.restrictCalls)
                assertEquals(0, gateway.attachCalls)
                assertEquals(listOf("o anexo do hóspede restrito não foi gerado nesta máquina."), report.warnings())
                assertTrue(report.lines().none { it.startsWith("anexo de hóspede") }, report.lines().toString())
            }
        }

    @Test
    fun cancellationDuringImageGenerationIsNotSwallowed() =
        runTest {
            assertFailsWith<kotlinx.coroutines.CancellationException> {
                GuestCareSeeder(fake, SeedReport()) { throw kotlinx.coroutines.CancellationException("x") }.seed(spec)
            }
        }

    @Test
    fun reportLinesSayCreatedOrKept() =
        runTest {
            val first = SeedReport()
            seeder(first).seed(spec)
            val second = SeedReport()
            seeder(second).seed(spec)
            listOf("hóspede para anonimizar: ", "hóspede na lista de restrição: ", "anexo de hóspede: ").forEach {
                assertTrue("${it}criado" in first.lines(), first.lines().toString())
                assertTrue("${it}já existia" in second.lines(), second.lines().toString())
            }
        }
}
