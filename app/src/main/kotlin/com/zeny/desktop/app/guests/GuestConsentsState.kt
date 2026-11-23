package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.sdk.model.ConsentResponse
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val MANAGE = "guests.profiles.manage"

/**
 * A aba Consentimentos do [profile]: a lista vem junto com o perfil ([load]); com `guests.profiles.manage`, concede
 * (finalidade e origem escolhidas, só no perfil `ACTIVE`) e revoga (origem escolhida e confirmação, em qualquer
 * situação do perfil: o contrato nunca recusa a revogação). Cada escrita passa pela trava única do perfil: nenhuma com
 * a edição dos Dados aberta ou com outra escrita em voo. A resposta não traz `ETag`, então, ao terminar, a lista e o
 * perfil são relidos, e a escrita só termina com a releitura do perfil. Os instantes aparecem no fuso do hotel.
 *
 * Nasce com o [GuestProfileState], que o fecha.
 */
@Suppress("TooManyFunctions") // carga, conceder, revogar com confirmação, a linha de cada consentimento e fechar
class GuestConsentsState(
    private val profile: GuestProfileState,
    private val source: GuestSource,
    permissions: Set<String>,
    scope: CoroutineScope,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val mayManage = MANAGE in permissions

    var items by mutableStateOf<List<ConsentResponse>>(emptyList())
        private set

    var loading by mutableStateOf(false)
        private set

    /** A falha da última leitura da lista, já em texto de pessoa. */
    var loadError by mutableStateOf<String?>(null)
        private set

    /** Uma escrita (conceder ou revogar) em curso, até a resposta do servidor. */
    var busy by mutableStateOf(false)
        private set

    /** A recusa da última ação, já em texto de pessoa. */
    var error by mutableStateOf<String?>(null)
        private set

    private var chosenPurpose by mutableStateOf<String?>(null)
    private var chosenSource by mutableStateOf<String?>(null)

    /**
     * A finalidade e a origem escolhidas para conceder (valores seriais); nulas sem escolha. Só aceitam os valores de
     * [GuestText.PURPOSES] e [GuestText.SOURCES] (ou nulo): um valor fora deles é ignorado e nunca vai à porta.
     */
    var grantPurpose: String?
        get() = chosenPurpose
        set(value) {
            if (value == null || value in GuestText.PURPOSES) chosenPurpose = value
        }

    var grantSource: String?
        get() = chosenSource
        set(value) {
            if (value == null || value in GuestText.SOURCES) chosenSource = value
        }

    /** O consentimento que "Revogar" pediu para revogar, à espera da origem e da confirmação. */
    var pendingRevoke by mutableStateOf<ConsentResponse?>(null)
        private set

    var revokeSource by mutableStateOf<String?>(null)
        private set

    private var zone by mutableStateOf<ZoneId?>(null)
    private var loadGeneration = 0
    private var loadedFor: String? = null
    private var closed = false

    private val free: Boolean get() = !closed && profile.edit == null && !profile.writeBusy

    val canGrant: Boolean
        get() = mayManage && free && profile.version?.guest?.status == GuestResponse.Status.ACTIVE

    val canRevoke: Boolean get() = mayManage && free && profile.version != null

    /** A escrita em voo é deste estado (o POST ou a releitura do perfil que o segue). */
    private var ownWrite by mutableStateOf(false)

    /** Por que conceder e revogar estão fora do ar: a edição dos Dados aberta ou outra escrita do perfil em voo. */
    val manageHint: String?
        get() =
            when {
                !mayManage -> null
                profile.edit != null -> GuestText.FINISH_EDIT_FIRST
                profile.writeBusy && !ownWrite -> GuestText.WAIT_OTHER_WRITE
                else -> null
            }

    /** Só com a lista lida e um `DIETARY_RESTRICTIONS` ativo; carregando ou em falha, a restrição fica travada. */
    val hasActiveDietaryConsent: Boolean
        get() =
            !loading && loadError == null &&
                items.any { it.active && it.purpose == ConsentResponse.Purpose.DIETARY_RESTRICTIONS }

    /** O aviso da confirmação: revogar as restrições alimentares apaga a restrição gravada. */
    val revokeWarning: String?
        get() =
            GuestText.DIETARY_REVOKE_WARNING.takeIf {
                pendingRevoke?.purpose == ConsentResponse.Purpose.DIETARY_RESTRICTIONS
            }

    /** Lê a lista de [guestId]; a de outro hóspede some antes, e uma leitura superada é descartada. */
    internal fun load(guestId: String) {
        if (closed) return
        val mine = ++loadGeneration
        if (loadedFor != guestId) items = emptyList()
        loadedFor = guestId
        pendingRevoke = null
        loading = true
        loadError = null
        ownScope.launch {
            try {
                val read = source.consents(guestId)
                if (mine == loadGeneration) {
                    items = read
                    loading = false
                }
                if (zone == null) zone = hotelZone()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == loadGeneration) loadError = (e as? ApiError ?: ApiError.Network(e)).userMessage
            } finally {
                if (mine == loadGeneration) loading = false
            }
        }
    }

    fun grant() {
        if (!canGrant) return
        val purpose = grantPurpose
        val origin = grantSource
        if (purpose == null || origin == null) {
            error = GuestText.CHOOSE_PURPOSE_AND_SOURCE
            return
        }
        write({ source.grantConsent(it, purpose, origin) }) {
            grantPurpose = null
            grantSource = null
        }
    }

    /** Pede para revogar o consentimento ativo: nada vai ao servidor antes da origem e de [confirmRevoke]. */
    fun revoke(consentId: String) {
        if (!canRevoke) return
        revokeSource = null
        pendingRevoke = items.firstOrNull { it.id.toString() == consentId && it.active }
    }

    fun chooseRevokeSource(value: String) {
        if (value in GuestText.SOURCES) revokeSource = value
    }

    fun cancelRevoke() {
        pendingRevoke = null
        revokeSource = null
    }

    fun confirmRevoke() {
        val pending = pendingRevoke
        val origin = revokeSource
        if (pending == null || origin == null) return
        cancelRevoke()
        if (canRevoke) write({ source.revokeConsent(it, pending.id.toString(), origin) })
    }

    /** O consentimento em texto: a finalidade, a situação e quando e por qual origem foi concedido ou revogado. */
    fun line(consent: ConsentResponse): String {
        val granted = "concedido em ${instant(consent.grantedAt)} (${GuestText.source(consent.grantedSource.value)})"
        val superseded = consent.supersededAt.valueOrNull()
        val situation =
            when {
                superseded != null -> {
                    "substituído numa unificação de perfis em ${instant(superseded)}; $granted"
                }

                !consent.active -> {
                    val by = consent.revokedSource.valueOrNull()?.let { GuestText.source(it.value) }
                    "revogado em ${instant(consent.revokedAt.valueOrNull())} (${by ?: GuestText.NOT_FILLED}); $granted"
                }

                else -> {
                    "ativo, $granted"
                }
            }
        return "${GuestText.purpose(consent.purpose.value)}: $situation"
    }

    fun close() {
        closed = true
        cancelRevoke()
        jobs.cancel()
    }

    override fun toString(): String = "GuestConsentsState(items=${items.size}, busy=$busy)"

    /**
     * Uma escrita de consentimento, sob a trava única do perfil. Com sucesso, a lista e o perfil são relidos, e a trava
     * só se solta quando a releitura do perfil termina; com falha, solta-se na hora.
     */
    private fun write(
        call: suspend (guestId: String) -> ConsentResponse,
        onDone: () -> Unit = {},
    ) {
        if (!profile.tryBeginWrite()) return
        ownWrite = true
        val guestId = profile.guestId
        error = null
        busy = true
        ownScope.launch {
            var written = false
            try {
                call(guestId)
                written = !closed
                if (written) onDone()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (!closed) error = (e as? ApiError ?: ApiError.Network(e)).userMessage
            } finally {
                busy = false
                if (written) {
                    profile.rereadVersion(guestId) { ownWrite = false }
                    load(guestId)
                } else {
                    ownWrite = false
                    profile.endWrite()
                }
            }
        }
    }

    /** Sem o fuso, os instantes aparecem como "—"; a lista não falha por isso. */
    private suspend fun hotelZone(): ZoneId? =
        try {
            source.businessDay().zone
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }

    private fun instant(iso: String?): String = iso?.let { ReceptionText.instant(it, zone) } ?: GuestText.NOT_FILLED
}

private fun <T> Option<T?>.valueOrNull(): T? = (this as? Option.Some)?.value
