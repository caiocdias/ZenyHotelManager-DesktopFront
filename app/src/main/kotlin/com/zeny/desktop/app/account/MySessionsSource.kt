package com.zeny.desktop.app.account

import com.zeny.desktop.sdk.model.SessionResponse
import java.time.ZoneId

/** A porta de "Minhas sessões": as sessões da pessoa logada, a revogação de uma delas e o fuso do hotel das datas. */
interface MySessionsSource {
    suspend fun mySessions(): List<SessionResponse>

    suspend fun revokeMySession(sessionId: String)

    /** O fuso do hotel; `null` quando o servidor não o manda (as datas aparecem como "—", nunca no fuso da JVM). */
    suspend fun hotelZone(): ZoneId?
}
