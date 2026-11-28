package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.app.folio.codeOf
import com.zeny.desktop.app.folio.folioOf
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.DamageReport
import com.zeny.desktop.core.facade.DamageReview
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.TransactionCodeResponse
import de.quati.kotlin.util.Option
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
import kotlin.uuid.Uuid

private const val ONLY_WAIVE = "Sem reserva vinculada, o dano só pode ser dispensado."

/** A aba "Danos": a lista, o detalhe com a versão, o registro e a revisão, a cobrança e a dispensa, com as recusas. */
@OptIn(ExperimentalCoroutinesApi::class)
class DamageReportsStateTest {
    private val source = FakeOccurrencesSource()

    private fun TestScope.state(permissions: Set<String> = DM_MANAGER): DamageReportsState =
        DamageReportsState(source, backgroundScope, permissions).also { runCurrent() }

    /** O dano [id] da lista, aberto e lido por id. */
    private fun TestScope.opened(
        id: String = DAMAGE_A,
        permissions: Set<String> = DM_MANAGER,
    ): DamageReportsState =
        state(permissions).also {
            it.open(id)
            runCurrent()
        }

    private fun listed(vararg damages: DamageReport) {
        source.damagePages[null] = Page(damages.map { it.copy(version = null) }, null)
        damages.forEach { source.damagesById[it.id] = it.copy(version = it.version ?: 1) }
    }

    private fun DamageReportsState.lines(): List<String> = assertNotNull(detail).lines

    private fun conflict(code: String) = ApiError.Problem(409, code, null, emptyList())

    /** Revisa o dano aberto com o valor [amount] digitado e o código de dano; devolve a recusa do campo. */
    private fun TestScope.reviewed(
        state: DamageReportsState,
        amount: String,
    ): String? {
        state.startAction(DamageAction.REVIEW)
        runCurrent()
        state.review.amount = amount
        state.review.chooseCode(DAMAGE_CODE.toString())
        state.confirm()
        runCurrent()
        return state.review.fieldError
    }

    /** Registra pelo formulário um dano na UH [room] com o custo [cost] digitado; devolve a recusa do campo. */
    private fun TestScope.registered(
        form: DamageRegisterForm,
        cost: String,
        room: String = ROOM_205,
    ): String? {
        form.open()
        runCurrent()
        form.chooseRoom(room)
        form.description = "  $MIRROR  "
        form.cost = cost
        form.submit()
        runCurrent()
        return form.error
    }

    @Test
    fun reviewThenChargeLandsOnTheFolio() =
        runTest {
            val state = state()
            val form = assertNotNull(state.register)
            assertNull(registered(form, "80,00", ROOM_101))

            val sent = source.damageRegisters.single()
            assertEquals(ROOM_101, sent.roomId)
            assertEquals(MIRROR, sent.description)
            assertEquals(money("80.00"), sent.estimatedCost)
            assertFalse(form.visible)
            assertEquals("Registrado", state.items?.single()?.status)

            state.open(DAMAGE_REGISTERED)
            runCurrent()
            assertTrue("Reserva $RESERVATION_CODE" in state.lines(), "o vínculo veio da resposta do registro")
            assertEquals(listOf(DamageAction.REVIEW, DamageAction.WAIVE), state.actions, "sem cobrar antes de revisar")

            state.startAction(DamageAction.REVIEW)
            runCurrent()
            state.review.amount = "150,00"
            state.review.chooseCode(DAMAGE_CODE.toString())
            state.confirm()
            runCurrent()
            assertEquals(DamageReview(money("150.00"), DAMAGE_CODE.toString(), RESERVATION_ID), source.reviews.single())
            assertEquals("Revisado", state.items?.single()?.status)
            assertTrue("Valor final: R$ 150,00" in state.lines())
            assertTrue("Código de lançamento: DANO — Dano ao patrimônio" in state.lines())

            state.startAction(DamageAction.CHARGE)
            runCurrent()
            val folios = state.charge.folios.map { it.label }
            assertEquals(listOf("Conta F-0001 · Reserva"), folios, "só as abertas da reserva")
            assertEquals(listOf(RESERVATION_ID), source.folioRequests)
            assertFalse(state.canConfirm, "sem a conta escolhida")
            state.charge.chooseFolio(DAMAGE_FOLIO.toString())
            assertEquals(
                listOf(
                    "Valor final: R$ 150,00",
                    "Código de lançamento: DANO — Dano ao patrimônio",
                    "Conta: Conta F-0001 · Reserva",
                    "O lançamento vai à conta escolhida.",
                ),
                state.charge.summary,
            )
            state.confirm()
            runCurrent()

            assertEquals(
                listOf("review $DAMAGE_REGISTERED v=1", "charge $DAMAGE_REGISTERED v=2 folio=$DAMAGE_FOLIO"),
                source.damageWrites,
            )
            val charged = source.damagesById.getValue(DAMAGE_REGISTERED)
            assertEquals("CHARGED", charged.status)
            assertEquals(DAMAGE_FOLIO.toString(), charged.folioId)
            assertEquals(POSTING_ID, charged.postingId)
            assertEquals("Cobrado", state.items?.single()?.status)
            assertTrue("Conta: Conta F-0001 · Reserva" in state.lines())
            assertTrue("Lançamento feito na conta." in state.lines())
            assertTrue(state.actions.isEmpty())
            assertNull(state.action)
        }

