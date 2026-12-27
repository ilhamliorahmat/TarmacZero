package com.example.game.engine

import android.content.Context
import com.example.game.data.PlayerProgressRepository
import com.example.game.input.InputManager
import com.example.game.model.CarPalettes
import com.example.game.model.CarRenderState
import com.example.game.model.DiscoveredHost
import com.example.game.model.LanUiState
import com.example.game.model.LobbyPlayer
import com.example.game.model.MinimapCarDot
import com.example.game.model.PlayerProfile
import com.example.game.model.RaceHudSnapshot
import com.example.game.model.RacePhase
import com.example.game.model.RaceResultEntry
import com.example.game.model.RenderMode
import com.example.game.model.RenderSnapshot
import com.example.game.model.ScreenRoute
import com.example.game.model.TrackBiome
import com.example.game.model.TrackId
import com.example.game.model.UpgradeType
import com.example.game.net.LanPacket
import com.example.game.net.LanSessionManager
import com.example.game.physics.CarAiController
import com.example.game.physics.CarPhysicsState
import com.example.game.physics.VehiclePhysics
import com.example.game.physics.VehicleTuning
import com.example.game.track.TrackDefinition
import com.example.game.track.TrackGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

class GameEngine(context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val repository = PlayerProgressRepository(context.applicationContext)

    val inputManager = InputManager(onPauseToggle = { togglePause() })

    private val _screen = MutableStateFlow(ScreenRoute.MAIN_MENU)
    val screen: StateFlow<ScreenRoute> = _screen.asStateFlow()

    private val _profile = MutableStateFlow(PlayerProfile())
    val profile: StateFlow<PlayerProfile> = _profile.asStateFlow()

    private val _hud = MutableStateFlow(RaceHudSnapshot())
    val hud: StateFlow<RaceHudSnapshot> = _hud.asStateFlow()

    private val _racePhase = MutableStateFlow(RacePhase.IDLE)
    val racePhaseState: StateFlow<RacePhase> = _racePhase.asStateFlow()

    private val _garageYawDeg = MutableStateFlow(30f)
    @Volatile private var garageDragging = false
    @Volatile private var garageAutoYaw = 30f

    // Shared lock-free snapshot read by OpenGL ES 3.0 GLThread
    val renderSnapshotRef = AtomicReference(RenderSnapshot())

    val lanManager = LanSessionManager(
        context = context.applicationContext,
        onRemoteState = { state -> handleRemoteStatePacket(state) },
        onRaceStart = { startPacket, lobbyPlayers, myPlayerId, isHost ->
            scope.launch {
                startLanRace(startPacket, lobbyPlayers, myPlayerId, isHost)
            }
        },
        onPeerDisconnected = { pid -> handlePeerDisconnected(pid) },
        onHostLost = { reason ->
            scope.launch {
                _hud.update { it.copy(lanStatusBanner = reason) }
                if (_screen.value == ScreenRoute.RACING) {
                    exitToMenu()
                }
            }
        }
    )

    val lanState: StateFlow<LanUiState> = lanManager.uiState

    // Simulation state (accessed on simulation loop or synchronized via simLock)
    private val simLock = Any()
    private var activeTrack: TrackDefinition = TrackGenerator.getTrack(TrackId.SUNLINE_OVAL)
    private var activeBiome: TrackBiome = TrackId.SUNLINE_OVAL.defaultBiome
    private val activeCars = mutableListOf<CarPhysicsState>()
    private val aiControllers = mutableMapOf<Int, CarAiController>()
    private var localCarId: Int = 0
    private var isLanRace: Boolean = false
    private var isLanHost: Boolean = false
    private var racePhase: RacePhase = RacePhase.IDLE
    private var countdownRemainingSec: Double = 0.0
    private var totalRaceElapsedSec: Double = 0.0
    private var simAccumulatorSec: Double = 0.0
    private var hudAccumSec: Float = 0f
    private var creditsEarnedThisRace: Int = 0
    private var resultRecorded: Boolean = false
    private var menuTimeSec: Float = 0f

    init {
        inputManager.hasConnectedGamepad()
        scope.launch {
            repository.profileFlow.collect { p ->
                _profile.value = p
                inputManager.updateControlTuning(p.steeringSensitivity, p.gamepadDeadzone)
                if (_screen.value == ScreenRoute.LAN_LOBBY) {
                    lanManager.updateHostProfile(p)
                }
                synchronized(simLock) {
                    activeCars.firstOrNull { it.isLocalPlayer }?.let { local ->
                        local.name = p.driverName
                        local.bodyColorArgb = p.bodyColorArgb
                        local.accentColorArgb = p.accentColorArgb
                        local.tuning = VehicleTuning.fromUpgrades(p.upgrades)
                    }
                }
            }
        }
        setupMenuPreviewCars()
    }

    private fun setupMenuPreviewCars() {
        synchronized(simLock) {
            activeTrack = TrackGenerator.getTrack(TrackId.SUNLINE_OVAL)
            activeBiome = TrackId.SUNLINE_OVAL.defaultBiome
            activeCars.clear()
            aiControllers.clear()
            val p = _profile.value
            val playerCar = CarPhysicsState(
                id = 0,
                name = p.driverName,
                bodyColorArgb = p.bodyColorArgb,
                accentColorArgb = p.accentColorArgb,
                isLocalPlayer = true,
                isAi = false,
                isRemote = false,
                tuning = VehicleTuning.fromUpgrades(p.upgrades)
            )
            playerCar.resetOnGrid(activeTrack, 0)
            activeCars.add(playerCar)

            for (i in 0 until 3) {
                val (body, accent) = CarPalettes.aiColors[i]
                val ai = CarPhysicsState(
                    id = i + 1,
                    name = CarPalettes.aiNames[i],
                    bodyColorArgb = body,
                    accentColorArgb = accent,
                    isLocalPlayer = false,
                    isAi = true,
                    isRemote = false,
                    tuning = VehicleTuning.forAi(0.92f)
                )
                ai.resetOnGrid(activeTrack, i + 1)
                activeCars.add(ai)
            }
            localCarId = 0
            racePhase = RacePhase.IDLE
            _racePhase.value = racePhase
        }
        publishRenderSnapshot()
    }

    fun navigateTo(route: ScreenRoute) {
        if (route == ScreenRoute.LAN_LOBBY) {
            lanManager.refreshLocalIp()
        } else if (_screen.value == ScreenRoute.LAN_LOBBY && route != ScreenRoute.RACING) {
            lanManager.leaveSession()
        }
        _screen.value = route
        publishRenderSnapshot()
    }

    fun onGarageDrag(deltaX: Float) {
        garageDragging = true
        garageAutoYaw = (garageAutoYaw + deltaX * 0.45f) % 360f
        _garageYawDeg.value = garageAutoYaw
    }

    fun onGarageDragEnd() {
        garageDragging = false
    }

    fun startQuickRace() {
        val randomBiome = TrackBiome.entries.random()
        startSinglePlayerRace(TrackId.SUNLINE_OVAL, randomBiome)
    }

    fun startSinglePlayerRace(trackId: TrackId, biome: TrackBiome = trackId.defaultBiome) {
        lanManager.leaveSession()
        val p = _profile.value
        synchronized(simLock) {
            isLanRace = false
            isLanHost = false
            activeTrack = TrackGenerator.getTrack(trackId)
            activeBiome = biome
            activeCars.clear()
            aiControllers.clear()

            localCarId = 0
            val playerCar = CarPhysicsState(
                id = 0,
                name = p.driverName,
                bodyColorArgb = p.bodyColorArgb,
                accentColorArgb = p.accentColorArgb,
                isLocalPlayer = true,
                isAi = false,
                isRemote = false,
                tuning = VehicleTuning.fromUpgrades(p.upgrades)
            )
            playerCar.resetOnGrid(activeTrack, 0)
            activeCars.add(playerCar)

            val laneOffsets = listOf(-0.6f, 0.55f, -0.15f)
            for (i in 0 until 3) {
                val (body, accent) = CarPalettes.aiColors[i]
                val skill = when (trackId) {
                    TrackId.SUNLINE_OVAL -> 0.88f + i * 0.04f
                    TrackId.RIDGE_SWITCHBACK -> 0.86f + i * 0.045f
                }
                val ai = CarPhysicsState(
                    id = i + 1,
                    name = CarPalettes.aiNames[i],
                    bodyColorArgb = body,
                    accentColorArgb = accent,
                    isLocalPlayer = false,
                    isAi = true,
                    isRemote = false,
                    tuning = VehicleTuning.forAi(skill)
                )
                ai.resetOnGrid(activeTrack, i + 1)
                activeCars.add(ai)
                aiControllers[ai.id] = CarAiController(i, laneOffsets[i])
            }

            racePhase = RacePhase.COUNTDOWN
            _racePhase.value = racePhase
            countdownRemainingSec = 3.0
            totalRaceElapsedSec = 0.0
            simAccumulatorSec = 0.0
            hudAccumSec = 0f
            creditsEarnedThisRace = 0
            resultRecorded = false
        }
        inputManager.clearTouchControls()
        _screen.value = ScreenRoute.RACING
        publishHudSnapshot()
        publishRenderSnapshot()
    }

    private fun startLanRace(
        startPacket: LanPacket.Start,
        lobbyPlayers: List<LobbyPlayer>,
        myPlayerId: Int,
        isHost: Boolean
    ) {
        val trackId = TrackId.fromId(startPacket.trackId)
        val p = _profile.value
        val slotMap = startPacket.gridSlots.toMap()

        synchronized(simLock) {
            isLanRace = true
            isLanHost = isHost
            activeTrack = TrackGenerator.getTrack(trackId)
            activeBiome = trackId.defaultBiome
            activeCars.clear()
            aiControllers.clear()
            localCarId = myPlayerId

            lobbyPlayers.sortedBy { slotMap[it.playerId] ?: it.slot }.forEachIndexed { idx, lp ->
                val isLocal = lp.playerId == myPlayerId
                val isHostOwnedAi = lp.isAi && isHost
                val isRemote = !isLocal && !isHostOwnedAi
                val tuning = when {
                    isLocal -> VehicleTuning.fromUpgrades(p.upgrades)
                    lp.isAi -> VehicleTuning.forAi(0.89f + (idx % 3) * 0.035f)
                    else -> VehicleTuning.fromUpgrades(p.upgrades)
                }
                val car = CarPhysicsState(
                    id = lp.playerId,
                    name = lp.name,
                    bodyColorArgb = lp.bodyColorArgb,
                    accentColorArgb = lp.accentColorArgb,
                    isLocalPlayer = isLocal,
                    isAi = isHostOwnedAi,
                    isRemote = isRemote,
                    tuning = tuning
                )
                car.resetOnGrid(activeTrack, slotMap[lp.playerId] ?: idx)
                activeCars.add(car)
                if (isHostOwnedAi) {
                    aiControllers[car.id] = CarAiController(idx, if (idx % 2 == 0) -0.45f else 0.45f)
                }
            }

            racePhase = RacePhase.COUNTDOWN
            _racePhase.value = racePhase
            countdownRemainingSec = startPacket.countdownMs.toDouble().coerceIn(2000.0, 4000.0) / 1000.0
            totalRaceElapsedSec = 0.0
            simAccumulatorSec = 0.0
            hudAccumSec = 0f
            creditsEarnedThisRace = 0
            resultRecorded = false
        }

        lanManager.attachRaceStateSupplier { buildLocalLanStatePackets() }
        inputManager.clearTouchControls()
        _screen.value = ScreenRoute.RACING
        publishHudSnapshot()
        publishRenderSnapshot()
    }

    private fun buildLocalLanStatePackets(): List<LanPacket.State> {
        synchronized(simLock) {
            return activeCars.filter { it.isLocalPlayer || (it.isAi && isLanHost) }.map { car ->
                LanPacket.State(
                    playerId = car.id,
                    sequenceNum = 0,
                    x = car.x,
                    y = car.y,
                    z = car.z,
                    headingYaw = car.headingYaw,
                    speed = car.signedSpeed,
                    wheelSteer = car.wheelSteer,
                    lap = car.lap,
                    raceProgress = car.raceProgress,
                    finished = car.finished
                )
            }
        }
    }

    private fun handleRemoteStatePacket(st: LanPacket.State) {
        synchronized(simLock) {
            val car = activeCars.firstOrNull { it.id == st.playerId && it.isRemote } ?: return
            car.netTargetX = st.x
            car.netTargetY = st.y
            car.netTargetZ = st.z
            car.netTargetYaw = st.headingYaw
            car.netTargetSpeed = st.speed
            car.netTargetSteer = st.wheelSteer
            car.lap = st.lap
            car.raceProgress = st.raceProgress
            car.finished = st.finished
            car.remoteConnected = true
            car.netLastPacketTimeMs = System.currentTimeMillis()
        }
    }

    private fun handlePeerDisconnected(playerId: Int) {
        synchronized(simLock) {
            activeCars.firstOrNull { it.id == playerId }?.remoteConnected = false
        }
    }

    fun togglePause() {
        if (_screen.value != ScreenRoute.RACING) return
        synchronized(simLock) {
            if (isLanRace) {
                // Keep simulation running in LAN races; just toggle menu UI via pause flag if desired
                racePhase = when (racePhase) {
                    RacePhase.RACING -> RacePhase.PAUSED
                    RacePhase.PAUSED -> RacePhase.RACING
                    else -> racePhase
                }
            } else {
                racePhase = when (racePhase) {
                    RacePhase.RACING -> RacePhase.PAUSED
                    RacePhase.PAUSED -> RacePhase.RACING
                    else -> racePhase
                }
            }
            _racePhase.value = racePhase
        }
        inputManager.clearTouchControls()
        publishHudSnapshot()
    }

    fun restartRace() {
        if (isLanRace) {
            exitToMenu()
        } else {
            startSinglePlayerRace(activeTrack.trackId, activeBiome)
        }
    }

    fun exitToMenu() {
        inputManager.clearTouchControls()
        if (isLanRace) {
            lanManager.leaveSession()
        }
        isLanRace = false
        isLanHost = false
        setupMenuPreviewCars()
        _screen.value = ScreenRoute.MAIN_MENU
        publishHudSnapshot()
    }

    fun setCarColors(bodyArgb: Int, accentArgb: Int) {
        scope.launch {
            repository.setCarColors(bodyArgb, accentArgb)
        }
    }

    fun updateDriverName(name: String) {
        scope.launch {
            repository.updateDriverName(name)
        }
    }

    fun purchaseUpgrade(type: UpgradeType) {
        scope.launch {
            repository.purchaseUpgrade(type)
        }
    }

    fun unlockTrack(trackId: TrackId) {
        scope.launch {
            repository.unlockTrack(trackId)
        }
    }

    fun updateControlSettings(steeringSensitivity: Float, gamepadDeadzone: Float) {
        inputManager.updateControlTuning(steeringSensitivity, gamepadDeadzone)
        scope.launch {
            repository.updateControlSettings(steeringSensitivity, gamepadDeadzone)
        }
    }

    fun resetCareerProgress() {
        scope.launch {
            repository.resetCareerProgress()
        }
    }

    fun rescanGamepad(): Boolean = inputManager.hasConnectedGamepad()

    fun hostLanLobby(trackId: TrackId) {
        lanManager.startHost(_profile.value, trackId)
    }

    fun startLanDiscovery() {
        lanManager.startDiscovery()
    }

    fun joinLanByIp(ip: String, port: Int) {
        lanManager.joinHost(ip, port, _profile.value)
    }

    fun joinDiscoveredHost(host: DiscoveredHost) {
        lanManager.joinDiscoveredHost(host, _profile.value)
    }

    /**
     * Driven directly by GlRaceRenderer.onDrawFrame() on hardware VSync.
     * Eliminates coroutine scheduler jitter, missed/double ticks, and cross-thread race stutter.
     */
    fun advanceFrame(rawFrameDtSec: Float): RenderSnapshot {
        val frameDt = rawFrameDtSec.coerceIn(0.001f, 0.05f)
        val fixedDt = 1f / 120f
        val fixedDtDouble = 1.0 / 120.0

        simAccumulatorSec += frameDt.toDouble()
        var steps = 0
        while (simAccumulatorSec >= fixedDtDouble && steps < 6) {
            stepSimulation(fixedDt)
            simAccumulatorSec -= fixedDtDouble
            steps++
        }
        if (steps >= 6) {
            simAccumulatorSec = simAccumulatorSec.coerceAtMost(fixedDtDouble)
        }

        val alpha = (simAccumulatorSec / fixedDtDouble).toFloat().coerceIn(0f, 1f)

        if (_screen.value == ScreenRoute.RACING) {
            hudAccumSec += frameDt
            if (hudAccumSec >= 0.066f) { // ~15 Hz keeps HUD crisp without Choreographer stutter
                hudAccumSec = 0f
                publishHudSnapshot()
            }
        }

        return buildInterpolatedRenderSnapshot(alpha)
    }

    private fun stepSimulation(dt: Float) {
        menuTimeSec += dt
        if (_screen.value == ScreenRoute.GARAGE && !garageDragging) {
            garageAutoYaw = (garageAutoYaw + 26f * dt) % 360f
            _garageYawDeg.value = garageAutoYaw
        }

        if (_screen.value != ScreenRoute.RACING) return

        val playerInput = inputManager.pollControlInput()
        var finishToRecord: Triple<TrackId, Int, Pair<Long?, Int>>? = null

        synchronized(simLock) {
            val frozenByPause = racePhase == RacePhase.PAUSED && !isLanRace
            if (frozenByPause) return

            if (racePhase == RacePhase.COUNTDOWN) {
                countdownRemainingSec -= dt.toDouble()
                if (countdownRemainingSec <= 0.0) {
                    countdownRemainingSec = 0.0
                    racePhase = RacePhase.RACING
                    _racePhase.value = racePhase
                }
            }

            val allowMovement = racePhase == RacePhase.RACING || racePhase == RacePhase.FINISHED
            val anyCarStillRacing = activeCars.any { it.remoteConnected && !it.finished }
            if (racePhase == RacePhase.RACING || (racePhase == RacePhase.FINISHED && anyCarStillRacing)) {
                totalRaceElapsedSec += dt.toDouble()
            }
            val totalRaceMsNow = (totalRaceElapsedSec * 1000.0).toLong()

            val localCar = activeCars.firstOrNull { it.isLocalPlayer }
            for (car in activeCars) {
                val input = when {
                    car.isLocalPlayer -> if (racePhase == RacePhase.PAUSED) {
                        com.example.game.model.ControlInput(brake = 0.2f)
                    } else playerInput
                    car.isAi -> aiControllers[car.id]?.computeInput(
                        car = car,
                        track = activeTrack,
                        playerRaceProgress = localCar?.raceProgress,
                        allCars = activeCars
                    ) ?: com.example.game.model.ControlInput()
                    else -> com.example.game.model.ControlInput()
                }

                VehiclePhysics.step(
                    car = car,
                    input = input,
                    track = activeTrack,
                    dt = dt,
                    totalRaceMs = totalRaceMsNow,
                    targetLaps = activeTrack.trackId.laps,
                    allowMovement = allowMovement
                )
            }

            VehiclePhysics.resolveCarCollisions(activeCars)

            if (localCar != null && localCar.finished && !resultRecorded) {
                resultRecorded = true
                racePhase = RacePhase.FINISHED
                _racePhase.value = racePhase
                val sorted = sortRaceStandings(activeCars.filter { it.remoteConnected })
                val place = (sorted.indexOfFirst { it.id == localCar.id } + 1).coerceAtLeast(1)
                creditsEarnedThisRace = activeTrack.trackId.rewardForPlace(place)
                finishToRecord = Triple(activeTrack.trackId, place, localCar.bestLapMs to creditsEarnedThisRace)
            }
        }

        finishToRecord?.let { (trackId, place, lapAndReward) ->
            scope.launch {
                repository.recordRaceResult(trackId, place, lapAndReward.first, lapAndReward.second)
            }
        }
    }

    private fun sortRaceStandings(cars: List<CarPhysicsState>): List<CarPhysicsState> {
        return cars.sortedWith(
            Comparator { a, b ->
                when {
                    a.finished && b.finished -> a.finishTimeMs.compareTo(b.finishTimeMs)
                    a.finished -> -1
                    b.finished -> 1
                    else -> b.raceProgress.compareTo(a.raceProgress)
                }
            }
        )
    }

    private fun publishRenderSnapshot() {
        renderSnapshotRef.set(buildInterpolatedRenderSnapshot(1f))
    }

    private fun buildInterpolatedRenderSnapshot(alpha: Float): RenderSnapshot {
        val currentScreen = _screen.value
        val p = _profile.value
        val mode = when (currentScreen) {
            ScreenRoute.GARAGE -> RenderMode.GARAGE_PREVIEW
            ScreenRoute.RACING -> RenderMode.RACE_CHASE
            else -> RenderMode.MENU_ORBIT
        }
        val a = alpha.coerceIn(0f, 1f)
        val carsCopy = synchronized(simLock) {
            activeCars.filter { it.remoteConnected }.map { c ->
                val yawDiff = com.example.game.model.shortestAngleDiffRad(c.prevHeadingYaw, c.headingYaw)
                val ix = c.prevX + (c.x - c.prevX) * a
                val iy = c.prevY + (c.y - c.prevY) * a
                val iz = c.prevZ + (c.z - c.prevZ) * a
                val iyaw = c.prevHeadingYaw + yawDiff * a
                val ipitch = c.prevPitch + (c.pitch - c.prevPitch) * a
                val iroll = c.prevRoll + (c.roll - c.prevRoll) * a
                val wheelDiff = com.example.game.model.shortestAngleDiffRad(c.prevWheelSpin, c.wheelSpin)
                val iwheel = c.prevWheelSpin + wheelDiff * a
                CarRenderState(
                    id = c.id,
                    name = c.name,
                    bodyColorArgb = c.bodyColorArgb,
                    accentColorArgb = c.accentColorArgb,
                    x = ix,
                    y = iy,
                    z = iz,
                    headingYaw = iyaw,
                    pitch = ipitch,
                    roll = iroll,
                    wheelSteer = c.wheelSteer,
                    wheelSpin = iwheel,
                    speedMps = c.speedMps(),
                    braking = c.braking,
                    drifting = c.drifting,
                    isLocalPlayer = c.isLocalPlayer,
                    isRemote = c.isRemote,
                    lap = c.lap,
                    raceProgress = c.raceProgress
                )
            }
        }
        return RenderSnapshot(
            mode = mode,
            trackId = activeTrack.trackId,
            biome = activeBiome,
            cars = carsCopy,
            focusCarId = localCarId,
            garageYawDeg = _garageYawDeg.value,
            garageBodyColorArgb = p.bodyColorArgb,
            garageAccentColorArgb = p.accentColorArgb,
            menuTimeSec = menuTimeSec
        )
    }

    private fun publishHudSnapshot() {
        val snap = synchronized(simLock) {
            val local = activeCars.firstOrNull { it.isLocalPlayer }
            val sorted = sortRaceStandings(activeCars.filter { it.remoteConnected })
            val pos = if (local != null) (sorted.indexOfFirst { it.id == local.id } + 1).coerceAtLeast(1) else 1
            val totalRaceMsNow = (totalRaceElapsedSec * 1000.0).toLong()
            val countdownDisplay = if (countdownRemainingSec <= 0.0) 0 else kotlin.math.ceil(countdownRemainingSec).toInt().coerceIn(0, 3)
            val minimapDots = sorted.map { car ->
                val (nx, nz) = activeTrack.normalizeWorldToMinimap(car.x, car.z)
                MinimapCarDot(
                    id = car.id,
                    nx = nx,
                    nz = nz,
                    colorArgb = car.bodyColorArgb,
                    isLocalPlayer = car.isLocalPlayer
                )
            }
            val results = if (racePhase == RacePhase.FINISHED) {
                sorted.mapIndexed { idx, car ->
                    RaceResultEntry(
                        carId = car.id,
                        name = car.name,
                        place = idx + 1,
                        bodyColorArgb = car.bodyColorArgb,
                        isLocalPlayer = car.isLocalPlayer,
                        isAi = car.isAi,
                        finished = car.finished,
                        totalTimeMs = if (car.finished) car.finishTimeMs else totalRaceMsNow,
                        bestLapMs = car.bestLapMs
                    )
                }
            } else {
                emptyList()
            }
            RaceHudSnapshot(
                phase = racePhase,
                trackId = activeTrack.trackId,
                isLanRace = isLanRace,
                countdownValue = countdownDisplay,
                speedKmh = ((local?.speedMps() ?: 0f) * 3.6f).toInt(),
                maxSpeedKmh = ((local?.tuning?.maxForwardSpeedMps ?: 45f) * 3.6f).toInt(),
                lap = local?.lap ?: 1,
                totalLaps = activeTrack.trackId.laps,
                position = pos,
                totalCars = sorted.size.coerceAtLeast(1),
                currentLapMs = local?.currentLapElapsedMs ?: 0L,
                bestLapMs = local?.bestLapMs,
                totalRaceMs = if (local != null && local.finished) local.finishTimeMs else totalRaceMsNow,
                wrongWay = local?.wrongWay ?: false,
                drifting = local?.drifting ?: false,
                inputMode = inputManager.inputMode.value,
                gamepadName = inputManager.gamepadName.value,
                creditsEarned = creditsEarnedThisRace,
                minimapCars = minimapDots,
                results = results
            )
        }
        _hud.value = snap
    }

    fun release() {
        lanManager.release()
        scope.cancel()
    }
}
