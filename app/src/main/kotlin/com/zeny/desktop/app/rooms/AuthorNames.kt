package com.zeny.desktop.app.rooms

import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.facade.UserNames
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val USERS_READ = "iam.users.read"

internal const val SYSTEM_AUTHOR = "Sistema"
internal const val OTHER_AUTHOR = "Outro usuário"

/** A leitura dos nomes dos usuários (id → nome) de que o [AuthorNames] precisa; exige `iam.users.read`. */
fun interface UserNamesSource {
    suspend fun userNames(): UserNames
}

/**
 * O autor de uma mudança ou observação como a tela o mostra, nunca o id: sem autor, [SYSTEM_AUTHOR]; o [user] da
 * casca, o nome que ela já leu; com `iam.users.read`, o nome lido de `GET /api/v1/users`; sem a permissão, ou com a
 * leitura falhando, [OTHER_AUTHOR]. Uma instância por área e sessão, compartilhada pelo histórico e pelas
 * divergências: os nomes são lidos uma vez, na primeira necessidade, e a falha não se repete a cada linha (a
 * leitura cancelada, sim, porque não chegou ao fim). Os nomes nunca vão ao [toString].
 */
class AuthorNames(
    private val source: UserNamesSource,
    permissions: Set<String>,
    private val user: SessionUser?,
) {
    private val canReadNames = USERS_READ in permissions
    private val lock = Mutex()
    private var read = false
    private var names: UserNames? = null

    suspend fun authorOf(userId: String?): String =
        when {
            userId == null -> SYSTEM_AUTHOR
            userId == user?.id -> user.name
            !canReadNames -> OTHER_AUTHOR
            else -> names()?.nameOf(userId) ?: OTHER_AUTHOR
        }

    override fun toString(): String = "AuthorNames(canReadNames=$canReadNames, read=$read)"

    private suspend fun names(): UserNames? =
        lock.withLock {
            if (!read) {
                names =
                    try {
                        source.userNames()
                    } catch (
                        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                    ) {
                        currentCoroutineContext().ensureActive()
                        null
                    }
                read = true
            }
            names
        }
}
