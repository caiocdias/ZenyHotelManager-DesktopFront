package com.zeny.desktop.app.checklists

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.zeny.desktop.app.files.decodeImage
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AttachmentIntent
import com.zeny.desktop.core.facade.ChecklistAnswer
import com.zeny.desktop.core.facade.ChecklistAnswersRejected
import com.zeny.desktop.core.facade.ChecklistCheck
import com.zeny.desktop.core.facade.PhotoUpload
import com.zeny.desktop.sdk.model.ChecklistAnswerResponse
import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistVersionResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import kotlin.coroutines.CoroutineContext
import com.zeny.desktop.sdk.model.ChecklistItemDto.Type as ItemType

/** Número digitado: sinal opcional, dígitos e casas depois de vírgula ou ponto; sem notação científica nem milhar. */
private val DECIMAL = Regex("""-?\d+([.,]\d+)?""")
private const val MAX_QUANTITY_SCALE = 3
private const val MAX_NUMBER_SCALE = 4
private val MAX_QUANTITY = BigDecimal("999999")
private val MAX_NUMBER = BigDecimal("9999999999")

/** Os tipos respondidos por texto digitado. */
private val TYPED = setOf(ItemType.QUANTITY, ItemType.NUMBER, ItemType.TEXT)

/** O que o item tem de resposta, sem espaços nas pontas, para comparar com o lido. Sem conteúdo no `toString`. */
internal data class Draft(
    val check: ChecklistCheck?,
    val input: String,
    val choice: String?,
    val choices: List<String>,
    val note: String,
    val photoFileId: String?,
    val photoMissing: Boolean,
) {
    override fun toString(): String = "Draft"
}

/** A foto escolhida à espera do servidor: a nova tentativa reusa os bytes e a [clientFileId] da escolha. */
internal class PendingPhoto(
    val photo: PhotoUpload,
    val clientFileId: String,
) {
    override fun toString(): String = "PendingPhoto"
}

/**
 * Um item da versão do modelo com a resposta em edição. Só o [ChecklistAnswersState] muda os campos; a tela os lê.
 * O `toString` mostra só a chave, o tipo e se aparece.
 */
