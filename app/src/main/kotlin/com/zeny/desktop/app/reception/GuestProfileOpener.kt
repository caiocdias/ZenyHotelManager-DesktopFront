package com.zeny.desktop.app.reception

import androidx.compose.runtime.Composable

/**
 * Abre o perfil completo de um hóspede por cima do seletor da recepção. O pacote da recepção não conhece o perfil:
 * a casca monta a implementação e a entrega por parâmetro (ADR 0013), só com a fonte de hóspedes e
 * `guests.profiles.read`. [Show] desenha o diálogo enquanto o seletor o mantém na composição; [onClose] fecha e
 * [onClosedAfterSave] avisa, ao fechar, que o perfil mudou.
 */
fun interface GuestProfileOpener {
    @Composable
    fun Show(
        guestId: String,
        onClosedAfterSave: () -> Unit,
        onClose: () -> Unit,
    )
}
