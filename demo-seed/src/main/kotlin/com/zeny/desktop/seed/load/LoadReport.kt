package com.zeny.desktop.seed.load

/**
 * O relatório da carga: uma linha por item, identificado pelo caminho no arquivo (`$.cleaningTypes[0]`), nunca pelo
 * nome de pessoa, pelo login nem por segredo.
 */
class LoadReport {
    data class Entry(
        val path: String,
        val status: String,
    )

    private val entries = mutableListOf<Entry>()

    fun entries(): List<Entry> = entries.toList()

    fun lines(): List<String> = entries.map { "${it.path}: ${it.status}" }

    internal fun created(path: String) = add(path, CREATED)

    internal fun existed(path: String) = add(path, EXISTED)

    /** Existente e desativado: não é recriado nem reativado. [feminine] para a faxina ("inativa"). */
    internal fun inactive(
        path: String,
        feminine: Boolean = false,
    ) = add(path, if (feminine) "já existia (inativa)" else "já existia (inativo)")

    internal fun differs(path: String) = add(path, "já existia (diferente do arquivo, não alterado)")

    /** O rascunho de modelo que uma execução anterior deixou sem publicar. */
    internal fun published(path: String) = add(path, "publicado")

    /** Atualizado pelo `PUT`; [ignored] são os campos do arquivo que divergem e foram com o valor lido. */
    internal fun updated(
        path: String,
        inactive: Boolean,
        ignored: List<String>,
    ) {
        val status = if (inactive) "atualizado (inativo)" else "atualizado"
        add(path, if (ignored.isEmpty()) status else "$status; campos do arquivo ignorados: ${ignored.joinToString()}")
    }

    private fun add(
        path: String,
        status: String,
    ) {
        entries += Entry(path, status)
    }

    private companion object {
        const val CREATED = "criado"
        const val EXISTED = "já existia"
    }
}
