package com.zeny.desktop.app.management

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class HousekeepingConfigTextTest {
    @Test
    fun systemKeysHavePortugueseLabelsAndUnknownShowsOther() {
        assertEquals("Saída", HousekeepingConfigText.cleaningKey("CHECKOUT"))
        assertEquals("Abertura de cama", HousekeepingConfigText.cleaningKey("TURNDOWN"))
        assertEquals("Outro (NOVA_CHAVE)", HousekeepingConfigText.cleaningKey("NOVA_CHAVE"))
        assertEquals("", HousekeepingConfigText.cleaningKey(null))
    }

    @Test
    fun refusalsAreInPortugueseAndOthersAreNotClaimed() {
        val duplicated = assertNotNull(HousekeepingConfigText.refusal("CLEANING_TYPE_CREDIT_DUPLICATED"))
        assertEquals(false, duplicated.contains("CLEANING_TYPE"))
        assertNotNull(HousekeepingConfigText.refusal("CLEANING_TYPE_HAS_ACTIVE_SCHEDULES"))
        assertNotNull(HousekeepingConfigText.refusal("SCHEDULED_CLEANING_LAST_DONE_IN_FUTURE"))
        assertNull(HousekeepingConfigText.refusal("TRANSACTION_CODE_ALREADY_IN_USE"))
    }

    @Test
    fun scheduleDateShowsTheServerTextWhenItIsNotADate() {
        assertEquals("17/11/2026", scheduleDateText("2026-11-17"))
        assertEquals("ontem", scheduleDateText("ontem"))
    }
}
