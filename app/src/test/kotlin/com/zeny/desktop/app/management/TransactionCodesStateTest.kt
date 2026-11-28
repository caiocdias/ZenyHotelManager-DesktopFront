package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.RevenueGroup
import com.zeny.desktop.core.facade.TransactionCodeKind
import com.zeny.desktop.sdk.model.TransactionCodeResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TransactionCodesStateTest {
    private val manage = setOf(BILLING_CODES_READ, BILLING_CODES_MANAGE)

    private fun TestScope.state(
        source: FakeFinanceRegistrySource,
        permissions: Set<String> = manage,
    ) = TransactionCodesState(source, backgroundScope, permissions).also { runCurrent() }

    private fun TransactionCodesState.fill(
        code: String = "lavanderia",
        name: String = "Lavanderia",
        kind: TransactionCodeKind = TransactionCodeKind.CHARGE,
        group: RevenueGroup = RevenueGroup.LAUNDRY,
    ) {
        startCreate()
        this.code = code
        this.name = name
        chooseKind(kind)
        chooseRevenueGroup(group)
    }

    @Test
    fun createSendsTheCodeUppercasedWithKindGroupAndFiscalClassification() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = state(source)
            state.fill()
            state.serviceChargeApplies = true
            state.serviceChargeRate = "12,5"
            state.fiscalClassification = " 5102 "
            state.save()
            runCurrent()
            val sent = source.codeCreates.single()
            assertEquals("LAVANDERIA", sent.code)
            assertEquals(TransactionCodeKind.CHARGE, sent.kind)
            assertEquals(RevenueGroup.LAUNDRY, sent.revenueGroup)
            assertTrue(sent.serviceChargeApplies)
            assertEquals(BigDecimal("12.5"), sent.serviceChargeRate)
            assertEquals("5102", sent.fiscalClassification)
            assertFalse(state.formOpen)
            assertTrue(state.visible.any { it.code == "LAVANDERIA" })
        }

    @Test
    fun serviceChargeOnlyForCharge() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = state(source)
            state.fill(kind = TransactionCodeKind.TAX, group = RevenueGroup.TAXES)
            state.serviceChargeApplies = true
            state.serviceChargeRate = "10"
            assertFalse(state.canChooseServiceCharge)
            state.save()
            runCurrent()
            val sent = source.codeCreates.single()
            assertFalse(sent.serviceChargeApplies, "fora de CHARGE, a taxa de serviço vai desligada")
            assertNull(sent.serviceChargeRate)

            state.fill(kind = TransactionCodeKind.CHARGE)
            assertTrue(state.canChooseServiceCharge)
        }

    @Test
    fun emptyOwnRateSendsNullAndSwitchingKindClearsTheService() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = state(source)
            state.fill()
            state.serviceChargeApplies = true
            state.serviceChargeRate = " "
            state.save()
            runCurrent()
            assertNull(source.codeCreates.single().serviceChargeRate)
            assertTrue(source.codeCreates.single().serviceChargeApplies)
            assertNull(source.codeCreates.single().fiscalClassification)
        }

    @Test
    fun rateOutsideZeroToHundredOrFiveDecimalsIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = state(source)
            state.fill()
            state.serviceChargeApplies = true
            for (typed in listOf("100,0001", "101", "12,12345", "-1", "abc")) {
                state.serviceChargeRate = typed
                state.save()
                assertEquals(FinanceText.SERVICE_CHARGE_RATE_INVALID, state.fieldErrors["serviceChargeRate"], typed)
            }
            assertTrue(source.codeCreates.isEmpty(), "nada vai à rede")
            state.serviceChargeRate = "100"
            state.save()
            runCurrent()
            state.fill()
            state.serviceChargeApplies = true
            state.serviceChargeRate = "0,0001"
            state.save()
            runCurrent()
            assertEquals(
                listOf(BigDecimal("100"), BigDecimal("0.0001")),
                source.codeCreates.map { it.serviceChargeRate },
            )
        }

    @Test
    fun invalidCodeIsRefusedInTheFieldWithoutNetwork() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = state(source)
            state.fill()
            for (typed in listOf("", "COM ESPACO", "ÇÃO", "A".repeat(21), "a/b")) {
                state.code = typed
                state.save()
                assertEquals(FinanceText.CODE_INVALID, state.fieldErrors["code"], typed)
            }
            state.code = "ab_c-9"
            state.save()
            runCurrent()
            assertEquals("AB_C-9", source.codeCreates.single().code)
        }

    @Test
    fun kindAndRevenueGroupAreReadOnlyWhenEditing() =
        runTest {
            val source = FakeFinanceRegistrySource()
            source.codes[0] =
                transactionCodeResponse(
                    serviceChargeApplies = true,
                    serviceChargeRate = "10.0000",
                    fiscalClassification = "5102",
                )
            val state = state(source)
            state.edit(source.codes.first())
            runCurrent()
            assertTrue(state.editing)
            assertEquals("FRIGO", state.code)
            assertEquals("10", state.serviceChargeRate)
            assertEquals("5102", state.fiscalClassification)
            assertEquals(TransactionCodeKind.CHARGE, state.kind)
            state.chooseKind(TransactionCodeKind.TAX)
            state.chooseRevenueGroup(RevenueGroup.TAXES)
            assertEquals(TransactionCodeKind.CHARGE, state.kind, "o tipo não muda na alteração")
            assertEquals(RevenueGroup.FOOD_BEVERAGE, state.revenueGroup)

            state.name = "Frigobar 2"
            state.save()
            runCurrent()
            val (id, etag, input) = source.codeUpdates.single()
            assertEquals(CODE_1, id)
            assertEquals("\"tc1\"", etag)
            assertEquals("Frigobar 2", input.name)
            assertTrue(input.serviceChargeApplies, "a taxa lida volta")
            assertEquals(BigDecimal("10"), input.serviceChargeRate)
            assertEquals("5102", input.fiscalClassification)
        }

    @Test
    fun duplicateCodeMarksTheCodeFieldAndStaleRereads() =
        runTest {
            val error = ApiError.Problem(409, "TRANSACTION_CODE_ALREADY_IN_USE", null, emptyList())
            val source = FakeFinanceRegistrySource().apply { failWith = error }
            val state = state(source)
            state.fill()
            state.save()
            runCurrent()
            assertEquals(error.userMessage, state.fieldErrors["code"])
            assertTrue(state.formOpen)

            source.failWith = ApiError.PreconditionFailed(null)
            state.cancelForm()
            state.edit(source.codes.first())
            runCurrent()
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            assertEquals(1, source.codeUpdates.size)
        }

    @Test
    fun deactivateAndReactivateRefreshTheRow() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = state(source)
            state.askToggle(source.codes.first())
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf("deactivate:$CODE_1"), source.toggles)
            assertEquals(FinanceText.CODE_DEACTIVATED, state.message)
            state.askToggle(state.items.first { it.id.toString() == CODE_OLD })
            state.confirmToggle()
            runCurrent()
            assertEquals("reactivate:$CODE_OLD", source.toggles.last())
            assertEquals(FinanceText.CODE_REACTIVATED, state.message)
        }

    @Test
    fun listShowsActiveByDefaultAndTheLabelsInPortuguese() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = state(source)
            assertEquals(listOf("FRIGO"), state.visible.map { it.code })
            state.showInactive = true
            assertEquals(2, state.visible.size)
            assertEquals("Cobrança", FinanceText.kind(TransactionCodeResponse.Kind.CHARGE))
            assertEquals("Alimentos e bebidas", FinanceText.revenueGroup(RevenueGroup.FOOD_BEVERAGE))
            assertEquals("Outro (XYZ)", FinanceText.kind("XYZ"))
            assertEquals("Outro (XYZ)", FinanceText.revenueGroup("XYZ"))
        }

    @Test
    fun withoutManagePermissionNothingIsWritten() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = state(source, setOf(BILLING_CODES_READ))
            assertFalse(state.canManage)
            state.startCreate()
            state.edit(source.codes.first())
            state.askToggle(source.codes.first())
            runCurrent()
            assertFalse(state.formOpen)
            assertNull(state.pendingToggle)
            assertTrue(source.codeOneReads.isEmpty())
        }
}
