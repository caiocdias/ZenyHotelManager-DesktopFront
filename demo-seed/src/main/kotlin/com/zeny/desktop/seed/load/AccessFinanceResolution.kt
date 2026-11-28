package com.zeny.desktop.seed.load

private fun same(
    a: String,
    b: String,
) = LoadRules.normalized(a) == LoadRules.normalized(b)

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
        )
    }
}

/**
 * A fase 2 das seções de acesso, pessoal e caixa: a role citada por um usuário, o setor e o usuário de um colaborador
 * existem no próprio arquivo ou no servidor, sem ambiguidade; o colaborador novo não se vincula a um usuário
 * desativado (o servidor responderia 422). Roles, usuários, pontos de caixa e códigos têm a chave única no servidor;
 * a concessão e o limite de cada role, quem decide é o servidor. As mensagens citam o caminho, nunca o valor.
 */
internal class AccessFinanceResolution(
    private val file: LoadFile,
    private val server: ServerSnapshot,
    private val access: AccessSnapshot,
) {
    private val errors = LoadErrors()
    private val fileRoles = file.roles.map { LoadRules.normalized(it.name) }.toSet()
    private val fileUsers = file.users.map { LoadRules.normalized(it.login) }.toSet()
    private val fileDepartments = file.departments.map { LoadRules.normalized(it.name) }.toSet()

    fun errors(): List<LoadError> {
        file.users.forEach { u ->
            u.roles.forEachIndexed { i, role ->
                val inFile = LoadRules.normalized(role) in fileRoles
                reference("${u.path}.roles[$i]", inFile, access.roles(role), "A role", "mais de uma role com este nome")
            }
        }
        file.employees.forEach(::employee)
        return errors.toList()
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
