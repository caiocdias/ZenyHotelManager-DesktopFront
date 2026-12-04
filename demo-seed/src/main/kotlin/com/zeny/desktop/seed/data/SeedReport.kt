package com.zeny.desktop.seed.data

enum class SeedItem(
    val label: String,
) {
    HOTEL("hotel"),
    POLICY("políticas"),
    ROOM_TYPE("tipos de UH"),
    AREA("áreas"),
    ROOM("UHs"),
    ROOM_STATUS("status de UH"),
    OUT_OF_ORDER("bloqueios OOO"),
    SEASON("temporadas"),
    RATE_PLAN("planos"),
    PRICES("tabelas de preço"),
    CASH_POINT("pontos de caixa"),
    ROLE("perfis"),
    USER("usuários"),
    COMPANY("empresas"),
    GUEST("hóspedes"),
    RESERVATION("reservas"),
    ROOM_ASSIGNMENT("alocações"),
    CHECK_IN("check-ins"),
    TRACE("recados"),
}

/** O que o seed fez com o token de cartão de demonstração. */
enum class CardTokenResult { CREATED, KEPT, SKIPPED }

/** Relatório do seed: só contagens por tipo de item, nunca dado de hóspede ou empresa (LGPD). */
@Suppress("TooManyFunctions") // uma função por linha do relatório: o registro de cada seeder é o conteúdo
class SeedReport {
    private val created = IntArray(SeedItem.entries.size)
    private val kept = IntArray(SeedItem.entries.size)
    private val warnings = mutableListOf<String>()
    private var serviceChargeLine: String? = null
    private var duplicatePairLine: String? = null
    private val careGuestLines = mutableMapOf<CareGuestKind, String>()
    private var attachmentLine: String? = null
    private var checklistTemplateLine: String? = null
    private val namedTemplateLines = mutableListOf<String>()
    private var staffLine: String? = null
    private var housekeepingTasksLine: String? = null
    private var occurrencesLine: String? = null
    private var paymentProviderLine: String? = null
    private var cardTokenLine: String? = null

    /** Consumos de exemplo lançados e já presentes nas contas. Contados à parte dos `SeedItem`: não são cadastro. */
    var consumptionsCreated = 0
        private set
    var consumptionsKept = 0
        private set

    fun created(item: SeedItem) {
        created[item.ordinal]++
    }

    fun kept(item: SeedItem) {
        kept[item.ordinal]++
    }

    /** Linha da taxa de serviço padrão do hotel: `defined` é `true` se o seed a gravou, `false` se já estava. */
    fun serviceCharge(
        rate: String,
        defined: Boolean,
    ) {
        serviceChargeLine = "taxa de serviço: $rate% (${if (defined) "definida" else "já configurada"})"
    }

    /** Registra um consumo de exemplo: lançado agora (`created`) ou já presente na conta. */
    fun consumption(created: Boolean) {
        if (created) consumptionsCreated++ else consumptionsKept++
    }

    /** Linha do par de duplicados: `created` é `true` se esta execução o completou, `false` se já existia. */
    fun duplicatePair(created: Boolean) {
        duplicatePairLine = "par de duplicados: ${if (created) "criado" else "já existia"}"
    }

    /** Linha de um hóspede do cuidado com o cadastro: `created` é `true` se esta execução o criou. */
    fun careGuest(
        kind: CareGuestKind,
        created: Boolean,
    ) {
        careGuestLines[kind] = "${kind.label}: ${if (created) "criado" else "já existia"}"
    }

    /** Linha do anexo do hóspede restrito: `created` é `true` se esta execução o enviou. */
    fun attachment(created: Boolean) {
        attachmentLine = "anexo de hóspede: ${if (created) "criado" else "já existia"}"
    }

    /**
     * Linha do modelo de checklist: `created` é `true` se esta execução o criou (e publicou); `published`, se esta
     * execução o publicou. Os dois `false`: já existia publicado.
     */
    fun checklistTemplate(
        created: Boolean,
        published: Boolean,
    ) {
        val outcome =
            when {
                created -> "criado e publicado"
                published -> "publicado"
                else -> "já existia"
            }
        checklistTemplateLine = "Modelo de checklist: $outcome"
    }

