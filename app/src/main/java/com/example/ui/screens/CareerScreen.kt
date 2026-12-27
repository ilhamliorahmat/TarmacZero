package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.game.model.PlayerProfile
import com.example.game.model.TrackId
import com.example.game.model.formatRaceTimeMs
import com.example.game.track.TrackGenerator
import com.example.ui.components.ScreenTopHeader
import com.example.ui.components.StatRow
import com.example.ui.components.TarmacPanel
import com.example.ui.components.TarmacPrimaryButton
import com.example.ui.components.TarmacSecondaryButton
import com.example.ui.components.TrackSilhouetteCanvas
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.RacingGreen
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacDeep

@Composable
fun CareerScreen(
    profile: PlayerProfile,
    onBack: () -> Unit,
    onStartTrack: (TrackId) -> Unit,
    onUnlockTrack: (TrackId) -> Unit
) {
    BackHandler(onBack = onBack)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TarmacDeep.copy(alpha = 0.86f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ScreenTopHeader(
                title = "Career Circuits",
                credits = profile.credits,
                onBack = onBack,
                backTestTag = "career_back_button"
            )

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                TrackId.entries.forEach { trackId ->
                    val trackDef = remember(trackId) { TrackGenerator.getTrack(trackId) }
                    val unlocked = profile.isTrackUnlocked(trackId)
                    val bestPlace = profile.bestPlaceByTrack[trackId.id]
                    val bestLap = profile.bestLapMsByTrack[trackId.id]
                    val canAfford = profile.credits >= trackId.unlockCost

                    TarmacPanel(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                        borderColor = if (unlocked) FlameOrange.copy(alpha = 0.55f) else SlateMuted.copy(alpha = 0.35f)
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
                                    Text(
                                        text = trackId.displayName.uppercase(),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = AsphaltWhite
                                    )
                                    if (!unlocked) {
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = "Locked",
                                            tint = AmberGold
                                        )
                                    } else if (bestPlace != null) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Default.EmojiEvents,
                                                contentDescription = "Best finish",
                                                tint = if (bestPlace == 1) AmberGold else RacingGreen
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = "P$bestPlace",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (bestPlace == 1) AmberGold else RacingGreen
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = trackId.subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SlateMuted
                                )
                            }

                            TrackSilhouetteCanvas(
                                points = trackDef.minimapPoints,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .padding(vertical = 10.dp),
                                trackColor = if (unlocked) AsphaltWhite.copy(alpha = 0.85f) else SlateMuted.copy(alpha = 0.4f)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                StatRow(label = "Laps", value = "${trackId.laps}")
                                StatRow(label = "Best Lap", value = formatRaceTimeMs(bestLap))
                                StatRow(label = "1st Prize", value = "${trackId.rewardFirst} CR", valueColor = AmberGold)
                            }

                            Spacer(Modifier.height(12.dp))

                            if (unlocked) {
                                TarmacPrimaryButton(
                                    text = "Race Circuit",
                                    onClick = { onStartTrack(trackId) },
                                    icon = Icons.Default.PlayArrow,
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "career_race_${trackId.id}"
                                )
                            } else {
                                TarmacSecondaryButton(
                                    text = if (canAfford) "Unlock (${trackId.unlockCost} CR)" else "Need ${trackId.unlockCost} CR",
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
