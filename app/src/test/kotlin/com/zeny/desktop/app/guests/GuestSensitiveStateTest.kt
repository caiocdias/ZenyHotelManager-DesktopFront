package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.FnrhChoice
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.SensitiveDataInput
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "guests.profiles.read"
private const val MANAGE = "guests.profiles.manage"
private const val DOMAINS = "fnrh.domains.read"
private const val RECORDED = "Dados sensíveis gravados"
private const val NONE_RECORDED = "Nenhum dado sensível gravado"
private const val WAIT = "Aguarde a gravação terminar para editar."
private const val WAIT_OTHER = "Aguarde a outra gravação do perfil terminar."
private const val FINISH_EDIT = "Conclua ou cancele a edição dos Dados."

/** A aba Dados FNRH: raça/cor e deficiência só de escrita, as escolhas da FNRH e a trava única de escrita. */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestSensitiveStateTest {
    private val active = GuestVersion(guest(), "\"1\"")
    private val recorded = GuestVersion(guest(hasSensitiveData = true), "\"1\"")

    private fun TestScope.profile(
        source: FakeGuestSource,
        version: GuestVersion = active,
        permissions: Set<String> = setOf(READ, MANAGE, DOMAINS),
    ): GuestProfileState {
        source.profiles[version.guest.id.toString()] = version
        return GuestProfileState(source, version.guest.id.toString(), permissions, backgroundScope).also {
            runCurrent()
        }
    }

    /** O perfil já na aba Dados FNRH, com as escolhas da FNRH lidas. */
    private fun TestScope.onTab(
        source: FakeGuestSource,
        version: GuestVersion = active,
        permissions: Set<String> = setOf(READ, MANAGE, DOMAINS),
    ): GuestProfileState =
        profile(source, version, permissions).also {
            it.selectTab(GuestTab.SENSITIVE)
            runCurrent()
        }

    @Test
    fun tabSaysWhetherDataIsRecordedWithoutAnyValue() =
        runTest {
            val none = onTab(FakeGuestSource())
            assertEquals(NONE_RECORDED, none.sensitive.recordedStatus)

            val some = onTab(FakeGuestSource(), recorded)
            assertEquals(RECORDED, some.sensitive.recordedStatus)
            assertEquals("", some.sensitive.raceColor, "o formulário não começa vazio com dados gravados")
            assertEquals("", some.sensitive.disability)
        }

    @Test
    fun choicesComeFromTheDomainsOnTheFirstOpeningPlusBlank() =
        runTest {
            val source = FakeGuestSource()
            val state = profile(source)
            assertEquals(0, source.disabilityCalls, "as escolhas foram lidas antes de abrir a aba")

            state.selectTab(GuestTab.SENSITIVE)
            runCurrent()
            state.selectTab(GuestTab.DATA)
            state.selectTab(GuestTab.SENSITIVE)
            runCurrent()

            assertEquals(1, source.disabilityCalls)
            assertFalse(state.sensitive.disabilityAsText)
            assertEquals(listOf(FnrhChoice("", "Em branco")) + DISABILITIES, state.sensitive.disabilityOptions)
            assertEquals(
                listOf("Em branco", "Branca", "Preta", "Parda", "Amarela", "Indígena", "Não declarada"),
                GuestText.RACE_COLORS.map(GuestText::raceColor),
            )
            assertEquals(
                listOf("", "WHITE", "BLACK", "BROWN", "YELLOW", "INDIGENOUS", "NOT_DECLARED"),
                GuestText.RACE_COLORS,
            )
        }

    @Test
    fun savingSendsBothFieldsReplacesTheVersionClearsTheFormAndNotifies() =
        runTest {
            val source = FakeGuestSource()
            val state = onTab(source)
            val sensitive = state.sensitive
            sensitive.chooseRaceColor("BROWN")
            sensitive.chooseDisability("FISICA")
            assertTrue(sensitive.canSave)

            sensitive.save()
            runCurrent()

            val (id, input) = source.sensitiveCalls.single()
            assertEquals(active.guest.id.toString(), id)
            assertEquals(SensitiveDataInput("BROWN", "FISICA"), input)
            assertEquals("\"2\"", state.version?.etag)
            assertEquals(RECORDED, sensitive.recordedStatus)
            assertEquals("", sensitive.raceColor)
            assertEquals("", sensitive.disability)
            assertEquals("Gravação concluída.", sensitive.notice)
            assertFalse(sensitive.busy)
            assertFalse(state.writeBusy)
        }

    @Test
    fun aBlankFieldGoesAsNull() =
        runTest {
            val source = FakeGuestSource()
            val sensitive = onTab(source).sensitive
            sensitive.chooseRaceColor("NOT_DECLARED")

            sensitive.save()
            runCurrent()

            assertEquals(SensitiveDataInput("NOT_DECLARED", null), source.sensitiveCalls.single().second)
        }

    @Test
    fun choicesOutsideTheListsAreIgnored() =
        runTest {
            val sensitive = onTab(FakeGuestSource()).sensitive

            sensitive.chooseRaceColor("GREEN")
            sensitive.chooseDisability("INVENTADA")
            sensitive.typeDisability("FISICA")

            assertEquals("", sensitive.raceColor)
            assertEquals("", sensitive.disability, "o texto livre valeu com a lista da FNRH")
            assertFalse(sensitive.canSave)
        }

    @Test
    fun savingBothEmptyWithRecordedDataAsksToErase() =
        runTest {
            val source = FakeGuestSource()
            val sensitive = onTab(source, recorded).sensitive
            assertTrue(sensitive.canSave)

            sensitive.save()
            runCurrent()

            assertTrue(source.sensitiveCalls.isEmpty(), "apagou sem confirmação")
            assertTrue(sensitive.confirmingErase)
            assertEquals("Apagar os dados sensíveis gravados?", GuestText.SENSITIVE_ERASE)

            sensitive.cancelErase()
            runCurrent()
            assertFalse(sensitive.confirmingErase)
            assertTrue(source.sensitiveCalls.isEmpty())

            sensitive.save()
            sensitive.confirmErase()
            runCurrent()

            assertEquals(SensitiveDataInput(null, null), source.sensitiveCalls.single().second)
            assertEquals(NONE_RECORDED, sensitive.recordedStatus)
        }

    @Test
    fun bothEmptyWithoutRecordedDataHasNothingToSave() =
        runTest {
            val source = FakeGuestSource()
            val sensitive = onTab(source).sensitive

            assertFalse(sensitive.canSave)
            sensitive.save()
            sensitive.confirmErase()
            runCurrent()

            assertFalse(sensitive.confirmingErase)
            assertTrue(source.sensitiveCalls.isEmpty())
        }

    @Test
    fun valuesVanishWhenLeavingTheTabAndClosingTheProfile() =
        runTest {
            val source = FakeGuestSource()
            val state = onTab(source)
            state.sensitive.chooseRaceColor("BLACK")
            state.sensitive.chooseDisability("VISUAL")

            state.selectTab(GuestTab.CONSENTS)

            assertEquals("", state.sensitive.raceColor)
            assertEquals("", state.sensitive.disability)

            state.selectTab(GuestTab.SENSITIVE)
            state.sensitive.chooseRaceColor("BLACK")
            state.sensitive.chooseDisability("VISUAL")
            state.close()

            assertEquals("", state.sensitive.raceColor)
            assertEquals("", state.sensitive.disability)
            state.sensitive.save()
            runCurrent()
            assertTrue(source.sensitiveCalls.isEmpty())
        }

    @Test
    fun disabilityFallsBackToTextWhenDomainsFail() =
        runTest {
            val failures =
                listOf(
                    ApiError.Problem(403, "ACCESS_DENIED", null, emptyList()),
                    ApiError.Network(IOException("sem rede")),
                    null,
                )
            failures.forEach { failure ->
                val source =
                    FakeGuestSource().apply {
                        disabilitiesFailure = failure
                        if (failure == null) disabilities = emptyList()
                    }
                val sensitive = onTab(source).sensitive

                assertTrue(sensitive.disabilityAsText, "sem campo de texto com a falha $failure")
                assertEquals(emptyList(), sensitive.disabilityOptions)
                assertNull(sensitive.error, "a falha dos domínios virou erro da aba")

                sensitive.typeDisability("fisica x")
                source.sensitiveFailure =
                    ApiError.Problem(
                        400,
                        "SENSITIVE_DATA_INVALID",
                        "invalid",
                        listOf(FieldError("disability", "SENSITIVE_DATA_INVALID", "invalid")),
                    )
                sensitive.save()
                runCurrent()

                assertEquals(SensitiveDataInput(null, "FISICA X"), source.sensitiveCalls.single().second)
                assertEquals("O código de deficiência informado é inválido.", sensitive.disabilityError)
                assertNull(sensitive.error)
                assertEquals("fisica x", sensitive.disability, "o código digitado sumiu com a recusa")

                sensitive.typeDisability("FISICA")
                assertNull(sensitive.disabilityError)
            }
        }

    @Test
    fun withoutDomainsPermissionNoCallAndTextField() =
        runTest {
            val source = FakeGuestSource()
            val sensitive = onTab(source, permissions = setOf(READ, MANAGE)).sensitive

            assertEquals(0, source.disabilityCalls)
            assertTrue(sensitive.disabilityAsText)
            sensitive.typeDisability("AUDITIVA_SURDEZ")
            sensitive.save()
            runCurrent()

            assertEquals(SensitiveDataInput(null, "AUDITIVA_SURDEZ"), source.sensitiveCalls.single().second)
        }

    @Test
    fun saveWaitsForTheDomainChoices() =
        runTest {
            val source = FakeGuestSource()
            val gate = CompletableDeferred<List<FnrhChoice>>()
            val slow =
                object : GuestSource by source {
                    override suspend fun disabilityChoices(): List<FnrhChoice> = gate.await()
                }
            source.profiles[active.guest.id.toString()] = active
            val permissions = setOf(READ, MANAGE, DOMAINS)
            val state = GuestProfileState(slow, active.guest.id.toString(), permissions, backgroundScope)
            runCurrent()
            state.selectTab(GuestTab.SENSITIVE)
            runCurrent()

            assertTrue(state.sensitive.choicesLoading)
            assertFalse(state.sensitive.disabilityAsText)
            state.sensitive.chooseRaceColor("WHITE")
            assertFalse(state.sensitive.canSave, "gravaria a deficiência em branco antes de a lista chegar")

            gate.complete(DISABILITIES)
            runCurrent()

            assertTrue(state.sensitive.canSave)
        }

    @Test
    fun failureShowsTheCatalogMessageKeepsTheChoicesAndReleasesTheLock() =
        runTest {
            val source = FakeGuestSource()
            source.sensitiveFailure = ApiError.Problem(409, "GUEST_ANONYMIZED", "Conflict", emptyList())
            val state = onTab(source)
            state.sensitive.chooseRaceColor("YELLOW")

            state.sensitive.save()
            runCurrent()

            assertNotNull(state.sensitive.error)
            assertFalse(
                state.sensitive.error
                    .orEmpty()
                    .contains("GUEST_ANONYMIZED"),
            )
            assertEquals("YELLOW", state.sensitive.raceColor)
            assertFalse(state.writeBusy)
            assertEquals("\"1\"", state.version?.etag)
        }

    @Test
    fun sensitiveWriteIsRefusedWhileEditIsOpen() =
        runTest {
            val source = FakeGuestSource()
            val state = onTab(source)
            state.startEdit()
            assertNotNull(state.edit)
            state.sensitive.chooseRaceColor("WHITE")

            assertFalse(state.sensitive.canSave)
            assertEquals(FINISH_EDIT, state.sensitive.hint)
            state.sensitive.save()
            runCurrent()

            assertTrue(source.sensitiveCalls.isEmpty())
            assertFalse(state.writeBusy)

            state.cancelEdit()
            assertTrue(state.sensitive.canSave)
            assertNull(state.sensitive.hint)
        }

    @Test
    fun editIsBlockedWhileASensitiveWriteIsInFlight() =
        runTest {
            val source = FakeGuestSource()
            val gate = CompletableDeferred<Unit>()
            source.sensitiveGate = gate
            val state = onTab(source)
            state.sensitive.chooseRaceColor("WHITE")
            state.sensitive.save()
            runCurrent()
            assertTrue(state.sensitive.busy)
            assertTrue(state.writeBusy)
            assertNull(state.sensitive.hint, "a própria gravação virou \"outra gravação\"")

            state.selectTab(GuestTab.DATA)
            assertFalse(state.canEdit)
            assertEquals(WAIT, state.editHint)
            assertFalse(state.canDismiss, "o perfil fecha com a gravação em voo")
            state.startEdit()
            assertNull(state.edit, "a edição abriu com os dados sensíveis em voo")

            gate.complete(Unit)
            runCurrent()

            assertTrue(state.canEdit)
            state.startEdit()
            assertNotNull(state.edit).save()
            runCurrent()
            assertEquals(
                "\"2\"",
                source.updateCalls
                    .single()
                    .first.etag,
                "a edição salvou com o ETag velho",
            )
        }

    @Test
    fun onlyOneProfileWriteAtATime() =
        runTest {
            // Um consentimento em voo: os dados sensíveis esperam.
            val consentSource = FakeGuestSource()
            val consentGate = CompletableDeferred<Unit>()
            consentSource.consentGate = consentGate
            val first = onTab(consentSource)
            first.consents.grantPurpose = "MARKETING"
            first.consents.grantSource = "PHONE"
            first.consents.grant()
            runCurrent()
            first.sensitive.chooseRaceColor("WHITE")

            assertFalse(first.sensitive.canSave)
            assertEquals(WAIT_OTHER, first.sensitive.hint)
            first.sensitive.save()
            runCurrent()
            assertTrue(consentSource.sensitiveCalls.isEmpty(), "gravou com um consentimento em voo")
            consentGate.complete(Unit)
            runCurrent()

            // Um documento em voo: idem.
            val documentSource = FakeGuestSource().apply { writeGate = CompletableDeferred() }
            val second = onTab(documentSource)
            second.documents.draftNumber = "52998224725"
            second.documents.add()
            runCurrent()
            second.sensitive.chooseRaceColor("WHITE")
            second.sensitive.save()
            runCurrent()
            assertTrue(documentSource.sensitiveCalls.isEmpty(), "gravou com um documento em voo")
            assertNotNull(documentSource.writeGate).complete(Unit)
            runCurrent()

            // Os dados sensíveis em voo: documento e consentimento esperam.
            val sensitiveSource = FakeGuestSource()
            val sensitiveGate = CompletableDeferred<Unit>()
            sensitiveSource.sensitiveGate = sensitiveGate
            val third = onTab(sensitiveSource)
            third.sensitive.chooseRaceColor("WHITE")
            third.sensitive.save()
            runCurrent()

            assertFalse(third.documents.canManage)
            assertEquals(WAIT_OTHER, third.documents.manageHint)
            third.documents.draftNumber = "52998224725"
            third.documents.add()
            assertFalse(third.consents.canGrant)
            third.consents.grantPurpose = "MARKETING"
            third.consents.grantSource = "PHONE"
            third.consents.grant()
            runCurrent()
            assertTrue(sensitiveSource.addCalls.isEmpty(), "acrescentou com os dados sensíveis em voo")
            assertTrue(sensitiveSource.grantCalls.isEmpty(), "concedeu com os dados sensíveis em voo")

            sensitiveGate.complete(Unit)
            runCurrent()
            assertFalse(third.writeBusy)
            assertTrue(third.documents.canManage)
        }

    @Test
    fun withoutManageOrOnANonActiveProfileThereIsNoForm() =
        runTest {
            val readerSource = FakeGuestSource()
            val reader = onTab(readerSource, permissions = setOf(READ, DOMAINS))
            assertFalse(reader.sensitive.canRecord)
            assertEquals(NONE_RECORDED, reader.sensitive.recordedStatus)
            assertEquals(0, readerSource.disabilityCalls, "leu as escolhas sem formulário")

            val anonymized =
                GuestVersion(guest(status = GuestResponse.Status.ANONYMIZED, hasSensitiveData = true), "\"1\"")
            val source = FakeGuestSource()
            val closed = onTab(source, anonymized)
            assertFalse(closed.sensitive.canRecord)
            assertEquals(RECORDED, closed.sensitive.recordedStatus)
            closed.sensitive.chooseRaceColor("WHITE")
            closed.sensitive.save()
            closed.sensitive.confirmErase()
            runCurrent()
            assertTrue(source.sensitiveCalls.isEmpty())
            assertEquals(0, source.disabilityCalls, "leu as escolhas sem formulário")
        }

    @Test
    fun toStringHidesTheValues() =
        runTest {
            val state = onTab(FakeGuestSource())
            state.sensitive.chooseRaceColor("INDIGENOUS")
            state.sensitive.chooseDisability("VISUAL")

            val text = state.sensitive.toString()

            assertFalse(text.contains("INDIGENOUS"), text)
            assertFalse(text.contains("VISUAL"), text)
            assertFalse(state.toString().contains("INDIGENOUS"))
        }

    @Test
    fun typedDisabilityCodeGoesInUppercase() =
        runTest {
            val source = FakeGuestSource()
            val sensitive = onTab(source, permissions = setOf(READ, MANAGE)).sensitive

            sensitive.typeDisability("  fisica ")
            sensitive.save()
            runCurrent()

            assertEquals(SensitiveDataInput(null, "FISICA"), source.sensitiveCalls.single().second)
        }

    @Test
    fun fieldRefusalSurvivesLeavingTheTab() =
        runTest {
            val source = FakeGuestSource()
            val state = onTab(source, permissions = setOf(READ, MANAGE))
            source.sensitiveFailure =
                ApiError.Problem(400, "SENSITIVE_DATA_INVALID", "invalid", emptyList())
            val gate = CompletableDeferred<Unit>()
            source.sensitiveGate = gate

            state.sensitive.typeDisability("xx")
            state.sensitive.save()
            runCurrent()
            state.selectTab(GuestTab.DATA)
            gate.complete(Unit)
            runCurrent()
            state.selectTab(GuestTab.SENSITIVE)

            assertEquals("O código de deficiência informado é inválido.", state.sensitive.error)
            assertNull(state.sensitive.disabilityError)
            assertEquals("", state.sensitive.disability, "o código digitado ficou depois de sair da aba")

            // A recusa vista na aba também fica ao sair e voltar.
            source.sensitiveFailure =
                ApiError.Problem(400, "SENSITIVE_DATA_INVALID", "invalid", emptyList())
            source.sensitiveGate = null
            state.sensitive.typeDisability("yy")
            state.sensitive.save()
            runCurrent()
            assertEquals("O código de deficiência informado é inválido.", state.sensitive.disabilityError)
            state.selectTab(GuestTab.DATA)

            assertEquals("O código de deficiência informado é inválido.", state.sensitive.error)
        }
}
