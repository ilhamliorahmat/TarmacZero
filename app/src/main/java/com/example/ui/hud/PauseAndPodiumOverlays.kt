package com.example.ui.hud

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.model.RaceHudSnapshot
import com.example.game.model.formatRaceTimeMs
import com.example.ui.components.TarmacPanel
import com.example.ui.components.TarmacPrimaryButton
import com.example.ui.components.TarmacSecondaryButton
import com.example.ui.components.rememberSlantShape
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacDeep
import com.example.ui.theme.TarmacSurfaceHigh

@Composable
fun PauseMenuOverlay(
    isLanRace: Boolean,
    onResume: () -> Unit,
    onRestart: () -> Unit,
    onExitToMenu: () -> Unit
) {
    BackHandler(onBack = onResume)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TarmacDeep.copy(alpha = 0.68f)),
        contentAlignment = Alignment.Center
    ) {
        TarmacPanel(modifier = Modifier.width(340.dp), cut = 12.dp) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(FlameOrange)
                )
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "PAUSED",
                        style = MaterialTheme.typography.headlineLarge.copy(fontStyle = FontStyle.Italic),
                        color = AsphaltWhite
                    )
                    if (isLanRace) {
                        Text(
                            text = "LAN race continues in real time for other players.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateMuted
                        )
                    }
                    TarmacPrimaryButton(
                        text = "Resume",
                        onClick = onResume,
                        icon = Icons.Default.PlayArrow,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "pause_resume_button"
                    )
                    if (!isLanRace) {
                        TarmacSecondaryButton(
                            text = "Restart Race",
                            onClick = onRestart,
                            icon = Icons.Default.Refresh,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "pause_restart_button"
                        )
                    }
                    TarmacSecondaryButton(
                        text = "Main Menu",
                        onClick = onExitToMenu,
                        icon = Icons.Default.Home,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "pause_menu_button"
                    )
                }
            }
        }
    }
}

@Composable
fun PodiumScreenOverlay(
    hud: RaceHudSnapshot,
    onRaceAgain: () -> Unit,
    onExitToMenu: () -> Unit
) {
    BackHandler(onBack = onExitToMenu)
    val carBadgeShape = rememberSlantShape(6.dp)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TarmacDeep.copy(alpha = 0.78f)),
        contentAlignment = Alignment.Center
    ) {
        TarmacPanel(modifier = Modifier.width(532.dp), cut = 14.dp) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Checkered finish header stripe
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                ) {
                    val cellW = 14.dp.toPx()
                    val count = (size.width / cellW).toInt() + 1
                    for (i in 0 until count) {
                        drawRect(
                            color = if (i % 2 == 0) AsphaltWhite else TarmacDeep,
                            topLeft = Offset(i * cellW, 0f),
                            size = Size(cellW, size.height)
                        )
                    }
                }

                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = ImageVector.vectorResource(R.drawable.ic_trophy),
                                contentDescription = "Podium finish",
                                tint = if (hud.position == 1) AmberGold else FlameOrange,
                                modifier = Modifier.size(30.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "${hud.trackId.displayName.uppercase()}  |  ${hud.totalLaps} LAPS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateMuted
                                )
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        text = "FINISH ",
                                        style = MaterialTheme.typography.headlineLarge.copy(fontStyle = FontStyle.Italic),
                                        color = AsphaltWhite
                                    )
                                    Text(
                                        text = "P${hud.position}",
                                        style = MaterialTheme.typography.headlineLarge.copy(fontStyle = FontStyle.Italic),
                                        color = if (hud.position == 1) AmberGold else FlameOrange
                                    )
                                }
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("REWARD", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                            Text(
                                text = "+${hud.creditsEarned} CR",
                                style = MaterialTheme.typography.headlineSmall,
                                color = AmberGold
                            )
                        }
                    }

                    // Standings table
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        hud.results.forEach { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (entry.isLocalPlayer) FlameOrange.copy(alpha = 0.18f) else TarmacSurfaceHigh.copy(alpha = 0.65f)
                                    ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(40.dp)
                                        .background(if (entry.isLocalPlayer) FlameOrange else Color.Transparent)
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "P${entry.place}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (entry.place == 1) AmberGold else AsphaltWhite,
                                            modifier = Modifier.width(34.dp)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .width(18.dp)
                                                .height(9.dp)
                                                .clip(carBadgeShape)
                                                .background(Color(entry.bodyColorArgb))
                                                .border(1.dp, AsphaltWhite.copy(alpha = 0.6f), carBadgeShape)
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = entry.name + if (entry.isAi) " (AI)" else "",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = AsphaltWhite
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                        Text(
                                            text = formatRaceTimeMs(entry.bestLapMs),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = SlateMuted
                                        )
                                        Text(
                                            text = if (entry.finished) formatRaceTimeMs(entry.totalTimeMs) else "Racing",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = AsphaltWhite
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (!hud.isLanRace) {
                            TarmacPrimaryButton(
                                text = "Race Again",
                                onClick = onRaceAgain,
                                icon = Icons.Default.Refresh,
                                modifier = Modifier.weight(1f),
                                testTag = "podium_race_again_button"
                            )
                        }
                        TarmacSecondaryButton(
                            text = "Main Menu",
                            onClick = onExitToMenu,
                            icon = Icons.Default.Home,
                            modifier = Modifier.weight(1f),
                            testTag = "podium_menu_button"
                        )
                    }
                }
            }
        }
    }
}