class ChecklistItemState internal constructor(
    val definition: ChecklistItemDto,
    val section: String,
) {
    val key: String get() = definition.key

    val type: ItemType get() = definition.type

    /** Se o item aparece pelas condições (transitivas) entre itens. */
    var visible by mutableStateOf(true)
        internal set

    var check by mutableStateOf<ChecklistCheck?>(null)
        internal set

    /** O texto digitado de `QUANTITY`, `NUMBER` e `TEXT`. */
    var input by mutableStateOf("")
        internal set

    var choice by mutableStateOf<String?>(null)
        internal set

    /** As opções marcadas do `MULTI_CHOICE`, na ordem do modelo. */
    var choices by mutableStateOf<List<String>>(emptyList())
        internal set

    var note by mutableStateOf("")
        internal set

    var photoFileId by mutableStateOf<String?>(null)
        internal set

    /** A resposta do aparelho cuja foto ainda não chegou: conta como respondida, mas não tem como ser reenviada. */
    var photoMissing by mutableStateOf(false)
        internal set

    /** A foto baixada e decodificada, só em memória. */
    var image by mutableStateOf<ImageBitmap?>(null)
        internal set

    var photoLoading by mutableStateOf(false)
        internal set

    internal var photoUnreadable by mutableStateOf(false)

    /** A foto deste item subindo (ou o seletor aberto). */
    var sending by mutableStateOf(false)
        internal set

    /** A recusa do item, local ou do servidor, já em texto de pessoa. */
    var error by mutableStateOf<String?>(null)
        internal set

    internal var pending by mutableStateOf<PendingPhoto?>(null)
    internal var photoGeneration = 0

    /** Um envio que falhou guarda a foto e a `clientFileId`: "Tentar de novo" os reusa. */
    val canRetryPhoto: Boolean get() = pending != null && !sending

    val photoMessage: String?
        get() =
            when {
                photoMissing -> ChecklistText.PHOTO_MISSING
                photoUnreadable -> ChecklistText.PHOTO_NOT_OPENED
                else -> null
            }

    /** O aviso de que salvar pelo desktop apaga a resposta do aparelho sem foto. */
    val warning: String? get() = ChecklistText.PHOTO_MISSING_LOST_ON_SAVE.takeIf { photoMissing }

    internal val answered: Boolean
        get() =
            when (type) {
                ItemType.CHECK -> check != null
                ItemType.QUANTITY, ItemType.NUMBER, ItemType.TEXT -> input.isNotBlank()
                ItemType.SINGLE_CHOICE -> choice != null
                ItemType.MULTI_CHOICE -> choices.isNotEmpty()
                ItemType.PHOTO -> photoFileId != null || photoMissing
            }

    internal fun draft() = Draft(check, input.trim(), choice, choices, note.trim(), photoFileId, photoMissing)

    /** A condição citando este item é atendida com a [expected] (marcação, escolha ou uma das escolhas). */
    internal fun matches(expected: String): Boolean =
        when {
            check != null -> check?.name == expected
            choice != null -> choice == expected
            else -> expected in choices
        }

    /** Tira a resposta, a foto e a recusa (item que sumiu pelas condições volta vazio). */
    internal fun clear() {
        check = null
        input = ""
        choice = null
        choices = emptyList()
        note = ""
        clearPhoto()
        error = null
    }

    internal fun clearPhoto() {
        photoGeneration++
        photoFileId = null
        photoMissing = false
        pending = null
        image = null
        photoLoading = false
        photoUnreadable = false
    }

    /** Preenche com a resposta lida, só o campo do tipo do item. */
    internal fun fill(answer: ChecklistAnswerResponse) {
        when (type) {
            ItemType.CHECK -> {
                check = answer.check.orNull()?.let(::checkOf)
            }

            ItemType.QUANTITY -> {
                input =
                    answer.quantity
                        .orNull()
                        ?.let(::decimalText)
                        .orEmpty()
            }

            ItemType.NUMBER -> {
                input =
                    answer.number
                        .orNull()
                        ?.let(::decimalText)
                        .orEmpty()
            }

            ItemType.TEXT -> {
                input = answer.text.orNull().orEmpty()
            }

            ItemType.SINGLE_CHOICE -> {
                choice = answer.choice.orNull()
            }

            ItemType.MULTI_CHOICE -> {
                choices = answer.choices
            }

            ItemType.PHOTO -> {
                photoFileId = answer.photoFileId.orNull()?.toString()
                photoMissing = answer.photoMissing && photoFileId == null
            }
        }
        note = answer.note.orNull().orEmpty()
    }

    /** Copia a resposta em edição de [other] (o mesmo item, antes de reler). */
    internal fun copyFrom(other: ChecklistItemState) {
        check = other.check
        input = other.input
        choice = other.choice
        choices = other.choices
        note = other.note
        photoFileId = other.photoFileId
        photoMissing = other.photoMissing
        pending = other.pending
    }

    override fun toString(): String = "ChecklistItemState(key=$key, type=$type, visible=$visible)"
}

/**
 * O formulário de respostas de uma versão do modelo, sem depender da área: a Task 3 e a E10 o usam na execução, na
 * tarefa e na inspeção. Mostra os itens com as respostas lidas, aplica as condições entre itens (transitivas: o item
 * cuja condição cita um item oculto também some; o que some perde a resposta e volta vazio), valida localmente
 * ([validate]) e devolve só as respostas dos itens visíveis com valor ([answers]); os erros do servidor chegam aos
 * itens pela chave ([showMissing], [showRejected]).
 *
 * A foto de um item é escolhida e lida pela [photos] (recusada no item antes da rede), enviada com uma `clientFileId`
 * por escolha (a nova tentativa reusa a mesma) e mostrada pelo download em memória, decodificada com teto em
 * [decoding]. Enquanto uma foto sobe, [uploading] é verdadeiro e [validate] recusa salvar. O `toString` não mostra
 * respostas, observações nem ids.
 */
