package com.zeny.desktop.seed.guestcare

import com.zeny.desktop.seed.data.CareGuestSpec

/** O que o seed do cuidado com o cadastro precisa do servidor: hóspedes, lista de restrição e anexos. */
interface GuestCareGateway {
    /** O id do hóspede com este CPF, ou `null` (também depois de anonimizado: o CPF sai do perfil). */
    suspend fun guestId(cpf: String): String?

    suspend fun createGuest(spec: CareGuestSpec): String

    suspend fun isRestricted(guestId: String): Boolean

    suspend fun restrict(
        guestId: String,
        reason: String,
    )

    suspend fun attachmentCount(guestId: String): Int

    suspend fun attach(
        guestId: String,
        purpose: String,
        extension: String,
        bytes: ByteArray,
    )
}
