package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.HotelVersion
import com.zeny.desktop.core.facade.LogoUpload
import com.zeny.desktop.design.pdf.OpenFileChooser
import com.zeny.desktop.sdk.model.AddressDto
import com.zeny.desktop.sdk.model.HotelRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val CLIENT_FILE_ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f99"
private val PNG_HEADER = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)

class HotelDataStateTest {
    private var changed = 0

    private fun TestScope.state(
        source: FakeHotelSettingsSource,
        permissions: Set<String> = setOf(HOTEL_SETTINGS_READ, HOTEL_SETTINGS_MANAGE),
        pickLogo: suspend () -> LogoPick = { LogoPick.Cancelled },
    ) = HotelDataState(source, backgroundScope, permissions, pickLogo, { changed++ }, { CLIENT_FILE_ID })
        .also { runCurrent() }

    private fun HotelDataState.fillRequired() {
        tradeName = "Hotel Novo"
        legalName = "Hotel Novo Ltda"
        cnpj = "11.222.333/0001-81"
        taxRegime = HotelRequest.TaxRegime.LUCRO_REAL
        street = "Rua A"
        number = "1"
        district = "Centro"
        city = "Gramado"
        uf = "rs"
        postalCode = "95670-000"
        ibgeCityCode = "4309100"
    }

    @Test
    fun unconfiguredHotelOpensEmptyWithTheReadTimezone() =
        runTest {
            val source = FakeHotelSettingsSource().apply { hotel = { HotelVersion(unconfiguredHotel(), "\"1\"") } }
            val state = state(source)

            assertEquals("", state.tradeName)
            assertEquals("", state.cnpj)
            assertEquals("", state.street)
            assertNull(state.taxRegime)
            assertEquals("America/Fortaleza", state.timezone)
            assertNull(state.error)

            state.fillRequired()
            state.save()
            runCurrent()

            val (input, etag) = source.updates.single()
            assertEquals("America/Fortaleza", input.timezone)
            assertEquals("\"1\"", etag)
            assertEquals("11222333000181", input.cnpj, "pontuação do CNPJ sai")
            assertEquals("95670000", input.address.postalCode)
            assertEquals(AddressDto.State.RS, input.address.state)
            assertNull(input.cadastur, "opcional vazio vai nulo, nunca \"\"")
            assertNull(input.logoFileId)
        }

    @Test
    fun savingSendsTheReadVersionAndShowsTheNewOne() =
        runTest {
            val source =
                FakeHotelSettingsSource().apply {
                    update = { input, etag -> HotelVersion(configuredHotel(input.tradeName), "\"${etag.length + 7}\"") }
                }
            val state = state(source)
            assertEquals(1, source.reads)
            assertEquals("Hotel Teste", state.tradeName)

            state.tradeName = "Hotel Renomeado"
            state.save()
            runCurrent()

            assertEquals("\"1\"", source.updates[0].second)
            assertEquals("Hotel Renomeado", source.updates[0].first.tradeName)
            assertEquals(LOGO_ID, source.updates[0].first.logoFileId, "o logotipo lido vai de volta")
            assertEquals(HotelSettingsText.SAVED, state.message)
            assertEquals(1, changed)

            state.save()
            runCurrent()
            assertEquals("\"10\"", source.updates[1].second, "a segunda alteração manda a versão devolvida")
        }

    @Test
    fun preconditionFailedOffersReload() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            source.update = { _, _ -> throw ApiError.PreconditionFailed(null) }
            state.tradeName = "Minha edição"
            state.save()
            runCurrent()

            assertEquals("Alguém alterou este registro. Recarregue e tente de novo.", state.message)
            assertTrue(state.staleOffered)
            assertFalse(state.canSave, "sem regravar sozinho")
            state.save()
            runCurrent()
            assertEquals(1, source.updates.size, "a edição não é reenviada")

            source.hotel = { HotelVersion(configuredHotel("Hotel do outro"), "\"9\"") }
            state.reload()
            runCurrent()
            assertEquals("Hotel do outro", state.tradeName, "a edição é descartada")
            assertFalse(state.staleOffered)
            assertNull(state.message)

