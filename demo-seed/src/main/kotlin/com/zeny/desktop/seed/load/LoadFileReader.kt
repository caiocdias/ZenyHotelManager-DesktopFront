package com.zeny.desktop.seed.load

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Fase 1 da carga: lê e valida o arquivo inteiro, sem rede. Recusa o que não for um objeto JSON estrito em UTF-8 (o
 * BOM é ignorado) de até [MAX_BYTES], com chave repetida ou desconhecida, `version` diferente de 1, valores fora das
 * regras do contrato e chave natural repetida dentro do próprio arquivo. Devolve **todos** os erros, cada um com o
 * caminho JSON, e nunca ecoa o conteúdo do arquivo.
 */
object LoadFileReader {
    const val MAX_BYTES = 1024 * 1024
    private const val VERSION = 1
    private const val SECTION_MAX = 10_000
    private val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    private val OFFSET = Regex("offset (\\d+)")

    /** As seções e as chaves de cada item delas, que são os campos do `*Request` com referências por chave natural. */
    private val SECTIONS =
        mapOf(
            "departments" to setOf("name"),
            "shifts" to setOf("department", "name", "start", "end"),
            "checklistTemplates" to setOf("name", "context", "applicability", "sections"),
            "cleaningTypes" to
                setOf(
                    "code",
                    "name",
                    "defaultPriority",
                    "requiresInspection",
                    "linenChangeEveryNights",
                    "checklistTemplate",
                    "credits",
                ),
            "scheduledCleanings" to setOf("room", "area", "cleaningType", "frequencyDays", "lastDoneOn"),
            "roles" to setOf("name", "description", "grants"),
            "users" to setOf("login", "name", "roles", "passwordEnv", "pinEnv"),
            "employees" to setOf("department", "name", "position", "email", "phone", "userLogin"),
            "cashPoints" to setOf("name", "blindClose"),
            "transactionCodes" to
                setOf(
                    "code",
                    "name",
                    "kind",
                    "revenueGroup",
                    "serviceChargeApplies",
                    "serviceChargeRate",
                    "fiscalClassification",
                ),
        )
    private val TOP_LEVEL = SECTIONS.keys + "version"

    fun read(bytes: ByteArray): LoadFileResult {
        val errors = LoadErrors()
        val file =
            text(bytes, errors)
                ?.let { root(it, errors) }
                ?.let { file(Fields(it, "$", errors, TOP_LEVEL)) }
                ?.also { LoadFileChecks.check(it, errors) }
        val found = errors.toList()
        return if (file != null && found.isEmpty()) LoadFileResult.Ok(file) else LoadFileResult.Invalid(found)
    }

    /** O texto em UTF-8 estrito (sequência inválida é erro, nunca o caractere de substituição), sem o BOM. */
    private fun text(
        bytes: ByteArray,
        errors: LoadErrors,
    ): String? {
        val text = if (bytes.size > MAX_BYTES) null else decode(bytes)
        val problem =
            when {
                bytes.size > MAX_BYTES -> "O arquivo passa de 1 MiB."
                text == null -> "O arquivo não está em UTF-8."
                text.isBlank() -> "O arquivo está vazio."
                else -> null
            }
        problem?.let { errors.add("$", it) }
        return text?.takeIf { problem == null }
    }

