package com.zeny.desktop.app.rooms

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.facade.OutOfOrderInput
import com.zeny.desktop.core.facade.ReturnHousekeeping
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val UNCONFIRMED_OPEN = "Não foi possível confirmar o bloqueio. Confira a lista antes de abrir de novo."
private const val INVALID_DATE = "Data inválida. Use dd/mm/aaaa."

internal fun blockDay(text: String) = BusinessDate(LocalDate.parse(text))

internal fun approvalRequired(action: String = "rooms.out-of-order.open") =
    ApiError.ApprovalRequired(action, "rooms.outoforder.manage", "room", null, null)

/** O formulário no `backgroundScope`, com os números das UHs 1 e 2; [done] conta as chamadas do `onDone`. */
internal class FormFixture(
    val source: FakeRoomsSource = FakeRoomsSource(),
    val approver: BlockApprover = BlockApprover(),
) {
    var done = 0
    private val numbers = mapOf(roomId(1) to "101", roomId(2) to "102")

    fun TestScope.form(permissions: Set<String> = BLOCKS_AREA) =
        OutOfOrderFormState(source, backgroundScope, permissions, { numbers[it] }, approver::approve) { done++ }
}

/** Preenche o formulário aberto com um período válido. */
internal fun OutOfOrderFormState.fill(
    starts: String = "12/11/2026",
    ends: String = "14/11/2026",
    reason: String = "Vazamento no banheiro",
    responsible: String = "Carlos Lima",
) {
    startsOn = starts
    endsOn = ends
    this.reason = reason
    this.responsible = responsible
}

@OptIn(ExperimentalCoroutinesApi::class)
class OutOfOrderFormStateTest {
    @Test
    fun kindOffersOutOfServiceOnlyWithItsPermission() =
        runTest {
            val fixture = FormFixture()
            with(fixture) {
                val reader = form()
                assertTrue(reader.offered)
                assertEquals(listOf(BlockKind.OUT_OF_ORDER), reader.kinds)
                reader.openFor(roomId(1))
                runCurrent()
                assertEquals(BlockKind.OUT_OF_ORDER, reader.kind)
                reader.kind = BlockKind.OUT_OF_SERVICE
                assertEquals(BlockKind.OUT_OF_ORDER, reader.kind, "escolheu OOS sem rooms.outofservice.manage")

                val manager = form(BLOCKS_AREA + OOS_MANAGE)
                assertEquals(listOf(BlockKind.OUT_OF_ORDER, BlockKind.OUT_OF_SERVICE), manager.kinds)
                manager.openFor(roomId(1))
                runCurrent()
                manager.kind = BlockKind.OUT_OF_SERVICE
                assertEquals(BlockKind.OUT_OF_SERVICE, manager.kind)

                val maintenance = form(setOf("rooms.status.read", OOS_MANAGE))
                assertTrue(maintenance.offered)
                assertEquals(listOf(BlockKind.OUT_OF_SERVICE), maintenance.kinds)
                maintenance.openFor(roomId(1))
                runCurrent()
                assertEquals(BlockKind.OUT_OF_SERVICE, maintenance.kind)

                val desk = form(setOf("rooms.status.read"))
                assertFalse(desk.offered)
                assertEquals(emptyList(), desk.kinds)
                desk.openFor(roomId(1))
                runCurrent()
                assertFalse(desk.visible, "abriu o formulário sem poder abrir nenhum tipo")
            }
        }

    @Test
    fun openStartsOnTheBusinessDayWithoutEndAndDirty() =
        runTest {
            val fixture = FormFixture()
            with(fixture) {
                val state = form()
                assertFalse(state.visible)
                state.openFor(roomId(1))
                runCurrent()

                assertTrue(state.visible)
                assertFalse(state.editing)
                assertEquals("Novo bloqueio", state.title)
                assertEquals("UH 101", state.room)
                assertEquals("12/11/2026", state.startsOn)
                assertEquals("", state.endsOn)
                assertEquals("", state.reason)
                assertEquals("", state.responsible)
                assertEquals(ReturnHousekeeping.DIRTY, state.returnStatus)
                assertEquals(emptyMap(), state.fieldErrors)
                assertNull(state.message)
                assertTrue(state.canSave)

                // A UH sem número aparece só como "UH", nunca pelo id.
                state.cancel()
                state.openFor(roomId(9))
                runCurrent()
                assertEquals("UH", state.room)
            }
        }

