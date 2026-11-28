package com.zeny.desktop.core.config

import java.net.URI
import java.net.URISyntaxException

/** Por que um endereço digitado ou salvo não serve de [ServerUrl]. */
enum class ServerUrlProblem {
    /** Não é um endereço `http`/`https` com host, porta válida e sem query, fragmento nem usuário. */
    MALFORMED,

    /** `http://` para um host fora da rede local: a senha sairia sem criptografia. */
    PLAIN_HTTP_OUTSIDE_LAN,
}

/**
 * Endereço base do servidor, já validado na estrutura e sem a `/` final. Onde o endereço leva credencial (login e
 * valor inicial), vale também [check]: `http://` só na rede local (`localhost`, `[::1]`, IPv4 de `127.0.0.0/8`,
 * `10.0.0.0/8`, `172.16.0.0/12` e `192.168.0.0/16` e nomes `.local`), com o host classificado pelo texto, sem DNS.
 */
@JvmInline
value class ServerUrl private constructor(
    val value: String,
) {
    companion object {
        private const val NO_PORT = -1
        private val PORT_RANGE = 1..65535
        private const val LOCAL_SUFFIX = ".local"
        private const val IPV6_LOOPBACK = "[::1]"
        private const val IPV4_PARTS = 4
        private const val MAX_OCTET = 255
        private const val MAX_OCTET_DIGITS = 3

        fun parse(raw: String?): ServerUrl? {
            val trimmed = raw?.trim().orEmpty()
            val uri = toUri(trimmed)
            val schemeOk = uri?.scheme?.lowercase() in setOf("http", "https")
            val valid =
                uri != null &&
                    schemeOk &&
                    !uri.host.isNullOrEmpty() &&
                    (uri.port == NO_PORT || uri.port in PORT_RANGE) &&
                    uri.rawQuery == null &&
                    uri.rawFragment == null &&
                    uri.rawUserInfo == null
            return if (valid) ServerUrl(trimmed.trimEnd('/')) else null
        }

        /**
         * O problema de [raw] para levar credencial, ou `null` quando ele serve: [MALFORMED][ServerUrlProblem.MALFORMED]
         * quando [parse] o recusa, e [PLAIN_HTTP_OUTSIDE_LAN][ServerUrlProblem.PLAIN_HTTP_OUTSIDE_LAN] para
         * `http://` fora da rede local.
         */
        fun check(raw: String?): ServerUrlProblem? {
            val url = parse(raw) ?: return ServerUrlProblem.MALFORMED
            val uri = URI(url.value)
            val host = uri.host.lowercase()
            return if (uri.scheme.lowercase() == "http" && !isLocalNetwork(host)) {
                ServerUrlProblem.PLAIN_HTTP_OUTSIDE_LAN
            } else {
                null
            }
        }

        private fun isLocalNetwork(host: String): Boolean =
            host == "localhost" ||
                host == IPV6_LOOPBACK ||
                (host.endsWith(LOCAL_SUFFIX) && host.length > LOCAL_SUFFIX.length) ||
                isPrivateIpv4(host)

        /** IPv4 literal em decimal, sem zero à esquerda (que alguns sistemas leem em octal), numa faixa privada. */
        @Suppress("MagicNumber")
        private fun isPrivateIpv4(host: String): Boolean {
            val parts = host.split('.')
            val octets = parts.mapNotNull(::octet)
            if (parts.size != IPV4_PARTS || octets.size != IPV4_PARTS) return false
            val (a, b) = octets
            return a == 127 || a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168)
        }

        private fun octet(part: String): Int? =
            part
                .takeIf {
                    it.length in 1..MAX_OCTET_DIGITS && it.all { c -> c in '0'..'9' } &&
                        (it.length == 1 || it[0] != '0')
                }?.toInt()
                ?.takeIf { it <= MAX_OCTET }

        private fun toUri(text: String): URI? =
            try {
                URI(text)
            } catch (
                @Suppress("SwallowedException") e: URISyntaxException,
            ) {
                null
            }
    }
}
