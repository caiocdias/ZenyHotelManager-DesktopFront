package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** A escolha do provedor das abas: os códigos conhecidos e "Outro código", validado antes da rede. */
@Suppress("LongParameterList") // o estado da escolha e o que a tela entrega
@Composable
internal fun ProviderChoice(
    tag: String,
    code: String,
    otherCode: String,
    onOtherCode: (String) -> Unit,
    codeError: String?,
    onSelect: (String) -> Unit,
    onOpenOther: () -> Unit,
    enabled: Boolean = true,
) {
    Text(PaymentProvidersText.PROVIDER, style = MaterialTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        KNOWN_PAYMENT_PROVIDER_CODES.forEach { known ->
            FilterChip(
                selected = code == known,
                onClick = { onSelect(known) },
                enabled = enabled,
                label = { Text(known) },
                modifier = Modifier.testTag("$tag-provider-$known"),
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        OutlinedTextField(
            value = otherCode,
            onValueChange = onOtherCode,
            label = { Text(PaymentProvidersText.OTHER_CODE) },
            singleLine = true,
            enabled = enabled,
            isError = codeError != null,
            supportingText = codeError?.let { text -> { Text(text, modifier = Modifier.testTag("$tag-error-code")) } },
            modifier = Modifier.testTag("$tag-other-code"),
        )
        OutlinedButton(onClick = onOpenOther, enabled = enabled, modifier = Modifier.testTag("$tag-open-other")) {
            Text(PaymentProvidersText.OPEN_OTHER)
        }
    }
}
