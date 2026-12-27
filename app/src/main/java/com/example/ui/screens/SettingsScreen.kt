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
import androidx.compose.foundation.layout.width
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
import com.example.game.model.InputMode
import com.example.game.model.PlayerProfile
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

@Composable
fun SettingsScreen(
    profile: PlayerProfile,
    inputMode: InputMode,
    gamepadName: String?,
    onBack: () -> Unit,
    onUpdateDriverName: (String) -> Unit,
    onUpdateControlSettings: (steeringSensitivity: Float, gamepadDeadzone: Float) -> Unit,
    onRescanGamepad: () -> Boolean,
    onResetCareerProgress: () -> Unit
) {
    BackHandler(onBack = onBack)

    var nameInput by remember(profile.driverName) { mutableStateOf(profile.driverName) }
    var nameSavedMessage by remember { mutableStateOf<String?>(null) }
    var sensitivity by remember(profile.steeringSensitivity) { mutableFloatStateOf(profile.steeringSensitivity) }
    var deadzone by remember(profile.gamepadDeadzone) { mutableFloatStateOf(profile.gamepadDeadzone) }
    var scanStatus by remember { mutableStateOf<String?>(null) }
    var showResetDialog by remember { mutableStateOf(false) }

    val slantBtn = rememberSlantShape(6.dp)
    val badgeLabel = if (inputMode == InputMode.GAMEPAD) "GAMEPAD" else "TOUCH"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TarmacDeep.copy(alpha = 0.87f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 14.dp)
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

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Left Panel: Driver Identity and Input Device
                TarmacPanel(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    cut = 10.dp
                ) {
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

                        Spacer(Modifier.height(4.dp))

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
                                    text = gamepadName ?: "Touch Controls",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = AsphaltWhite
                                )
                                Text(
                                    text = if (inputMode == InputMode.GAMEPAD) "Mode: Gamepad active" else "Mode: Touch active",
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
                    }
                }

                // Right Panel: Control Tuning and Data Reset
                TarmacPanel(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    cut = 10.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.settings_steering_sensitivity).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                            Text(
                                text = String.format("%.2fx", sensitivity),
                                style = MaterialTheme.typography.labelMedium,
                                color = FlameOrange
                            )
                        }
                        Slider(
                            value = sensitivity,
                            onValueChange = { sensitivity = it },
                            onValueChangeFinished = {
                                onUpdateControlSettings(sensitivity, deadzone)
                            },
                            valueRange = 0.6f..1.4f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_sensitivity_slider"),
                            colors = SliderDefaults.colors(
                                thumbColor = FlameOrange,
                                activeTrackColor = FlameOrange,
                                inactiveTrackColor = TarmacSurfaceHigh
                            )
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.settings_gamepad_deadzone).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                            Text(
                                text = "${(deadzone * 100f).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = FlameOrange
                            )
                        }
                        Slider(
                            value = deadzone,
                            onValueChange = { deadzone = it },
                            onValueChangeFinished = {
                                onUpdateControlSettings(sensitivity, deadzone)
                            },
                            valueRange = 0.05f..0.30f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_deadzone_slider"),
                            colors = SliderDefaults.colors(
                                thumbColor = FlameOrange,
                                activeTrackColor = FlameOrange,
                                inactiveTrackColor = TarmacSurfaceHigh
                            )
                        )

                        Text(
                            text = "Deadzone applies to gamepad sticks. Sensitivity scales steering response (capped at full lock).",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )

                        Spacer(Modifier.height(6.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(TarmacBorder)
                        )

                        Spacer(Modifier.height(2.dp))

                        TarmacSecondaryButton(
                            text = stringResource(R.string.settings_reset_career),
                            onClick = { showResetDialog = true },
                            icon = ImageVector.vectorResource(R.drawable.ic_delete),
                            destructive = true,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "settings_reset_progress_button"
                        )
                    }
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
                nameSavedMessage = null
                onResetCareerProgress()
            },
            onDismiss = { showResetDialog = false }
        )
    }
}
