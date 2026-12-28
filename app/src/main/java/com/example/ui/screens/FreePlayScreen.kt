package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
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
fun FreePlayScreen(
    profile: PlayerProfile,
    loadedPackMapIds: Set<String> = emptySet(),
    mapRecipesById: Map<String, com.example.game.model.TrackRecipe> = emptyMap(),
    onBack: () -> Unit,
    onStartFreePlay: (TrackId, Int) -> Unit,
    onOpenMapsDlc: () -> Unit = {}
) {
    BackHandler(onBack = onBack)
    val allTracks = TrackId.careerTracks
    val firstUnlocked = remember(profile.unlockedTrackIds, loadedPackMapIds) {
        allTracks.firstOrNull { profile.isTrackUnlocked(it) && it.isDataInstalled(loadedPackMapIds) }
            ?: TrackId.HIGHLAND
    }
    var selectedTrack by remember(firstUnlocked) { mutableStateOf(firstUnlocked) }
    var selectedLaps by remember(selectedTrack) { mutableIntStateOf(selectedTrack.laps.coerceIn(1, 3)) }

    val selectedInstalled = selectedTrack.isDataInstalled(loadedPackMapIds)
    val selectedUnlocked = profile.isTrackUnlocked(selectedTrack)
    val trackDef = remember(selectedTrack, mapRecipesById, selectedInstalled) {
        if (selectedInstalled) TrackGenerator.getTrack(selectedTrack, mapRecipesById) else null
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TarmacDeep.copy(alpha = 0.89f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ScreenTopHeader(
                title = "Free Play",
                credits = profile.credits,
                onBack = onBack,
                backTestTag = "free_play_back_button"
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Track list (unlocked tracks selectable; locked tracks dimmed with unlock cost)
                LazyColumn(
                    modifier = Modifier
                        .weight(0.45f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(allTracks, key = { it.id }) { trackId ->
                        val installed = trackId.isDataInstalled(loadedPackMapIds)
                        val unlocked = profile.isTrackUnlocked(trackId)
                        val isSelected = trackId == selectedTrack
                        val rowShape = rememberSlantShape(6.dp)
                        val km = remember(trackId, mapRecipesById, installed) {
                            if (installed) TrackGenerator.getTrack(trackId, mapRecipesById).totalLength / 1000f else 12f
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (unlocked && installed) 1f else 0.72f)
                                .clip(rowShape)
                                .background(
                                    if (isSelected) FlameOrange.copy(alpha = 0.16f) else TarmacSurfaceHigh.copy(alpha = 0.82f)
                                )
                                .border(
                                    1.dp,
                                    if (isSelected) FlameOrange else TarmacBorder,
                                    rowShape
                                )
                                .clickable { selectedTrack = trackId }
                                .testTag("free_play_track_${trackId.id}")
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = trackId.displayName.uppercase(),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (isSelected) FlameOrange else AsphaltWhite,
                                    maxLines = 1
                                )
                                Text(
                                    text = "${trackId.defaultBiome.displayName}  |  ${trackId.surfaceSummary}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SlateMuted,
                                    maxLines = 1
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            when {
                                !installed -> Text(
                                    text = "DLC",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = FlameOrange
                                )
                                unlocked -> Text(
                                    text = String.format("%.1f km", km),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberGold
                                )
                                else -> Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = "Locked track",
                                        tint = AmberGold,
                                        modifier = Modifier.height(14.dp)
                                    )
                                    Text(
                                        text = "${trackId.unlockCost} CR",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AmberGold
                                    )
                                }
                            }
                        }
                    }
                }

                // Selected track preview & lap selector
                TarmacPanel(
                    modifier = Modifier
                        .weight(0.55f)
                        .fillMaxHeight(),
                    cut = 12.dp,
                    borderColor = FlameOrange.copy(alpha = 0.55f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = selectedTrack.displayName.uppercase(),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = AsphaltWhite,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = selectedTrack.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SlateMuted,
                                        maxLines = 2
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TrackInfoTag(text = selectedTrack.defaultBiome.displayName.uppercase())
                                TrackInfoTag(text = selectedTrack.weather.displayName.uppercase())
                                TrackInfoTag(text = String.format("%.1f KM", lengthKm), accent = true)
                                TrackInfoTag(text = selectedTrack.surfaceSummary.uppercase())
                            }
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
                                    trackColor = AsphaltWhite.copy(alpha = 0.9f),
                                    accentStartColor = FlameOrange
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = String.format("ELEVATION (+%.1fm rise)", elevationRise),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateMuted
                                )
                                ElevationSparklineCanvas(
                                    elevations = elevations,
                                    lineColor = RacingGreen,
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
                                    Text(
                                        text = "Install ${selectedTrack.dlcPackId ?: "map"} in Settings > Assets to preview and race.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = FlameOrange
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "LAPS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateMuted,
                                    modifier = Modifier.padding(end = 4.dp)
                                )
                                listOf(1, 2, 3).forEach { lapOpt ->
                                    val shape = rememberSlantShape(5.dp)
                                    val isChosen = selectedLaps == lapOpt
                                    Box(
                                        modifier = Modifier
                                            .height(48.dp)
                                            .width(48.dp)
                                            .testTag("free_play_laps_$lapOpt")
                                            .clickable { selectedLaps = lapOpt },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(34.dp)
                                                .clip(shape)
                                                .background(if (isChosen) FlameOrange else TarmacSurfaceHigh)
                                                .border(1.dp, if (isChosen) FlameOrange else TarmacBorder, shape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "$lapOpt",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (isChosen) TarmacDeep else AsphaltWhite
                                            )
                                        }
                                    }
                                }
                            }

                            StatRow(
                                label = "Best Lap",
                                value = formatRaceTimeMs(profile.bestLapMsByTrack[selectedTrack.id])
                            )
                        }

                        Spacer(Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Free Play records best laps without Career payout",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(12.dp))
                            if (!selectedInstalled) {
                                com.example.ui.components.TarmacSecondaryButton(
                                    text = "Download DLC",
                                    onClick = onOpenMapsDlc,
                                    testTag = "free_play_download_dlc_button"
                                )
                            } else {
                                TarmacPrimaryButton(
                                    text = if (selectedUnlocked) "Start Race" else "Unlock in Career",
                                    onClick = { onStartFreePlay(selectedTrack, selectedLaps) },
                                    enabled = selectedUnlocked,
                                    icon = Icons.Default.PlayArrow,
                                    testTag = "free_play_start_button"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
