package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.ShiftInput
import com.zeny.desktop.core.facade.ShiftUpdateInput
import com.zeny.desktop.sdk.model.DepartmentResponse
import com.zeny.desktop.sdk.model.ShiftResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlin.uuid.Uuid

internal const val DEPARTMENT_RECEPTION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc101"
internal const val DEPARTMENT_CUSTOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc102"
internal const val DEPARTMENT_NEW = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc103"
internal const val SHIFT_MORNING = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc201"
internal const val SHIFT_NIGHT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc202"
internal const val SHIFT_NEW = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bc203"
private const val STAMP = "2026-11-12T10:00:00Z"

internal fun departmentResponse(
    id: String = DEPARTMENT_RECEPTION,
    name: String = "Recepção",
    key: DepartmentResponse.Key? = DepartmentResponse.Key.RECEPTION,
) = DepartmentResponse(
    createdAt = STAMP,
    id = Uuid.parse(id),
    key = Option.Some(key),
    name = name,
    updatedAt = STAMP,
)

@Suppress("LongParameterList") // o turno lido, campo a campo
internal fun shiftResponse(
    id: String = SHIFT_MORNING,
    department: String = DEPARTMENT_RECEPTION,
    name: String = "Manhã",
    start: String = "06:00",
    end: String = "14:00",
    crossesMidnight: Boolean = false,
) = ShiftResponse(
    createdAt = STAMP,
    crossesMidnight = crossesMidnight,
    departmentId = Uuid.parse(department),
    end = end,
    id = Uuid.parse(id),
    name = name,
    start = start,
    updatedAt = STAMP,
)

/** Servidor de mentira de pessoal: a lista é o estado; cada escrita é registrada. */
internal class FakeStaffConfigSource : StaffConfigSource {
    val departments =
        mutableListOf(
            departmentResponse(),
            departmentResponse(DEPARTMENT_CUSTOM, "Lavanderia", key = null),
        )
    val shifts =
        mutableListOf(
            shiftResponse(),
            shiftResponse(SHIFT_NIGHT, DEPARTMENT_CUSTOM, "Noite", "19:00", "07:00", crossesMidnight = true),
        )
    val departmentOneReads = mutableListOf<String>()
    val departmentCreates = mutableListOf<String>()
    val departmentUpdates = mutableListOf<Triple<String, String, String>>()
    val shiftOneReads = mutableListOf<String>()
    val shiftCreates = mutableListOf<ShiftInput>()
    val shiftUpdates = mutableListOf<Triple<String, String, ShiftUpdateInput>>()
    var departmentListReads = 0
    var shiftListReads = 0

    /** O que a criação do turno devolve em `crossesMidnight` (o servidor decide; o front não calcula). */
    var createdCrossesMidnight = false

    /** Com valor, a escrita espera por ele. */
    var gate: CompletableDeferred<Unit>? = null
    var failWith: Exception? = null

    override suspend fun departments(): List<DepartmentResponse> {
        departmentListReads++
        return departments.toList()
    }

    override suspend fun department(id: String): RegistryVersion<DepartmentResponse> {
        departmentOneReads += id
        return RegistryVersion(departments.first { it.id.toString() == id }, "\"d${departmentOneReads.size}\"")
    }

    override suspend fun createDepartment(name: String): RegistryVersion<DepartmentResponse> {
        departmentCreates += name
        gate?.await()
        failWith?.let { throw it }
        val created = departmentResponse(DEPARTMENT_NEW, name, key = null)
        departments += created
        return RegistryVersion(created, "\"dc1\"")
    }

    override suspend fun updateDepartment(
        id: String,
        etag: String,
        name: String,
    ): RegistryVersion<DepartmentResponse> {
        departmentUpdates += Triple(id, etag, name)
        gate?.await()
        failWith?.let { throw it }
        val saved = departments.first { it.id.toString() == id }.copy(name = name)
        departments.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"du${departmentUpdates.size}\"")
    }

    override suspend fun shifts(departmentId: String?): List<ShiftResponse> {
        shiftListReads++
        return shifts.filter { departmentId == null || it.departmentId.toString() == departmentId }
    }

    override suspend fun shift(id: String): RegistryVersion<ShiftResponse> {
        shiftOneReads += id
        return RegistryVersion(shifts.first { it.id.toString() == id }, "\"s${shiftOneReads.size}\"")
    }

    override suspend fun createShift(input: ShiftInput): RegistryVersion<ShiftResponse> {
        shiftCreates += input
        gate?.await()
        failWith?.let { throw it }
        val created =
            shiftResponse(
                SHIFT_NEW,
                input.departmentId,
                input.name,
                input.start.toString(),
                input.end.toString(),
                createdCrossesMidnight,
            )
        shifts += created
        return RegistryVersion(created, "\"sc1\"")
    }

    override suspend fun updateShift(
        id: String,
        etag: String,
        input: ShiftUpdateInput,
    ): RegistryVersion<ShiftResponse> {
        shiftUpdates += Triple(id, etag, input)
        gate?.await()
        failWith?.let { throw it }
        val saved =
            shifts.first { it.id.toString() == id }.copy(
                name = input.name,
                start = input.start.toString(),
                end = input.end.toString(),
            )
        shifts.replaceAll { if (it.id.toString() == id) saved else it }
        return RegistryVersion(saved, "\"su${shiftUpdates.size}\"")
    }
}
