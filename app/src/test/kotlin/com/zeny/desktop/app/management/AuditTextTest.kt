package com.zeny.desktop.app.management

import com.zeny.desktop.sdk.model.AuditEntryResponse.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class AuditTextTest {
    @Test
    fun knownActionHasPortugueseLabel() {
        assertEquals("Revelação de documento", AuditText.action("guests.documents.reveal"))
        assertEquals("Revelação de documento", AuditText.action("guests.guest-document.reveal"))
        assertEquals("Usuário criado", AuditText.action("iam.user.create"))
        assertEquals("Configuração da FNRH alterada", AuditText.action("fnrh.settings.update"))
        assertEquals("Dados do hotel alterados", AuditText.action("hotel.hotel.update"))
    }

    @Test
    fun purgeSimulationActionHasPortugueseLabel() {
        assertEquals(
            "Simulação do expurgo de dados sensíveis",
            AuditText.action("guests.sensitive-data-purge.simulate"),
        )
    }

    @Test
    fun unknownActionFallsBackWithModuleLabel() {
        assertEquals("Hóspedes · Outra ação (guests.thing.explode)", AuditText.action("guests.thing.explode"))
        assertEquals("Outro (xyz) · Outra ação (xyz.a.b)", AuditText.action("xyz.a.b"))
        assertEquals("Outro (semponto) · Outra ação (semponto)", AuditText.action("semponto"))
    }

    @Test
    fun rejectedShowsTheCatalogMessage() {
        assertEquals("Concluída", AuditText.result(Outcome.SUCCEEDED, null))
        assertEquals("Recusada", AuditText.result(Outcome.REJECTED, null))
        assertEquals(
            "Recusada: Esta ação precisa da aprovação de um superior.",
            AuditText.result(Outcome.REJECTED, "APPROVAL_REQUIRED"),
        )
        val unknown = AuditText.result(Outcome.REJECTED, "CODIGO_NOVO_DO_SERVIDOR")
        assertFalse("CODIGO_NOVO" in unknown)
    }

    @Test
    fun entityTypesHaveLabelsAndUnknownIsOther() {
        assertEquals("Usuário", AuditText.entityType("iam.user"))
        assertEquals("Outro (foo.bar)", AuditText.entityType("foo.bar"))
        assertEquals("Configuração da FNRH", AuditText.entityType("fnrh.settings"))
        assertEquals("Envio à FNRH", AuditText.entityType("fnrh.submission"))
        assertEquals("Sessão de usuário", AuditText.entityType("iam.session"))
        assertEquals("Dia operacional", AuditText.entityType("hotel.business-day"))
    }
}
