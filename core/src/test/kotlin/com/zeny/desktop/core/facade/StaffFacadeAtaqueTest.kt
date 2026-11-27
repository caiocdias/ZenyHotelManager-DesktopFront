package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.types.BusinessDate
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

private const val A_EMPLOYEE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"
private const val A_DEPT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val A_SHIFT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val A_NAME = "Camareira Sigilosa Demo"

/** Ataques à leitura da escala no `core`: cada tipo do contrato, o `crossesMidnight` falso e as horas com fração. */
class StaffFacadeAtaqueTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private fun core(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): ZenyCore =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine { request ->
                requests += request
                handler(request)
            },
        )

    private val date = BusinessDate(LocalDate.of(2026, 11, 27))

    private fun shift(
        start: String = "07:00:00",
        end: String = "15:00:00",
        crossesMidnight: Boolean = false,
    ) = """{"crossesMidnight":$crossesMidnight,"end":"$end","id":"$A_SHIFT","name":"Manhã","start":"$start"}"""

    private fun entry(
        n: Int,
        kind: String,
        shift: String?,
    ) = """{"date":"2026-11-27","departmentId":"$A_DEPT","employeeId":"$A_EMPLOYEE","employeeName":"$A_NAME",
        "id":"0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a0$n","kind":"$kind","source":"PATTERN","shift":${shift ?: "null"},
        "note":null,"updatedAt":"2026-11-27T10:00:00Z"}"""

    @Test
    fun everyKindOfTheContractIsMappedToItsOwnKind() =
        runTest {
            val body =
                listOf(
                    entry(1, "SHIFT", shift()),
                    entry(2, "SWAP", shift()),
                    entry(3, "DAY_OFF", null),
                    entry(4, "ABSENCE", null),
                    entry(5, "VACATION", null),
                ).joinToString(",")
            core { json("""{"items":[$body]}""") }.use { core ->
                val all = core.staff.scheduleOf(date)
                assertEquals(
                    listOf(
                        ScheduleKind.SHIFT,
                        ScheduleKind.SWAP,
                        ScheduleKind.DAY_OFF,
                        ScheduleKind.ABSENCE,
                        ScheduleKind.VACATION,
                    ),
                    all.map { it.kind },
                )
                assertEquals(A_SHIFT, all[1].shift?.id, "a troca perdeu o turno")
                assertNull(all[3].shift)
                assertNull(all[4].shift)
                assertEquals(listOf(A_DEPT), all.map { it.departmentId }.distinct(), "o setor da ausência")
            }
        }

    @Test
    fun shiftThatDoesNotCrossMidnightStaysSameDay() =
        runTest {
            core { json("""{"items":[${entry(1, "SHIFT", shift(crossesMidnight = false))}]}""") }.use { core ->
                val shift =
                    checkNotNull(
                        core.staff
                            .scheduleOf(date)
                            .single()
                            .shift,
                    )
                assertFalse(shift.crossesMidnight)
                assertEquals(EntryShift(A_SHIFT, "Manhã", LocalTime.of(7, 0), LocalTime.of(15, 0), false), shift)
            }
        }

    @Test
    fun timeWithFractionOfSecondIsParsed() =
        runTest {
            core { json("""{"items":[${entry(1, "SHIFT", shift(start = "07:00:00.5", end = "15:30:15"))}]}""") }
                .use { core ->
                    val shift =
                        checkNotNull(
                            core.staff
                                .scheduleOf(date)
                                .single()
                                .shift,
                        )
                    assertEquals(LocalTime.of(7, 0, 0, 500_000_000), shift.start)
                    assertEquals(LocalTime.of(15, 30, 15), shift.end)
                }
        }

    @Test
    fun timesOutOfRangeOrMalformedAreIncompatibleWithoutTheValue() =
        runTest {
            listOf("24:00", "07:60", "07:00:60", "07:00:00.", "07:00:00.1234567890", "7:00", "07:00:00+03:00", " 07:00")
                .forEach { bad ->
                    core { json("""{"items":[${entry(1, "SHIFT", shift(start = bad))}]}""") }.use { core ->
                        val error = assertFailsWith<ApiError.IncompatibleResponse>(bad) { core.staff.scheduleOf(date) }
                        val text = generateSequence<Throwable>(error) { it.cause }.joinToString { "${it.message}" }
                        assertFalse(bad.isNotBlank() && text.contains(bad.trim()), "o valor vazou: $text")
                    }
                }
        }

    @Test
    fun blankNextCursorEndsTheSchedulePages() =
        runTest {
            core { json("""{"items":[${entry(1, "DAY_OFF", null)}],"nextCursor":""}""") }.use { core ->
                assertEquals(1, core.staff.scheduleOf(date).size)
            }
            assertEquals(1, requests.size, "o cursor em branco pediu outra página")
        }
}
