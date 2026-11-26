package com.zeny.desktop.seed.guestcare

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.data.CareGuestSpec

/** O servidor em memória do cuidado com o cadastro: hóspedes por CPF, lista de restrição e anexos. */
class FakeGuestCareGateway : GuestCareGateway {
    val guests = linkedMapOf<String, String>()
    val restricted = linkedSetOf<String>()
    val attachments = linkedMapOf<String, MutableList<ByteArray>>()
    val reasons = mutableMapOf<String, String>()
    var restrictCalls = 0
    var attachCalls = 0
    var attachFailure: ApiError? = null
    var lastPurpose: String? = null
    var lastExtension: String? = null
    private var nextId = 1

    override suspend fun guestId(cpf: String): String? = guests[cpf]

    override suspend fun createGuest(spec: CareGuestSpec): String = "guest-${nextId++}".also { guests[spec.cpf] = it }

    override suspend fun isRestricted(guestId: String): Boolean = guestId in restricted

    override suspend fun restrict(
        guestId: String,
        reason: String,
    ) {
        restrictCalls++
        restricted += guestId
        reasons[guestId] = reason
    }

    override suspend fun attachmentCount(guestId: String): Int = attachments[guestId]?.size ?: 0

    override suspend fun attach(
        guestId: String,
        purpose: String,
        extension: String,
        bytes: ByteArray,
    ) {
        attachCalls++
        attachFailure?.let { throw it }
        lastPurpose = purpose
        lastExtension = extension
        attachments.getOrPut(guestId) { mutableListOf() } += bytes
    }
}