    @Test
    fun chargeBeforeReviewShowsTheRefusal() =
        runTest {
            listed(dmReport(status = "REVIEWED", final = money("90.00"), code = DAMAGE_CODE.toString(), version = 2))
            val state = opened()
            source.damageFailure = conflict("HOUSEKEEPING_DAMAGE_NOT_REVIEWED")

            state.startAction(DamageAction.CHARGE)
            runCurrent()
            state.charge.chooseFolio(DAMAGE_FOLIO.toString())
            state.confirm()
            runCurrent()

            assertEquals("O dano precisa ser revisado antes desta ação.", state.notice)
            assertEquals(listOf(DAMAGE_A, DAMAGE_A), source.damageRequests, "releu o dano")
            assertNull(state.action)
            assertEquals("Revisado", state.items?.single()?.status)
        }

    @Test
    fun waiveRecordsTheReason() =
        runTest {
            listed(dmReport(version = 4))
            val state = opened()

            state.startAction(DamageAction.WAIVE)
            state.waive.reason = "  $WAIVER  "
            state.confirm()
            runCurrent()

            assertEquals(listOf("waive $DAMAGE_A v=4"), source.damageWrites)
            val waived = source.damagesById.getValue(DAMAGE_A)
            assertEquals("WAIVED", waived.status)
            assertEquals(WAIVER, waived.waiverReason, "aparado")
            assertNull(waived.folioId)
            assertNull(waived.postingId)
            assertEquals("Dispensado", state.items?.single()?.status)
            assertTrue("Motivo: $WAIVER" in state.lines())
            assertFalse(state.lines().any { it.startsWith("Conta") || it.startsWith("Lançamento") })
            assertTrue(state.actions.isEmpty())
        }

    @Test
    fun withoutReservationOnlyWaives() =
        runTest {
            listed(
                dmReport(
                    status = "REVIEWED",
                    final = money("90.00"),
                    code = DAMAGE_CODE.toString(),
                    reservation = null,
                    version = 2,
                ),
            )
            val state = opened()

            assertEquals(listOf(DamageAction.REVIEW, DamageAction.WAIVE), state.actions)
            assertTrue("Sem reserva" in state.lines())
            assertTrue(ONLY_WAIVE in state.lines())
            state.startAction(DamageAction.CHARGE)
            assertNull(state.action, "sem vínculo, sem cobrar")
            state.startAction(DamageAction.REVIEW)
            runCurrent()
            assertFalse(state.review.canUnlink, "nada a retirar")
            assertTrue(source.reservationCodeRequests.isEmpty())
        }

