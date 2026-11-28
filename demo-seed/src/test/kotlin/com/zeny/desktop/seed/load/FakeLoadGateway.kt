package com.zeny.desktop.seed.load

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.cli.Secret
import java.time.LocalTime

/** Um modelo de checklist em memória, com a versão que sobe a cada escrita (o `ETag` é `"v<versão>"`). */
class FakeTemplate(
    val id: String,
    val name: String,
    val context: String,
    var active: Boolean,
    var published: Boolean,
    val body: TemplateWrite? = null,
) {
    var version: Int = 1
}

/** Um tipo de limpeza em memória, com a versão que sobe a cada `PUT`. */
class FakeCleaningType(
    var type: CleaningTypeFound,
    var version: Int = 1,
)

/** O usuário criado pela carga, com os segredos recebidos; o `toString` não cita login, nome nem segredo. */
class FakeUserCreate(
    val login: String,
    val name: String,
    val password: Secret,
    val pin: Secret?,
    val roleIds: List<String>,
) {
    override fun toString() = "FakeUserCreate(roleIds=$roleIds)"
}

/**
 * O servidor da carga em memória: as leituras veem o que as escritas gravaram, então a segunda execução enxerga a
 * primeira. [writes] registra cada escrita, na ordem; [failOnCreate] faz a n-ésima criação (1, 2, …) falhar e
 * [failPublishOnce] faz a primeira publicação falhar. [beforeUpdate] roda antes de conferir o `If-Match` de um `PUT`
 * (simula a edição concorrente).
 */
@Suppress("TooManyFunctions") // falso da porta, que espelha as operações do contrato
class FakeLoadGateway : LoadGateway {
    val roomTypes =
        mutableListOf(
            RoomTypeFound("rt-std", "STD", true),
            RoomTypeFound("rt-lux", "LUX", true),
            RoomTypeFound("rt-master", "MASTER", true),
        )
    val rooms = mutableListOf(RoomFound("room-101", "101", true), RoomFound("room-102", "102", false))
    val areas = mutableListOf(AreaFound("area-lobby", "Lobby", true), AreaFound("area-old", "Antiga", false))
    val departments =
        mutableListOf(
            DepartmentFound("dep-rec", "Recepção", "RECEPTION"),
            DepartmentFound("dep-hk", "Governança", "HOUSEKEEPING"),
        )
    val shifts = mutableListOf<ShiftFound>()
    val templates = mutableListOf<FakeTemplate>()
    val cleaningTypes =
        mutableListOf(
            FakeCleaningType(systemType("ct-checkout", "CHECKOUT", "Limpeza de saída")),
            FakeCleaningType(systemType("ct-stayover", "STAYOVER", "Arrumação")),
            FakeCleaningType(systemType("ct-turndown", "TURNDOWN", "Abertura de cama").copy(active = false)),
        )
    val schedules = mutableListOf<ScheduledCleaningFound>()
    val roles = mutableListOf<RoleFound>()
    val users = mutableListOf<UserFound>()
    val employees = mutableListOf<EmployeeFound>()
    val cashPoints = mutableListOf<CashPointFound>()
    val transactionCodes = mutableListOf<TransactionCodeFound>()

    /** O catálogo `GET /permissions` com as permissões que os arquivos de teste citam. */
    val permissions =
        mutableListOf(
            PermissionFound("frontdesk.read", emptyList()),
            PermissionFound("housekeeping.tasks.read", emptyList()),
            PermissionFound("folio.discount", listOf("maxPercent", "maxAmount")),
        )
    var permissionReads = 0
    val createdRoles = mutableListOf<RoleLoad>()
    val createdUsers = mutableListOf<FakeUserCreate>()
    val createdEmployees = mutableListOf<EmployeeWrite>()
    val createdCashPoints = mutableListOf<CashPointLoad>()
    val createdTransactionCodes = mutableListOf<TransactionCodeLoad>()

    val writes = mutableListOf<String>()
    val updates = mutableListOf<Triple<String, String, CleaningTypeWrite>>()
    val createdTypes = mutableListOf<CleaningTypeWrite>()
    var failOnCreate: Int? = null
    var failPublishOnce = false
    var beforeUpdate: (FakeCleaningType) -> Unit = {}
    var failure: Throwable = ApiError.Problem(SERVICE_UNAVAILABLE, null, null, emptyList())
    private var creates = 0
    private var nextId = 1

    fun type(code: String) = cleaningTypes.single { it.type.code == code }

    override suspend fun roomTypes() = roomTypes.toList()

    override suspend fun rooms() = rooms.toList()

    override suspend fun areas() = areas.toList()

    override suspend fun departments() = departments.toList()

    override suspend fun shifts() = shifts.toList()

    override suspend fun checklistTemplates() =
        templates.map { TemplateFound(it.id, it.name, it.context, it.active, it.published) }

    override suspend fun cleaningTypes() = cleaningTypes.map { it.type }

    override suspend fun cleaningType(id: String): CleaningTypeRead {
        val found = cleaningTypes.single { it.type.id == id }
        return CleaningTypeRead(found.type, "\"v${found.version}\"")
    }

    override suspend fun scheduledCleanings() = schedules.toList()

    override suspend fun createDepartment(name: String): String =
        create("createDepartment").also { departments += DepartmentFound(it, name, null) }

