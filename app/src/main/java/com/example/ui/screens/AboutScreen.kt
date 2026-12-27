package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.game.model.PlayerProfile
import com.example.ui.components.ScreenTopHeader
import com.example.ui.components.StatRow
import com.example.ui.components.TarmacPanel
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacBorder
import com.example.ui.theme.TarmacDeep
import com.example.ui.theme.TarmacSurfaceHigh

@Composable
fun AboutScreen(
    profile: PlayerProfile,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TarmacDeep.copy(alpha = 0.87f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ScreenTopHeader(
                title = stringResource(R.string.about_title),
                credits = profile.credits,
                badgeText = "V${BuildConfig.VERSION_NAME}",
                badgeColor = AmberGold,
                onBack = onBack,
                backTestTag = "about_back_button"
            )

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Left Panel: Real Build Info & Project Summary
                TarmacPanel(
                    modifier = Modifier
                        .weight(1.1f)
                        .fillMaxHeight(),
                    cut = 10.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(34.dp)
                                    .background(FlameOrange)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "TARMAC ZERO",
                                    style = MaterialTheme.typography.headlineMedium.copy(fontStyle = FontStyle.Italic),
                                    color = AsphaltWhite
                                )
                                Text(
                                    text = "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberGold
                                )
                            }
                        }

                        Text(
                            text = "3D low-poly arcade racing game with Bluetooth controller support, local Wi-Fi LAN multiplayer, career circuits, and an upgrade garage.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AsphaltWhite.copy(alpha = 0.9f)
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(TarmacBorder)
                        )

                        Text(
                            text = "BUILT WITH",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            StatRow(label = "Graphics", value = "OpenGL ES 3.0")
                            StatRow(label = "UI", value = "Jetpack Compose")
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            StatRow(label = "Language", value = "Kotlin")
                            StatRow(label = "Storage", value = "AndroidX DataStore")
                        }
                    }
                }

                // Right Panel: Placeholder slots awaiting real studio/contact copy
                TarmacPanel(
                    modifier = Modifier
                        .weight(0.9f)
                        .fillMaxHeight(),
                    cut = 10.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "TEAM & CONTACT",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )

                        AboutInfoSlot(label = "Studio / Creator", value = "[REAL DATA]")
                        AboutInfoSlot(label = "Contact Email", value = "[REAL DATA]")
                        AboutInfoSlot(label = "Website / Source", value = "[REAL DATA]")

                        Spacer(Modifier.height(4.dp))

                        Text(
                            text = "Replace placeholders above once official studio and support details are ready.",
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutInfoSlot(
    label: String,
    value: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(TarmacSurfaceHigh.copy(alpha = 0.6f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = AsphaltWhite
        )
    }
}
