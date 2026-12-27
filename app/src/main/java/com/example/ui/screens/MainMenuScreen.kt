package com.example.ui.screens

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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.game.model.InputMode
import com.example.game.model.PlayerProfile
import com.example.game.model.TrackId
import com.example.ui.components.TarmacPanel
import com.example.ui.components.TarmacPrimaryButton
import com.example.ui.components.TarmacSecondaryButton
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacDeep

@Composable
fun MainMenuScreen(
    profile: PlayerProfile,
    inputMode: InputMode,
    gamepadName: String?,
    onQuickRace: () -> Unit,
    onOpenCareer: () -> Unit,
    onOpenLan: () -> Unit,
    onOpenGarage: () -> Unit
) {
    // Subtle left scrim over the live 3D orbital track view for crisp readability
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        TarmacDeep.copy(alpha = 0.86f),
                        TarmacDeep.copy(alpha = 0.40f),
                        Color.Transparent
                    )
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 18.dp)
    ) {
        // Top status bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TarmacPanel {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (inputMode == InputMode.GAMEPAD) Icons.Default.Gamepad else Icons.Default.TouchApp,
                        contentDescription = "Active input mode",
                        tint = FlameOrange
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (inputMode == InputMode.GAMEPAD) {
                            gamepadName ?: "Gamepad Ready"
                        } else {
                            "Touch Controls"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = AsphaltWhite
                    )
                }
            }
            TarmacPanel {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = profile.driverName.uppercase(),
                        style = MaterialTheme.typography.labelLarge,
                        color = AsphaltWhite
                    )
                    Text(
                        text = "${profile.credits} CR",
                        style = MaterialTheme.typography.labelMedium,
                        color = AmberGold
                    )
                }
            }
        }

        // Left-aligned motorsport title and action cluster
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(300.dp)
                .padding(top = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "TARMAC",
                        style = MaterialTheme.typography.displayLarge,
                        color = AsphaltWhite
                    )
                    Text(
                        text = "ZERO",
                        style = MaterialTheme.typography.displayLarge,
                        color = FlameOrange
                    )
                }
                Text(
                    text = "PROCEDURAL 3D ASPHALT RACING",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }

            Spacer(Modifier.height(6.dp))

            TarmacPrimaryButton(
                text = "Quick Race: ${TrackId.SUNLINE_OVAL.displayName}",
                onClick = onQuickRace,
                icon = Icons.Default.PlayArrow,
                modifier = Modifier.fillMaxWidth(),
                testTag = "menu_quick_race_button"
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TarmacSecondaryButton(
                    text = "Career",
                    onClick = onOpenCareer,
                    icon = Icons.Default.EmojiEvents,
                    modifier = Modifier.weight(1f),
                    testTag = "menu_career_button"
                )
                TarmacSecondaryButton(
                    text = "LAN",
                    onClick = onOpenLan,
                    icon = Icons.Default.Wifi,
                    modifier = Modifier.weight(1f),
                    testTag = "menu_lan_button"
                )
            }

            TarmacSecondaryButton(
                text = "Garage & Upgrades",
                onClick = onOpenGarage,
                icon = Icons.Default.Build,
                modifier = Modifier.fillMaxWidth(),
                testTag = "menu_garage_button"
            )
        }
    }
}
