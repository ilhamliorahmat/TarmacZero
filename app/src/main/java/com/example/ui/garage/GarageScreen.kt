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
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.FlameOrange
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
    val tuning = remember(profile.upgrades) { VehicleTuning.fromUpgrades(profile.upgrades) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        // Center transparent drag zone for interactive 3D car spin
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 250.dp, vertical = 56.dp)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = onDragCarEnd,
                        onDragCancel = onDragCarEnd,
                        onHorizontalDrag = { _, dragAmount -> onDragCar(dragAmount) }
                    )
                },
            contentAlignment = Alignment.BottomCenter
        ) {
            Text(
                text = "DRAG TO ROTATE",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted.copy(alpha = 0.85f),
                modifier = Modifier.padding(bottom = 6.dp)
            )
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
                // Left panel: Driver Name + Paint & Accent pickers
                TarmacPanel(
                    modifier = Modifier
                        .width(248.dp)
                        .fillMaxHeight()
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
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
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

                // Right panel: Performance upgrades (1..5) + live physics readout
                TarmacPanel(
                    modifier = Modifier
                        .width(268.dp)
                        .fillMaxHeight()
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
                            style = MaterialTheme.typography.titleMedium,
                            color = AsphaltWhite
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(TarmacSurfaceHigh.copy(alpha = 0.65f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "TOP ${(tuning.maxForwardSpeedMps * 3.6f).toInt()} KM/H",
                                style = MaterialTheme.typography.labelSmall,
                                color = RacingGreen
                            )
                            Text(
                                text = "GRIP ${String.format("%.1f", tuning.lateralGrip)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberGold
                            )
                        }

                        UpgradeType.entries.forEach { type ->
                            val lv = profile.upgrades.levelOf(type)
                            val cost = type.costForNextLevel(lv)
                            val isMax = lv >= type.maxLevel
                            val canBuy = !isMax && profile.credits >= cost

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = 0.2f))
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${type.label.uppercase()}  L$lv",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = AsphaltWhite
                                    )
                                    Button(
                                        onClick = { onPurchaseUpgrade(type) },
                                        enabled = canBuy,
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
                                            text = if (isMax) "MAX" else "$cost CR",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                                SegmentedLevelBar(level = lv, maxLevel = type.maxLevel)
                            }
                        }
                    }
                }
            }
        }
    }
}
