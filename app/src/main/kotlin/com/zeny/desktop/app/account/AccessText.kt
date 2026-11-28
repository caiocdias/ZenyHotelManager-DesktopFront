package com.zeny.desktop.app.account

import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.sdk.model.SessionResponse
import java.time.ZoneId

/** Os textos comuns de sessão e de data das telas de acesso ("Minhas sessões" e as sessões de um usuário). */
object AccessText {
    const val THIS_SESSION = "Esta sessão"
    const val NO_DATE = "—"
    private const val UNNAMED_DEVICE = "Dispositivo sem nome"

    /** O nome do dispositivo que o servidor guardou; em branco, "Dispositivo sem nome". */
    fun sessionDeviceLabel(session: SessionResponse): String =
        session.deviceName.takeIf { it.isNotBlank() } ?: UNNAMED_DEVICE

    /** "dd/MM/aaaa HH:mm" no fuso do hotel; sem o fuso (ou com a data ilegível), "—". */
    fun dateTime(
        iso: String,
        zone: ZoneId?,
    ): String = ReceptionText.instant(iso, zone) ?: NO_DATE
}