    @Test
    fun datesAreParsedAndCheckedLocally() =
        runTest {
            val fixture = FormFixture()
            with(fixture) {
                val state = form()
                state.openFor(roomId(1))
                runCurrent()

                fun refused(
                    starts: String,
                    ends: String,
                    expected: Map<String, String>,
                ) {
                    state.fill(starts, ends)
                    state.save()
                    runCurrent()
                    assertEquals(expected, state.fieldErrors, "$starts a $ends")
                    assertEquals(0, source.openCalls.size, "foi à rede com $starts a $ends")
                    assertEquals(0, source.blockRuns.size)
                    assertTrue(state.visible)
                }

                refused("", "", mapOf("startsOn" to "Informe o início.", "endsOn" to "Informe o fim."))
                refused("31/02/2026", "14/11/2026", mapOf("startsOn" to INVALID_DATE))
                refused("12/11/2026", "2026-11-30", mapOf("endsOn" to INVALID_DATE))
                refused("12/11/2026", "11/11/2026", mapOf("endsOn" to "O fim não pode ser antes do início."))
                // 12/11/2026 a 12/11/2027 são 366 dias contando as duas pontas.
                refused("12/11/2026", "12/11/2027", mapOf("endsOn" to "O bloqueio pode ter no máximo 365 dias."))

                // 365 dias e um dia só passam.
                state.fill("12/11/2026", "11/11/2027")
                state.save()
                runCurrent()
                assertEquals(emptyMap(), state.fieldErrors)
                assertEquals(
                    blockDay("2026-11-12"),
                    source.openCalls
                        .single()
                        .second.startsOn,
                )
                assertEquals(
                    blockDay("2027-11-11"),
                    source.openCalls
                        .single()
                        .second.endsOn,
                )

                state.openFor(roomId(1))
                runCurrent()
                state.fill(" 13/11/2026 ", "13/11/2026")
                state.save()
                runCurrent()
                assertEquals(emptyMap(), state.fieldErrors)
                assertEquals(
                    blockDay("2026-11-13"),
                    source.openCalls
                        .last()
                        .second.endsOn,
                )
            }
        }

    @Test
    fun reasonAndResponsibleAreRequired() =
        runTest {
            val fixture = FormFixture()
            with(fixture) {
                val state = form()
                state.openFor(roomId(1))
                runCurrent()

                state.fill(reason = "   ", responsible = "")
                state.save()
                runCurrent()
                assertEquals(
                    mapOf("reason" to "Informe o motivo.", "responsible" to "Informe o responsável."),
                    state.fieldErrors,
                )
                assertEquals(0, source.openCalls.size)

                state.fill(reason = "  Troca do box  ", responsible = " Equipe B ")
                state.save()
                runCurrent()
                assertEquals(emptyMap(), state.fieldErrors)
                val input = source.openCalls.single().second
                assertEquals("Troca do box", input.reason)
                assertEquals("Equipe B", input.responsible)
            }
        }

    @Test
    fun reasonAndResponsibleHaveTheirSizeLimits() =
        runTest {
            val fixture = FormFixture()
            with(fixture) {
                val state = form()
                state.openFor(roomId(1))
                runCurrent()

                state.fill(reason = "a".repeat(501), responsible = "b".repeat(121))
                state.save()
                runCurrent()
                assertEquals(
                    mapOf(
                        "reason" to "O motivo pode ter no máximo 500 caracteres.",
                        "responsible" to "O responsável pode ter no máximo 120 caracteres.",
                    ),
                    state.fieldErrors,
                )
                assertEquals(0, source.openCalls.size)

                // O limite conta o texto aparado.
                state.fill(reason = " " + "a".repeat(500) + " ", responsible = "b".repeat(120))
                state.save()
                runCurrent()
                assertEquals(emptyMap(), state.fieldErrors)
                assertEquals(1, source.openCalls.size)
            }
        }

