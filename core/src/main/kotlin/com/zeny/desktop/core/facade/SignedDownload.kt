package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.BinaryResponse
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.FilesApi
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import kotlin.uuid.Uuid

private const val TOKEN_PARAMETER = "token="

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
    return withoutUrlInFailure {
        executor.executeBytes(maxBytes) { files.prepareDownloadFileContent(id, token, null, it.headers) }
    }
}

/** Troca a causa de `Network` por uma que guarda só o nome da classe original, sem a URL assinada. */
@Suppress("SwallowedException") // a troca é proposital: a mensagem e a causa originais trazem o token
private suspend fun <T> withoutUrlInFailure(block: suspend () -> T): T =
    try {
        block()
    } catch (e: ApiError.Network) {
        throw ApiError.Network(DownloadFailure(e.cause?.let { it::class.qualifiedName }))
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
