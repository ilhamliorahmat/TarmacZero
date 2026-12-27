package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.game.model.PlayerProfile
import com.example.game.model.TrackBiome
import com.example.game.model.TrackId
import com.example.game.model.formatRaceTimeMs
import com.example.game.track.TrackGenerator
import com.example.ui.components.ElevationSparklineCanvas
import com.example.ui.components.ScreenTopHeader
import com.example.ui.components.StatRow
import com.example.ui.components.TarmacPanel
import com.example.ui.components.TarmacPrimaryButton
import com.example.ui.components.TarmacSecondaryButton
import com.example.ui.components.TrackSilhouetteCanvas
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
fun CareerScreen(
    profile: PlayerProfile,
    onBack: () -> Unit,
    onStartTrack: (TrackId, TrackBiome?) -> Unit,
    onUnlockTrack: (TrackId) -> Unit
) {
    BackHandler(onBack = onBack)
    val slant = rememberSlantShape(6.dp)
    var selectedBiome by remember { mutableStateOf<TrackBiome?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TarmacDeep.copy(alpha = 0.87f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ScreenTopHeader(
                title = "Career Circuits",
                credits = profile.credits,
                onBack = onBack,
                backTestTag = "career_back_button"
            )

            Spacer(Modifier.height(8.dp))

            // Biome lighting & scenery selector (Auto uses each track's default mood)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "MOOD",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted,
                    modifier = Modifier.padding(end = 4.dp)
                )
                BiomeChip(
                    label = "Auto",
                    selected = selectedBiome == null,
                    onClick = { selectedBiome = null },
                    testTag = "career_biome_auto"
                )
                TrackBiome.entries.forEach { biome ->
                    BiomeChip(
                        label = biome.displayName,
                        selected = selectedBiome == biome,
                        onClick = { selectedBiome = biome },
                        testTag = "career_biome_${biome.name.lowercase()}"
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                TrackId.careerTracks.forEach { trackId ->
                    val trackDef = remember(trackId) { TrackGenerator.getTrack(trackId) }
                    val elevations = remember(trackId) {
                        trackDef.samples.filterIndexed { idx, _ -> idx % 3 == 0 }.map { it.position.y }
                    }
                    val elevationRise = remember(elevations) {
                        ((elevations.maxOrNull() ?: 0f) - (elevations.minOrNull() ?: 0f)).coerceAtLeast(0f)
                    }
                    val unlocked = profile.isTrackUnlocked(trackId)
                    val bestPlace = profile.bestPlaceByTrack[trackId.id]
                    val bestLap = profile.bestLapMsByTrack[trackId.id]
                    val canAfford = profile.credits >= trackId.unlockCost

                    TarmacPanel(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                        cut = 12.dp,
                        borderColor = if (unlocked) FlameOrange.copy(alpha = 0.55f) else AmberGold.copy(alpha = 0.45f)
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Bold colored top stripe
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .background(if (unlocked) FlameOrange else AmberGold)
                            )

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = trackId.displayName.uppercase(),
                                            style = MaterialTheme.typography.headlineSmall,
                                            color = AsphaltWhite
                                        )
                                        Text(
                                            text = trackId.subtitle,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = SlateMuted
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    if (!unlocked) {
                                        Box(
                                            modifier = Modifier
                                                .clip(slant)
                                                .background(TarmacSurfaceHigh)
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text("LOCKED", style = MaterialTheme.typography.labelSmall, color = AmberGold)
                                        }
                                    } else if (bestPlace != null) {
                                        Box(
                                            modifier = Modifier
                                                .clip(slant)
                                                .background(if (bestPlace == 1) AmberGold else RacingGreen)
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text("P$bestPlace", style = MaterialTheme.typography.labelSmall, color = TarmacDeep)
                                        }
                                    }
                                }

                                // Track silhouette + real spline elevation sparkline
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                        .padding(vertical = 8.dp)
                                        .background(TarmacDeep.copy(alpha = 0.72f))
                                        .border(1.dp, TarmacBorder)
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    TrackSilhouetteCanvas(
                                        points = trackDef.minimapPoints,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f),
                                        trackColor = if (unlocked) AsphaltWhite.copy(alpha = 0.88f) else SlateMuted.copy(alpha = 0.45f),
                                        accentStartColor = if (unlocked) FlameOrange else AmberGold
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = String.format("ELEVATION PROFILE (+%.1fm rise)", elevationRise),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SlateMuted
                                    )
                                    ElevationSparklineCanvas(
                                        elevations = elevations,
                                        lineColor = if (unlocked) RacingGreen else AmberGold,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(26.dp)
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    StatRow(label = "Laps", value = "${trackId.laps}")
                                    if (unlocked) {
                                        StatRow(label = "Best Lap", value = formatRaceTimeMs(bestLap))
                                    } else {
                                        StatRow(
                                            label = "Progress",
                                            value = "${profile.credits} / ${trackId.unlockCost} CR",
                                            valueColor = AmberGold
                                        )
                                    }
                                    StatRow(label = "1st Prize", value = "${trackId.rewardFirst} CR", valueColor = AmberGold)
                                }

                                if (!unlocked) {
                                    val frac = (profile.credits.toFloat() / trackId.unlockCost.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    Spacer(Modifier.height(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .background(TarmacDeep)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(frac)
                                                .height(5.dp)
                                                .background(AmberGold)
                                        )
                                    }
                                }

                                Spacer(Modifier.height(10.dp))

                                if (unlocked) {
                                    TarmacPrimaryButton(
                                        text = "Race Circuit",
                                        onClick = { onStartTrack(trackId, selectedBiome) },
                                        icon = Icons.Default.PlayArrow,
                                        modifier = Modifier.fillMaxWidth(),
                                        testTag = "career_race_${trackId.id}"
                                    )
                                } else {
                                    TarmacSecondaryButton(
                                        text = if (canAfford) "Unlock (${trackId.unlockCost} CR)" else "Need ${trackId.unlockCost - profile.credits} More CR",
                                        onClick = { onUnlockTrack(trackId) },
                                        icon = Icons.Default.Lock,
                                        enabled = canAfford,
                                        modifier = Modifier.fillMaxWidth(),
                                        testTag = "career_unlock_${trackId.id}"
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

@Composable
private fun BiomeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val shape = rememberSlantShape(5.dp)
    val bg = if (selected) FlameOrange else TarmacSurfaceHigh
    val fg = if (selected) TarmacDeep else AsphaltWhite
    val border = if (selected) FlameOrange else TarmacBorder
    Box(
        modifier = Modifier
            .height(48.dp)
            .testTag(testTag)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .clip(shape)
                .background(bg)
                .border(1.dp, border, shape)
                .padding(horizontal = 14.dp, vertical = 7.dp),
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
