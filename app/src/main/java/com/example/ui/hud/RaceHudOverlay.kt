package com.example.ui.hud

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.game.input.InputManager
import com.example.game.model.ControlScheme
import com.example.game.model.RaceHudSnapshot
import com.example.game.model.RacePhase
import com.example.game.model.TelemetrySnapshot
import com.example.game.model.TouchLayout
import com.example.game.model.formatRaceTimeMs
import com.example.game.track.TrackGenerator
import com.example.ui.components.TarmacPanel
import com.example.ui.components.TrackSilhouetteCanvas
import com.example.ui.components.rememberChamferShape
import com.example.ui.components.rememberSlantShape
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.DangerRed
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.GlassDark
import com.example.ui.theme.GlassDarkStrong
import com.example.ui.theme.RacingGreen
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacBorder
import com.example.ui.theme.TarmacDeep
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun RaceHudOverlay(
    hud: RaceHudSnapshot,
    inputManager: InputManager,
    onPauseClick: () -> Unit,
    onRecenterSensor: () -> Unit = {},
    mapRecipesById: Map<String, com.example.game.model.TrackRecipe> = emptyMap()
) {
    val trackDef = remember(hud.trackId, mapRecipesById) {
        TrackGenerator.getTrack(hud.trackId, mapRecipesById)
    }
    val slant = rememberSlantShape(8.dp)
    val chamferSmall = rememberChamferShape(8.dp)
    val controlsVisible = hud.phase == RacePhase.RACING || hud.phase == RacePhase.COUNTDOWN

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Driving touch / sensor overlay layer placed behind top chrome and speedometer
        if (controlsVisible) {
            when (hud.controlScheme) {
                ControlScheme.TOUCH -> {
                    if (hud.touchLayout == TouchLayout.SPLIT) {
                        SplitTouchControlsOverlay(
                            autoAccelerate = hud.autoAccelerate,
                            inputManager = inputManager
                        )
                    } else {
                        LegacyTouchControlsOverlay(inputManager = inputManager)
                    }
                }
                ControlScheme.SENSOR -> {
                    SensorControlsOverlay(
                        autoAccelerate = hud.autoAccelerate,
                        inputManager = inputManager,
                        onRecenterSensor = onRecenterSensor
                    )
                }
                ControlScheme.GAMEPAD -> Unit
            }
        }

        // Top-left: Broadcast Position / Sandbox Badge + Lap/Timer Stack
        Column(
            modifier = Modifier.align(Alignment.TopStart),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                if (hud.isSandbox) {
                    Row(
                        modifier = Modifier
                            .clip(slant)
                            .background(GlassDarkStrong)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(54.dp)
                                .background(AmberGold)
                        )
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.Start
                        ) {
                            Text("TESTBED", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                            Text(
                                text = "SANDBOX",
                                style = MaterialTheme.typography.titleMedium.copy(fontStyle = FontStyle.Italic),
                                color = AmberGold
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .clip(slant)
                            .background(GlassDarkStrong)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(54.dp)
                                .background(if (hud.position == 1) AmberGold else FlameOrange)
                        )
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.Start
                        ) {
                            Text("POS", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = "P${hud.position}",
                                    style = MaterialTheme.typography.headlineLarge.copy(
                                        fontSize = 26.sp,
                                        lineHeight = 26.sp,
                                        fontStyle = FontStyle.Italic
                                    ),
                                    color = if (hud.position == 1) AmberGold else AsphaltWhite
                                )
                                Text(
                                    text = "/${hud.totalCars}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SlateMuted,
                                    modifier = Modifier.padding(start = 2.dp, bottom = 3.dp)
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .clip(slant)
                        .background(GlassDark)
                        .border(1.dp, TarmacBorder, slant)
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (hud.isSandbox) "LAP ${hud.lap} (FREE)" else "LAP ${hud.lap}/${hud.totalLaps}",
                            style = MaterialTheme.typography.titleMedium,
                            color = AsphaltWhite
                        )
                        Text(
                            text = formatRaceTimeMs(hud.currentLapMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = AsphaltWhite
                        )
                    }
                    Text(
                        text = "BEST ${formatRaceTimeMs(hud.bestLapMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberGold
                    )
                }

                if (hud.controlScheme == ControlScheme.GAMEPAD) {
                    Row(
                        modifier = Modifier
                            .clip(slant)
                            .background(RacingGreen.copy(alpha = 0.18f))
                            .border(1.dp, RacingGreen, slant)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = ImageVector.vectorResource(R.drawable.ic_gamepad),
                            contentDescription = "Gamepad active",
                            tint = RacingGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text("PAD", style = MaterialTheme.typography.labelSmall, color = RacingGreen)
                    }
                } else if (hud.controlScheme == ControlScheme.SENSOR) {
                    Box(
                        modifier = Modifier
                            .clip(slant)
                            .background(FlameOrange.copy(alpha = 0.22f))
                            .border(1.dp, FlameOrange, slant)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("GYRO", style = MaterialTheme.typography.labelSmall, color = FlameOrange)
                    }
                }
            }

            // Dev Mode toggleable live telemetry HUD overlay
            if (hud.showTelemetryOverlay) {
                TelemetryHudBox(telemetry = hud.telemetry)
            }
        }

        // Top-right: Sleek Minimap + Chamfered Pause
        Row(
            modifier = Modifier.align(Alignment.TopEnd),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            TarmacPanel(
                modifier = Modifier
                    .width(108.dp)
                    .height(82.dp),
                cut = 8.dp
            ) {
                TrackSilhouetteCanvas(
                    points = trackDef.minimapPoints,
                    cars = hud.minimapCars,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(7.dp),
                    trackColor = AsphaltWhite.copy(alpha = 0.58f)
                )
            }
            Box(
                modifier = Modifier
                    .clip(chamferSmall)
                    .background(GlassDarkStrong)
                    .border(1.dp, TarmacBorder, chamferSmall)
            ) {
                IconButton(
                    onClick = onPauseClick,
                    modifier = Modifier.testTag("hud_pause_button")
                ) {
                    Icon(
                        imageVector = ImageVector.vectorResource(R.drawable.ic_pause),
                        contentDescription = "Pause race",
                        tint = AsphaltWhite
                    )
                }
            }
        }

        // Center banners: Countdown / Wrong way
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (hud.phase == RacePhase.COUNTDOWN) {
                Text(
                    text = if (hud.countdownValue > 0) hud.countdownValue.toString() else "GO!",
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = 76.sp,
                        fontStyle = FontStyle.Italic
                    ),
                    color = if (hud.countdownValue > 0) AmberGold else RacingGreen
                )
            } else if (hud.wrongWay) {
                TarmacPanel(borderColor = DangerRed, cut = 8.dp) {
                    Text(
                        text = "WRONG WAY",
                        style = MaterialTheme.typography.headlineSmall,
                        color = DangerRed,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                }
            } else if (hud.airborne || !hud.jumpBadge.isNullOrBlank()) {
                TarmacPanel(borderColor = AmberGold, cut = 8.dp) {
                    Text(
                        text = hud.jumpBadge?.uppercase() ?: "AIRBORNE!",
                        style = MaterialTheme.typography.headlineSmall.copy(fontStyle = FontStyle.Italic),
                        color = AmberGold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Bottom-center: Curved Segmented Arc RPM Tachometer + Oversized Speedometer
        val rpmRatio = (hud.speedKmh.toFloat() / hud.maxSpeedKmh.coerceAtLeast(1)).coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .width(248.dp)
                .height(114.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val totalSegments = 18
                val cx = size.width * 0.5f
                val cy = size.height - 10.dp.toPx()
                val radius = 74.dp.toPx()
                val segLen = 11.dp.toPx()
                val segWidth = 6.dp.toPx()

                for (i in 0 until totalSegments) {
                    val t = i.toFloat() / (totalSegments - 1)
                    val angleRad = PI * (1.06 + t * 0.88)
                    val cosA = cos(angleRad).toFloat()
                    val sinA = sin(angleRad).toFloat()
                    val lit = t <= rpmRatio
                    val segColor = when {
                        !lit -> AsphaltWhite.copy(alpha = 0.16f)
                        t > 0.82f -> DangerRed
                        t > 0.55f -> FlameOrange
                        else -> AmberGold
                    }
                    drawLine(
                        color = segColor,
                        start = Offset(cx + cosA * (radius - segLen), cy + sinA * (radius - segLen)),
                        end = Offset(cx + cosA * radius, cy + sinA * radius),
                        strokeWidth = segWidth,
                        cap = StrokeCap.Butt
                    )
                }
            }

            val showOffTrackBadge = hud.offTrackMeters > 0.5f && hud.offTrackPenaltyPct > 0
            Column(
                modifier = Modifier.padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (hud.activeSurfaceLabel.isNotBlank() && !showOffTrackBadge) {
                    Text(
                        text = hud.activeSurfaceLabel.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                        color = AmberGold.copy(alpha = 0.92f),
                        maxLines = 1,
                        softWrap = false
                    )
                }
                if (showOffTrackBadge || hud.shortcutActive || hud.drifting) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (showOffTrackBadge) {
                            Box(
                                modifier = Modifier
                                    .clip(slant)
                                    .background(DangerRed.copy(alpha = 0.92f))
                                    .padding(horizontal = 7.dp, vertical = 1.dp)
                                    .testTag("hud_off_track_badge")
                            ) {
                                Text(
                                    text = "OFF ${hud.offTrackMeters.toInt()}m -${hud.offTrackPenaltyPct}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AsphaltWhite,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        if (hud.shortcutActive) {
                            Box(
                                modifier = Modifier
                                    .clip(slant)
                                    .background(RacingGreen)
                                    .padding(horizontal = 7.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "SHORTCUT -5%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TarmacDeep,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        if (hud.drifting) {
                            Box(
                                modifier = Modifier
                                    .clip(slant)
                                    .background(AmberGold)
                                    .padding(horizontal = 8.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "DRIFT",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TarmacDeep,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
                Text(
                    text = hud.speedKmh.toString().padStart(3, '0'),
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = 36.sp,
                        lineHeight = 34.sp,
                        fontStyle = FontStyle.Italic
                    ),
                    color = if (hud.drifting) FlameOrange else AsphaltWhite,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "KM/H",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun LegacyTouchControlsOverlay(inputManager: InputManager) {
    Box(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.align(Alignment.BottomStart),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TouchHoldButton(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "Steer Left",
                testTag = "touch_steer_left",
                onPressChanged = { pressed -> inputManager.setTouchControls(steerLeft = pressed) }
            )
            TouchHoldButton(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Steer Right",
                testTag = "touch_steer_right",
                onPressChanged = { pressed -> inputManager.setTouchControls(steerRight = pressed) }
            )
        }

        Row(
            modifier = Modifier.align(Alignment.BottomEnd),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TouchPedalButton(
                    label = "DRIFT",
                    accentColor = AmberGold,
                    widthDp = 72,
                    heightDp = 48,
                    slotCount = 0,
                    testTag = "touch_drift",
                    onPressChanged = { pressed -> inputManager.setTouchControls(handbrake = pressed) }
                )
                TouchPedalButton(
                    label = "BRK",
                    accentColor = DangerRed,
                    widthDp = 72,
                    heightDp = 62,
                    slotCount = 2,
                    testTag = "touch_brake",
                    onPressChanged = { pressed -> inputManager.setTouchControls(brake = pressed) }
                )
            }
            TouchPedalButton(
                label = "GAS",
                accentColor = RacingGreen,
                widthDp = 78,
                heightDp = 118,
                slotCount = 4,
                testTag = "touch_gas",
                onPressChanged = { pressed -> inputManager.setTouchControls(throttle = pressed) }
            )
        }
    }
}

@Composable
private fun SplitTouchControlsOverlay(
    autoAccelerate: Boolean,
    inputManager: InputManager
) {
    Box(modifier = Modifier.fillMaxSize()) {
        // Left side: large steer-left zone + bottom BRK / DRIFT / optional GAS
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .width(196.dp)
                .height(210.dp)
        ) {
            SteerZonePad(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                label = "STEER L",
                contentDescription = "Steer Left Zone",
                testTag = "split_steer_left",
                modifier = Modifier.fillMaxSize(),
                onPressChanged = { pressed -> inputManager.setSplitTouchSide(isLeftSide = true, steer = pressed) }
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TouchPedalButton(
                        label = "BRK",
                        accentColor = DangerRed,
                        widthDp = 66,
                        heightDp = 48,
                        slotCount = 0,
                        testTag = "split_left_brake",
                        onPressChanged = { pressed -> inputManager.setSplitTouchSide(isLeftSide = true, brake = pressed) }
                    )
                    TouchPedalButton(
                        label = "DRIFT",
                        accentColor = AmberGold,
                        widthDp = 66,
                        heightDp = 48,
                        slotCount = 0,
                        testTag = "split_left_drift",
                        onPressChanged = { pressed -> inputManager.setSplitTouchSide(isLeftSide = true, drift = pressed) }
                    )
                }
                if (!autoAccelerate) {
                    TouchPedalButton(
                        label = "GAS",
                        accentColor = RacingGreen,
                        widthDp = 138,
                        heightDp = 48,
                        slotCount = 0,
                        testTag = "split_left_gas",
                        onPressChanged = { pressed -> inputManager.setSplitTouchSide(isLeftSide = true, gas = pressed) }
                    )
                }
            }
        }

        // Right side: large steer-right zone + bottom BRK / DRIFT / optional GAS
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .width(196.dp)
                .height(210.dp)
        ) {
            SteerZonePad(
                icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                label = "STEER R",
                contentDescription = "Steer Right Zone",
                testTag = "split_steer_right",
                modifier = Modifier.fillMaxSize(),
                onPressChanged = { pressed -> inputManager.setSplitTouchSide(isLeftSide = false, steer = pressed) }
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.End
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TouchPedalButton(
                        label = "DRIFT",
                        accentColor = AmberGold,
                        widthDp = 66,
                        heightDp = 48,
                        slotCount = 0,
                        testTag = "split_right_drift",
                        onPressChanged = { pressed -> inputManager.setSplitTouchSide(isLeftSide = false, drift = pressed) }
                    )
                    TouchPedalButton(
                        label = "BRK",
                        accentColor = DangerRed,
                        widthDp = 66,
                        heightDp = 48,
                        slotCount = 0,
                        testTag = "split_right_brake",
                        onPressChanged = { pressed -> inputManager.setSplitTouchSide(isLeftSide = false, brake = pressed) }
                    )
                }
                if (!autoAccelerate) {
                    TouchPedalButton(
                        label = "GAS",
                        accentColor = RacingGreen,
                        widthDp = 138,
                        heightDp = 48,
                        slotCount = 0,
                        testTag = "split_right_gas",
                        onPressChanged = { pressed -> inputManager.setSplitTouchSide(isLeftSide = false, gas = pressed) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SensorControlsOverlay(
    autoAccelerate: Boolean,
    inputManager: InputManager,
    onRecenterSensor: () -> Unit
) {
    val shape = rememberChamferShape(8.dp)
    Box(modifier = Modifier.fillMaxSize()) {
        // Left cluster: brake pedal + quick gyro recenter button
        Column(
            modifier = Modifier.align(Alignment.BottomStart),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(86.dp)
                    .height(48.dp)
                    .clip(shape)
                    .background(GlassDark.copy(alpha = 0.68f))
                    .border(1.5.dp, AsphaltWhite.copy(alpha = 0.4f), shape)
                    .testTag("sensor_recenter_button")
                    .clickable(onClick = onRecenterSensor),
                contentAlignment = Alignment.Center
            ) {
                Text("CENTER", style = MaterialTheme.typography.labelSmall, color = AsphaltWhite)
            }
            TouchPedalButton(
                label = "BRK",
                accentColor = DangerRed,
                widthDp = 86,
                heightDp = 76,
                slotCount = 2,
                testTag = "sensor_brake",
                onPressChanged = { pressed -> inputManager.setSplitTouchSide(isLeftSide = true, brake = pressed) }
            )
        }

        // Right cluster: Drift + optional Gas when auto-accel is OFF
        Row(
            modifier = Modifier.align(Alignment.BottomEnd),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            TouchPedalButton(
                label = "DRIFT",
                accentColor = AmberGold,
                widthDp = 76,
                heightDp = 64,
                slotCount = 0,
                testTag = "sensor_drift",
                onPressChanged = { pressed -> inputManager.setSplitTouchSide(isLeftSide = false, drift = pressed) }
            )
            if (!autoAccelerate) {
                TouchPedalButton(
                    label = "GAS",
                    accentColor = RacingGreen,
                    widthDp = 82,
                    heightDp = 118,
                    slotCount = 4,
                    testTag = "sensor_gas",
                    onPressChanged = { pressed -> inputManager.setSplitTouchSide(isLeftSide = false, gas = pressed) }
                )
            }
        }
    }
}

@Composable
private fun TelemetryHudBox(telemetry: TelemetrySnapshot) {
    val shape = rememberChamferShape(4.dp)
    val aaText = if (telemetry.msaaFallbackActive) "MSAA FB" else "MSAA ${telemetry.activeMsaaSamples}x"
    val resText = if (telemetry.renderHeightPx > 0) "${telemetry.renderHeightPx}p" else "--p"
    val isSensor = telemetry.inputSource.equals("Sensor", ignoreCase = true)
    val line1 = "${telemetry.fps} FPS · ${String.format("%.1f", telemetry.frameTimeMs)}ms · $resText · $aaText"
    val line2Base = String.format(
        "%.1f m/s · S%d · STR %.2f · FAR %dm",
        telemetry.speedMps,
        telemetry.sampleIndex,
        telemetry.rawSteer,
        telemetry.farClipM.toInt()
    )
    val line2 = if (isSensor) {
        "$line2Base · TILT ${String.format("%.1f", telemetry.sensorTiltDeg)}"
    } else {
        line2Base
    }

    Column(
        modifier = Modifier
            .clip(shape)
            .background(GlassDarkStrong.copy(alpha = 0.80f))
            .border(1.dp, AmberGold.copy(alpha = 0.42f), shape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Text(
            text = line1,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
            color = if (telemetry.msaaFallbackActive) AmberGold else RacingGreen,
            maxLines = 1
        )
        Text(
            text = line2,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
            color = AsphaltWhite,
            maxLines = 1
        )
    }
}

@Composable
private fun SteerZonePad(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    testTag: String,
    modifier: Modifier = Modifier,
    onPressChanged: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val shape = rememberChamferShape(12.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (pressed) FlameOrange.copy(alpha = 0.28f) else GlassDark.copy(alpha = 0.30f))
            .border(
                width = if (pressed) 2.dp else 1.dp,
                color = if (pressed) FlameOrange else AsphaltWhite.copy(alpha = 0.22f),
                shape = shape
            )
            .testTag(testTag)
            .pointerInput(testTag) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        onPressChanged(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                            onPressChanged(false)
                        }
                    }
                )
            }
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (pressed) AsphaltWhite else AsphaltWhite.copy(alpha = 0.72f),
                modifier = Modifier.size(26.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (pressed) AsphaltWhite else AsphaltWhite.copy(alpha = 0.65f)
            )
        }
    }
}

@Composable
private fun TouchHoldButton(
    icon: ImageVector,
    contentDescription: String,
    testTag: String,
    onPressChanged: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val shape = rememberSlantShape(10.dp)
    Box(
        modifier = Modifier
            .size(width = 72.dp, height = 66.dp)
            .graphicsLayer {
                val s = if (pressed) 0.93f else 1f
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .background(if (pressed) FlameOrange.copy(alpha = 0.42f) else GlassDark.copy(alpha = 0.65f))
            .border(
                width = if (pressed) 2.dp else 1.5.dp,
                color = if (pressed) FlameOrange else AsphaltWhite.copy(alpha = 0.34f),
                shape = shape
            )
            .testTag(testTag)
            .pointerInput(testTag) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        onPressChanged(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                            onPressChanged(false)
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = if (pressed) AsphaltWhite else AsphaltWhite.copy(alpha = 0.9f),
            modifier = Modifier.size(38.dp)
        )
    }
}

@Composable
private fun TouchPedalButton(
    label: String,
    accentColor: Color,
    widthDp: Int,
    heightDp: Int,
    slotCount: Int,
    testTag: String,
    onPressChanged: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val shape = rememberChamferShape(8.dp)
    Box(
        modifier = Modifier
            .width(widthDp.dp)
            .height(heightDp.dp)
            .graphicsLayer {
                val s = if (pressed) 0.94f else 1f
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .background(
                if (pressed) accentColor.copy(alpha = 0.38f) else GlassDark.copy(alpha = 0.68f)
            )
            .border(
                width = if (pressed) 2.dp else 1.5.dp,
                color = if (pressed) accentColor else accentColor.copy(alpha = 0.72f),
                shape = shape
            )
            .testTag(testTag)
            .pointerInput(testTag) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        onPressChanged(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                            onPressChanged(false)
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (pressed) AsphaltWhite else accentColor
            )
            if (slotCount > 0) {
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    repeat(slotCount) {
                        Box(
                            modifier = Modifier
                                .width((widthDp * 0.52f).dp)
                                .height(3.dp)
                                .background(
                                    if (pressed) AsphaltWhite.copy(alpha = 0.7f) else accentColor.copy(alpha = 0.45f)
                                )
                        )
                    }
                }
            }
        }
    }
}