    private fun decode(bytes: ByteArray): String? {
        val start = if (bytes.take(BOM.size) == BOM.toList()) BOM.size else 0
        val decoder =
            StandardCharsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes, start, bytes.size - start)).toString()
        } catch (
            @Suppress("SwallowedException") e: CharacterCodingException,
        ) {
            null
        }
    }

    /** O objeto da raiz, se o texto é JSON estrito, sem chave repetida. */
    private fun root(
        text: String,
        errors: LoadErrors,
    ): JsonObject? {
        val element =
            try {
                Json.parseToJsonElement(text)
            } catch (e: SerializationException) {
                null.also { errors.add("$", malformed(text, OFFSET.find(e.message.orEmpty())?.groupValues?.get(1))) }
            }
        val repeated = mutableListOf<LoadError>()
        val strictProblem = element?.let { StrictJson.check(text, repeated) }
        strictProblem?.let { errors.add("$", malformed(text, it.offset.toString())) }
        errors.addAll(repeated.takeIf { strictProblem == null }.orEmpty())
        val clean = element != null && strictProblem == null && repeated.isEmpty()
        if (clean && element !is JsonObject) errors.add("$", "Deve ser um objeto.")
        return (element as? JsonObject)?.takeIf { clean }
    }

    /** A mensagem de JSON inválido, com a linha e a coluna, sem o trecho do arquivo que a mensagem do parser traz. */
    private fun malformed(
        text: String,
        offset: String?,
    ): String {
        val where =
            offset?.toIntOrNull()?.coerceIn(0, text.length)?.let {
                val before = text.take(it)
                " (linha ${before.count { c -> c == '\n' } + 1}, coluna ${it - before.lastIndexOf('\n')})"
            }
        return "O arquivo não é um JSON válido${where.orEmpty()}."
    }

    private fun file(f: Fields): LoadFile? {
        if (!f.has("version")) f.errors.add(f.at("version"), "Obrigatório.")
        val version = f.optionalInteger("version", Int.MIN_VALUE..Int.MAX_VALUE)
        if (version != null && version != VERSION) f.errors.add(f.at("version"), "Versão não suportada; use 1.")
        val h = HousekeepingSections
        val a = AccessFinanceSections
        return LoadFile(
            version = VERSION,
            departments = section(f, "departments", h::department),
            shifts = section(f, "shifts", h::shift),
            checklistTemplates = section(f, "checklistTemplates", h::checklistTemplate),
            cleaningTypes = section(f, "cleaningTypes", h::cleaningType),
            scheduledCleanings = section(f, "scheduledCleanings", h::scheduledCleaning),
            roles = section(f, "roles", a::role),
            users = section(f, "users", a::user),
            employees = section(f, "employees", a::employee),
            cashPoints = section(f, "cashPoints", a::cashPoint),
            transactionCodes = section(f, "transactionCodes", a::transactionCode),
        ).takeIf { version == VERSION }
    }

    private fun <T : Any> section(
        f: Fields,
        key: String,
        read: (Fields) -> T,
    ): List<T> = f.objects(key, 0..SECTION_MAX, SECTIONS.getValue(key)).map(read)
}

/** Regras que cruzam itens do próprio arquivo: chave natural repetida, variável repetida e o contexto do modelo. */
internal object LoadFileChecks {
    private const val HOUSEKEEPING = "HOUSEKEEPING"

    fun check(
        file: LoadFile,
        errors: LoadErrors,
    ) {
        fun <T> unique(
            items: List<T>,
            what: String,
            path: (T) -> String,
            key: (T) -> List<String>,
        ) = UniqueKeys(errors, what).let { seen -> items.forEach { seen.check(path(it), *key(it).toTypedArray()) } }
        unique(file.departments, "o nome", { it.path }) { listOf(it.name) }
        unique(file.shifts, "o setor e o nome", { it.path }) { listOf(it.department, it.name) }
        unique(file.checklistTemplates, "o nome", { it.path }) { listOf(it.name) }
        unique(file.cleaningTypes, "o code", { it.path }) { listOf(it.code) }
        unique(file.scheduledCleanings, "o local e o tipo de limpeza", { it.path }) { cleaningKey(it) }
        unique(file.roles, "o nome", { it.path }) { listOf(it.name) }
        unique(file.users, "o login", { it.path }) { listOf(it.login) }
        unique(file.employees, "o colaborador", { it.path }) { employeeKey(it) }
        unique(file.cashPoints, "o nome", { it.path }) { listOf(it.name) }
        unique(file.transactionCodes, "o code", { it.path }) { listOf(it.code) }
        val envs =
            file.users.flatMap { u ->
                listOfNotNull("${u.path}.passwordEnv" to u.passwordEnv, u.pinEnv?.let { "${u.path}.pinEnv" to it })
            }
        unique(envs, "a variável", { it.first }) { listOf(it.second) }
        templateContexts(file, errors)
    }

    private fun cleaningKey(c: ScheduledCleaningLoad) =
        c.room?.let { listOf("room", it, c.cleaningType) } ?: listOf("area", c.area.orEmpty(), c.cleaningType)

    private fun employeeKey(e: EmployeeLoad) =
        e.userLogin?.let { listOf("login", it) } ?: listOf("name", e.department, e.name)

    /** Tipo de limpeza vinculado a um modelo do próprio arquivo: o modelo precisa ser do contexto `HOUSEKEEPING`. */
    private fun templateContexts(
        file: LoadFile,
        errors: LoadErrors,
    ) {
        val contexts = file.checklistTemplates.associate { LoadRules.normalized(it.name) to it.context }
        file.cleaningTypes.forEach { t ->
            val context = t.checklistTemplate?.let { contexts[LoadRules.normalized(it)] }.orEmpty()
            if (context.isNotEmpty() && context != HOUSEKEEPING) {
                errors.add("${t.path}.checklistTemplate", "O modelo vinculado precisa ser do contexto HOUSEKEEPING.")
            }
        }
    }
}
