package com.zeny.desktop.seed.payments

/** A reserva do token de demonstração; `status` é o valor cru (`CONFIRMED` ou outro). */
data class CardTokenReservation(
    val id: String,
    val status: String,
)

/** O token de cartão a registrar. O `toString()` não mostra o titular nem o token do provedor. */
data class CardTokenInput(
    val brand: String,
    val last4: String,
    val expiryMonth: Int,
    val expiryYear: Int,
    val holderName: String,
    val token: String,
) {
    override fun toString(): String =
        "CardTokenInput(brand=$brand, last4=$last4, expiryMonth=$expiryMonth, expiryYear=$expiryYear, " +
            "holderName=***, token=***)"
}

/** Porta dos tokens de cartão de garantia do seed; a recusa do servidor sobe como `ApiError`. */
interface CardTokenGateway {
    /** A reserva semeada pelo `externalId`, ou `null` se não existe. */
    suspend fun findReservation(externalId: String): CardTokenReservation?

    /** Se a reserva já tem algum token `ACTIVE`. */
    suspend fun hasActiveToken(reservationId: String): Boolean

    /** Registra o token com uma `Idempotency-Key` nova por chamada. */
    suspend fun register(
        reservationId: String,
        card: CardTokenInput,
    )
}