    @Test
    fun reviewKeepsTheCurrentReservation() =
        runTest {
            listed(dmReport(status = "REVIEWED", final = money("100.00"), code = DAMAGE_CODE.toString(), version = 3))
            val state = opened()

            state.startAction(DamageAction.REVIEW)
            runCurrent()
            assertEquals("R$ 100,00", state.review.amount, "o valor lido")
            assertEquals(DAMAGE_CODE.toString(), state.review.codeId, "o código lido")
            assertTrue(state.review.canUnlink)
            state.review.amount = "120,00"
            state.confirm()
            runCurrent()
            assertEquals(RESERVATION_ID, source.reviews.last().reservationId, "só mudou o valor: o vínculo volta")
            assertTrue("Reserva $RESERVATION_CODE" in state.lines())

            state.startAction(DamageAction.REVIEW)
            runCurrent()
            state.review.unlink = true
            state.confirm()
            runCurrent()
            assertEquals(2, source.reviews.size)
            assertNull(source.reviews.last().reservationId, "\"Retirar o vínculo\" manda nulo")
            assertTrue("Sem reserva" in state.lines())
            assertFalse(DamageAction.CHARGE in state.actions)
        }

    @Test
    fun chargeIsSentOnceAndUnknownOutcomeRereads() =
        runTest {
            listed(dmReport(status = "REVIEWED", final = money("150.00"), code = DAMAGE_CODE.toString(), version = 2))
            val state = opened()
            state.startAction(DamageAction.CHARGE)
            runCurrent()
            state.charge.chooseFolio(DAMAGE_FOLIO.toString())
            val held = CompletableDeferred<Unit>()
            source.heldWrites += held
            source.writeLandsThenFails = IOException("a rede caiu depois do POST")

            state.confirm()
            state.confirm()
            runCurrent()
            assertEquals(1, source.damageWrites.size, "uma escrita por clique, em voo")
            assertFalse(state.canConfirm)

            val reread = CompletableDeferred<Unit>()
            source.heldDamageReads += reread
            held.complete(Unit)
            runCurrent()
            assertEquals("Não foi possível confirmar a ação. Atualize antes de tentar de novo.", state.notice)
            assertNull(state.action, "a cobrança fechou: nada pronto para reenviar")
            assertTrue(state.actions.isEmpty(), "sem a versão nova, sem ações")
            assertEquals(2, source.damageListRequests.size, "releu a lista")
            assertEquals(1, source.damageWrites.size, "sem reenviar")

            reread.complete(Unit)
            runCurrent()
            assertEquals("Cobrado", state.items?.single()?.status)
            assertTrue(state.actions.isEmpty())

            // A segunda tentativa de outro clique, num dano já cobrado: o servidor recusa em pt-BR.
            source.writeLandsThenFails = null
            source.damagesById[DAMAGE_A] = source.damagesById.getValue(DAMAGE_A).copy(status = "REVIEWED")
            state.open(DAMAGE_A)
            runCurrent()
            source.damageFailure = conflict("HOUSEKEEPING_DAMAGE_TRANSITION_NOT_ALLOWED")
            state.startAction(DamageAction.CHARGE)
            runCurrent()
            state.charge.chooseFolio(DAMAGE_FOLIO.toString())
            state.confirm()
            runCurrent()
            assertEquals("Esta ação não é permitida para a situação atual do dano.", state.notice)
            assertEquals(2, source.damageWrites.size)
        }

    @Test
    fun chargeWaitsForTheCodeAndTheFinalAmount() =
        runTest {
            // A leitura dos códigos falhou: sem o rótulo do código, nada de cobrar.
            listed(dmReport(status = "REVIEWED", final = money("150.00"), code = DAMAGE_CODE.toString(), version = 2))
            source.codesFailure = IOException("caiu")
            val state = opened()
            state.startAction(DamageAction.CHARGE)
            runCurrent()
            state.charge.chooseFolio(DAMAGE_FOLIO.toString())
            assertFalse(state.canConfirm)
            assertEquals("Atualize antes de cobrar.", state.charge.hint)
            assertTrue("Código de lançamento: —" in state.charge.summary)
            state.confirm()
            runCurrent()
            assertTrue(source.damageWrites.isEmpty())

            // O código foi desativado depois da revisão: a leitura não o traz, e a cobrança espera.
            source.codesFailure = null
            source.codes = listOf(codeOf(PENALTY_CODE, "MULTA", "Multa", TransactionCodeResponse.Kind.PENALTY))
            state.closeDetail()
            state.open(DAMAGE_A)
            runCurrent()
            state.startAction(DamageAction.CHARGE)
            runCurrent()
            state.charge.chooseFolio(DAMAGE_FOLIO.toString())
            assertFalse(state.canConfirm)
            assertEquals("Atualize antes de cobrar.", state.charge.hint)

            // Com o código e o valor final, a confirmação fica completa e liga.
            source.damagesById[DAMAGE_A] =
                source.damagesById.getValue(DAMAGE_A).copy(transactionCodeId = PENALTY_CODE.toString())
            state.closeDetail()
            state.open(DAMAGE_A)
            runCurrent()
            state.startAction(DamageAction.CHARGE)
            runCurrent()
            state.charge.chooseFolio(DAMAGE_FOLIO.toString())
            assertTrue(state.canConfirm)
            assertNull(state.charge.hint)
            assertTrue("Código de lançamento: MULTA — Multa" in state.charge.summary)
        }

