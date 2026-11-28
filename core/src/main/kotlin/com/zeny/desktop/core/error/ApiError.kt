package com.zeny.desktop.core.error

import kotlinx.serialization.json.JsonObject
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

private const val NETWORK_MESSAGE = "Não foi possível falar com o servidor. Confira o endereço e a rede."
private const val CERTIFICATE_MESSAGE =
    "O certificado do servidor não é válido para este endereço ou não é confiável. " +
        "Confira o endereço e a data e a hora deste computador."

private const val MAX_CAUSE_DEPTH = 16

private fun causeChain(cause: Throwable): Sequence<Throwable> =
    generateSequence(cause) { current -> current.cause?.takeIf { it !== current } }.take(MAX_CAUSE_DEPTH)

/** Mensagem de certificado se a falha de TLS está na cadeia de causas; o texto da causa nunca entra nela. */
private fun networkMessage(cause: Throwable): String =
    if (causeChain(cause).any(::isCertificateFailure)) CERTIFICATE_MESSAGE else NETWORK_MESSAGE

/**
 * A causa de uma `Network` sem a mensagem original (que pode ter URL, token ou termo buscado): `SSLHandshakeException`
 * vazia se a cadeia tem falha de certificado, para a mensagem de certificado sobreviver; senão, [plain] com o nome da
 * classe da causa original.
 */
internal fun sanitizedNetworkCause(
    original: Throwable?,
    plain: (className: String?) -> Throwable,
): Throwable =
    if (original != null && causeChain(original).any(::isCertificateFailure)) {
        SSLHandshakeException(null)
    } else {
        plain(original?.let { it::class.qualifiedName })
    }

private fun isCertificateFailure(e: Throwable): Boolean =
    e is SSLHandshakeException ||
        e is SSLPeerUnverifiedException ||
        e is CertificateException ||
        e is CertPathValidatorException

data class FieldError(
    val field: String,
    val code: String,
    val message: String,
)

/** O `amount` é copiado do problema, sem reformatar. */
data class ApprovalLimit(
    val key: String,
    val amount: String,
)

/** Erro tipado das chamadas do `core`; `userMessage` é sempre texto pronto para o usuário. */
sealed class ApiError(
    val userMessage: String,
    cause: Throwable? = null,
) : Exception(userMessage, cause) {
    /**
     * O problema RFC 9457. [extensions] guarda os campos do corpo que não são do RFC nem os já tipados; só o `core` o
     * lê (ADR 0008), e ele não aparece em `toString` nem em log.
     */
    class Problem(
        val status: Int,
        val code: String?,
        val detail: String?,
        val fieldErrors: List<FieldError>,
        internal val extensions: JsonObject = JsonObject(emptyMap()),
    ) : ApiError(ErrorCatalog.userMessage(status, code, detail))

    class ApprovalRequired(
        val action: String,
        val permission: String,
        val resourceRef: String,
        val limit: ApprovalLimit?,
        val detail: String?,
    ) : ApiError("Esta ação precisa da aprovação de um superior.")

    class PreconditionFailed(
        val detail: String?,
    ) : ApiError("Alguém alterou este registro. Recarregue e tente de novo.")

    data object PasswordChangeRequired : ApiError("Troque a senha para continuar.")

    class SessionEnded(
        val code: String?,
    ) : ApiError("Sua sessão foi encerrada. Entre novamente.")

    class Network(
        cause: Throwable,
    ) : ApiError(networkMessage(cause), cause)

    class IncompatibleResponse(
        cause: Throwable,
    ) : ApiError("O servidor respondeu num formato que esta versão do app não reconhece. Atualize o app.", cause)

    class Unexpected(
        val status: Int,
    ) : ApiError("O servidor respondeu com um erro inesperado (HTTP $status).")
}