@Suppress("TooManyFunctions") // uma edição por tipo de resposta, a foto, a validação e os erros do servidor
class ChecklistAnswersState(
    version: ChecklistVersionResponse,
    answers: List<ChecklistAnswerResponse>,
    private val photos: PhotoPort,
    scope: CoroutineScope,
    private val decoding: CoroutineContext = Dispatchers.Default,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var baseline: Map<String, Draft> = emptyMap()
    private var uploadGeneration = 0
    private var closed = false
    private val idle: Boolean get() = !uploading && !closed

    /** Os itens da versão, na ordem do modelo; a tela mostra só os [ChecklistItemState.visible]. */
    var items by mutableStateOf<List<ChecklistItemState>>(emptyList())
        private set

    /** Uma foto subindo: "Salvar" e "Concluir" ficam desabilitados. */
    var uploading by mutableStateOf(false)
        private set

    /** O aviso do formulário: as recusas do servidor que não apontam um item mostrado. */
    var message by mutableStateOf<String?>(null)
        private set

    init {
        load(version, answers, emptyMap())
    }

    internal fun item(key: String): ChecklistItemState = items.first { it.key == key }

    fun setCheck(
        key: String,
        value: ChecklistCheck?,
    ) = edit(key, setOf(ItemType.CHECK)) { check = value }

    /** O texto de `QUANTITY`, `NUMBER` ou `TEXT` (este até 2000 caracteres); o número é conferido ao digitar. */
    fun setInput(
        key: String,
        value: String,
    ) = edit(key, TYPED) {
        input = if (type == ItemType.TEXT) value.take(ChecklistText.MAX_TEXT_LENGTH) else value
    }

    /** A escolha do `SINGLE_CHOICE`, só entre as opções; nula tira a resposta. */
    fun setChoice(
        key: String,
        value: String?,
    ) = edit(key, setOf(ItemType.SINGLE_CHOICE)) {
        if (value == null || definition.options.any { it.value == value }) choice = value
    }

    /** Marca ou desmarca uma opção do `MULTI_CHOICE`; valor fora das opções é ignorado. */
    fun toggleChoice(
        key: String,
        value: String,
    ) = edit(key, setOf(ItemType.MULTI_CHOICE)) {
        val marked = if (value in choices) choices - value else choices + value
        choices = definition.options.map { it.value }.filter { it in marked }
    }

    /** A observação do item, até 500 caracteres. */
    fun setNote(
        key: String,
        value: String,
    ) {
        visibleItem(key)?.note = value.take(ChecklistText.MAX_NOTE_LENGTH)
    }

    /** "Escolher foto"/"Trocar foto": escolhe pela [photos] e envia com uma `clientFileId` nova. Uma foto por vez. */
    fun choosePhoto(key: String) {
        val item = photoItem(key) ?: return
        if (!idle) return
        item.error = null
        val mine = begin(item)
        ownScope.launch {
            try {
                pickFor(item)?.takeIf { item.visible }?.let {
                    item.pending = it
                    send(item, it)
                }
            } finally {
                end(item, mine)
            }
        }
    }

    /** "Tentar de novo": reenvia a mesma foto com a mesma `clientFileId` (o servidor não duplica). */
    fun retryPhoto(key: String) {
        val item = photoItem(key)
        val again = item?.pending
        if (item == null || again == null || !idle) return
        item.error = null
        val mine = begin(item)
        ownScope.launch {
            try {
                send(item, again)
            } finally {
                end(item, mine)
            }
        }
    }

    /** "Remover foto": tira a resposta do item (fora do ar com a foto subindo). */
    fun removePhoto(key: String) {
        val item = photoItem(key)?.takeUnless { it.sending } ?: return
        item.clearPhoto()
        item.error = null
    }

    /**
     * Confere os itens visíveis sem ir à rede: o obrigatório sem resposta mostra "Responda este item.", o número
     * fora do formato ou dos limites, a recusa dele, e a observação num item sem resposta pede a resposta. Sem
     * [requireAnswers] ("Salvar"), não exige os obrigatórios. Com uma foto subindo, devolve falso.
     */
    fun validate(requireAnswers: Boolean = true): Boolean {
        message = null
        var valid = !uploading
        for (item in items) {
            item.error = if (item.visible) problemOf(item, requireAnswers) else null
            if (item.error != null) valid = false
        }
        return valid
    }

    /** As respostas dos itens visíveis com valor, na ordem do modelo; a do aparelho sem foto não tem como ir. */
    fun answers(): List<ChecklistAnswer> = items.filter { it.visible }.mapNotNull(::answerOf)

    /** As chaves dos itens cuja resposta mudou desde a última leitura. */
    fun changedKeys(): Set<String> = items.filter { it.draft() != baseline[it.key] }.map { it.key }.toSet()

    /**
     * Relê a [version] com as [answers] do servidor; os itens em [keep] (os que o usuário mudou) mantêm a resposta em
     * edição. Uma foto subindo é interrompida (a escolha fica para "Tentar de novo", com a mesma `clientFileId`).
     */
    fun reload(
        version: ChecklistVersionResponse,
        answers: List<ChecklistAnswerResponse>,
        keep: Set<String> = emptySet(),
    ) {
        if (closed) return
        jobs.cancelChildren()
        uploadGeneration++
        uploading = false
        message = null
        load(version, answers, items.filter { it.key in keep }.associateBy { it.key })
    }

    /** Os obrigatórios que o servidor diz faltar (`422`): no item, ou no aviso se o item não está à mostra. */
    fun showMissing(keys: List<String>) {
        var elsewhere = false
        for (key in keys) {
            val item = visibleItem(key)
            if (item == null) elsewhere = true else item.error = ChecklistText.REQUIRED
        }
        message = ChecklistText.MISSING_ELSEWHERE.takeIf { elsewhere }
    }

    /** As recusas do `400` por item; as gerais e as de item que não está à mostra vão ao aviso do formulário. */
    fun showRejected(rejected: ChecklistAnswersRejected) {
        val general = rejected.general.toMutableList()
        for ((key, text) in rejected.byItemKey) {
            val item = visibleItem(key)
            if (item == null) general += text else item.error = text
        }
        message = general.distinct().joinToString(" ").ifEmpty { null }
    }

    /** Para o que voa e solta da memória as imagens baixadas e as fotos à espera de "Tentar de novo". */
    fun close() {
        closed = true
        uploading = false
        jobs.cancel()
        for (item in items) {
            item.photoGeneration++
            item.image = null
            item.photoLoading = false
            item.pending = null
            item.sending = false
        }
    }

    override fun toString(): String = "ChecklistAnswersState(items=${items.size}, uploading=$uploading)"

    private fun load(
        version: ChecklistVersionResponse,
        answers: List<ChecklistAnswerResponse>,
        kept: Map<String, ChecklistItemState>,
    ) {
        val read = answers.associateBy { it.itemKey }
        // A foto já mostrada (o mesmo `fileId` depois de salvar) não é baixada de novo.
        val shown = items.filter { it.image != null }.associate { it.key to (it.photoFileId to it.image) }
        val built =
            version.sections.flatMap { section ->
                section.items.map { definition ->
                    ChecklistItemState(definition, section.title).also { item -> read[definition.key]?.let(item::fill) }
                }
            }
        items = built
        applyVisibility()
        baseline = built.associate { it.key to it.draft() }
        for (item in built) kept[item.key]?.let(item::copyFrom)
        applyVisibility()
        for (item in built.filter { it.photoFileId != null }) {
            val same = shown[item.key]?.takeIf { it.first == item.photoFileId }
            if (same == null) showPhoto(item) else item.image = same.second
        }
    }

    private fun edit(
        key: String,
        types: Set<ItemType>,
        change: ChecklistItemState.() -> Unit,
    ) {
        val item = visibleItem(key)?.takeIf { it.type in types } ?: return
        item.change()
        item.error = inputErrorOf(item)
        applyVisibility()
    }

    /** As condições em ordem do modelo: a que cita um item oculto não é atendida; o item oculto volta vazio. */
    private fun applyVisibility() {
        val byKey = items.associateBy { it.key }
        val shown = mutableSetOf<String>()
        for (item in items) {
            val condition = item.definition.visibleWhen.orNull()
            val visible =
                condition == null ||
                    (condition.itemKey in shown && byKey[condition.itemKey]?.matches(condition.answer) == true)
            if (visible) shown += item.key else item.clear()
            item.visible = visible
        }
    }

    private fun visibleItem(key: String): ChecklistItemState? = items.firstOrNull { it.key == key && it.visible }

    private fun photoItem(key: String): ChecklistItemState? = visibleItem(key)?.takeIf { it.type == ItemType.PHOTO }

    private fun begin(item: ChecklistItemState): Int {
        uploading = true
        item.sending = true
        return ++uploadGeneration
    }

    private fun end(
        item: ChecklistItemState,
        mine: Int,
    ) {
        item.sending = false
        if (mine == uploadGeneration) uploading = false
    }

    /** A escolha pela porta; a recusa vai ao item. A falha da porta também é recusa (não é falha de rede). */
    private suspend fun pickFor(item: ChecklistItemState): PendingPhoto? =
        try {
            when (val pick = photos.pick()) {
                PhotoPick.Cancelled -> {
                    null
                }

                is PhotoPick.Refused -> {
                    item.error = pick.message
                    null
                }

                is PhotoPick.Picked -> {
                    PendingPhoto(pick.photo, AttachmentIntent().clientFileId)
                }
            }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            item.error = ChecklistText.PHOTO_UNREADABLE
            null
        }

    /** Envia a foto; a falha guarda a escolha para "Tentar de novo", o sucesso a troca pela resposta e a mostra. */
    private suspend fun send(
        item: ChecklistItemState,
        upload: PendingPhoto,
    ) {
        try {
            val fileId = photos.upload(upload.photo, upload.clientFileId)
            // O item sumiu pelas condições (ou a foto foi trocada) durante o envio: a resposta não volta.
            if (item.pending !== upload) return
            item.clearPhoto()
            item.photoFileId = fileId
            item.error = null
            showPhoto(item)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            if (item.pending === upload) item.error = (e as? ApiError ?: ApiError.Network(e)).userMessage
        }
    }

    /** Baixa a foto do item em memória e a decodifica com teto; uma leitura superada é descartada. */
    private fun showPhoto(item: ChecklistItemState) {
        val fileId = item.photoFileId ?: return
        val mine = ++item.photoGeneration
        item.image = null
        item.photoUnreadable = false
        item.photoLoading = true
        ownScope.launch {
            try {
                val bytes = photos.download(fileId)
                val image = withContext(decoding) { decodeImage(bytes) }
                if (mine == item.photoGeneration) {
                    item.image = image
                    item.photoUnreadable = image == null
                }
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == item.photoGeneration) item.photoUnreadable = true
            } finally {
                if (mine == item.photoGeneration) item.photoLoading = false
            }
        }
    }
}

