package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.RoomFeatureInput
import com.zeny.desktop.sdk.model.RoomFeatureResponse
import kotlinx.coroutines.CoroutineScope

internal const val FEATURE_CODE = "code"
internal const val FEATURE_NAME = "name"

/** O código do contrato: `[A-Za-z0-9][A-Za-z0-9_-]{0,19}`; vale também para o código do tipo de UH. */
internal val REGISTRY_CODE = Regex("""^[A-Za-z0-9][A-Za-z0-9_-]{0,19}$""")

/** O tamanho máximo do nome nos quatro cadastros. */
internal const val REGISTRY_NAME_MAX = 80

/**
 * A aba "Características" da seção "UHs": código e nome. O código é único (`409 ROOM_FEATURE_CODE_ALREADY_IN_USE`
 * marca o campo `code`). O código fora do padrão e o nome vazio ou com mais de 80 caracteres ficam marcados no campo,
 * sem ir à rede e sem o valor digitado na mensagem.
 */
class RoomFeaturesState(
    private val source: RoomRegistrySource,
    scope: CoroutineScope,
    permissions: Set<String>,
) : RegistryListState<RoomFeatureResponse, RoomFeatureInput>(
        scope,
        permissions,
        ROOMS_REGISTRY_MANAGE,
        setOf(FEATURE_CODE, FEATURE_NAME),
        mapOf("ROOM_FEATURE_CODE_ALREADY_IN_USE" to FEATURE_CODE),
    ) {
    var code by mutableStateOf("")
    var name by mutableStateOf("")

    override val createdText = RoomRegistryText.FEATURE_CREATED
    override val savedText = RoomRegistryText.FEATURE_SAVED
    override val deactivatedText = RoomRegistryText.FEATURE_DEACTIVATED
    override val reactivatedText = RoomRegistryText.FEATURE_REACTIVATED

    init {
        reload()
    }

    override suspend fun fetchAll(): List<RoomFeatureResponse> = source.features()

    override suspend fun fetchOne(id: String): RegistryVersion<RoomFeatureResponse> = source.feature(id)

    override suspend fun create(input: RoomFeatureInput): RegistryVersion<RoomFeatureResponse> =
        source.createFeature(input)

    override suspend fun update(
        id: String,
        input: RoomFeatureInput,
        etag: String,
    ): RegistryVersion<RoomFeatureResponse> = source.updateFeature(id, input, etag)

    override suspend fun setActive(
        item: RoomFeatureResponse,
        active: Boolean,
    ): RoomFeatureResponse =
        if (active) source.reactivateFeature(item.id.toString()) else source.deactivateFeature(item.id.toString())

    override fun idOf(item: RoomFeatureResponse): String = item.id.toString()

    override fun isActive(item: RoomFeatureResponse): Boolean = item.active

    override fun nameOf(item: RoomFeatureResponse): String = item.name

    override fun fill(item: RoomFeatureResponse?) {
        code = item?.code.orEmpty()
        name = item?.name.orEmpty()
    }

    override fun checked(errors: MutableMap<String, String>): RoomFeatureInput? {
        val typedCode = code.trim()
        val typedName = name.trim()
        if (!REGISTRY_CODE.matches(typedCode)) errors[FEATURE_CODE] = RoomRegistryText.INVALID_CODE
        if (typedName.isEmpty()) {
            errors[FEATURE_NAME] = RoomRegistryText.REQUIRED
        } else if (typedName.length > REGISTRY_NAME_MAX) {
            errors[FEATURE_NAME] = RoomRegistryText.NAME_TOO_LONG
        }
        return if (errors.isEmpty()) RoomFeatureInput(typedCode, typedName) else null
    }
}
