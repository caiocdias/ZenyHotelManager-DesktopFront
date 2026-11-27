package com.zeny.desktop.app.checklists

import com.zeny.desktop.core.facade.PhotoUpload
import com.zeny.desktop.sdk.model.ChecklistAnswerResponse
import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistSectionDto
import com.zeny.desktop.sdk.model.ChecklistVersionResponse
import com.zeny.desktop.sdk.model.ChoiceOptionDto
import com.zeny.desktop.sdk.model.ItemConditionDto
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlin.uuid.Uuid

internal const val PHOTO_ID = "0190a000-0000-7000-8000-000000000001"
internal const val OTHER_PHOTO_ID = "0190a000-0000-7000-8000-000000000002"

@Suppress("LongParameterList") // os campos do item que os testes variam
internal fun item(
    key: String,
    type: ChecklistItemDto.Type,
    required: Boolean = false,
    options: List<String> = emptyList(),
    unit: String? = null,
    visibleWhen: Pair<String, String>? = null,
): ChecklistItemDto =
    ChecklistItemDto(
        actions = emptyList(),
        key = key,
        label = "Rótulo $key",
        options = options.map { ChoiceOptionDto(label = "Opção $it", value = it) },
        required = required,
        type = type,
        unit = unit?.let { Option.Some(it) } ?: Option.Undefined,
        visibleWhen =
            visibleWhen?.let { Option.Some(ItemConditionDto(answer = it.second, itemKey = it.first)) }
                ?: Option.Undefined,
    )

internal fun version(vararg sections: Pair<String, List<ChecklistItemDto>>): ChecklistVersionResponse =
    ChecklistVersionResponse(
        applicability = emptyList(),
        context = ChecklistVersionResponse.Context.OTHER,
        id = Uuid.parse("0190a000-0000-7000-8000-0000000000aa"),
        name = "Vistoria",
        number = 1,
        publishedAt = "2026-11-27T10:00:00Z",
        sections = sections.map { (title, items) -> ChecklistSectionDto(items = items, title = title) },
        templateId = Uuid.parse("0190a000-0000-7000-8000-0000000000bb"),
    )

internal fun versionOf(vararg items: ChecklistItemDto): ChecklistVersionResponse = version("Geral" to items.toList())

@Suppress("LongParameterList") // um campo por tipo de item, como na resposta do contrato
internal fun answer(
    key: String,
    type: ChecklistAnswerResponse.ItemType,
    check: ChecklistAnswerResponse.Check? = null,
    quantity: Double? = null,
    number: Double? = null,
    text: String? = null,
    choice: String? = null,
    choices: List<String> = emptyList(),
    photoFileId: String? = null,
    photoMissing: Boolean = false,
    note: String? = null,
): ChecklistAnswerResponse =
    ChecklistAnswerResponse(
        answeredAt = "2026-11-27T10:05:00Z",
        check = some(check),
        choice = some(choice),
        choices = choices,
        itemKey = key,
        itemType = type,
        note = some(note),
        number = some(number),
        photoFileId = some(photoFileId?.let(Uuid::parse)),
        photoMissing = photoMissing,
        quantity = some(quantity),
        text = some(text),
    )

private fun <T> some(value: T?): Option<T?> = if (value == null) Option.Undefined else Option.Some(value)

/** A porta falsa da foto: a escolha preparada, o envio e o download controlados pelo teste. */
internal class FakePhotoPort : PhotoPort {
    val picks = ArrayDeque<PhotoPick>()
    val uploads = mutableListOf<String>()
    val downloads = mutableListOf<String>()
    var pickCount = 0
    var nextUpload: CompletableDeferred<String>? = null
    val stored = mutableMapOf<String, ByteArray>()

    override suspend fun pick(): PhotoPick {
        pickCount++
        return picks.removeFirstOrNull() ?: PhotoPick.Cancelled
    }

    override suspend fun upload(
        photo: PhotoUpload,
        clientFileId: String,
    ): String {
        uploads += clientFileId
        return nextUpload?.await() ?: PHOTO_ID
    }

    override suspend fun download(fileId: String): ByteArray {
        downloads += fileId
        return stored[fileId] ?: error("foto inexistente")
    }
}
