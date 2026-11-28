package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.sanitizedNetworkCause
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.BinaryResponse
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.FilesApi
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import kotlin.uuid.Uuid

private const val TOKEN_PARAMETER = "token="
private val DIRECT_SCHEMES = setOf("http", "https")

/**
 * Baixa o conteúdo do arquivo [id] pela URL assinada sem segui-la: tira dela o `token` (decodificado uma vez) e pede o
 * conteúdo ao servidor configurado. URL sem `token`, de outro arquivo ou malformada, e corpo acima de [maxBytes], são
 * `IncompatibleResponse`, sem a URL nem o token na mensagem ou na causa. A falha de rede do conteúdo é `Network` com
 * uma causa que guarda só o nome da classe original: a mensagem do Ktor (num timeout) traz a URL com o token.
 */
internal suspend fun downloadSigned(
    files: FilesApi,
    executor: ApiExecutor,
    id: Uuid,
    maxBytes: Long,
): BinaryResponse {
    val signed = executor.execute { files.getFileDownloadUrl(id, it.headers) }.value
    val token = tokenFor(signed.url, id) ?: throw incompatibleUrl()
    return content(files, executor, id, token, maxBytes)
}

/**
 * Como [downloadSigned], e também pela URL direta ao armazenamento que o servidor emite para a finalidade não
 * sensível (a foto do checklist): http ou https, de qualquer host, sem userinfo. Ela é pedida exatamente como veio (a
 * assinatura cobre o host e a query) pelo [storage], sem o `Authorization` da sessão nem outro cabeçalho do `core` e
 * sem seguir redirecionamento, com o mesmo teto e os mesmos erros. Esquema fora de http/https, userinfo ou URL
 * malformada são `IncompatibleResponse`, sem a URL na mensagem ou na causa.
 */
internal suspend fun downloadSignedOrDirect(
    files: FilesApi,
    executor: ApiExecutor,
    storage: HttpClient,
    id: Uuid,
    maxBytes: Long,
): BinaryResponse {
    val url = executor.execute { files.getFileDownloadUrl(id, it.headers) }.value.url
    val token = tokenFor(url, id)
    return when {
        token != null -> content(files, executor, id, token, maxBytes)
        isDirect(url) -> withoutUrlInFailure { executor.executeBytes(maxBytes) { storage.prepareGet(url) } }
        else -> throw incompatibleUrl()
    }
}

private suspend fun content(
    files: FilesApi,
    executor: ApiExecutor,
    id: Uuid,
    token: String,
    maxBytes: Long,
): BinaryResponse =
    withoutUrlInFailure {
        executor.executeBytes(maxBytes) { files.prepareDownloadFileContent(id, token, null, it.headers) }
    }

/** A URL direta aceitável: absoluta, http ou https, com host e sem userinfo (`usuário:senha@`). */
private fun isDirect(url: String): Boolean {
    val uri =
        try {
            URI(url)
        } catch (_: URISyntaxException) {
            return false
        }
    return uri.scheme?.lowercase() in DIRECT_SCHEMES && uri.rawUserInfo == null && !uri.host.isNullOrEmpty()
}

/** Troca a causa de `Network` por uma que guarda só o nome da classe original, sem a URL assinada. */
@Suppress("SwallowedException") // a troca é proposital: a mensagem e a causa originais trazem o token
private suspend fun <T> withoutUrlInFailure(block: suspend () -> T): T =
    try {
        block()
    } catch (e: ApiError.Network) {
        throw ApiError.Network(sanitizedNetworkCause(e.cause, ::DownloadFailure))
    }

private fun incompatibleUrl(): ApiError =
    ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("URL de download incompatível")))

/** Causa de `Network` no download do conteúdo: só o nome da classe da falha original, sem a mensagem dela. */
private class DownloadFailure(
    className: String?,
) : Exception(className)

/**
 * O `token` de uma URL `…/files/{id}/content?token=…` do arquivo [id], decodificado uma vez (`+` é literal: o servidor
 * codifica tudo que não é reservado); `null` se a URL é malformada, de outro arquivo ou sem `token`.
 */
private fun tokenFor(
    url: String,
    id: Uuid,
): String? {
    val uri =
        try {
            URI(url)
        } catch (_: URISyntaxException) {
            return null
        }
    val segments = uri.rawPath?.split('/').orEmpty()
    val forThisFile =
        segments.size >= 3 &&
            segments[segments.size - 1] == "content" &&
            segments[segments.size - 3] == "files" &&
            Uuid.parseOrNull(segments[segments.size - 2]) == id
    val raw =
        uri.rawQuery
            ?.split('&')
            ?.firstOrNull { it.startsWith(TOKEN_PARAMETER) }
            ?.removePrefix(TOKEN_PARAMETER)
    return if (forThisFile && !raw.isNullOrEmpty()) decodeOnce(raw) else null
}

private fun decodeOnce(raw: String): String? =
    try {
        URLDecoder.decode(raw.replace("+", "%2B"), Charsets.UTF_8).takeIf { it.isNotEmpty() }
    } catch (_: IllegalArgumentException) {
        null
    }