private fun problemOf(
    item: ChecklistItemState,
    requireAnswers: Boolean,
): String? =
    inputErrorOf(item)
        ?: ChecklistText.REQUIRED.takeIf { requireAnswers && item.definition.required && !item.answered }
        // A resposta só com observação não vai ao servidor (ele a recusaria): a observação se perderia calada.
        ?: ChecklistText.NOTE_NEEDS_ANSWER.takeIf { !item.answered && item.note.isNotBlank() }

/** A recusa do número digitado (vazio não é recusa: é sem resposta). */
private fun inputErrorOf(item: ChecklistItemState): String? =
    when (item.type) {
        ItemType.QUANTITY -> {
            ChecklistText.QUANTITY_INVALID.takeIf { item.input.isNotBlank() && quantityOf(item.input) == null }
        }

        ItemType.NUMBER -> {
            ChecklistText.NUMBER_INVALID.takeIf { item.input.isNotBlank() && numberOf(item.input) == null }
        }

        else -> {
            null
        }
    }

/** A resposta do item com valor, só o campo do tipo; a observação aparada, em branco nula. */
private fun answerOf(item: ChecklistItemState): ChecklistAnswer? {
    val base = ChecklistAnswer(item.key, note = item.note.trim().ifEmpty { null })
    val answer =
        when (item.type) {
            ItemType.CHECK -> base.copy(check = item.check)
            ItemType.QUANTITY -> base.copy(quantity = quantityOf(item.input))
            ItemType.NUMBER -> base.copy(number = numberOf(item.input))
            ItemType.TEXT -> base.copy(text = item.input.trim().ifEmpty { null })
            ItemType.SINGLE_CHOICE -> base.copy(choice = item.choice)
            ItemType.MULTI_CHOICE -> base.copy(choices = item.choices.ifEmpty { null })
            ItemType.PHOTO -> base.copy(photoFileId = item.photoFileId)
        }
    return answer.takeIf { it.hasValue() }
}

