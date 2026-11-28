package com.zeny.desktop.seed.load

import com.zeny.desktop.core.error.ApiError

/**
 * A fase 3 das seções de governança, depois da resolução sem erro: cada item é criado só se ainda não existe pela
 * chave natural. A ordem resolve as dependências, inclusive o ciclo entre o modelo (cuja aplicabilidade cita tipos
 * de limpeza) e o tipo (que se vincula a um modelo): setores, turnos, tipos novos (vinculados já só a um modelo
 * publicado no servidor), modelos (criados e publicados), a mescla dos tipos existentes e o vínculo que faltou, e as
 * faxinas.
 *
 * Só o tipo de limpeza existente é alterado: créditos mesclados (a linha lida nunca sai), o modelo quando o arquivo o
 * define, e todos os outros campos com o valor lido (ADR 0016); no `412`, relê e mescla de novo, uma vez. Nada é
 * desativado nem reativado. A falha de uma escrita sobe como [LoadWriteFailure], com o caminho do item.
 */
internal class HousekeepingWriter(
    private val gateway: LoadGateway,
    private val server: ServerSnapshot,
    private val report: LoadReport,
) {
    private val departmentIds = mutableMapOf<String, String>()
    private val templateIds = mutableMapOf<String, String>()
    private val typeIds = mutableMapOf<String, String>()

    /** Os tipos criados nesta execução sem o modelo do arquivo, que ainda não existia publicado. */
    private val pendingLinks = mutableSetOf<String>()

    suspend fun write(file: LoadFile) {
        file.departments.forEach { at(it.path) { department(it) } }
        file.shifts.forEach { at(it.path) { shift(it) } }
        file.cleaningTypes.forEach { at(it.path) { createIfNew(it) } }
        file.checklistTemplates.forEach { at(it.path) { template(it) } }
        file.cleaningTypes.forEach { at(it.path) { mergeOrLink(it) } }
        file.scheduledCleanings.forEach { at(it.path) { scheduledCleaning(it) } }
    }

    private suspend fun department(d: DepartmentLoad) {
        val found = server.departments(d.name).singleOrNull()
        departmentIds[key(d.name)] =
            if (found != null) {
                found.id.also { report.existed(d.path) }
            } else {
                gateway.createDepartment(d.name).also { report.created(d.path) }
            }
    }

    /** O id do setor [ref] (nome do arquivo, nome ou `key` do servidor), inclusive o criado nesta execução. */
    fun departmentId(ref: String): String = departmentIds[key(ref)] ?: server.departments(ref).single().id

    private suspend fun shift(s: ShiftLoad) {
        val departmentId = departmentId(s.department)
        val found = server.shifts(departmentId, s.name).singleOrNull()
        when {
            found == null -> {
                gateway.createShift(departmentId, s.name, s.start, s.end)
                report.created(s.path)
            }

            found.start != s.start || found.end != s.end -> {
                report.differs(s.path)
            }

            else -> {
                report.existed(s.path)
            }
        }
    }

    private suspend fun createIfNew(c: CleaningTypeLoad) {
        val found = server.cleaningTypes(c.code).singleOrNull()
        if (found != null) {
            typeIds[key(c.code)] = found.id
            return
        }
        val linked = c.checklistTemplate?.let { server.templates(it).singleOrNull()?.takeIf(TemplateFound::published) }
        val write =
            CleaningTypeWrite(
                code = c.code,
                name = c.name,
                defaultPriority = c.defaultPriority,
                requiresInspection = c.requiresInspection,
                linenChangeEveryNights = c.linenChangeEveryNights,
                checklistTemplateId = linked?.id,
                credits = credits(c),
            )
        typeIds[key(c.code)] = gateway.createCleaningType(write)
        if (c.checklistTemplate != null && linked == null) pendingLinks += key(c.code)
        report.created(c.path)
    }

    private suspend fun template(t: ChecklistTemplateLoad) {
        val found = server.templates(t.name).singleOrNull()
        templateIds[key(t.name)] =
            when {
                found == null -> {
                    val draft = gateway.createChecklistTemplate(templateWrite(t))
                    gateway.publishChecklistTemplate(draft.id, draft.etag)
                    report.created(t.path)
                    draft.id
                }

                !found.active -> {
                    found.id.also { report.inactive(t.path) }
                }

                !found.published -> {
                    gateway.publishChecklistTemplate(found.id, gateway.checklistTemplateEtag(found.id))
                    found.id.also { report.published(t.path) }
                }

                else -> {
                    found.id.also { if (found.context == t.context) report.existed(t.path) else report.differs(t.path) }
                }
            }
    }

    private fun templateWrite(t: ChecklistTemplateLoad) =
        TemplateWrite(
            name = t.name,
            context = t.context,
            applicability =
                t.applicability.map { rule ->
                    ApplicabilityWrite(
                        roomTypeIds = rule.roomTypes.map { server.roomTypes(it).single().id },
                        cleaningTypeIds = rule.cleaningTypes.map(::typeId),
                        areaIds = rule.areas.map { server.areas(it).single().id },
                    )
                },
            sections = t.sections,
        )

    /** O tipo existente é mesclado e relatado; o criado agora sem o modelo só recebe o vínculo (já relatado). */
    private suspend fun mergeOrLink(c: CleaningTypeLoad) {
        val created = server.cleaningTypes(c.code).isEmpty()
        if (created && key(c.code) !in pendingLinks) return
        val id = typeIds.getValue(key(c.code))
        val templateId = c.checklistTemplate?.let { templateIds[key(it)] ?: server.templates(it).single().id }
        val wanted = credits(c)
        val read = gateway.cleaningType(id)
        val changed = gateway.putMerged(id, read, wanted, templateId)
        if (created) return
        val ignored = ignoredFields(c, read.type)
        when {
            changed -> report.updated(c.path, !read.type.active, ignored)
            ignored.isNotEmpty() -> report.differs(c.path)
            !read.type.active -> report.inactive(c.path)
            else -> report.existed(c.path)
        }
    }

    private suspend fun scheduledCleaning(s: ScheduledCleaningLoad) {
        val roomId = s.room?.let { server.rooms(it).single().id }
        val areaId = s.area?.let { server.areas(it).single().id }
        val cleaningTypeId = typeId(s.cleaningType)
        val existing = server.schedules(roomId, areaId, cleaningTypeId)
        val active = existing.firstOrNull { it.active }
        when {
            existing.isEmpty() -> {
                gateway.createScheduledCleaning(
                    ScheduledCleaningWrite(roomId, areaId, cleaningTypeId, s.frequencyDays, s.lastDoneOn),
                )
                report.created(s.path)
            }

            active == null -> {
                report.inactive(s.path, feminine = true)
            }

            active.frequencyDays != s.frequencyDays -> {
                report.differs(s.path)
            }

            else -> {
                report.existed(s.path)
            }
        }
    }

    private fun credits(c: CleaningTypeLoad) =
        c.credits.map { CreditFound(server.roomTypes(it.roomType).single().id, it.credits) }

    private fun typeId(code: String) = typeIds[key(code)] ?: server.cleaningTypes(code).single().id
}

