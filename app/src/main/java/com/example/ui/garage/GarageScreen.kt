package com.example.ui.garage

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.game.model.CarCatalog
import com.example.game.model.CarClass
import com.example.game.model.CarUpgradeType
import com.example.game.model.PlayerProfile
import com.example.ui.components.ScreenTopHeader
import com.example.ui.components.TarmacConfirmDialog
import com.example.ui.components.TarmacPanel
import com.example.ui.components.rememberSlantShape
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.GlassDark
import com.example.ui.theme.RacingGreen
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacBorder
import com.example.ui.theme.TarmacDeep
import com.example.ui.theme.TarmacSurfaceHigh

private enum class GarageLeftTab(val label: String) {
    CARS("Cars"),
    VISUAL("Visual")
}

@Composable
fun GarageScreen(
    profile: PlayerProfile,
    previewCarId: String,
    loadedPackCarIds: Set<String>,
    onBack: () -> Unit,
    onDragCar: (Float) -> Unit,
    onDragCarEnd: () -> Unit,
    onPreviewCar: (String) -> Unit,
    onPurchaseCar: (String) -> Unit,
    onEquipCar: (String) -> Unit,
    onSelectColors: (bodyArgb: Int, accentArgb: Int) -> Unit,
    onSetCarTint: (carId: String, tintArgb: Int?) -> Unit,
    onPurchaseUpgrade: (carId: String, CarUpgradeType) -> Unit,
    onDowngradeUpgrade: (carId: String, CarUpgradeType) -> Unit,
    onOpenCarsDlc: () -> Unit = {}
) {
    BackHandler(onBack = onBack)

    var leftTab by remember { mutableStateOf(GarageLeftTab.CARS) }
    var selectedClass by remember { mutableStateOf(CarCatalog.getById(previewCarId).baseClass) }
    var pendingDowngrade by remember { mutableStateOf<CarUpgradeType?>(null) }

    LaunchedEffect(previewCarId) {
        val spec = CarCatalog.getById(previewCarId)
        if (!spec.isReserved && !selectedClass.comingSoon && selectedClass != spec.baseClass) {
            selectedClass = spec.baseClass
        }
    }

    val previewSpec = CarCatalog.getById(previewCarId)
    val isDataInstalled = previewSpec.isDataInstalled(loadedPackCarIds)
    val isOwned = profile.isCarUnlocked(previewSpec.id)
    val isEquipped = profile.activeCarSpec.id == previewSpec.id
    val upgrades = profile.upgradesFor(previewSpec.id)
    val currentTp = profile.tpFor(previewSpec.id)
    val currentClass = CarCatalog.classForTp(currentTp)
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
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        // Center transparent drag zone giving the spinning 3D car open breathing room
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 248.dp, vertical = 52.dp)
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
                verticalArrangement = Arrangement.spacedBy(4.dp)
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
        }

        Column(modifier = Modifier.fillMaxSize()) {
            ScreenTopHeader(
                title = "Garage",
                credits = profile.credits,
                onBack = onBack,
                backTestTag = "garage_back_button"
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Left floating blade: Cars | Visual tabs
                TarmacPanel(
                    modifier = Modifier
                        .width(248.dp)
                        .fillMaxHeight(),
                    cut = 10.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            GarageLeftTab.entries.forEach { tab ->
                                val selected = leftTab == tab
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(slantBtn)
                                        .background(if (selected) FlameOrange else TarmacSurfaceHigh)
                                        .border(1.dp, if (selected) FlameOrange else TarmacBorder, slantBtn)
                                        .clickable { leftTab = tab }
                                        .testTag("garage_tab_${tab.name.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = tab.label.uppercase(),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) TarmacDeep else AsphaltWhite
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            when (leftTab) {
                                GarageLeftTab.CARS -> GarageCarsTabContent(
                                    profile = profile,
                                    selectedClass = selectedClass,
                                    previewCarId = previewCarId,
                                    loadedPackCarIds = loadedPackCarIds,
                                    onSelectClass = { selectedClass = it },
                                    onPreviewCar = onPreviewCar
                                )
                                GarageLeftTab.VISUAL -> GarageVisualTabContent(
                                    profile = profile,
                                    previewCar = previewSpec,
                                    onSelectColors = onSelectColors,
                                    onSetCarTint = onSetCarTint
                                )
                            }
                        }
                    }
                }

                // Right floating blade: Car specs, Buy/Equip CTA, and per-car truncated upgrades
                TarmacPanel(
                    modifier = Modifier
                        .width(268.dp)
                        .fillMaxHeight(),
                    cut = 10.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Image(
                                painter = painterResource(brandLogoResForCar(previewSpec.id)),
                                contentDescription = "${previewSpec.displayName} logo",
                                modifier = Modifier.size(34.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = previewSpec.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = AsphaltWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = previewSpec.character,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TunePointsPill(tp = currentTp, carClass = currentClass)
                            Text(
                                text = "MAX ${previewSpec.maxTp} TP",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                        }

                        when {
                            !isDataInstalled -> {
                                Button(
                                    onClick = onOpenCarsDlc,
                                    shape = slantBtn,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("garage_download_car_dlc_button"),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = FlameOrange,
                                        contentColor = TarmacDeep
                                    )
                                ) {
                                    Text("DOWNLOAD CAR DLC", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            isEquipped -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .clip(slantBtn)
                                        .background(RacingGreen.copy(alpha = 0.16f))
                                        .border(1.dp, RacingGreen, slantBtn),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "EQUIPPED FOR RACE",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = RacingGreen
                                    )
                                }
                            }
                            isOwned -> {
                                Button(
                                    onClick = { onEquipCar(previewSpec.id) },
                                    shape = slantBtn,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("garage_equip_car_button"),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = FlameOrange,
                                        contentColor = TarmacDeep
                                    )
                                ) {
                                    Text("EQUIP CAR", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            previewSpec.isDevUnlockOnly -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .clip(slantBtn)
                                        .background(TarmacSurfaceHigh.copy(alpha = 0.55f))
                                        .border(1.dp, TarmacBorder, slantBtn),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "CAREER UNLOCK (COMING SOON)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SlateMuted
                                    )
                                }
                            }
                            else -> {
                                val canAfford = profile.credits >= previewSpec.priceCredits
                                Button(
                                    onClick = { onPurchaseCar(previewSpec.id) },
                                    enabled = canAfford,
                                    shape = slantBtn,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("garage_buy_car_button"),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AmberGold,
                                        contentColor = TarmacDeep,
                                        disabledContainerColor = TarmacSurfaceHigh,
                                        disabledContentColor = SlateMuted
                                    )
                                ) {
                                    Text(
                                        text = "BUY (${previewSpec.priceCredits} CR)",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }

                        if (!isOwned && !previewSpec.isDevUnlockOnly) {
                            Text(
                                text = "Purchase car to unlock upgrades.",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                        }

                        Text(
                            text = "TUNING (L0 TO L5)",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )

                        CarUpgradeType.entries.forEach { type ->
                            GarageUpgradeRow(
                                carSpec = previewSpec,
                                upgrades = upgrades,
                                type = type,
                                isCarOwned = isOwned,
                                playerCredits = profile.credits,
                                onBuy = { onPurchaseUpgrade(previewSpec.id, type) },
                                onRequestSell = { pendingDowngrade = type }
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDowngrade?.let { type ->
        val lv = upgrades.levelOf(type)
        val refund = CarCatalog.downgradeRefund(previewSpec, lv)
        val nextUpgrades = upgrades.withLevel(type, (lv - 1).coerceAtLeast(0))
        val tpDrop = currentTp - CarCatalog.computeTp(previewSpec, nextUpgrades)
        TarmacConfirmDialog(
            title = "Sell ${type.label} L$lv?",
            body = "Downgrade ${previewSpec.displayName} ${type.label} to L${lv - 1}. " +
                "TP changes by -$tpDrop TP. You receive $refund CR (25% refund). " +
                "Re-upgrading later requires paying full price again.",
            confirmText = "Sell (+$refund CR)",
            dismissText = "Cancel",
            destructive = true,
            confirmTestTag = "garage_sell_confirm_button",
            dismissTestTag = "garage_sell_cancel_button",
            onConfirm = {
                pendingDowngrade = null
                onDowngradeUpgrade(previewSpec.id, type)
            },
            onDismiss = { pendingDowngrade = null }
        )
    }
}
