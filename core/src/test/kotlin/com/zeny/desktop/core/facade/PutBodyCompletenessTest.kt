package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.Money
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

private const val COMPANY = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a11"
private const val GUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c11"
private const val FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f11"
private const val RES = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e11"
private const val TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b11"
private const val PLAN = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d11"
private const val TRACE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9711"
private const val DEPT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9811"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9611"
private const val ETAG = "\"5\""

/**
 * ADR 0016, auditoria por contrato: o corpo de cada `PUT` do `core` leva todas as chaves do schema da requisição em
 * `api/openapi.yaml`, no topo e em cada objeto aninhado e elemento de lista, e nenhuma a mais. Cada fachada corre duas
 * vezes: com tudo preenchido e com todo anulável folha em `null` (objetos e listas ficam preenchidos, para a comparação
 * aninhada ter o que comparar). O servidor recusa (`422`); só o corpo enviado importa. Um pin que acrescente campo a
 * um desses schemas deixa este teste vermelho.
 */
class PutBodyCompletenessTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()

    /**
     * Os campos cuja ausência o contrato descreve como "mantém o atual" (ADR 0016, item 3): por `operationId`, o
     * caminho do campo e a citação do contrato. Nos seis `PUT` do `core` no pin de api/server-pin.properties
     * não há nenhum.
     */
    private val keepsCurrent: Map<String, Map<String, String>> = emptyMap()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    /** O corpo do único `PUT` da [call]; o `GET` que a fachada faça antes recebe [read] com `ETag`. */
    private suspend fun sentPut(
        read: String? = null,
        call: suspend (ZenyCore) -> Unit,
    ): JsonObject {
        requests.clear()
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine { request ->
                requests += request
                if (request.method == HttpMethod.Get && read != null) {
                    json(read, HttpStatusCode.OK, "ETag" to ETAG)
                } else {
                    problem(HttpStatusCode.UnprocessableEntity, "VALIDATION_FAILED")
                }
            },
        ).use { core ->
            try {
                call(core)
            } catch (_: ApiError.Problem) {
                // a recusa é o esperado: o teste olha só o corpo enviado
            }
        }
        val put = requests.single { it.method == HttpMethod.Put }
        return Json.parseToJsonElement(put.body.toByteArray().decodeToString()) as JsonObject
    }

    private fun join(
        path: String,
        key: String,
    ) = if (path.isEmpty()) key else "$path.$key"

    /** As diferenças entre as chaves enviadas e as do schema, por caminho (`address.complement`, `nightlyRates[]`). */
    private fun differences(
        path: String,
        shape: ContractShape,
        sent: JsonElement?,
        keep: Set<String>,
    ): List<String> =
        when (shape) {
            ContractShape.Leaf -> {
                emptyList()
            }

            is ContractShape.Items -> {
                val items = sent as? JsonArray
                if (items.isNullOrEmpty()) {
                    listOf("$path: lista vazia ou ausente, sem o que comparar")
                } else {
                    items.flatMap { differences("$path[]", shape.item, it, keep) }
                }
            }

            is ContractShape.Object -> {
                val fields = sent as? JsonObject
                if (fields == null) {
                    listOf("${path.ifEmpty { "corpo" }}: objeto nulo ou ausente, sem o que comparar")
                } else {
                    val expected = shape.properties.keys.filterNotTo(mutableSetOf()) { join(path, it) in keep }
                    val missing = (expected - fields.keys).map { "falta ${join(path, it)}" }
                    val extra = (fields.keys - expected).map { "sobra ${join(path, it)}" }
                    missing + extra +
                        expected.intersect(fields.keys).flatMap {
                            differences(join(path, it), shape.properties.getValue(it), fields[it], keep)
                        }
                }
            }
        }

    private fun assertComplete(
        operationId: String,
        vararg bodies: Pair<String, JsonObject>,
    ) {
        val keep = keepsCurrent[operationId].orEmpty()
        keep.values.forEach { assertTrue(it in ContractRequestShapes.text, "citação fora do contrato: $it") }
        val shape = ContractRequestShapes.putRequestOf(operationId)
        val found =
            bodies.flatMap { (variant, body) -> differences("", shape, body, keep.keys).map { "$variant: $it" } }
        assertEquals(emptyList(), found, "$operationId fora do schema da requisição")
    }

    @Test
    fun readerResolvesRefAllOfAndItems() {
        val guest = assertIs<ContractShape.Object>(ContractRequestShapes.putRequestOf("updateGuest"))
        val address = assertIs<ContractShape.Object>(guest.properties["address"])
        assertTrue("complement" in address.properties, address.properties.keys.toString())
        assertIs<ContractShape.Object>(guest.properties["preferences"])
        val change = assertIs<ContractShape.Object>(ContractRequestShapes.putRequestOf("changeReservation"))
        val rates = assertIs<ContractShape.Items>(change.properties["nightlyRates"])
        assertEquals(setOf("date", "roomAmount"), assertIs<ContractShape.Object>(rates.item).properties.keys)
        assertEquals(ContractShape.Items(ContractShape.Leaf), change.properties["childAges"])
    }

    private fun company(complement: String?) =
        """{"active":true,"cnpj":"12345678000199","createdAt":"2026-11-01T10:00:00Z","id":"$COMPANY",
        "legalName":"Empresa Fictícia","updatedAt":"2026-11-01T10:00:00Z",
        "address":{"city":"Cidade","complement":${complement?.let { "\"$it\"" } ?: "null"},"district":"Bairro",
        "ibgeCityCode":"3550308","number":"10","postalCode":"01001000","state":"SP","street":"Rua Fictícia"}}"""

    private fun companyEdit(filled: Boolean) =
        CompanyEdit(
            legalName = "Empresa Fictícia",
            tradeName = "Fantasia".takeIf { filled },
            cnpj = "12.345.678/0001-99",
            stateRegistration = "111".takeIf { filled },
            municipalRegistration = "222".takeIf { filled },
            email = "contato@empresa.teste".takeIf { filled },
            billingEmail = "cobranca@empresa.teste".takeIf { filled },
            phone = "1130000000".takeIf { filled },
            contactName = "Contato".takeIf { filled },
            creditLimit = Money.parse("1500.00").takeIf { filled },
        )

    private suspend fun companyBody(filled: Boolean): JsonObject {
        val read = company("Sala 1".takeIf { filled })
        return sentPut(read) { it.companies.update(it.companies.profile(COMPANY), companyEdit(filled)) }
    }

    @Test
    fun updateCompanySendsEveryField() =
        runTest {
            assertComplete("updateCompany", "preenchido" to companyBody(true), "nulos" to companyBody(false))
        }

    @Test
    fun updateFolioSendsEveryField() =
        runTest {
            val filled = sentPut { it.folios.updateFolio(FOLIO, ETAG, COMPANY, Money.parse("800.00")) }
            val nulls = sentPut { it.folios.updateFolio(FOLIO, ETAG, null, null) }
            assertComplete("updateFolio", "preenchido" to filled, "nulos" to nulls)
        }

    private val guest =
        """{"createdAt":"2026-11-12T10:00:00Z","documents":[],"fullName":"Fulana Fictícia","hasSensitiveData":false,
        "id":"$GUEST","preferences":{},"status":"ACTIVE","updatedAt":"2026-11-12T10:00:00Z","vip":false}"""

    private fun guestEdit(filled: Boolean) =
        GuestProfileEdit(
            fullName = "Fulana Fictícia",
            socialName = "Fulana".takeIf { filled },
            email = "fulana@hospede.teste".takeIf { filled },
            phone = "11999990000".takeIf { filled },
            birthDate = BusinessDate.parse("1990-01-02").takeIf { filled },
            nationality = "BR".takeIf { filled },
            residenceCountry = "BR".takeIf { filled },
            gender = "OTHER".takeIf { filled },
            genderDescription = "Descrição".takeIf { filled },
            notes = "Observação".takeIf { filled },
            vip = filled,
            address =
                GuestAddressInput(
                    street = "Rua Fictícia",
                    number = "10",
                    complement = "Apto 2".takeIf { filled },
                    district = "Bairro",
                    city = "Cidade",
                    ibgeCityCode = "3550308",
                    state = "SP",
                    postalCode = "01310-100",
                ),
            preferences =
                GuestPreferencesInput(
                    bed = "Casal".takeIf { filled },
                    floor = "Alto".takeIf { filled },
                    pillow = "Baixo".takeIf { filled },
                ),
            dietaryRestrictions = "Sem glúten".takeIf { filled },
            companyId = COMPANY.takeIf { filled },
        )

    private suspend fun guestBody(filled: Boolean): JsonObject =
        sentPut(guest) { it.guests.update(it.guests.profile(GUEST), guestEdit(filled)) }

    @Test
    fun updateGuestSendsEveryField() =
        runTest {
            assertComplete("updateGuest", "preenchido" to guestBody(true), "nulos" to guestBody(false))
        }

    @Test
    fun recordGuestSensitiveDataSendsEveryField() =
        runTest {
            val filled = sentPut { it.guestPrivacy.recordSensitiveData(GUEST, SensitiveDataInput("WHITE", "VISUAL")) }
            val nulls = sentPut { it.guestPrivacy.recordSensitiveData(GUEST, SensitiveDataInput(null, null)) }
            assertComplete("recordGuestSensitiveData", "preenchido" to filled, "nulos" to nulls)
        }

    private fun change(filled: Boolean) =
        ReservationChangeInput(
            arrival = BusinessDate.parse("2026-12-10"),
            departure = BusinessDate.parse("2026-12-12"),
            adults = 2,
            childAges = listOf(7),
            roomTypeId = TYPE,
            ratePlanId = PLAN,
            segment = "LEISURE",
            specialRequests = "Berço".takeIf { filled },
            nightlyRates = listOf(NightlyRateInput(BusinessDate.parse("2026-12-10"), Money.parse("180.50"))),
            expectedArrivalTime = "14:30:00".takeIf { filled },
        )

    private suspend fun changeBody(filled: Boolean): JsonObject =
        sentPut { it.bookings.changeReservation(RES, change(filled), ETAG).run(null) }

    @Test
    fun changeReservationSendsEveryField() =
        runTest {
            assertComplete("changeReservation", "preenchido" to changeBody(true), "nulos" to changeBody(false))
        }

    private suspend fun traceBody(assignee: String?): JsonObject =
        sentPut {
            it.traces.update(TRACE, TraceChange(DEPT, BusinessDate.parse("2026-12-01"), "Recado", assignee), ETAG)
        }

    @Test
    fun updateTraceSendsEveryField() =
        runTest {
            assertComplete("updateTrace", "preenchido" to traceBody(USER), "nulos" to traceBody(null))
        }
}
