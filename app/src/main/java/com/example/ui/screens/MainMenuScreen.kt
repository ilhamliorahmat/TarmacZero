package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.game.model.InputMode
import com.example.game.model.PlayerProfile
import com.example.game.model.TrackId
import com.example.ui.components.TarmacPrimaryButton
import com.example.ui.components.TarmacSecondaryButton
import com.example.ui.components.leftBladeShape
import com.example.ui.components.rememberSlantShape
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.GlassDarkStrong
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacBorder
import com.example.ui.theme.TarmacDeep

@Composable
fun MainMenuScreen(
    profile: PlayerProfile,
    inputMode: InputMode,
    gamepadName: String?,
    onQuickRace: () -> Unit,
    onOpenFreePlay: () -> Unit,
    onOpenCareer: () -> Unit,
    onOpenLan: () -> Unit,
    onOpenGarage: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onExitClick: () -> Unit,
    hasAssetUpdates: Boolean = false
) {
    val slashOuterShape = remember { leftBladeShape(topRatio = 1f, bottomRatio = 0.84f) }
    val bladeInnerShape = remember { leftBladeShape(topRatio = 0.986f, bottomRatio = 0.826f) }
    val slant = rememberSlantShape(8.dp)

    Box(modifier = Modifier.fillMaxSize()) {
        // Asymmetric diagonal FlameOrange slash + dark tarmac telemetry blade on left
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.54f)
                .clip(slashOuterShape)
                .background(FlameOrange)
        )
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.54f)
                .clip(bladeInnerShape)
                .background(TarmacDeep.copy(alpha = 0.91f))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = 26.dp, end = 54.dp, top = 12.dp, bottom = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Column(
                modifier = Modifier
                    .width(316.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = AsphaltWhite)) {
                            append("Tarmac")
                        }
                        withStyle(SpanStyle(color = FlameOrange)) {
                            append("Zero")
                        }
                    },
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = 36.sp,
                        lineHeight = 40.sp,
                        letterSpacing = 0.5.sp,
                        fontStyle = FontStyle.Italic
                    ),
                    maxLines = 1,
                    softWrap = false
                )

                Spacer(Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TarmacPrimaryButton(
                        text = "Quick Race",
                        onClick = onQuickRace,
                        icon = Icons.Default.PlayArrow,
                        modifier = Modifier.weight(1.15f),
                        testTag = "menu_quick_race_button"
                    )
                    TarmacSecondaryButton(
                        text = "Free Play",
                        onClick = onOpenFreePlay,
                        icon = Icons.Default.PlayArrow,
                        horizontalPadding = 10.dp,
                        modifier = Modifier.weight(1f),
                        testTag = "menu_free_play_button"
                    )
                }
                Text(
                    text = "${TrackId.HIGHLAND.displayName.uppercase()}  |  ${TrackId.HIGHLAND.defaultBiome.displayName.uppercase()}  |  12 KM",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberGold,
                    modifier = Modifier.padding(start = 6.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TarmacSecondaryButton(
                        text = "Career",
                        onClick = onOpenCareer,
                        icon = ImageVector.vectorResource(R.drawable.ic_trophy),
                        horizontalPadding = 10.dp,
                        modifier = Modifier.weight(1f),
                        testTag = "menu_career_button"
                    )
                    TarmacSecondaryButton(
                        text = "LAN",
                        onClick = onOpenLan,
                        icon = ImageVector.vectorResource(R.drawable.ic_wifi),
                        horizontalPadding = 10.dp,
                        modifier = Modifier.weight(1f),
                        testTag = "menu_lan_button"
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TarmacSecondaryButton(
                        text = "Garage",
                        onClick = onOpenGarage,
                        icon = Icons.Default.Build,
                        horizontalPadding = 10.dp,
                        modifier = Modifier.weight(1f),
                        testTag = "menu_garage_button"
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        TarmacSecondaryButton(
                            text = "Settings",
                            onClick = onOpenSettings,
                            icon = Icons.Default.Settings,
                            horizontalPadding = 10.dp,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "menu_settings_button"
                        )
                        if (hasAssetUpdates) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 6.dp, end = 6.dp)
                                    .size(8.dp)
                                    .background(FlameOrange, shape = androidx.compose.foundation.shape.CircleShape)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TarmacSecondaryButton(
                        text = "About Us",
                        onClick = onOpenAbout,
                        icon = Icons.Default.Info,
                        horizontalPadding = 10.dp,
                        modifier = Modifier.weight(1f),
                        testTag = "menu_about_button"
                    )
                    TarmacSecondaryButton(
                        text = "Exit",
                        onClick = onExitClick,
                        icon = ImageVector.vectorResource(R.drawable.ic_exit),
                        destructive = true,
                        horizontalPadding = 10.dp,
                        modifier = Modifier.weight(1f),
                        testTag = "menu_exit_button"
                    )
                }
            }
        }

        // Top-right slanted status strip leaving open sunlit 3D circuit below
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(top = 16.dp, end = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(slant)
                    .background(GlassDarkStrong)
                    .border(1.dp, TarmacBorder, slant)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = ImageVector.vectorResource(
                        if (inputMode == InputMode.GAMEPAD) R.drawable.ic_gamepad else R.drawable.ic_touch
                    ),
                    contentDescription = "Active input mode",
                    tint = FlameOrange,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = when (inputMode) {
                        InputMode.GAMEPAD -> gamepadName ?: "Gamepad"
                        InputMode.SENSOR -> "Sensor"
                        InputMode.TOUCH -> "Touch"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = AsphaltWhite
                )
                Text(
                    text = profile.driverName.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }

            Box(
                modifier = Modifier
                    .clip(slant)
                    .background(GlassDarkStrong)
                    .border(1.dp, TarmacBorder, slant)
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    text = "${profile.credits} CR",
                    style = MaterialTheme.typography.labelMedium,
                    color = AmberGold
                )
            }
        }

        // Bottom-right subtle featured circuit tag
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(bottom = 18.dp, end = 22.dp)
                .background(GlassDarkStrong),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(38.dp)
                    .background(FlameOrange)
            )
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                Text(
                    text = "FEATURED CIRCUIT",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
                Text(
                    text = TrackId.HIGHLAND.displayName.uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    color = AsphaltWhite
                )
            }
        }
    }
}
