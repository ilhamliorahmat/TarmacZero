package com.example.ui.lobby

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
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
    onLeaveLobby: () -> Unit
) {
    BackHandler(onBack = onBack)

    var manualIp by remember { mutableStateOf("") }
    var manualPort by remember { mutableStateOf(LanSessionManager.DEFAULT_PORT.toString()) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TarmacDeep.copy(alpha = 0.88f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 14.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ScreenTopHeader(
                title = "Wi-Fi / Hotspot LAN",
                credits = profile.credits,
                onBack = {
                    onLeaveLobby()
                    onBack()
                },
                backTestTag = "lan_back_button"
            )

            Spacer(Modifier.height(10.dp))

            // Mode action strip when not yet inside a lobby
            if (lanState.state == LanConnectionState.IDLE || lanState.state == LanConnectionState.ERROR || lanState.state == LanConnectionState.DISCOVERING || lanState.state == LanConnectionState.CONNECTING) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Left: Host Lobby Card
                    TarmacPanel(
                        modifier = Modifier
                            .weight(0.95f)
                            .fillMaxHeight()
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
                                    text = "Starts an NSD lobby (_racepoc._udp.) on UDP port ${LanSessionManager.DEFAULT_PORT}. Players on the same Wi-Fi or hotspot can join automatically or by IP.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SlateMuted
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(TarmacSurfaceHigh, RoundedCornerShape(6.dp))
                                        .padding(12.dp)
                                ) {
                                    Column {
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
                                onClick = { onHostLobby(TrackId.SUNLINE_OVAL) },
                                icon = Icons.Default.Wifi,
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "lan_host_button"
                            )
                        }
                    }

                    // Right: Join Lobby Card (NSD Discovery + Manual IPv4 Fallback)
                    TarmacPanel(
                        modifier = Modifier
                            .weight(1.25f)
                            .fillMaxHeight()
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

                            // Discovered hosts list
                            if (lanState.discoveredHosts.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(TarmacSurfaceHigh.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                                        .padding(12.dp)
                                ) {
                                    Text(
                                        text = if (lanState.state == LanConnectionState.DISCOVERING) {
                                            "Scanning local Wi-Fi for hosts... If your hotspot blocks mDNS, enter the host IPv4 below."
                                        } else {
                                            "Tap Scan to discover nearby hosts, or connect directly with the host IPv4 below."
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
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(TarmacSurfaceHigh)
                                            .border(1.dp, FlameOrange.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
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

                            // Manual IPv4 + Port fallback
                            Text("MANUAL IPV4 FALLBACK", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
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
                // Active Host or Client Lobby view
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Left: Settings & Track Selector
                    TarmacPanel(
                        modifier = Modifier
                            .weight(0.95f)
                            .fillMaxHeight()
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
                                    style = MaterialTheme.typography.titleMedium,
                                    color = AsphaltWhite
                                )
                                if (lanState.role == LanRole.HOST) {
                                    Text(
                                        text = "Share IP: ${lanState.localIp}:${lanState.port}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AmberGold
                                    )
                                }
                                Text("CIRCUIT", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TrackId.entries.forEach { t ->
                                        val selected = lanState.selectedTrack == t
                                        TarmacSecondaryButton(
                                            text = t.displayName.substringBefore(" "),
                                            onClick = { onSelectTrack(t) },
                                            enabled = lanState.role == LanRole.HOST && !selected,
                                            modifier = Modifier.weight(1f),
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

                    // Right: Connected Drivers & Car Colors
                    TarmacPanel(
                        modifier = Modifier
                            .weight(1.15f)
                            .fillMaxHeight()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "DRIVERS (${lanState.players.size}/4)",
                                style = MaterialTheme.typography.titleMedium,
                                color = AsphaltWhite
                            )
                            lanState.players.forEach { p ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(TarmacSurfaceHigh, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(Color(p.bodyColorArgb))
                                                .border(3.dp, Color(p.accentColorArgb), CircleShape)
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
                                            p.connected -> RacingGreen
                                            else -> DangerRed
                                        }
                                    )
                                }
                            }
                            if (lanState.role == LanRole.CLIENT) {
                                Spacer(Modifier.height(6.dp))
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
