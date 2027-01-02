package com.example.game.engine

import android.content.Context
import android.net.Uri
import com.example.game.assets.AssetCatalogSnapshot
import com.example.game.assets.AssetPackCategory
import com.example.game.assets.AssetPackManager
import com.example.game.assets.AssetSettings
import com.example.game.assets.AssetSyncState
import com.example.game.assets.AudioCue
import com.example.game.assets.AudioSettings
import com.example.game.assets.InstalledAssetPack
import com.example.game.assets.InstalledMatrixItem
import com.example.game.assets.LoadedAssetSnapshot
import com.example.game.assets.MatrixAssetStore
import com.example.game.assets.RemotePackCatalogEntry
import com.example.game.assets.SoundManager
import com.matrix.raceforge.core.model.MrfAsset
import com.example.game.data.PlayerProgressRepository
import com.example.game.input.InputManager
import com.example.game.input.SensorSteeringController
import com.example.game.model.CarCatalog
import com.example.game.model.ProceduralCarBlueprints
import com.example.game.model.CarPalettes
import com.example.game.model.CarRenderState
import com.example.game.model.CarUpgradeType
import com.example.game.model.TrackRecipe
import com.example.game.model.ControlInput
import com.example.game.model.ControlScheme
import com.example.game.model.ControlSettings
import com.example.game.model.DiscoveredHost
import com.example.game.model.GraphicsSettings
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
import com.example.game.model.TelemetrySnapshot
import com.example.game.model.TrackBiome
import com.example.game.model.TrackId
import com.example.game.net.LanPacket
import com.example.game.net.LanSessionManager
import com.example.game.physics.CarAiController
import com.example.game.physics.CarPhysicsState
import com.example.game.physics.CarSkinHull
import com.example.game.physics.VehiclePhysics
import com.example.game.physics.VehicleTuning
import com.example.game.render.ProceduralCarBuilder
import com.example.game.render.RendererTelemetrySample
import com.example.game.security.DevModeVerifier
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
    val assetPackManager = AssetPackManager(context.applicationContext)
    val matrixAssetStore = MatrixAssetStore(context.applicationContext)
    val soundManager = SoundManager()

    val inputManager = InputManager(onPauseToggle = { togglePause() })
    val sensorController = SensorSteeringController(context.applicationContext) { tiltDeg, steer ->
        inputManager.updateSensorInput(tiltDeg, steer)
    }
    val hasGyroscope: Boolean = sensorController.hasGyroscope

    private val _screen = MutableStateFlow(ScreenRoute.MAIN_MENU)
    val screen: StateFlow<ScreenRoute> = _screen.asStateFlow()

    private val _profile = MutableStateFlow(PlayerProfile())
    val profile: StateFlow<PlayerProfile> = _profile.asStateFlow()

    private val _hud = MutableStateFlow(RaceHudSnapshot())
    val hud: StateFlow<RaceHudSnapshot> = _hud.asStateFlow()

    private val _telemetry = MutableStateFlow(TelemetrySnapshot())
    val telemetry: StateFlow<TelemetrySnapshot> = _telemetry.asStateFlow()

    private val _racePhase = MutableStateFlow(RacePhase.IDLE)
    val racePhaseState: StateFlow<RacePhase> = _racePhase.asStateFlow()

    private val _installedPacks = MutableStateFlow<List<InstalledAssetPack>>(emptyList())
    val installedPacks: StateFlow<List<InstalledAssetPack>> = _installedPacks.asStateFlow()

    private val _assetSyncState = MutableStateFlow<AssetSyncState>(AssetSyncState.Idle)
    val assetSyncState: StateFlow<AssetSyncState> = _assetSyncState.asStateFlow()

    private val _remoteCatalog = MutableStateFlow<AssetCatalogSnapshot?>(null)
    val remoteCatalog: StateFlow<AssetCatalogSnapshot?> = _remoteCatalog.asStateFlow()

    private val _hasAssetUpdates = MutableStateFlow(false)
    val hasAssetUpdates: StateFlow<Boolean> = _hasAssetUpdates.asStateFlow()

    private val _installedMatrixItems = MutableStateFlow<List<InstalledMatrixItem>>(emptyList())
    val installedMatrixItems: StateFlow<List<InstalledMatrixItem>> = _installedMatrixItems.asStateFlow()

    @Volatile private var activeMatrixWorld: MrfAsset = matrixAssetStore.starterWorld
    @Volatile private var activeMatrixVehicle: MrfAsset = matrixAssetStore.starterVehicle
    @Volatile private var activeMatrixProps: Map<String, MrfAsset> = matrixAssetStore.starterProps
    @Volatile private var matrixRevision: Int = 1

    @Volatile private var loadedAssetSnapshot: LoadedAssetSnapshot = LoadedAssetSnapshot.EMPTY
    @Volatile private var cachedSkinHulls: Map<String, CarSkinHull> = emptyMap()
    @Volatile private var lastLoadedEnabledPackKey: String? = null
    @Volatile private var startupCatalogChecked: Boolean = false
    @Volatile private var lastCountdownBeepInt: Int = -1
    @Volatile private var lastLocalLapSound: Int = 1

    @Volatile private var lastRendererSample: RendererTelemetrySample? = null
    @Volatile private var lastPolledInput = ControlInput()
    @Volatile private var menuTelemetryAccumSec = 0f

    private val _garageYawDeg = MutableStateFlow(30f)
    private val _garagePreviewCarId = MutableStateFlow(CarCatalog.STARTER_CAR_ID)
    val garagePreviewCarId: StateFlow<String> = _garagePreviewCarId.asStateFlow()
    private val _loadedPackCarIds = MutableStateFlow<Set<String>>(emptySet())
    val loadedPackCarIds: StateFlow<Set<String>> = _loadedPackCarIds.asStateFlow()
    private val _loadedPackMapIds = MutableStateFlow<Set<String>>(emptySet())
    val loadedPackMapIds: StateFlow<Set<String>> = _loadedPackMapIds.asStateFlow()
    private val _mapRecipesById = MutableStateFlow<Map<String, TrackRecipe>>(emptyMap())
    val mapRecipesById: StateFlow<Map<String, TrackRecipe>> = _mapRecipesById.asStateFlow()
    private val _pendingAssetsFilter = MutableStateFlow<AssetPackCategory?>(null)
    val pendingAssetsFilter: StateFlow<AssetPackCategory?> = _pendingAssetsFilter.asStateFlow()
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
    private var activeTrack: TrackDefinition = TrackGenerator.getTrack(TrackId.HIGHLAND)
    private var activeBiome: TrackBiome = TrackId.HIGHLAND.defaultBiome
    private var activeTargetLaps: Int = TrackId.HIGHLAND.laps
    private var activeSlopePct: Float? = null
    private var activeIsFreePlay: Boolean = false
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
        inputManager.setGyroscopeAvailable(hasGyroscope)
        inputManager.hasConnectedGamepad()
        refreshMatrixAssetsAsync()
        scope.launch {
            repository.profileFlow.collect { p ->
                _profile.value = p
                inputManager.applyControlSettings(p.controls)
                sensorController.updateTuning(p.controls.steeringSensitivity, p.controls.sensorInvert)
                soundManager.applyAudioSettings(p.audioSettings)
                val enabledKey = p.assetSettings.enabledPackIds.sorted().joinToString(",")
                if (lastLoadedEnabledPackKey != enabledKey) {
                    lastLoadedEnabledPackKey = enabledKey
                    refreshInstalledAssetsAsync(p.assetSettings.enabledPackIds)
                }
                if (!startupCatalogChecked) {
                    startupCatalogChecked = true
                    val hasSource = p.assetSettings.primaryManifestUrl.isNotBlank() ||
                        p.assetSettings.mirrorManifestUrl.isNotBlank() ||
                        com.example.BuildConfig.DEFAULT_FALLBACK_MANIFEST_URL.isNotBlank()
                    if (hasSource) {
                        checkAssetCatalog(
                            primaryUrl = p.assetSettings.primaryManifestUrl,
                            mirrorUrl = p.assetSettings.mirrorManifestUrl,
                            silent = true
                        )
                    }
                }
                updateSensorLifecycle()
                if (_screen.value == ScreenRoute.LAN_LOBBY) {
                    lanManager.updateHostProfile(p)
                }
                synchronized(simLock) {
                    activeCars.firstOrNull { it.isLocalPlayer }?.let { local ->
                        val spec = p.activeCarSpec
                        local.name = p.driverName
                        local.bodyColorArgb = p.bodyColorArgb
                        local.accentColorArgb = p.accentColorArgb
                        local.skinId = spec.id
                        local.tintArgb = p.tintFor(spec.id)
                        local.skinHull = skinHullFor(spec.id)
                        local.tuning = VehicleTuning.fromCarSpecAndUpgrades(spec, p.upgradesFor(spec.id))
                    }
                }
            }
        }
        setupMenuPreviewCars()
    }

    fun onRendererTelemetry(sample: RendererTelemetrySample) {
        lastRendererSample = sample
    }

    fun onAppResume() {
        inputManager.hasConnectedGamepad()
        soundManager.resume()
        updateSensorLifecycle()
    }

    fun onAppPause() {
        sensorController.stop()
        soundManager.pause()
    }

    fun recalibrateSensorCenter() {
        sensorController.recalibrateCenter()
    }

    private fun updateSensorLifecycle() {
        val wantSensor = hasGyroscope &&
            (_profile.value.controls.scheme == ControlScheme.SENSOR) &&
            (_screen.value == ScreenRoute.RACING || _screen.value == ScreenRoute.SETTINGS)
        if (wantSensor) {
            sensorController.start()
        } else {
            sensorController.stop()
        }
    }

    private fun setupMenuPreviewCars() {
        synchronized(simLock) {
            activeTrack = TrackGenerator.getTrack(TrackId.HIGHLAND, loadedAssetSnapshot.mapRecipesById)
            activeBiome = TrackId.HIGHLAND.defaultBiome
            activeSlopePct = null
            activeCars.clear()
            aiControllers.clear()
            val p = _profile.value
            val activeSpec = p.activeCarSpec
            val playerCar = CarPhysicsState(
                id = 0,
                name = p.driverName,
                bodyColorArgb = p.bodyColorArgb,
                accentColorArgb = p.accentColorArgb,
                isLocalPlayer = true,
                isAi = false,
                isRemote = false,
                tuning = VehicleTuning.fromCarSpecAndUpgrades(activeSpec, p.upgradesFor(activeSpec.id)),
                skinId = activeSpec.id,
                tintArgb = p.tintFor(activeSpec.id),
                skinHull = skinHullFor(activeSpec.id)
            )
            playerCar.resetOnGrid(activeTrack, 0)
            activeCars.add(playerCar)

            val aiMatches = CarCatalog.matchAiOpponents(
                playerTp = p.activeTp,
                count = 3,
                installedPackCarIds = _loadedPackCarIds.value,
                excludeCarId = activeSpec.id,
                random = kotlin.random.Random(System.nanoTime())
            )
            for (i in 0 until 3) {
                val (body, accent) = CarPalettes.aiColors[i]
                val (aiSpec, aiTp) = aiMatches[i]
                val ai = CarPhysicsState(
                    id = i + 1,
                    name = CarPalettes.aiNames[i],
                    bodyColorArgb = body,
                    accentColorArgb = accent,
                    isLocalPlayer = false,
                    isAi = true,
                    isRemote = false,
                    tuning = VehicleTuning.forAiAtTp(aiSpec, aiTp, 0.94f),
                    skinId = aiSpec.id,
                    skinHull = skinHullFor(aiSpec.id)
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

    fun openAssetsWithFilter(category: AssetPackCategory?) {
        _pendingAssetsFilter.value = category
        navigateTo(ScreenRoute.SETTINGS)
    }

    fun clearPendingAssetsFilter() {
        _pendingAssetsFilter.value = null
    }

    fun navigateTo(route: ScreenRoute) {
        if (route == ScreenRoute.GARAGE) {
            _garagePreviewCarId.value = _profile.value.activeCarSpec.id
        } else if (route == ScreenRoute.LAN_LOBBY) {
            lanManager.refreshLocalIp()
        } else if (_screen.value == ScreenRoute.LAN_LOBBY && route != ScreenRoute.RACING) {
            lanManager.leaveSession()
        }
        _screen.value = route
        inputManager.setInRaceActive(route == ScreenRoute.RACING)
        updateSensorLifecycle()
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
        startSinglePlayerRace(TrackId.HIGHLAND, TrackId.HIGHLAND.defaultBiome)
    }

    fun startFreePlayRace(trackId: TrackId, lapsOverride: Int = trackId.laps) {
        if (trackId.isSandbox || !_profile.value.isTrackUnlocked(trackId)) return
        if (!trackId.isDataInstalled(_loadedPackMapIds.value)) return
        startSinglePlayerRace(
            trackId = trackId,
            biome = trackId.defaultBiome,
            lapsOverride = lapsOverride.coerceIn(1, 5),
            isFreePlay = true
        )
    }

    fun startDevTestTrack(
        trackId: TrackId,
        biome: TrackBiome = trackId.defaultBiome,
        slopePct: Float = 24f
    ) {
        if (!_profile.value.devModeUnlocked) return
        if (!trackId.isDataInstalled(_loadedPackMapIds.value)) return
        val effectiveBiome = if (trackId.isSandbox) biome else trackId.defaultBiome
        startSinglePlayerRace(
            trackId = trackId,
            biome = effectiveBiome,
            lapsOverride = if (trackId.isSandbox) 0 else 1,
            isFreePlay = true,
            slopePctOverride = if (trackId.isSandbox) null else slopePct.coerceIn(5f, 40f)
        )
    }

    fun startSinglePlayerRace(
        trackId: TrackId,
        biome: TrackBiome = trackId.defaultBiome,
        lapsOverride: Int? = null,
        isFreePlay: Boolean = false,
        slopePctOverride: Float? = null
    ) {
        if (trackId.isSandbox && !_profile.value.devModeUnlocked) return
        if (!trackId.isDataInstalled(_loadedPackMapIds.value)) return
        val effectiveBiome = if (trackId.isSandbox && _profile.value.devModeUnlocked) biome else trackId.defaultBiome
        val effectiveLaps = if (trackId.isSandbox) 0 else (lapsOverride ?: trackId.laps).coerceIn(1, 5)
        val effectiveSlope = slopePctOverride?.coerceIn(5f, 40f)
        lanManager.leaveSession()
        val p = _profile.value
        synchronized(simLock) {
            isLanRace = false
            isLanHost = false
            activeSlopePct = effectiveSlope
            activeTrack = TrackGenerator.getTrack(trackId, loadedAssetSnapshot.mapRecipesById, effectiveSlope)
            activeBiome = effectiveBiome
            activeTargetLaps = effectiveLaps
            activeIsFreePlay = isFreePlay
            activeCars.clear()
            aiControllers.clear()

            localCarId = 0
            val activeSpec = p.activeCarSpec
            val playerCar = CarPhysicsState(
                id = 0,
                name = p.driverName,
                bodyColorArgb = p.bodyColorArgb,
                accentColorArgb = p.accentColorArgb,
                isLocalPlayer = true,
                isAi = false,
                isRemote = false,
                tuning = VehicleTuning.fromCarSpecAndUpgrades(activeSpec, p.upgradesFor(activeSpec.id)),
                skinId = activeSpec.id,
                tintArgb = p.tintFor(activeSpec.id),
                skinHull = skinHullFor(activeSpec.id)
            )
            playerCar.resetOnGrid(activeTrack, 0)
            activeCars.add(playerCar)

            if (!trackId.isSandbox) {
                val laneOffsets = listOf(-0.6f, 0.55f, -0.15f)
                val aiMatches = CarCatalog.matchAiOpponents(
                    playerTp = p.activeTp,
                    count = 3,
                    installedPackCarIds = _loadedPackCarIds.value,
                    excludeCarId = activeSpec.id,
                    random = kotlin.random.Random(System.nanoTime())
                )
                for (i in 0 until 3) {
                    val (body, accent) = CarPalettes.aiColors[i]
                    val (aiSpec, aiTp) = aiMatches[i]
                    val baseSkill = 0.89f + (trackId.id.coerceIn(0, 8) * 0.004f)
                    val skill = if (trackId.isSandbox) 0.92f else (baseSkill + i * 0.032f).coerceAtMost(0.99f)
                    val ai = CarPhysicsState(
                        id = i + 1,
                        name = CarPalettes.aiNames[i],
                        bodyColorArgb = body,
                        accentColorArgb = accent,
                        isLocalPlayer = false,
                        isAi = true,
                        isRemote = false,
                        tuning = VehicleTuning.forAiAtTp(aiSpec, aiTp, skill),
                        skinId = aiSpec.id,
                        skinHull = skinHullFor(aiSpec.id)
                    )
                    ai.resetOnGrid(activeTrack, i + 1)
                    activeCars.add(ai)
                    aiControllers[ai.id] = CarAiController(i, laneOffsets[i])
                }
            }

            racePhase = if (trackId.isSandbox) RacePhase.RACING else RacePhase.COUNTDOWN
            _racePhase.value = racePhase
            countdownRemainingSec = if (trackId.isSandbox) 0.0 else 3.0
            lastCountdownBeepInt = -1
            lastLocalLapSound = 1
            totalRaceElapsedSec = 0.0
            simAccumulatorSec = 0.0
            hudAccumSec = 0f
            creditsEarnedThisRace = 0
            resultRecorded = false
        }
        inputManager.clearTouchControls()
        _screen.value = ScreenRoute.RACING
        inputManager.setInRaceActive(true)
        updateSensorLifecycle()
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
            activeSlopePct = null
            activeTrack = TrackGenerator.getTrack(trackId, loadedAssetSnapshot.mapRecipesById)
            activeBiome = trackId.defaultBiome
            activeTargetLaps = trackId.laps
            activeIsFreePlay = false
            activeCars.clear()
            aiControllers.clear()
            localCarId = myPlayerId

            val activeSpec = p.activeCarSpec
            val sortedLobby = lobbyPlayers.sortedBy { slotMap[it.playerId] ?: it.slot }
            val aiCount = sortedLobby.count { it.isAi }
            val lanAiMatches = if (aiCount > 0) {
                CarCatalog.matchAiOpponents(
                    playerTp = p.activeTp,
                    count = aiCount,
                    installedPackCarIds = _loadedPackCarIds.value,
                    excludeCarId = activeSpec.id,
                    random = kotlin.random.Random(System.nanoTime() xor startPacket.countdownMs.toLong())
                )
            } else {
                emptyList()
            }
            var aiMatchIdx = 0

            sortedLobby.forEachIndexed { idx, lp ->
                val isLocal = lp.playerId == myPlayerId
                val isHostOwnedAi = lp.isAi && isHost
                val isRemote = !isLocal && !isHostOwnedAi
                val aiMatch = if (lp.isAi) lanAiMatches[aiMatchIdx++ % lanAiMatches.size] else null
                val tuning = when {
                    isLocal -> VehicleTuning.fromCarSpecAndUpgrades(activeSpec, p.upgradesFor(activeSpec.id))
                    aiMatch != null -> VehicleTuning.forAiAtTp(aiMatch.first, aiMatch.second, 0.91f + (idx % 3) * 0.03f)
                    else -> VehicleTuning.fromCarSpecAndUpgrades(activeSpec, p.upgradesFor(activeSpec.id))
                }
                val carSkinId = when {
                    isLocal -> activeSpec.id
                    aiMatch != null -> aiMatch.first.id
                    else -> CarCatalog.STARTER_CAR_ID
                }
                val car = CarPhysicsState(
                    id = lp.playerId,
                    name = lp.name,
                    bodyColorArgb = lp.bodyColorArgb,
                    accentColorArgb = lp.accentColorArgb,
                    isLocalPlayer = isLocal,
                    isAi = isHostOwnedAi,
                    isRemote = isRemote,
                    tuning = tuning,
                    skinId = carSkinId,
                    tintArgb = if (isLocal) p.tintFor(activeSpec.id) else null,
                    skinHull = skinHullFor(carSkinId)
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
        inputManager.setInRaceActive(true)
        updateSensorLifecycle()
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
            startSinglePlayerRace(
                trackId = activeTrack.trackId,
                biome = activeBiome,
                lapsOverride = activeTargetLaps,
                isFreePlay = activeIsFreePlay,
                slopePctOverride = activeSlopePct
            )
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
        inputManager.setInRaceActive(false)
        updateSensorLifecycle()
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

    fun setGaragePreviewCar(carId: String) {
        val spec = CarCatalog.getById(carId)
        if (!spec.isReserved) {
            _garagePreviewCarId.value = spec.id
            publishRenderSnapshot()
        }
    }

    fun buyCar(carId: String) {
        scope.launch {
            val ok = repository.purchaseCar(carId)
            if (ok) {
                _garagePreviewCarId.value = carId
                publishRenderSnapshot()
            }
        }
    }

    fun equipCar(carId: String) {
        scope.launch {
            if (repository.selectCar(carId)) {
                _garagePreviewCarId.value = carId
                publishRenderSnapshot()
            }
        }
    }

    fun buyCarUpgrade(carId: String, type: CarUpgradeType) {
        scope.launch {
            repository.purchaseCarUpgrade(carId, type)
        }
    }

    fun downgradeCarUpgrade(carId: String, type: CarUpgradeType) {
        scope.launch {
            repository.downgradeCarUpgrade(carId, type)
        }
    }

    fun setCarTint(carId: String, tintArgb: Int?) {
        scope.launch {
            repository.setCarTint(carId, tintArgb)
            publishRenderSnapshot()
        }
    }

    fun setDevCredits(amount: Int) {
        if (!_profile.value.devModeUnlocked) return
        scope.launch {
            repository.setCredits(amount)
        }
    }

    fun unlockTrack(trackId: TrackId) {
        scope.launch {
            repository.unlockTrack(trackId)
        }
    }

    fun updateControlSettings(settings: ControlSettings) {
        _profile.update {
            it.copy(
                controls = settings,
                steeringSensitivity = settings.steeringSensitivity,
                gamepadDeadzone = settings.gamepadDeadzone
            )
        }
        inputManager.applyControlSettings(settings)
        sensorController.updateTuning(settings.steeringSensitivity, settings.sensorInvert)
        updateSensorLifecycle()
        scope.launch {
            repository.updateControlSettings(settings)
        }
    }

    fun updateGraphicsSettings(settings: GraphicsSettings) {
        _profile.update { it.copy(graphics = settings) }
        publishRenderSnapshot()
        scope.launch {
            repository.updateGraphicsSettings(settings)
        }
    }

    fun updateAudioSettings(settings: AudioSettings) {
        _profile.update { it.copy(audioSettings = settings) }
        soundManager.applyAudioSettings(settings)
        scope.launch {
            repository.updateAudioSettings(settings)
        }
    }

    fun updateAssetSettings(settings: AssetSettings) {
        _profile.update { it.copy(assetSettings = settings) }
        scope.launch {
            repository.updateAssetSettings(settings)
        }
    }

    fun cancelAssetSync() {
        assetPackManager.cancelCurrentOperation()
    }

    fun checkAssetCatalog(primaryUrl: String, mirrorUrl: String, silent: Boolean = false) {
        if (!silent && _assetSyncState.value is AssetSyncState.Busy) return
        if (!silent) {
            _assetSyncState.value = AssetSyncState.Busy("Checking pack catalog...")
        }
        scope.launch(Dispatchers.IO) {
            val result = assetPackManager.fetchCatalog(
                currentAppVersion = com.example.BuildConfig.VERSION_NAME,
                primaryUrl = primaryUrl,
                mirrorUrl = mirrorUrl,
                builtInFallbackUrl = com.example.BuildConfig.DEFAULT_FALLBACK_MANIFEST_URL,
                onStatus = { msg ->
                    if (!silent) {
                        _assetSyncState.value = AssetSyncState.Busy(msg)
                    }
                }
            )
            result.fold(
                onSuccess = { snapshot ->
                    _remoteCatalog.value = snapshot
                    _hasAssetUpdates.value = snapshot.hasUpdates
                    if (!silent) {
                        val updates = snapshot.entries.count { it.compatible && it.updateAvailable }
                        val msg = when {
                            snapshot.entries.isEmpty() -> "Catalog reachable (${snapshot.sourceLabel}). No packs published yet."
                            updates > 0 -> "Found $updates pack update(s) from ${snapshot.sourceLabel}."
                            else -> "Catalog checked (${snapshot.sourceLabel}). All compatible packs up to date."
                        }
                        _assetSyncState.value = AssetSyncState.Success(msg)
                    }
                },
                onFailure = { err ->
                    if (!silent) {
                        _assetSyncState.value = AssetSyncState.Error(err.message ?: "Catalog check failed")
                    }
                }
            )
        }
    }

    fun installCatalogPack(packId: String) {
        if (_assetSyncState.value is AssetSyncState.Busy) return
        val catalog = _remoteCatalog.value ?: return
        val item = catalog.entries.firstOrNull { it.entry.packId == packId } ?: return
        _assetSyncState.value = AssetSyncState.Busy(
            message = "Starting ${item.entry.name}...",
            progress = 0f,
            activePackId = packId
        )
        scope.launch(Dispatchers.IO) {
            val result = assetPackManager.installSinglePack(
                catalogEntry = item,
                currentAppVersion = com.example.BuildConfig.VERSION_NAME
            ) { msg, progress ->
                _assetSyncState.value = AssetSyncState.Busy(
                    message = msg,
                    progress = progress,
                    activePackId = packId
                )
            }
            result.fold(
                onSuccess = { pack ->
                    val currentEnabled = _profile.value.assetSettings.enabledPackIds
                    val nextEnabled = if (currentEnabled.isEmpty()) setOf(pack.packId) else currentEnabled + pack.packId
                    val nextSettings = _profile.value.assetSettings.copy(enabledPackIds = nextEnabled)
                    _profile.update { it.copy(assetSettings = nextSettings) }
                    repository.updateAssetSettings(nextSettings)
                    refreshInstalledAssetsSync(nextEnabled)
                    updateCatalogEntryInstalled(pack)
                    _assetSyncState.value = AssetSyncState.Success("Installed ${pack.name} v${pack.version}.")
                },
                onFailure = { err ->
                    _assetSyncState.value = AssetSyncState.Error(err.message ?: "Install failed")
                }
            )
        }
    }
    fun installBatchCatalogPacks(entries: List<RemotePackCatalogEntry>) {
        if (_assetSyncState.value is AssetSyncState.Busy || entries.isEmpty()) return
        val targets = entries.filter { it.compatible && it.updateAvailable }
        if (targets.isEmpty()) return
        _assetSyncState.value = AssetSyncState.Busy(
            message = "Installing ${targets.size} pack(s)...",
            progress = 0f
        )
        scope.launch(Dispatchers.IO) {
            val result = assetPackManager.installBatchPacks(
                catalogEntries = targets,
                currentAppVersion = com.example.BuildConfig.VERSION_NAME
            ) { msg, progress, activePackId ->
                _assetSyncState.value = AssetSyncState.Busy(
                    message = msg,
                    progress = progress,
                    activePackId = activePackId
                )
            }
            result.fold(
                onSuccess = { summary ->
                    val targetIds = targets.map { it.entry.packId }.toSet()
                    val currentEnabled = _profile.value.assetSettings.enabledPackIds
                    val diskPacks = assetPackManager.listInstalledPacks(currentEnabled + targetIds)
                    val newlyInstalled = diskPacks.filter { it.packId in targetIds }
                    val nextEnabled = currentEnabled + newlyInstalled.map { it.packId }.toSet()
                    val nextSettings = _profile.value.assetSettings.copy(enabledPackIds = nextEnabled)
                    _profile.update { it.copy(assetSettings = nextSettings) }
                    repository.updateAssetSettings(nextSettings)
                    refreshInstalledAssetsSync(nextEnabled)
                    newlyInstalled.forEach { updateCatalogEntryInstalled(it) }
                    _assetSyncState.value = AssetSyncState.Success(summary)
                },
                onFailure = { err ->
                    refreshInstalledAssetsSync()
                    _assetSyncState.value = AssetSyncState.Error(err.message ?: "Batch install failed")
                }
            )
        }
    }
    fun syncAssetsFromRemote(primaryUrl: String, mirrorUrl: String) {
        if (_assetSyncState.value is AssetSyncState.Busy) return
        _assetSyncState.value = AssetSyncState.Busy("Checking catalog...", progress = null)
        scope.launch(Dispatchers.IO) {
            val result = assetPackManager.syncFromManifests(
                currentAppVersion = com.example.BuildConfig.VERSION_NAME,
                primaryUrl = primaryUrl,
                mirrorUrl = mirrorUrl,
                builtInFallbackUrl = com.example.BuildConfig.DEFAULT_FALLBACK_MANIFEST_URL
            ) { msg, progress ->
                _assetSyncState.value = AssetSyncState.Busy(msg, progress = progress)
            }
            result.fold(
                onSuccess = { summary ->
                    refreshInstalledAssetsSync()
                    checkAssetCatalog(primaryUrl, mirrorUrl, silent = true)
                    _assetSyncState.value = AssetSyncState.Success(summary)
                },
                onFailure = { err ->
                    _assetSyncState.value = AssetSyncState.Error(err.message ?: "Download failed")
                }
            )
        }
    }

    private fun updateCatalogEntryInstalled(pack: InstalledAssetPack) {
        val current = _remoteCatalog.value ?: return
        val updatedEntries = current.entries.map { item ->
            if (item.entry.packId == pack.packId) {
                item.copy(
                    installed = true,
                    installedVersion = pack.version,
                    updateAvailable = false
                )
            } else {
                item
            }
        }
        val next = current.copy(entries = updatedEntries)
        _remoteCatalog.value = next
        _hasAssetUpdates.value = next.hasUpdates
    }

    fun importAssetPackZip(uri: Uri) {
        if (_assetSyncState.value is AssetSyncState.Busy) return
        _assetSyncState.value = AssetSyncState.Busy("Importing local .zip pack...")
        scope.launch(Dispatchers.IO) {
            val result = assetPackManager.importPackFromUri(uri) { msg ->
                _assetSyncState.value = AssetSyncState.Busy(msg)
            }
            result.fold(
                onSuccess = { pack ->
                    val currentEnabled = _profile.value.assetSettings.enabledPackIds
                    val nextEnabled = if (currentEnabled.isEmpty()) {
                        setOf(pack.packId)
                    } else {
                        currentEnabled + pack.packId
                    }
                    val nextAssetSettings = _profile.value.assetSettings.copy(enabledPackIds = nextEnabled)
                    _profile.update { it.copy(assetSettings = nextAssetSettings) }
                    repository.updateAssetSettings(nextAssetSettings)
                    refreshInstalledAssetsSync()
                    _assetSyncState.value = AssetSyncState.Success("Imported ${pack.name} (${pack.slotsFound.size} item(s)).")
                },
                onFailure = { err ->
                    _assetSyncState.value = AssetSyncState.Error(err.message ?: "Import failed")
                }
            )
        }
    }

    fun setPackEnabled(packId: String, enabled: Boolean) {
        val installedIds = _installedPacks.value.map { it.packId }.toSet()
        val current = _profile.value.assetSettings.enabledPackIds.ifEmpty { installedIds }
        val next = if (enabled) current + packId else current - packId
        val nextSettings = _profile.value.assetSettings.copy(enabledPackIds = next)
        _profile.update { it.copy(assetSettings = nextSettings) }
        lastLoadedEnabledPackKey = next.sorted().joinToString(",")
        scope.launch(Dispatchers.IO) {
            repository.updateAssetSettings(nextSettings)
            refreshInstalledAssetsSync()
        }
    }

    fun deleteAssetPack(packId: String) {
        scope.launch(Dispatchers.IO) {
            assetPackManager.deletePack(packId)
            val nextEnabled = _profile.value.assetSettings.enabledPackIds - packId
            val nextSettings = _profile.value.assetSettings.copy(enabledPackIds = nextEnabled)
            _profile.update { it.copy(assetSettings = nextSettings) }
            repository.updateAssetSettings(nextSettings)
            refreshInstalledAssetsSync()
            _remoteCatalog.value?.let { current ->
                val updated = current.copy(
                    entries = current.entries.map { item ->
                        if (item.entry.packId == packId) {
                            item.copy(installed = false, installedVersion = null, updateAvailable = true)
                        } else {
                            item
                        }
                    }
                )
                _remoteCatalog.value = updated
                _hasAssetUpdates.value = updated.hasUpdates
            }
            _assetSyncState.value = AssetSyncState.Success("Removed pack '$packId'.")
        }
    }

    private fun refreshInstalledAssetsAsync(enabledPackIds: Set<String>) {
        scope.launch(Dispatchers.IO) {
            refreshInstalledAssetsSync(enabledPackIds)
        }
    }

    private fun refreshInstalledAssetsSync(enabledOverride: Set<String>? = null) {
        val enabledIds = enabledOverride ?: _profile.value.assetSettings.enabledPackIds
        val list = assetPackManager.listInstalledPacks(enabledIds)
        _installedPacks.value = list
        loadedAssetSnapshot = assetPackManager.loadActiveAssets(enabledIds)
        val builtHulls = LinkedHashMap<String, CarSkinHull>()
        for (car in CarCatalog.allCars) {
            val bp = ProceduralCarBlueprints.forCar(car.id, loadedAssetSnapshot.carBlueprintsById)
            builtHulls[car.id] = ProceduralCarBuilder.buildRaw(bp).hull
        }
        cachedSkinHulls = builtHulls
        TrackGenerator.clearDlcCache()
        _loadedPackCarIds.value = loadedAssetSnapshot.loadedCarIds
        _loadedPackMapIds.value = loadedAssetSnapshot.loadedMapIds
        _mapRecipesById.value = loadedAssetSnapshot.mapRecipesById
        synchronized(simLock) {
            for (car in activeCars) {
                car.skinHull = skinHullFor(car.skinId)
            }
        }
        val cues = assetPackManager.findAudioCueFiles(enabledIds)
        soundManager.reloadFromCueFiles(cues)
        soundManager.applyAudioSettings(_profile.value.audioSettings)
        publishRenderSnapshot()
    }

    private fun skinHullFor(carId: String): CarSkinHull {
        cachedSkinHulls[carId]?.let { return it }
        val bp = ProceduralCarBlueprints.forCar(carId, loadedAssetSnapshot.carBlueprintsById)
        return ProceduralCarBuilder.buildRaw(bp).hull
    }

    fun unlockDevMode(code: String): Boolean {
        val ok = DevModeVerifier.verifyCode(code)
        if (ok) {
            _profile.update { it.copy(devModeUnlocked = true) }
            scope.launch {
                repository.setDevModeUnlocked(true)
            }
        }
        return ok
    }

    fun lockDevMode() {
        val fallingBack = CarCatalog.getById(_profile.value.selectedCarId).isDevUnlockOnly
        _profile.update {
            it.copy(
                devModeUnlocked = false,
                showTelemetryOverlay = false,
                engineMode = EngineMode.MATRIX_ENGINE,
                selectedCarId = if (fallingBack) CarCatalog.STARTER_CAR_ID else it.selectedCarId
            )
        }
        if (CarCatalog.getById(_garagePreviewCarId.value).isDevUnlockOnly) {
            _garagePreviewCarId.value = CarCatalog.STARTER_CAR_ID
        }
        scope.launch {
            repository.setDevModeUnlocked(false)
            repository.setEngineMode(EngineMode.MATRIX_ENGINE)
            if (fallingBack) {
                repository.selectCar(CarCatalog.STARTER_CAR_ID)
            }
        }
        publishRenderSnapshot()
    }

    fun setEngineMode(mode: EngineMode) {
        if (!_profile.value.devModeUnlocked && mode == EngineMode.LEGACY_ENGINE) return
        val effective = EngineMode.resolveEffective(mode, _profile.value.devModeUnlocked)
        _profile.update { it.copy(engineMode = effective) }
        scope.launch {
            repository.setEngineMode(effective)
        }
        publishRenderSnapshot()
    }

    fun importMatrixAsset(uri: Uri) {
        scope.launch(Dispatchers.Default) {
            _assetSyncState.value = AssetSyncState.Busy("Validating .mrf / .mrf.pak on CPU...")
            runCatching {
                matrixAssetStore.importFromUri(uri)
            }.onSuccess { added ->
                refreshMatrixAssetsLocked()
                _assetSyncState.value = AssetSyncState.Success("Imported ${added.size} Matrix Raceforge asset(s).")
            }.onFailure { err ->
                _assetSyncState.value = AssetSyncState.Error(err.message ?: "Failed to import .mrf asset.")
            }
        }
    }

    fun deleteMatrixAsset(filename: String) {
        scope.launch(Dispatchers.IO) {
            matrixAssetStore.deleteInstalled(filename)
            refreshMatrixAssetsLocked()
        }
    }

    private fun refreshMatrixAssetsAsync() {
        scope.launch(Dispatchers.IO) {
            refreshMatrixAssetsLocked()
        }
    }

    private fun refreshMatrixAssetsLocked() {
        val list = matrixAssetStore.listInstalled()
        activeMatrixWorld = matrixAssetStore.loadActiveWorld()
        activeMatrixVehicle = matrixAssetStore.loadActiveVehicle()
        activeMatrixProps = matrixAssetStore.loadPropLibrary()
        matrixRevision++
        _installedMatrixItems.value = list
        publishRenderSnapshot()
    }

    fun setShowTelemetryOverlay(show: Boolean) {
        _profile.update { it.copy(showTelemetryOverlay = show) }
        scope.launch {
            repository.setShowTelemetryOverlay(show)
        }
    }

    fun resetCareerProgress() {
        scope.launch {
            repository.resetCareerProgress()
        }
    }

    fun rescanGamepad(): Boolean = inputManager.hasConnectedGamepad()

    fun hostLanLobby(trackId: TrackId) {
        val safeTrack = if (trackId.isDataInstalled(_loadedPackMapIds.value)) trackId else TrackId.HIGHLAND
        lanManager.startHost(_profile.value, safeTrack)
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
        } else if (_screen.value == ScreenRoute.SETTINGS && _profile.value.devModeUnlocked) {
            menuTelemetryAccumSec += frameDt
            if (menuTelemetryAccumSec >= 0.35f) {
                menuTelemetryAccumSec = 0f
                _telemetry.value = buildTelemetrySnapshotLockedSafe()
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
        lastPolledInput = playerInput
        var finishToRecord: Triple<TrackId, Int, Pair<Long?, Int>>? = null

        synchronized(simLock) {
            val frozenByPause = racePhase == RacePhase.PAUSED && !isLanRace
            if (frozenByPause) return

            if (racePhase == RacePhase.COUNTDOWN) {
                val ceilNow = kotlin.math.ceil(countdownRemainingSec).toInt().coerceIn(0, 3)
                if (ceilNow in 1..3 && ceilNow != lastCountdownBeepInt) {
                    lastCountdownBeepInt = ceilNow
                    soundManager.playCue(AudioCue.COUNTDOWN_BEEP, volumeScale = 0.85f)
                }
                countdownRemainingSec -= dt.toDouble()
                if (countdownRemainingSec <= 0.0) {
                    countdownRemainingSec = 0.0
                    racePhase = RacePhase.RACING
                    _racePhase.value = racePhase
                    soundManager.playCue(AudioCue.COUNTDOWN_GO, volumeScale = 0.95f)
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
                    targetLaps = activeTargetLaps,
                    allowMovement = allowMovement
                )
            }

            val localPrevSpeed = localCar?.speedMps() ?: 0f
            VehiclePhysics.resolveCarCollisions(activeCars, activeTrack)
            if (localCar != null) {
                val speedDrop = localPrevSpeed - localCar.speedMps()
                if (speedDrop > 3.5f) {
                    soundManager.onCollision((speedDrop / 14f).coerceIn(0.25f, 1f))
                }
                if (localCar.drifting && localCar.speedMps() > 9f && racePhase == RacePhase.RACING) {
                    soundManager.onTireScreech((localCar.speedMps() / 36f).coerceIn(0.25f, 0.85f))
                }
                if (localCar.lap > lastLocalLapSound) {
                    lastLocalLapSound = localCar.lap
                    soundManager.playCue(AudioCue.LAP_COMPLETE, volumeScale = 0.9f)
                }
                val speedRatio = (localCar.speedMps() / localCar.tuning.maxForwardSpeedMps.coerceAtLeast(1f)).coerceIn(0f, 1f)
                soundManager.updateEngineLoop(
                    speedRatio = speedRatio,
                    throttle = lastPolledInput.throttle,
                    isRacing = racePhase == RacePhase.RACING
                )
            }

            if (!activeTrack.trackId.isSandbox && localCar != null && localCar.finished && !resultRecorded) {
                resultRecorded = true
                racePhase = RacePhase.FINISHED
                _racePhase.value = racePhase
                soundManager.updateEngineLoop(0f, 0f, isRacing = false)
                val sorted = sortRaceStandings(activeCars.filter { it.remoteConnected })
                val place = (sorted.indexOfFirst { it.id == localCar.id } + 1).coerceAtLeast(1)
                creditsEarnedThisRace = if (activeIsFreePlay) {
                    0
                } else {
                    CarCatalog.rewardForRace(
                        trackId = activeTrack.trackId,
                        place = place,
                        activeTp = _profile.value.activeTp
                    )
                }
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
                    raceProgress = c.raceProgress,
                    skinId = c.skinId,
                    tintArgb = c.tintArgb
                )
            }
        }
        val previewId = _garagePreviewCarId.value
        return RenderSnapshot(
            mode = mode,
            trackId = activeTrack.trackId,
            biome = activeBiome,
            weather = activeTrack.trackId.weather,
            graphics = p.graphics,
            cars = carsCopy,
            focusCarId = localCarId,
            garageYawDeg = _garageYawDeg.value,
            garageCarId = previewId,
            garageTintArgb = p.tintFor(previewId),
            garageBodyColorArgb = p.bodyColorArgb,
            garageAccentColorArgb = p.accentColorArgb,
            menuTimeSec = menuTimeSec,
            assets = loadedAssetSnapshot,
            slopePct = activeSlopePct,
            engineMode = p.effectiveEngineMode,
            matrixWorld = activeMatrixWorld,
            matrixVehicle = activeMatrixVehicle,
            matrixProps = activeMatrixProps,
            matrixRevision = matrixRevision
        )
    }

    private fun buildTelemetrySnapshotLockedSafe(): TelemetrySnapshot {
        return synchronized(simLock) {
            buildTelemetrySnapshotLocked()
        }
    }

    private fun buildTelemetrySnapshotLocked(): TelemetrySnapshot {
        val local = activeCars.firstOrNull { it.isLocalPlayer }
        val r = lastRendererSample
        val input = lastPolledInput
        val cur = if (local != null) activeTrack.sampleAt(local.sampleIndex).curvature else 0f
        val fogRange = if (r != null) {
            if (_profile.value.graphics.fogEnabled) "${r.fogStartM.toInt()}-${r.fogEndM.toInt()}m" else "Off"
        } else {
            "N/A"
        }
        return TelemetrySnapshot(
            fps = r?.fps ?: 0,
            frameTimeMs = r?.frameTimeMs ?: 0f,
            glRenderer = r?.glRenderer ?: "Initializing",
            maxMsaaSamples = r?.maxMsaaSamples ?: 0,
            activeMsaaSamples = r?.activeMsaaSamples ?: 0,
            msaaFallbackActive = r?.msaaFallbackActive ?: false,
            renderWidthPx = r?.renderWidthPx ?: 0,
            renderHeightPx = r?.renderHeightPx ?: 0,
            farClipM = r?.farClipM ?: 0f,
            fogRangeText = fogRange,
            shaderTier = r?.shaderTier ?: _profile.value.graphics.shaderTier,
            horizonRingDrawn = r?.horizonRingDrawn ?: true,
            carX = local?.x ?: 0f,
            carY = local?.y ?: 0f,
            carZ = local?.z ?: 0f,
            headingDeg = Math.toDegrees((local?.headingYaw ?: 0f).toDouble()).toFloat(),
            speedMps = local?.speedMps() ?: 0f,
            pitchDeg = Math.toDegrees((local?.pitch ?: 0f).toDouble()).toFloat(),
            rollDeg = Math.toDegrees((local?.roll ?: 0f).toDouble()).toFloat(),
            sampleIndex = local?.sampleIndex ?: 0,
            curvature = cur,
            drifting = local?.drifting ?: false,
            braking = local?.braking ?: false,
            inputSource = inputManager.effectiveControlScheme().label,
            rawSteer = input.steer,
            rawThrottle = input.throttle,
            rawBrake = input.brake,
            sensorTiltDeg = inputManager.currentSensorTiltDeg(),
            activeBiome = activeBiome.displayName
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
            val p = _profile.value
            val tel = if (p.devModeUnlocked && p.showTelemetryOverlay) {
                buildTelemetrySnapshotLocked()
            } else {
                TelemetrySnapshot()
            }
            if (p.devModeUnlocked && p.showTelemetryOverlay) {
                _telemetry.value = tel
            }
            RaceHudSnapshot(
                phase = racePhase,
                trackId = activeTrack.trackId,
                weather = activeTrack.trackId.weather,
                isSandbox = activeTrack.trackId.isSandbox,
                isLanRace = isLanRace,
                countdownValue = countdownDisplay,
                speedKmh = ((local?.speedMps() ?: 0f) * 3.6f).toInt(),
                maxSpeedKmh = ((local?.tuning?.maxForwardSpeedMps ?: 45f) * 3.6f).toInt(),
                lap = local?.lap ?: 1,
                totalLaps = activeTargetLaps,
                position = pos,
                totalCars = sorted.size.coerceAtLeast(1),
                currentLapMs = local?.currentLapElapsedMs ?: 0L,
                bestLapMs = local?.bestLapMs,
                totalRaceMs = if (local != null && local.finished) local.finishTimeMs else totalRaceMsNow,
                wrongWay = local?.wrongWay ?: false,
                drifting = local?.drifting ?: false,
                airborne = local?.airborne ?: false,
                activeSurfaceLabel = local?.activeSurfaceLabel ?: "",
                jumpBadge = local?.activeJumpBadge,
                shortcutActive = local?.onShortcut ?: false,
                offTrackMeters = local?.offTrackMeters ?: 0f,
                offTrackPenaltyPct = local?.offTrackPenaltyPct ?: 0,
                inputMode = inputManager.inputMode.value,
                controlScheme = inputManager.effectiveControlScheme(),
                touchLayout = p.controls.touchLayout,
                autoAccelerate = inputManager.isAutoAccelActive(),
                gamepadName = inputManager.gamepadName.value,
                creditsEarned = creditsEarnedThisRace,
                minimapCars = minimapDots,
                results = results,
                showTelemetryOverlay = p.devModeUnlocked && p.showTelemetryOverlay,
                telemetry = tel
            )
        }
        _hud.value = snap
    }

    fun release() {
        sensorController.stop()
        soundManager.release()
        lanManager.release()
        scope.cancel()
    }
}
