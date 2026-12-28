package com.example.ui.lobby

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.game.model.DiscoveredHost
import com.example.game.model.LanConnectionState
import com.example.game.model.LanRole
import com.example.game.model.LanUiState
import com.example.game.model.PlayerProfile
import com.example.game.model.TrackId
import com.example.game.net.LanSessionManager
import com.example.ui.components.ScreenTopHeader
import com.example.ui.components.TarmacPanel
import com.example.ui.components.TarmacPrimaryButton
import com.example.ui.components.TarmacSecondaryButton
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

@Composable
fun LanLobbyScreen(
    profile: PlayerProfile,
    lanState: LanUiState,
    onBack: () -> Unit,
    onHostLobby: (TrackId) -> Unit,
    onSelectTrack: (TrackId) -> Unit,
    onSetAiFill: (Boolean) -> Unit,
    onStartDiscovery: () -> Unit,
    onJoinDiscovered: (DiscoveredHost) -> Unit,
    onJoinManual: (ip: String, port: Int) -> Unit,
    onStartRace: () -> Unit,
    onLeaveLobby: () -> Unit,
    loadedPackMapIds: Set<String> = emptySet(),
    onOpenMapsDlc: () -> Unit = {}
) {
    BackHandler(onBack = onBack)

    var manualIp by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf(LanSessionManager.DEFAULT_PORT.toString()) }
    val carBadgeShape = rememberSlantShape(6.dp)

    val inLobby = lanState.state != LanConnectionState.IDLE &&
        lanState.state != LanConnectionState.ERROR &&
        lanState.state != LanConnectionState.DISCOVERING &&
        lanState.state != LanConnectionState.CONNECTING

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TarmacDeep.copy(alpha = 0.88f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ScreenTopHeader(
                title = "Wi-Fi / Hotspot LAN",
                credits = profile.credits,
                badgeText = when {
                    inLobby && lanState.role == LanRole.HOST -> "HOST ACTIVE"
                    inLobby -> "CONNECTED"
                    else -> null
                },
                badgeColor = if (inLobby) RacingGreen else AmberGold,
                onBack = {
                    onLeaveLobby()
                    onBack()
                },
                backTestTag = "lan_back_button"
            )

            Spacer(Modifier.height(12.dp))

            if (!inLobby) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Left: Host card (clean player copy, no protocol jargon)
                    TarmacPanel(
                        modifier = Modifier
                            .weight(0.95f)
                            .fillMaxHeight(),
                        cut = 10.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("HOST A RACE", style = MaterialTheme.typography.headlineSmall, color = AsphaltWhite)
                                Text(
                                    text = "Start a local lobby for up to 4 racers. Friends on the same Wi-Fi or hotspot can scan to join automatically or type your IP below.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SlateMuted
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(TarmacDeep.copy(alpha = 0.8f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height(50.dp)
                                            .background(AmberGold)
                                    )
                                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                        Text("LOCAL IPv4", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                                        Text(
                                            text = "${lanState.localIp}:${LanSessionManager.DEFAULT_PORT}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = AmberGold
                                        )
                                    }
                                }
                            }
                            TarmacPrimaryButton(
                                text = "Host Lobby",
                                onClick = { onHostLobby(TrackId.HIGHLAND) },
                                icon = ImageVector.vectorResource(R.drawable.ic_wifi),
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "lan_host_button"
                            )
                        }
                    }

                    // Right: Join Lobby Card
                    TarmacPanel(
                        modifier = Modifier
                            .weight(1.25f)
                            .fillMaxHeight(),
                        cut = 10.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("JOIN A RACE", style = MaterialTheme.typography.headlineSmall, color = AsphaltWhite)
                                TarmacSecondaryButton(
                                    text = if (lanState.state == LanConnectionState.DISCOVERING) "Rescan" else "Scan",
                                    onClick = onStartDiscovery,
                                    icon = Icons.Default.Refresh,
                                    testTag = "lan_scan_button"
                                )
                            }

                            if (lanState.state == LanConnectionState.CONNECTING) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = FlameOrange)
                                    Spacer(Modifier.width(10.dp))
                                    Text(lanState.statusMessage ?: "Connecting...", style = MaterialTheme.typography.bodyMedium, color = AmberGold)
                                }
                            }

                            if (lanState.errorMessage != null) {
                                Text(
                                    text = lanState.errorMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = DangerRed
                                )
                            }

                            if (lanState.discoveredHosts.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(TarmacSurfaceHigh.copy(alpha = 0.56f))
                                        .padding(12.dp)
                                ) {
                                    Text(
                                        text = if (lanState.state == LanConnectionState.DISCOVERING) {
                                            "Scanning local Wi-Fi for lobbies... If your hotspot blocks discovery, enter the host IPv4 below."
                                        } else {
                                            "Tap Scan to find nearby lobbies, or connect directly using the host IPv4 below."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SlateMuted
                                    )
                                }
                            } else {
                                lanState.discoveredHosts.forEachIndexed { idx, host ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(TarmacSurfaceHigh.copy(alpha = 0.72f))
                                            .border(1.dp, FlameOrange.copy(alpha = 0.55f))
                                            .testTag("lan_host_item_$idx")
                                            .clickable { onJoinDiscovered(host) }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(host.serviceName, style = MaterialTheme.typography.titleMedium, color = AsphaltWhite)
                                            Text("${host.hostIp}:${host.port}", style = MaterialTheme.typography.labelMedium, color = AmberGold)
                                        }
                                        Text("JOIN", style = MaterialTheme.typography.labelLarge, color = FlameOrange)
                                    }
                                }
                            }

                            Text("DIRECT IPv4 FALLBACK", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = manualIp,
                                    onValueChange = { manualIp = it },
                                    placeholder = { Text("192.168.43.1", color = SlateMuted) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("lan_manual_ip_input"),
                                    textStyle = MaterialTheme.typography.labelMedium,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = AsphaltWhite,
                                        unfocusedTextColor = AsphaltWhite,
                                        focusedBorderColor = FlameOrange,
                                        unfocusedBorderColor = TarmacBorder
                                    )
                                )
                                OutlinedTextField(
                                    value = manualPort,
                                    onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) manualPort = it },
                                    singleLine = true,
                                    modifier = Modifier
                                        .width(96.dp)
                                        .testTag("lan_manual_port_input"),
                                    textStyle = MaterialTheme.typography.labelMedium,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = AsphaltWhite,
                                        unfocusedTextColor = AsphaltWhite,
                                        focusedBorderColor = FlameOrange,
                                        unfocusedBorderColor = TarmacBorder
                                    )
                                )
                                TarmacPrimaryButton(
                                    text = "Join",
                                    onClick = {
                                        val port = manualPort.toIntOrNull() ?: LanSessionManager.DEFAULT_PORT
                                        onJoinManual(manualIp, port)
                                    },
                                    enabled = manualIp.isNotBlank(),
                                    testTag = "lan_manual_connect_button"
                                )
                            }
                        }
                    }
                }
            } else {
                // Active Host or Client Lobby view with fixed active track highlight & P1-P4 Starting Grid
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    TarmacPanel(
                        modifier = Modifier
                            .weight(0.95f)
                            .fillMaxHeight(),
                        cut = 10.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = if (lanState.role == LanRole.HOST) "LOBBY SETTINGS (HOST)" else "LOBBY INFO (CLIENT)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateMuted
                                )
                                if (lanState.role == LanRole.HOST) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(TarmacDeep.copy(alpha = 0.8f))
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(3.dp)
                                                .height(42.dp)
                                                .background(AmberGold)
                                        )
                                        Text(
                                            text = "Share IP: ${lanState.localIp}:${lanState.port}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = AmberGold,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                                        )
                                    }
                                }
                                Text("CIRCUIT", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    TrackId.careerTracks.forEach { t ->
                                        val installed = t.isDataInstalled(loadedPackMapIds)
                                        val isSelected = lanState.selectedTrack == t
                                        TarmacSecondaryButton(
                                            text = if (installed) t.displayName else "${t.displayName} (DLC)",
                                            onClick = {
                                                if (installed) onSelectTrack(t) else onOpenMapsDlc()
                                            },
                                            enabled = lanState.role == LanRole.HOST || !installed,
                                            selected = isSelected,
                                            testTag = "lan_track_${t.id}"
                                        )
                                    }
                                }
                                Text(
                                    text = "Selected: ${lanState.selectedTrack.displayName}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = RacingGreen
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Fill empty slots with AI", style = MaterialTheme.typography.bodyMedium, color = AsphaltWhite)
                                    Switch(
                                        checked = lanState.aiFillEnabled,
                                        enabled = lanState.role == LanRole.HOST,
                                        onCheckedChange = onSetAiFill,
                                        colors = SwitchDefaults.colors(checkedTrackColor = FlameOrange),
                                        modifier = Modifier.testTag("lan_ai_fill_switch")
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                TarmacSecondaryButton(
                                    text = "Leave",
                                    onClick = onLeaveLobby,
                                    modifier = Modifier.weight(1f),
                                    testTag = "lan_leave_button"
                                )
                                if (lanState.role == LanRole.HOST) {
                                    TarmacPrimaryButton(
                                        text = "Start Race",
                                        onClick = onStartRace,
                                        icon = Icons.Default.PlayArrow,
                                        modifier = Modifier.weight(1.3f),
                                        testTag = "lan_start_race_button"
                                    )
                                }
                            }
                        }
                    }

                    // Right: P1 to P4 Starting Grid slots
                    TarmacPanel(
                        modifier = Modifier
                            .weight(1.15f)
                            .fillMaxHeight(),
                        cut = 10.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Text(
                                text = "STARTING GRID (${lanState.players.size}/4)",
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateMuted
                            )
                            for (slotIdx in 0 until 4) {
                                val p = lanState.players.getOrNull(slotIdx)
                                if (p != null) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(TarmacSurfaceHigh.copy(alpha = 0.72f)),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(4.dp)
                                                .height(44.dp)
                                                .background(Color(p.bodyColorArgb))
                                        )
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = "P${slotIdx + 1}",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = SlateMuted,
                                                    modifier = Modifier.width(28.dp)
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .width(24.dp)
                                                        .height(10.dp)
                                                        .clip(carBadgeShape)
                                                        .background(Color(p.bodyColorArgb))
                                                        .border(1.dp, Color(p.accentColorArgb), carBadgeShape)
                                                )
                                                Spacer(Modifier.width(10.dp))
                                                Text(
                                                    text = p.name,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = AsphaltWhite
                                                )
                                            }
                                            Text(
                                                text = when {
                                                    p.isHost -> "HOST"
                                                    p.isAi -> "AI"
                                                    p.connected -> "READY"
                                                    else -> "DROPPED"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = when {
                                                    p.isHost -> AmberGold
                                                    p.isAi -> SlateMuted
                                                    p.connected -> RacingGreen
                                                    else -> DangerRed
                                                }
                                            )
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(TarmacDeep.copy(alpha = 0.48f))
                                            .border(1.dp, TarmacBorder.copy(alpha = 0.55f))
                                            .padding(horizontal = 12.dp, vertical = 11.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "P${slotIdx + 1}",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = SlateMuted.copy(alpha = 0.55f),
                                                modifier = Modifier.width(28.dp)
                                            )
                                            Text(
                                                text = "Waiting for driver...",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = SlateMuted.copy(alpha = 0.7f)
                                            )
                                        }
                                        Text(
                                            text = "OPEN",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SlateMuted.copy(alpha = 0.6f)
                                        )
                                    }
                                }
                            }
                            if (lanState.role == LanRole.CLIENT) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Waiting for host to launch the race...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SlateMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
