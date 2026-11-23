package com.zeny.desktop.app.guests

import com.zeny.desktop.design.pdf.OpenFileChooser
import com.zeny.desktop.design.pdf.SaveLocationChooser
import kotlinx.coroutines.CoroutineDispatcher

/**
 * As peças de arquivo da aba Anexos, montadas no `AppRoot` com a janela (ADR 0013): o seletor de abrir ([open]) e o de
 * salvar ([save]) rodam no despachante de UI ([ui], a EDT); a leitura do arquivo escolhido e a escrita do salvo, no de
 * E/S ([io]).
 */
class GuestFileTools(
    val open: OpenFileChooser,
    val save: SaveLocationChooser,
    val io: CoroutineDispatcher,
    val ui: CoroutineDispatcher,
)