private fun key(naturalKey: String) = LoadRules.normalized(naturalKey)

/**
 * O `PUT` da mescla, se ela muda algo; no `412`, relê e mescla de novo sobre a leitura nova, uma vez só. Devolve se
 * algum `PUT` gravou: a releitura que já traz os valores do arquivo não grava nada.
 */
private suspend fun LoadGateway.putMerged(
    id: String,
    read: CleaningTypeRead,
    wanted: List<CreditFound>,
    templateId: String?,
): Boolean {
    val body = read.type.merged(wanted, templateId)
    if (body == read.type.asWrite()) return false
    return try {
        updateCleaningType(id, read.etag, body)
        true
    } catch (
        @Suppress("SwallowedException") e: ApiError.PreconditionFailed,
    ) {
        val again = cleaningType(id)
        val merged = again.type.merged(wanted, templateId)
        (merged != again.type.asWrite()).also { if (it) updateCleaningType(id, again.etag, merged) }
    }
}

/** Os campos que o arquivo define e que divergem do lido: vão com o valor lido, e o relatório os cita. */
private fun ignoredFields(
    c: CleaningTypeLoad,
    read: CleaningTypeFound,
): List<String> =
    listOfNotNull(
        "name".takeIf { c.name != read.name },
        "defaultPriority".takeIf { c.defaultPriority != read.defaultPriority },
        "requiresInspection".takeIf { c.requiresInspection != read.requiresInspection },
        "linenChangeEveryNights".takeIf {
            c.linenChangeEveryNights != null && c.linenChangeEveryNights != read.linenChangeEveryNights
        },
    )

private fun CleaningTypeFound.asWrite() =
    CleaningTypeWrite(
        code,
        name,
        defaultPriority,
        requiresInspection,
        linenChangeEveryNights,
        checklistTemplateId,
        credits,
    )

/** Os créditos lidos, na ordem lida, com o valor do arquivo onde ele define o tipo de UH, mais os novos no fim. */
private fun CleaningTypeFound.merged(
    wanted: List<CreditFound>,
    templateId: String?,
): CleaningTypeWrite {
    val fromFile = wanted.associateBy { it.roomTypeId }
    val read = credits.map { it.roomTypeId }.toSet()
    val credits = credits.map { fromFile[it.roomTypeId] ?: it } + wanted.filter { it.roomTypeId !in read }
    return asWrite().copy(credits = credits, checklistTemplateId = templateId ?: checklistTemplateId)
}
