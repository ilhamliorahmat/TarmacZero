package com.example.ui.garage

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.model.CarCatalog
import com.example.game.model.CarClass
import com.example.game.model.CarPalettes
import com.example.game.model.CarSpec
import com.example.game.model.CarUpgradeLevels
import com.example.game.model.CarUpgradeType
import com.example.game.model.PlayerProfile
import com.example.game.physics.VehicleTuning
import com.example.ui.components.ColorSwatchChip
import com.example.ui.components.SegmentedLevelBar
import com.example.ui.components.rememberSlantShape
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.DangerRed
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.RacingGreen
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacBorder
import com.example.ui.theme.TarmacDeep
import com.example.ui.theme.TarmacSurfaceHigh

internal fun brandLogoResForCar(carId: String): Int = when (carId) {
    CarCatalog.STARTER_CAR_ID -> R.drawable.ic_brand_tarmac
    "monda_city" -> R.drawable.ic_brand_monda
    "folkscart_van" -> R.drawable.ic_brand_folkscart
    "sheep_trail" -> R.drawable.ic_brand_sheep
    "baguette_street" -> R.drawable.ic_brand_baguette
    "maung_tactical" -> R.drawable.ic_brand_maung
    "murrika_marro" -> R.drawable.ic_brand_murrika
    "polvec" -> R.drawable.ic_brand_polvec
    else -> R.drawable.ic_brand_tarmac
}

internal fun classAccentColor(carClass: CarClass): Color = when (carClass) {
    CarClass.E -> SlateMuted
    CarClass.D -> Color(0xFF38BDF8)
    CarClass.C -> RacingGreen
    CarClass.B -> AmberGold
    CarClass.A -> FlameOrange
    CarClass.S -> DangerRed
    CarClass.SS -> Color(0xFFE879F9)
    CarClass.SS_PLUS -> Color(0xFFFACC15)
}

@Composable
internal fun TunePointsPill(
    tp: Int,
    carClass: CarClass,
    modifier: Modifier = Modifier
) {
    val accent = classAccentColor(carClass)
    val shape = rememberSlantShape(4.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(TarmacDeep.copy(alpha = 0.85f))
            .border(1.dp, accent.copy(alpha = 0.8f), shape)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_wrench_tp),
            contentDescription = "Tune points",
            tint = accent,
            modifier = Modifier.size(11.dp)
        )
        Text(
            text = "$tp TP",
            style = MaterialTheme.typography.labelSmall,
            color = AsphaltWhite,
            maxLines = 1
        )
        Text(
            text = carClass.code,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            maxLines = 1
        )
    }
}

