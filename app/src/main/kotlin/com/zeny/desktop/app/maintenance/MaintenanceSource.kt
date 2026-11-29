package com.zeny.desktop.app.maintenance

import com.zeny.desktop.app.rooms.UserNamesSource
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.AttachmentContent
import com.zeny.desktop.core.facade.AttachmentIntent
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.CommonArea
import com.zeny.desktop.core.facade.Employee
import com.zeny.desktop.core.facade.WorkOrderCompletion
import com.zeny.desktop.core.facade.WorkOrderEdit
import com.zeny.desktop.core.facade.WorkOrderFilePurpose
import com.zeny.desktop.core.facade.WorkOrderFilter
import com.zeny.desktop.core.facade.WorkOrderOpenInput
import com.zeny.desktop.core.facade.WorkOrderUpload
import com.zeny.desktop.core.facade.WorkOrderVersion
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.WorkOrderResponse

/**
 * O que a área "Manutenção" usa do servidor: as ordens de serviço (a leitura com `maintenance.workorders.read`; a
 * abertura e a observação com `.request` ou `.manage`; a edição, as ações, os anexos e o bloqueio com `.manage`),
 * com as assinaturas da `WorkOrdersFacade` (a versão do `ETag` vai no `If-Match`). Mais as leituras de apoio, cada uma
 * com a sua permissão e **independente**: os colaboradores (`staff.employees.read`), as áreas comuns
 * (`rooms.registry.read`), os números das UHs (`rooms.status.read`) e o dia do hotel (o fuso). Elas podem falhar com
 * `403` sem derrubar a área.
 * Os erros vêm como `ApiError`; nenhuma escrita é repetida (o contrato não tem `Idempotency-Key`).
 */
@Suppress("TooManyFunctions") // uma operação por leitura e escrita da porta
interface MaintenanceSource : UserNamesSource {
    suspend fun page(
        filter: WorkOrderFilter,
        cursor: String?,
        limit: Int,
    ): Page<WorkOrderResponse>

    suspend fun workOrder(id: String): WorkOrderVersion

    suspend fun open(input: WorkOrderOpenInput): WorkOrderVersion

    suspend fun update(
        current: WorkOrderVersion,
        edit: WorkOrderEdit,
    ): WorkOrderVersion

    suspend fun start(current: WorkOrderVersion): WorkOrderVersion

    suspend fun hold(
        current: WorkOrderVersion,
        reason: String,
    ): WorkOrderVersion

    suspend fun resume(current: WorkOrderVersion): WorkOrderVersion

    suspend fun complete(
        current: WorkOrderVersion,
        completion: WorkOrderCompletion,
    ): WorkOrderVersion

    fun cancel(
        current: WorkOrderVersion,
        reason: String,
    ): ApprovableAction<WorkOrderVersion>

    fun blockRoom(
        current: WorkOrderVersion,
        kind: BlockKind,
        startsOn: BusinessDate,
        endsOn: BusinessDate,
    ): ApprovableAction<WorkOrderVersion>

    suspend fun addNote(
        current: WorkOrderVersion,
        text: String,
    ): WorkOrderVersion

    suspend fun upload(
        current: WorkOrderVersion,
        input: WorkOrderUpload,
        intent: AttachmentIntent,
    ): WorkOrderVersion

    suspend fun link(
        current: WorkOrderVersion,
        fileId: String,
    ): WorkOrderVersion

    suspend fun detach(
        current: WorkOrderVersion,
        fileId: String,
    ): WorkOrderVersion

    /** Só a foto aceita a URL direta ao armazenamento; o documento vai só pelo token na origem do servidor. */
    suspend fun download(
        fileId: String,
        purpose: WorkOrderFilePurpose,
    ): AttachmentContent

    suspend fun employees(): List<Employee>

    /** Todas as áreas comuns, ativas e inativas. */
    suspend fun areas(): List<CommonArea>

    /** Id da UH → número. */
    suspend fun roomNumbers(): Map<String, String>

    suspend fun businessDay(): BusinessDay
}
