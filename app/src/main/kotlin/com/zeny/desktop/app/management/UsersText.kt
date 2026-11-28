package com.zeny.desktop.app.management

import com.zeny.desktop.app.account.AccessText
import com.zeny.desktop.sdk.model.UserResponse
import de.quati.kotlin.util.Option
import java.time.ZoneId

/** Os textos da seção "Usuários", do formulário, da redefinição de senha e PIN e das sessões do usuário. */
object UsersText {
    const val SECTION_USERS = "Usuários"
    const val READ_ONLY = "Você pode ver os usuários, mas não alterá-los."
    const val NEW = "Novo usuário"
    const val VIEW = "Ver"
    const val EMPTY = "Nenhum usuário."
    const val NO_ROLES = "Sem perfis"

    const val ADMINISTRATOR = "administrador"
    const val PIN_SET = "PIN definido"
    const val PASSWORD_PENDING = "troca de senha pendente"
    const val INACTIVE_MARK = "(inativo)"

    const val CREATED = "Usuário criado."
    const val SAVED_NAME = "Nome salvo."
    const val SAVED_ROLES = "Perfis salvos."
    const val DEACTIVATED = "Usuário desativado."
    const val REACTIVATED = "Usuário reativado."
    const val PASSWORD_RESET_DONE = "Senha redefinida. A pessoa troca a senha no próximo login."
    const val PIN_RESET_DONE = "PIN redefinido."

    const val EDITOR_NEW = "Novo usuário"
    const val EDITOR_EDIT = "Usuário"
    const val LOGIN = "Login"
    const val NAME = "Nome"
    const val PASSWORD = "Senha provisória"
    const val PASSWORD_CONFIRM = "Confirme a senha"
    const val PIN = "PIN (opcional)"
    const val PIN_CONFIRM = "Confirme o PIN"
    const val ROLES = "Perfis"
    const val ROLES_READ_ONLY = "Sem acesso à lista de perfis: os perfis do usuário aparecem só para leitura."
    const val SAVE_NAME = "Salvar nome"
    const val SAVE_ROLES = "Salvar perfis"
    const val CREATE = "Criar usuário"
    const val CLOSE = "Fechar"

    const val RESET_PASSWORD = "Redefinir senha"
    const val RESET_PIN = "Redefinir PIN"
    const val NEW_PASSWORD = "Senha nova"
    const val NEW_PIN = "PIN novo"
    const val CONFIRM = "Confirmar"

    const val LOGIN_INVALID = "O login deve ter de 3 a 100 caracteres, com letras, números e . _ @ + -, sem espaços."
    const val NAME_REQUIRED = "Informe o nome do usuário."
    const val NAME_TOO_LONG = "O nome pode ter no máximo 200 caracteres."
    const val PASSWORD_INVALID = "A senha deve ter de 12 a 128 caracteres."
    const val PASSWORD_MISMATCH = "A confirmação da senha não confere."
    const val PIN_INVALID = "O PIN deve ter de 4 a 8 dígitos."
    const val PIN_MISMATCH = "A confirmação do PIN não confere."
    const val TOO_MANY_ROLES = "Um usuário pode ter no máximo 50 perfis."

    const val SESSIONS = "Sessões"
    const val SESSIONS_EMPTY = "Nenhuma sessão ativa."
    const val REVOKE = "Revogar"
    const val REVOKED = "Sessão revogada."
    const val THIS_SESSION = AccessText.THIS_SESSION

    fun lockedUntil(
        iso: String,
        zone: ZoneId?,
    ): String = "bloqueado até ${AccessText.dateTime(iso, zone)}"

    fun deactivateQuestion(name: String): String = "Desativar o usuário \"$name\"? Ele deixa de poder entrar."

    fun reactivateQuestion(name: String): String = "Reativar o usuário \"$name\"?"

    fun resetTitle(
        kind: SecretKind,
        name: String,
    ): String = "${if (kind == SecretKind.PASSWORD) RESET_PASSWORD else RESET_PIN}: $name"

    fun sessionsTitle(name: String): String = "Sessões de $name"

    fun revokeQuestion(device: String): String =
        "Revogar a sessão de \"$device\"? Esse dispositivo precisa entrar de novo."
}

/** O texto do `lockedUntil` do usuário, ou `null` quando ele não está bloqueado. */
internal fun UserResponse.lockedUntilIso(): String? = (lockedUntil as? Option.Some)?.value?.takeIf { it.isNotBlank() }
