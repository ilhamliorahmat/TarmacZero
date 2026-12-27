package com.example.ui.hud

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.game.input.InputManager
import com.example.game.model.InputMode
import com.example.game.model.RaceHudSnapshot
import com.example.game.model.RacePhase
import com.example.game.model.formatRaceTimeMs
import com.example.game.track.TrackGenerator
import com.example.ui.components.TarmacPanel
import com.example.ui.components.TrackSilhouetteCanvas
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.DangerRed
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.GlassDark
import com.example.ui.theme.RacingGreen
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacBorder

@Composable
fun RaceHudOverlay(
    hud: RaceHudSnapshot,
    inputManager: InputManager,
    onPauseClick: () -> Unit
) {
    val trackDef = remember(hud.trackId) { TrackGenerator.getTrack(hud.trackId) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Top-left: Position + Lap + Timers
        Row(
            modifier = Modifier.align(Alignment.TopStart),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            TarmacPanel {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("POS", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                        Text(
                            text = "P${hud.position}/${hud.totalCars}",
                            style = MaterialTheme.typography.headlineSmall,
                            color = if (hud.position == 1) AmberGold else AsphaltWhite
                        )
                    }
                    Column {
                        Text("LAP", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                        Text(
                            text = "${hud.lap}/${hud.totalLaps}",
                            style = MaterialTheme.typography.headlineSmall,
                            color = AsphaltWhite
                        )
                    }
                    Column {
                        Text("TIME", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                        Text(
                            text = formatRaceTimeMs(hud.currentLapMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = AsphaltWhite
                        )
                        Text(
                            text = "Best ${formatRaceTimeMs(hud.bestLapMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberGold
                        )
                    }
                }
            }

            if (hud.inputMode == InputMode.GAMEPAD) {
                TarmacPanel {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Gamepad, contentDescription = "Gamepad active", tint = RacingGreen, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("PAD", style = MaterialTheme.typography.labelSmall, color = RacingGreen)
                    }
                }
            }
        }

        // Top-right: Minimap + Pause button
        Row(
            modifier = Modifier.align(Alignment.TopEnd),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            TarmacPanel(modifier = Modifier.size(92.dp)) {
                TrackSilhouetteCanvas(
                    points = trackDef.minimapPoints,
                    cars = hud.minimapCars,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp),
                    trackColor = AsphaltWhite.copy(alpha = 0.55f)
                )
            }
            TarmacPanel {
                IconButton(
                    onClick = onPauseClick,
                    modifier = Modifier.testTag("hud_pause_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Pause,
                        contentDescription = "Pause race",
                        tint = AsphaltWhite
                    )
                }
            }
        }

        // Center banners: Countdown / Wrong way / Drift badge
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (hud.phase == RacePhase.COUNTDOWN) {
                Text(
                    text = if (hud.countdownValue > 0) hud.countdownValue.toString() else "GO!",
                    style = MaterialTheme.typography.displayLarge.copy(fontSize = 72.sp),
                    color = if (hud.countdownValue > 0) AmberGold else RacingGreen
                )
            } else if (hud.wrongWay) {
                TarmacPanel(borderColor = DangerRed) {
                    Text(
                        text = "WRONG WAY",
                        style = MaterialTheme.typography.headlineSmall,
                        color = DangerRed,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // Bottom-center: Speedometer & RPM bar
        TarmacPanel(
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = hud.speedKmh.toString().padStart(3, ' '),
                        style = MaterialTheme.typography.headlineLarge,
                        color = if (hud.drifting) FlameOrange else AsphaltWhite
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "KM/H",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted,
                        modifier = Modifier.padding(bottom = 5.dp)
                    )
                }
                val ratio = (hud.speedKmh.toFloat() / hud.maxSpeedKmh.coerceAtLeast(1)).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .width(124.dp)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(AsphaltWhite.copy(alpha = 0.16f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(ratio)
                            .height(6.dp)
                            .background(if (ratio > 0.85f) DangerRed else FlameOrange)
                    )
                }
                if (hud.drifting) {
                    Spacer(Modifier.height(2.dp))
                    Text("DRIFT", style = MaterialTheme.typography.labelSmall, color = AmberGold)
                }
            }
        }

        // Touch controls fallback (shown automatically when not actively using Bluetooth gamepad)
        if (hud.inputMode == InputMode.TOUCH && (hud.phase == RacePhase.RACING || hud.phase == RacePhase.COUNTDOWN)) {
            // Left: Steering Left/Right pads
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

            // Right: Drift, Brake, Gas pads
            Row(
                modifier = Modifier.align(Alignment.BottomEnd),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                TouchTextButton(
                    label = "DRIFT",
                    accentColor = AmberGold,
                    widthDp = 64,
                    heightDp = 56,
                    testTag = "touch_drift",
                    onPressChanged = { pressed -> inputManager.setTouchControls(handbrake = pressed) }
                )
                TouchTextButton(
                    label = "BRK",
                    accentColor = DangerRed,
                    widthDp = 64,
                    heightDp = 64,
                    testTag = "touch_brake",
                    onPressChanged = { pressed -> inputManager.setTouchControls(brake = pressed) }
                )
                TouchTextButton(
                    label = "GAS",
                    accentColor = RacingGreen,
                    widthDp = 76,
                    heightDp = 80,
                    testTag = "touch_gas",
                    onPressChanged = { pressed -> inputManager.setTouchControls(throttle = pressed) }
                )
            }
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
    Box(
        modifier = Modifier
            .size(68.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(GlassDark)
            .border(1.5.dp, TarmacBorder, RoundedCornerShape(12.dp))
            .testTag(testTag)
            .pointerInput(testTag) {
                detectTapGestures(
                    onPress = {
                        onPressChanged(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            onPressChanged(false)
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = AsphaltWhite, modifier = Modifier.size(38.dp))
    }
}

@Composable
private fun TouchTextButton(
    label: String,
    accentColor: Color,
    widthDp: Int,
    heightDp: Int,
    testTag: String,
    onPressChanged: (Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .width(widthDp.dp)
            .height(heightDp.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(GlassDark)
            .border(1.5.dp, accentColor.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            .testTag(testTag)
            .pointerInput(testTag) {
                detectTapGestures(
                    onPress = {
                        onPressChanged(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            onPressChanged(false)
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = accentColor
        )
    }
}
