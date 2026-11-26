package com.zeny.desktop.seed.guestcare

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.data.CareGuestKind
import com.zeny.desktop.seed.data.CareGuestSpec
import com.zeny.desktop.seed.data.GuestCareCatalog
import com.zeny.desktop.seed.data.GuestCareSpec
import com.zeny.desktop.seed.data.SeedItem
import com.zeny.desktop.seed.data.SeedReport
import kotlinx.coroutines.CancellationException

/**
 * Semeia o cuidado com o cadastro: o hóspede para anonimizar, o da lista de restrição e o anexo deste. Cada item é
 * conferido antes de ser criado, e o que a demo mudou fica como está: o seed só restringe o perfil que acabou de
 * criar (restrição retirada pela demo não volta), e o hóspede anonimizado, sem CPF, é criado de novo. O anexo
 * recusado (sem permissão, por exemplo) vira aviso e o seed segue.
 */
class GuestCareSeeder(
    private val gateway: GuestCareGateway,
    private val report: SeedReport,
    private val png: () -> ByteArray = GuestCareCatalog::idDocumentPng,
) {
    suspend fun seed(spec: GuestCareSpec) {
        val toAnonymize = findOrCreate(spec.toAnonymize)
        report.careGuest(CareGuestKind.TO_ANONYMIZE, toAnonymize.created)

        val restricted = findOrCreate(spec.restricted)
        if (restricted.created) gateway.restrict(restricted.id, spec.restrictionReason)
        report.careGuest(CareGuestKind.RESTRICTED, restricted.created)

        attachOnce(restricted.id, spec.attachmentPurpose)
    }

    private class Found(
        val id: String,
        val created: Boolean,
    )

    private suspend fun findOrCreate(spec: CareGuestSpec): Found {
        val existing = gateway.guestId(spec.cpf)
        if (existing != null) {
            report.kept(SeedItem.GUEST)
            return Found(existing, created = false)
        }
        return Found(gateway.createGuest(spec), created = true).also { report.created(SeedItem.GUEST) }
    }

    private suspend fun attachOnce(
        guestId: String,
        purpose: String,
    ) {
        when (hasAttachment(guestId)) {
            true -> report.attachment(created = false)
            false -> generateImage()?.let { upload(guestId, purpose, it) }
            null -> Unit
        }
    }

    /** `null` quando a listagem é recusada (sem `guests.attachments.read`, por exemplo): vira aviso e o seed segue. */
    @Suppress("SwallowedException") // a recusa do servidor vira um aviso de texto fixo, sem o `detail`
    private suspend fun hasAttachment(guestId: String): Boolean? =
        try {
            gateway.attachmentCount(guestId) > 0
        } catch (e: ApiError) {
            report.warn("o anexo do hóspede restrito não foi conferido (sem permissão ou listagem recusada).")
            null
        }

    @Suppress("SwallowedException") // a recusa do servidor vira um aviso de texto fixo, sem o `detail`
    private suspend fun upload(
        guestId: String,
        purpose: String,
        image: ByteArray,
    ) {
        try {
            gateway.attach(guestId, purpose, GuestCareCatalog.ATTACHMENT_EXTENSION, image)
            report.attachment(created = true)
        } catch (e: ApiError) {
            report.warn("o anexo do hóspede restrito não foi enviado (sem permissão ou envio recusado).")
        }
    }

    /**
     * Um JRE sem fontes ou gráficos falha no AWT com `Exception` (`HeadlessException`), `LinkageError`
     * (`NoClassDefFoundError`, `UnsatisfiedLinkError`, `ExceptionInInitializerError`) ou `AWTError`: vira aviso.
     * Cancelamento, interrupção e erro fatal da JVM (`OutOfMemoryError`, `StackOverflowError`) saem do seed.
     */
    @Suppress("TooGenericExceptionCaught", "SwallowedException") // aviso de texto fixo
    private fun generateImage(): ByteArray? =
        try {
            png()
        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            imageWarning()
        } catch (e: LinkageError) {
            imageWarning()
        } catch (e: java.awt.AWTError) {
            imageWarning()
        }

    private fun imageWarning(): ByteArray? {
        report.warn("o anexo do hóspede restrito não foi gerado nesta máquina.")
        return null
    }
}
