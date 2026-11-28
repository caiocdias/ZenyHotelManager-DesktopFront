package com.zeny.desktop.app.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.CompanyChoice
import com.zeny.desktop.core.facade.RevenueGroup
import com.zeny.desktop.core.facade.RoutingCriterion
import com.zeny.desktop.core.facade.RoutingRuleInput
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.FolioResponse
import com.zeny.desktop.sdk.model.RoutingRuleResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val ROUTING_MANAGE = "billing.routing.manage"
private const val CODES_READ = "billing.codes.read"
private const val COMPANIES_READ = "guests.companies.read"
private const val FOLIOS_MANAGE = "billing.folios.manage"
private const val FOLIO_CLOSED = "FOLIO_CLOSED"
private const val MAX_CODES = 50

/** Uma conta da reserva que pode ser o destino: o [id] vai no pedido e nunca aparece; a tela mostra o [number]. */
data class RoutingTarget(
    val id: String,
    val number: String,
)

/**
 * O formulário da regra de roteamento da conta [sourceFolioId] (da reserva [reservationId]): criar (com [ruleId] nulo)
 * ou alterar a regra [ruleId]. O destino é uma outra conta aberta da reserva ([targets]) ou a conta da empresa aberta
 * ali ([openCompanyFolio], com `billing.folios.manage`; as empresas, com `guests.companies.read`). O critério é
 * exclusivo: o [group] ou os [selectedCodes] (de 1 a 50, os códigos só com `billing.codes.read`); escolher um limpa o
 * outro. O início padrão é a data operacional; o fim vazio é "sem fim"; fim antes do início é recusado no campo, e
 * nada disso vai à rede.
 *
 * Criar a regra e abrir a conta levam uma `Idempotency-Key` por intenção (o [FolioWrite]): um clique só em voo, e o
 * resultado desconhecido repete a mesma chave. A alteração manda o `If-Match` da leitura e nunca a origem; o `412` e
 * o resultado desconhecido releem a regra e o formulário fica com os valores lidos. As recusas do servidor aparecem
 * em pt-BR e o formulário fica; `FOLIO_CLOSED` também avisa o painel ([onFolioClosed]). O sucesso chama [onSaved].
 */
