package com.zeny.desktop.seed.load

private const val HOUSEKEEPING = "HOUSEKEEPING"

private fun same(
    a: String,
    b: String,
) = LoadRules.normalized(a) == LoadRules.normalized(b)

/**
 * O que a fase 2 leu do servidor (ativos e inativos), com as buscas pela chave natural sem diferenciar maiúsculas. A
 * busca devolve todas as correspondências: mais de uma é ambiguidade, que a resolução recusa.
 */
internal class ServerSnapshot(
    private val read: ServerReads,
) {
    private val roomTypes get() = read.roomTypes
    private val rooms get() = read.rooms
    private val areas get() = read.areas
    private val departments get() = read.departments
    private val shifts get() = read.shifts
    private val templates get() = read.templates
    private val cleaningTypes get() = read.cleaningTypes
    private val schedules get() = read.schedules

    fun roomTypes(code: String) = roomTypes.filter { same(it.code, code) }

    fun rooms(number: String) = rooms.filter { same(it.number, number) }

    fun areas(name: String) = areas.filter { same(it.name, name) }

    /** Pelo nome ou pela `key` de um dos seis pré-carregados. */
    fun departments(ref: String) =
        departments.filter {
            same(it.name, ref) ||
                it.key?.let { key -> same(key, ref) } == true
        }

    fun shifts(
        departmentId: String,
        name: String,
    ) = shifts.filter { it.departmentId == departmentId && same(it.name, name) }

    fun templates(name: String) = templates.filter { same(it.name, name) }

    fun cleaningTypes(code: String) = cleaningTypes.filter { same(it.code, code) }

    fun schedules(
        roomId: String?,
        areaId: String?,
        cleaningTypeId: String,
    ) = schedules.filter { it.roomId == roomId && it.areaId == areaId && it.cleaningTypeId == cleaningTypeId }

    companion object {
        suspend fun read(gateway: LoadGateway) =
            ServerSnapshot(
                ServerReads(
                    gateway.roomTypes(),
                    gateway.rooms(),
                    gateway.areas(),
                    gateway.departments(),
                    gateway.shifts(),
                    gateway.checklistTemplates(),
                    gateway.cleaningTypes(),
                    gateway.scheduledCleanings(),
                ),
            )
    }
}

/** As listagens das seções de governança, como a fase 2 as leu do servidor (ativos e inativos). */
internal data class ServerReads(
    val roomTypes: List<RoomTypeFound>,
    val rooms: List<RoomFound>,
    val areas: List<AreaFound>,
    val departments: List<DepartmentFound>,
    val shifts: List<ShiftFound>,
    val templates: List<TemplateFound>,
    val cleaningTypes: List<CleaningTypeFound>,
    val schedules: List<ScheduledCleaningFound>,
)

/** O que cada referência nomeia, para as mensagens: o artigo e o nome, e a frase da ambiguidade. */
private enum class Noun(
    val the: String,
    val many: String,
) {
    DEPARTMENT("O setor", "mais de um setor com este nome"),
    SHIFT("O turno", "mais de um turno com este nome neste setor"),
    TEMPLATE("O modelo de checklist", "mais de um modelo de checklist com este nome"),
    ROOM_TYPE("O tipo de UH", "mais de um tipo de UH com este código"),
    ROOM("A UH", "mais de uma UH com este número"),
    AREA("A área", "mais de uma área com este nome"),
    CLEANING_TYPE("O tipo de limpeza", "mais de um tipo de limpeza com este código"),
}

/**
 * A fase 2 das seções de governança: cada referência existe no próprio arquivo ou no servidor, sem ambiguidade, e o
 * que o servidor recusaria por estado (modelo de outro contexto, desativado ou sem versão publicada; faxina nova em
 * local ou tipo desativado) é recusado aqui, antes da primeira escrita. As mensagens citam o caminho, não o valor.
 */
