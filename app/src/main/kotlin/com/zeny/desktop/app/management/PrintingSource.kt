package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.IssuedAgentToken
import com.zeny.desktop.core.facade.PrintAgent
import com.zeny.desktop.core.facade.PrintJobPage
import com.zeny.desktop.core.facade.PrintJobStatus
import com.zeny.desktop.core.facade.Printer
import com.zeny.desktop.core.facade.PrinterKind
import com.zeny.desktop.core.facade.RegistryVersion
import java.time.ZoneId

/** A permissão de gerir os agentes de impressão (e, com ela, criar, alterar e desativar impressoras). */
internal const val PRINTING_AGENTS_MANAGE = "printing.agents.manage"

/** A permissão de listar e consultar impressoras e a fila de impressão. */
internal const val PRINTING_JOBS_READ = "printing.jobs.read"

/**
 * O que a seção "Impressão" da "Gestão" usa do servidor: os agentes (`printing.agents.manage`), as impressoras e a
 * fila (ler com `printing.jobs.read`; escrever impressoras com `printing.agents.manage`) e o fuso do hotel. Os erros
 * vêm como `ApiError`. O token de [createAgent] e [rotateToken] só existe na resposta: quem o recebe não o guarda além
 * do diálogo.
 */
interface PrintingSource {
    suspend fun agents(): List<PrintAgent>

    suspend fun createAgent(name: String): IssuedAgentToken

    suspend fun rotateToken(id: String): IssuedAgentToken

    suspend fun deactivateAgent(id: String): PrintAgent

    suspend fun printers(): List<Printer>

    suspend fun printer(id: String): RegistryVersion<Printer>

    suspend fun createPrinter(
        name: String,
        kind: PrinterKind,
        address: String,
        agentId: String,
    ): Printer

    suspend fun updatePrinter(
        id: String,
        name: String,
        address: String,
        agentId: String,
        ifMatch: String,
    ): RegistryVersion<Printer>

    suspend fun deactivatePrinter(id: String): Printer

    suspend fun jobs(
        status: PrintJobStatus?,
        printerId: String?,
        cursor: String?,
    ): PrintJobPage

    suspend fun hotelZone(): ZoneId?
}
