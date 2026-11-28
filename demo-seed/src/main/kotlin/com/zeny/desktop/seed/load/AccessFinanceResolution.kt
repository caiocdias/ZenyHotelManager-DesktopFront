package com.zeny.desktop.seed.load

private fun same(
    a: String,
    b: String,
) = LoadRules.normalized(a) == LoadRules.normalized(b)

private const val INACTIVE_ROLE =
    "A role está desativada no servidor e não concede nada; reative-a no app ou tire-a do usuário novo."

/**
 * O que a fase 2 leu do servidor para as seções de acesso, pessoal e caixa (ativos e inativos), com as buscas pela
 * chave natural sem diferenciar maiúsculas. Só lê o que o arquivo usa: sem a seção, a listagem nem é pedida.
 */
internal class AccessSnapshot(
    private val roles: List<RoleFound>,
    private val users: List<UserFound>,
    private val employees: List<EmployeeFound>,
    private val cashPoints: List<CashPointFound>,
    private val transactionCodes: List<TransactionCodeFound>,
    private val permissions: List<PermissionFound>,
) {
    fun roles(name: String) = roles.filter { same(it.name, name) }

    fun users(login: String) = users.filter { same(it.login, login) }

    /** O colaborador vinculado ao usuário [userId]; sem ele, o do setor [departmentId] com o nome [name]. */
    fun employees(
        userId: String?,
        departmentId: String?,
        name: String,
    ): List<EmployeeFound> {
        val linked = userId?.let { id -> employees.filter { it.userId == id } }.orEmpty()
        return linked.ifEmpty { employees.filter { it.departmentId == departmentId && same(it.name, name) } }
    }

    fun cashPoints(name: String) = cashPoints.filter { same(it.name, name) }

    fun transactionCodes(code: String) = transactionCodes.filter { same(it.code, code) }

    /** A permissão do catálogo pelo código exato: o catálogo diferencia maiúsculas. */
    fun permission(code: String) = permissions.firstOrNull { it.code == code }

    companion object {
        suspend fun read(
            gateway: LoadGateway,
            file: LoadFile,
        ) = AccessSnapshot(
            roles = if (file.roles.isEmpty() && file.users.isEmpty()) emptyList() else gateway.roles(),
            users = if (file.users.isEmpty() && file.employees.isEmpty()) emptyList() else gateway.users(),
            employees = if (file.employees.isEmpty()) emptyList() else gateway.employees(),
            cashPoints = if (file.cashPoints.isEmpty()) emptyList() else gateway.cashPoints(),
            transactionCodes = if (file.transactionCodes.isEmpty()) emptyList() else gateway.transactionCodes(),
            permissions = if (file.roles.isEmpty()) emptyList() else gateway.permissions(),
        )
    }
}

/**
 * A fase 2 das seções de acesso, pessoal e caixa: a role citada por um usuário, o setor e o usuário de um colaborador
 * existem no próprio arquivo ou no servidor, sem ambiguidade; o usuário novo tem as variáveis da senha e do PIN
 * definidas e não recebe role desativada (não concederia nada); o colaborador novo não se vincula a um usuário
 * desativado (o servidor responderia 422); cada concessão cita uma permissão do catálogo (`GET /permissions`) e só as
 * chaves de limite que ela aceita. Roles, usuários, pontos de caixa e códigos têm a chave única no servidor; a
 * delegação (conceder o que o administrador não tem) quem decide é o servidor. As mensagens citam o caminho, nunca o
 * valor.
 */
internal class AccessFinanceResolution(
    private val file: LoadFile,
    private val server: ServerSnapshot,
    private val access: AccessSnapshot,
    private val secrets: LoadSecretsResult.Ok,
) {
    private val errors = LoadErrors()
    private val fileRoles = file.roles.map { LoadRules.normalized(it.name) }.toSet()
    private val fileUsers = file.users.map { LoadRules.normalized(it.login) }.toSet()
    private val fileDepartments = file.departments.map { LoadRules.normalized(it.name) }.toSet()

    fun errors(): List<LoadError> {
        file.roles.forEach(::grants)
        file.users.forEach { u ->
            val created = access.users(u.login).isEmpty()
            val pending = if (created) secrets.missing[LoadRules.normalized(u.login)].orEmpty() else emptyList()
            pending.forEach { errors.add(it.path, it.message) }
            u.roles.forEachIndexed { i, role ->
                val at = "${u.path}.roles[$i]"
                val inFile = LoadRules.normalized(role) in fileRoles
                val found = reference(at, inFile, access.roles(role), "A role", "mais de uma role com este nome")
                if (created && found?.active == false) errors.add(at, INACTIVE_ROLE)
            }
        }
        file.employees.forEach(::employee)
        return errors.toList()
    }

    private fun grants(r: RoleLoad) {
        r.grants.forEachIndexed { i, grant ->
            val at = "${r.path}.grants[$i]"
            val permission = access.permission(grant.permission)
            if (permission == null) {
                errors.add("$at.permission", "A permissão não está no catálogo do servidor (GET /permissions).")
            } else {
                grant.limits.forEachIndexed { j, limit ->
                    if (limit.key !in permission.limitKeys) {
                        errors.add(
                            "$at.limits[$j].key",
                            "A chave de limite não é aceita por esta permissão no catálogo do servidor.",
                        )
                    }
                }
            }
        }
    }

    private fun employee(e: EmployeeLoad) {
        val department =
            reference(
                "${e.path}.department",
                LoadRules.normalized(e.department) in fileDepartments,
                server.departments(e.department),
                "O setor",
                "mais de um setor com este nome",
            )
        val user =
            e.userLogin?.let {
                val inFile = LoadRules.normalized(it) in fileUsers
                reference(
                    "${e.path}.userLogin",
                    inFile,
                    access.users(it),
                    "O usuário",
                    "mais de um usuário com este login",
                )
            }
        val existing = access.employees(user?.id, department?.id, e.name)
        when {
            existing.size > 1 -> {
                errors.add(
                    "${e.path}.name",
                    "Há mais de um colaborador com este nome neste setor no servidor; vincule o usuário (userLogin) " +
                        "ou deixe um só, e rode de novo.",
                )
            }

            existing.isEmpty() && user?.active == false -> {
                errors.add(
                    "${e.path}.userLogin",
                    "O usuário está desativado; o colaborador novo não pode ser vinculado a ele.",
                )
            }
        }
    }

    /** A referência está no arquivo ([inFile]) ou uma vez só no servidor; devolve o registro do servidor, se único. */
    private fun <T> reference(
        path: String,
        inFile: Boolean,
        found: List<T>,
        the: String,
        many: String,
    ): T? {
        if (!inFile && found.isEmpty()) errors.add(path, "$the não está no arquivo nem no servidor.")
        if (!inFile && found.size > 1) errors.add(path, "Há $many no servidor; deixe um só e rode de novo.")
        return found.singleOrNull()
    }
}