@Composable
internal fun GarageCarsTabContent(
    profile: PlayerProfile,
    selectedClass: CarClass,
    previewCarId: String,
    loadedPackCarIds: Set<String>,
    onSelectClass: (CarClass) -> Unit,
    onPreviewCar: (String) -> Unit
) {
    val chipShape = rememberSlantShape(4.dp)
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            CarClass.entries.forEach { cls ->
                val selected = cls == selectedClass
                val accent = classAccentColor(cls)
                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(chipShape)
                        .clickable { onSelectClass(cls) }
                        .testTag("garage_class_${cls.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .clip(chipShape)
                            .background(if (selected) accent else TarmacSurfaceHigh.copy(alpha = 0.72f))
                            .border(1.dp, if (selected) accent else TarmacBorder, chipShape)
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = cls.code,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) TarmacDeep else if (cls.comingSoon) SlateMuted else AsphaltWhite,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        if (selectedClass.comingSoon) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TarmacSurfaceHigh.copy(alpha = 0.48f))
                    .border(1.dp, TarmacBorder)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${selectedClass.displayName.uppercase()} (${selectedClass.minTp}+ TP)",
                    style = MaterialTheme.typography.labelLarge,
                    color = classAccentColor(selectedClass)
                )
                Text(
                    text = "Coming soon",
                    style = MaterialTheme.typography.titleMedium,
                    color = AsphaltWhite
                )
                Text(
                    text = "Higher-class vehicles are scheduled for future updates.",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }
        } else {
            val cars = CarCatalog.garageCars.filter { it.baseClass == selectedClass }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                cars.forEach { car ->
                    val unlocked = profile.isCarUnlocked(car.id)
                    val equipped = profile.activeCarSpec.id == car.id
                    val previewed = previewCarId == car.id
                    val tp = profile.tpFor(car.id)
                    val activeClass = CarCatalog.classForTp(tp)
                    val needsPack = !car.isProceduralStarter && !loadedPackCarIds.contains(car.id)

                    val statusText = when {
                        equipped -> "EQUIPPED"
                        unlocked -> "OWNED"
                        car.isDevUnlockOnly -> "CAREER"
                        else -> "${car.priceCredits} CR"
                    }
                    val statusColor = when {
                        equipped -> FlameOrange
                        unlocked -> RacingGreen
                        car.isDevUnlockOnly -> SlateMuted
                        profile.credits >= car.priceCredits -> AmberGold
                        else -> DangerRed
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rememberSlantShape(6.dp))
                            .background(
                                if (previewed) TarmacSurfaceHigh else TarmacDeep.copy(alpha = 0.72f)
                            )
                            .border(
                                width = if (previewed) 1.5.dp else 1.dp,
                                color = if (previewed) FlameOrange else TarmacBorder,
                                shape = rememberSlantShape(6.dp)
                            )
                            .clickable { onPreviewCar(car.id) }
                            .padding(8.dp)
                            .testTag("garage_car_card_${car.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Image(
                            painter = painterResource(brandLogoResForCar(car.id)),
                            contentDescription = "${car.displayName} emblem",
                            modifier = Modifier.size(30.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = car.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = AsphaltWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                TunePointsPill(tp = tp, carClass = activeClass)
                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor,
                                    maxLines = 1
                                )
                            }
                            if (needsPack) {
                                Text(
                                    text = "Needs Cars pack",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberGold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GarageVisualTabContent(
    profile: PlayerProfile,
    previewCar: CarSpec,
    onSelectColors: (bodyArgb: Int, accentArgb: Int) -> Unit,
    onSetCarTint: (carId: String, tintArgb: Int?) -> Unit
) {
    val activeTint = profile.tintFor(previewCar.id)
    val chipShape = rememberSlantShape(5.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (previewCar.isProceduralStarter) {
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
        } else {
            Text(
                text = "COLOR TINT OVERLAY",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
            Text(
                text = "Subtle tint layered over the car palette texture.",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(chipShape)
                        .background(if (activeTint == null) FlameOrange else TarmacSurfaceHigh)
                        .border(1.dp, if (activeTint == null) FlameOrange else TarmacBorder, chipShape)
                        .clickable { onSetCarTint(previewCar.id, null) }
                        .padding(horizontal = 10.dp)
                        .testTag("garage_tint_original"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "ORIGINAL",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (activeTint == null) TarmacDeep else AsphaltWhite
                    )
                }
                CarCatalog.tintSwatches.forEachIndexed { idx, swatch ->
                    ColorSwatchChip(
                        colorArgb = swatch.argb,
                        selected = activeTint == swatch.argb,
                        contentDescription = "Color tint ${swatch.name}",
                        testTag = "garage_tint_$idx",
                        onClick = { onSetCarTint(previewCar.id, swatch.argb) }
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(TarmacBorder)
        )

        ComingSoonVisualRow(title = "Spoilers")
        ComingSoonVisualRow(title = "Rims")
        ComingSoonVisualRow(title = "Underglow")
    }
}

@Composable
private fun ComingSoonVisualRow(title: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(TarmacSurfaceHigh.copy(alpha = 0.35f))
            .border(1.dp, TarmacBorder.copy(alpha = 0.7f))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelLarge,
            color = SlateMuted
        )
        Text(
            text = "Coming soon",
            style = MaterialTheme.typography.labelSmall,
            color = AmberGold
        )
    }
}

@Composable
internal fun GarageUpgradeRow(
    carSpec: CarSpec,
    upgrades: CarUpgradeLevels,
    type: CarUpgradeType,
    isCarOwned: Boolean,
    playerCredits: Int,
    onBuy: () -> Unit,
    onRequestSell: () -> Unit
) {
    val lv = upgrades.levelOf(type)
    val isMax = lv >= type.maxLevel
    val cost = CarCatalog.upgradeCost(carSpec, lv)
    val canBuy = isCarOwned && !isMax && playerCredits >= cost
    val canSell = isCarOwned && lv > 0

    val currentTuning = VehicleTuning.fromCarSpecAndUpgrades(carSpec, upgrades)
    val currentTp = CarCatalog.computeTp(carSpec, upgrades)
    val nextUpgrades = if (isMax) upgrades else upgrades.withLevel(type, lv + 1)
    val nextTuning = VehicleTuning.fromCarSpecAndUpgrades(carSpec, nextUpgrades)
    val tpGain = CarCatalog.computeTp(carSpec, nextUpgrades) - currentTp

    val deltaLabel = when (type) {
        CarUpgradeType.ENGINE -> if (isMax) {
            "${(currentTuning.maxForwardSpeedMps * 3.6f).toInt()} KM/H (MAX)"
        } else {
            "${(currentTuning.maxForwardSpeedMps * 3.6f).toInt()} -> ${(nextTuning.maxForwardSpeedMps * 3.6f).toInt()} KM/H"
        }
        CarUpgradeType.TURBO -> if (isMax) {
            String.format("%.1f m/s2 (MAX)", currentTuning.accelerationMps2)
        } else {
            String.format("%.1f -> %.1f m/s2", currentTuning.accelerationMps2, nextTuning.accelerationMps2)
        }
        CarUpgradeType.TIRES -> if (isMax) {
            String.format("%.1f Grip (MAX)", currentTuning.lateralGrip)
        } else {
            String.format("%.1f -> %.1f Grip", currentTuning.lateralGrip, nextTuning.lateralGrip)
        }
        CarUpgradeType.BRAKES -> if (isMax) {
            String.format("%.1f Decel (MAX)", currentTuning.brakeDecelMps2)
        } else {
            String.format("%.1f -> %.1f Decel", currentTuning.brakeDecelMps2, nextTuning.brakeDecelMps2)
        }
    }

    val slantBtn = rememberSlantShape(5.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(TarmacSurfaceHigh.copy(alpha = 0.56f))
            .border(1.dp, if (canBuy) FlameOrange.copy(alpha = 0.45f) else TarmacBorder)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${type.label.uppercase()} L$lv",
                    style = MaterialTheme.typography.labelLarge,
                    color = AsphaltWhite
                )
                Text(
                    text = deltaLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isMax) SlateMuted else RacingGreen,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!isMax) {
                Text(
                    text = "+$tpGain TP",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberGold
                )
            }
        }

        SegmentedLevelBar(
            level = lv,
            maxLevel = type.maxLevel,
            previewNext = isCarOwned && !isMax
        )

        if (isCarOwned) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onRequestSell,
                    enabled = canSell,
                    shape = slantBtn,
                    modifier = Modifier
                        .weight(0.45f)
                        .height(48.dp)
                        .testTag("garage_sell_${type.name.lowercase()}"),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = DangerRed,
                        disabledContentColor = SlateMuted.copy(alpha = 0.45f)
                    )
                ) {
                    Text(
                        text = if (lv > 0) "SELL" else "L0",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                }
                Button(
                    onClick = onBuy,
                    enabled = canBuy,
                    shape = slantBtn,
                    modifier = Modifier
                        .weight(0.55f)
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
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
