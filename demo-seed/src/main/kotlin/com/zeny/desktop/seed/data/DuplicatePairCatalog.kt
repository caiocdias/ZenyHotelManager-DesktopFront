package com.zeny.desktop.seed.data

import java.time.LocalDate

/** Hóspede estrangeiro sem CPF, achado pelo passaporte; `country` é o país emissor e a nacionalidade. */
data class PassportGuestSpec(
    val key: String,
    val fullName: String,
    val birthDate: LocalDate,
    val passport: String,
    val country: String,
    val email: String,
)

/**
 * O par de duplicados que a demo mostra e mescla: o mesmo e-mail aponta o par, e os documentos são de tipos
 * diferentes (CPF e passaporte), sem `GUEST_MERGE_DOCUMENT_CONFLICT`. A reserva futura é do absorvido.
 */
data class DuplicatePairSpec(
    val survivor: GuestSpec,
    val absorbed: PassportGuestSpec,
    val reservation: ReservationSpec,
)

/**
 * O par de duplicados da demo, fora do `DemoCatalog.kt`: os roteiros de demonstração leem aquele arquivo por expressão
 * regular (nomes, CPFs e reservas dos G<n>), e o par não pode entrar nessa leitura.
 */
@Suppress("MagicNumber") // catálogo é dado literal da demo: datas e quantidades são o conteúdo
object DuplicatePairCatalog {
    /**
     * O sobrevivente é dedicado ao par, com um CPF nunca semeado antes, para nascer com o e-mail (o seed não escreve
     * em hóspede achado); o absorvido tem o mesmo e-mail e um passaporte. A grafia sem acento é a do cadastro em dobro.
     */
    fun build(d: LocalDate): DuplicatePairSpec {
        val email = "hospede.duplicado@demo.zeny.invalid"
        val birthDate = LocalDate.of(1975, 6, 15)
        return DuplicatePairSpec(
            survivor =
                GuestSpec(
                    key = "D1",
                    fullName = "Hóspede Demonstração Duplicado",
                    birthDate = birthDate,
                    cpf = FictitiousDocuments.cpf("202600201"),
                    companyCnpj = null,
                    email = email,
                ),
            absorbed =
                PassportGuestSpec(
                    key = "D2",
                    fullName = "Hospede Demonstracao Duplicado",
                    birthDate = birthDate,
                    passport = "ZD2026001",
                    country = "PT",
                    email = email,
                ),
            reservation = ReservationSpec("DUP1", "D2", "STD", d.plusDays(10), d.plusDays(12), 1, null, false),
        )
    }
}
