package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.example.game.model.PlayerProfile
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
    loadedPackMapIds: Set<String> = emptySet(),
    mapRecipesById: Map<String, com.example.game.model.TrackRecipe> = emptyMap(),
    onBack: () -> Unit,
    onStartTrack: (TrackId) -> Unit,
    onUnlockTrack: (TrackId) -> Unit,
    onOpenMapsDlc: () -> Unit = {}
) {
    BackHandler(onBack = onBack)
    val slant = rememberSlantShape(6.dp)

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

            Spacer(Modifier.height(10.dp))

            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(TrackId.careerTracks, key = { it.id }) { trackId ->
                    val dataInstalled = trackId.isDataInstalled(loadedPackMapIds)
                    val trackDef = remember(trackId, mapRecipesById, dataInstalled) {
                        if (dataInstalled) TrackGenerator.getTrack(trackId, mapRecipesById) else null
                    }
                    val lengthKm = remember(trackDef) { (trackDef?.totalLength ?: 12_000f) / 1000f }
                    val elevations = remember(trackDef) {
                        if (trackDef == null) {
                            emptyList()
                        } else {
                            val step = maxOf(1, trackDef.sampleCount / 80)
                            trackDef.samples.filterIndexed { idx, _ -> idx % step == 0 }.map { it.position.y }
                        }
                    }
                    val elevationRise = remember(elevations) {
                        if (elevations.isEmpty()) 0f
                        else ((elevations.maxOrNull() ?: 0f) - (elevations.minOrNull() ?: 0f)).coerceAtLeast(0f)
                    }
                    val unlocked = profile.isTrackUnlocked(trackId)
                    val bestPlace = profile.bestPlaceByTrack[trackId.id]
                    val bestLap = profile.bestLapMsByTrack[trackId.id]
                    val canAfford = profile.credits >= trackId.unlockCost

                    TarmacPanel(
                        modifier = Modifier
                            .width(296.dp)
                            .fillMaxHeight(),
                        cut = 12.dp,
                        borderColor = when {
                            !dataInstalled -> SlateMuted.copy(alpha = 0.55f)
                            unlocked -> FlameOrange.copy(alpha = 0.55f)
                            else -> AmberGold.copy(alpha = 0.45f)
                        }
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .background(
                                        when {
                                            !dataInstalled -> SlateMuted
                                            unlocked -> FlameOrange
                                            else -> AmberGold
                                        }
                                    )
                            )

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = trackId.displayName.uppercase(),
                                                style = MaterialTheme.typography.titleMedium,
                                                color = AsphaltWhite,
                                                maxLines = 1
                                            )
                                            Text(
                                                text = trackId.subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = SlateMuted,
                                                maxLines = 2
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        if (!dataInstalled) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(slant)
                                                    .background(TarmacSurfaceHigh)
                                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                            ) {
                                                Text("DLC", style = MaterialTheme.typography.labelSmall, color = FlameOrange)
                                            }
                                        } else if (!unlocked) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(slant)
                                                    .background(TarmacSurfaceHigh)
                                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                            ) {
                                                Text("LOCKED", style = MaterialTheme.typography.labelSmall, color = AmberGold)
                                            }
                                        } else if (bestPlace != null) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(slant)
                                                    .background(if (bestPlace == 1) AmberGold else RacingGreen)
                                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                            ) {
                                                Text("P$bestPlace", style = MaterialTheme.typography.labelSmall, color = TarmacDeep)
                                            }
                                        }
                                    }

                                    Spacer(Modifier.height(6.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        TrackInfoTag(text = trackId.defaultBiome.displayName.uppercase())
                                        TrackInfoTag(text = trackId.weather.displayName.uppercase())
                                        TrackInfoTag(
                                            text = String.format("%.1f KM", lengthKm),
                                            accent = true
                                        )
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = if (trackId.hasJump) {
                                            "${trackId.surfaceSummary.uppercase()}  |  JUMP"
                                        } else {
                                            trackId.surfaceSummary.uppercase()
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SlateMuted,
                                        maxLines = 1
                                    )
                                }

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
                                    if (trackDef != null) {
                                        TrackSilhouetteCanvas(
                                            points = trackDef.minimapPoints,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f),
                                            trackColor = if (unlocked) AsphaltWhite.copy(alpha = 0.88f) else SlateMuted.copy(alpha = 0.45f),
                                            accentStartColor = if (unlocked) FlameOrange else AmberGold
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = String.format("ELEVATION (+%.1fm rise)", elevationRise),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SlateMuted
                                        )
                                        ElevationSparklineCanvas(
                                            elevations = elevations,
                                            lineColor = if (unlocked) RacingGreen else AmberGold,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(22.dp)
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = "MAP PACK NOT INSTALLED",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = FlameOrange
                                                )
                                                Text(
                                                    text = "Download ${trackId.dlcPackId ?: "map"} in Settings > Assets",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = SlateMuted
                                                )
                                            }
                                        }
                                    }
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
                                            label = "Cost",
                                            value = "${trackId.unlockCost} CR",
                                            valueColor = AmberGold
                                        )
                                    }
                                    StatRow(label = "1st Prize", value = "${trackId.rewardFirst} CR", valueColor = AmberGold)
                                }

                                if (dataInstalled && !unlocked) {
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

                                when {
                                    !dataInstalled -> {
                                        TarmacSecondaryButton(
                                            text = "Download DLC",
                                            onClick = onOpenMapsDlc,
                                            modifier = Modifier.fillMaxWidth(),
                                            testTag = "career_download_dlc_${trackId.slug}"
                                        )
                                    }
                                    unlocked -> {
                                        TarmacPrimaryButton(
                                            text = if (trackId.isEndurance) "Start Tour" else "Race Circuit",
                                            onClick = { onStartTrack(trackId) },
                                            icon = Icons.Default.PlayArrow,
                                            modifier = Modifier.fillMaxWidth(),
                                            testTag = "career_race_${trackId.id}"
                                        )
                                    }
                                    else -> {
                                        TarmacSecondaryButton(
                                            text = if (canAfford) "Unlock (${trackId.unlockCost} CR)" else "Need ${trackId.unlockCost - profile.credits} CR",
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
}

@Composable
internal fun TrackInfoTag(
    text: String,
    accent: Boolean = false
) {
    val shape = rememberSlantShape(4.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (accent) FlameOrange.copy(alpha = 0.2f) else TarmacSurfaceHigh)
            .border(1.dp, if (accent) FlameOrange.copy(alpha = 0.65f) else TarmacBorder, shape)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (accent) FlameOrange else AsphaltWhite,
            maxLines = 1
        )
    }
}
