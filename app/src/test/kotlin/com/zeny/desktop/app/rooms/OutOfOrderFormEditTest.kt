package com.zeny.desktop.app.rooms

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.facade.OutOfOrderEdit
import com.zeny.desktop.core.facade.ReturnHousekeeping
import com.zeny.desktop.sdk.model.OutOfOrderResponse.Kind
import com.zeny.desktop.sdk.model.OutOfOrderResponse.ReturnStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val STALE =
    "O bloqueio foi alterado por outra pessoa. Os dados foram recarregados; confira e salve de novo."

/** A edição pelo formulário: a leitura com o `ETag`, o período que mudou por baixo e o resultado desconhecido. */
@OptIn(ExperimentalCoroutinesApi::class)
class OutOfOrderFormEditTest {
    @Test
    fun editReadsThePeriodWithItsEtagAndSendsTheWholeBody() =
        runTest {
            val source = FakeRoomsSource()
            val listed = blockPeriod(1, roomId(2), Kind.OUT_OF_SERVICE, returnStatus = ReturnStatus.CLEAN)
            // O servidor já tem a versão 2: o formulário mostra a leitura, não a linha da lista.
            source.blocks += listed.copy(reason = "Troca do box", version = 2)
            val fixture = FormFixture(source)
            with(fixture) {
                val state = form(BLOCKS_AREA + OOS_MANAGE)
                state.edit(listed)
                runCurrent()

                assertEquals(listOf(roomId(2) to periodId(1)), source.blockPeriodCalls.toList())
                assertTrue(state.visible)
                assertTrue(state.editing)
                assertEquals("Editar bloqueio", state.title)
                assertEquals("UH 102", state.room)
                assertEquals(listOf(BlockKind.OUT_OF_SERVICE), state.kinds, "o tipo não muda na edição")
                assertEquals(BlockKind.OUT_OF_SERVICE, state.kind)
                assertEquals("12/11/2026", state.startsOn)
                assertEquals("14/11/2026", state.endsOn)
                assertEquals("Troca do box", state.reason)
                assertEquals("Carlos Lima", state.responsible)
                assertEquals(ReturnHousekeeping.CLEAN, state.returnStatus)
                state.kind = BlockKind.OUT_OF_ORDER
                assertEquals(BlockKind.OUT_OF_SERVICE, state.kind)

                state.endsOn = "16/11/2026"
                state.save()
                runCurrent()

                val (version, edit) = source.updateCalls.single()
                assertEquals("\"ooo-2\"", version.etag)
                assertEquals(
                    OutOfOrderEdit(
                        blockDay("2026-11-12"),
                        blockDay("2026-11-16"),
                        "Troca do box",
                        "Carlos Lima",
                        ReturnHousekeeping.CLEAN,
                    ),
                    edit,
                )
                assertFalse(state.visible)
                assertEquals(1, done)
                assertEquals(0, source.openCalls.size)
            }
        }

    @Test
    fun editOfOutOfServiceNeedsItsPermission() =
        runTest {
            val source = FakeRoomsSource()
            val period = blockPeriod(1, roomId(2), Kind.OUT_OF_SERVICE)
            source.blocks += period
            val fixture = FormFixture(source)
            with(fixture) {
                val state = form()
                state.edit(period)
                runCurrent()
                assertFalse(state.visible)
                assertEquals(0, source.blockPeriodCalls.size)
            }
        }

    @Test
    fun preconditionFailedRereadsAndKeepsTheForm() =
        runTest {
            val failures =
                listOf(
                    ApiError.PreconditionFailed(null),
                    ApiError.Problem(428, null, null, emptyList()),
                    ApiError.Unexpected(428),
                )
            failures.forEach { failure ->
                val source = FakeRoomsSource()
                val period = blockPeriod(1, roomId(1))
                source.blocks += period
                val fixture = FormFixture(source)
                with(fixture) {
                    val state = form()
                    state.edit(period)
                    runCurrent()
                    state.reason = "Meu motivo"

                    // Outra sessão alterou o período depois da leitura.
                    source.blocks[0] = period.copy(responsible = "Equipe B", endsOn = "2026-11-20", version = 2)
                    source.blockOutcomes += failure
                    state.save()
                    runCurrent()

                    assertEquals(STALE, state.message, "$failure")
                    assertTrue(state.visible)
                    assertFalse(state.writing)
                    assertEquals(2, source.blockPeriodCalls.size, "não releu com $failure")
                    assertEquals("Vazamento no banheiro", state.reason, "não mostrou os valores do servidor")
                    assertEquals("Equipe B", state.responsible)
                    assertEquals("20/11/2026", state.endsOn)
                    assertEquals(0, done)

                    state.save()
                    runCurrent()
                    assertEquals(
                        "\"ooo-2\"",
                        source.updateCalls
                            .last()
                            .first.etag,
                        "não usou o ETag relido",
                    )
                    assertFalse(state.visible)
                }
            }
        }

