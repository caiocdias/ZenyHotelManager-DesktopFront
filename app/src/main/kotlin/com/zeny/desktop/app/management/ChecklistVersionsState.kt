package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.account.AccessText
import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistVersionResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private val CHOICE_TYPES = setOf(ChecklistItemDto.Type.SINGLE_CHOICE, ChecklistItemDto.Type.MULTI_CHOICE)

/** Uma linha da lista de versões: número, nome na publicação e data e hora locais (nunca o autor, um UUID). */
data class ChecklistVersionRow(
    val number: Int,
    val name: String,
    val whenText: String,
) {
    val text: String get() = ChecklistConfigText.versionLine(number, name, whenText)
}

/** Um item da versão aberta, em pt-BR: a pergunta e o que a descreve (tipo, obrigatoriedade, unidade e opções). */
data class ChecklistVersionItem(
    val label: String,
    val details: String,
) {
    val text: String get() = "$label — $details"
}

data class ChecklistVersionSection(
    val title: String,
    val items: List<ChecklistVersionItem>,
)

/** O conteúdo congelado da versão aberta. */
data class ChecklistVersionContent(
    val row: ChecklistVersionRow,
    val sections: List<ChecklistVersionSection>,
)

/**
 * As versões publicadas de um modelo, só para leitura: a lista da mais nova para a mais antiga e, ao abrir uma, o
 * conteúdo congelado na publicação (seções e itens com o tipo em pt-BR, obrigatoriedade, unidade e opções pelos
 * rótulos, nunca `key` nem `value`). A data e a hora saem no fuso [zone] (o do computador, por padrão).
 */
class ChecklistVersionsState(
    private val source: ChecklistConfigSource,
    scope: CoroutineScope,
    private val templateId: String,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var openToken = 0

    var rows by mutableStateOf<List<ChecklistVersionRow>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set

    /** A leitura da lista falhou. */
    var error by mutableStateOf<String?>(null)
        private set

    /** A versão aberta; `null` enquanto nenhuma foi aberta. */
    var content by mutableStateOf<ChecklistVersionContent?>(null)
        private set
    var opening by mutableStateOf(false)
        private set

    /** A leitura do conteúdo falhou. */
    var openError by mutableStateOf<String?>(null)
        private set

    /** A lista veio vazia: "Nenhuma versão publicada". */
    val none: Boolean get() = !loading && error == null && rows.isEmpty()

    init {
        reload()
    }

    fun reload() {
        loading = true
        error = null
        ownScope.launch {
            try {
                rows =
                    source.versions(templateId).map { ChecklistVersionRow(it.number, it.name, whenOf(it.publishedAt)) }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                error = e.asApiError().userMessage
            }
            loading = false
        }
    }

    /** Abre o conteúdo da versão [number]; a última abertura vale. */
    fun open(number: Int) {
        val token = ++openToken
        opening = true
        openError = null
        ownScope.launch {
            try {
                val read = source.version(templateId, number)
                currentCoroutineContext().ensureActive()
                if (token == openToken) content = contentOf(read)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (token == openToken) openError = e.asApiError().userMessage
            } finally {
                if (token == openToken) opening = false
            }
        }
    }

    /** Volta à lista. */
    fun closeContent() {
        openToken++
        content = null
        opening = false
        openError = null
    }

    fun close() {
        jobs.cancel()
    }

    private fun whenOf(iso: String): String = AccessText.dateTime(iso, zone)

    private fun contentOf(read: ChecklistVersionResponse) =
        ChecklistVersionContent(
            ChecklistVersionRow(read.number, read.name, whenOf(read.publishedAt)),
            read.sections.map { section ->
                ChecklistVersionSection(
                    section.title,
                    section.items.map { item ->
                        val unit = (item.unit as? Option.Some)?.value?.takeIf { it.isNotBlank() }
                        ChecklistVersionItem(
                            item.label,
                            listOfNotNull(
                                ChecklistConfigText.itemType(item.type.value),
                                ChecklistConfigText.VERSION_REQUIRED.takeIf { item.required },
                                unit?.let(ChecklistConfigText::unit),
                                ChecklistConfigText
                                    .options(item.options.map { it.label })
                                    .takeIf { item.type in CHOICE_TYPES || item.options.isNotEmpty() },
                            ).joinToString(" · "),
                        )
                    },
                )
            },
        )
}
