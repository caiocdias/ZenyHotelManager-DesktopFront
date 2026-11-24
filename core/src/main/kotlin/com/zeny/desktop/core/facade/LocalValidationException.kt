package com.zeny.desktop.core.facade

/**
 * A recusa local de uma fachada, antes de ir à rede: id inválido, campo fora do enum, motivo em branco ou longo,
 * perfil unificado com ele mesmo, sobrevivente sem `ETag`. A mensagem nunca traz dado do hóspede. É uma
 * `IllegalArgumentException`, então quem captura o tipo antigo continua funcionando; quem precisa distinguir a recusa
 * local de outro erro de argumento captura só este tipo.
 */
class LocalValidationException(
    message: String,
) : IllegalArgumentException(message)
