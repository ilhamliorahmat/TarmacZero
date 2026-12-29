package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.game.assets.AssetCatalogSnapshot
import com.example.game.assets.AssetPackCategory
import com.example.game.assets.AssetSettings
import com.example.game.assets.AssetSyncState
import com.example.game.assets.InstalledAssetPack
import com.example.game.assets.InstalledMatrixItem
import com.example.game.assets.RemotePackCatalogEntry
import com.example.ui.components.TarmacPanel
import com.example.ui.components.TarmacPrimaryButton
import com.example.ui.components.TarmacSecondaryButton
import com.example.ui.components.rememberSlantShape
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.RacingGreen
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacBorder
import com.example.ui.theme.TarmacDeep
import com.example.ui.theme.TarmacSurfaceHigh

@Composable
internal fun SettingsAssetsTab(
    assetSettings: AssetSettings,
    installedPacks: List<InstalledAssetPack>,
    remoteCatalog: AssetCatalogSnapshot?,
    syncState: AssetSyncState,
    initialFilter: AssetPackCategory? = null,
    onSaveUrls: (String, String) -> Unit,
    onCheckCatalog: (String, String) -> Unit,
    onInstallCatalogPack: (String) -> Unit,
    onInstallBatchPacks: (List<RemotePackCatalogEntry>) -> Unit = {},
    onSyncAllRemote: (String, String) -> Unit,
    onCancelSync: () -> Unit,
    onImportLocalZip: () -> Unit,
    onTogglePackEnabled: (String, Boolean) -> Unit,
    onDeletePack: (String) -> Unit,
    installedMatrixItems: List<InstalledMatrixItem> = emptyList(),
    onImportMatrixAsset: () -> Unit = {},
    onDeleteMatrixAsset: (String) -> Unit = {}
) {
    var selectedFilter by remember(initialFilter) { mutableStateOf(initialFilter) }
    var primaryUrl by remember(assetSettings.primaryManifestUrl) {
        mutableStateOf(assetSettings.primaryManifestUrl)
    }
    var mirrorUrl by remember(assetSettings.mirrorManifestUrl) {
        mutableStateOf(assetSettings.mirrorManifestUrl)
    }
    var showAdvancedSources by remember { mutableStateOf(false) }

    val isBusy = syncState is AssetSyncState.Busy
    val busyState = syncState as? AssetSyncState.Busy
    val builtInFallback = remember { BuildConfig.DEFAULT_FALLBACK_MANIFEST_URL.trim() }
    val hasAnyUrl = primaryUrl.trim().isNotEmpty() || mirrorUrl.trim().isNotEmpty() || builtInFallback.isNotEmpty()
    val hasUpdates = remoteCatalog?.hasUpdates == true
    val filterOptions: List<Pair<String, AssetPackCategory?>> = remember {
        listOf(
            "All" to null,
            "Maps" to AssetPackCategory.MAPS,
            "Cars" to AssetPackCategory.CARS,
            "Textures" to AssetPackCategory.TEXTURES,
            "Audio" to AssetPackCategory.AUDIO
        )
    }
    val filteredCatalogEntries = remember(remoteCatalog, selectedFilter) {
        val all = remoteCatalog?.entries.orEmpty()
        if (selectedFilter == null) all else all.filter { it.entry.category == selectedFilter }
    }
    val filteredInstalledPacks = remember(installedPacks, selectedFilter) {
        if (selectedFilter == null) installedPacks else installedPacks.filter { it.category == selectedFilter }
    }
    val filteredUpdates = remember(filteredCatalogEntries) {
        filteredCatalogEntries.filter { it.compatible && it.updateAvailable }
    }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Left column: Available Data Pack Catalog + Collapsed Advanced Sources
        TarmacPanel(modifier = Modifier.weight(1.08f).fillMaxHeight(), cut = 10.dp) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("DATA PACK CATALOG", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                        Text(
                            text = if (remoteCatalog != null) {
                                "Source: ${remoteCatalog.sourceLabel} (${remoteCatalog.entries.size} pack(s))"
                            } else {
                                "Core cars and tracks run offline procedurally."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (hasUpdates) AmberGold else SlateMuted
                        )
                    }
                    if (isBusy) {
                        TarmacSecondaryButton(
                            text = "Cancel",
                            onClick = onCancelSync,
                            icon = Icons.Default.Close,
                            destructive = true,
                            testTag = "assets_cancel_button"
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TarmacPrimaryButton(
                        text = if (isBusy) "Working..." else "Check Updates",
                        onClick = {
                            val p = primaryUrl.trim()
                            val m = mirrorUrl.trim()
                            onSaveUrls(p, m)
                            onCheckCatalog(p, m)
                        },
                        enabled = hasAnyUrl && !isBusy,
                        icon = Icons.Default.Refresh,
                        modifier = Modifier.weight(1f),
                        testTag = "assets_check_catalog_button"
                    )
                    TarmacSecondaryButton(
                        text = "Update All",
                        onClick = {
                            val p = primaryUrl.trim()
                            val m = mirrorUrl.trim()
                            onSaveUrls(p, m)
                            onSyncAllRemote(p, m)
                        },
                        enabled = hasAnyUrl && !isBusy && (remoteCatalog == null || hasUpdates),
                        modifier = Modifier.weight(0.85f),
                        testTag = "assets_sync_button"
                    )
                }

                when (syncState) {
                    is AssetSyncState.Idle -> Unit
                    is AssetSyncState.Busy -> {
                        SyncProgressBanner(
                            text = syncState.message,
                            progress = syncState.progress,
                            color = AmberGold
                        )
                    }
                    is AssetSyncState.Success -> {
                        SyncStatusBanner(text = syncState.message, color = RacingGreen)
                    }
                    is AssetSyncState.Error -> {
                        SyncStatusBanner(text = syncState.message, color = FlameOrange)
                    }
                }

                // Category filter pills
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    filterOptions.forEach { (label, cat) ->
                        SettingOptionChip(
                            label = label,
                            selected = selectedFilter == cat,
                            enabled = true,
                            onClick = { selectedFilter = cat },
                            testTag = "assets_filter_${cat?.name?.lowercase() ?: "all"}"
                        )
                    }
                }

                if (selectedFilter != null && filteredUpdates.isNotEmpty()) {
                    TarmacPrimaryButton(
                        text = "Install All ${selectedFilter!!.label} (${filteredUpdates.size})",
                        onClick = { onInstallBatchPacks(filteredUpdates) },
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "assets_install_all_${selectedFilter!!.name.lowercase()}"
                    )
                }

                if (remoteCatalog == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TarmacSurfaceHigh.copy(alpha = 0.45f))
                            .border(1.dp, TarmacBorder)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "Tap Check Updates to browse modular DLC packs (maps, cars, textures, and audio).",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                } else if (filteredCatalogEntries.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TarmacSurfaceHigh.copy(alpha = 0.45f))
                            .border(1.dp, TarmacBorder)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = if (selectedFilter == null) {
                                "Catalog is reachable. No downloadable data packs are published yet."
                            } else {
                                "No ${selectedFilter!!.label.lowercase()} packs found in this catalog."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                } else {
                    filteredCatalogEntries.forEach { item ->
                        CatalogPackCard(
                            item = item,
                            isDownloadingThis = busyState?.activePackId == item.entry.packId,
                            controlsEnabled = !isBusy,
                            onInstallOrUpdate = { onInstallCatalogPack(item.entry.packId) }
                        )
                    }
                }

                TarmacPrimaryButton(
                    text = "Import .mrf / .mrf.pak (Matrix)",
                    onClick = onImportMatrixAsset,
                    enabled = !isBusy,
                    icon = Icons.Default.Add,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "assets_import_mrf_button"
                )

                TarmacSecondaryButton(
                    text = "Import Local .zip Pack (Legacy)",
                    onClick = onImportLocalZip,
                    enabled = !isBusy,
                    icon = Icons.Default.Add,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "assets_import_zip_button"
                )

                // Collapsed Advanced Sources section
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .background(TarmacSurfaceHigh.copy(alpha = 0.4f))
                        .border(1.dp, TarmacBorder)
                        .clickable { showAdvancedSources = !showAdvancedSources }
                        .padding(horizontal = 12.dp)
                        .testTag("assets_advanced_sources_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (showAdvancedSources) "ADVANCED SOURCES (HIDE)" else "ADVANCED SOURCES (CUSTOM URLS)",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                    Text(
                        text = if (showAdvancedSources) "-" else "+",
                        style = MaterialTheme.typography.titleMedium,
                        color = FlameOrange
                    )
                }

                AnimatedVisibility(visible = showAdvancedSources) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                text = "Built-in GitHub Releases fallback stays active automatically if custom URLs are blank or unreachable.",
                                style = MaterialTheme.typography.labelSmall,
                                color = RacingGreen
                            )
                        }
                        TarmacSecondaryButton(
                            text = "Save Custom URLs",
                            onClick = { onSaveUrls(primaryUrl.trim(), mirrorUrl.trim()) },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "assets_save_urls_button"
                        )
                    }
                }
            }
        }

        // Right column: Installed Packs
        TarmacPanel(modifier = Modifier.weight(0.92f).fillMaxHeight(), cut = 10.dp) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (selectedFilter == null) {
                        "INSTALLED PACKS (${installedPacks.size})"
                    } else {
                        "INSTALLED ${selectedFilter!!.label.uppercase()} (${filteredInstalledPacks.size})"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )

                if (filteredInstalledPacks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TarmacSurfaceHigh.copy(alpha = 0.45f))
                            .border(1.dp, TarmacBorder)
                            .padding(14.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Using built-in procedural data",
                                style = MaterialTheme.typography.labelLarge,
                                color = AsphaltWhite
                            )
                            Text(
                                text = "Highland and the starter car run fully offline. Install modular DLC packs from the catalog or import a local .zip package.",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                        }
                    }
                } else {
                    filteredInstalledPacks.forEach { pack ->
                        InstalledPackCard(
                            pack = pack,
                            enabledControls = !isBusy,
                            onToggleEnabled = { onTogglePackEnabled(pack.packId, it) },
                            onDelete = { onDeletePack(pack.packId) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    text = "MATRIX RACEFORGE ASSETS (${installedMatrixItems.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberGold
                )
                installedMatrixItems.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TarmacSurfaceHigh.copy(alpha = 0.55f))
                            .border(1.dp, if (item.isBuiltInStarter) RacingGreen.copy(alpha = 0.5f) else AmberGold.copy(alpha = 0.45f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(item.name, style = MaterialTheme.typography.labelLarge, color = AsphaltWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "${item.kind.label}  ${if (item.isBuiltInStarter) "Starter" else "${formatBytesCompact(item.sizeBytes)}  ${item.sha256Short}"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted,
                                maxLines = 1
                            )
                        }
                        if (!item.isBuiltInStarter) {
                            IconButton(
                                onClick = { onDeleteMatrixAsset(item.filename) },
                                enabled = !isBusy,
                                modifier = Modifier.testTag("assets_mrf_delete_${item.id}")
                            ) {
                                Icon(
                                    imageVector = ImageVector.vectorResource(R.drawable.ic_delete),
                                    contentDescription = "Delete ${item.name}",
                                    tint = FlameOrange,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Packs use HTTPS failover, SHA-256 verification, and version checks so gameplay stays safe and fair.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }
        }
    }
}

@Composable
private fun CategoryPill(category: AssetPackCategory) {
    val accent = when (category) {
        AssetPackCategory.CARS -> FlameOrange
        AssetPackCategory.MAPS -> RacingGreen
        AssetPackCategory.TEXTURES -> AmberGold
        AssetPackCategory.AUDIO -> Color(0xFF38BDF8)
        AssetPackCategory.DATA -> SlateMuted
    }
    Box(
        modifier = Modifier
            .background(accent.copy(alpha = 0.16f))
            .border(1.dp, accent.copy(alpha = 0.65f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = category.label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = accent
        )
    }
}

@Composable
private fun CatalogPackCard(
    item: RemotePackCatalogEntry,
    isDownloadingThis: Boolean,
    controlsEnabled: Boolean,
    onInstallOrUpdate: () -> Unit
) {
    val entry = item.entry
    val slantBtn = rememberSlantShape(5.dp)
    val borderColor = when {
        !item.compatible -> TarmacBorder
        item.updateAvailable -> AmberGold.copy(alpha = 0.7f)
        else -> RacingGreen.copy(alpha = 0.45f)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(TarmacSurfaceHigh.copy(alpha = 0.55f))
            .border(1.dp, borderColor)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CategoryPill(entry.category)
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = AsphaltWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "v${entry.version}  ${formatBytesCompact(entry.totalSizeBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted,
                maxLines = 1
            )
        }

        if (entry.description.isNotBlank()) {
            Text(
                text = entry.description,
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = when {
                    !item.compatible -> "Requires app v${entry.minAppVersion}+"
                    isDownloadingThis -> "Downloading..."
                    item.installed && !item.updateAvailable -> "Up to date"
                    item.installed && item.updateAvailable -> "Update from v${item.installedVersion ?: "?"}"
                    else -> "${entry.parts.size} part(s) ready"
                },
                style = MaterialTheme.typography.labelSmall,
                color = when {
                    !item.compatible -> FlameOrange
                    item.installed && !item.updateAvailable -> RacingGreen
                    else -> AmberGold
                },
                modifier = Modifier.weight(1f)
            )
            if (item.compatible && item.updateAvailable) {
                Button(
                    onClick = onInstallOrUpdate,
                    enabled = controlsEnabled,
                    shape = slantBtn,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("assets_catalog_install_${entry.packId}"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FlameOrange,
                        contentColor = TarmacDeep,
                        disabledContainerColor = TarmacSurfaceHigh,
                        disabledContentColor = SlateMuted
                    )
                ) {
                    Text(
                        text = if (item.installed) "UPDATE" else "INSTALL",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncProgressBanner(text: String, progress: Float?, color: Color) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.6f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(text = text, style = MaterialTheme.typography.labelSmall, color = color)
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(rememberSlantShape(2.dp)),
                color = color,
                trackColor = TarmacSurfaceHigh
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(rememberSlantShape(2.dp)),
                color = color,
                trackColor = TarmacSurfaceHigh
            )
        }
    }
}

@Composable
private fun SyncStatusBanner(text: String, color: Color) {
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
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CategoryPill(pack.category)
                    Text(
                        text = pack.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = AsphaltWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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
                text = "Items: ${pack.slotsFound.joinToString(", ")}",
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
