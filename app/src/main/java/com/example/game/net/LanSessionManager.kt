package com.example.game.net

import android.content.Context
import android.util.Log
import com.example.game.model.CarPalettes
import com.example.game.model.DiscoveredHost
import com.example.game.model.LanConnectionState
import com.example.game.model.LanRole
import com.example.game.model.LanUiState
import com.example.game.model.LobbyPlayer
import com.example.game.model.PlayerProfile
import com.example.game.model.TrackId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class LanSessionManager(
    context: Context,
    private val onRemoteState: (LanPacket.State) -> Unit,
    private val onRaceStart: (LanPacket.Start, List<LobbyPlayer>, myPlayerId: Int, isHost: Boolean) -> Unit,
    private val onPeerDisconnected: (playerId: Int) -> Unit,
    private val onHostLost: (String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _uiState = MutableStateFlow(LanUiState(localIp = resolveLocalIpv4()))
    val uiState: StateFlow<LanUiState> = _uiState.asStateFlow()

    private val nsd = NsdDiscoveryManager(context) { hosts ->
        _uiState.update { it.copy(discoveredHosts = hosts) }
    }

    private var socket: DatagramSocket? = null
    private var receiveJob: Job? = null
    private var lobbyBroadcastJob: Job? = null
    private var stateSendJob: Job? = null
    private var joinRetryJob: Job? = null
    private var hostAddress: InetAddress? = null
    private var hostPort: Int = DEFAULT_PORT

    private val peersByPlayerId = ConcurrentHashMap<Int, PeerEndpoint>()
    private val latestStatesByPlayerId = ConcurrentHashMap<Int, LanPacket.State>()
    private val lastSeqByPlayerId = ConcurrentHashMap<Int, Int>()
    private val localSequence = AtomicInteger(0)
    private var nextClientId = 1
    @Volatile private var lastHostPacketMs: Long = 0L
    @Volatile private var stateSupplier: (() -> List<LanPacket.State>)? = null

    private data class PeerEndpoint(
        val address: InetAddress,
        val port: Int,
        var player: LobbyPlayer,
        @Volatile var lastSeenMs: Long
    )

    fun refreshLocalIp() {
        _uiState.update { it.copy(localIp = resolveLocalIpv4()) }
    }

    fun startHost(profile: PlayerProfile, trackId: TrackId, port: Int = DEFAULT_PORT) {
        leaveSession()
        scope.launch {
            try {
                val localIp = resolveLocalIpv4()
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                    soTimeout = 0
                }
                socket = sock
                hostPort = port
                nextClientId = 1
                peersByPlayerId.clear()
                latestStatesByPlayerId.clear()
                lastSeqByPlayerId.clear()

                val hostPlayer = LobbyPlayer(
                    playerId = 0,
                    slot = 0,
                    name = profile.driverName,
                    bodyColorArgb = profile.bodyColorArgb,
                    accentColorArgb = profile.accentColorArgb,
                    isHost = true,
                    isAi = false,
                    connected = true
                )

                _uiState.value = LanUiState(
                    role = LanRole.HOST,
                    state = LanConnectionState.IN_LOBBY,
                    localIp = localIp,
                    port = port,
                    selectedTrack = trackId,
                    aiFillEnabled = true,
                    myPlayerId = 0,
                    players = listOf(hostPlayer),
                    statusMessage = "Hosting on $localIp:$port"
                )

                nsd.registerHost(profile.driverName, port)
                startReceiveLoop(sock, isHost = true)
                startHostLobbyHeartbeat()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start host", e)
                _uiState.update {
                    it.copy(
                        role = LanRole.NONE,
                        state = LanConnectionState.ERROR,
                        errorMessage = "Could not open UDP port $port. Check Wi-Fi or leave any previous lobby."
                    )
                }
            }
        }
    }

    fun updateHostProfile(profile: PlayerProfile) {
        val current = _uiState.value
        if (current.role != LanRole.HOST) return
        val updated = current.players.map {
            if (it.playerId == 0) {
                it.copy(
                    name = profile.driverName,
                    bodyColorArgb = profile.bodyColorArgb,
                    accentColorArgb = profile.accentColorArgb
                )
            } else it
        }
        _uiState.update { it.copy(players = updated) }
        broadcastLobbyState()
    }

    fun selectHostTrack(trackId: TrackId) {
        if (_uiState.value.role != LanRole.HOST) return
        _uiState.update { it.copy(selectedTrack = trackId) }
        broadcastLobbyState()
    }

    fun setAiFill(enabled: Boolean) {
        if (_uiState.value.role != LanRole.HOST) return
        _uiState.update { it.copy(aiFillEnabled = enabled) }
        broadcastLobbyState()
    }

    fun startDiscovery() {
        if (_uiState.value.role == LanRole.HOST) return
        _uiState.update {
            it.copy(
                role = LanRole.CLIENT,
                state = LanConnectionState.DISCOVERING,
                localIp = resolveLocalIpv4(),
                errorMessage = null,
                statusMessage = "Scanning local Wi-Fi..."
            )
        }
        nsd.startDiscovery()
    }

    fun joinHost(hostIp: String, port: Int, profile: PlayerProfile) {
        val trimmedIp = hostIp.trim()
        if (trimmedIp.isEmpty() || port !in 1024..65535) {
            _uiState.update {
                it.copy(
                    state = LanConnectionState.ERROR,
                    errorMessage = "Enter a valid IPv4 address and port (1024 to 65535)."
                )
            }
            return
        }

        // Preserve discovered hosts while switching socket
        val savedHosts = _uiState.value.discoveredHosts
        stopSocketsAndJobsOnly()
        nsd.stopDiscovery()

        scope.launch {
            try {
                val targetAddr = InetAddress.getByName(trimmedIp)
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(0))
                }
                socket = sock
                hostAddress = targetAddr
                hostPort = port
                lastHostPacketMs = System.currentTimeMillis()
                latestStatesByPlayerId.clear()
                lastSeqByPlayerId.clear()

                _uiState.update {
                    it.copy(
                        role = LanRole.CLIENT,
                        state = LanConnectionState.CONNECTING,
                        port = port,
                        discoveredHosts = savedHosts,
                        errorMessage = null,
                        statusMessage = "Connecting to $trimmedIp:$port..."
                    )
                }

                startReceiveLoop(sock, isHost = false)
                val joinPacket = PacketCodec.encode(
                    LanPacket.Join(
                        name = profile.driverName,
                        bodyColorArgb = profile.bodyColorArgb,
                        accentColorArgb = profile.accentColorArgb
                    )
                )

                joinRetryJob = scope.launch {
                    repeat(6) { attempt ->
                        if (_uiState.value.state != LanConnectionState.CONNECTING) return@launch
                        sendRaw(joinPacket, targetAddr, port)
                        delay(450L + attempt * 100L)
                    }
                    if (_uiState.value.state == LanConnectionState.CONNECTING) {
                        _uiState.update {
                            it.copy(
                                state = LanConnectionState.ERROR,
                                errorMessage = "No response from $trimmedIp:$port. Confirm host lobby is open on the same Wi-Fi/hotspot."
                            )
                        }
                        stopSocketsAndJobsOnly()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Join failed", e)
                _uiState.update {
                    it.copy(
                        state = LanConnectionState.ERROR,
                        errorMessage = "Invalid host address: $trimmedIp"
                    )
                }
            }
        }
    }

    fun joinDiscoveredHost(host: DiscoveredHost, profile: PlayerProfile) {
        joinHost(host.hostIp, host.port, profile)
    }

    fun broadcastStartRace() {
        val current = _uiState.value
        if (current.role != LanRole.HOST || current.state != LanConnectionState.IN_LOBBY) return

        val finalPlayers = buildFinalGridPlayers(current.players, current.aiFillEnabled)
        val gridSlots = finalPlayers.map { it.playerId to it.slot }
        val startPacket = LanPacket.Start(
            trackId = current.selectedTrack.id,
            countdownMs = 3000,
            gridSlots = gridSlots
        )
        val lobbyPacket = LanPacket.LobbyState(
            trackId = current.selectedTrack.id,
            aiFillEnabled = current.aiFillEnabled,
            players = finalPlayers
        )

        _uiState.update {
            it.copy(
                state = LanConnectionState.IN_RACE,
                players = finalPlayers,
                statusMessage = "LAN Race Active"
            )
        }

        // Send lobby + start packet multiple times over UDP for reliability
        scope.launch {
            val lobbyBytes = PacketCodec.encode(lobbyPacket)
            val startBytes = PacketCodec.encode(startPacket)
            repeat(3) {
                for (peer in peersByPlayerId.values) {
                    sendRaw(lobbyBytes, peer.address, peer.port)
                    sendRaw(startBytes, peer.address, peer.port)
                }
                delay(40L)
            }
        }

        onRaceStart(startPacket, finalPlayers, 0, true)
    }

    fun attachRaceStateSupplier(supplier: () -> List<LanPacket.State>) {
        stateSupplier = supplier
        stateSendJob?.cancel()
        val sock = socket ?: return
        val isHost = _uiState.value.role == LanRole.HOST

        stateSendJob = scope.launch {
            while (isActive && !sock.isClosed && _uiState.value.state == LanConnectionState.IN_RACE) {
                val now = System.currentTimeMillis()
                val seq = localSequence.incrementAndGet()
                val myStates = supplier()

                if (isHost) {
                    // Record host + AI states and relay all peer states at ~25 Hz
                    val broadcastList = ArrayList<LanPacket.State>(4)
                    for (st in myStates) {
                        val stamped = st.copy(sequenceNum = seq)
                        latestStatesByPlayerId[st.playerId] = stamped
                        broadcastList.add(stamped)
                    }
                    for ((pid, peer) in peersByPlayerId) {
                        latestStatesByPlayerId[pid]?.let { broadcastList.add(it) }
                        if (now - peer.lastSeenMs > PEER_TIMEOUT_MS && peer.player.connected) {
                            peer.player = peer.player.copy(connected = false)
                            markLobbyPlayerDisconnected(pid)
                            onPeerDisconnected(pid)
                        }
                    }
                    for (st in broadcastList) {
                        val bytes = PacketCodec.encode(st)
                        for ((targetPid, peer) in peersByPlayerId) {
                            if (targetPid != st.playerId && peer.player.connected) {
                                sendRaw(bytes, peer.address, peer.port)
                            }
                        }
                    }
                } else {
                    val hAddr = hostAddress
                    val localSt = myStates.firstOrNull()
                    if (hAddr != null && localSt != null) {
                        val bytes = PacketCodec.encode(localSt.copy(sequenceNum = seq))
                        sendRaw(bytes, hAddr, hostPort)
                    }
                    if (now - lastHostPacketMs > PEER_TIMEOUT_MS) {
                        onHostLost("Lost connection to host.")
                        leaveSession()
                        break
                    }
                }

                delay(SYNC_INTERVAL_MS)
            }
        }
    }

    fun leaveSession() {
        val current = _uiState.value
        val sock = socket
        if (sock != null && !sock.isClosed) {
            val leaveBytes = PacketCodec.encode(LanPacket.Leave(current.myPlayerId))
            if (current.role == LanRole.HOST) {
                for (peer in peersByPlayerId.values) {
                    try {
                        sock.send(DatagramPacket(leaveBytes, leaveBytes.size, peer.address, peer.port))
                    } catch (_: Exception) {}
                }
            } else if (current.role == LanRole.CLIENT && hostAddress != null) {
                try {
                    sock.send(DatagramPacket(leaveBytes, leaveBytes.size, hostAddress, hostPort))
                } catch (_: Exception) {}
            }
        }

        nsd.releaseAll()
        stopSocketsAndJobsOnly()
        peersByPlayerId.clear()
        latestStatesByPlayerId.clear()
        lastSeqByPlayerId.clear()
        stateSupplier = null
        _uiState.value = LanUiState(localIp = resolveLocalIpv4())
    }

    fun release() {
        leaveSession()
    }

    private fun stopSocketsAndJobsOnly() {
        joinRetryJob?.cancel()
        joinRetryJob = null
        lobbyBroadcastJob?.cancel()
        lobbyBroadcastJob = null
        stateSendJob?.cancel()
        stateSendJob = null
        receiveJob?.cancel()
        receiveJob = null
        try {
            socket?.close()
        } catch (_: Exception) {}
        socket = null
    }

    private fun startReceiveLoop(sock: DatagramSocket, isHost: Boolean) {
        receiveJob?.cancel()
        receiveJob = scope.launch {
            val recvBuf = ByteArray(1024)
            while (isActive && !sock.isClosed) {
                try {
                    val dp = DatagramPacket(recvBuf, recvBuf.size)
                    sock.receive(dp)
                    val packet = PacketCodec.decode(dp.data, dp.length) ?: continue
                    val now = System.currentTimeMillis()
                    if (isHost) {
                        handleHostPacket(packet, dp.address, dp.port, now)
                    } else {
                        handleClientPacket(packet, now)
                    }
                } catch (_: SocketException) {
                    break
                } catch (e: Exception) {
                    Log.w(TAG, "UDP receive error", e)
                }
            }
        }
    }

    private fun handleHostPacket(packet: LanPacket, addr: InetAddress, port: Int, nowMs: Long) {
        when (packet) {
            is LanPacket.Join -> {
                if (_uiState.value.state != LanConnectionState.IN_LOBBY) {
                    val reject = PacketCodec.encode(LanPacket.JoinAck(false, 0, _uiState.value.selectedTrack.id, 1))
                    sendRaw(reject, addr, port)
                    return
                }
                // Check if re-join from same endpoint
                val existing = peersByPlayerId.values.firstOrNull { it.address == addr && it.port == port }
                if (existing != null) {
                    existing.lastSeenMs = nowMs
                    val ack = PacketCodec.encode(
                        LanPacket.JoinAck(true, existing.player.playerId, _uiState.value.selectedTrack.id, 0)
                    )
                    sendRaw(ack, addr, port)
                    return
                }
                val humanCount = 1 + peersByPlayerId.size
                if (humanCount >= 4) {
                    val reject = PacketCodec.encode(LanPacket.JoinAck(false, 0, _uiState.value.selectedTrack.id, 2))
                    sendRaw(reject, addr, port)
                    return
                }
                val newId = nextClientId++
                val slot = humanCount
                val lobbyPlayer = LobbyPlayer(
                    playerId = newId,
                    slot = slot,
                    name = packet.name,
                    bodyColorArgb = packet.bodyColorArgb,
                    accentColorArgb = packet.accentColorArgb,
                    isHost = false,
                    isAi = false,
                    connected = true
                )
                peersByPlayerId[newId] = PeerEndpoint(addr, port, lobbyPlayer, nowMs)

                val ack = PacketCodec.encode(
                    LanPacket.JoinAck(true, newId, _uiState.value.selectedTrack.id, 0)
                )
                sendRaw(ack, addr, port)
                syncHostPlayerList()
                broadcastLobbyState()
            }
            is LanPacket.State -> {
                val peer = peersByPlayerId[packet.playerId] ?: return
                if (peer.address != addr || peer.port != port) return
                peer.lastSeenMs = nowMs
                val lastSeq = lastSeqByPlayerId[packet.playerId] ?: -1
                if (!PacketCodec.isNewerSequence(packet.sequenceNum, lastSeq)) return
                lastSeqByPlayerId[packet.playerId] = packet.sequenceNum
                latestStatesByPlayerId[packet.playerId] = packet
                onRemoteState(packet)
            }
            is LanPacket.Leave -> {
                peersByPlayerId.remove(packet.playerId)
                latestStatesByPlayerId.remove(packet.playerId)
                syncHostPlayerList()
                broadcastLobbyState()
                onPeerDisconnected(packet.playerId)
            }
            else -> Unit
        }
    }

    private fun handleClientPacket(packet: LanPacket, nowMs: Long) {
        lastHostPacketMs = nowMs
        when (packet) {
            is LanPacket.JoinAck -> {
                if (!packet.accepted) {
                    val msg = when (packet.errorCode) {
                        1 -> "Race already started."
                        2 -> "Lobby is full (4/4 players)."
                        else -> "Join rejected by host."
                    }
                    _uiState.update {
                        it.copy(
                            state = LanConnectionState.ERROR,
                            errorMessage = msg
                        )
                    }
                    stopSocketsAndJobsOnly()
                    return
                }
                joinRetryJob?.cancel()
                _uiState.update {
                    it.copy(
                        state = LanConnectionState.IN_LOBBY,
                        myPlayerId = packet.assignedPlayerId,
                        selectedTrack = TrackId.fromId(packet.trackId),
                        errorMessage = null,
                        statusMessage = "Connected. Waiting for host to start..."
                    )
                }
            }
            is LanPacket.LobbyState -> {
                _uiState.update {
                    it.copy(
                        selectedTrack = TrackId.fromId(packet.trackId),
                        aiFillEnabled = packet.aiFillEnabled,
                        players = packet.players
                    )
                }
            }
            is LanPacket.Start -> {
                val current = _uiState.value
                if (current.state == LanConnectionState.IN_RACE) return
                _uiState.update {
                    it.copy(
                        state = LanConnectionState.IN_RACE,
                        selectedTrack = TrackId.fromId(packet.trackId),
                        statusMessage = "LAN Race Active"
                    )
                }
                onRaceStart(packet, current.players, current.myPlayerId, false)
            }
            is LanPacket.State -> {
                if (packet.playerId == _uiState.value.myPlayerId) return
                val lastSeq = lastSeqByPlayerId[packet.playerId] ?: -1
                if (!PacketCodec.isNewerSequence(packet.sequenceNum, lastSeq)) return
                lastSeqByPlayerId[packet.playerId] = packet.sequenceNum
                onRemoteState(packet)
            }
            is LanPacket.Leave -> {
                if (packet.playerId == 0) {
                    onHostLost("Host closed the lobby.")
                    leaveSession()
                } else {
                    onPeerDisconnected(packet.playerId)
                }
            }
            else -> Unit
        }
    }

    private fun startHostLobbyHeartbeat() {
        lobbyBroadcastJob?.cancel()
        lobbyBroadcastJob = scope.launch {
            while (isActive && _uiState.value.role == LanRole.HOST && _uiState.value.state == LanConnectionState.IN_LOBBY) {
                broadcastLobbyState()
                delay(500L)
            }
        }
    }

    private fun broadcastLobbyState() {
        val current = _uiState.value
        if (current.role != LanRole.HOST) return
        val bytes = PacketCodec.encode(
            LanPacket.LobbyState(
                trackId = current.selectedTrack.id,
                aiFillEnabled = current.aiFillEnabled,
                players = current.players
            )
        )
        for (peer in peersByPlayerId.values) {
            sendRaw(bytes, peer.address, peer.port)
        }
    }

    private fun syncHostPlayerList() {
        val host = _uiState.value.players.firstOrNull { it.isHost } ?: return
        val list = mutableListOf(host.copy(slot = 0))
        peersByPlayerId.values.sortedBy { it.player.playerId }.forEachIndexed { idx, peer ->
            val updated = peer.player.copy(slot = idx + 1)
            peer.player = updated
            list.add(updated)
        }
        _uiState.update { it.copy(players = list) }
    }

    private fun markLobbyPlayerDisconnected(playerId: Int) {
        _uiState.update { st ->
            st.copy(players = st.players.map { if (it.playerId == playerId) it.copy(connected = false) else it })
        }
    }

    private fun buildFinalGridPlayers(humans: List<LobbyPlayer>, aiFill: Boolean): List<LobbyPlayer> {
        val list = humans.mapIndexed { index, p -> p.copy(slot = index) }.toMutableList()
        if (aiFill) {
            var aiIdx = 0
            while (list.size < 4) {
                val aiColors = CarPalettes.aiColors[aiIdx % CarPalettes.aiColors.size]
                list.add(
                    LobbyPlayer(
                        playerId = 100 + aiIdx,
                        slot = list.size,
                        name = CarPalettes.aiNames[aiIdx % CarPalettes.aiNames.size],
                        bodyColorArgb = aiColors.first,
                        accentColorArgb = aiColors.second,
                        isHost = false,
                        isAi = true,
                        connected = true
                    )
                )
                aiIdx++
            }
        }
        return list
    }

    private fun sendRaw(bytes: ByteArray, addr: InetAddress, port: Int) {
        val sock = socket ?: return
        if (sock.isClosed) return
        try {
            sock.send(DatagramPacket(bytes, bytes.size, addr, port))
        } catch (_: Exception) {
            // Transient UDP drop is acceptable
        }
    }

    companion object {
        private const val TAG = "LanSessionManager"
        const val DEFAULT_PORT = 47777
        private const val SYNC_INTERVAL_MS = 40L // ~25 Hz
        private const val PEER_TIMEOUT_MS = 3000L

        fun resolveLocalIpv4(): String {
            return try {
                val interfaces = NetworkInterface.getNetworkInterfaces()?.toList() ?: return "0.0.0.0"
                val candidates = mutableListOf<Pair<Int, String>>()
                for (ni in interfaces) {
                    if (!ni.isUp || ni.isLoopback) continue
                    val priority = when {
                        ni.name.startsWith("wlan") -> 1
                        ni.name.startsWith("ap") || ni.name.startsWith("swlan") -> 2
                        ni.name.startsWith("eth") -> 3
                        else -> 4
                    }
                    for (addr in ni.inetAddresses) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            addr.hostAddress?.let { candidates.add(priority to it) }
                        }
                    }
                }
                candidates.minByOrNull { it.first }?.second ?: "0.0.0.0"
            } catch (_: Exception) {
                "0.0.0.0"
            }
        }
    }
}
