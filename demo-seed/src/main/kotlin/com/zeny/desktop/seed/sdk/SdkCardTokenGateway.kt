package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.RawSdkAccess
import com.zeny.desktop.core.facade.CardTokenStatuses
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.CardTokenRequest
import com.zeny.desktop.sdk.model.ReservationListItemResponse
import com.zeny.desktop.seed.payments.CardTokenGateway
import com.zeny.desktop.seed.payments.CardTokenInput
import com.zeny.desktop.seed.payments.CardTokenReservation
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

/**
 * Os tokens de cartão de garantia sobre o `sdk` e o `core`: acha a reserva pelo `externalId`, lê os tokens pela
 * fachada (que descarta o titular fora do ativo) e registra com `Idempotency-Key` nova por chamada. Nenhum erro sai
 * com o `detail` do servidor, que pode ecoar o token ou o titular.
 */
@OptIn(RawSdkAccess::class)
class SdkCardTokenGateway(
    private val seed: SeedCore,
) : CardTokenGateway {
    override suspend fun findReservation(externalId: String): CardTokenReservation? {
        val pager =
            CursorPager<ReservationListItemResponse> { cursor, limit ->
                val page =
                    seed.executor
                        .execute {
                            seed.apis.reservations.searchReservations(
                                externalId = externalId,
                                cursor = cursor,
                                limit = limit,
                                block = it.headers,
                            )
                        }.value
                Page(page.items, (page.nextCursor as? Option.Some)?.value)
            }
        return redactingServerDetail {
            var found: CardTokenReservation? = null
            while (found == null && pager.hasMore) {
                found =
                    pager
                        .next()
                        .firstOrNull { (it.externalId as? Option.Some)?.value == externalId }
                        ?.let { CardTokenReservation(it.id.toString(), it.status) }
            }
            found
        }
    }

    override suspend fun hasActiveToken(reservationId: String): Boolean =
        redactingServerDetail {
            seed.core.reservations
                .cardTokens(reservationId)
                .any { it.status == CardTokenStatuses.ACTIVE }
        }

    override suspend fun register(
        reservationId: String,
        card: CardTokenInput,
    ) {
        val request =
            CardTokenRequest(
                brand = card.brand,
                expiryMonth = card.expiryMonth,
                expiryYear = card.expiryYear,
                holderName = card.holderName,
                last4 = card.last4,
                token = card.token,
            )
        redactingServerDetail {
            seed.executor.execute(Intent()) {
                seed.apis.reservations.registerReservationCardToken(
                    Uuid.parse(reservationId),
                    it.requireIdempotencyKey(),
                    request,
                    it.headers,
                )
            }
        }
    }
}
