package com.zeny.desktop.seed.load

import java.math.BigDecimal

/**
 * A fase 3 das seções de acesso, pessoal e caixa, depois da governança e da resolução sem erro: roles, usuários,
 * colaboradores, pontos de caixa e códigos de lançamento, cada um criado só se ainda não existe pela chave natural.
 * Nada existente é alterado: nem as concessões de uma role, nem a senha, o PIN ou as roles de um usuário; a divergência
 * vai ao relatório. [departmentId] resolve o setor, inclusive o criado nesta execução.
 */
internal class AccessFinanceWriter(
    private val gateway: LoadGateway,
    private val server: AccessSnapshot,
    private val report: LoadReport,
    private val secrets: LoadSecretsResult.Ok,
    private val departmentId: (String) -> String,
) {
    private val roleIds = mutableMapOf<String, String>()
    private val userIds = mutableMapOf<String, String>()

    suspend fun write(file: LoadFile) {
        file.roles.forEach { at(it.path) { role(it) } }
        file.users.forEach { at(it.path) { user(it) } }
        file.employees.forEach { at(it.path) { employee(it) } }
        file.cashPoints.forEach { at(it.path) { cashPoint(it) } }
        file.transactionCodes.forEach { at(it.path) { transactionCode(it) } }
    }

    private suspend fun role(r: RoleLoad) {
        val found = server.roles(r.name).singleOrNull()
        roleIds[key(r.name)] =
            if (found == null) {
                gateway.createRole(r).also { report.created(r.path) }
            } else {
                found.id.also { existing(r.path, grantsOf(found) != grantsOf(r), found.active) }
            }
    }

    private suspend fun user(u: UserLoad) {
        val found = server.users(u.login).singleOrNull()
        userIds[key(u.login)] =
            if (found == null) {
                val login = key(u.login)
                val roles = u.roles.map { roleIds[key(it)] ?: server.roles(it).single().id }
                gateway
                    .createUser(u.login, u.name, secrets.passwords.getValue(login), secrets.pins[login], roles)
                    .also { report.created(u.path) }
            } else {
                found.id.also { existing(u.path, differs = false, found.active) }
            }
    }

    private suspend fun employee(e: EmployeeLoad) {
        val departmentId = departmentId(e.department)
        val userId = e.userLogin?.let { userIds[key(it)] ?: server.users(it).single().id }
        val found = server.employees(userId, departmentId, e.name).singleOrNull()
        if (found == null) {
            gateway.createEmployee(EmployeeWrite(departmentId, e.name, e.position, e.email, e.phone, userId))
            report.created(e.path)
        } else {
            existing(e.path, userId != null && found.userId != userId, found.active)
        }
    }

    private suspend fun cashPoint(c: CashPointLoad) {
        val found = server.cashPoints(c.name).singleOrNull()
        if (found == null) {
            gateway.createCashPoint(c)
            report.created(c.path)
        } else {
            existing(c.path, found.blindClose != c.blindClose, found.active)
        }
    }

    private suspend fun transactionCode(t: TransactionCodeLoad) {
        val found = server.transactionCodes(t.code).singleOrNull()
        if (found == null) {
            gateway.createTransactionCode(t)
            report.created(t.path)
        } else {
            val differs =
                found.name != t.name ||
                    found.kind != t.kind ||
                    found.revenueGroup != t.revenueGroup ||
                    found.serviceChargeApplies != t.serviceChargeApplies ||
                    plain(found.serviceChargeRate) != plain(t.serviceChargeRate) ||
                    found.fiscalClassification != t.fiscalClassification
            existing(t.path, differs, found.active)
        }
    }

    /** O item existente fica como está: a divergência e o estado desativado só vão ao relatório. */
    private fun existing(
        path: String,
        differs: Boolean,
        active: Boolean,
    ) = when {
        differs -> report.differs(path)
        !active -> report.inactive(path)
        else -> report.existed(path)
    }
}

private fun key(naturalKey: String) = LoadRules.normalized(naturalKey)

/** O decimal sem zeros à direita, para comparar `10.5` lido do arquivo com `10.50` lido do servidor. */
private fun plain(value: BigDecimal?) = value?.stripTrailingZeros()?.toPlainString()

/** As concessões como conjunto comparável: a ordem das concessões e dos limites não conta. */
private fun grantsOf(role: RoleFound) =
    role.grants
        .map { g ->
            Triple(g.permission, g.scope, g.limits.map { Triple(it.key, plain(it.max), it.unlimited) }.toSet())
        }.toSet()

private fun grantsOf(role: RoleLoad) =
    grantsOf(
        RoleFound(
            id = "",
            name = role.name,
            grants =
                role.grants.map { g ->
                    GrantFound(g.permission, g.scope, g.limits.map { LimitFound(it.key, it.max, it.unlimited) })
                },
            active = true,
        ),
    )
