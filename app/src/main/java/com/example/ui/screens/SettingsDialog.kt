package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.UserProfile
import com.example.data.remote.BackendHealthResult

@Composable
fun SettingsDialog(
    userEmail: String,
    profile: UserProfile?,
    darkThemeEnabled: Boolean,
    backendHealth: BackendHealthResult?,
    onToggleDarkTheme: (Boolean) -> Unit,
    onSavePreferences: (preferredLanguage: String, backendBaseUrl: String) -> Unit,
    onTestBackend: (String) -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    var lang by remember(profile) { mutableStateOf(profile?.preferredLanguage ?: "eng+kan") }
    var backendUrl by remember(profile) { mutableStateOf(profile?.backendBaseUrl ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = userEmail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Dark Theme", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = darkThemeEnabled, onCheckedChange = onToggleDarkTheme)
                }

                HorizontalDivider()

                Text("OCR Language", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("eng+kan" to "Kan+Eng", "kan" to "Kannada", "eng" to "English").forEach { (code, lbl) ->
                        FilterChip(
                            selected = lang == code,
                            onClick = { lang = code },
                            label = { Text(lbl, maxLines = 1, softWrap = false) }
                        )
                    }
                }

                HorizontalDivider()

                Text("Backend URL", style = MaterialTheme.typography.labelMedium)
                OutlinedTextField(
                    value = backendUrl,
                    onValueChange = { backendUrl = it },
                    placeholder = { Text("https://api.example.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (backendUrl.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(onClick = { onTestBackend(backendUrl) }) {
                            Text("Test")
                        }
                        if (backendHealth != null) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (backendHealth.reachable) "Online" else "Offline",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (backendHealth.reachable) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                OutlinedButton(
                    onClick = onSignOut,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sign_out_button")
                ) {
                    Text("Sign Out", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSavePreferences(lang, backendUrl.trim())
                    onDismiss()
                }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
