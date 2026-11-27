package com.zeny.desktop.app.notifications

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.NotificationPreference
import com.zeny.desktop.core.facade.PreferenceChange
import com.zeny.desktop.design.feedback.errorMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Uma linha do diálogo: o tipo como o servidor o gravou ([saved]) e os dois canais como estão na tela. */
data class PreferenceRow(
    val saved: NotificationPreference,
    val inApp: Boolean,
    val push: Boolean,
) {
    val type: String get() = saved.type
    val description: String get() = saved.description
    val mandatory: Boolean get() = saved.mandatory

    /** "No painel" não se desliga num obrigatório. */
    val inAppEditable: Boolean get() = !mandatory

    /** "Push" só com "No painel" ligado. */
    val pushEditable: Boolean get() = inApp

    val changed: Boolean get() = inApp != saved.inApp || push != saved.push
}

/**
 * O diálogo de preferências de notificação: todos os tipos do catálogo, lidos do servidor a cada [open], com "No
 * painel" e "Push" por tipo. As regras do contrato valem antes da rede: o painel de um obrigatório fica ligado, e
 * desligar o painel desliga o push (push só com painel). [save] manda só os tipos mudados (nada mudado fecha sem
 * enviar); a recusa do servidor mostra a mensagem do catálogo e deixa a escolha na tela; o resultado desconhecido
 * avisa e relê. O push é do mobile: aqui só se mostra e grava a preferência.
 *
 * Como o `NotificationsState`: as mutações correm no [scope] da UI, sem trava; [close] cancela as chamadas em voo.
 */
class NotificationPreferencesState(
    private val source: NotificationsSource,
    scope: CoroutineScope,
) {
    var visible by mutableStateOf(false)
        private set
    var rows by mutableStateOf<List<PreferenceRow>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set

    /** A gravação em voo: não manda de novo, não muda nem fecha. */
    var saving by mutableStateOf(false)
        private set

    /** A falha da leitura, a recusa do servidor ou o aviso do resultado desconhecido. */
    var message by mutableStateOf<String?>(null)
        private set

    val canSave: Boolean get() = !loading && !saving && rows.isNotEmpty()

    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val stateScope = CoroutineScope(scope.coroutineContext + jobs)
    private var loadJob: Job? = null

    /** A leitura vigente: só ela baixa o [loading] (a cancelada por outro [open] termina depois de ele o ligar). */
    private var loadGeneration = 0
    private var closed = false

    /** Abre o diálogo e lê as preferências do servidor (sempre: o que outro aparelho gravou também aparece). */
    fun open() {
        if (closed || saving) return
        visible = true
        message = null
        rows = emptyList()
        loading = true
        loadJob?.cancel()
        val generation = ++loadGeneration
        loadJob =
            stateScope.launch {
                try {
                    rows = rowsOf(source.preferences())
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    message = errorMessage(e.asApiError())
                } finally {
                    if (generation == loadGeneration) loading = false
                }
            }
    }

    /** Liga ou desliga "No painel"; recusado num obrigatório. Desligar o painel desliga o push. */
    fun setInApp(
        index: Int,
        value: Boolean,
    ) {
        val row = rows.getOrNull(index) ?: return
        if (saving || !row.inAppEditable) return
        update(index, row.copy(inApp = value, push = row.push && value))
    }

    /** Liga ou desliga "Push"; ligar é recusado com o painel desligado. */
    fun setPush(
        index: Int,
        value: Boolean,
    ) {
        val row = rows.getOrNull(index) ?: return
        if (saving || (value && !row.pushEditable)) return
        update(index, row.copy(push = value))
    }

    /** Grava só os tipos mudados e fecha; nada mudado fecha sem enviar. */
    fun save() {
        if (closed || !visible || !canSave) return
        val changes = rows.filter { it.changed }.map { PreferenceChange(it.type, it.inApp, it.push) }
        if (changes.isEmpty()) {
            hide()
            return
        }
        saving = true
        message = null
        stateScope.launch {
            try {
                rows = rowsOf(source.updatePreferences(changes))
                hide()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                fail(e.asApiError())
            } finally {
                saving = false
            }
        }
    }

    /** Fecha sem gravar; não durante a gravação. */
    fun cancel() {
        if (saving) return
        loadJob?.cancel()
        loadGeneration++
        loading = false
        hide()
    }

    /** A sessão acabou ou a casca saiu de cena: cancela as chamadas em voo e não abre mais. */
    fun close() {
        closed = true
        jobs.cancel()
        visible = false
    }

    private suspend fun fail(failure: ApiError) {
        if (classifyWriteFailure(failure) == WriteFailure.DEFINITIVE) {
            message = errorMessage(failure)
            return
        }
        // A gravação pode ter acontecido: a tela passa a mostrar o que o servidor tem.
        message = NotificationText.UNKNOWN_PREFERENCES_RESULT
        try {
            rows = rowsOf(source.preferences())
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            // O aviso fica; a releitura vem no próximo [open].
            currentCoroutineContext().ensureActive()
        }
    }

    private fun hide() {
        visible = false
        message = null
    }

    private fun update(
        index: Int,
        row: PreferenceRow,
    ) {
        rows = rows.toMutableList().also { it[index] = row }
    }

    private fun rowsOf(preferences: List<NotificationPreference>) =
        preferences.map { PreferenceRow(it, it.inApp, it.push) }
}

private fun Exception.asApiError(): ApiError = this as? ApiError ?: ApiError.Network(this)
