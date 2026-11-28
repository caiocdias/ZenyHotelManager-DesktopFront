package com.zeny.desktop.app.management

import com.zeny.desktop.sdk.model.RoomFeatureResponse

/** Os valores de `kind` da área comum, na ordem em que a tela os oferece. */
internal val AREA_KINDS = listOf("LOBBY", "POOL", "KITCHEN", "HALL", "CORRIDOR", "OTHER")

/** O tipo da área em pt-BR; um valor que esta versão não conhece aparece como "Outro (<valor>)". */
internal fun areaKindLabel(kind: String): String =
    when (kind) {
        "LOBBY" -> "Recepção/Lobby"
        "POOL" -> "Piscina"
        "KITCHEN" -> "Cozinha"
        "HALL" -> "Salão"
        "CORRIDOR" -> "Corredor"
        "OTHER" -> "Outra"
        else -> "Outro ($kind)"
    }

/** A característica em pt-BR: o nome, com "(inativa)" quando foi desativada. */
internal fun featureLabel(feature: RoomFeatureResponse): String =
    if (feature.active) feature.name else "${feature.name} ${RoomRegistryText.INACTIVE_FEATURE}"

/** O papel de sistema da característica em pt-BR; sem papel (ou desconhecido), vazio. */
internal fun featureKeyLabel(key: RoomFeatureResponse.Key?): String =
    when (key) {
        RoomFeatureResponse.Key.VIEW -> "Vista"
        RoomFeatureResponse.Key.ACCESSIBLE -> "Acessível"
        RoomFeatureResponse.Key.CONNECTING -> "Comunicante"
        null -> ""
    }

/** O que a lista de um cadastro diz de si: o prefixo das tags de teste, o rótulo do novo e o aviso de só leitura. */
internal class RegistryListTexts(
    val tag: String,
    val newLabel: String,
    val readOnly: String,
)

/** Os textos de pessoa da área "Gestão", seção "UHs". */
object RoomRegistryText {
    const val SECTION_ROOMS = "UHs"
    const val TAB_ROOMS = "UHs"
    const val TAB_TYPES = "Tipos"
    const val TAB_AREAS = "Áreas"
    const val TAB_FEATURES = "Características"

    const val RETRY = "Tentar de novo"
    const val RELOAD = "Recarregar"
    const val SAVE = "Salvar"
    const val CANCEL = "Cancelar"
    const val EDIT = "Editar"
    const val DEACTIVATE = "Desativar"
    const val REACTIVATE = "Reativar"
    const val SHOW_INACTIVE = "Mostrar inativos"
    const val EMPTY = "Nada cadastrado ainda."
    const val INACTIVE = "Inativo"
    const val INACTIVE_FEATURE = "(inativa)"
    const val SAVING = "Salvando..."
    const val CODE = "Código"
    const val NAME = "Nome"
    const val REQUIRED = "Preencha este campo."

    const val FEATURES_READ_ONLY = "Você pode ver as características, mas não alterá-las."
    const val FEATURE_NEW = "Nova característica"
    const val FEATURE_CREATED = "Característica cadastrada."
    const val FEATURE_SAVED = "Característica salva."
    const val FEATURE_DEACTIVATED = "Característica desativada."
    const val FEATURE_REACTIVATED = "Característica reativada."
    const val FEATURE_KEY = "Papel no sistema"
    const val INVALID_CODE =
        "Use de 1 a 20 letras, números, hífen ou sublinhado, começando por letra ou número."
    const val NAME_TOO_LONG = "O nome pode ter no máximo 80 caracteres."

    const val TYPES_READ_ONLY = "Você pode ver os tipos, mas não alterá-los."
    const val TYPE_NEW = "Novo tipo"
    const val TYPE_CREATED = "Tipo cadastrado."
    const val TYPE_SAVED = "Tipo salvo."
    const val TYPE_DEACTIVATED = "Tipo desativado."
    const val TYPE_REACTIVATED = "Tipo reativado."
    const val TYPE_DESCRIPTION = "Descrição"
    const val BED_SETUP = "Camas"
    const val DISPLAY_ORDER = "Ordem de exibição"
    const val STANDARD_ADULTS = "Adultos (padrão)"
    const val STANDARD_CHILDREN = "Crianças (padrão)"
    const val MAX_ADULTS = "Adultos (máximo)"
    const val MAX_CHILDREN = "Crianças (máximo)"
    const val TYPE_FEATURES = "Características do tipo"
    const val TYPE_DESCRIPTION_TOO_LONG = "A descrição pode ter no máximo 1000 caracteres."
    const val BED_SETUP_TOO_LONG = "As camas podem ter no máximo 200 caracteres."
    const val ADULTS_RANGE = "Informe de 1 a 20 adultos."
    const val CHILDREN_RANGE = "Informe de 0 a 20 crianças."
    const val ORDER_RANGE = "Informe a ordem de 0 a 9999."

    const val AREAS_READ_ONLY = "Você pode ver as áreas, mas não alterá-las."
    const val AREA_NEW = "Nova área"
    const val AREA_CREATED = "Área cadastrada."
    const val AREA_SAVED = "Área salva."
    const val AREA_DEACTIVATED = "Área desativada."
    const val AREA_REACTIVATED = "Área reativada."
    const val AREA_KIND = "Tipo da área"
    const val AREA_DESCRIPTION = "Descrição"
    const val PICK_AREA_KIND = "Escolha o tipo da área."
    const val DESCRIPTION_TOO_LONG = "A descrição pode ter no máximo 500 caracteres."

    const val ROOMS_READ_ONLY = "Você pode ver as UHs, mas não alterá-las."
    const val ROOM_NEW = "Nova UH"
    const val ROOM_CREATED = "UH cadastrada."
    const val ROOM_SAVED = "UH salva."
    const val ROOM_DEACTIVATED = "UH desativada."
    const val ROOM_REACTIVATED = "UH reativada."
    const val ROOM_NUMBER = "Número"
    const val ROOM_TYPE = "Tipo"
    const val ROOM_FLOOR = "Andar ou ala"
    const val ROOM_NOTES = "Observações"
    const val ROOM_FEATURES = "Características da UH"
    const val ALL_TYPES = "Todos os tipos"
    const val FILTER_BY_TYPE = "Filtrar por tipo"
    const val INVALID_NUMBER =
        "Use de 1 a 10 letras, números ou hífen, começando por letra ou número."
    const val PICK_TYPE = "Escolha o tipo da UH."
    const val FLOOR_TOO_LONG = "O andar ou a ala pode ter no máximo 40 caracteres."
    const val NOTES_TOO_LONG = "As observações podem ter no máximo 1000 caracteres."

    fun deactivateQuestion(name: String): String = "Desativar \"$name\"? Nada é apagado; dá para reativar depois."

    fun reactivateQuestion(name: String): String = "Reativar \"$name\"?"
}
