package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.json
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

private const val FIRST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val SECOND = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val DEPARTMENT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c03"

/** A lista de colaboradores (nomes para o relatório de governança), contra o `MockEngine`. */
class StaffFacadeEmployeesTest {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private fun employee(
        id: String,
        name: String,
    ) = """{"active":true,"createdAt":"2026-01-01T00:00:00Z","departmentId":"$DEPARTMENT","id":"$id",
        "name":"$name","position":"Camareira","updatedAt":"2026-01-01T00:00:00Z"}"""

    @Test
    fun employeesReadsAllPagesAndHidesTheNameFromToString() =
        runTest {
            val cursors = mutableListOf<String?>()
            val core =
                ZenyCore(
                    checkNotNull(ServerUrl.parse("http://servidor.teste")),
                    MemorySettings(),
                    MockEngine { request ->
                        val cursor = request.url.parameters["cursor"]
                        cursors += cursor
                        if (cursor == null) {
                            json("""{"items":[${employee(FIRST, "Maria Sigilo")}],"nextCursor":"c2"}""")
                        } else {
                            json("""{"items":[${employee(SECOND, "Joana Sigilo")}]}""")
                        }
                    },
                )
            core.use {
                val all = it.staff.employees()
                assertEquals(listOf(FIRST, SECOND), all.map(Employee::id))
                assertEquals(listOf("Maria Sigilo", "Joana Sigilo"), all.map(Employee::name))
                assertEquals(listOf(null, "c2"), cursors)
                assertFalse(all.first().toString().contains("Sigilo"))
            }
        }
}
