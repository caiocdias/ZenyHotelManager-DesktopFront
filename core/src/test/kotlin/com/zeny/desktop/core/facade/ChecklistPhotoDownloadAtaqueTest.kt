package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.json
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals

private const val PHOTO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"

/**
 * Ataque do testador de etapa (E03) ao download da foto do checklist. A finalidade `checklists.photo` **não é
 * sensível** (`ChecklistsFilePurposes.kt:30` do servidor fixado), e para anexo não sensível o servidor emite a URL
 * direta ao armazenamento (`FilesController.downloadUrl` → `DownloadUrl.Direct`, "Anexo comum: URL direta ao
 * armazenamento"), não a `…/files/{id}/content?token=…` dos anexos sensíveis de hóspede. A verificação ao vivo
 * (`LiveChecklistCheck.completedExecutionPhotoDownloadsAndShows`) mostrou a foto da concluída sem download.
 */
class ChecklistPhotoDownloadAtaqueTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private fun core(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): ZenyCore =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine { request ->
                requests += request
                handler(request)
            },
        )

    @Test
    fun photoOfANonSensitivePurposeDownloadsFromTheDirectStorageUrl() =
        runTest {
            val direct = "http://armazenamento.teste/zeny-files/$PHOTO?X-Amz-Expires=300&X-Amz-Signature=assinatura"
            val signed = """{"expiresAt":"2026-11-27T10:05:00Z","url":"$direct"}"""
            val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
            core { request ->
                if (request.url.encodedPath.endsWith("/download-url")) {
                    json(signed)
                } else {
                    respond(png, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png"))
                }
            }.use { core ->
                assertContentEquals(png, core.checklists.downloadPhoto(PHOTO), "a foto da URL direta não baixou")
            }
        }
}
