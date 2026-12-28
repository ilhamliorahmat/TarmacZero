package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.game.assets.AssetSettings
import com.example.game.assets.AssetSyncState
import com.example.game.assets.InstalledAssetPack
import com.example.ui.components.TarmacPanel
import com.example.ui.components.TarmacPrimaryButton
import com.example.ui.components.TarmacSecondaryButton
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.RacingGreen
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacBorder
import com.example.ui.theme.TarmacSurfaceHigh

@Composable
internal fun SettingsAssetsTab(
    assetSettings: AssetSettings,
    installedPacks: List<InstalledAssetPack>,
    syncState: AssetSyncState,
    onSaveUrls: (String, String) -> Unit,
    onSyncRemote: (String, String) -> Unit,
    onImportLocalZip: () -> Unit,
    onTogglePackEnabled: (String, Boolean) -> Unit,
    onDeletePack: (String) -> Unit
) {
    var primaryUrl by remember(assetSettings.primaryManifestUrl) {
        mutableStateOf(assetSettings.primaryManifestUrl)
    }
    var mirrorUrl by remember(assetSettings.mirrorManifestUrl) {
        mutableStateOf(assetSettings.mirrorManifestUrl)
    }
    val isBusy = syncState is AssetSyncState.Busy
    val builtInFallback = remember { BuildConfig.DEFAULT_FALLBACK_MANIFEST_URL.trim() }
    val hasAnyUrl = primaryUrl.trim().isNotEmpty() || mirrorUrl.trim().isNotEmpty() || builtInFallback.isNotEmpty()

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TarmacPanel(modifier = Modifier.weight(1f).fillMaxHeight(), cut = 10.dp) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("MODULAR ASSET SOURCES", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                Text(
                    text = "Core gameplay runs offline with built-in visuals and silent audio. Add optional HTTPS manifest URLs or import a local .zip pack for custom cars, props, textures, and sound.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )

                Text("PRIMARY MANIFEST URL (HTTPS)", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                OutlinedTextField(
                    value = primaryUrl,
                    onValueChange = { primaryUrl = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "https://github.com/.../manifest.json",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted.copy(alpha = 0.7f)
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("assets_primary_url_input"),
                    textStyle = MaterialTheme.typography.bodySmall,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = AsphaltWhite,
                        unfocusedTextColor = AsphaltWhite,
                        focusedBorderColor = FlameOrange,
                        unfocusedBorderColor = TarmacBorder
                    )
                )

                Text("MIRROR MANIFEST URL (OPTIONAL HTTPS)", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                OutlinedTextField(
                    value = mirrorUrl,
                    onValueChange = { mirrorUrl = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "https://your-host/game/assets/manifest.json",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted.copy(alpha = 0.7f)
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("assets_mirror_url_input"),
                    textStyle = MaterialTheme.typography.bodySmall,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = AsphaltWhite,
                        unfocusedTextColor = AsphaltWhite,
                        focusedBorderColor = FlameOrange,
                        unfocusedBorderColor = TarmacBorder
                    )
                )

                if (builtInFallback.isNotEmpty()) {
                    Text(
                        text = "Built-in GitHub Releases fallback is ready automatically if custom hosts are blank or blocked.",
                        style = MaterialTheme.typography.labelSmall,
                        color = RacingGreen
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TarmacSecondaryButton(
                        text = "Save URLs",
                        onClick = { onSaveUrls(primaryUrl.trim(), mirrorUrl.trim()) },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f),
                        testTag = "assets_save_urls_button"
                    )
                    TarmacPrimaryButton(
                        text = if (isBusy) "Syncing..." else "Download",
                        onClick = {
                            val p = primaryUrl.trim()
                            val m = mirrorUrl.trim()
                            onSaveUrls(p, m)
                            onSyncRemote(p, m)
                        },
                        enabled = hasAnyUrl && !isBusy,
                        icon = Icons.Default.Refresh,
                        modifier = Modifier.weight(1f),
                        testTag = "assets_sync_button"
                    )
                }

                TarmacSecondaryButton(
                    text = "Import Local .zip Pack",
                    onClick = onImportLocalZip,
                    enabled = !isBusy,
                    icon = Icons.Default.Add,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "assets_import_zip_button"
                )

                when (syncState) {
                    is AssetSyncState.Idle -> Unit
                    is AssetSyncState.Busy -> {
                        SyncStatusBanner(text = syncState.message, color = AmberGold)
                    }
                    is AssetSyncState.Success -> {
                        SyncStatusBanner(text = syncState.message, color = RacingGreen)
                    }
                    is AssetSyncState.Error -> {
                        SyncStatusBanner(text = syncState.message, color = FlameOrange)
                    }
                }
            }
        }

        TarmacPanel(modifier = Modifier.weight(1f).fillMaxHeight(), cut = 10.dp) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "INSTALLED PACKS (${installedPacks.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )

                if (installedPacks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TarmacSurfaceHigh.copy(alpha = 0.45f))
                            .border(1.dp, TarmacBorder)
                            .padding(14.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Using built-in procedural assets",
                                style = MaterialTheme.typography.labelLarge,
                                color = AsphaltWhite
                            )
                            Text(
                                text = "No external packs installed. Download from a manifest URL or import a local .zip package to swap cars, props, road textures, or audio cues.",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                        }
                    }
                } else {
                    installedPacks.forEach { pack ->
                        InstalledPackCard(
                            pack = pack,
                            enabledControls = !isBusy,
                            onToggleEnabled = { onTogglePackEnabled(pack.packId, it) },
                            onDelete = { onDeletePack(pack.packId) }
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Packs are verified with SHA-256 and kept purely cosmetic so car physics stay fair.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }
        }
    }
}

@Composable
private fun SyncStatusBanner(text: String, color: androidx.compose.ui.graphics.Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.6f))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(text = text, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun InstalledPackCard(
    pack: InstalledAssetPack,
    enabledControls: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(TarmacSurfaceHigh.copy(alpha = 0.55f))
            .border(1.dp, if (pack.enabled) RacingGreen.copy(alpha = 0.5f) else TarmacBorder)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = pack.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = AsphaltWhite,
                    maxLines = 1
                )
                Text(
                    text = "${pack.packId}  v${pack.version}  ${formatBytesCompact(pack.sizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted,
                    maxLines = 1
                )
            }
            Switch(
                checked = pack.enabled,
                enabled = enabledControls,
                onCheckedChange = onToggleEnabled,
                modifier = Modifier.testTag("assets_pack_toggle_${pack.packId}"),
                colors = SwitchDefaults.colors(checkedTrackColor = RacingGreen)
            )
            IconButton(
                onClick = onDelete,
                enabled = enabledControls,
                modifier = Modifier.testTag("assets_pack_delete_${pack.packId}")
            ) {
                Icon(
                    imageVector = ImageVector.vectorResource(R.drawable.ic_delete),
                    contentDescription = "Delete pack ${pack.name}",
                    tint = FlameOrange,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        if (pack.slotsFound.isNotEmpty()) {
            Text(
                text = "Slots: ${pack.slotsFound.joinToString(", ")}",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
        }
    }
}

private fun formatBytesCompact(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format("%.0f KB", kb)
    return String.format("%.2f MB", kb / 1024.0)
}