    override suspend fun createShift(
        departmentId: String,
        name: String,
        start: LocalTime,
        end: LocalTime,
    ): String = create("createShift").also { shifts += ShiftFound(it, departmentId, name, start, end) }

    override suspend fun createChecklistTemplate(template: TemplateWrite): TemplateDraft {
        val id = create("createChecklistTemplate")
        templates +=
            FakeTemplate(id, template.name, template.context, active = true, published = false, body = template)
        return TemplateDraft(id, "\"v1\"")
    }

    override suspend fun checklistTemplateEtag(id: String): String {
        writes += "checklistTemplateEtag"
        return "\"v${templates.single { it.id == id }.version}\""
    }

    override suspend fun publishChecklistTemplate(
        id: String,
        etag: String,
    ) {
        writes += "publishChecklistTemplate"
        if (failPublishOnce) {
            failPublishOnce = false
            throw failure
        }
        val template = templates.single { it.id == id }
        if (etag != "\"v${template.version}\"") throw ApiError.PreconditionFailed(null)
        template.published = true
        template.version++
    }

    override suspend fun createCleaningType(type: CleaningTypeWrite): String {
        val id = create("createCleaningType")
        createdTypes += type
        cleaningTypes +=
            FakeCleaningType(
                CleaningTypeFound(
                    id,
                    type.code,
                    type.name,
                    type.defaultPriority,
                    type.requiresInspection,
                    type.linenChangeEveryNights,
                    type.checklistTemplateId,
                    type.credits,
                    active = true,
                ),
            )
        return id
    }

    override suspend fun updateCleaningType(
        id: String,
        etag: String,
        type: CleaningTypeWrite,
    ) {
        writes += "updateCleaningType"
        updates += Triple(id, etag, type)
        val found = cleaningTypes.single { it.type.id == id }
        beforeUpdate(found)
        if (etag != "\"v${found.version}\"") throw ApiError.PreconditionFailed(null)
        found.type =
            found.type.copy(
                code = type.code,
                name = type.name,
                defaultPriority = type.defaultPriority,
                requiresInspection = type.requiresInspection,
                linenChangeEveryNights = type.linenChangeEveryNights,
                checklistTemplateId = type.checklistTemplateId,
                credits = type.credits,
            )
        found.version++
    }

    override suspend fun createScheduledCleaning(cleaning: ScheduledCleaningWrite): String =
        create("createScheduledCleaning").also {
            schedules +=
                ScheduledCleaningFound(
                    it,
                    cleaning.roomId,
                    cleaning.areaId,
                    cleaning.cleaningTypeId,
                    cleaning.frequencyDays,
                    active = true,
                )
        }

    override suspend fun roles() = roles.toList()

    override suspend fun users() = users.toList()

    override suspend fun employees() = employees.toList()

    override suspend fun cashPoints() = cashPoints.toList()

    override suspend fun transactionCodes() = transactionCodes.toList()

    override suspend fun permissions() = permissions.toList().also { permissionReads++ }

    override suspend fun createRole(role: RoleLoad): String =
        create("createRole").also {
            createdRoles += role
            roles += RoleFound(it, role.name, role.grants.map(::grantFound), active = true)
        }

    override suspend fun createUser(
        login: String,
        name: String,
        password: Secret,
        pin: Secret?,
        roleIds: List<String>,
    ): String =
        create("createUser").also {
            createdUsers += FakeUserCreate(login, name, password, pin, roleIds)
            users += UserFound(it, login, active = true)
        }

    override suspend fun createEmployee(employee: EmployeeWrite): String =
        create("createEmployee").also {
            createdEmployees += employee
            employees += EmployeeFound(it, employee.departmentId, employee.name, employee.userId, active = true)
        }

    override suspend fun createCashPoint(cashPoint: CashPointLoad): String =
        create("createCashPoint").also {
            createdCashPoints += cashPoint
            cashPoints += CashPointFound(it, cashPoint.name, cashPoint.blindClose, active = true)
        }

    override suspend fun createTransactionCode(code: TransactionCodeLoad): String =
        create("createTransactionCode").also {
            createdTransactionCodes += code
            transactionCodes +=
                TransactionCodeFound(
                    it,
                    code.code,
                    code.name,
                    code.kind,
                    code.revenueGroup,
                    code.serviceChargeApplies,
                    code.serviceChargeRate,
                    code.fiscalClassification,
                    active = true,
                )
        }

    /** As escritas são a criação, a publicação e o `PUT`; a leitura do `ETag` do modelo não conta. */
    fun writeCount() = writes.count { it != "checklistTemplateEtag" }

    private fun create(what: String): String {
        writes += what
        creates++
        if (creates == failOnCreate) throw failure
        return "new-${nextId++}"
    }

    private companion object {
        const val SERVICE_UNAVAILABLE = 503

        fun grantFound(grant: GrantLoad) =
            GrantFound(grant.permission, grant.scope, grant.limits.map { LimitFound(it.key, it.max, it.unlimited) })

        fun systemType(
            id: String,
            code: String,
            name: String,
        ) = CleaningTypeFound(
            id = id,
            code = code,
            name = name,
            defaultPriority = 2,
            requiresInspection = false,
            linenChangeEveryNights = null,
            checklistTemplateId = null,
            credits = emptyList(),
            active = true,
        )
    }
}