@Suppress("LongParameterList", "TooManyFunctions") // a porta, o escopo, as contas, as permissões e os avisos
class RoutingFormState(
    private val source: RoutingSource,
    scope: CoroutineScope,
    private val sourceFolioId: String,
    private val reservationId: String,
    permissions: Set<String>,
    private val ruleId: String?,
    private val onSaved: () -> Unit,
    private val onFolioClosed: () -> Unit = {},
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    private val canManage = ROUTING_MANAGE in permissions
    private val canReadCodes = CODES_READ in permissions

    /** Abrir a conta da empresa: com `billing.folios.manage`. */
    val canOpenCompanyFolio: Boolean = FOLIOS_MANAGE in permissions

    private val write =
        FolioWrite(ownScope, RoutingText.SAVE_UNCONFIRMED, RoutingText.SAVE_SERVER_UNCONFIRMED, null) { code ->
            if (code == FOLIO_CLOSED) onFolioClosed()
        }
    private val openWrite =
        FolioWrite(ownScope, RoutingText.OPEN_UNCONFIRMED, RoutingText.OPEN_SERVER_UNCONFIRMED, null) { code ->
            if (code == FOLIO_CLOSED) onFolioClosed()
        }

    /** As empresas para a conta nova; nulo sem `billing.folios.manage` ou sem `guests.companies.read`. */
    val companies: CompanyList? =
        if (canOpenCompanyFolio && COMPANIES_READ in permissions) CompanyList(source, ownScope) else null

    /** Por que a conta da empresa não pode ser aberta aqui; nulo quando pode. */
    val openHint: String? =
        when {
            !canOpenCompanyFolio -> RoutingText.OPEN_FOLIO_FORBIDDEN
            companies == null -> RoutingText.COMPANIES_FORBIDDEN
            else -> null
        }

    /** Por que os códigos não são oferecidos; nulo quando são (ou quando a leitura falhou, com o texto dela). */
    val codesHint: String? get() = if (canReadCodes) codesError else RoutingText.CODES_FORBIDDEN

    var targets by mutableStateOf<List<RoutingTarget>>(emptyList())
        private set

    var codes by mutableStateOf<List<CodeOption>>(emptyList())
        private set

    var target by mutableStateOf<RoutingTarget?>(null)
        private set

    var group by mutableStateOf<RevenueGroup?>(null)
        private set

    var selectedCodes by mutableStateOf<Set<String>>(emptySet())
        private set

    var saved by mutableStateOf(false)
        private set

    var loading by mutableStateOf(false)
        private set

    private var codesError by mutableStateOf<String?>(null)
    private var note by mutableStateOf<String?>(null)
    private var editBusy by mutableStateOf(false)
    private var editMessage by mutableStateOf<String?>(null)
    private var etag by mutableStateOf<String?>(null)
    private var closed by mutableStateOf(false)
    private var startsOnValue by mutableStateOf("")
    private var endsOnValue by mutableStateOf("")
    private var openingCompany by mutableStateOf<CompanyChoice?>(null)

    /** Por que as contas da reserva não foram lidas (com [retryTargets]); nulo quando foram. */
    var targetsError by mutableStateOf<String?>(null)
        private set

    /** O aviso da conta da empresa já aberta ("Conta C-… aberta para …"); com ele, não se abre outra aqui. */
    var openedNotice by mutableStateOf<String?>(null)
        private set

    /** A empresa da abertura em resultado desconhecido: só repetir essa abertura é permitido. */
    val openRetry: CompanyChoice? get() = openingCompany.takeIf { openWrite.unconfirmed }

    /** O botão da [company] abre a conta: nada em voo, nenhuma já aberta aqui, e só a mesma empresa ao repetir. */
    fun canOpenFor(company: CompanyChoice): Boolean =
        canOpenNow && openedNotice == null && (openRetry == null || openRetry?.id == company.id)

    val busy: Boolean get() = write.busy || openWrite.busy || editBusy

    /** O resultado de criar ou de abrir a conta ficou desconhecido: repetir é a mesma intenção. */
    val unconfirmed: Boolean get() = write.unconfirmed || openWrite.unconfirmed

    private val locked: Boolean get() = closed || saved || editBusy || write.locked || openWrite.locked

    val message: String? get() = note ?: editMessage ?: write.message ?: openWrite.message

    /** O início, `dd/mm/aaaa`. */
    var startsOnText: String
        get() = startsOnValue
        set(value) {
            if (!locked) {
                startsOnValue = value
                edited()
            }
        }

    /** O fim, `dd/mm/aaaa`; vazio é "sem fim". */
    var endsOnText: String
        get() = endsOnValue
        set(value) {
            if (!locked) {
                endsOnValue = value
                edited()
            }
        }

    val startsOnError: String?
        get() = (parse(startsOnValue, required = true) as? Parsed.Invalid)?.message

    val endsOnError: String?
        get() {
            val end = parse(endsOnValue, required = false)
            if (end is Parsed.Invalid) return end.message
            val start = parse(startsOnValue, required = true)
            val before = end is Parsed.Date && start is Parsed.Date && end.date.isBefore(start.date)
            return RoutingText.END_BEFORE_START.takeIf { before }
        }

    val canSubmit: Boolean
        get() =
            canManage && !closed && !saved && write.canSend && !openWrite.busy && !editBusy &&
                (ruleId == null || etag != null)

    fun start() {
        if (closed) return
        loading = true
        ownScope.launch {
            try {
                readAll()
            } finally {
                loading = false
            }
        }
        companies?.search()
    }

    fun chooseTarget(choice: RoutingTarget) {
        if (locked) return
        target = choice
        edited()
    }

    /** Escolhe o grupo ([value] nulo limpa); limpa os códigos, que são exclusivos do grupo. */
    fun chooseGroup(value: RevenueGroup?) {
        if (locked) return
        group = value
        if (value != null) selectedCodes = emptySet()
        edited()
    }

    /** Marca ou desmarca o código; marcar limpa o grupo; passar de 50 é recusado. */
    fun toggleCode(id: String) {
        if (locked) return
        if (id in selectedCodes) {
            selectedCodes = selectedCodes - id
        } else {
            if (selectedCodes.size >= MAX_CODES) {
                note = RoutingText.TOO_MANY_CODES
                return
            }
            selectedCodes = selectedCodes + id
            group = null
        }
        edited()
    }

    /** Abre, para a reserva, a conta da empresa [company]; a conta nova vira o destino. Um envio só em voo. */
    fun openCompanyFolio(company: CompanyChoice) {
        if (!canOpenNow) return
        note = null
        // Com o resultado desconhecido, repetir é a mesma abertura (mesma chave, mesma empresa).
        val chosen = openRetry ?: company
        openingCompany = chosen
        openWrite.send(
            { intent -> WriteOutcome.Done(source.openCompanyFolio(reservationId, chosen.id, intent)) },
            { folio ->
                openingCompany = null
                adopt(folio)
                openedNotice = RoutingText.opened(folio.number, chosen.name)
            },
        )
    }

    private val canOpenNow: Boolean
        get() =
            canOpenCompanyFolio && !closed && !saved && !write.busy && !write.unconfirmed && !editBusy &&
                openWrite.canSend

    fun submit() {
        if (!canSubmit) return
        note = null
        editMessage = null
        val input = validated() ?: return
        if (ruleId == null) {
            write.send(
                { intent -> WriteOutcome.Done(source.createRule(input, intent).value) },
                {
                    saved = true
                    onSaved()
                },
            )
        } else {
            sendEdit(ruleId, checkNotNull(etag), input)
        }
    }

    fun close() {
        closed = true
        write.close()
        openWrite.close()
        jobs.cancel()
    }

    private fun edited() {
        write.edited()
        openWrite.edited()
    }

    /** O pedido pronto, ou nulo com o motivo em [note] (ou no campo): nada vai à rede. */
    private fun validated(): RoutingRuleInput? {
        val chosen = target
        val criterion = criterionOrNull()
        val start = parse(startsOnValue, required = true)
        note =
            when {
                chosen == null -> RoutingText.PICK_TARGET
                criterion == null -> RoutingText.PICK_CRITERION
                start !is Parsed.Date -> startsOnError
                else -> endsOnError
            }
        if (note != null) return null
        val end = (parse(endsOnValue, required = false) as? Parsed.Date)?.date
        val startDate = (start as Parsed.Date).date
        return RoutingRuleInput(sourceFolioId, checkNotNull(chosen).id, checkNotNull(criterion), startDate, end)
    }

    private fun criterionOrNull(): RoutingCriterion? =
        when {
            group != null -> RoutingCriterion.Group(checkNotNull(group))
            selectedCodes.isNotEmpty() -> RoutingCriterion.Codes(selectedCodes.toList())
            else -> null
        }

    private fun sendEdit(
        id: String,
        version: String,
        input: RoutingRuleInput,
    ) {
        editBusy = true
        ownScope.launch {
            try {
                val outcome = attemptRead { source.updateRule(id, version, input) }
                if (closed) return@launch
                outcome.fold({
                    saved = true
                    onSaved()
                }, { failEdit(apiErrorOf(it)) })
            } finally {
                editBusy = false
            }
        }
    }

    private suspend fun failEdit(failure: ApiError) {
        when {
            failure is ApiError.PreconditionFailed -> {
                reread(RoutingText.STALE)
            }

            classifyWriteFailure(failure) != WriteFailure.DEFINITIVE -> {
                reread(RoutingText.UNCONFIRMED_EDIT)
            }

            else -> {
                editMessage = failure.userMessage
                if ((failure as? ApiError.Problem)?.code == FOLIO_CLOSED) onFolioClosed()
            }
        }
    }

    /** Relê a regra e a aplica, com [text] de aviso; se a leitura falha, o `ETag` cai (nada salva) e o erro se soma. */
    private suspend fun reread(text: String?) {
        val id = ruleId ?: return
        val read = attemptRead { source.rule(id) }
        if (closed) return
        read.fold({
            apply(it.value, it.etag)
            editMessage = text
        }, {
            etag = null
            editMessage = listOfNotNull(text, apiErrorOf(it).userMessage).joinToString(" ")
        })
    }

    private fun apply(
        rule: RoutingRuleResponse,
        version: String,
    ) {
        val targetId = rule.targetFolioId.toString()
        target = targets.firstOrNull { it.id == targetId } ?: RoutingTarget(targetId, RoutingText.TARGET_UNKNOWN)
        group = RevenueGroup.entries.firstOrNull { it.value == (rule.revenueGroup as? Option.Some)?.value?.value }
        selectedCodes = rule.transactionCodeIds.map { it.toString() }.toSet()
        startsOnValue = dateText(rule.startsOn)
        endsOnValue = (rule.endsOn as? Option.Some)?.value?.let(::dateText).orEmpty()
        etag = version
    }

    private fun adopt(folio: FolioResponse) {
        val option = RoutingTarget(folio.id.toString(), folio.number)
        targets = targets.filter { it.id != option.id } + option
        target = option
    }

    /** Relê as contas da reserva (os destinos), depois de a leitura ter falhado. */
    fun retryTargets() {
        if (closed || loading) return
        ownScope.launch { readTargets() }
    }

    private suspend fun readTargets() {
        attemptRead { source.reservationFolios(reservationId) }.fold({ folios ->
            targetsError = null
            targets =
                folios
                    .filter { it.id.toString() != sourceFolioId && it.status == FolioResponse.Status.OPEN }
                    .map { RoutingTarget(it.id.toString(), it.number) }
        }, { targetsError = apiErrorOf(it).userMessage })
    }

    private suspend fun readAll() {
        readTargets()
        if (canReadCodes) readCodes()
        if (ruleId == null) {
            attemptRead { source.businessDate() }.onSuccess { startsOnValue = DateInput.format(it) }
        } else {
            reread(null)
        }
    }

    private suspend fun readCodes() {
        attemptRead { source.activeTransactionCodes() }.fold({ list ->
            codes = list.map { CodeOption(it.id.toString(), FolioText.code(it.code, it.name)) }
        }, { codesError = apiErrorOf(it).userMessage })
    }

    override fun toString(): String = "RoutingFormState(busy=$busy, saved=$saved)"
}

private sealed interface Parsed {
    data class Date(
        val date: LocalDate,
    ) : Parsed

    data class Invalid(
        val message: String,
    ) : Parsed

    data object Blank : Parsed
}

private fun parse(
    text: String,
    required: Boolean,
): Parsed =
    when (val result = DateInput.parse(text)) {
        InputResult.Empty -> if (required) Parsed.Invalid(RoutingText.START_REQUIRED) else Parsed.Blank
        is InputResult.Invalid -> Parsed.Invalid(result.message)
        is InputResult.Valid -> Parsed.Date(result.value.value)
    }

private fun dateText(iso: String): String = FolioText.date(iso)

private suspend fun <T> attemptRead(call: suspend () -> T): Result<T> =
    try {
        Result.success(call())
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        currentCoroutineContext().ensureActive()
        Result.failure(e)
    }

private fun apiErrorOf(e: Throwable): ApiError = e as? ApiError ?: ApiError.Network(e)
