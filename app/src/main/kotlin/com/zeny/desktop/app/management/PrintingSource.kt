package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.IssuedAgentToken
import com.zeny.desktop.core.facade.PrintAgent
import java.time.ZoneId

/** A permissão de gerir os agentes de impressão (e, com ela, criar, alterar e desativar impressoras). */
internal const val PRINTING_AGENTS_MANAGE = "printing.agents.manage"

/** A permissão de listar e consultar impressoras e a fila de impressão. */
internal const val PRINTING_JOBS_READ = "printing.jobs.read"

/**
 * O que a seção "Impressão" da "Gestão" usa do servidor. Hoje, os agentes (`printing.agents.manage`) e o fuso do hotel
 * para o "visto por último"; as impressoras e a fila entram aqui nas abas seguintes. Os erros vêm como `ApiError`. O
 * token de [createAgent] e [rotateToken] só existe na resposta: quem o recebe não o guarda além do diálogo.
 */
interface PrintingSource {
    suspend fun agents(): List<PrintAgent>

    suspend fun createAgent(name: String): IssuedAgentToken

    suspend fun rotateToken(id: String): IssuedAgentToken

    suspend fun deactivateAgent(id: String): PrintAgent

    suspend fun hotelZone(): ZoneId?
}
