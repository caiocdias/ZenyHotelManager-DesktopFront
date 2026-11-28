package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ataques da E07 ao Financeiro (Caixas e Códigos): 412, ADR 0014/0016, taxa de serviço, formato do código. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions")
class FinanceAtaqueTest {
    private val perms = setOf(BILLING_CASHPOINTS_MANAGE, BILLING_CODES_MANAGE)

    private fun TestScope.cash(source: FakeFinanceRegistrySource) =
        CashPointsState(source, backgroundScope, perms).also { runCurrent() }

    private fun TestScope.codes(source: FakeFinanceRegistrySource) =
        TransactionCodesState(source, backgroundScope, perms).also { runCurrent() }

    private fun TransactionCodesState.fillNew(rate: String = "") {
        startCreate()
        code = "spa"
        name = "Spa"
        serviceChargeApplies = true
        serviceChargeRate = rate
    }

    @Test
    fun cashPointStaleUpdateIsNotRewrittenSilentlyAndReloadDiscardsTheEdit() =
        runTest {
            val source = FakeFinanceRegistrySource().apply { failWith = ApiError.PreconditionFailed(null) }
            val state = cash(source)
            state.edit(source.cashPoints.first())
            runCurrent()
            state.name = "Digitado"
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            assertNotNull(state.message)
            assertTrue(state.formOpen)
            source.failWith = null
            state.save()
            runCurrent()
            assertEquals(1, source.cashPointUpdates.size, "depois do 412 nada regrava sozinho")
            state.reload()
            runCurrent()
            assertFalse(state.formOpen)
            assertFalse(state.staleOffered)
        }

