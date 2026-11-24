package com.zeny.desktop.app.guests

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.design.feedback.ErrorState
import com.zeny.desktop.design.feedback.LoadingState
import com.zeny.desktop.sdk.model.GuestResponse

private val PROFILE_WIDTH = 720.dp

/**
 * O perfil do hóspede [guestId] em diálogo, com as abas Dados, Documentos, Dados FNRH, Consentimentos, Anexos e
 * Direitos do titular. O estado nasce aqui, com a chave da [source], do [guestId], das [permissions], das [files] e
 * das [approvals], e fecha quando o diálogo sai. Usado pela área Hóspedes e pelo seletor da Recepção. Ao fechar um
 * perfil que a edição salvou, chama também [onClosedAfterSave]. Sem as peças de arquivo ([files]), a aba Anexos não
 * envia e a aba Direitos do titular não exporta; sem [approvals] (fora da casca), as ações do titular seguem sem
 * aprovação.
 */
@Composable
@Suppress("LongParameterList") // o perfil (porta, id, permissões), as três peças opcionais da área e o fechar
fun GuestProfileDialog(
    source: GuestSource,
    guestId: String,
    permissions: Set<String>,
    onClosedAfterSave: () -> Unit = {},
    files: GuestFileTools? = null,
    approvals: GuestApprovals? = null,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val profile =
        remember(source, guestId, permissions, files, approvals) {
            GuestProfileState(source, guestId, permissions, scope, files, approvals)
        }
    DisposableEffect(profile) { onDispose { profile.close() } }
    GuestProfileContent(profile) {
        onClose()
        if (profile.saved) onClosedAfterSave()
    }
}

/**
 * A forma sem [GuestApprovals] (fora da casca): as ações do titular seguem sem aprovação. Fica porque há chamadas
 * por posição de `onClose` logo depois de `files`; quem tem a aprovação usa a forma completa.
 */
@Composable
@Suppress("LongParameterList") // a forma anterior, sem a aprovação
fun GuestProfileDialog(
    source: GuestSource,
    guestId: String,
    permissions: Set<String>,
    onClosedAfterSave: () -> Unit = {},
    files: GuestFileTools? = null,
    onClose: () -> Unit,
) = GuestProfileDialog(source, guestId, permissions, onClosedAfterSave, files, null, onClose)

@Composable
internal fun GuestProfileContent(
    profile: GuestProfileState,
    onClose: () -> Unit,
) {
    val edit = profile.edit
    AlertDialog(
        onDismissRequest = { if (profile.canDismiss) onClose() },
        modifier = Modifier.widthIn(max = PROFILE_WIDTH).testTag("guest-profile"),
        title = { Text(profile.version?.guest?.fullName ?: "Perfil do hóspede") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfileBody(profile)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (edit != null) {
                    OutlinedButton(onClick = profile::cancelEdit, enabled = !edit.busy) { Text("Cancelar") }
                    Button(
                        onClick = edit::save,
                        enabled = edit.canSave,
                        modifier = Modifier.testTag("guest-save"),
                    ) { Text("Salvar") }
                } else {
                    if (profile.tab == GuestTab.DATA) {
                        if (profile.canEdit) {
                            Button(onClick = profile::startEdit, modifier = Modifier.testTag("guest-edit")) {
                                Text("Editar")
                            }
                        } else {
                            profile.editHint?.let { Text(it, modifier = Modifier.testTag("guest-edit-wait")) }
                        }
                    }
                    // Como o dismiss: com escrita em curso, o resultado ficaria desconhecido.
                    OutlinedButton(
                        onClick = onClose,
                        enabled = profile.canDismiss,
                        modifier = Modifier.testTag("guest-close"),
                    ) { Text("Fechar") }
                }
            }
        },
    )
}

@Composable
private fun ProfileBody(profile: GuestProfileState) {
    val version = profile.version
    val error = profile.error
    when {
        version == null && error != null -> {
            ErrorState(error, profile::reload)
        }

        version == null -> {
            LoadingState()
        }

        else -> {
            val guest = version.guest
            profile.statusNotice?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("guest-status-notice"))
            }
            profile.mergedInto?.let {
                OutlinedButton(
                    onClick = profile::openMergedInto,
                    modifier = Modifier.testTag("guest-open-survivor"),
                ) { Text("Abrir o perfil atual") }
            }
            profile.notice?.let { Text(it, modifier = Modifier.testTag("guest-notice")) }
            GuestRestrictionSection(profile.restriction)
            // Rolável: com cinco abas na largura do diálogo, rótulos como "Consentimentos" quebrariam em duas linhas.
            PrimaryScrollableTabRow(selectedTabIndex = profile.tabs.indexOf(profile.tab), edgePadding = 0.dp) {
                profile.tabs.forEach { tab ->
                    Tab(
                        selected = profile.tab == tab,
                        onClick = { profile.selectTab(tab) },
                        text = { Text(tab.label) },
                        modifier = Modifier.testTag("guest-tab-${tab.name.lowercase()}"),
                    )
                }
            }
            TabBody(profile, guest)
        }
    }
}

@Composable
private fun TabBody(
    profile: GuestProfileState,
    guest: GuestResponse,
) {
    when (profile.tab) {
        GuestTab.DATA -> {
            val edit = profile.edit
            if (edit == null) GuestDataView(guest) else GuestDataForm(edit)
            GuestReadOnlyData(guest)
        }

        GuestTab.DOCUMENTS -> {
            GuestDocumentsTab(guest, profile.documents)
        }

        GuestTab.SENSITIVE -> {
            GuestSensitiveTab(profile.sensitive)
        }

        GuestTab.CONSENTS -> {
            GuestConsentsTab(profile.consents)
        }

        GuestTab.ATTACHMENTS -> {
            GuestAttachmentsTab(profile.attachments)
        }

        GuestTab.RIGHTS -> {
            GuestRightsTab(profile.rights)
        }
    }
}