    @Test
    fun releasedOrMissingClosesTheFormAndRefreshes() =
        runTest {
            val outcomes =
                listOf(
                    ApiError.Problem(422, "OUT_OF_ORDER_RELEASED", null, emptyList()) to
                        "O bloqueio de manutenção já foi liberado.",
                    ApiError.Problem(404, "OUT_OF_ORDER_NOT_FOUND", null, emptyList()) to
                        "O bloqueio de manutenção não foi encontrado.",
                )
            outcomes.forEach { (failure, text) ->
                val source = FakeRoomsSource()
                val period = blockPeriod(1, roomId(1))
                source.blocks += period
                val fixture = FormFixture(source)
                with(fixture) {
                    val state = form()
                    state.edit(period)
                    runCurrent()
                    source.blockOutcomes += failure
                    state.save()
                    runCurrent()

                    assertFalse(state.visible, "o formulário ficou aberto com ${failure.code}")
                    assertEquals(text, state.message)
                    assertFalse(state.writing)
                    assertEquals(1, done, "a lista não se refez com ${failure.code}")
                    assertEquals(1, source.blockPeriodCalls.size)
                }
            }

            // O período que sumiu antes da leitura também fecha e refaz a lista.
            val source = FakeRoomsSource()
            val period = blockPeriod(1, roomId(1))
            source.blocks += period
            source.blockPeriodError = ApiError.Problem(404, "OUT_OF_ORDER_NOT_FOUND", null, emptyList())
            val fixture = FormFixture(source)
            with(fixture) {
                val state = form()
                state.edit(period)
                runCurrent()
                assertFalse(state.visible)
                assertEquals("O bloqueio de manutenção não foi encontrado.", state.message)
                assertEquals(1, done)
            }
        }

    @Test
    fun failedEditReadKeepsTheFormWithoutSaving() =
        runTest {
            val source = FakeRoomsSource()
            val period = blockPeriod(1, roomId(1))
            source.blocks += period
            source.blockPeriodError = ApiError.Network(IOException("caiu"))
            val fixture = FormFixture(source)
            with(fixture) {
                val state = form()
                state.edit(period)
                runCurrent()
                assertTrue(state.visible)
                assertEquals(ApiError.Network(IOException("caiu")).userMessage, state.message)
                assertFalse(state.canSave)
                assertTrue(state.retryOffered)
                state.save()
                runCurrent()
                assertEquals(0, source.updateCalls.size)

                // "Tentar de novo" repete a leitura; com ela de volta, "Salvar" volta.
                state.retry()
                runCurrent()
                assertEquals(2, source.blockPeriodCalls.size)
                assertTrue(state.retryOffered, "a leitura que falhou de novo tirou o \"Tentar de novo\"")
                source.blockPeriodError = null
                state.retry()
                runCurrent()
                assertEquals(3, source.blockPeriodCalls.size)
                assertFalse(state.retryOffered)
                assertNull(state.message)
                assertEquals("Vazamento no banheiro", state.reason)
                assertTrue(state.canSave)
                state.retry()
                runCurrent()
                assertEquals(3, source.blockPeriodCalls.size, "releu sem falha a refazer")
            }
        }

    @Test
    fun unknownEditResultWarnsAndRereads() =
        runTest {
            val source = FakeRoomsSource()
            val period = blockPeriod(1, roomId(1))
            source.blocks += period
            val fixture = FormFixture(source)
            with(fixture) {
                val state = form()
                state.edit(period)
                runCurrent()
                state.reason = "Meu motivo"
                source.blockOutcomes += ApiError.Network(IOException("caiu"))
                state.save()
                runCurrent()

                assertEquals("Não foi possível confirmar a alteração.", state.message)
                assertEquals(1, source.blockRuns.size, "repetiu sozinho")
                assertEquals(2, source.blockPeriodCalls.size, "não releu")
                assertEquals("Vazamento no banheiro", state.reason)
                assertTrue(state.visible)
                assertFalse(state.writing)
            }
        }
}
