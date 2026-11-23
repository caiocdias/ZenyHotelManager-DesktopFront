package com.zeny.desktop.core.http

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.sdk.model.GuestResponse
import com.zeny.desktop.sdk.model.GuestWriteSummaryResponse
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs

private const val ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val SECRET_NAME = "Fulana Segredo"

/**
 * A escolha do ramo de um `oneOf` sem discriminador (ADR 0010): pela propriedade que só um ramo exige, decodificando
 * com o serializer gerado, e falhando fechado quando nenhum ramo, os dois, ou o escolhido não decodifica.
 */
class OneOfBranchTest {
    private sealed interface Choice {
        data class Full(
            val guest: GuestResponse,
        ) : Choice

        data class Summary(
            val summary: GuestWriteSummaryResponse,
        ) : Choice
    }

    private val full = OneOfBranch("fullName", GuestResponse.serializer()) { Choice.Full(it) }
    private val summary = OneOfBranch("restricted", GuestWriteSummaryResponse.serializer()) { Choice.Summary(it) }

    private fun fullJson(extra: String = "") =
        """{"createdAt":"2026-11-12T10:00:00Z","documents":[],"fullName":"$SECRET_NAME","hasSensitiveData":false,
        "id":"$ID","preferences":{},"status":"ACTIVE","updatedAt":"2026-11-12T10:00:00Z","vip":false$extra}"""

    private fun parse(body: String): JsonElement = Json.parseToJsonElement(body)

    private fun choose(body: String): Choice = decodeOneOf(parse(body), full, summary)

    private fun assertIncompatible(body: String): ApiError.IncompatibleResponse {
        val error = assertFailsWith<ApiError.IncompatibleResponse>(body) { choose(body) }
        val trace = error.stackTraceToString()
        for (secret in listOf(SECRET_NAME, ID, "Segredo", "nao-uuid")) {
            assertFalse(secret in error.message.orEmpty(), "mensagem com dado do corpo: $body")
            assertFalse(secret in error.cause?.message.orEmpty(), "causa com dado do corpo: $body")
            assertFalse(secret in trace, "pilha com dado do corpo: $body")
        }
        return error
    }

    @Test
    fun fullBranchIsChosenByItsExclusiveProperty() {
        val chosen = assertIs<Choice.Full>(choose(fullJson()))

        assertEquals(SECRET_NAME, chosen.guest.fullName)
        assertEquals(ID, chosen.guest.id.toString())
    }

    @Test
    fun summaryBranchIsChosenByRestrictedWithoutFullName() {
        val restricted = assertIs<Choice.Summary>(choose("""{"id":"$ID","restricted":true}"""))
        val lifted = assertIs<Choice.Summary>(choose("""{"id":"$ID","restricted":false,"novo":1}"""))

        assertEquals(ID, restricted.summary.id.toString())
        assertEquals(true, restricted.summary.restricted)
        assertEquals(false, lifted.summary.restricted)
    }

    @Test
    fun choiceDoesNotDependOnTheOrderOfTheBranches() {
        assertIs<Choice.Full>(decodeOneOf(parse(fullJson()), summary, full))
        assertIs<Choice.Summary>(decodeOneOf(parse("""{"id":"$ID","restricted":true}"""), summary, full))
        assertIncompatible(fullJson(""","restricted":true"""))
        assertFailsWith<ApiError.IncompatibleResponse> {
            decodeOneOf(parse(fullJson(""","restricted":true""")), summary, full)
        }
    }

    @Test
    fun bodyMatchingBothBranchesIsIncompatible() {
        assertIncompatible(fullJson(""","restricted":true"""))
        assertIncompatible(fullJson(""","restricted":false"""))
        assertIncompatible("""{"id":"$ID","restricted":true,"fullName":"$SECRET_NAME"}""")
    }

    @Test
    fun bodyMatchingNoBranchIsIncompatible() {
        for (body in listOf("{}", """{"id":"$ID"}""", "[]", """[{"id":"$ID","restricted":true}]""", "null")) {
            assertIncompatible(body)
        }
        for (scalar in listOf("true", "1", "\"$SECRET_NAME\"")) {
            assertIncompatible(scalar)
        }
    }

    @Test
    fun chosenBranchThatDoesNotDecodeIsIncompatible() {
        assertIncompatible("""{"fullName":"$SECRET_NAME"}""")
        assertIncompatible("""{"fullName":null,"id":"$ID"}""")
        assertIncompatible(fullJson().replace("\"ACTIVE\"", "\"Segredo\""))
        assertIncompatible("""{"restricted":true}""")
        assertIncompatible("""{"id":"nao-uuid","restricted":true}""")
        assertIncompatible("""{"id":"$ID","restricted":"Segredo"}""")
        assertIncompatible("""{"id":"$ID","restricted":null}""")
    }

    /** O ramo escolhido que falha com outra exceção, no serializer ou na conversão, também falha fechado. */
    @Test
    fun branchFailingWithAnotherExceptionIsIncompatibleWithoutTheMessage() {
        val exceptions =
            listOf(
                IllegalStateException("estado $SECRET_NAME"),
                IndexOutOfBoundsException("indice $SECRET_NAME"),
                UnsupportedOperationException("sem suporte $SECRET_NAME"),
            )
        for (exception in exceptions) {
            val failure: () -> Nothing = { throw exception }
            val failingSerializer =
                object : DeserializationStrategy<GuestWriteSummaryResponse> {
                    override val descriptor: SerialDescriptor = GuestWriteSummaryResponse.serializer().descriptor

                    override fun deserialize(decoder: Decoder): GuestWriteSummaryResponse = failure()
                }
            val branches =
                listOf(
                    OneOfBranch("restricted", failingSerializer) { Choice.Summary(it) },
                    OneOfBranch<GuestWriteSummaryResponse, Choice>(
                        "restricted",
                        GuestWriteSummaryResponse.serializer(),
                    ) { failure() },
                )
            for (branch in branches) {
                val error =
                    assertFailsWith<ApiError.IncompatibleResponse> {
                        decodeOneOf(parse("""{"id":"$ID","restricted":true}"""), full, branch)
                    }

                assertIs<ResponseFormatException>(error.cause)
                assertFalse(SECRET_NAME in error.message.orEmpty())
                assertFalse(SECRET_NAME in error.cause?.message.orEmpty())
                assertFalse(SECRET_NAME in error.stackTraceToString())
            }
        }
    }

    @Test
    fun incompatibleMessageIsTheFixedOneAndCauseCarriesOnlyTheFailureType() {
        val error = assertIncompatible("""{"id":"nao-uuid","restricted":true}""")

        assertEquals(
            "O servidor respondeu num formato que esta versão do app não reconhece. Atualize o app.",
            error.message,
        )
        assertIs<ResponseFormatException>(error.cause)
        assertEquals(null, error.cause?.cause)
    }
}
