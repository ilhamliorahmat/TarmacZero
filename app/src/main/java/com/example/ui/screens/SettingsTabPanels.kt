package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.model.ControlScheme
import com.example.game.model.ControlSettings
import com.example.game.model.GraphicsSettings
import com.example.game.model.MsaaLevel
import com.example.game.model.ShaderTier
import com.example.game.model.TelemetrySnapshot
import com.example.game.model.TouchLayout
import com.example.game.model.TrackBiome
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
internal fun SettingsGraphicsTab(
    graphics: GraphicsSettings,
    maxMsaaSamples: Int,
    onUpdateGraphics: (GraphicsSettings) -> Unit
) {
    var renderDist by remember(graphics.renderDistance) { mutableFloatStateOf(graphics.renderDistance) }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TarmacPanel(modifier = Modifier.weight(1f), cut = 10.dp) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("SHADERS", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShaderTier.entries.forEach { tier ->
                        SettingOptionChip(
                            label = tier.label,
                            selected = graphics.shaderTier == tier,
                            enabled = true,
                            onClick = { onUpdateGraphics(graphics.copy(shaderTier = tier)) },
                            testTag = "gfx_shader_${tier.name.lowercase()}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Text("RENDER RESOLUTION", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.6f to "60%", 0.8f to "80%", 1.0f to "100%").forEach { (scale, label) ->
                        val selected = kotlin.math.abs(graphics.resolutionScale - scale) < 0.05f
                        SettingOptionChip(
                            label = label,
                            selected = selected,
                            enabled = true,
                            onClick = { onUpdateGraphics(graphics.copy(resolutionScale = scale)) },
                            testTag = "gfx_res_${label.removeSuffix("%")}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Text("ANTI-ALIASING (MSAA)", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MsaaLevel.entries.forEach { level ->
                        val supported = level.samples == 0 || maxMsaaSamples == 0 || maxMsaaSamples >= level.samples
                        SettingOptionChip(
                            label = level.label,
                            selected = graphics.msaaLevel == level,
                            enabled = supported,
                            onClick = { onUpdateGraphics(graphics.copy(msaaLevel = level)) },
                            testTag = "gfx_msaa_${level.name.lowercase()}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (maxMsaaSamples in 1..3) {
                    Text(
                        text = "Hardware reports max ${maxMsaaSamples}x MSAA.",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                }
            }
        }

        TarmacPanel(modifier = Modifier.weight(1f), cut = 10.dp) {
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
                    Text("RENDER DISTANCE", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                    Text(
                        text = "${(renderDist * 100f).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = FlameOrange
                    )
                }
                Slider(
                    value = renderDist,
                    onValueChange = { renderDist = it },
                    onValueChangeFinished = {
                        onUpdateGraphics(graphics.copy(renderDistance = renderDist.coerceIn(0.35f, 1.0f)))
                    },
                    valueRange = 0.35f..1.0f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gfx_render_distance_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = FlameOrange,
                        activeTrackColor = FlameOrange,
                        inactiveTrackColor = TarmacSurfaceHigh
                    )
                )
                Text(
                    text = "Below 55% hides the distant mountain ring. Keep Fog enabled to fade clipped edges smoothly.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )

                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(TarmacBorder))

                SettingsSwitchRow(
                    label = "Atmospheric Fog",
                    subtitle = "Blends far terrain into sky color",
                    checked = graphics.fogEnabled,
                    testTag = "gfx_fog_switch",
                    onCheckedChange = { onUpdateGraphics(graphics.copy(fogEnabled = it)) }
                )
                SettingsSwitchRow(
                    label = "Brake & Drift Glow",
                    subtitle = "Emissive tail light intensity",
                    checked = graphics.glowEffectsEnabled,
                    testTag = "gfx_glow_switch",
                    onCheckedChange = { onUpdateGraphics(graphics.copy(glowEffectsEnabled = it)) }
                )
                SettingsSwitchRow(
                    label = "Dynamic Speed FOV",
                    subtitle = "Widens camera FOV at high speed",
                    checked = graphics.speedFovEnabled,
                    testTag = "gfx_fov_switch",
                    onCheckedChange = { onUpdateGraphics(graphics.copy(speedFovEnabled = it)) }
                )
            }
        }
    }
}

