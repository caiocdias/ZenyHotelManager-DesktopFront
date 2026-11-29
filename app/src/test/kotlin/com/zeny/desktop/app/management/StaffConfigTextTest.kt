package com.zeny.desktop.app.management

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class StaffConfigTextTest {
    @Test
    fun departmentKeysHavePortugueseLabelsAndUnknownShowsOther() {
        assertEquals("Recepção", StaffConfigText.departmentKey("RECEPTION"))
        assertEquals("Governança", StaffConfigText.departmentKey("HOUSEKEEPING"))
        assertEquals("Manutenção", StaffConfigText.departmentKey("MAINTENANCE"))
        assertEquals("Alimentos e bebidas", StaffConfigText.departmentKey("FOOD_AND_BEVERAGE"))
        assertEquals("Eventos", StaffConfigText.departmentKey("EVENTS"))
        assertEquals("Administração", StaffConfigText.departmentKey("ADMINISTRATION"))
        assertEquals("Outro (NOVA)", StaffConfigText.departmentKey("NOVA"))
        assertEquals("", StaffConfigText.departmentKey(null))
        assertEquals("", StaffConfigText.departmentKey(" "))
    }

    @Test
    fun refusalsAreInPortugueseAndOthersAreNotClaimed() {
        listOf(
            "DEPARTMENT_NAME_ALREADY_IN_USE",
            "SHIFT_NAME_ALREADY_IN_USE",
            "SHIFT_TIMES_INVALID",
            "UNKNOWN_DEPARTMENT",
            "USER_ALREADY_LINKED",
            "USER_INACTIVE",
            "UNKNOWN_USER",
            "EMPLOYEE_INACTIVE",
            "SCHEDULE_PATTERN_OVERLAP",
            "SCHEDULE_PATTERN_INVALID",
            "SCHEDULE_PATTERN_INACTIVE",
            "SCHEDULE_PERIOD_IN_PAST",
            "SCHEDULE_PERIOD_INVALID",
            "SCHEDULE_ENTRY_INVALID",
        ).forEach {
            val text = assertNotNull(StaffConfigText.refusal(it), it)
            assertEquals(false, text.contains("_"), "texto de pessoa, não o código: $it")
        }
        assertNull(StaffConfigText.refusal("TRANSACTION_CODE_ALREADY_IN_USE"))
    }

    @Test
    fun refusalsUseTheVocabularyOfTheScreens() {
        listOf(
            "DEPARTMENT_NAME_ALREADY_IN_USE" to "Já existe um setor com este nome.",
            "UNKNOWN_DEPARTMENT" to "O setor informado não existe.",
            "DEPARTMENT_NOT_FOUND" to "O setor não foi encontrado.",
            "EMPLOYEE_INACTIVE" to "O colaborador está inativo.",
            "EMPLOYEE_NOT_FOUND" to "O colaborador não foi encontrado.",
            "UNKNOWN_EMPLOYEE" to "O colaborador informado não existe.",
            "USER_ALREADY_LINKED" to "O usuário já está vinculado a outro colaborador.",
        ).forEach { (code, text) -> assertEquals(text, StaffConfigText.refusal(code), code) }
    }
}
