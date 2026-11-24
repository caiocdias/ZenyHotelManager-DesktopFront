@file:OptIn(RawSdkAccess::class, ExperimentalUuidApi::class)

package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.RawSdkAccess
import com.zeny.desktop.sdk.model.AttachGuestFileRequest
import com.zeny.desktop.sdk.model.CreateGuestRequest
import com.zeny.desktop.sdk.model.GuestDocumentRequest
import com.zeny.desktop.sdk.model.GuestDocumentSearchRequest
import com.zeny.desktop.sdk.model.GuestProfileRequest
import com.zeny.desktop.sdk.model.RestrictGuestRequest
import com.zeny.desktop.seed.data.CareGuestSpec
import com.zeny.desktop.seed.guestcare.GuestCareGateway
import de.quati.kotlin.util.Option
import de.quati.ogen.client.ktor.FileUpload
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

private val CONTENT_TYPES = mapOf("png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg")

/**
 * Hóspedes, lista de restrição e anexos do cuidado com o cadastro sobre o `sdk`. O `detail` do servidor pode ecoar
 * dado do hóspede: toda recusa sobe só com o status e o código. O arquivo vai como `anexo.<extensão>` e com um
 * `clientFileId` UUIDv7 novo a cada envio.
 */
class SdkGuestCareGateway(
    private val seed: SeedCore,
) : GuestCareGateway {
    private val executor get() = seed.executor
    private val guestsApi get() = seed.apis.guests
    private val filesApi get() = seed.apis.files

    override suspend fun guestId(cpf: String): String? {
        val request = GuestDocumentSearchRequest(number = cpf, type = GuestDocumentSearchRequest.Type.CPF)
        return redactingServerDetail {
            executor
                .execute { guestsApi.searchGuestsByDocument(request, it.headers) }
                .value.items
                .firstOrNull()
                ?.id
                ?.toString()
        }
    }

    override suspend fun createGuest(spec: CareGuestSpec): String {
        val request =
            CreateGuestRequest(
                documents =
                    Option.Some(listOf(GuestDocumentRequest(number = spec.cpf, type = GuestDocumentRequest.Type.CPF))),
                profile =
                    GuestProfileRequest(
                        birthDate = Option.Some(spec.birthDate.toString()),
                        fullName = spec.fullName,
                        nationality = Option.Some(spec.nationality),
                        residenceCountry = Option.Some(spec.nationality),
                        vip = Option.Some(false),
                    ),
            )
        return redactingServerDetail {
            executor
                .execute { guestsApi.createGuest(request, it.headers) }
                .value.id
                .toString()
        }
    }

    override suspend fun isRestricted(guestId: String): Boolean =
        redactingServerDetail {
            val guest = executor.execute { guestsApi.getGuest(Uuid.parse(guestId), it.headers) }.value
            (guest.restriction as? Option.Some)?.value != null
        }

    override suspend fun restrict(
        guestId: String,
        reason: String,
    ) {
        redactingServerDetail {
            executor.execute { guestsApi.restrictGuest(Uuid.parse(guestId), RestrictGuestRequest(reason), it.headers) }
        }
    }

    override suspend fun attachmentCount(guestId: String): Int =
        redactingServerDetail {
            executor
                .execute { guestsApi.listGuestAttachments(Uuid.parse(guestId), it.headers) }
                .value.items.size
        }

    override suspend fun attach(
        guestId: String,
        purpose: String,
        extension: String,
        bytes: ByteArray,
    ) {
        val file = FileUpload("anexo.$extension", bytes, CONTENT_TYPES.getValue(extension))
        val clientFileId = Uuid.generateV7().toString()
        redactingServerDetail {
            val uploaded = executor.execute { filesApi.uploadFile(clientFileId, file, purpose, it.headers) }.value
            executor.execute {
                guestsApi.attachGuestFile(Uuid.parse(guestId), AttachGuestFileRequest(uploaded.id), it.headers)
            }
        }
    }
}
