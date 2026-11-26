package com.zeny.desktop.core.facade

import java.io.File

/** A forma de um schema do contrato: as chaves de cada objeto, até o fundo, e o elemento de cada lista. */
sealed interface ContractShape {
    /** Valor sem chaves: texto, número, booleano, data. */
    data object Leaf : ContractShape

    data class Object(
        val properties: Map<String, ContractShape>,
    ) : ContractShape

    data class Items(
        val item: ContractShape,
    ) : ContractShape
}

/**
 * Lê do `api/openapi.yaml` o schema do corpo `application/json` de um `PUT`, pelo `operationId`, resolvendo `$ref`,
 * `allOf` (inclusive o `allOf` de um só `$ref` com `nullable: true`) e `items` (utilitário de teste, sem parser de
 * YAML). Uma construção que ele não entende (`oneOf`, `anyOf`, `additionalProperties`, `allOf` sem `$ref`, objeto
 * sem `properties`) lança: a comparação nunca passa por não ter lido o schema.
 */
object ContractRequestShapes {
    private val file: File by lazy { contractFile() }
    private val reader: ContractShapeReader by lazy { ContractShapeReader(file.readLines()) }

    /** O texto inteiro do contrato, para conferir citações. */
    val text: String by lazy { file.readText() }

    fun putRequestOf(operationId: String): ContractShape = reader.putRequestOf(operationId)

    private fun contractFile(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, "api/openapi.yaml")
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        error("api/openapi.yaml não encontrado acima de ${System.getProperty("user.dir")}")
    }
}

/**
 * O leitor de [ContractRequestShapes] sobre linhas dadas, para que o próprio leitor seja atacado com um YAML
 * mínimo (`ContractRequestShapesAttackTest`). `$ref` ou `allOf` com `properties` irmãs lança: o leitor seguiria o
 * `$ref` e perderia as irmãs sem aviso, e a comparação de chaves passaria lendo de menos.
 */
class ContractShapeReader(
    private val lines: List<String>,
) {
    private val schemas: List<String> by lazy { blockOf(lines, "schemas:", 2) }

    fun putRequestOf(operationId: String): ContractShape {
        val at = lines.indexOf(" ".repeat(OPERATION_INDENT) + "operationId: $operationId")
        require(at >= 0) { "operationId $operationId ausente do contrato" }
        val method = (at downTo 0).first { lines[it].isNotBlank() && indent(lines[it]) == PATH_ITEM_INDENT }
        require(lines[method].trim() == "put:") { "$operationId não é PUT: ${lines[method].trim()}" }
        val end = (at + 1 until lines.size).first { lines[it].isNotBlank() && indent(lines[it]) <= PATH_ITEM_INDENT }
        var node = lines.subList(method + 1, end)
        var level = OPERATION_INDENT
        for (key in listOf("requestBody:", "content:", "application/json:", "schema:")) {
            node = blockOf(node, key, level)
            level += STEP
        }
        return shapeOf(node, level, emptySet())
    }

    private fun indent(line: String) = line.length - line.trimStart().length

    /** As linhas abaixo da chave [key] na indentação [level], até a próxima chave do mesmo nível ou de nível acima. */
    private fun blockOf(
        from: List<String>,
        key: String,
        level: Int,
    ): List<String> {
        val at = from.indexOf(" ".repeat(level) + key)
        require(at >= 0) { "chave $key (indentação $level) ausente" }
        return from.drop(at + 1).takeWhile { it.isBlank() || indent(it) > level }
    }

    /** As chaves de um nó, todas em [level]; o `- ` de uma lista no mesmo nível fica com a chave de cima. */
    private fun keysOf(
        node: List<String>,
        level: Int,
    ): List<String> =
        node
            .filter { it.isNotBlank() && indent(it) == level && !it.trimStart().startsWith("- ") }
            .map { it.trim().substringBefore(':') }

    private fun lineOf(
        node: List<String>,
        level: Int,
        key: String,
    ): String = node.first { indent(it) == level && it.trim().startsWith(key) }

    private fun refName(line: String): String =
        line
            .substringAfter("\$ref:")
            .trim()
            .trim('"', '\'')
            .removePrefix("#/components/schemas/")

    private fun named(
        name: String,
        visiting: Set<String>,
    ): ContractShape {
        require(name !in visiting) { "schema recursivo: $name" }
        return shapeOf(blockOf(schemas, "$name:", SCHEMA_INDENT), SCHEMA_INDENT + STEP, visiting + name)
    }

    private fun shapeOf(
        node: List<String>,
        level: Int,
        visiting: Set<String>,
    ): ContractShape {
        val keys = keysOf(node, level)
        val unsupported = keys.filter { it in setOf("oneOf", "anyOf", "additionalProperties") }
        require(unsupported.isEmpty()) { "construção fora do leitor: $unsupported" }
        require("properties" !in keys || ("\$ref" !in keys && "allOf" !in keys)) {
            "\$ref/allOf com properties irmãs, fora do leitor: $keys"
        }
        return when {
            "\$ref" in keys -> named(refName(lineOf(node, level, "\$ref:")), visiting)
            "allOf" in keys -> allOf(node, level, visiting)
            "properties" in keys -> objectOf(blockOf(node, "properties:", level), level + STEP, visiting)
            "items" in keys -> ContractShape.Items(shapeOf(blockOf(node, "items:", level), level + STEP, visiting))
            node.any { indent(it) == level && it.trim() == "type: object" } -> error("objeto sem properties")
            else -> ContractShape.Leaf
        }
    }

    private fun allOf(
        node: List<String>,
        level: Int,
        visiting: Set<String>,
    ): ContractShape {
        val entries = node.dropWhile { it != " ".repeat(level) + "allOf:" }.drop(1)
        val parts = entries.takeWhile { it.isBlank() || indent(it) > level || it.trimStart().startsWith("- ") }
        val refs = parts.filter { indent(it) == level && it.trimStart().startsWith("- ") }
        require(refs.isNotEmpty() && refs.all { it.trimStart().startsWith("- \$ref:") }) { "allOf sem \$ref: $refs" }
        val shapes = refs.map { named(refName(it), visiting) }
        if (shapes.size == 1) return shapes.single()
        val objects = shapes.map { it as? ContractShape.Object ?: error("allOf de não objeto") }
        return ContractShape.Object(objects.flatMap { it.properties.entries }.associate { it.key to it.value })
    }

    private fun objectOf(
        properties: List<String>,
        level: Int,
        visiting: Set<String>,
    ): ContractShape.Object =
        ContractShape.Object(
            keysOf(properties, level).associateWith { name ->
                shapeOf(blockOf(properties, "$name:", level), level + STEP, visiting)
            },
        )
}

private const val PATH_ITEM_INDENT = 4
private const val OPERATION_INDENT = 6
private const val SCHEMA_INDENT = 4
private const val STEP = 2
