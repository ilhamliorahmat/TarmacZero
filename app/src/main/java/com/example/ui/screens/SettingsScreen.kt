package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.assets.AssetCatalogSnapshot
import com.example.game.assets.AssetPackCategory
import com.example.game.assets.AssetSettings
import com.example.game.assets.AssetSyncState
import com.example.game.assets.AudioSettings
import com.example.game.assets.InstalledAssetPack
import com.example.game.assets.RemotePackCatalogEntry
import com.example.game.model.ControlSettings
import com.example.game.model.GraphicsSettings
import com.example.game.model.InputMode
import com.example.game.model.PlayerProfile
import com.example.game.model.TelemetrySnapshot
import com.example.game.assets.InstalledMatrixItem
import com.example.game.engine.EngineMode
import com.example.game.model.TrackBiome
import com.example.game.model.TrackId
import com.example.ui.components.ScreenTopHeader
import com.example.ui.components.TarmacConfirmDialog
import com.example.ui.components.TarmacPanel
import com.example.ui.components.TarmacSecondaryButton
import com.example.ui.components.rememberSlantShape
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.RacingGreen
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacBorder
import com.example.ui.theme.TarmacDeep
import com.example.ui.theme.TarmacSurfaceHigh

private enum class SettingsTab(val label: String) {
    GENERAL("General"),
    GRAPHICS("Graphics"),
    CONTROLS("Controls"),
    ASSETS("Assets"),
    DEV("Dev")
}