    /**
     * Linha de um modelo de checklist além do "Vistoria da UH" (os de limpeza e de inspeção), com o [name] dele e o
     * mesmo desfecho de [checklistTemplate]; uma linha por modelo, logo depois da linha do "Vistoria da UH".
     */
    fun checklistTemplateNamed(
        name: String,
        created: Boolean,
        published: Boolean,
    ) {
        val outcome =
            when {
                created -> "criado e publicado"
                published -> "publicado"
                else -> "já existia"
            }
        namedTemplateLines += "Modelo de checklist \"$name\": $outcome"
    }

    /** Linha do pessoal: os turnos e os colaboradores garantidos e as entradas da escala gravadas nesta execução. */
    fun staff(
        shifts: Int,
        employees: Int,
        entries: Int,
    ) {
        staffLine = "Escala: $shifts turnos, $employees colaboradores, $entries entradas"
    }

    /** Linha das tarefas avulsas de governança: as criadas nesta execução e as que já existiam (o `409`). */
    fun housekeepingTasks(
        created: Int,
        kept: Int,
    ) {
        housekeepingTasksLine = "Tarefas de governança: $created avulsas criadas, $kept já existiam"
    }

    /** Linha do achado e do dano da demo: os criados nesta execução e os que já existiam (pela descrição). */
    fun occurrences(
        created: Int,
        kept: Int,
    ) {
        occurrencesLine = "Achados e danos: $created criados, $kept já existiam"
    }

    /** Linha do provedor falso de pagamento; nunca o identificador nem o segredo da credencial. */
    fun paymentProvider(enabled: Boolean) {
        paymentProviderLine =
            if (enabled) "FAKE_PSP ligado (homologação)" else "provedor falso indisponível no servidor: pulado"
    }

    /** Linha do token de cartão de demonstração; nunca o token nem o titular. */
    fun cardToken(result: CardTokenResult) {
        val outcome =
            when (result) {
                CardTokenResult.CREATED -> "criado"
                CardTokenResult.KEPT -> "já existia"
                CardTokenResult.SKIPPED -> "pulado"
            }
        cardTokenLine = "token de cartão de garantia: $outcome"
    }

    /** Aviso que não falha o seed; texto fixo, sem dado de hóspede ou empresa (LGPD). */
    fun warn(message: String) {
        warnings += message
    }

    fun warnings(): List<String> = warnings.toList()

    fun createdCount(item: SeedItem): Int = created[item.ordinal]

    fun keptCount(item: SeedItem): Int = kept[item.ordinal]

    /**
     * A taxa de serviço vem logo depois do hotel (primeiro item), onde o seed a configura; a linha dos consumos
     * fecha os itens, seguida da do par de duplicados, das do cuidado com o cadastro, das dos modelos de checklist, da
     * do pessoal e da das tarefas de governança, e os avisos vêm por último.
     */
    fun lines(): List<String> {
        val consumptions =
            listOf("consumos: $consumptionsCreated criados, $consumptionsKept já existiam")
                .filter { consumptionsCreated + consumptionsKept > 0 }
        val items =
            SeedItem.entries
                .filter { createdCount(it) + keptCount(it) > 0 }
                .map { "${it.label}: ${createdCount(it)} criados, ${keptCount(it)} já existiam" } + consumptions
        val afterHotel = if (createdCount(SeedItem.HOTEL) + keptCount(SeedItem.HOTEL) > 0) 1 else 0
        return items.take(afterHotel) + listOfNotNull(serviceChargeLine) + items.drop(afterHotel) +
            listOfNotNull(duplicatePairLine) + CareGuestKind.entries.mapNotNull { careGuestLines[it] } +
            listOfNotNull(attachmentLine, checklistTemplateLine) + namedTemplateLines +
            listOfNotNull(
                staffLine,
                housekeepingTasksLine,
                occurrencesLine,
                paymentProviderLine,
                cardTokenLine,
            ) +
            warnings.map { "aviso: $it" }
    }

    /** Só rótulos e contagens; nunca o hash de identidade do objeto. */
    override fun toString(): String = "SeedReport(" + lines().joinToString("; ") + ")"
}