    @Test
    fun openGoesThroughApproval() =
        runTest {
            val fixture = FormFixture(FakeRoomsSource().apply { blockRequiresApproval = approvalRequired() })
            with(fixture) {
                val state = form()
                state.openFor(roomId(1))
                runCurrent()
                state.fill()
                state.returnStatus = ReturnHousekeeping.INSPECTED
                state.save()
                runCurrent()

                assertEquals(1, approver.calls)
                assertEquals(
                    listOf(BlockRun("open", roomId(1), null), BlockRun("open", roomId(1), "tok")),
                    source.blockRuns,
                )
                val expected =
                    OutOfOrderInput(
                        BlockKind.OUT_OF_ORDER,
                        blockDay("2026-11-12"),
                        blockDay("2026-11-14"),
                        "Vazamento no banheiro",
                        "Carlos Lima",
                        ReturnHousekeeping.INSPECTED,
                    )
                assertEquals(listOf(roomId(1) to expected), source.openCalls.toList())
                assertFalse(state.visible, "o formulário não fechou")
                assertFalse(state.writing)
                assertNull(state.message)
                assertEquals(1, done, "a lista não se refez")
                assertEquals(1, source.blocks.size)
            }
        }

    @Test
    fun cancelledApprovalKeepsTheFormAndSendsNothing() =
        runTest {
            val fixture =
                FormFixture(
                    FakeRoomsSource().apply { blockRequiresApproval = approvalRequired() },
                    BlockApprover(cancel = true),
                )
            with(fixture) {
                val state = form()
                state.openFor(roomId(1))
                runCurrent()
                state.fill()
                state.save()
                runCurrent()

                assertEquals(1, approver.calls)
                assertEquals(listOf(BlockRun("open", roomId(1), null)), source.blockRuns, "repetiu sem o token")
                assertEquals(0, source.blocks.size)
                assertTrue(state.visible)
                assertFalse(state.writing)
                assertNull(state.message)
                assertEquals(emptyMap(), state.fieldErrors)
                assertEquals("Vazamento no banheiro", state.reason)
                assertEquals("14/11/2026", state.endsOn)
                assertEquals(0, done)
            }
        }

    @Test
    fun occupiedRoomShowsTheCatalogMessage() =
        runTest {
            val source =
                FakeRoomsSource().apply {
                    blockRequiresApproval = approvalRequired()
                    blockOutcomes += ApiError.Problem(422, "OUT_OF_ORDER_ROOM_OCCUPIED", "occupied", emptyList())
                }
            val fixture = FormFixture(source)
            with(fixture) {
                val state = form()
                state.openFor(roomId(1))
                runCurrent()
                state.fill()
                state.save()
                runCurrent()

                assertEquals(2, source.blockRuns.size)
                assertEquals("tok", source.blockRuns.last().token)
                assertEquals("A UH está ocupada e não pode ser bloqueada.", state.message)
                assertTrue(state.visible)
                assertFalse(state.writing)
                assertEquals("Vazamento no banheiro", state.reason)
                assertEquals(0, source.blocks.size)
                assertEquals(0, done)
            }
        }

    @Test
    fun serverFieldErrorsGoToTheirFields() =
        runTest {
            val errors =
                listOf(
                    FieldError("startsOn", "Past", "Início no passado."),
                    FieldError("endsOn", "Invalid", "Fim inválido."),
                    FieldError("reason", "Size", "Motivo longo demais."),
                    FieldError("responsible", "NotBlank", "Responsável obrigatório."),
                )
            val source =
                FakeRoomsSource().apply {
                    blockOutcomes += ApiError.Problem(400, "VALIDATION_FAILED", "invalid", errors)
                    blockOutcomes +=
                        ApiError.Problem(400, "VALIDATION_FAILED", "invalid", listOf(FieldError("kind", "x", "Tipo.")))
                }
            val fixture = FormFixture(source)
            with(fixture) {
                val state = form()
                state.openFor(roomId(1))
                runCurrent()
                state.fill()
                state.save()
                runCurrent()

                assertEquals(
                    mapOf(
                        "startsOn" to "Início no passado.",
                        "endsOn" to "Fim inválido.",
                        "reason" to "Motivo longo demais.",
                        "responsible" to "Responsável obrigatório.",
                    ),
                    state.fieldErrors,
                )
                assertNull(state.message)
                assertTrue(state.visible)

                // Um campo que o formulário não tem vai à mensagem, sem código cru.
                state.save()
                runCurrent()
                assertEquals(emptyMap(), state.fieldErrors)
                val refusal = ApiError.Problem(400, "VALIDATION_FAILED", "invalid", emptyList())
                assertEquals(refusal.userMessage, state.message)
                assertFalse("VALIDATION_FAILED" in state.message.orEmpty())
            }
        }