@Composable
fun SettingsScreen(
    profile: PlayerProfile,
    inputMode: InputMode,
    gamepadName: String?,
    hasGyroscope: Boolean,
    telemetry: TelemetrySnapshot,
    onBack: () -> Unit,
    onUpdateDriverName: (String) -> Unit,
    onUpdateGraphicsSettings: (GraphicsSettings) -> Unit,
    onUpdateControlSettings: (ControlSettings) -> Unit,
    onRescanGamepad: () -> Boolean,
    onRecalibrateSensor: () -> Unit,
    onSetShowTelemetryOverlay: (Boolean) -> Unit,
    onStartDevTestTrack: (TrackId, TrackBiome, Float) -> Unit,
    onSetDevCredits: (Int) -> Unit = {},
    onLockDevMode: () -> Unit,
    onResetCareerProgress: () -> Unit,
    installedPacks: List<InstalledAssetPack> = emptyList(),
    loadedPackMapIds: Set<String> = emptySet(),
    remoteCatalog: AssetCatalogSnapshot? = null,
    assetSyncState: AssetSyncState = AssetSyncState.Idle,
    hasAssetUpdates: Boolean = false,
    initialAssetsFilter: AssetPackCategory? = null,
    onConsumeInitialAssetsFilter: () -> Unit = {},
    onUpdateAudioSettings: (AudioSettings) -> Unit = {},
    onUpdateAssetSettings: (AssetSettings) -> Unit = {},
    onCheckAssetCatalog: (String, String) -> Unit = { _, _ -> },
    onInstallCatalogPack: (String) -> Unit = {},
    onInstallBatchPacks: (List<RemotePackCatalogEntry>) -> Unit = {},
    onSyncAssetsRemote: (String, String) -> Unit = { _, _ -> },
    onCancelAssetSync: () -> Unit = {},
    onImportAssetZip: () -> Unit = {},
    onTogglePackEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onDeletePack: (String) -> Unit = {},
    installedMatrixItems: List<InstalledMatrixItem> = emptyList(),
    onImportMatrixAsset: () -> Unit = {},
    onDeleteMatrixAsset: (String) -> Unit = {},
    onSetEngineMode: (EngineMode) -> Unit = {}
) {
    BackHandler(onBack = onBack)

    val tabs = remember(profile.devModeUnlocked) {
        if (profile.devModeUnlocked) {
            SettingsTab.entries
        } else {
            listOf(SettingsTab.GENERAL, SettingsTab.GRAPHICS, SettingsTab.CONTROLS, SettingsTab.ASSETS)
        }
    }
    var activeTab by remember {
        mutableStateOf(if (initialAssetsFilter != null) SettingsTab.ASSETS else SettingsTab.GENERAL)
    }
    var assetsFilter by remember { mutableStateOf(initialAssetsFilter) }
    androidx.compose.runtime.LaunchedEffect(initialAssetsFilter) {
        if (initialAssetsFilter != null) {
            activeTab = SettingsTab.ASSETS
            assetsFilter = initialAssetsFilter
            onConsumeInitialAssetsFilter()
        }
    }
    if (!tabs.contains(activeTab)) activeTab = SettingsTab.GENERAL

    var showResetDialog by remember { mutableStateOf(false) }

    val badgeLabel = when (inputMode) {
        InputMode.GAMEPAD -> "GAMEPAD"
        InputMode.SENSOR -> "SENSOR"
        InputMode.TOUCH -> "TOUCH"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TarmacDeep.copy(alpha = 0.87f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ScreenTopHeader(
                title = stringResource(R.string.settings_title),
                credits = profile.credits,
                badgeText = badgeLabel,
                badgeColor = if (inputMode == InputMode.GAMEPAD) RacingGreen else FlameOrange,
                onBack = onBack,
                backTestTag = "settings_back_button"
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tabs.forEach { tab ->
                    Box(modifier = Modifier.weight(1f)) {
                        SettingOptionChip(
                            label = tab.label,
                            selected = activeTab == tab,
                            enabled = true,
                            onClick = { activeTab = tab },
                            testTag = "settings_tab_${tab.name.lowercase()}",
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (tab == SettingsTab.ASSETS && hasAssetUpdates) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 6.dp, end = 6.dp)
                                    .size(7.dp)
                                    .background(FlameOrange, shape = androidx.compose.foundation.shape.CircleShape)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when (activeTab) {
                    SettingsTab.GENERAL -> SettingsGeneralTab(
                        profile = profile,
                        inputMode = inputMode,
                        gamepadName = gamepadName,
                        onUpdateDriverName = onUpdateDriverName,
                        onUpdateAudioSettings = onUpdateAudioSettings,
                        onRescanGamepad = onRescanGamepad,
                        onRequestReset = { showResetDialog = true }
                    )
                    SettingsTab.GRAPHICS -> SettingsGraphicsTab(
                        graphics = profile.graphics,
                        maxMsaaSamples = telemetry.maxMsaaSamples,
                        onUpdateGraphics = onUpdateGraphicsSettings
                    )
                    SettingsTab.CONTROLS -> SettingsControlsTab(
                        controls = profile.controls,
                        hasGyroscope = hasGyroscope,
                        gamepadName = gamepadName,
                        onUpdateControls = onUpdateControlSettings,
                        onRescanGamepad = onRescanGamepad,
                        onRecalibrateSensor = onRecalibrateSensor
                    )
                    SettingsTab.ASSETS -> SettingsAssetsTab(
                        assetSettings = profile.assetSettings,
                        installedPacks = installedPacks,
                        remoteCatalog = remoteCatalog,
                        syncState = assetSyncState,
                        initialFilter = assetsFilter,
                        onSaveUrls = { primary, mirror ->
                            onUpdateAssetSettings(
                                profile.assetSettings.copy(
                                    primaryManifestUrl = primary,
                                    mirrorManifestUrl = mirror
                                )
                            )
                        },
                        onCheckCatalog = onCheckAssetCatalog,
                        onInstallCatalogPack = onInstallCatalogPack,
                        onInstallBatchPacks = onInstallBatchPacks,
                        onSyncAllRemote = onSyncAssetsRemote,
                        onCancelSync = onCancelAssetSync,
                        onImportLocalZip = onImportAssetZip,
                        onTogglePackEnabled = onTogglePackEnabled,
                        onDeletePack = onDeletePack,
                        installedMatrixItems = installedMatrixItems,
                        onImportMatrixAsset = onImportMatrixAsset,
                        onDeleteMatrixAsset = onDeleteMatrixAsset
                    )
                    SettingsTab.DEV -> SettingsDevTab(
                        telemetry = telemetry,
                        currentCredits = profile.credits,
                        showTelemetryOverlay = profile.showTelemetryOverlay,
                        engineMode = profile.effectiveEngineMode,
                        loadedPackMapIds = loadedPackMapIds,
                        onSetShowTelemetryOverlay = onSetShowTelemetryOverlay,
                        onSetEngineMode = onSetEngineMode,
                        onSetDevCredits = onSetDevCredits,
                        onStartDevTestTrack = onStartDevTestTrack,
                        onOpenMapsDlc = {
                            assetsFilter = AssetPackCategory.MAPS
                            activeTab = SettingsTab.ASSETS
                        },
                        onLockDevMode = {
                            onLockDevMode()
                            activeTab = SettingsTab.GENERAL
                        }
                    )
                }
            }
        }
    }

    if (showResetDialog) {
        TarmacConfirmDialog(
            title = stringResource(R.string.settings_reset_title),
            body = stringResource(R.string.settings_reset_body),
            confirmText = stringResource(R.string.settings_reset_confirm),
            dismissText = stringResource(R.string.settings_cancel),
            destructive = true,
            confirmTestTag = "settings_reset_confirm_button",
            dismissTestTag = "settings_reset_cancel_button",
            onConfirm = {
                showResetDialog = false
                onResetCareerProgress()
            },
            onDismiss = { showResetDialog = false }
        )
    }
}

@Composable
private fun SettingsGeneralTab(
    profile: PlayerProfile,
    inputMode: InputMode,
    gamepadName: String?,
    onUpdateDriverName: (String) -> Unit,
    onUpdateAudioSettings: (AudioSettings) -> Unit,
    onRescanGamepad: () -> Boolean,
    onRequestReset: () -> Unit
) {
    var nameInput by remember(profile.driverName) { mutableStateOf(profile.driverName) }
    var nameSavedMessage by remember { mutableStateOf<String?>(null) }
    var scanStatus by remember { mutableStateOf<String?>(null) }
    var masterVol by remember(profile.audioSettings.masterVolume) { mutableFloatStateOf(profile.audioSettings.masterVolume) }
    var sfxVol by remember(profile.audioSettings.sfxVolume) { mutableFloatStateOf(profile.audioSettings.sfxVolume) }
    val slantBtn = rememberSlantShape(6.dp)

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
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.player_name_label).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = {
                            if (it.length <= 16) {
                                nameInput = it
                                nameSavedMessage = null
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_driver_name_input"),
                        textStyle = MaterialTheme.typography.bodyMedium,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = AsphaltWhite,
                            unfocusedTextColor = AsphaltWhite,
                            focusedBorderColor = FlameOrange,
                            unfocusedBorderColor = TarmacBorder
                        )
                    )
                    Button(
                        onClick = {
                            onUpdateDriverName(nameInput)
                            val clean = nameInput.trim().replace("\n", "").take(16).ifBlank { "Driver 01" }
                            nameInput = clean
                            nameSavedMessage = "Saved as $clean"
                        },
                        shape = slantBtn,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("settings_save_name_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FlameOrange,
                            contentColor = TarmacDeep
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.settings_save).uppercase(),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
                if (nameSavedMessage != null) {
                    Text(
                        text = nameSavedMessage ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        color = RacingGreen
                    )
                }

                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(TarmacBorder))

                Text(
                    text = stringResource(R.string.settings_reset_career).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
                Text(
                    text = "Resets credits, driver tag, upgrades, and career records. Graphics and control settings stay saved.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
                TarmacSecondaryButton(
                    text = stringResource(R.string.settings_reset_career),
                    onClick = onRequestReset,
                    icon = ImageVector.vectorResource(R.drawable.ic_delete),
                    destructive = true,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "settings_reset_progress_button"
                )
            }
        }

        TarmacPanel(modifier = Modifier.weight(1f).fillMaxHeight(), cut = 10.dp) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_input_status).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TarmacSurfaceHigh.copy(alpha = 0.6f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = ImageVector.vectorResource(
                            if (gamepadName != null) R.drawable.ic_gamepad else R.drawable.ic_touch
                        ),
                        contentDescription = "Active input device",
                        tint = if (gamepadName != null) RacingGreen else FlameOrange,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = gamepadName ?: "No Gamepad Detected",
                            style = MaterialTheme.typography.labelLarge,
                            color = AsphaltWhite
                        )
                        Text(
                            text = "Configured: ${profile.controls.scheme.label}  Active: ${inputMode.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                }
                TarmacSecondaryButton(
                    text = stringResource(R.string.settings_rescan_gamepad),
                    onClick = {
                        val found = onRescanGamepad()
                        scanStatus = if (found) {
                            "Gamepad detected: ${gamepadName ?: "Connected"}"
                        } else {
                            "No gamepad connected"
                        }
                    },
                    icon = Icons.Default.Refresh,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "settings_rescan_gamepad_button"
                )
                if (scanStatus != null) {
                    Text(
                        text = scanStatus ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                }

                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(TarmacBorder))

                Text(
                    text = "AUDIO (OPTIONAL PACK)",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(text = "Mute Audio", style = MaterialTheme.typography.labelLarge, color = AsphaltWhite)
                        Text(
                            text = "Plays silently until an audio pack is installed",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                    Switch(
                        checked = profile.audioSettings.muted,
                        onCheckedChange = {
                            onUpdateAudioSettings(profile.audioSettings.copy(muted = it))
                        },
                        modifier = Modifier.testTag("settings_audio_mute_switch"),
                        colors = SwitchDefaults.colors(checkedTrackColor = FlameOrange)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("MASTER VOLUME", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                    Text("${(masterVol * 100f).toInt()}%", style = MaterialTheme.typography.labelMedium, color = FlameOrange)
                }
                Slider(
                    value = masterVol,
                    onValueChange = { masterVol = it },
                    onValueChangeFinished = {
                        onUpdateAudioSettings(profile.audioSettings.copy(masterVolume = masterVol))
                    },
                    valueRange = 0f..1f,
                    modifier = Modifier.fillMaxWidth().testTag("settings_audio_master_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = FlameOrange,
                        activeTrackColor = FlameOrange,
                        inactiveTrackColor = TarmacSurfaceHigh
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("SFX VOLUME", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                    Text("${(sfxVol * 100f).toInt()}%", style = MaterialTheme.typography.labelMedium, color = FlameOrange)
                }
                Slider(
                    value = sfxVol,
                    onValueChange = { sfxVol = it },
                    onValueChangeFinished = {
                        onUpdateAudioSettings(profile.audioSettings.copy(sfxVolume = sfxVol))
                    },
                    valueRange = 0f..1f,
                    modifier = Modifier.fillMaxWidth().testTag("settings_audio_sfx_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = FlameOrange,
                        activeTrackColor = FlameOrange,
                        inactiveTrackColor = TarmacSurfaceHigh
                    )
                )
            }
        }
    }
}
