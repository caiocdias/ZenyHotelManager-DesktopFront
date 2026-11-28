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

    const val POLICIES_SAVED = "Políticas do hotel salvas."
    const val INVALID_TIME = "Use o horário no formato HH:mm, como 14:00."
    const val INVALID_NUMBER = "Digite um número inteiro, sem sinal."
    const val NEGATIVE_FEE = "O preço não pode ser negativo."
    const val CHECK_IN_TIME = "Horário de check-in"
    const val CHECK_OUT_TIME = "Horário de check-out"
    const val CLEANING_WINDOW = "Janela de arrumação (minutos)"
    const val EARLY_CHECK_IN = "Check-in antecipado (early)"
    const val LATE_CHECK_OUT = "Check-out tardio (late)"
    const val LIMIT_TIME = "Horário limite"
    const val FEE = "Preço (R$)"
    const val CHILD_MAX_AGE = "Idade limite de criança"
    const val CHILD_AGE_BANDS = "Faixas etárias de criança"
    const val BAND_LABEL = "Nome da faixa"
    const val BAND_MIN = "Idade mínima"
    const val BAND_MAX = "Idade máxima"
    const val ADD_BAND = "Acrescentar faixa"
    const val REMOVE_BAND = "Remover"
    const val STAY_TEXT = "Texto da estadia"
    const val ADDITIONAL_TEXT = "Texto adicional das confirmações"
    const val POLICIES_READ_ONLY = "Você pode ver as políticas do hotel, mas não alterá-las."

    const val OPERATIONAL_SAVED = "Parâmetros do hotel salvos."
    const val OPERATIONAL_READ_ONLY = "Você pode ver os parâmetros do hotel, mas não alterá-los."
    const val END_OF_DAY_TIME = "Horário do fechamento do dia"
    const val END_OF_DAY_NOTICE =
        "Mudar este horário muda quando o dia fecha sozinho: antes de 12:00 é a madrugada seguinte à data " +
            "operacional; de 12:00 em diante é o próprio dia operacional."
    const val LOST_AND_FOUND_DAYS = "Guarda de achados e perdidos (dias)"
    const val ALERT_LEAD_HOURS = "Aviso da pré-reserva antes do vencimento (horas)"
    const val EXPIRY_HOURS = "Validade da pré-reserva (horas)"

    const val TAXES_SAVED = "Taxas do hotel salvas."
    const val TAXES_READ_ONLY = "Você pode ver as taxas do hotel, mas não alterá-las."
    const val INVALID_PERCENT = "Digite um percentual como 10 ou 10,5."
    const val SERVICE_CHARGE_RATE = "Taxa de serviço padrão (%)"
    const val ISS_RATE = "ISS (%)"
    const val TOURISM_FEE = "Taxa de turismo por pessoa-noite (R$)"
    const val TOURISM_FEE_HINT = "Deixe vazio para não cobrar."

    fun taxRegime(regime: HotelRequest.TaxRegime): String =
        when (regime) {
            HotelRequest.TaxRegime.SIMPLES_NACIONAL -> "Simples Nacional"
            HotelRequest.TaxRegime.LUCRO_PRESUMIDO -> "Lucro presumido"
            HotelRequest.TaxRegime.LUCRO_REAL -> "Lucro real"
        }
}
