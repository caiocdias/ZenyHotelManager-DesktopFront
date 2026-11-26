package com.zeny.desktop.seed.data

/**
 * Os dois hóspedes do cuidado com o cadastro, com o rótulo da linha do relatório. Fica fora do `SeedReport.kt`: os
 * roteiros leem o `enum SeedItem` daquele arquivo por texto.
 */
enum class CareGuestKind(
    val label: String,
) {
    TO_ANONYMIZE("hóspede para anonimizar"),
    RESTRICTED("hóspede na lista de restrição"),
}