            source.update = { _, _ -> HotelVersion(configuredHotel(), "\"10\"") }
            state.save()
            runCurrent()
            assertEquals("\"9\"", source.updates[1].second, "recarregar troca a versão")
        }

    @Test
    fun serverRefusalKeepsTheFormAndMarksTheField() =
        runTest {
            val source = FakeHotelSettingsSource()
            val state = state(source)
            val refusal =
                ApiError.Problem(
                    400,
                    "VALIDATION_FAILED",
                    null,
                    listOf(FieldError("cnpj", "INVALID_FORMAT", "CNPJ inválido.")),
                )
            source.update = { _, _ -> throw refusal }
            state.cnpj = "11222333000199"
            state.tradeName = "Digitado"
            state.save()
            runCurrent()

            assertEquals("CNPJ inválido.", state.fieldErrors["cnpj"])
            assertNull(state.message)
            assertEquals("11222333000199", state.cnpj)
            assertEquals("Digitado", state.tradeName)
            assertFalse(state.staleOffered)
            assertTrue(state.canSave)
        }

    @Test
    fun missingRequiredFieldsAreMarkedWithoutGoingToTheServer() =
        runTest {
            val source = FakeHotelSettingsSource().apply { hotel = { HotelVersion(unconfiguredHotel(), "\"1\"") } }
            val state = state(source)
            state.save()
            runCurrent()

            assertTrue(source.updates.isEmpty())
            assertEquals(HotelSettingsText.REQUIRED, state.fieldErrors["tradeName"])
            assertEquals(HotelSettingsText.REQUIRED, state.fieldErrors["cnpj"])
            assertEquals(HotelSettingsText.PICK_TAX_REGIME, state.fieldErrors["taxRegime"])
        }

    @Test
    fun readOnlyWithoutManagePermission() =
        runTest {
            val source = FakeHotelSettingsSource()
            var picked = 0
            val state = state(source, setOf(HOTEL_SETTINGS_READ)) { picked++.let { LogoPick.Cancelled } }

            assertFalse(state.canEdit)
            assertFalse(state.canSave)
            state.tradeName = "x"
            state.save()
            state.chooseLogo()
            runCurrent()

            assertTrue(source.updates.isEmpty())
            assertTrue(source.uploads.isEmpty())
            assertEquals(0, picked, "o seletor nem abre")
        }

    @Test
    fun chosenLogoIsUploadedThenSavedWithTheHotel() =
        runTest {
            val source = FakeHotelSettingsSource()
            val upload = LogoUpload(PNG_HEADER, "png")
            val state = state(source) { LogoPick.Picked(upload) }

            state.chooseLogo()
            runCurrent()

            assertEquals(CLIENT_FILE_ID, source.uploads.single().second)
            assertEquals(HotelSettingsText.LOGO_CHOSEN, state.logoText)
            assertTrue(source.updates.isEmpty(), "o logotipo só é gravado no salvar")

            state.save()
            runCurrent()
            assertEquals(
                NEW_LOGO_ID,
                source.updates
                    .single()
                    .first.logoFileId,
            )
            assertEquals(HotelSettingsText.LOGO_CURRENT, state.logoText)
        }

    @Test
    @Suppress("InjectDispatcher") // o seletor de arquivo do teste roda no Unconfined, sem relógio virtual
    fun refusedLogoShowsTheMessageWithoutCallingTheServer() =
        runTest {
            val dir = Files.createTempDirectory("logo-test")
            val gif: Path = Files.write(dir.resolve("logo.gif"), PNG_HEADER)
            val chooser = OpenFileChooser { gif }
            val source = FakeHotelSettingsSource()
            val state = state(source) { pickLogoFrom(chooser, Dispatchers.Unconfined, Dispatchers.Unconfined) }

            state.chooseLogo()
            runCurrent()

            assertEquals(HotelSettingsText.LOGO_EXTENSION, state.message)
            assertTrue(source.uploads.isEmpty())
            Files.deleteIfExists(gif)
            Files.deleteIfExists(dir)
        }

    @Test
    fun logoUploadRefusalKeepsTheCurrentLogo() =
        runTest {
            val source =
                FakeHotelSettingsSource().apply {
                    upload = {
                        throw ApiError.Problem(422, "LOGO_FILE_INVALID", null, emptyList())
                    }
                }
            val state = state(source) { LogoPick.Picked(LogoUpload(PNG_HEADER, "png")) }
            state.chooseLogo()
            runCurrent()

            assertEquals(HotelSettingsText.LOGO_CURRENT, state.logoText)
            assertTrue(state.message != null)
            state.save()
            runCurrent()
            assertEquals(
                LOGO_ID,
                source.updates
                    .single()
                    .first.logoFileId,
            )
        }
}
