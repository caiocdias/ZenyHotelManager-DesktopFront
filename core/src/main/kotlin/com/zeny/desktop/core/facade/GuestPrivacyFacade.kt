package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.FNRHApi
import com.zeny.desktop.sdk.client.GuestsApi
import com.zeny.desktop.sdk.model.ConsentRequest
import com.zeny.desktop.sdk.model.ConsentResponse
import com.zeny.desktop.sdk.model.GuestResponse
import com.zeny.desktop.sdk.model.GuestSensitiveDataRequest
import com.zeny.desktop.sdk.model.RevokeConsentRequest
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

private const val DISABILITY_OPTIONS = "disability-options"
private const val DISABILITY_TYPES = "disability-types"

/** A opção `SIM` do domínio de deficiência só precede um tipo; a tela escolhe o tipo, não a opção. */
private const val OPTION_YES = "SIM"

/**
 * Dados sensíveis da FNRH, consentimentos e as escolhas de deficiência. Os valores sensíveis nunca voltam do
 * servidor (o perfil só traz `hasSensitiveData`). Um `id` que não é UUID e um valor fora de enum lançam
 * `IllegalArgumentException` antes de ir à rede, sem o valor na mensagem.
 */
class GuestPrivacyFacade internal constructor(
    private val guests: GuestsApi,
    private val fnrh: FNRHApi,
    private val executor: ApiExecutor,
) {
    /**
     * Grava raça/cor e deficiência. Os dois campos vão sempre no corpo, e o vazio vai como `null`, que o servidor
     * grava como "apagar": quem chama avisa que o que ficar em branco é apagado. Sem `If-Match`; a resposta traz a
     * versão nova, e sem `ETag` o servidor quebrou o contrato (`IncompatibleResponse`).
     */
    suspend fun recordSensitiveData(
        guestId: String,
        input: SensitiveDataInput,
    ): GuestVersion {
        val id = guestUuid(guestId)
        val race =
            input.raceColor?.takeIf { it.isNotBlank() }?.let {
                GuestSensitiveDataRequest.RaceColor.fromSerialOrNull(it)
                    ?: throw IllegalArgumentException("raça/cor inválida")
            }
        val request =
            GuestSensitiveDataRequest(
                disability = Option.Some(input.disability?.trim()?.takeIf { it.isNotEmpty() }),
                raceColor = Option.Some(race),
            )
        return executor.execute { guests.recordGuestSensitiveData(id, null, request, it.headers) }.toVersion()
    }

    /** Todos os consentimentos do hóspede, ativos e revogados, na ordem do servidor. */
    suspend fun consents(guestId: String): List<ConsentResponse> {
        val id = guestUuid(guestId)
        return executor.execute { guests.listGuestConsents(id, it.headers) }.value.items
    }

    /** Concede [purpose] por [source]; com um ativo da mesma finalidade o servidor devolve o ativo. */
    suspend fun grantConsent(
        guestId: String,
        purpose: String,
        source: String,
    ): ConsentResponse {
        val id = guestUuid(guestId)
        val request =
            ConsentRequest(
                purpose =
                    ConsentRequest.Purpose.fromSerialOrNull(purpose)
                        ?: throw IllegalArgumentException("finalidade inválida"),
                source =
                    ConsentRequest.Source.fromSerialOrNull(source)
                        ?: throw IllegalArgumentException("origem inválida"),
            )
        return executor.execute { guests.grantGuestConsent(id, request, it.headers) }.value
    }

    /** Revoga o consentimento; o registro fica, e revogar `DIETARY_RESTRICTIONS` apaga a restrição alimentar. */
    suspend fun revokeConsent(
        guestId: String,
        consentId: String,
        source: String,
    ): ConsentResponse {
        val id = guestUuid(guestId)
        val consent = Uuid.parseOrNull(consentId) ?: throw IllegalArgumentException("id de consentimento inválido")
        val request =
            RevokeConsentRequest(
                source =
                    RevokeConsentRequest.Source.fromSerialOrNull(source)
                        ?: throw IllegalArgumentException("origem inválida"),
            )
        return executor.execute { guests.revokeGuestConsent(id, consent, request, it.headers) }.value
    }

    /**
     * As escolhas de deficiência da FNRH: as opções sem o `SIM` (`NAO`, `NAOINFORMAR`) seguidas dos tipos, na ordem
     * do servidor. O código escolhido é o que `recordSensitiveData` envia.
     */
    suspend fun disabilityChoices(): List<FnrhChoice> {
        val options = executor.execute { fnrh.listFnrhDomainValues(DISABILITY_OPTIONS, it.headers) }.value
        val types = executor.execute { fnrh.listFnrhDomainValues(DISABILITY_TYPES, it.headers) }.value
        return (options.filter { it.code != OPTION_YES } + types).map { FnrhChoice(it.code, it.label) }
    }

    private fun guestUuid(id: String): Uuid =
        Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id de hóspede inválido")

    private fun ApiResponse<GuestResponse>.toVersion(): GuestVersion {
        val etag =
            etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return GuestVersion(value, etag)
    }
}
