package com.zeny.desktop.core.error

import java.io.IOException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ApiErrorTest {
    private val network = "Não foi possível falar com o servidor. Confira o endereço e a rede."
    private val certificate =
        "O certificado do servidor não é válido para este endereço ou não é confiável. " +
            "Confira o endereço e a data e a hora deste computador."

    @Test
    fun networkMessageDependsOnTheCause() {
        assertEquals(network, ApiError.Network(IOException("segredo-1")).userMessage)
        val certificateCauses =
            listOf(
                SSLHandshakeException("segredo-2"),
                SSLPeerUnverifiedException("segredo-3"),
                CertificateException("segredo-4"),
                CertPathValidatorException("segredo-5"),
            )
        for (cause in certificateCauses) {
            assertEquals(certificate, ApiError.Network(cause).userMessage, cause::class.simpleName)
            assertEquals(certificate, ApiError.Network(IOException("io", cause)).userMessage, cause::class.simpleName)
            assertEquals(
                certificate,
                ApiError.Network(IOException("io", RuntimeException("meio", cause))).userMessage,
            )
        }
    }

    @Test
    fun causeTextNeverAppearsInTheUserMessage() {
        val error = ApiError.Network(SSLHandshakeException("PKIX path building failed: https://host/x?token=abc"))
        assertFalse(error.userMessage.contains("PKIX"))
        assertFalse(error.userMessage.contains("token"))
        assertEquals(error.userMessage, error.message)
    }
}
