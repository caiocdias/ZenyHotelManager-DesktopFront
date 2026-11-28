package com.zeny.desktop.seed.load

import java.math.BigDecimal

/**
 * Lê as seções de acesso (roles, usuários, colaboradores) e de caixa (pontos de caixa, códigos de lançamento), com as
 * regras do contrato conferidas localmente. Os erros vão para os [Fields]; o item lido só vale sem erro no arquivo. As
 * mensagens nunca ecoam login, nome de pessoa nem o valor de um campo.
 */
internal object AccessFinanceSections {
    private const val ROLE_NAME_MAX = 100
    private const val DESCRIPTION_MAX = 500
    private const val PERMISSION_MAX = 100
    private const val LIMIT_KEY_MAX = 100
    private const val USER_NAME_MAX = 200
    private const val EMPLOYEE_NAME_MAX = 120
    private const val POSITION_MAX = 80
    private const val NAME_MAX = 80
    private const val FISCAL_MAX = 60
    private const val RATE_RULE = "Use pontos percentuais de 0 a 100, até 4 casas, como \"12.5\"."
    private const val ENV_RULE = "Use uma variável ZENY_LOAD_USER_ seguida de até 60 maiúsculas, dígitos ou _."
    private const val LOGIN_RULE =
        "Use de 3 a 100 caracteres: letras, dígitos e . _ @ + -, começando por letra ou dígito."
    private val GRANTS = 0..500
    private val LIMITS = 0..20
    private val USER_ROLES = 0..50
    private val SCOPES = listOf("OWN", "ALL")
    private val KINDS = listOf("CHARGE", "PENALTY", "SERVICE_CHARGE", "TAX", "CREDIT")
    private val REVENUE_GROUPS =
        listOf("ROOM", "FOOD_BEVERAGE", "SERVICE_CHARGE", "FEES", "TAXES", "LAUNDRY", "OTHER")
    private val LOGIN = Regex("^[A-Za-z0-9][A-Za-z0-9._@+-]{2,99}$")
    private val ENV_NAME = Regex("^ZENY_LOAD_USER_[A-Z0-9_]{1,60}$")
    private val EMAIL = Regex("^(?=.{3,254}$)[^@\\s]+@[^@\\s]+$")
    private val PHONE = Regex("^[0-9+() -]{0,30}$")
    private val LIMIT_MAX = Regex("^\\d{1,14}(\\.\\d{1,4})?$")
    private val RATE = Regex("^\\d{1,3}(\\.\\d{1,4})?$")
    private val RATE_MAX = BigDecimal(100)

    fun role(f: Fields): RoleLoad {
        val permissions = UniqueKeys(f.errors, "a permissão")
        val grants =
            f
                .objects("grants", GRANTS, setOf("permission", "scope", "limits"), required = true)
                .map { g -> grant(g).also { permissions.check(g.path, it.permission) } }
        return RoleLoad(
            f.text("name", ROLE_NAME_MAX),
            f.text("description", DESCRIPTION_MAX, blankOk = true),
            grants,
            f.path,
        )
    }

    private fun grant(f: Fields): GrantLoad {
        val keys = UniqueKeys(f.errors, "a chave do limite")
        val limits =
            f
                .objects("limits", LIMITS, setOf("key", "max", "unlimited"), required = true)
                .map { l -> limit(l).also { keys.check(l.path, it.key) } }
        return GrantLoad(f.text("permission", PERMISSION_MAX), f.choice("scope", SCOPES), limits)
    }

    private fun limit(f: Fields): LimitLoad {
        val max = f.decimal("max", LIMIT_MAX, "Use um decimal não negativo, até 14 dígitos e 4 casas, como \"10.5\".")
        val unlimited = f.optionalFlag("unlimited")
        val exactlyOne = if (f.has("max")) unlimited != true else unlimited == true
        if (!exactlyOne) f.errors.add(f.path, "Informe max ou \"unlimited\": true, um só.")
        return LimitLoad(f.text("key", LIMIT_KEY_MAX), max, unlimited == true)
    }

    fun user(f: Fields): UserLoad {
        val roleNames = UniqueKeys(f.errors, "a role")
        val roles = f.texts("roles", USER_ROLES, ROLE_NAME_MAX)
        roles.forEachIndexed { i, role -> roleNames.check("${f.at("roles")}[$i]", role) }
        return UserLoad(
            login = f.matching("login", LOGIN, LOGIN_RULE),
            name = f.text("name", USER_NAME_MAX),
            roles = roles,
            passwordEnv = f.matching("passwordEnv", ENV_NAME, ENV_RULE),
            pinEnv = f.optionalMatching("pinEnv", ENV_NAME, ENV_RULE),
            path = f.path,
        )
    }

    fun employee(f: Fields) =
        EmployeeLoad(
            department = f.text("department", LoadRules.REF_MAX),
            name = f.text("name", EMPLOYEE_NAME_MAX),
            position = f.text("position", POSITION_MAX),
            email = f.optionalMatching("email", EMAIL, "Use um e-mail como nome@dominio, até 254 caracteres."),
            phone = f.optionalMatching("phone", PHONE, "Use até 30 dígitos, espaços e + ( ) -."),
            userLogin = f.optionalMatching("userLogin", LOGIN, LOGIN_RULE),
            path = f.path,
        )

    fun cashPoint(f: Fields) = CashPointLoad(f.text("name", NAME_MAX), f.flag("blindClose"), f.path)

    /**
     * As regras da taxa de serviço do servidor (`TRANSACTION_CODE_INVALID`): só em código `CHARGE`, a taxa própria só
     * com a taxa aplicável, e de 0 a 100.
     */
    fun transactionCode(f: Fields): TransactionCodeLoad {
        val kind = f.choice("kind", KINDS)
        val applies = f.flag("serviceChargeApplies")
        val read = f.decimal("serviceChargeRate", RATE, RATE_RULE)
        val rate = read?.takeIf { it <= RATE_MAX }
        if (read != null && rate == null) f.errors.add(f.at("serviceChargeRate"), RATE_RULE)
        if (applies && kind.isNotEmpty() && kind != "CHARGE") {
            f.errors.add(f.at("serviceChargeApplies"), "A taxa de serviço só se aplica a código CHARGE.")
        }
        if (rate != null && !applies) {
            f.errors.add(f.at("serviceChargeRate"), "A taxa própria exige \"serviceChargeApplies\": true.")
        }
        return TransactionCodeLoad(
            code = LoadRules.code(f, "code"),
            name = f.text("name", NAME_MAX),
            kind = kind,
            revenueGroup = f.choice("revenueGroup", REVENUE_GROUPS),
            serviceChargeApplies = applies,
            serviceChargeRate = rate,
            fiscalClassification = f.optionalText("fiscalClassification", FISCAL_MAX),
            path = f.path,
        )
    }
}