    @Test
    fun chargeShowsTheFolioHolder() =
        runTest {
            val billed = Uuid.parse("60000000-0000-0000-0000-0000000000d3")
            source.folios =
                mapOf(
                    RESERVATION_ID to
                        listOf(
                            folioOf(DAMAGE_FOLIO, "F-0001"),
                            folioOf(billed, "F-0003").copy(payerCompanyId = Option.Some(Uuid.random())),
                        ),
                )
            listed(dmReport(status = "REVIEWED", final = money("150.00"), code = DAMAGE_CODE.toString(), version = 2))
            val state = opened()

            state.startAction(DamageAction.CHARGE)
            runCurrent()
            assertEquals(
                listOf("Conta F-0001 · Reserva", "Conta F-0003 · Reserva · Empresa pagadora definida"),
                state.charge.folios.map { it.label },
            )
            state.charge.chooseFolio(billed.toString())
            assertTrue("Conta: Conta F-0003 · Reserva · Empresa pagadora definida" in state.charge.summary)
            assertTrue("O lançamento vai à conta escolhida." in state.charge.summary)
            assertFalse(state.charge.summary.any { "hóspede" in it }, "a conta é faturada à empresa")
            state.charge.chooseFolio(DAMAGE_FOLIO.toString())
            assertTrue("Conta: Conta F-0001 · Reserva" in state.charge.summary)
            assertTrue("O lançamento vai à conta escolhida." in state.charge.summary)
        }

    @Test
    fun registerWithUnknownOutcomeClosesTheForm() =
        runTest {
            val state = state()
            val form = assertNotNull(state.register)
            form.open()
            runCurrent()
            form.chooseArea(LOBBY)
            form.description = MIRROR
            source.damageFailure = IOException("caiu")
            form.submit()
            runCurrent()

            assertFalse(form.visible, "o formulário fecha: nada pronto para reenviar")
            assertEquals("Não foi possível confirmar a ação. Atualize antes de tentar de novo.", state.notice)
            assertEquals(2, source.damageListRequests.size, "releu a lista")
            assertEquals(1, source.damageRegisters.size)
        }

    @Test
    fun moneyFieldsFollowTheContractLimits() =
        runTest {
            val state = state()
            val form = assertNotNull(state.register)
            val costs =
                mapOf(
                    "0" to "0.00",
                    "0,00" to "0.00",
                    "99999,99" to "99999.99",
                    "1.234,56" to "1234.56",
                    "" to null,
                )
            costs.forEach { (typed, expected) ->
                assertNull(registered(form, typed), typed)
                val sent = source.damageRegisters.last()
                assertEquals(expected, sent.estimatedCost?.toApi(), typed)
            }
            val sentCosts = source.damageRegisters.size
            listOf("100000", "1,234", "-1", "doze").forEach { typed ->
                val error = assertNotNull(registered(form, typed), typed)
                assertFalse(typed in error, error)
                assertTrue(form.visible)
                form.cancel()
            }
            assertEquals(sentCosts, source.damageRegisters.size, "recusados antes da rede")

            listed(dmReport(version = 1))
            state.refresh()
            runCurrent()
            state.open(DAMAGE_A)
            runCurrent()
            val refused =
                mapOf(
                    "0" to "O valor final vai de R$ 0,01 a R$ 99.999,99.",
                    "0,00" to "O valor final vai de R$ 0,01 a R$ 99.999,99.",
                    "100000" to "O valor final vai de R$ 0,01 a R$ 99.999,99.",
                    "1,234" to "Use no máximo 2 casas decimais.",
                    "" to "Informe o valor final.",
                )
            refused.forEach { (typed, message) -> assertEquals(message, reviewed(state, typed), typed) }
            assertTrue(source.reviews.isEmpty(), "recusados antes da rede")
            listOf("99999,99" to "99999.99", "1.234,56" to "1234.56").forEach { (typed, expected) ->
                assertNull(reviewed(state, typed), typed)
                val sent = source.reviews.last()
                assertEquals(expected, sent.finalAmount.toApi(), typed)
            }
        }