@Composable
internal fun SettingsControlsTab(
    controls: ControlSettings,
    hasGyroscope: Boolean,
    gamepadName: String?,
    onUpdateControls: (ControlSettings) -> Unit,
    onRescanGamepad: () -> Boolean,
    onRecalibrateSensor: () -> Unit
) {
    var sensitivity by remember(controls.steeringSensitivity) { mutableFloatStateOf(controls.steeringSensitivity) }
    var deadzone by remember(controls.gamepadDeadzone) { mutableFloatStateOf(controls.gamepadDeadzone) }
    var scanStatus by remember { mutableStateOf<String?>(null) }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TarmacPanel(modifier = Modifier.weight(1f), cut = 10.dp) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("IN-RACE CONTROL SCHEME", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ControlScheme.entries.forEach { scheme ->
                        val enabled = scheme != ControlScheme.SENSOR || hasGyroscope
                        SettingOptionChip(
                            label = scheme.label,
                            selected = controls.scheme == scheme && enabled,
                            enabled = enabled,
                            onClick = { onUpdateControls(controls.copy(scheme = scheme)) },
                            testTag = "ctrl_scheme_${scheme.name.lowercase()}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (!hasGyroscope) {
                    Text(
                        text = "Sensor steering unavailable: no gyroscope detected on this device.",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberGold
                    )
                } else {
                    Text(
                        text = "Race controls stay locked to your selection. Menus and Pause always accept touch.",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                }

                when (controls.scheme) {
                    ControlScheme.TOUCH -> {
                        Text("TOUCH LAYOUT", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TouchLayout.entries.forEach { layout ->
                                SettingOptionChip(
                                    label = layout.label,
                                    selected = controls.touchLayout == layout,
                                    enabled = true,
                                    onClick = { onUpdateControls(controls.copy(touchLayout = layout)) },
                                    testTag = "ctrl_touch_${layout.name.lowercase()}",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (controls.touchLayout == TouchLayout.SPLIT) {
                            SettingsSwitchRow(
                                label = "Auto Acceleration",
                                subtitle = "Brake temporarily cuts throttle and resumes on release",
                                checked = controls.autoAccelerate,
                                testTag = "ctrl_auto_accel_switch",
                                onCheckedChange = { onUpdateControls(controls.copy(autoAccelerate = it)) }
                            )
                        } else {
                            Text(
                                text = "Legacy uses left/right arrows on the left and Drift/Brake/Gas on the right.",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                        }
                    }
                    ControlScheme.SENSOR -> {
                        SettingsSwitchRow(
                            label = "Auto Acceleration",
                            subtitle = "Brake temporarily cuts throttle and resumes on release",
                            checked = controls.autoAccelerate,
                            testTag = "ctrl_auto_accel_switch",
                            onCheckedChange = { onUpdateControls(controls.copy(autoAccelerate = it)) }
                        )
                        SettingsSwitchRow(
                            label = "Invert Tilt Direction",
                            subtitle = "Flip left/right steering response",
                            checked = controls.sensorInvert,
                            testTag = "ctrl_sensor_invert_switch",
                            onCheckedChange = { onUpdateControls(controls.copy(sensorInvert = it)) }
                        )
                        TarmacSecondaryButton(
                            text = "Recalibrate Center",
                            onClick = onRecalibrateSensor,
                            icon = Icons.Default.Refresh,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "ctrl_sensor_recalibrate_button"
                        )
                    }
                    ControlScheme.GAMEPAD -> {
                        Text(
                            text = gamepadName?.let { "Connected: $it" } ?: "No gamepad currently detected.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (gamepadName != null) RacingGreen else AmberGold
                        )
                        TarmacSecondaryButton(
                            text = stringResource(R.string.settings_rescan_gamepad),
                            onClick = {
                                val found = onRescanGamepad()
                                scanStatus = if (found) "Gamepad ready" else "No gamepad connected"
                            },
                            icon = Icons.Default.Refresh,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "ctrl_rescan_gamepad_button"
                        )
                        scanStatus?.let {
                            Text(text = it, style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                        }
                    }
                }
            }
        }

        TarmacPanel(modifier = Modifier.weight(1f), cut = 10.dp) {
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
                        onUpdateControls(controls.copy(steeringSensitivity = sensitivity))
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
                        onUpdateControls(controls.copy(gamepadDeadzone = deadzone))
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
                    text = "Sensitivity applies to Touch, Gamepad, and Sensor steering (capped at full lock). Deadzone applies to Gamepad sticks.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }
        }
    }
}

@Composable
internal fun SettingsDevTab(
    telemetry: TelemetrySnapshot,
    currentCredits: Int,
    showTelemetryOverlay: Boolean,
    engineMode: com.example.game.engine.EngineMode = com.example.game.engine.EngineMode.MATRIX_ENGINE,
    loadedPackMapIds: Set<String> = emptySet(),
    onSetShowTelemetryOverlay: (Boolean) -> Unit,
    onSetEngineMode: (com.example.game.engine.EngineMode) -> Unit = {},
    onSetDevCredits: (Int) -> Unit,
    onStartDevTestTrack: (com.example.game.model.TrackId, TrackBiome, Float) -> Unit,
    onOpenMapsDlc: () -> Unit = {},
    onLockDevMode: () -> Unit
) {
    var selectedTestTrack by remember { mutableStateOf(com.example.game.model.TrackId.SANDBOX_OVAL) }
    var sandboxBiome by remember { mutableStateOf(TrackBiome.HIGHLAND) }
    var slopePct by remember { mutableFloatStateOf(24f) }
    var creditsInput by remember(currentCredits) { mutableStateOf(currentCredits.toString()) }
    var creditsStatus by remember { mutableStateOf<String?>(null) }
    val selectedInstalled = selectedTestTrack.isDataInstalled(loadedPackMapIds)

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TarmacPanel(modifier = Modifier.weight(1.1f), cut = 10.dp, borderColor = AmberGold.copy(alpha = 0.6f)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("LIVE TELEMETRY", style = MaterialTheme.typography.labelSmall, color = AmberGold)
                TelemetryLine("FPS / Frame", "${telemetry.fps} FPS (${String.format("%.1f", telemetry.frameTimeMs)} ms)")
                TelemetryLine("GPU", telemetry.glRenderer)
                TelemetryLine("Render Buffer", "${telemetry.renderWidthPx} x ${telemetry.renderHeightPx}")
                TelemetryLine(
                    "MSAA",
                    "${telemetry.activeMsaaSamples}x active (max ${telemetry.maxMsaaSamples}x)${if (telemetry.msaaFallbackActive) " fallback" else ""}"
                )
                TelemetryLine("Shader / Ring", "${telemetry.shaderTier.label} / ${if (telemetry.horizonRingDrawn) "Drawn" else "Culled"}")
                TelemetryLine("Far / Fog", "${telemetry.farClipM.toInt()} m / ${telemetry.fogRangeText}")
                TelemetryLine("Biome", telemetry.activeBiome)
                TelemetryLine("Position", String.format("X %.1f  Y %.1f  Z %.1f", telemetry.carX, telemetry.carY, telemetry.carZ))
                TelemetryLine("Pose", String.format("Yaw %.1f  Pitch %.1f  Roll %.1f", telemetry.headingDeg, telemetry.pitchDeg, telemetry.rollDeg))
                TelemetryLine("Speed / Sample", String.format("%.2f m/s (%.0f km/h)  S%d", telemetry.speedMps, telemetry.speedMps * 3.6f, telemetry.sampleIndex))
                TelemetryLine("Curvature", String.format("%.4f  Drift:%s  Brake:%s", telemetry.curvature, telemetry.drifting, telemetry.braking))
                TelemetryLine("Input", String.format("%s  Str %.2f Thr %.2f Brk %.2f", telemetry.inputSource, telemetry.rawSteer, telemetry.rawThrottle, telemetry.rawBrake))
                TelemetryLine("Sensor Tilt", String.format("%.2f deg", telemetry.sensorTiltDeg))
            }
        }

        TarmacPanel(modifier = Modifier.weight(0.9f), cut = 10.dp, borderColor = AmberGold.copy(alpha = 0.6f)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SettingsSwitchRow(
                    label = "In-Race Telemetry HUD",
                    subtitle = "Show live metrics box while driving",
                    checked = showTelemetryOverlay,
                    testTag = "dev_telemetry_overlay_switch",
                    onCheckedChange = onSetShowTelemetryOverlay
                )

                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(TarmacBorder))

                Text("ACTIVE ENGINE (DEV ONLY)", style = MaterialTheme.typography.labelSmall, color = AmberGold)
                Text(
                    text = "Matrix Engine (.mrf) is default for all players. Legacy Engine runs the prior procedural builder strictly inside Dev Mode.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    com.example.game.engine.EngineMode.entries.forEach { mode ->
                        SettingOptionChip(
                            label = if (mode == com.example.game.engine.EngineMode.MATRIX_ENGINE) "Matrix (.mrf)" else "Legacy Engine",
                            selected = engineMode == mode,
                            enabled = true,
                            onClick = { onSetEngineMode(mode) },
                            testTag = "dev_engine_${mode.key}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(TarmacBorder))

                Text("CREDITS MODIFIER", style = MaterialTheme.typography.labelSmall, color = AmberGold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = creditsInput,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }.take(7)
                            creditsInput = digits
                            creditsStatus = null
                        },
                        singleLine = true,
                        label = { Text("Enter Credits") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("dev_credits_input"),
                        textStyle = MaterialTheme.typography.bodyMedium,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = AsphaltWhite,
                            unfocusedTextColor = AsphaltWhite,
                            focusedBorderColor = AmberGold,
                            unfocusedBorderColor = TarmacBorder
                        )
                    )
                    Button(
                        onClick = {
                            val amount = (creditsInput.toIntOrNull() ?: 0)
                                .coerceIn(0, com.example.game.model.CarCatalog.MAX_CREDITS_CAP)
                            onSetDevCredits(amount)
                            creditsInput = amount.toString()
                            creditsStatus = "Set to $amount CR"
                        },
                        shape = rememberSlantShape(5.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("dev_set_credits_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AmberGold,
                            contentColor = TarmacDeep
                        )
                    ) {
                        Text("SET", style = MaterialTheme.typography.labelLarge)
                    }
                }
                creditsStatus?.let { msg ->
                    Text(text = msg, style = MaterialTheme.typography.labelSmall, color = RacingGreen)
                }

                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(TarmacBorder))

                Text("TEST TRACK SELECTOR", style = MaterialTheme.typography.labelSmall, color = AmberGold)
                Text(
                    text = "Launch the built-in Sandbox Oval, Highland, or any installed DLC reference map.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val orderedTracks = remember {
                        listOf(com.example.game.model.TrackId.SANDBOX_OVAL) +
                            com.example.game.model.TrackId.careerTracks
                    }
                    orderedTracks.forEach { tid ->
                        val installed = tid.isDataInstalled(loadedPackMapIds)
                        val label = when {
                            tid.isSandbox -> "Sandbox Oval"
                            installed -> tid.displayName
                            else -> "${tid.displayName} (DLC)"
                        }
                        SettingOptionChip(
                            label = label,
                            selected = selectedTestTrack == tid,
                            enabled = true,
                            onClick = { selectedTestTrack = tid },
                            testTag = "dev_test_track_${tid.slug}"
                        )
                    }
                }

                if (selectedTestTrack.isSandbox) {
                    Text("SANDBOX BIOME", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TrackBiome.entries.forEach { biome ->
                            SettingOptionChip(
                                label = biome.displayName,
                                selected = sandboxBiome == biome,
                                enabled = true,
                                onClick = { sandboxBiome = biome },
                                testTag = "dev_sandbox_biome_${biome.name.lowercase()}"
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("MAX SLOPE", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                        Text("${slopePct.toInt()}%", style = MaterialTheme.typography.labelMedium, color = AmberGold)
                    }
                    Slider(
                        value = slopePct,
                        onValueChange = { slopePct = it },
                        valueRange = 5f..40f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dev_slope_slider"),
                        colors = SliderDefaults.colors(
                            thumbColor = AmberGold,
                            activeTrackColor = AmberGold,
                            inactiveTrackColor = TarmacSurfaceHigh
                        )
                    )
                }

                if (selectedInstalled) {
                    TarmacPrimaryButton(
                        text = if (selectedTestTrack.isSandbox) "Launch Testbed" else "Launch ${selectedTestTrack.displayName}",
                        onClick = {
                            onStartDevTestTrack(
                                selectedTestTrack,
                                if (selectedTestTrack.isSandbox) sandboxBiome else selectedTestTrack.defaultBiome,
                                slopePct
                            )
                        },
                        icon = Icons.Default.PlayArrow,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "dev_launch_sandbox_button"
                    )
                } else {
                    TarmacSecondaryButton(
                        text = "Download ${selectedTestTrack.displayName} DLC",
                        onClick = onOpenMapsDlc,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "dev_download_map_dlc_button"
                    )
                }

                Spacer(Modifier.height(4.dp))

                TarmacSecondaryButton(
                    text = "Lock Dev Mode",
                    onClick = onLockDevMode,
                    icon = ImageVector.vectorResource(R.drawable.ic_delete),
                    destructive = true,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "dev_lock_button"
                )
            }
        }
    }
}

@Composable
internal fun SettingOptionChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val shape = rememberSlantShape(5.dp)
    val bg = when {
        !enabled -> TarmacSurfaceHigh.copy(alpha = 0.35f)
        selected -> FlameOrange
        else -> TarmacSurfaceHigh
    }
    val fg = when {
        !enabled -> SlateMuted.copy(alpha = 0.55f)
        selected -> TarmacDeep
        else -> AsphaltWhite
    }
    val border = if (selected && enabled) FlameOrange else TarmacBorder
    Box(
        modifier = modifier
            .height(48.dp)
            .alpha(if (enabled) 1f else 0.58f)
            .testTag(testTag)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(bg)
                .border(1.dp, border, shape)
                .padding(horizontal = 10.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    label: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(text = label, style = MaterialTheme.typography.labelLarge, color = AsphaltWhite)
            Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = SlateMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(checkedTrackColor = FlameOrange)
        )
    }
}

@Composable
private fun TelemetryLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = SlateMuted)
        Spacer(Modifier.width(8.dp))
        Text(text = value, style = MaterialTheme.typography.labelSmall, color = AsphaltWhite, maxLines = 1)
    }
}