    @Test
    fun overlapAndPastShowTheCatalogMessage() =
        runTest {
            val source =
                FakeRoomsSource().apply {
                    blockOutcomes += ApiError.Problem(409, "OUT_OF_ORDER_OVERLAP", null, emptyList())
                    blockOutcomes += ApiError.Problem(422, "OUT_OF_ORDER_PERIOD_IN_PAST", null, emptyList())
                }
            val fixture = FormFixture(source)
            with(fixture) {
                val state = form()
                state.openFor(roomId(1))
                runCurrent()
                state.fill()
                state.save()
                runCurrent()
                assertEquals("O período se sobrepõe a outro bloqueio de manutenção.", state.message)
                assertTrue(state.visible)

                state.save()
                runCurrent()
                assertEquals("O período do bloqueio de manutenção está no passado.", state.message)
                assertTrue(state.visible)
                assertEquals(0, done)
            }
        }

    @Test
    fun unknownOpenResultWarnsAndDoesNotRepeat() =
        runTest {
            val source = FakeRoomsSource().apply { blockOutcomes += ApiError.Network(IOException("caiu")) }
            val fixture = FormFixture(source)
            with(fixture) {
                val state = form()
                state.openFor(roomId(1))
                runCurrent()
                state.fill()
                state.save()
                runCurrent()

                assertEquals(UNCONFIRMED_OPEN, state.message)
                assertEquals(1, source.blockRuns.size, "repetiu sozinho")
                assertEquals(1, done, "a lista não se refez")
                assertTrue(state.visible)
                assertFalse(state.writing)
            }
        }

    @Test
    fun noDoubleSubmitWhileWriting() =
        runTest {
            val source = FakeRoomsSource().apply { holdBlockWrites = true }
            val fixture = FormFixture(source)
            with(fixture) {
                val state = form()
                state.openFor(roomId(1))
                runCurrent()
                state.fill()
                state.save()
                runCurrent()
                assertTrue(state.writing)
                assertFalse(state.canSave)
                state.save()
                state.cancel()
                runCurrent()
                assertEquals(1, source.openCalls.size)
                assertEquals(1, source.blockRuns.size)
                assertTrue(state.visible, "\"Cancelar\" fechou com a escrita em voo")

                source.heldBlockWrites.forEach { it.complete(Unit) }
                runCurrent()
                assertFalse(state.writing)
                assertFalse(state.visible)
                assertEquals(1, source.openCalls.size)
            }
        }

    @Test
    fun cancelClosesWithoutSendingAndDiscardsTheReadInFlight() =
        runTest {
            val source = FakeRoomsSource()
            val period = blockPeriod(1, roomId(1))
            source.blocks += period
            val fixture = FormFixture(source)
            with(fixture) {
                val state = form()
                state.openFor(roomId(1))
                runCurrent()
                state.fill()
                state.cancel()
                assertFalse(state.visible)
                runCurrent()
                assertEquals(0, source.blockRuns.size)
                assertEquals(0, done)

                // A leitura da edição que chega depois do "Cancelar" não reabre o formulário.
                state.edit(period)
                state.cancel()
                runCurrent()
                assertFalse(state.visible)

                state.close()
                state.openFor(roomId(1))
                runCurrent()
                assertFalse(state.visible, "abriu depois de fechado")
            }
        }

    @Test
    fun toStringHasNoReasonNorResponsible() =
        runTest {
            val fixture = FormFixture()
            with(fixture) {
                val state = form()
                state.openFor(roomId(1))
                runCurrent()
                state.fill(reason = "Hóspede João quebrou o box", responsible = "Maria Silva")
                val text = state.toString()
                assertFalse("João" in text)
                assertFalse("Maria" in text)
                assertFalse("box" in text)
            }
        }
}
