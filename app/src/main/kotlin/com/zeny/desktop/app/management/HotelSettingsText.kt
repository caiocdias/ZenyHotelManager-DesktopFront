package com.zeny.desktop.app.management

import com.zeny.desktop.sdk.model.HotelRequest

/** Os textos de pessoa da área "Gestão", seção "Hotel". */
object HotelSettingsText {
    const val AREA = "Gestão"
    const val UNAVAILABLE = "Gestão indisponível nesta conexão."
    const val NO_SECTION = "Nenhuma seção de gestão disponível para o seu perfil."
    const val SECTION_HOTEL = "Hotel"
    const val TAB_DATA = "Dados"
    const val TAB_POLICIES = "Políticas"
    const val TAB_PARAMETERS = "Parâmetros"
    const val TAB_TAXES = "Taxas"
    const val COMING_SOON = "Esta aba chega na próxima versão."

    const val RETRY = "Tentar de novo"
    const val RELOAD = "Recarregar"
    const val SAVE = "Salvar"
    const val SAVED = "Dados do hotel salvos."
    const val READ_ONLY = "Você pode ver os dados do hotel, mas não alterá-los."

    const val TRADE_NAME = "Nome fantasia"
    const val LEGAL_NAME = "Razão social"
    const val CNPJ = "CNPJ"
    const val CADASTUR = "Cadastur"
    const val MUNICIPAL_REGISTRATION = "Inscrição municipal"
    const val TAX_REGIME = "Regime tributário"
    const val TIMEZONE = "Fuso horário"
    const val STREET = "Logradouro"
    const val NUMBER = "Número"
    const val COMPLEMENT = "Complemento"
    const val DISTRICT = "Bairro"
    const val CITY = "Cidade"
    const val STATE = "UF"
    const val POSTAL_CODE = "CEP"
    const val IBGE_CITY_CODE = "Código IBGE do município"

    const val LOGO = "Logotipo"
    const val CHOOSE_LOGO = "Escolher logotipo"
    const val LOGO_NONE = "Sem logotipo."
    const val LOGO_CURRENT = "O hotel tem um logotipo."
    const val LOGO_CHOSEN = "Novo logotipo enviado; salve para aplicar."
    const val LOGO_EXTENSION = "Escolha uma imagem png, jpg, jpeg ou webp."
    const val LOGO_UNREADABLE = "Não foi possível ler o arquivo escolhido."
    const val LOGO_TOO_LARGE = "O logotipo pode ter no máximo 2 MB."
    const val LOGO_EMPTY = "O arquivo escolhido está vazio."
    const val LOGO_NOT_IMAGE = "O arquivo escolhido não é uma imagem png, jpg ou webp."

    const val REQUIRED = "Preencha este campo."
    const val INVALID_STATE = "Informe a sigla de um estado, como RS."
    const val PICK_TAX_REGIME = "Escolha o regime tributário."

    fun taxRegime(regime: HotelRequest.TaxRegime): String =
        when (regime) {
            HotelRequest.TaxRegime.SIMPLES_NACIONAL -> "Simples Nacional"
            HotelRequest.TaxRegime.LUCRO_PRESUMIDO -> "Lucro presumido"
            HotelRequest.TaxRegime.LUCRO_REAL -> "Lucro real"
        }
}
