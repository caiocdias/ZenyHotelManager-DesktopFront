package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.types.ExtensibleEnumLabels
import com.zeny.desktop.sdk.model.AuditEntryResponse

/** O rótulo pt-BR das ações que o servidor grava (`<módulo>.<entidade>.<verbo>`). */
private val ACTION_LABELS =
    mapOf(
        "iam.approval.grant" to "Aprovação concedida",
        "iam.session.login" to "Entrada no sistema",
        "iam.session.logout" to "Saída do sistema",
        "iam.session.refresh" to "Sessão renovada",
        "iam.session.revoke" to "Sessão encerrada",
        "iam.session.revoke-as-administrator" to "Sessão encerrada por administrador",
        "iam.user.change-password" to "Senha trocada",
        "iam.user.create-initial-admin" to "Administrador inicial criado",
        "iam.user.create" to "Usuário criado",
        "iam.user.rename" to "Usuário renomeado",
        "iam.user.set-roles" to "Perfis do usuário alterados",
        "iam.user.reset-password" to "Senha redefinida",
        "iam.user.reset-pin" to "PIN redefinido",
        "iam.user.deactivate" to "Usuário desativado",
        "iam.user.reactivate" to "Usuário reativado",
        "iam.role.create" to "Perfil criado",
        "iam.role.update" to "Perfil alterado",
        "iam.role.duplicate" to "Perfil duplicado",
        "iam.role.deactivate" to "Perfil desativado",
        "iam.role.reactivate" to "Perfil reativado",
        "fnrh.settings.update" to "Configuração da FNRH alterada",
        "fnrh.settings.clear-credentials" to "Credenciais da FNRH apagadas",
        "fnrh.requester.set" to "CPF solicitante da FNRH definido",
        "fnrh.requester.deactivate" to "CPF solicitante da FNRH desativado",
        "fnrh.domains.refresh" to "Domínios da FNRH atualizados",
        "fnrh.submission.send" to "FNRH enviada",
        "fnrh.submission.retry" to "Envio da FNRH repetido",
        "fnrh.submission.dismiss" to "Envio da FNRH dispensado",
        "hotel.hotel.initialize" to "Hotel configurado",
        "hotel.hotel.update" to "Dados do hotel alterados",
        "hotel.policy.update" to "Políticas do hotel alteradas",
        "hotel.tax-settings.update" to "Taxas do hotel alteradas",
        "hotel.operational-settings.update" to "Parâmetros do hotel alterados",
        "hotel.business-date.advance" to "Dia operacional avançado",
        "guests.guest.create" to "Hóspede criado",
        "guests.guest.update" to "Hóspede alterado",
        "guests.guest.record-sensitive-data" to "Dado sensível do hóspede registrado",
        "guests.guest.restrict" to "Hóspede restringido",
        "guests.guest.lift-restriction" to "Restrição do hóspede retirada",
        "guests.guest.merge" to "Hóspedes unificados",
        "guests.guest.export" to "Dados do hóspede exportados",
        "guests.guest.anonymize" to "Hóspede anonimizado",
        "guests.guest-consent.grant" to "Consentimento concedido",
        "guests.guest-consent.revoke" to "Consentimento revogado",
        "guests.guest-attachment.attach" to "Anexo do hóspede adicionado",
        "guests.guest-attachment.remove" to "Anexo do hóspede removido",
        "guests.guest-document.add" to "Documento do hóspede adicionado",
        "guests.guest-document.remove" to "Documento do hóspede removido",
        "guests.guest-document.reveal" to "Revelação de documento",
        "guests.documents.reveal" to "Revelação de documento",
        "guests.sensitive-data-purge.simulate" to "Simulação do expurgo de dados sensíveis",
        "guests.company.create" to "Empresa criada",
        "guests.company.update" to "Empresa alterada",
        "guests.company.deactivate" to "Empresa desativada",
        "guests.company.reactivate" to "Empresa reativada",
        "frontdesk.stay.check-in" to "Check-in",
        "frontdesk.stay.undo-check-in" to "Check-in desfeito",
        "frontdesk.stay.walk-in" to "Check-in sem reserva",
        "frontdesk.stay.check-out" to "Check-out",
        "frontdesk.stay.room-move" to "Troca de UH",
    )