internal class HousekeepingResolution(
    private val file: LoadFile,
    private val server: ServerSnapshot,
) {
    private val errors = LoadErrors()
    private val fileDepartments = file.departments.map { LoadRules.normalized(it.name) }.toSet()
    private val fileTemplates = file.checklistTemplates.map { LoadRules.normalized(it.name) }.toSet()
    private val fileTypes = file.cleaningTypes.map { LoadRules.normalized(it.code) }.toSet()

    fun errors(): List<LoadError> {
        file.departments.forEach { unique("${it.path}.name", server.departments(it.name), Noun.DEPARTMENT) }
        file.shifts.forEach(::shift)
        file.checklistTemplates.forEach(::template)
        file.cleaningTypes.forEach(::cleaningType)
        file.scheduledCleanings.forEach(::scheduledCleaning)
        return errors.toList()
    }

    private fun shift(s: ShiftLoad) {
        val inFile = LoadRules.normalized(s.department) in fileDepartments
        val department = reference("${s.path}.department", inFile, server.departments(s.department), Noun.DEPARTMENT)
        department?.let { unique("${s.path}.name", server.shifts(it.id, s.name), Noun.SHIFT) }
    }

    private fun template(t: ChecklistTemplateLoad) {
        unique("${t.path}.name", server.templates(t.name), Noun.TEMPLATE)
        t.applicability.forEachIndexed { i, rule ->
            val at = "${t.path}.applicability[$i]"
            rule.roomTypes.forEachIndexed { j, code ->
                reference("$at.roomTypes[$j]", false, server.roomTypes(code), Noun.ROOM_TYPE)
            }
            rule.cleaningTypes.forEachIndexed { j, code ->
                val inFile = LoadRules.normalized(code) in fileTypes
                reference("$at.cleaningTypes[$j]", inFile, server.cleaningTypes(code), Noun.CLEANING_TYPE)
            }
            rule.areas.forEachIndexed { j, name -> reference("$at.areas[$j]", false, server.areas(name), Noun.AREA) }
        }
    }

    private fun cleaningType(c: CleaningTypeLoad) {
        unique("${c.path}.code", server.cleaningTypes(c.code), Noun.CLEANING_TYPE)
        c.checklistTemplate?.let { linkedTemplate("${c.path}.checklistTemplate", it) }
        c.credits.forEach { reference("${it.path}.roomType", false, server.roomTypes(it.roomType), Noun.ROOM_TYPE) }
    }

    /** O modelo vinculado ao tipo: o servidor só aceita um de governança, ativo e publicado (o do arquivo será). */
    private fun linkedTemplate(
        path: String,
        name: String,
    ) {
        val inFile = LoadRules.normalized(name) in fileTemplates
        val found = reference(path, inFile, server.templates(name), Noun.TEMPLATE)
        val problem =
            when {
                found == null -> null
                found.context != HOUSEKEEPING -> "O modelo de checklist não é do contexto HOUSEKEEPING (governança)."
                !found.active -> "O modelo de checklist está desativado no servidor; reative-o no app ou escolha outro."
                !found.published && !inFile -> "O modelo de checklist ainda não foi publicado; publique-o no app."
                else -> null
            }
        problem?.let { errors.add(path, it) }
    }

    private fun scheduledCleaning(s: ScheduledCleaningLoad) {
        val room = s.room?.let { reference("${s.path}.room", false, server.rooms(it), Noun.ROOM) }
        val area = s.area?.let { reference("${s.path}.area", false, server.areas(it), Noun.AREA) }
        val typeInFile = LoadRules.normalized(s.cleaningType) in fileTypes
        val type =
            reference("${s.path}.cleaningType", typeInFile, server.cleaningTypes(s.cleaningType), Noun.CLEANING_TYPE)
        val existing = type?.let { server.schedules(room?.id, area?.id, it.id) }.orEmpty()
        if ((room != null || area != null) && existing.isEmpty()) {
            if (room?.active ==
                false
            ) {
                errors.add("${s.path}.room", "A UH está desativada; a faxina nova não pode ser criada.")
            }
            if (area?.active ==
                false
            ) {
                errors.add("${s.path}.area", "A área está desativada; a faxina nova não pode ser criada.")
            }
            if (type?.active == false) {
                errors.add(
                    "${s.path}.cleaningType",
                    "O tipo de limpeza está desativado; a faxina nova não pode ser criada.",
                )
            }
        }
    }

    /** O item do arquivo que já existe no servidor tem de corresponder a um só registro. */
    private fun <T> unique(
        path: String,
        found: List<T>,
        noun: Noun,
    ) {
        if (found.size > 1) errors.add(path, ambiguous(noun))
    }

    /**
     * A referência existe no arquivo ([inFile]) ou no servidor, uma vez só; devolve o registro do servidor quando há um
     * só (também para a referência do arquivo que já existe no servidor). A ambiguidade do item do próprio arquivo é
     * apontada no item, não em quem o cita.
     */
    private fun <T> reference(
        path: String,
        inFile: Boolean,
        found: List<T>,
        noun: Noun,
    ): T? {
        if (!inFile && found.isEmpty()) errors.add(path, "${noun.the} não está no arquivo nem no servidor.")
        if (!inFile && found.size > 1) errors.add(path, ambiguous(noun))
        return found.singleOrNull()
    }

    private fun ambiguous(noun: Noun) = "Há ${noun.many} no servidor; deixe um só (renomeie no app) e rode de novo."
}