    @Test
    fun governessRegistersDamagesWithoutManaging() =
        runTest {
            source.showsLink = false
            val state = state(DM_GOVERNESS)
            val form = assertNotNull(state.register)
            form.open()
            runCurrent()
            form.chooseRoom(ROOM_101)
            form.description = MIRROR
            form.submit()
            runCurrent()
            assertEquals("Registrado", state.items?.single()?.status)
            assertEquals(RESERVATION_ID, source.damagesById.getValue(DAMAGE_REGISTERED).reservationId, "vinculado")

            state.open(DAMAGE_REGISTERED)
            runCurrent()
            assertTrue(state.actions.isEmpty())
            assertFalse(state.lines().any { "Reserva" in it || it == "Sem reserva" || it == ONLY_WAIVE })
            assertEquals(MIRROR, state.detail?.description, "vê o que o servidor devolve")
            DamageAction.entries.forEach { state.startAction(it) }
            runCurrent()
            assertNull(state.action)
            assertEquals(0, source.codesRequests)
            assertTrue(source.folioRequests.isEmpty())
            assertTrue(source.reservationCodeRequests.isEmpty())
        }

    @Test
    fun staleVersionRereadsTheDamage() =
        runTest {
            listed(dmReport(version = 1))
            val state = opened()
            // Outra sessão revisou o dano: a versão lida não serve mais.
            source.damagesById[DAMAGE_A] = source.damagesById.getValue(DAMAGE_A).copy(version = 2)

            state.startAction(DamageAction.WAIVE)
            state.waive.reason = WAIVER
            val reread = CompletableDeferred<Unit>()
            source.heldDamageReads += reread
            state.confirm()
            runCurrent()
            assertEquals("O registro mudou desde a última leitura. Confira e tente de novo.", state.notice)
            assertEquals(listOf("waive $DAMAGE_A v=1"), source.damageWrites, "sem repetir")
            assertNull(state.action)
            assertTrue(state.actions.isEmpty(), "sem ações até a versão nova chegar")

            reread.complete(Unit)
            runCurrent()
            assertEquals(listOf(DamageAction.REVIEW, DamageAction.WAIVE), state.actions)

            source.damageFailure = ApiError.Problem(428, "PRECONDITION_REQUIRED", null, emptyList())
            state.startAction(DamageAction.WAIVE)
            state.waive.reason = WAIVER
            state.confirm()
            runCurrent()
            assertEquals("O registro mudou desde a última leitura. Confira e tente de novo.", state.notice)
            assertEquals(3, source.damageRequests.size, "o 428 também relê")
        }

    @Test
    fun waiveWarnsTheTextIsRecorded() =
        runTest {
            listed(dmReport(version = 1))
            val state = opened()

            state.startAction(DamageAction.WAIVE)
            assertEquals(
                listOf("Não escreva dado do hóspede (nome, documento, contato).", "O texto fica gravado no registro."),
                state.waive.warnings,
            )
            state.waive.reason = "   "
            state.confirm()
            assertEquals("Informe o motivo.", state.waive.fieldError)
            state.waive.reason = "SIGILO" + "x".repeat(495)
            state.confirm()
            assertEquals("O motivo passa de 500 caracteres.", state.waive.fieldError)
            runCurrent()
            assertTrue(source.damageWrites.isEmpty())
            assertEquals(
                listOf("Não escreva dado do hóspede (nome, documento, contato)."),
                assertNotNull(state.register).warnings,
            )
        }