    @Test
    fun cashPointEditSendsTheBlindCloseTheUserChangedTo() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = cash(source)
            state.edit(source.cashPoints.first())
            runCurrent()
            assertTrue(state.blindClose)
            state.blindClose = false
            state.save()
            runCurrent()
            assertFalse(
                source.cashPointUpdates
                    .single()
                    .third.blindClose,
            )
        }

    @Test
    fun cashPointNameIsTrimmedAndBlankOrTooLongIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = cash(source)
            state.startCreate()
            state.name = "   "
            state.save()
            runCurrent()
            assertNotNull(state.fieldErrors["name"])
            state.name = "x".repeat(REGISTRY_NAME_MAX + 1)
            state.save()
            runCurrent()
            assertNotNull(state.fieldErrors["name"])
            assertTrue(source.cashPointCreates.isEmpty())
        }

    @Test
    fun readOnlyUserNeverWritesCashPoints() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = CashPointsState(source, backgroundScope, setOf("billing.shifts.read")).also { runCurrent() }
            state.startCreate()
            state.edit(source.cashPoints.first())
            state.askToggle(source.cashPoints.first())
            state.confirmToggle()
            runCurrent()
            assertFalse(state.formOpen)
            assertTrue(
                source.cashPointCreates.isEmpty() && source.cashPointUpdates.isEmpty() && source.toggles.isEmpty(),
            )
        }

    @Test
    fun codeEditResendsReadServiceChargeRateAndFiscalUntouched() =
        runTest {
            val source = FakeFinanceRegistrySource()
            source.codes[0] =
                transactionCodeResponse(
                    serviceChargeApplies = true,
                    serviceChargeRate = "12.5000",
                    fiscalClassification = "NCM1",
                )
            val state = codes(source)
            state.edit(source.codes.first())
            runCurrent()
            state.name = "Frigobar 2"
            state.save()
            runCurrent()
            val sent = source.codeUpdates.single().third
            assertTrue(sent.serviceChargeApplies)
            assertEquals(0, BigDecimal("12.5").compareTo(sent.serviceChargeRate), "rate=${sent.serviceChargeRate}")
            assertEquals("NCM1", sent.fiscalClassification)
        }

    @Test
    fun codeEditResendsServiceChargeFalseWhenReadFalse() =
        runTest {
            val source = FakeFinanceRegistrySource()
            source.codes[0] = transactionCodeResponse(serviceChargeApplies = false)
            val state = codes(source)
            state.edit(source.codes.first())
            runCurrent()
            state.save()
            runCurrent()
            val sent = source.codeUpdates.single().third
            assertFalse(sent.serviceChargeApplies)
            assertNull(sent.serviceChargeRate)
        }

    @Test
    fun codeEditStaleUpdateOffersReloadAndDoesNotRewrite() =
        runTest {
            val source = FakeFinanceRegistrySource().apply { failWith = ApiError.PreconditionFailed(null) }
            val state = codes(source)
            state.edit(source.codes.first())
            runCurrent()
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            state.save()
            runCurrent()
            assertEquals(1, source.codeUpdates.size)
        }

    @Test
    fun serviceChargeRateBoundaries() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = codes(source)
            val refused = listOf("100,0001", "100,1", "101", "1,23456", "-1", "abc", "1.5", "1,", "1000")
            refused.forEach { typed ->
                state.fillNew(typed)
                state.save()
                runCurrent()
                assertNotNull(state.fieldErrors["serviceChargeRate"], "'$typed' devia ser recusada")
            }
            assertTrue(source.codeCreates.isEmpty(), "recusa no campo, sem rede")
            listOf("0", "100", "100,0000", "0,0001", "10,5").forEach { typed ->
                state.fillNew(typed)
                state.save()
                runCurrent()
                assertNull(state.fieldErrors["serviceChargeRate"], "'$typed' devia ser aceita")
                state.startCreate()
            }
            assertEquals(5, source.codeCreates.size)
        }

    @Test
    fun emptyRateWithServiceChargeAppliedGoesNull() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = codes(source)
            state.fillNew("  ")
            state.save()
            runCurrent()
            val sent = source.codeCreates.single()
            assertTrue(sent.serviceChargeApplies)
            assertNull(sent.serviceChargeRate)
        }

    @Test
    fun nonChargeKindNeverSendsServiceChargeEvenIfTheFlagIsSetAfterwards() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = codes(source)
            state.startCreate()
            state.chooseKind(TransactionCodeKind.entries.first { it != TransactionCodeKind.CHARGE })
            state.code = "pgto"
            state.name = "Pagamento"
            state.serviceChargeApplies = true
            state.serviceChargeRate = "10"
            state.save()
            runCurrent()
            val sent = source.codeCreates.single()
            assertFalse(sent.serviceChargeApplies)
            assertNull(sent.serviceChargeRate)
        }

    @Test
    fun hiddenInvalidRateDoesNotBlockWhenServiceChargeIsOff() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = codes(source)
            state.fillNew("abc")
            state.serviceChargeApplies = false
            state.save()
            runCurrent()
            assertEquals(1, source.codeCreates.size)
            assertNull(source.codeCreates.single().serviceChargeRate)
        }

    @Test
    fun codeFormatBoundaries() =
        runTest {
            val source = FakeFinanceRegistrySource()
            val state = codes(source)
            listOf("", "AB CD", "A".repeat(21), "çã", "a.b", "a/b").forEach { typed ->
                state.fillNew()
                state.code = typed
                state.save()
                runCurrent()
                assertNotNull(state.fieldErrors["code"], "'$typed' devia ser recusado")
            }
            assertTrue(source.codeCreates.isEmpty())
            state.fillNew()
            state.code = "  a_b-9  "
            state.save()
            runCurrent()
            assertEquals("A_B-9", source.codeCreates.single().code)
            state.fillNew()
            state.code = "a".repeat(20)
            state.save()
            runCurrent()
            assertEquals(2, source.codeCreates.size)
        }

    @Test
    fun duplicateCodeMarksTheCodeFieldAndKeepsTheForm() =
        runTest {
            val source =
                FakeFinanceRegistrySource().apply {
                    failWith = ApiError.Problem(409, "TRANSACTION_CODE_ALREADY_IN_USE", null, emptyList())
                }
            val state = codes(source)
            state.fillNew()
            state.save()
            runCurrent()
            assertNotNull(state.fieldErrors["code"])
            assertTrue(state.formOpen)
        }

    @Test
    fun editingNonChargeCodeKeepsKindAndOffersNoServiceCharge() =
        runTest {
            val source = FakeFinanceRegistrySource()
            source.codes[0] =
                transactionCodeResponse(kind = TransactionCodeResponse.Kind.TAX, serviceChargeApplies = false)
            val state = codes(source)
            state.edit(source.codes.first())
            runCurrent()
            assertFalse(state.canChooseServiceCharge)
            state.chooseKind(TransactionCodeKind.CHARGE)
            assertFalse(state.canChooseServiceCharge, "o tipo não muda na alteração")
        }
}
