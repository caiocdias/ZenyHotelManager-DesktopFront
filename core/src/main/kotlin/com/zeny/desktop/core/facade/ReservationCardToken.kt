package com.zeny.desktop.core.facade

/** As situações do token de cartão no contrato, para a tela comparar sem texto solto. */
object CardTokenStatuses {
    const val ACTIVE = "ACTIVE"
    const val REMOVED = "REMOVED"
    const val PURGED = "PURGED"
}

/**
 * Um token de cartão de garantia da reserva. Não tem campo para o token do provedor, que nunca é lido. O titular só
 * vem no `ACTIVE` e o `toString()` não o mostra. `status` é o texto do contrato (enum extensível).
 */
@Suppress("LongParameterList") // espelha o `CardTokenListItemResponse` do contrato
data class ReservationCardToken(
    val id: String,
    val brand: String,
    val last4: String,
    val expiryMonth: Int,
    val expiryYear: Int,
    val status: String,
    val holderName: String?,
    val createdAt: String,
    val endedAt: String?,
    val purgeAfter: String?,
) {
    override fun toString(): String =
        "ReservationCardToken(id=$id, brand=$brand, last4=$last4, expiryMonth=$expiryMonth, " +
            "expiryYear=$expiryYear, status=$status, holderName=${if (holderName == null) "null" else "***"}, " +
            "createdAt=$createdAt, endedAt=$endedAt, purgeAfter=$purgeAfter)"
}

/** Mesmo que o servidor mande o titular num token que não é `ACTIVE`, ele é descartado. */
internal fun ReservationCardToken.onlyActiveHolder(): ReservationCardToken =
    if (status == CardTokenStatuses.ACTIVE) this else copy(holderName = null)
