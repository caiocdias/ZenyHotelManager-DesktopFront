package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CleaningTypesStateTest {
    private val manage =
        setOf(HOUSEKEEPING_CONFIG_READ, HOUSEKEEPING_CONFIG_MANAGE, CHECKLIST_TEMPLATES_READ, ROOMS_REGISTRY_READ)

    private fun TestScope.state(
        source: FakeHousekeepingConfigSource,
        permissions: Set<String> = manage,
    ) = CleaningTypesState(source, backgroundScope, permissions).also { runCurrent() }

    private fun CleaningTypesState.fillNew(
        code: String = "retoque",
        name: String = "Retoque",
    ) {
        startCreate()
        this.code = code
        this.name = name
        priority = "2"
    }

    private fun CleaningTypesState.problem(
        status: Int,
        code: String,
    ) = ApiError.Problem(status, code, null, emptyList())

    @Test
    fun createdTypeAppearsInCodeOrder() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.showInactive = true
            assertEquals(listOf("CHECKOUT", "TURNDOWN"), state.visible.map { it.code })
            state.fillNew(code = " deep_clean ", name = "  Profunda ")
            state.addCreditRow()
            state.chooseCreditRoomType(0, ROOM_TYPE_STANDARD)
            state.typeCredit(0, "4")
            state.addCreditRow()
            state.chooseCreditRoomType(1, ROOM_TYPE_SUITE)
            state.typeCredit(1, "6")
            state.requiresInspection = true
            state.save()
            runCurrent()
            val sent = source.creates.single()
            assertEquals("DEEP_CLEAN", sent.code)
            assertEquals("Profunda", sent.name)
            assertEquals(2, sent.defaultPriority)
            assertEquals(
                listOf(ROOM_TYPE_STANDARD to 4, ROOM_TYPE_SUITE to 6),
                sent.credits.map {
                    it.roomTypeId to
                        it.credits
                },
            )
            assertNull(sent.linenChangeEveryNights)
            assertNull(sent.checklistTemplateId)
            assertFalse(state.formOpen)
            assertEquals(listOf("CHECKOUT", "DEEP_CLEAN", "TURNDOWN"), state.visible.map { it.code })
            assertEquals(HousekeepingConfigText.TYPE_CREATED, state.message)
        }

    @Test
    fun repeatedRoomTypeIsRefusedLocally() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.fillNew()
            repeat(2) {
                state.addCreditRow()
                state.chooseCreditRoomType(it, ROOM_TYPE_STANDARD)
                state.typeCredit(it, "2")
            }
            state.save()
            assertEquals(HousekeepingConfigText.CREDIT_ROOM_TYPE_REPEATED, state.fieldErrors["credits"])
            assertTrue(source.creates.isEmpty())
        }

    @Test
    fun duplicatedCreditRefusalMarksTheCreditsField() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.fillNew()
            source.failWith = state.problem(400, "CLEANING_TYPE_CREDIT_DUPLICATED")
            state.save()
            runCurrent()
            val expected = HousekeepingConfigText.refusal("CLEANING_TYPE_CREDIT_DUPLICATED")
            assertEquals(expected, state.fieldErrors["credits"])
            assertTrue(state.formOpen)
            source.failWith = state.problem(400, "CLEANING_TYPE_UNKNOWN_ROOM_TYPE")
            state.save()
            runCurrent()
            assertEquals(
                HousekeepingConfigText.refusal("CLEANING_TYPE_UNKNOWN_ROOM_TYPE"),
                state.fieldErrors["credits"],
            )
        }

    @Test
    fun duplicateCodeMarksTheCodeField() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.fillNew()
            source.failWith = state.problem(409, "CLEANING_TYPE_CODE_ALREADY_IN_USE")
            state.save()
            runCurrent()
            assertEquals(HousekeepingConfigText.refusal("CLEANING_TYPE_CODE_ALREADY_IN_USE"), state.fieldErrors["code"])
            assertEquals("retoque", state.code)
        }

    @Test
    fun creditOutsideOneToHundredOrDecimalIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.fillNew()
            state.addCreditRow()
            state.chooseCreditRoomType(0, ROOM_TYPE_STANDARD)
            listOf("0", "101", "1.5", "7,5", "", "abc", "-2").forEach {
                state.typeCredit(0, it)
                state.save()
                assertEquals(HousekeepingConfigText.CREDIT_INVALID, state.fieldErrors["credits"], "crédito '$it'")
            }
            state.typeCredit(0, "100")
            state.save()
            runCurrent()
            assertEquals(
                100,
                source.creates
                    .single()
                    .credits
                    .single()
                    .credits,
            )
        }

    @Test
    fun creditWithoutRoomTypeIsRefused() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.fillNew()
            state.addCreditRow()
            state.typeCredit(0, "3")
            state.save()
            assertEquals(HousekeepingConfigText.CREDIT_ROOM_TYPE_REQUIRED, state.fieldErrors["credits"])
            assertTrue(source.creates.isEmpty())
        }

    @Test
    fun moreThanTwoHundredCreditsIsRefused() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.fillNew()
            repeat(201) {
                state.addCreditRow()
                state.chooseCreditRoomType(it, if (it % 2 == 0) ROOM_TYPE_STANDARD else ROOM_TYPE_SUITE)
                state.typeCredit(it, "1")
            }
            state.save()
            assertEquals(HousekeepingConfigText.CREDITS_TOO_MANY, state.fieldErrors["credits"])
            assertTrue(source.creates.isEmpty())
        }

    @Test
    fun priorityOutsideOneToFiveIsRefused() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.fillNew()
            listOf("0", "6", "2.5", "", "3,5").forEach {
                state.priority = it
                state.save()
                assertEquals(HousekeepingConfigText.PRIORITY_INVALID, state.fieldErrors["defaultPriority"], "'$it'")
            }
            assertTrue(source.creates.isEmpty())
        }

    @Test
    fun linenChangeOutsideOneToSixtyIsRefusedAndEmptyGoesNull() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.fillNew()
            listOf("0", "61", "1.5", "7,5", "x").forEach {
                state.linenChange = it
                state.save()
                assertEquals(HousekeepingConfigText.LINEN_INVALID, state.fieldErrors["linenChangeEveryNights"], "'$it'")
            }
            assertTrue(source.creates.isEmpty())
            state.linenChange = "  "
            state.save()
            runCurrent()
            assertNull(source.creates.single().linenChangeEveryNights)
            state.startCreate()
            state.code = "OUTRO"
            state.name = "Outro"
            state.priority = "1"
            state.linenChange = "60"
            state.save()
            runCurrent()
            assertEquals(60, source.creates.last().linenChangeEveryNights)
        }

    @Test
    fun codeAndNameAreValidatedLocally() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.fillNew(code = "com espaço", name = " ")
            state.save()
            assertEquals(HousekeepingConfigText.CODE_INVALID, state.fieldErrors["code"])
            assertEquals(RoomRegistryText.REQUIRED, state.fieldErrors["name"])
            state.name = "x".repeat(REGISTRY_NAME_MAX + 1)
            state.save()
            assertEquals(RoomRegistryText.NAME_TOO_LONG, state.fieldErrors["name"])
            assertTrue(source.creates.isEmpty())
        }

    @Test
    fun deactivateWithActiveSchedulesShowsThePortugueseRefusal() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            source.failWith = state.problem(422, "CLEANING_TYPE_HAS_ACTIVE_SCHEDULES")
            state.askToggle(source.types.first())
            state.confirmToggle()
            runCurrent()
            assertEquals(HousekeepingConfigText.refusal("CLEANING_TYPE_HAS_ACTIVE_SCHEDULES"), state.message)
            assertTrue(state.visible.single().active, "a linha continua ativa")
        }

    @Test
    fun deactivateAndReactivateRefreshTheRow() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.askToggle(source.types.first())
            assertTrue(source.toggles.isEmpty(), "pede a confirmação antes")
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf("deactivate:$CLEANING_TYPE_CHECKOUT"), source.toggles)
            assertEquals(HousekeepingConfigText.TYPE_DEACTIVATED, state.message)
            assertTrue(state.visible.isEmpty())
            state.showInactive = true
            state.askToggle(state.items.first { it.id.toString() == CLEANING_TYPE_TURNDOWN })
            state.confirmToggle()
            runCurrent()
            assertEquals("reactivate:$CLEANING_TYPE_TURNDOWN", source.toggles.last())
            assertTrue(state.items.first { it.id.toString() == CLEANING_TYPE_TURNDOWN }.active)
            assertEquals(HousekeepingConfigText.TYPE_REACTIVATED, state.message)
        }

    @Test
    fun editKeepsCreditsOfRoomTypesNotListed() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            source.types[0] =
                cleaningTypeResponse(
                    credits = listOf(ROOM_TYPE_STANDARD to 3, ROOM_TYPE_OLD to 9),
                    template = TEMPLATE_CLEANING,
                )
            val state = state(source)
            state.edit(source.types.first())
            runCurrent()
            assertEquals(
                listOf(ROOM_TYPE_STANDARD),
                state.creditRows.map { it.roomTypeId },
                "o tipo de UH inativo não é listado",
            )
            assertEquals(listOf(ROOM_TYPE_STANDARD, ROOM_TYPE_SUITE), state.offeredRoomTypes.map { it.id.toString() })
            state.typeCredit(0, "5")
            state.save()
            runCurrent()
            val (id, etag, input) = source.updates.single()
            assertEquals(CLEANING_TYPE_CHECKOUT, id)
            assertEquals("\"ct1\"", etag)
            assertEquals(
                listOf(ROOM_TYPE_STANDARD to 5, ROOM_TYPE_OLD to 9),
                input.credits.map {
                    it.roomTypeId to
                        it.credits
                },
            )
            assertEquals(TEMPLATE_CLEANING, input.checklistTemplateId, "o vínculo lido volta quando não se mexe nele")
            assertEquals(HousekeepingConfigText.TYPE_SAVED, state.message)
        }

    @Test
    fun removingTheTemplateSendsNullAndKeepsAnUnlistedLinkWhenUntouched() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val unlisted = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bb399"
            source.types[0] = cleaningTypeResponse(template = unlisted)
            val state = state(source)
            state.edit(source.types.first())
            runCurrent()
            state.save()
            runCurrent()
            assertEquals(
                unlisted,
                source.updates
                    .last()
                    .third.checklistTemplateId,
                "modelo inativo lido volta",
            )
            state.edit(source.types.first())
            runCurrent()
            state.chooseTemplate(null)
            state.save()
            runCurrent()
            assertNull(
                source.updates
                    .last()
                    .third.checklistTemplateId,
            )
        }

    @Test
    fun systemKeyIsReadOnlyWithPortugueseLabel() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.edit(source.types.first())
            runCurrent()
            assertEquals("Saída", state.keyLabel)
            state.save()
            runCurrent()
            assertEquals("Saída", state.keyLabel, "a chave segue lida depois de salvar")
            state.startCreate()
            assertEquals("", state.keyLabel)
        }

    @Test
    fun unknownKeyShowsOther() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            source.types[0] = cleaningTypeResponse(key = "FUTURA")
            val state = state(source)
            state.edit(source.types.first())
            runCurrent()
            assertEquals("Outro (FUTURA)", state.keyLabel)
        }

    @Test
    fun onlyActivePublishedHousekeepingTemplatesAreOffered() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            assertEquals(listOf(TEMPLATE_CLEANING, TEMPLATE_OTHER), state.templates.map { it.id.toString() })
            assertTrue(state.canChooseTemplate)
            assertEquals(1, source.templateReads)
        }

    @Test
    fun withoutTemplatesReadKeepsTheReadLinkAndSaysWhy() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            source.types[0] = cleaningTypeResponse(template = TEMPLATE_CLEANING)
            val state = state(source, setOf(HOUSEKEEPING_CONFIG_READ, HOUSEKEEPING_CONFIG_MANAGE))
            assertFalse(state.canChooseTemplate)
            assertEquals(0, source.templateReads, "sem a permissão, nem se pede")
            state.edit(source.types.first())
            runCurrent()
            state.save()
            runCurrent()
            assertEquals(
                TEMPLATE_CLEANING,
                source.updates
                    .single()
                    .third.checklistTemplateId,
            )
        }

    @Test
    fun missingCreditRoomTypesAreShownByName() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            val turndown = source.types.first { it.id.toString() == CLEANING_TYPE_TURNDOWN }
            assertEquals(listOf("Standard", "Suíte"), state.missingCreditNames(turndown))
            assertEquals(emptyList(), state.missingCreditNames(source.types.first()))
        }

    @Test
    fun preconditionFailedRereadsTheForm() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.edit(source.types.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.name = "Outro"
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            state.save()
            runCurrent()
            assertEquals(1, source.updates.size, "nada é regravado sozinho")
            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            state.edit(source.types.first())
            runCurrent()
            assertEquals("Saída", state.name, "o formulário relido volta ao que o servidor tem")
            assertEquals(2, source.oneReads.size)
        }

    @Test
    fun doubleClickSavesOnce() =
        runTest {
            val source = FakeHousekeepingConfigSource().apply { gate = CompletableDeferred() }
            val state = state(source)
            state.fillNew()
            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.creates.size, "um clique, uma requisição")
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.creates.size)
        }

    @Test
    fun doubleClickOnConfirmTogglesOnce() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.askToggle(source.types.first())
            state.confirmToggle()
            state.confirmToggle()
            runCurrent()
            assertEquals(1, source.toggles.size)
        }

    @Test
    fun withoutManagePermissionTheListIsReadOnly() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source, setOf(HOUSEKEEPING_CONFIG_READ))
            assertFalse(state.canManage)
            state.startCreate()
            state.edit(source.types.first())
            runCurrent()
            assertFalse(state.formOpen)
            assertTrue(source.oneReads.isEmpty())
            assertEquals(1, state.visible.size)
        }

    @Test
    fun forbiddenIsShownInPortuguese() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            val forbidden = state.problem(403, "FORBIDDEN")
            source.failWith = forbidden
            state.fillNew()
            state.save()
            runCurrent()
            assertTrue(state.formOpen)
            assertEquals(forbidden.userMessage, state.message)
            assertEquals(false, state.message.orEmpty().contains("FORBIDDEN"), "o código cru não aparece")
            assertEquals(false, state.message.isNullOrBlank())
        }

    @Test
    fun failingRoomTypesKeepsTemplatesAndSendsTheReadCreditsBack() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            source.roomTypesFailWith = ApiError.Network(java.io.IOException("fora"))
            source.types[0] =
                cleaningTypeResponse(credits = listOf(ROOM_TYPE_STANDARD to 3), template = TEMPLATE_CLEANING)
            val state = state(source)
            assertEquals(listOf(TEMPLATE_CLEANING, TEMPLATE_OTHER), state.templates.map { it.id.toString() })
            assertEquals(HousekeepingConfigText.CREDITS_UNAVAILABLE, state.creditsNote)
            state.edit(source.types.first())
            runCurrent()
            state.save()
            runCurrent()
            assertEquals(
                listOf(ROOM_TYPE_STANDARD to 3),
                source.updates
                    .single()
                    .third.credits
                    .map { it.roomTypeId to it.credits },
            )
        }

    @Test
    fun withoutRoomsReadTheRoomTypesAreNotAskedAndTheNoteSaysWhy() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state =
                state(source, setOf(HOUSEKEEPING_CONFIG_READ, HOUSEKEEPING_CONFIG_MANAGE, CHECKLIST_TEMPLATES_READ))
            assertEquals(0, source.roomTypeReads)
            assertEquals(HousekeepingConfigText.CREDITS_NO_READ, state.creditsNote)
            assertEquals(2, state.templates.size)
        }

    @Test
    fun creditForAHiddenRoomTypeIsRefusedAsRepeated() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            source.types[0] = cleaningTypeResponse(credits = listOf(ROOM_TYPE_OLD to 9))
            val state = state(source)
            state.edit(source.types.first())
            runCurrent()
            state.addCreditRow()
            state.chooseCreditRoomType(0, ROOM_TYPE_OLD)
            state.typeCredit(0, "2")
            state.save()
            assertEquals(HousekeepingConfigText.CREDIT_ROOM_TYPE_REPEATED, state.fieldErrors["credits"])
            assertTrue(source.updates.isEmpty())
        }

    @Test
    fun missingCreditNamesFallBackToTheShortIdWithoutRoomTypes() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            source.roomTypesFailWith = ApiError.Network(java.io.IOException("fora"))
            val state = state(source)
            val turndown = source.types.first { it.id.toString() == CLEANING_TYPE_TURNDOWN }
            assertEquals(
                listOf(
                    HousekeepingConfigText.shortId(ROOM_TYPE_STANDARD),
                    HousekeepingConfigText.shortId(ROOM_TYPE_SUITE),
                ),
                state.missingCreditNames(turndown),
            )
        }
}
