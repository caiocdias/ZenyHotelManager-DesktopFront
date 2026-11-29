package com.zeny.desktop.app.endofday

import com.zeny.desktop.core.facade.EndOfDayRun
import com.zeny.desktop.core.facade.RunIssue
import com.zeny.desktop.core.facade.RunStep
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.ExtensibleEnumLabels
import com.zeny.desktop.core.types.HotelClock
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.MoneyInput
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val INSTANT_FORMAT = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm")

/** Os textos de pessoa do fechamento do dia. */
@Suppress("TooManyFunctions") // um texto por linha que a área mostra
object EndOfDayText {
    const val AREA = "Fechamento do dia"
    const val UNAVAILABLE = "Fechamento do dia indisponível nesta conexão."
    const val TAB_PENDING = "Pendências"
    const val TAB_RUNS = "Execuções"
    const val FOLIOS = "Contas com saldo"
    const val SHIFTS = "Turnos de caixa abertos"
    const val FNRH = "Envios à FNRH pendentes"
    const val PIX = "Pix a alocar"
    const val NO_FOLIOS = "Nenhuma conta com saldo."
    const val NO_SHIFTS = "Nenhum turno de caixa aberto."
    const val NO_FNRH = "Nenhum envio à FNRH pendente."
    const val NO_PIX = "Nenhum Pix a alocar."
    const val SAVE_CSV = "Salvar CSV"
    const val SAVE_XLSX = "Salvar XLSX"
    const val PENDING_FILE_NAME = "pendencias-do-fechamento"
    const val REFRESH = "Atualizar"
    const val RETRY = "Tentar de novo"
    const val OPEN_FOLIO = "Abrir conta"
    const val OPEN_RESERVATION = "Ver reserva"
    const val GO_TO_CASHIER = "Ir para o caixa"
    const val FOLIO_DIALOG = "Conta"
    const val CLOSE = "Fechar"
    const val REMOVED_RESERVATION = "Reserva removida"
    const val NO_RUNS = "Nenhum fechamento registrado."
    const val NO_ISSUES = "Nenhuma pendência neste fechamento."
    const val LOAD_MORE = "Carregar mais"
    const val STEPS = "Etapas"
    const val RUN_ISSUES = "Pendências do fechamento"
    const val RESOLVED = "Resolvida"
    const val START = "Fechar o dia"
    const val RESUME = "Retomar"
    const val CANCEL = "Cancelar"
    const val UNCONFIRMED =
        "Não foi possível confirmar o resultado do fechamento. Confira a lista abaixo antes de tentar de novo."
    private const val NO_TIME = "—"
    private const val SEPARATOR = " · "

    private val operations =
        ExtensibleEnumLabels(
            mapOf(
                "REGISTER_RESERVATION" to "Registro da reserva",
                "UPDATE_RESERVATION" to "Alteração da reserva",
                "CANCEL_RESERVATION" to "Cancelamento da reserva",
                "CHECK_IN" to "Check-in",
                "UNDO_CHECK_IN" to "Check-in desfeito",
                "CHECK_OUT" to "Check-out",
                "NO_SHOW" to "Não comparecimento",
            ),
        )

    private val fnrhStatuses =
        ExtensibleEnumLabels(mapOf("PENDING" to "Não enviada", "FAILED" to "Com falha", "INVALID" to "Inválida"))

    private val failures =
        ExtensibleEnumLabels(
            mapOf(
                "VALIDATION" to "Dados recusados",
                "UNAUTHORIZED" to "Credencial recusada",
                "FORBIDDEN" to "Acesso negado",
                "NOT_FOUND" to "Não encontrada no serviço",
                "SERVER_ERROR" to "Erro no serviço",
                "UNAVAILABLE" to "Serviço indisponível",
                "UNKNOWN_OUTCOME" to "Resultado desconhecido",
                "INTERNAL_ERROR" to "Erro interno",
                "REMOTE_CANCELLED" to "Cancelada no serviço",
                "NO_REMOTE_OPERATION" to "Sem operação no serviço",
                "REMOTE_NO_SHOW" to "Não comparecimento no serviço",
            ),
        )

    private val methods = ExtensibleEnumLabels(mapOf("PIX" to "Pix"))

    private val runStatuses =
        ExtensibleEnumLabels(mapOf("RUNNING" to "Em andamento", "FAILED" to "Com falha", "COMPLETED" to "Concluída"))

    private val stepStatuses =
        ExtensibleEnumLabels(
            mapOf(
                "PENDING" to "Pendente",
                "RUNNING" to "Em andamento",
                "COMPLETED" to "Concluída",
                "FAILED" to "Com falha",
                "SKIPPED" to "Pulada",
            ),
        )

    private val triggers = ExtensibleEnumLabels(mapOf("AUTOMATIC" to "Automático", "MANUAL" to "Manual"))

    /** O aviso depois de salvar na [folder] escolhida: o arquivo sai do controle do app. */
    fun saved(folder: String): String =
        "Arquivo salvo em $folder. Ele fica fora do controle do app: guarde-o em local seguro."

