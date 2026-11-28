package com.zeny.desktop.seed.people

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.SeedFailure
import com.zeny.desktop.seed.cli.Secret
import com.zeny.desktop.seed.cli.SeedConfig
import com.zeny.desktop.seed.data.DemoRole
import com.zeny.desktop.seed.data.SeedItem
import com.zeny.desktop.seed.data.SeedReport
import com.zeny.desktop.seed.data.UserSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.security.SecureRandom

/** Senhas provisórias aleatórias, com maiúscula, minúscula, dígito e símbolo. */
object ProvisionalPasswords {
    private const val LENGTH = 24
    private const val UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val LOWER = "abcdefghijkmnopqrstuvwxyz"
    private const val DIGITS = "23456789"
    private const val SYMBOLS = "!@#%^&*-_=+"
    private val random = SecureRandom()

    fun next(): Secret {
        val classes = listOf(UPPER, LOWER, DIGITS, SYMBOLS)
        val all = classes.joinToString("")
        val chars =
            classes.map { it.pick() } + List(LENGTH - classes.size) { all.pick() }
        return Secret(chars.shuffled(random).joinToString(""))
    }

    private fun String.pick() = this[random.nextInt(length)]
}

/** Fecha a sessão (saída em melhor esforço e liberação do cliente), também na falha. */
@Suppress("TooGenericExceptionCaught", "SwallowedException") // a saída é melhor esforço: sem sessão ou sem rede, segue
internal suspend fun SessionPort.shutDown() {
    try {
        // NonCancellable: com a corrotina já cancelada, o logout no servidor ainda tem de sair
        withContext(NonCancellable) { signOut() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // nada a encerrar
    } finally {
        close()
    }
}

/**
 * Abre a sessão do administrador: re-execução entra com a nova senha, a primeira troca a inicial por ela. Sem a nova
 * senha quando o servidor exige a troca, a falha cita [newPasswordHint] (de onde o programa a lê).
 */
class AdminSignIn<S : SessionPort>(
    private val sessions: SessionFactory<S>,
) {
    suspend fun open(config: SeedConfig): S =
        open(config.adminLogin, config.adminPassword, config.adminNewPassword, SEED_NEW_PASSWORD_HINT)

    suspend fun open(
        login: String,
        password: Secret,
        newPassword: Secret?,
        newPasswordHint: String,
    ): S {
        val session = sessions.open()
        var handedOver = false
        try {
            signInOrChange(session, Credentials(login, password, newPassword, newPasswordHint))
            handedOver = true
            return session
        } finally {
            if (!handedOver) session.shutDown()
        }
    }

    private class Credentials(
        val login: String,
        val password: Secret,
        val newPassword: Secret?,
        val newPasswordHint: String,
    )

    private suspend fun signInOrChange(
        session: S,
        credentials: Credentials,
    ) {
        val new = credentials.newPassword
        if (new != null && enteredWithNew(session, credentials.login, new)) return
        when (session.signIn(credentials.login, credentials.password)) {
            SignIn.Active -> Unit
            SignIn.MustChangePassword -> changeInitial(session, credentials)
            SignIn.InvalidCredentials -> throw SeedFailure(REJECTED)
            SignIn.Locked -> throw SeedFailure(LOCKED)
        }
    }

    private suspend fun enteredWithNew(
        session: S,
        login: String,
        new: Secret,
    ): Boolean =
        when (session.signIn(login, new)) {
            SignIn.Active -> true
            SignIn.Locked -> throw SeedFailure(LOCKED)
            SignIn.MustChangePassword -> throw SeedFailure(NEW_STILL_PROVISIONAL)
            SignIn.InvalidCredentials -> false
        }

    private suspend fun changeInitial(
        session: S,
        credentials: Credentials,
    ) {
        val new =
            credentials.newPassword
                ?: throw SeedFailure("O administrador precisa trocar a senha: informe ${credentials.newPasswordHint}.")
        session.changePassword(credentials.password, new)
    }

    private companion object {
        const val SEED_NEW_PASSWORD_HINT = "--admin-new-password (ou ZENY_SEED_ADMIN_NEW_PASSWORD)"
        const val NEW_STILL_PROVISIONAL =
            "A senha nova do administrador ainda é provisória no servidor; " +
                "troque-a pelo app ou redefina-a e rode de novo."
        const val REJECTED = "Login ou senha do administrador recusados."
        const val LOCKED = "A conta do administrador está bloqueada por tentativas; espere e tente de novo."
    }
}

/** Garante os usuários da demo com as senhas pedidas e o PIN do Gerente; segura para re-execução. */
class UserSeeder(
    private val users: UserGateway,
    private val sessions: SessionFactory<SessionPort>,
    private val report: SeedReport,
) {
    suspend fun seed(
        specs: List<UserSpec>,
        passwords: Map<DemoRole, Secret>,
        managerPin: Secret,
    ) {
        val roleIds = users.roleIdsByTemplate()
        val receptionDemoRoleIds =
            listOf(
                ensureDemoRole(
                    DEPARTMENTS_ROLE_NAME,
                    DEPARTMENTS_ROLE_DESCRIPTION,
                    DEPARTMENTS_ROLE_GRANTS,
                    "Não foi possível garantir o perfil de consulta de setores da recepção.",
                ),
                ensureDemoRole(
                    CLEANING_TYPES_ROLE_NAME,
                    CLEANING_TYPES_ROLE_DESCRIPTION,
                    CLEANING_TYPES_ROLE_GRANTS,
                    "Não foi possível garantir o perfil de consulta de tipos de limpeza da recepção.",
                ),
            )
        for (spec in specs) {
            val password = passwords[spec.role] ?: throw SeedFailure("Falta a senha do usuário ${spec.login}.")
            val roleId =
                roleIds[spec.role.template]
                    ?: throw SeedFailure("O servidor não tem o modelo de perfil ${spec.role.template}.")
            val demo = if (spec.role == DemoRole.RECEPTIONIST) receptionDemoRoleIds else emptyList()
            seedOne(spec, password, listOf(roleId) + demo, managerPin)
        }
    }

    /**
     * Garante, uma vez por execução, uma role de demo da recepção (PF-01 e PF-07: o perfil de demo amplia o modelo
     * com uma leitura); o corpo do erro não vai à mensagem.
     */
    private suspend fun ensureDemoRole(
        name: String,
        description: String,
        grants: Map<String, String>,
        failure: String,
    ): String {
        val ensured =
            try {
                users.ensureRole(name, description, grants)
            } catch (_: ApiError) {
                throw SeedFailure(failure)
            }
        if (ensured.created) report.created(SeedItem.ROLE) else report.kept(SeedItem.ROLE)
        return ensured.id
    }

    private suspend fun seedOne(
        spec: UserSpec,
        password: Secret,
        roleIds: List<String>,
        managerPin: Secret,
    ) {
        val pin = managerPin.takeIf { spec.role == DemoRole.MANAGER }
        val existing = users.findUser(spec.login)
        if (existing == null) {
            val provisional = ProvisionalPasswords.next()
            users.createUser(spec.login, spec.name, provisional, roleIds, pin)
            report.created(SeedItem.USER)
            complete(spec.login, password, provisional)
            return
        }
        report.kept(SeedItem.USER)
        if (!existing.active) users.reactivate(existing.id)
        val missing = roleIds.filter { it !in existing.roleIds }
        if (missing.isNotEmpty()) users.setRoles(existing.id, (existing.roleIds + missing).toList())
        if (!verified(spec.login, password)) {
            val provisional = ProvisionalPasswords.next()
            users.resetPassword(existing.id, provisional)
            complete(spec.login, password, provisional)
        }
        if (pin != null) users.resetPin(existing.id, pin)
    }

    /** Entra com a senha pedida numa sessão própria; `false` se foi recusada ou a conta está bloqueada. */
    private suspend fun verified(
        login: String,
        password: Secret,
    ): Boolean =
        withSession { session ->
            when (session.signIn(login, password)) {
                SignIn.Active -> true
                SignIn.InvalidCredentials, SignIn.Locked -> false
                SignIn.MustChangePassword -> false
            }
        }

    /** Com a senha provisória, troca pela pedida e confere que ela entra. */
    private suspend fun complete(
        login: String,
        password: Secret,
        provisional: Secret,
    ) {
        withSession { session ->
            if (session.signIn(login, provisional) != SignIn.MustChangePassword) {
                throw SeedFailure("Não foi possível entrar com a senha provisória do usuário $login.")
            }
            session.changePassword(provisional, password)
        }
        val ok = withSession { it.signIn(login, password) == SignIn.Active }
        if (!ok) throw SeedFailure("O usuário $login não entrou com a senha definida.")
    }

    private suspend fun <T> withSession(block: suspend (SessionPort) -> T): T {
        val session = sessions.open()
        try {
            return block(session)
        } finally {
            session.shutDown()
        }
    }

    private companion object {
        const val DEPARTMENTS_ROLE_NAME = "Consulta de setores (demo)"
        const val DEPARTMENTS_ROLE_DESCRIPTION = "Leitura de setores para os recados da recepção (pedido PF-01)."
        val DEPARTMENTS_ROLE_GRANTS = mapOf("staff.employees.read" to "ALL")
        const val CLEANING_TYPES_ROLE_NAME = "Consulta de tipos de limpeza (demo)"
        const val CLEANING_TYPES_ROLE_DESCRIPTION =
            "Leitura de tipos de limpeza para a avulsa da recepção (pedido PF-07)."
        val CLEANING_TYPES_ROLE_GRANTS = mapOf("housekeeping.config.read" to "ALL")
    }
}