/** Os tipos de entidade que o filtro "Recurso" oferece, com o rótulo pt-BR. */
private val ENTITY_LABELS =
    linkedMapOf(
        "iam.user" to "Usuário",
        "iam.role" to "Perfil de acesso",
        "iam.approval" to "Aprovação",
        "iam.session" to "Sessão de usuário",
        "hotel.business-day" to "Dia operacional",
        "hotel.hotel" to "Hotel",
        "hotel.policy" to "Políticas do hotel",
        "hotel.tax-settings" to "Taxas do hotel",
        "hotel.operational-settings" to "Parâmetros do hotel",
        "fnrh.settings" to "Configuração da FNRH",
        "fnrh.submission" to "Envio à FNRH",
        "fnrh.requester" to "CPF solicitante da FNRH",
        "fnrh.domains" to "Domínios da FNRH",
        "guests.guest" to "Hóspede",
        "guests.guest-document" to "Documento do hóspede",
        "guests.guest-consent" to "Consentimento",
        "guests.guest-attachment" to "Anexo do hóspede",
        "guests.company" to "Empresa",
        "reservations.reservation" to "Reserva",
        "reservations.booking" to "Pedido de reserva",
        "reservations.room-block" to "Bloqueio de UH",
        "rooms.room" to "UH",
        "rooms.room-type" to "Tipo de UH",
        "rates.rate-plan" to "Plano tarifário",
        "billing.folio" to "Conta",
        "billing.posting" to "Lançamento",
        "billing.payment" to "Pagamento",
        "billing.cash-point" to "Caixa",
        "billing.cashier-shift" to "Turno de caixa",
        "housekeeping.lost-found-item" to "Achado ou perdido",
        "maintenance.work-order" to "Ordem de serviço",
        "files.file" to "Arquivo",
    )

private val ENTITY_TYPE_LABELS = ExtensibleEnumLabels(ENTITY_LABELS)

/** Os textos da seção "Auditoria". Código desconhecido do servidor aparece como "Outro (VALOR)" ou "Outra ação". */
object AuditText {
    const val SECTION_AUDIT = "Auditoria"
    const val UNAVAILABLE = "Auditoria indisponível nesta conexão."
    const val EMPTY_PAGE = "Nenhuma entrada do sistema nesta página; carregue mais."
    const val EMPTY = "Nenhuma entrada na trilha para este filtro."
    const val FROM = "De (dd/mm/aaaa)"
    const val TO = "Até (dd/mm/aaaa)"
    const val ACTOR = "Quem agiu"
    const val RESOURCE = "Recurso"
    const val RESOURCE_ID = "Id do recurso"
    const val ALL_ACTORS = "Todos"
    const val SYSTEM = "Sistema"
    const val ALL_RESOURCES = "Todos"
    const val SEARCH = "Buscar"
    const val LOAD_MORE = "Carregar mais"
    const val DETAIL_TITLE = "Entrada da trilha"
    const val CLOSE = "Fechar"
    const val BEFORE = "Antes"
    const val AFTER = "Depois"
    const val NO_VALUES = "Sem valores."
    const val REMOVED_USER = "Usuário removido"
    const val UNKNOWN_USER = "Usuário (nome indisponível)"
    const val INVALID_DATE = "Data inválida. Use dd/mm/aaaa."
    const val END_BEFORE_START = "A data final é anterior à inicial."
    const val ID_NEEDS_TYPE = "Escolha o tipo do recurso para filtrar pelo id."
    const val NO_RESOURCE = "—"

    val entityTypes: List<String> = ENTITY_LABELS.keys.toList()

    /** A ação em pt-BR; a desconhecida leva o módulo e o código: "Hóspedes · Outra ação (guests.x.y)". */
    fun action(code: String): String =
        ACTION_LABELS[code] ?: "${moduleLabel(code.substringBefore('.'))} · Outra ação ($code)"

    fun entityType(type: String): String = ENTITY_TYPE_LABELS.label(type)

    /** "Concluída", ou "Recusada" com a mensagem do catálogo do `errorCode` (nunca o código cru). */
    fun result(
        outcome: AuditEntryResponse.Outcome,
        errorCode: String?,
    ): String =
        when (outcome) {
            AuditEntryResponse.Outcome.SUCCEEDED -> {
                "Concluída"
            }

            AuditEntryResponse.Outcome.REJECTED -> {
                if (errorCode.isNullOrBlank()) {
                    "Recusada"
                } else {
                    "Recusada: ${ErrorCatalog.message(errorCode) ?: ErrorCatalog.GENERIC_MESSAGE}"
                }
            }
        }
}
