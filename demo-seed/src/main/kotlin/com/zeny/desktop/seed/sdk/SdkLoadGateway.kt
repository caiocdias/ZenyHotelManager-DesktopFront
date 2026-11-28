@file:OptIn(RawSdkAccess::class)

package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.RawSdkAccess
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.ApplicabilityRuleDto
import com.zeny.desktop.sdk.model.CashPointRequest
import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistSectionDto
import com.zeny.desktop.sdk.model.ChoiceOptionDto
import com.zeny.desktop.sdk.model.CleaningCreditRequest
import com.zeny.desktop.sdk.model.CleaningTypeRequest
import com.zeny.desktop.sdk.model.CleaningTypeResponse
import com.zeny.desktop.sdk.model.CreateChecklistTemplateRequest
import com.zeny.desktop.sdk.model.CreateShiftRequest
import com.zeny.desktop.sdk.model.DepartmentRequest
import com.zeny.desktop.sdk.model.EmployeeRequest
import com.zeny.desktop.sdk.model.LimitRequest
import com.zeny.desktop.sdk.model.RoleGrantRequest
import com.zeny.desktop.sdk.model.RoleRequest
import com.zeny.desktop.sdk.model.ScheduledCleaningRequest
import com.zeny.desktop.sdk.model.TransactionCodeCreateRequest
import com.zeny.desktop.seed.cli.Secret
import com.zeny.desktop.seed.load.AreaFound
import com.zeny.desktop.seed.load.CashPointFound
import com.zeny.desktop.seed.load.CashPointLoad
import com.zeny.desktop.seed.load.ChecklistItemLoad
import com.zeny.desktop.seed.load.CleaningTypeFound
import com.zeny.desktop.seed.load.CleaningTypeRead
import com.zeny.desktop.seed.load.CleaningTypeWrite
import com.zeny.desktop.seed.load.CreditFound
import com.zeny.desktop.seed.load.DepartmentFound
import com.zeny.desktop.seed.load.EmployeeFound
import com.zeny.desktop.seed.load.EmployeeWrite
import com.zeny.desktop.seed.load.GrantFound
import com.zeny.desktop.seed.load.LimitFound
import com.zeny.desktop.seed.load.LoadGateway
import com.zeny.desktop.seed.load.PermissionFound
import com.zeny.desktop.seed.load.RoleFound
import com.zeny.desktop.seed.load.RoleLoad
import com.zeny.desktop.seed.load.RoomFound
import com.zeny.desktop.seed.load.RoomTypeFound
import com.zeny.desktop.seed.load.ScheduledCleaningFound
import com.zeny.desktop.seed.load.ScheduledCleaningWrite
import com.zeny.desktop.seed.load.ShiftFound
import com.zeny.desktop.seed.load.TemplateDraft
import com.zeny.desktop.seed.load.TemplateFound
import com.zeny.desktop.seed.load.TemplateWrite
import com.zeny.desktop.seed.load.TransactionCodeFound
import com.zeny.desktop.seed.load.TransactionCodeLoad
import com.zeny.desktop.seed.load.UserFound
import de.quati.kotlin.util.Option
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.uuid.Uuid

/** O horário do turno vai em horas e minutos: o servidor recusa segundos diferentes de zero (`SHIFT_TIMES_INVALID`). */
private val HOUR_MINUTE = DateTimeFormatter.ofPattern("HH:mm")

/**
 * A porta da carga sobre o `sdk`. Toda listagem lê todas as páginas sem filtro de `active` (o item desativado continua
 * com a chave natural tomada); os modelos de checklist, de todos os contextos. As escritas que pedem `If-Match` levam o
 * `ETag` lido; resposta sem `ETag` falha com `ApiError.IncompatibleResponse` antes da escrita. Os campos com padrão vão
 * sempre explícitos (ADR 0014), e o `PUT` do tipo de limpeza leva o corpo inteiro (ADR 0016), com o vínculo do modelo
 * explícito mesmo nulo. Nenhuma destas operações declara `Idempotency-Key` no contrato.
 */
