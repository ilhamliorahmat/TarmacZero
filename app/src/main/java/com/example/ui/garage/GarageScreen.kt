package com.example.ui.garage

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.game.model.CarPalettes
import com.example.game.model.PlayerProfile
import com.example.game.model.UpgradeType
import com.example.game.physics.VehicleTuning
import com.example.ui.components.ColorSwatchChip
import com.example.ui.components.ScreenTopHeader
import com.example.ui.components.SegmentedLevelBar
import com.example.ui.components.TarmacPanel
import com.example.ui.components.rememberSlantShape
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.GlassDark
import com.example.ui.theme.RacingGreen
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacBorder
import com.example.ui.theme.TarmacDeep
import com.example.ui.theme.TarmacSurfaceHigh

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GarageScreen(
    profile: PlayerProfile,
    onBack: () -> Unit,
    onDragCar: (Float) -> Unit,
    onDragCarEnd: () -> Unit,
    onSelectColors: (bodyArgb: Int, accentArgb: Int) -> Unit,
    onPurchaseUpgrade: (UpgradeType) -> Unit,
    onUpdateDriverName: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    var nameInput by remember(profile.driverName) { mutableStateOf(profile.driverName) }
    val currentTuning = remember(profile.upgrades) { VehicleTuning.fromUpgrades(profile.upgrades) }
    val slantBtn = rememberSlantShape(6.dp)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color.Transparent, TarmacDeep.copy(alpha = 0.62f)),
                    radius = 900f
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        // Center transparent drag zone giving the spinning 3D car open breathing room
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 210.dp, vertical = 52.dp)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = onDragCarEnd,
                        onDragCancel = onDragCarEnd,
                        onHorizontalDrag = { _, dragAmount -> onDragCar(dragAmount) }
                    )
                },
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .background(GlassDark)
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "DRAG OR R-STICK TO ROTATE",
                    style = MaterialTheme.typography.labelSmall,
                    color = AsphaltWhite.copy(alpha = 0.8f)
                )
                Spacer(Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .width(120.dp)
                        .height(2.dp)
                        .background(FlameOrange)
                )
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            ScreenTopHeader(
                title = "Garage",
                credits = profile.credits,
                onBack = onBack,
                backTestTag = "garage_back_button"
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Left floating blade: Driver Tag + Paint & Accent swatches
                TarmacPanel(
                    modifier = Modifier
                        .width(218.dp)
                        .fillMaxHeight(),
                    cut = 10.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "DRIVER TAG",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = nameInput,
                                onValueChange = { if (it.length <= 16) nameInput = it },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("garage_driver_name_input"),
                                textStyle = MaterialTheme.typography.bodyMedium,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = AsphaltWhite,
                                    unfocusedTextColor = AsphaltWhite,
                                    focusedBorderColor = FlameOrange,
                                    unfocusedBorderColor = TarmacBorder
                                )
                            )
                            Button(
                                onClick = { onUpdateDriverName(nameInput) },
                                shape = slantBtn,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("garage_save_name_button"),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = FlameOrange,
                                    contentColor = TarmacDeep
                                )
                            ) {
                                Text("OK", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        Text(
                            text = "BODY PAINT",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            CarPalettes.bodyColors.forEachIndexed { idx, paint ->
                                ColorSwatchChip(
                                    colorArgb = paint.argb,
                                    selected = paint.argb == profile.bodyColorArgb,
                                    contentDescription = "Body paint ${paint.name}",
                                    testTag = "garage_body_color_$idx",
                                    onClick = { onSelectColors(paint.argb, profile.accentColorArgb) }
                                )
                            }
                        }

                        Text(
                            text = "STRIPE ACCENT",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            CarPalettes.accentColors.forEachIndexed { idx, paint ->
                                ColorSwatchChip(
                                    colorArgb = paint.argb,
                                    selected = paint.argb == profile.accentColorArgb,
                                    contentDescription = "Stripe accent ${paint.name}",
                                    testTag = "garage_accent_color_$idx",
                                    onClick = { onSelectColors(profile.bodyColorArgb, paint.argb) }
                                )
                            }
                        }
                    }
                }

                // Right floating blade: Performance upgrades with real VehicleTuning delta previews
                TarmacPanel(
                    modifier = Modifier
                        .width(248.dp)
                        .fillMaxHeight(),
                    cut = 10.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "PERFORMANCE UPGRADES",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )

                        UpgradeType.entries.forEach { type ->
                            val lv = profile.upgrades.levelOf(type)
                            val cost = type.costForNextLevel(lv)
                            val isMax = lv >= type.maxLevel
                            val canBuy = !isMax && profile.credits >= cost
                            val nextTuning = remember(profile.upgrades, type, lv) {
                                if (isMax) currentTuning else VehicleTuning.fromUpgrades(
                                    profile.upgrades.withLevel(type, lv + 1)
                                )
                            }
                            val deltaLabel = when (type) {
                                UpgradeType.ENGINE -> if (isMax) {
                                    "${(currentTuning.maxForwardSpeedMps * 3.6f).toInt()} KM/H (MAX)"
                                } else {
                                    "${(currentTuning.maxForwardSpeedMps * 3.6f).toInt()} -> ${(nextTuning.maxForwardSpeedMps * 3.6f).toInt()} KM/H"
                                }
                                UpgradeType.TIRES -> if (isMax) {
                                    String.format("%.1f Grip (MAX)", currentTuning.lateralGrip)
                                } else {
                                    String.format("%.1f -> %.1f Grip", currentTuning.lateralGrip, nextTuning.lateralGrip)
                                }
                                UpgradeType.TURBO -> if (isMax) {
                                    String.format("%.1f m/s2 (MAX)", currentTuning.accelerationMps2)
                                } else {
                                    String.format("%.1f -> %.1f m/s2", currentTuning.accelerationMps2, nextTuning.accelerationMps2)
                                }
                                UpgradeType.BRAKES -> if (isMax) {
                                    String.format("%.1f Decel (MAX)", currentTuning.brakeDecelMps2)
                                } else {
                                    String.format("%.1f -> %.1f Decel", currentTuning.brakeDecelMps2, nextTuning.brakeDecelMps2)
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(TarmacSurfaceHigh.copy(alpha = 0.56f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(68.dp)
                                        .background(if (canBuy) FlameOrange else TarmacBorder)
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 8.dp, vertical = 7.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(
                                                text = "${type.label.uppercase()} L$lv",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = AsphaltWhite
                                            )
                                            Text(
                                                text = deltaLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isMax) SlateMuted else RacingGreen
                                            )
                                        }
                                        Button(
                                            onClick = { onPurchaseUpgrade(type) },
                                            enabled = canBuy,
                                            shape = slantBtn,
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("garage_upgrade_${type.name.lowercase()}"),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (isMax) TarmacSurfaceHigh else FlameOrange,
                                                contentColor = if (isMax) SlateMuted else TarmacDeep,
                                                disabledContainerColor = TarmacSurfaceHigh,
                                                disabledContentColor = SlateMuted
                                            )
                                        ) {
                                            Text(
                                                text = if (isMax) "MAX" else "$cost",
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                    SegmentedLevelBar(
                                        level = lv,
                                        maxLevel = type.maxLevel,
                                        previewNext = !isMax
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
