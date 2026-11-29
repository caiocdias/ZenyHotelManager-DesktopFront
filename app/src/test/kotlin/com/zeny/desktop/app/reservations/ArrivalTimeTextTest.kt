package com.zeny.desktop.app.reservations

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArrivalTimeTextTest {
    @Test
    fun blankTextIsBlank() {
        assertEquals(ArrivalTimeParse.Blank, ArrivalTimeText.parse(""))
        assertEquals(ArrivalTimeParse.Blank, ArrivalTimeText.parse("  "))
    }

    @Test
    fun validTextsNormalizeToHhmm() {
        assertEquals(ArrivalTimeParse.Valid("14:30"), ArrivalTimeText.parse("14:30"))
        assertEquals(ArrivalTimeParse.Valid("09:05"), ArrivalTimeText.parse(" 9:05 "))
        assertEquals(ArrivalTimeParse.Valid("14:30"), ArrivalTimeText.parse("14:30:00"))
    }

    @Test
    fun invalidTextsAreInvalid() {
        listOf("24:00", "12:60", "1430", "14h30", "ab:cd").forEach {
            assertEquals(ArrivalTimeParse.Invalid, ArrivalTimeText.parse(it), it)
        }
    }

    @Test
    fun displayShowsHhmm() {
        assertEquals("14:30", ArrivalTimeText.display("14:30:00"))
        assertEquals("14:30", ArrivalTimeText.display("14:30"))
        assertNull(ArrivalTimeText.display(null))
        assertNull(ArrivalTimeText.display("  "))
        assertEquals("lixo", ArrivalTimeText.display("lixo"))
    }

    @Test
    fun recognizesTheFieldKey() {
        assertTrue(ArrivalTimeText.isArrivalTimeField("expectedArrivalTime"))
        assertTrue(ArrivalTimeText.isArrivalTimeField("reservations[0].expectedArrivalTime"))
        assertFalse(ArrivalTimeText.isArrivalTimeField("reservations[0].departure"))
    }
}