@Suppress("TooManyFunctions") // porta que espelha as operações do contrato usadas pela carga
class SdkLoadGateway(
    private val seed: SeedCore,
) : LoadGateway {
    private val executor get() = seed.executor
    private val roomsApi get() = seed.apis.rooms
    private val staffApi get() = seed.apis.staff
    private val checklistsApi get() = seed.apis.checklists
    private val housekeepingApi get() = seed.apis.housekeeping
    private val iamApi get() = seed.apis.iam
    private val billingApi get() = seed.apis.billing

    override suspend fun roomTypes() =
        allPages { cursor, limit ->
            val page = executor.execute { roomsApi.listRoomTypes(null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map { RoomTypeFound(it.id.toString(), it.code, it.active) }

    override suspend fun rooms() =
        allPages { cursor, limit ->
            val page = executor.execute { roomsApi.listRooms(null, null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map { RoomFound(it.id.toString(), it.number, it.active) }

    override suspend fun areas() =
        allPages { cursor, limit ->
            val page = executor.execute { roomsApi.listAreas(null, null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map { AreaFound(it.id.toString(), it.name, it.active) }

    override suspend fun departments() =
        allPages { cursor, limit ->
            val page = executor.execute { staffApi.listDepartments(cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map { DepartmentFound(it.id.toString(), it.name, it.key.valueOrNull()?.value) }

    override suspend fun shifts() =
        allPages { cursor, limit ->
            val page = executor.execute { staffApi.listShifts(null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map {
            ShiftFound(
                it.id.toString(),
                it.departmentId.toString(),
                it.name,
                LocalTime.parse(it.start),
                LocalTime.parse(it.end),
            )
        }

    override suspend fun checklistTemplates() =
        allPages { cursor, limit ->
            val page =
                executor.execute { checklistsApi.listChecklistTemplates(null, null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map {
            TemplateFound(
                it.id.toString(),
                it.name,
                it.context.value,
                it.active,
                it.publishedVersion.valueOrNull() != null,
            )
        }

    override suspend fun cleaningTypes() =
        allPages { cursor, limit ->
            val page = executor.execute { housekeepingApi.listCleaningTypes(null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map { it.found() }

    override suspend fun cleaningType(id: String): CleaningTypeRead {
        val response = executor.execute { housekeepingApi.getCleaningType(Uuid.parse(id), it.headers) }
        return CleaningTypeRead(response.value.found(), etagOf(response, "GET do tipo de limpeza sem ETag"))
    }

    override suspend fun scheduledCleanings() =
        allPages { cursor, limit ->
            val page =
                executor
                    .execute {
                        housekeepingApi.listScheduledCleanings(
                            null,
                            cursor,
                            limit,
                            it.headers,
                        )
                    }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map {
            ScheduledCleaningFound(
                id = it.id.toString(),
                roomId = it.roomId.valueOrNull()?.toString(),
                areaId = it.areaId.valueOrNull()?.toString(),
                cleaningTypeId = it.cleaningTypeId.toString(),
                frequencyDays = it.frequencyDays,
                active = it.active,
            )
        }

    override suspend fun createDepartment(name: String): String =
        executor
            .execute { staffApi.createDepartment(DepartmentRequest(name), it.headers) }
            .value.id
            .toString()

    override suspend fun createShift(
        departmentId: String,
        name: String,
        start: LocalTime,
        end: LocalTime,
    ): String {
        val request =
            CreateShiftRequest(Uuid.parse(departmentId), end.format(HOUR_MINUTE), name, start.format(HOUR_MINUTE))
        return executor
            .execute { staffApi.createShift(request, it.headers) }
            .value.id
            .toString()
    }

    override suspend fun createChecklistTemplate(template: TemplateWrite): TemplateDraft {
        val request =
            CreateChecklistTemplateRequest(
                applicability =
                    Option.Some(
                        template.applicability.map { rule ->
                            ApplicabilityRuleDto(
                                areaIds = rule.areaIds.map(Uuid::parse),
                                assetIds = emptyList(),
                                cleaningTypeIds = rule.cleaningTypeIds.map(Uuid::parse),
                                roomTypeIds = rule.roomTypeIds.map(Uuid::parse),
                            )
                        },
                    ),
                context = CreateChecklistTemplateRequest.Context.fromSerial(template.context),
                name = template.name,
                sections = template.sections.map { ChecklistSectionDto(it.items.map(::itemOf), it.title) },
            )
        val response = executor.execute { checklistsApi.createChecklistTemplate(request, it.headers) }
        return TemplateDraft(response.value.id.toString(), etagOf(response, "criação do modelo sem ETag"))
    }

    override suspend fun checklistTemplateEtag(id: String): String =
        etagOf(
            executor.execute { checklistsApi.getChecklistTemplate(Uuid.parse(id), it.headers) },
            "GET do modelo sem ETag",
        )

    override suspend fun publishChecklistTemplate(
        id: String,
        etag: String,
    ) {
        executor.execute { checklistsApi.publishChecklistTemplate(Uuid.parse(id), etag, it.headers) }
    }

    override suspend fun createCleaningType(type: CleaningTypeWrite): String =
        executor
            .execute { housekeepingApi.createCleaningType(requestOf(type), it.headers) }
            .value.id
            .toString()

    override suspend fun updateCleaningType(
        id: String,
        etag: String,
        type: CleaningTypeWrite,
    ) {
        executor.execute { housekeepingApi.updateCleaningType(Uuid.parse(id), etag, requestOf(type), it.headers) }
    }

    override suspend fun createScheduledCleaning(cleaning: ScheduledCleaningWrite): String {
        val request =
            ScheduledCleaningRequest(
                areaId = cleaning.areaId?.let { Option.Some(Uuid.parse(it)) } ?: Option.Undefined,
                cleaningTypeId = Uuid.parse(cleaning.cleaningTypeId),
                frequencyDays = cleaning.frequencyDays,
                lastDoneOn = Option.Some(cleaning.lastDoneOn?.toString()),
                roomId = cleaning.roomId?.let { Option.Some(Uuid.parse(it)) } ?: Option.Undefined,
            )
        return executor
            .execute { housekeepingApi.createScheduledCleaning(request, it.headers) }
            .value.id
            .toString()
    }

    override suspend fun roles() =
        allPages { cursor, limit ->
            val page = executor.execute { iamApi.listRoles(cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map { role ->
            RoleFound(
                id = role.id.toString(),
                name = role.name,
                grants =
                    role.grants.map { grant ->
                        GrantFound(
                            grant.permission,
                            grant.scope.value,
                            grant.limits.map { LimitFound(it.key, it.max.valueOrNull()?.toBigDecimal(), it.unlimited) },
                        )
                    },
                active = role.active,
            )
        }

    override suspend fun users() =
        allPages { cursor, limit ->
            val page = executor.execute { iamApi.listUsers(cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map { UserFound(it.id.toString(), it.login, it.active) }

    override suspend fun employees() =
        allPages { cursor, limit ->
            val page = executor.execute { staffApi.listEmployees(null, null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map {
            EmployeeFound(
                id = it.id.toString(),
                departmentId = it.departmentId.toString(),
                name = it.name,
                userId = it.userId.valueOrNull()?.toString(),
                active = it.active,
            )
        }

    override suspend fun cashPoints() =
        allPages { cursor, limit ->
            val page = executor.execute { billingApi.listCashPoints(null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map { CashPointFound(it.id.toString(), it.name, it.blindClose, it.active) }

    override suspend fun transactionCodes() =
        allPages { cursor, limit ->
            val page = executor.execute { billingApi.listTransactionCodes(null, null, cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map {
            TransactionCodeFound(
                id = it.id.toString(),
                code = it.code,
                name = it.name,
                kind = it.kind.value,
                revenueGroup = it.revenueGroup.value,
                serviceChargeApplies = it.serviceChargeApplies,
                serviceChargeRate = it.serviceChargeRate.valueOrNull()?.toBigDecimal(),
                fiscalClassification = it.fiscalClassification.valueOrNull(),
                active = it.active,
            )
        }

    override suspend fun permissions() =
        allPages { cursor, limit ->
            val page = executor.execute { iamApi.listPermissions(cursor, limit, it.headers) }.value
            Page(page.items, page.nextCursor.valueOrNull())
        }.map { permission -> PermissionFound(permission.code, permission.limits.map { it.key }) }

    /** As concessões e os limites vão sempre explícitos: a lista vazia, o teto nulo e o `unlimited` falso. */
    override suspend fun createRole(role: RoleLoad): String {
        val request =
            RoleRequest(
                description = role.description,
                grants =
                    role.grants.map { grant ->
                        RoleGrantRequest(
                            limits =
                                grant.limits.map {
                                    LimitRequest(
                                        key = it.key,
                                        max = Option.Some(it.max?.toPlainString()),
                                        unlimited = Option.Some(it.unlimited),
                                    )
                                },
                            permission = grant.permission,
                            scope = RoleGrantRequest.Scope.fromSerial(grant.scope),
                        )
                    },
                name = role.name,
            )
        return executor
            .execute { iamApi.createRole(null, request, it.headers) }
            .value.id
            .toString()
    }

    /** Pelo `createUser` do seed, que tira a senha e o PIN de qualquer erro do servidor. */
    override suspend fun createUser(
        login: String,
        name: String,
        password: Secret,
        pin: Secret?,
        roleIds: List<String>,
    ): String = SdkUserGateway(seed).createUser(login, name, password, roleIds, pin)

    override suspend fun createEmployee(employee: EmployeeWrite): String {
        val request =
            EmployeeRequest(
                departmentId = Uuid.parse(employee.departmentId),
                email = Option.Some(employee.email),
                name = employee.name,
                phone = Option.Some(employee.phone),
                position = employee.position,
                userId = Option.Some(employee.userId?.let(Uuid::parse)),
            )
        return executor
            .execute { staffApi.createEmployee(request, it.headers) }
            .value.id
            .toString()
    }

    override suspend fun createCashPoint(cashPoint: CashPointLoad): String =
        executor
            .execute {
                billingApi.createCashPoint(
                    CashPointRequest(Option.Some(cashPoint.blindClose), cashPoint.name),
                    it.headers,
                )
            }.value.id
            .toString()

    override suspend fun createTransactionCode(code: TransactionCodeLoad): String {
        val request =
            TransactionCodeCreateRequest(
                code = code.code,
                fiscalClassification = Option.Some(code.fiscalClassification),
                kind = TransactionCodeCreateRequest.Kind.fromSerial(code.kind),
                name = code.name,
                revenueGroup = TransactionCodeCreateRequest.RevenueGroup.fromSerial(code.revenueGroup),
                serviceChargeApplies = Option.Some(code.serviceChargeApplies),
                serviceChargeRate = Option.Some(code.serviceChargeRate?.toPlainString()),
            )
        return executor
            .execute { billingApi.createTransactionCode(request, it.headers) }
            .value.id
            .toString()
    }

    private fun requestOf(type: CleaningTypeWrite) =
        CleaningTypeRequest(
            checklistTemplateId = Option.Some(type.checklistTemplateId?.let(Uuid::parse)),
            code = type.code,
            credits = type.credits.map { CleaningCreditRequest(it.credits, Uuid.parse(it.roomTypeId)) },
            defaultPriority = type.defaultPriority,
            linenChangeEveryNights = Option.Some(type.linenChangeEveryNights),
            name = type.name,
            requiresInspection = type.requiresInspection,
        )

    private fun itemOf(item: ChecklistItemLoad): ChecklistItemDto =
        ChecklistItemDto(
            actions = emptyList(),
            key = item.key,
            label = item.label,
            options = item.options.map { ChoiceOptionDto(it.label, it.value) },
            required = item.required,
            type = ChecklistItemDto.Type.fromSerial(item.type),
            unit = item.unit?.let { Option.Some(it) } ?: Option.Undefined,
        )

    private fun CleaningTypeResponse.found() =
        CleaningTypeFound(
            id = id.toString(),
            code = code,
            name = name,
            defaultPriority = defaultPriority,
            requiresInspection = requiresInspection,
            linenChangeEveryNights = linenChangeEveryNights.valueOrNull(),
            checklistTemplateId = checklistTemplateId.valueOrNull()?.toString(),
            credits = credits.map { CreditFound(it.roomTypeId.toString(), it.credits) },
            active = active,
        )

    private fun etagOf(
        response: ApiResponse<*>,
        detail: String,
    ): String =
        response.etag?.takeIf { it.isNotBlank() } ?: throw ApiError.IncompatibleResponse(IllegalStateException(detail))

    private fun <T> Option<T?>.valueOrNull(): T? = (this as? Option.Some)?.value

    private suspend fun <I> allPages(fetch: suspend (cursor: String?, limit: Int) -> Page<I>): List<I> {
        val pager = CursorPager(fetch = fetch)
        val all = mutableListOf<I>()
        while (pager.hasMore) all += pager.next()
        return all
    }
}