    /** "Conta <número> · Reserva <código> · Saída: dd/MM/aaaa · Saldo: R$ …". */
    fun folio(
        number: String,
        reservationCode: String,
        departure: BusinessDate,
        balance: Money,
    ): String =
        listOf(
            "Conta $number",
            "Reserva $reservationCode",
            "Saída: ${DateInput.format(departure)}",
            "Saldo: ${MoneyInput.format(balance)}",
        ).joinToString(SEPARATOR)

    /** "Turno <número> · Ponto de caixa: … · Data de abertura: dd/MM/aaaa · Aberto em: dd/MM/aaaa HH:mm". */
    fun shift(
        number: String,
        cashPoint: String,
        openedOn: BusinessDate,
        openedAt: Instant,
        zone: ZoneId?,
    ): String =
        listOf(
            "Turno $number",
            "Ponto de caixa: $cashPoint",
            "Data de abertura: ${DateInput.format(openedOn)}",
            "Aberto em: ${instant(openedAt, zone)}",
        ).joinToString(SEPARATOR)

    /** A reserva (ou "Reserva removida"), a operação, a situação, as tentativas e, se houver, a última falha. */
    @Suppress("LongParameterList") // os campos do envio que a linha mostra
    fun fnrh(
        reservationCode: String?,
        operation: String,
        status: String,
        attempts: Int,
        lastFailure: String?,
    ): String =
        listOfNotNull(
            reservationCode?.let { "Reserva $it" } ?: REMOVED_RESERVATION,
            "Operação: ${operations.label(operation)}",
            "Situação: ${fnrhStatuses.label(status)}",
            "Tentativas: $attempts",
            lastFailure?.let { "Última falha: ${failures.label(it)}" },
        ).joinToString(SEPARATOR)

    /** "Conta <número> · R$ … · Forma: … · Confirmado em: dd/MM/aaaa HH:mm". */
    fun pix(
        folioNumber: String,
        amount: Money,
        method: String,
        confirmedAt: Instant,
        zone: ZoneId?,
    ): String =
        listOf(
            "Conta $folioNumber",
            MoneyInput.format(amount),
            "Forma: ${methods.label(method)}",
            "Confirmado em: ${instant(confirmedAt, zone)}",
        ).joinToString(SEPARATOR)

    /** "dd/MM/aaaa · <situação> · Disparo: … · Início: dd/MM/aaaa HH:mm" e, se terminou, "· Fim: …". */
    fun run(
        run: EndOfDayRun,
        zone: ZoneId?,
    ): String =
        listOfNotNull(
            DateInput.format(run.businessDate),
            runStatuses.label(run.status),
            "Disparo: ${triggers.label(run.trigger)}",
            "Início: ${instant(run.startedAt, zone)}",
            run.finishedAt?.let { "Fim: ${instant(it, zone)}" },
        ).joinToString(SEPARATOR)

    /** O nome como o servidor manda, a situação, as tentativas e, se houver, o início, o fim e o resultado. */
    fun step(
        step: RunStep,
        zone: ZoneId?,
    ): String =
        listOfNotNull(
            step.name,
            stepStatuses.label(step.status),
            step.startedAt?.let { "Início: ${instant(it, zone)}" },
            step.finishedAt?.let { "Fim: ${instant(it, zone)}" },
            "Tentativas: ${step.attempts}",
            step.result?.let { "Resultado: $it" },
        ).joinToString(SEPARATOR)

    /** O `kind` e a `message` como o servidor manda, a etapa (se houver), a hora e, se for o caso, "Resolvida". */
    fun issue(
        issue: RunIssue,
        zone: ZoneId?,
    ): String =
        listOfNotNull(
            issue.kind,
            issue.message,
            issue.stepName?.let { "Etapa: $it" },
            "Registrada em: ${instant(issue.createdAt, zone)}",
            RESOLVED.takeIf { issue.resolved },
        ).joinToString(SEPARATOR)

    /** O texto fixo da confirmação de "Fechar o dia", com a data operacional que vai ao servidor. */
    fun confirmStart(date: BusinessDate): String =
        "Fechar o dia ${DateInput.format(date)}? O fechamento lança as diárias, marca os não comparecimentos e " +
            "avança a data operacional. Não pode ser desfeito."

    /** A data operacional relida mudou com o diálogo aberto: ele fecha sem enviar. */
    fun dateChanged(date: BusinessDate): String = "A data operacional mudou para ${DateInput.format(date)}."

    /** A mensagem do catálogo para `END_OF_DAY_DATE_MISMATCH` e, se o servidor mandou, a data corrente. */
    fun dateMismatch(
        message: String,
        current: BusinessDate?,
    ): String = current?.let { "$message Data operacional atual: ${DateInput.format(it)}." } ?: message

    /** O instante no fuso do hotel; sem o fuso, "—" (nunca o da JVM). */
    private fun instant(
        at: Instant,
        zone: ZoneId?,
    ): String = zone?.let { HotelClock(it).local(at).format(INSTANT_FORMAT) } ?: NO_TIME
}
