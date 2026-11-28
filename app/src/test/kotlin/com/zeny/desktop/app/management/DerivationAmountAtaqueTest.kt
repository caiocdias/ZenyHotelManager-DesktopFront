package com.zeny.desktop.app.management

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Ataque da M7 E18 ao valor fixo da derivação digitado em pt-BR: milhar que começa em zero, sinal, espaços, casas. */
class DerivationAmountAtaqueTest {
    @Test
    fun thousandsStartingWithZeroAreRefusedWithAnySignOrDecimals() {
        listOf("0.500", "00.500", "000.500", "01.500", "+0.500", "-0.500", " 0.500 ", "0.500,00", "0.000", "-00.500,5")
            .forEach { assertNull(DerivationNumbers.amount(it), "aceitou <$it>") }
    }

    @Test
    fun malformedThousandsAndDecimalsAreRefused() {
        listOf(
            "1.50",
            "1.5000",
            "1..500",
            "1.500.",
            ".500",
            "1.500,555",
            "1,500",
            "1.500,",
            ",50",
            "1 500",
            "+-1",
            "--1",
            "1.000.000,01",
            "-1.000.001",
            "1e3",
            "",
            " ",
        ).forEach { assertNull(DerivationNumbers.amount(it), "aceitou <$it>") }
    }

    @Test
    fun validAmountsKeepTheirValue() {
        mapOf(
            "1.500" to "1500",
            "1.500,5" to "1500.5",
            "+1.500,50" to "1500.50",
            "-1.500,50" to "-1500.50",
            "0,50" to "0.50",
            "-0,5" to "-0.5",
            " 999.999 " to "999999",
            "\t10.000\n" to "10000",
            "1.000.000" to "1000000",
            "-1.000.000,00" to "-1000000.00",
            "500" to "500",
            "0" to "0",
        ).forEach { (typed, sent) -> assertEquals(sent, DerivationNumbers.amount(typed), "<$typed>") }
    }
}