    @Test
    fun transactionCodesAreOnlyActiveChargesOrPenalties() =
        runTest {
            source.codes =
                listOf(
                    codeOf(DAMAGE_CODE, "DANO", "Dano ao patrimônio"),
                    codeOf(PENALTY_CODE, "MULTA", "Multa", TransactionCodeResponse.Kind.PENALTY),
                    codeOf(code = "TAXA", name = "Taxa de serviço", kind = TransactionCodeResponse.Kind.SERVICE_CHARGE),
                    codeOf(code = "ISS", name = "Imposto", kind = TransactionCodeResponse.Kind.TAX),
                    codeOf(code = "DESC", name = "Desconto", kind = TransactionCodeResponse.Kind.CREDIT),
                    codeOf(code = "VELHO", name = "Dano antigo").copy(active = false),
                )
            listed(dmReport(version = 1))
            val state = opened()

            state.startAction(DamageAction.REVIEW)
            runCurrent()

            assertEquals(listOf("DANO — Dano ao patrimônio", "MULTA — Multa"), state.review.codes.map { it.label })
            assertEquals(1, source.codesRequests, "lidos uma vez")
            state.review.amount = "10,00"
            state.confirm()
            runCurrent()
            assertEquals("Escolha o código de lançamento.", state.review.fieldError)
            assertTrue(source.reviews.isEmpty())
        }

    @Test
    fun unknownStatusShowsOther() =
        runTest {
            listed(dmReport(status = "DISPUTED", source = "KIOSK", version = 1))
            val state = opened()

            assertEquals("Outro (DISPUTED)", state.items?.single()?.status)
            assertEquals("Outro (KIOSK)", state.items?.single()?.source)
            assertTrue("Situação: Outro (DISPUTED)" in state.lines())
            assertTrue(state.actions.isEmpty())
        }

    @Test
    fun writesAreDisabledInFlight() =
        runTest {
            listed(dmReport(version = 1), dmReport(DAMAGE_B, version = 1))
            val state = opened()
            state.startAction(DamageAction.REVIEW)
            runCurrent()
            state.review.amount = "50,00"
            state.review.chooseCode(PENALTY_CODE.toString())
            val held = CompletableDeferred<Unit>()
            source.heldWrites += held

            state.confirm()
            runCurrent()
            assertTrue(state.writing)
            assertTrue(state.actions.isEmpty())
            assertFalse(state.canConfirm)
            state.confirm()
            state.closeDetail()
            state.open(DAMAGE_B)
            state.retryDetail()
            runCurrent()
            assertEquals(DAMAGE_A, state.openId, "o detalhe fica em voo")
            assertEquals(1, source.damageWrites.size)

            held.complete(Unit)
            runCurrent()
            assertFalse(state.writing)
            assertEquals("Revisado", state.items?.first()?.status)
            assertEquals(listOf(DamageAction.REVIEW, DamageAction.CHARGE, DamageAction.WAIVE), state.actions)

            val form = assertNotNull(state.register)
            form.open()
            runCurrent()
            form.chooseRoom(ROOM_205)
            form.description = MIRROR
            val heldRegister = CompletableDeferred<Unit>()
            source.heldWrites += heldRegister
            form.submit()
            runCurrent()
            assertFalse(form.canSubmit)
            form.submit()
            form.cancel()
            runCurrent()
            assertTrue(form.visible)
            assertEquals(1, source.damageRegisters.size)
            heldRegister.complete(Unit)
            runCurrent()
            assertFalse(form.visible)
        }

    @Test
    fun toStringHidesTheTextsAndTheReservationCode() =
        runTest {
            listed(dmReport(status = "WAIVED", reason = WAIVER, version = 1))
            val state = opened()
            val form = assertNotNull(state.register)
            form.open()
            runCurrent()
            form.description = MIRROR

            assertTrue(state.lines().any { RESERVATION_CODE in it }, "o código aparece no detalhe")
            val texts =
                listOf(
                    state.toString(),
                    form.toString(),
                    state.review.toString(),
                    state.charge.toString(),
                    state.waive.toString(),
                    state.detail.toString(),
                ) + state.items.orEmpty().map { it.toString() + it.location + it.status + it.occurredAt }
            texts.forEach { assertFalse("SIGILO" in it, it) }
        }
}
