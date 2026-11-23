package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.data.DemoCatalog
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * Ataque ao eco do servidor nas escritas do par de duplicados: o passaporte, o nome e o e-mail que o servidor ecoar
 * no `detail` ou nos campos não chegam ao erro que o seed imprime.
 */
class SdkDuplicatePairEchoAtaqueTest {
    private val pair = DemoCatalog.build(LocalDate.of(2026, 11, 12)).duplicatePair
    private val secrets =
        listOf(
            pair.absorbed.passport,
            pair.absorbed.fullName,
            pair.absorbed.email,
            pair.survivor.fullName,
            pair.survivor.cpf,
        )

    private fun echoing(status: HttpStatusCode): SdkBookingGateway {
        val echo = secrets.joinToString(" ")
        val body =
            """{"code":"VALIDATION_FAILED","title":"T","status":${status.value},"detail":"recebido $echo",
              |"errors":[{"field":"documents[0].number ${pair.absorbed.passport}","code":"c",
              |"message":"ecoado $echo"}]}
            """.trimMargin()
        return SdkBookingGateway(
            SeedCore(
                checkNotNull(ServerUrl.parse("http://servidor.teste")),
                MockEngine { respond(body, status, headersOf(HttpHeaders.ContentType, "application/problem+json")) },
            ),
        )
    }

    private fun readable(error: ApiError.Problem): String =
        listOf(error.message.orEmpty(), error.detail.orEmpty(), error.code.orEmpty(), error.toString())
            .plus(error.fieldErrors.flatMap { listOf(it.field, it.code, it.message) })
            .joinToString("\n")

    @Test
    fun aRefusedPassportGuestCreationDoesNotEchoTheAbsorbedData() =
        runTest {
            val error =
                assertFailsWith<ApiError.Problem> {
                    echoing(HttpStatusCode.UnprocessableEntity).createPassportGuest(pair.absorbed)
                }
            val text = readable(error)
            for (secret in secrets.take(3)) assertFalse(secret in text, "eco do absorvido no erro")
        }

    @Test
    fun aRefusedPassportSearchDoesNotEchoThePassport() =
        runTest {
            val error =
                assertFailsWith<ApiError.Problem> {
                    echoing(HttpStatusCode.BadRequest).guestIdByPassport(pair.absorbed.passport, pair.absorbed.country)
                }
            assertFalse(pair.absorbed.passport in readable(error), "eco do passaporte no erro")
        }

    @Test
    fun aRefusedSurvivorCreationDoesNotEchoTheEmail() =
        runTest {
            val error =
                assertFailsWith<ApiError.Problem> {
                    echoing(HttpStatusCode.UnprocessableEntity).createGuest(pair.survivor, null)
                }
            val text = readable(error)
            for (secret in listOf(pair.survivor.cpf, pair.survivor.fullName, pair.survivor.email.orEmpty())) {
                assertFalse(secret in text, "eco do sobrevivente no erro")
            }
        }
}
