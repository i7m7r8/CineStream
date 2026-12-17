package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.ExtensionKind
import com.example.data.model.InstalledExtension
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CinemaIndigo
import com.example.ui.theme.CinemaTeal
import com.example.ui.viewmodel.ExtensionsViewModel

@Composable
fun ExtensionsScreen(
    viewModel: ExtensionsViewModel,
    modifier: Modifier = Modifier
) {
    val extensions by viewModel.extensions.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var installInput by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(uiState.showInstallDialog) {
        if (!uiState.showInstallDialog) {
            installInput = ""
        }
    }

    val filtered = extensions.filter { it.kind == uiState.selectedKind }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Extensions Hub",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "Built-in Stremio, Nuvio & CloudStream protocols",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = { viewModel.openInstallDialog() },
                    colors = ButtonDefaults.buttonColors(containerColor = CinemaCrimson),
                    modifier = Modifier.testTag("install_extension_button")
                ) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Install")
                }
            }
        }

        // Segmented Kind Selector with live counts
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ExtensionKind.entries.forEachIndexed { index, kind ->
                    val count = extensions.count { it.kind == kind }
                    SegmentedButton(
                        selected = uiState.selectedKind == kind,
                        onClick = { viewModel.selectKind(kind) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = ExtensionKind.entries.size
                        ),
                        modifier = Modifier.testTag("ext_tab_${kind.name.lowercase()}")
                    ) {
                        Text(
                            text = when (kind) {
                                ExtensionKind.STREMIO -> "Stremio ($count)"
                                ExtensionKind.NUVIO -> "Nuvio ($count)"
                                ExtensionKind.CLOUDSTREAM -> "Cloud ($count)"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Status Feedback Banner
        if (!uiState.statusMessage.isNullOrBlank()) {
            item {
                Surface(
                    color = if (uiState.isError) MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
                    else CinemaTeal.copy(alpha = 0.16f),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(
                        1.dp,
                        if (uiState.isError) MaterialTheme.colorScheme.error else CinemaTeal
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    ) {
                        Text(
                            text = uiState.statusMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { viewModel.clearMessage() }) {
                            Text("OK")
                        }
                    }
                }
            }
        }

        // Architecture note for CloudStream / Nuvio / Stremio
        item {
            val infoText = when (uiState.selectedKind) {
                ExtensionKind.STREMIO -> "Supports Stremio v3 HTTP addons (manifest.json, stremio://, stream, catalog & subtitles)."
                ExtensionKind.NUVIO -> "Supports Nuvio single-plugin JSON manifests and multi-provider plugin repositories."
                ExtensionKind.CLOUDSTREAM -> "Supports CloudStream repo.json / plugins.json repositories and HTTP/JSON extractors."
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Extension,
                        contentDescription = null,
                        tint = CinemaAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = infoText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Text(
                    text = "No ${uiState.selectedKind.displayName}s installed yet. Tap Install to add a URL.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            }
        } else {
            items(filtered, key = { it.id }) { ext ->
                ExtensionCard(
                    ext = ext,
                    onToggle = { enabled -> viewModel.toggleEnabled(ext.id, enabled) },
                    onUninstall = { viewModel.uninstall(ext.id) }
                )
            }
        }
    }

    if (uiState.showInstallDialog) {
        val placeholder = when (uiState.selectedKind) {
            ExtensionKind.STREMIO -> "https://addon.example.com/manifest.json"
            ExtensionKind.NUVIO -> "https://example.com/nuvio-repo.json or paste JSON"
            ExtensionKind.CLOUDSTREAM -> "https://example.com/repo.json or plugins.json"
        }
        AlertDialog(
            onDismissRequest = { viewModel.dismissInstallDialog() },
            title = { Text("Install ${uiState.selectedKind.displayName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter addon/repository URL or paste manifest JSON:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = installInput,
                        onValueChange = { installInput = it },
                        placeholder = { Text(placeholder) },
                        maxLines = 5,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("extension_url_input")
                    )

                    if (uiState.selectedKind == ExtensionKind.STREMIO) {
                        OutlinedButton(
                            enabled = !uiState.isInstalling,
                            onClick = { installInput = "https://opensubtitles-v3.strem.io/manifest.json" },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Fill OpenSubtitles v3 (FOSS Subtitles)")
                        }
                    }

                    if (!uiState.dialogError.isNullOrBlank()) {
                        Text(
                            text = uiState.dialogError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (uiState.isInstalling) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Fetching & validating manifest...", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = installInput.isNotBlank() && !uiState.isInstalling,
                    onClick = {
                        viewModel.installExtension(uiState.selectedKind, installInput)
                    },
                    modifier = Modifier.testTag("confirm_install_extension")
                ) {
                    Text("Install")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !uiState.isInstalling,
                    onClick = { viewModel.dismissInstallDialog() }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ExtensionCard(
    ext: InstalledExtension,
    onToggle: (Boolean) -> Unit,
    onUninstall: () -> Unit
) {
    val accent = when (ext.kind) {
        ExtensionKind.STREMIO -> CinemaIndigo
        ExtensionKind.NUVIO -> CinemaTeal
        ExtensionKind.CLOUDSTREAM -> CinemaAmber
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ext_card_${ext.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = ext.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = accent.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "v${ext.version}",
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = ext.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(8.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!ext.isBuiltIn) {
                        IconButton(
                            onClick = onUninstall,
                            modifier = Modifier.testTag("uninstall_ext_${ext.id}")
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Uninstall extension",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = ext.isEnabled,
                        onCheckedChange = onToggle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = CinemaCrimson
                        ),
                        modifier = Modifier.testTag("toggle_ext_${ext.id}")
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (ext.isBuiltIn) {
                    CapabilityChip("BUILT-IN FOSS", CinemaTeal)
                }
                ext.capabilities.take(3).forEach { cap ->
                    CapabilityChip(cap.uppercase(), MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun CapabilityChip(label: String, textColor: Color) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(5.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
