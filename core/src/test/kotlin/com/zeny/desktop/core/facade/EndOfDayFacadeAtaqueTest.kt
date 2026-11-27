package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.json
import com.zeny.desktop.core.types.BusinessDate
import io.ktor.client.engine.mock.MockEngine
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

private const val ATTACK_RUN = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b06"
private const val ATTACK_SECRET_INSTANT = "27/11/2026 03:00 SIGILO"

/**
 * Ataques do testador de etapa à `EndOfDayFacade` (M6 E08), no risco "parsing de entrada externa": os enums
 * extensíveis da execução e da etapa passam como vêm, e a resposta do disparo que o servidor aceitou mas que não se lê
 * é incompatível (resultado desconhecido para a regra única das escritas), sem o valor na mensagem.
 */
class EndOfDayFacadeAtaqueTest {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-ataque"
    }

    private val today = BusinessDate(LocalDate.of(2026, 11, 27))

    private fun core(
        body: String,
        posts: AtomicInteger = AtomicInteger(),
    ): ZenyCore =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine {
                posts.incrementAndGet()
                json(body, HttpStatusCode.Created)
            },
        )

    private fun run(
        status: String = "RUNNING",
        trigger: String = "MANUAL",
        stepStatus: String = "RUNNING",
        startedAt: String = "2026-11-27T06:00:00Z",
    ) = """{"id":"$ATTACK_RUN","businessDate":"2026-11-27","status":"$status","trigger":"$trigger",
        "triggeredBy":null,"startedAt":"$startedAt","finishedAt":null,"version":3,
        "steps":[{"name":"end-of-day-pending","position":2,"status":"$stepStatus","attempts":1,
        "startedAt":"2026-11-27T06:00:01Z","finishedAt":null,"result":null},
        {"name":"lock","position":1,"status":"COMPLETED","attempts":1,
        "startedAt":"2026-11-27T06:00:00Z","finishedAt":"2026-11-27T06:00:01Z","result":"ok"}]}"""

    @Test
    fun startKeepsUnknownStatusTriggerAndStepStatusAsTheServerSends() =
        runTest {
            core(run(status = "PAUSED", trigger = "SCHEDULED", stepStatus = "RETRYING")).use { core ->
                val action = core.endOfDay.start(today, Intent())
                val started = action.run(null).value

                assertEquals("PAUSED", started.status)
                assertEquals("SCHEDULED", started.trigger)
                assertEquals(listOf("lock", "end-of-day-pending"), started.steps.map { it.name })
                assertEquals("RETRYING", started.steps[1].status)
            }
        }

    @Test
    fun unreadableStartResponseIsIncompatibleAndUnknownWithoutTheValue() =
        runTest {
            val posts = AtomicInteger()
            core(run(startedAt = ATTACK_SECRET_INSTANT), posts).use { core ->
                val error =
                    assertFailsWith<ApiError.IncompatibleResponse> {
                        core.endOfDay.start(today, Intent()).run(null)
                    }

                assertEquals(1, posts.get(), "a leitura da resposta reenviou o POST")
                assertEquals(WriteFailure.UNKNOWN, classifyWriteFailure(error))
                val texts = generateSequence<Throwable>(error) { it.cause }.map { "${it.message} $it" }.toList()
                texts.forEach { assertFalse(it.contains("SIGILO"), "o valor ilegível vazou: $it") }
            }
        }
}