private fun ChecklistAnswer.hasValue(): Boolean =
    listOf(check, quantity, number, text, choice, choices, photoFileId).any { it != null }

/** O número digitado, com vírgula ou ponto, normalizado como no servidor (sem zeros à direita); nulo se não for. */
private fun decimalOf(raw: String): BigDecimal? {
    val typed = raw.trim().takeIf(DECIMAL::matches) ?: return null
    val value = BigDecimal(typed.replace(',', '.')).stripTrailingZeros()
    return if (value.scale() < 0) value.setScale(0) else value
}

/** Quantidade de 0 a 999999, com até 3 casas. */
private fun quantityOf(raw: String): BigDecimal? =
    decimalOf(raw)?.takeIf { it.signum() >= 0 && it <= MAX_QUANTITY && it.scale() <= MAX_QUANTITY_SCALE }

/** Número até 9999999999 em módulo, com até 4 casas. */
private fun numberOf(raw: String): BigDecimal? =
    decimalOf(raw)?.takeIf { it.abs() <= MAX_NUMBER && it.scale() <= MAX_NUMBER_SCALE }

/** O número lido em texto de pessoa: `4,5`, `3`. */
private fun decimalText(value: Double): String =
    BigDecimal
        .valueOf(value)
        .stripTrailingZeros()
        .toPlainString()
        .replace('.', ',')

private fun checkOf(value: ChecklistAnswerResponse.Check): ChecklistCheck =
    when (value) {
        ChecklistAnswerResponse.Check.OK -> ChecklistCheck.OK
        ChecklistAnswerResponse.Check.NOT_OK -> ChecklistCheck.NOT_OK
        ChecklistAnswerResponse.Check.NOT_APPLICABLE -> ChecklistCheck.NOT_APPLICABLE
    }

private fun <T> Option<T?>.orNull(): T? = (this as? Option.Some)?.value
