package com.example.game.model

import kotlin.math.abs

enum class ScreenRoute {
    MAIN_MENU,
    CAREER,
    GARAGE,
    SETTINGS,
    ABOUT,
    LAN_LOBBY,
    RACING
}

enum class RenderMode {
    MENU_ORBIT,
    GARAGE_PREVIEW,
    RACE_CHASE
}

enum class TrackId(
    val id: Int,
    val displayName: String,
    val subtitle: String,
    val laps: Int,
    val unlockCost: Int,
    val roadHalfWidth: Float,
    val rewardFirst: Int,
    val rewardSecond: Int,
    val rewardThird: Int,
    val rewardFourth: Int
) {
    SUNLINE_OVAL(
        id = 0,
        displayName = "Sunline Sweeper",
        subtitle = "Wide high-speed oval circuit with gentle banking rise",
        laps = 3,
        unlockCost = 0,
        roadHalfWidth = 8.5f,
        rewardFirst = 450,
        rewardSecond = 300,
        rewardThird = 200,
        rewardFourth = 120
    ),
    RIDGE_SWITCHBACK(
        id = 1,
        displayName = "Ridge Switchback",
        subtitle = "Technical twisty circuit with elevation climbs and drops",
        laps = 3,
        unlockCost = 500,
        roadHalfWidth = 7.4f,
        rewardFirst = 750,
        rewardSecond = 500,
        rewardThird = 340,
        rewardFourth = 200
    );

    fun rewardForPlace(place: Int): Int = when (place) {
        1 -> rewardFirst
        2 -> rewardSecond
        3 -> rewardThird
        else -> rewardFourth
    }

    companion object {
        fun fromId(id: Int): TrackId = entries.firstOrNull { it.id == id } ?: SUNLINE_OVAL
    }
}

enum class UpgradeType(val label: String, val maxLevel: Int = 5) {
    ENGINE("Engine"),
    TIRES("Tires"),
    TURBO("Turbo"),
    BRAKES("Brakes");

    fun costForNextLevel(currentLevel: Int): Int {
        if (currentLevel >= maxLevel) return 0
        return when (currentLevel) {
            1 -> 200
            2 -> 350
            3 -> 550
            4 -> 800
            else -> 0
        }
    }
}

data class UpgradeLevels(
    val engine: Int = 1,
    val tires: Int = 1,
    val turbo: Int = 1,
    val brakes: Int = 1
) {
    fun levelOf(type: UpgradeType): Int = when (type) {
        UpgradeType.ENGINE -> engine
        UpgradeType.TIRES -> tires
        UpgradeType.TURBO -> turbo
        UpgradeType.BRAKES -> brakes
    }.coerceIn(1, 5)

    fun withLevel(type: UpgradeType, newLevel: Int): UpgradeLevels {
        val clamped = newLevel.coerceIn(1, 5)
        return when (type) {
            UpgradeType.ENGINE -> copy(engine = clamped)
            UpgradeType.TIRES -> copy(tires = clamped)
            UpgradeType.TURBO -> copy(turbo = clamped)
            UpgradeType.BRAKES -> copy(brakes = clamped)
        }
    }
}

data class CarPaintOption(val name: String, val argb: Int)

object CarPalettes {
    val bodyColors: List<CarPaintOption> = listOf(
        CarPaintOption("Flame Orange", 0xFFFF5F15.toInt()),
        CarPaintOption("Signal Red", 0xFFD92B2B.toInt()),
        CarPaintOption("Cobalt Blue", 0xFF1E6BD6.toInt()),
        CarPaintOption("Alpine White", 0xFFE8EDF2.toInt()),
        CarPaintOption("Emerald Spec", 0xFF1B9E6B.toInt()),
        CarPaintOption("Solar Yellow", 0xFFEAB308.toInt()),
        CarPaintOption("Graphite", 0xFF39424C.toInt()),
        CarPaintOption("Teal Apex", 0xFF0E9AA7.toInt())
    )

    val accentColors: List<CarPaintOption> = listOf(
        CarPaintOption("Tarmac Black", 0xFF171D23.toInt()),
        CarPaintOption("Racing White", 0xFFF5F7FA.toInt()),
        CarPaintOption("Amber Flame", 0xFFFFB020.toInt()),
        CarPaintOption("Cyan Line", 0xFF38BDF8.toInt()),
        CarPaintOption("Crimson", 0xFFE53935.toInt()),
        CarPaintOption("Lime Stripe", 0xFF7ED321.toInt())
    )

    val aiNames = listOf("V. Costa", "K. Sato", "M. Lindqvist", "R. Novak")
    val aiColors = listOf(
        Pair(0xFF1E6BD6.toInt(), 0xFFF5F7FA.toInt()),
        Pair(0xFFD92B2B.toInt(), 0xFF171D23.toInt()),
        Pair(0xFFEAB308.toInt(), 0xFF171D23.toInt()),
        Pair(0xFF1B9E6B.toInt(), 0xFFF5F7FA.toInt())
    )
}

data class PlayerProfile(
    val driverName: String = "Driver 01",
    val credits: Int = 350,
    val unlockedTrackIds: Set<Int> = setOf(TrackId.SUNLINE_OVAL.id),
    val bestLapMsByTrack: Map<Int, Long> = emptyMap(),
    val bestPlaceByTrack: Map<Int, Int> = emptyMap(),
    val bodyColorArgb: Int = CarPalettes.bodyColors.first().argb,
    val accentColorArgb: Int = CarPalettes.accentColors.first().argb,
    val upgrades: UpgradeLevels = UpgradeLevels(),
    val steeringSensitivity: Float = 1.0f,
    val gamepadDeadzone: Float = 0.14f
) {
    fun isTrackUnlocked(trackId: TrackId): Boolean =
        trackId.unlockCost == 0 || unlockedTrackIds.contains(trackId.id)
}

enum class InputMode {
    TOUCH,
    GAMEPAD
}

data class ControlInput(
    val steer: Float = 0f,       // -1f (left) to +1f (right)
    val throttle: Float = 0f,    // 0f to 1f
    val brake: Float = 0f,       // 0f to 1f
    val handbrake: Boolean = false
)

data class CarRenderState(
    val id: Int,
    val name: String,
    val bodyColorArgb: Int,
    val accentColorArgb: Int,
    val x: Float,
    val y: Float,
    val z: Float,
    val headingYaw: Float,
    val pitch: Float,
    val roll: Float,
    val wheelSteer: Float,
    val wheelSpin: Float,
    val speedMps: Float,
    val braking: Boolean,
    val drifting: Boolean,
    val isLocalPlayer: Boolean,
    val isRemote: Boolean,
    val lap: Int,
    val raceProgress: Float,
    val prevX: Float = x,
    val prevY: Float = y,
    val prevZ: Float = z,
    val prevHeadingYaw: Float = headingYaw,
    val prevPitch: Float = pitch,
    val prevRoll: Float = roll,
    val prevWheelSpin: Float = wheelSpin
)

data class RenderSnapshot(
    val mode: RenderMode = RenderMode.MENU_ORBIT,
    val trackId: TrackId = TrackId.SUNLINE_OVAL,
    val cars: List<CarRenderState> = emptyList(),
    val focusCarId: Int = 0,
    val garageYawDeg: Float = 28f,
    val garageBodyColorArgb: Int = CarPalettes.bodyColors.first().argb,
    val garageAccentColorArgb: Int = CarPalettes.accentColors.first().argb,
    val menuTimeSec: Float = 0f,
    val interpAlpha: Float = 1f,
    val snapshotTimeNanos: Long = 0L
)

data class RaceResultEntry(
    val carId: Int,
    val name: String,
    val place: Int,
    val bodyColorArgb: Int,
    val isLocalPlayer: Boolean,
    val isAi: Boolean,
    val finished: Boolean,
    val totalTimeMs: Long,
    val bestLapMs: Long?
)

enum class RacePhase {
    IDLE,
    COUNTDOWN,
    RACING,
    PAUSED,
    FINISHED
}

data class RaceHudSnapshot(
    val phase: RacePhase = RacePhase.IDLE,
    val trackId: TrackId = TrackId.SUNLINE_OVAL,
    val isLanRace: Boolean = false,
    val countdownValue: Int = 3,
    val speedKmh: Int = 0,
    val maxSpeedKmh: Int = 185,
    val lap: Int = 1,
    val totalLaps: Int = 3,
    val position: Int = 1,
    val totalCars: Int = 4,
    val currentLapMs: Long = 0L,
    val bestLapMs: Long? = null,
    val totalRaceMs: Long = 0L,
    val wrongWay: Boolean = false,
    val drifting: Boolean = false,
    val inputMode: InputMode = InputMode.TOUCH,
    val gamepadName: String? = null,
    val creditsEarned: Int = 0,
    val minimapCars: List<MinimapCarDot> = emptyList(),
    val results: List<RaceResultEntry> = emptyList(),
    val lanStatusBanner: String? = null
)

data class MinimapCarDot(
    val id: Int,
    val nx: Float,
    val nz: Float,
    val colorArgb: Int,
    val isLocalPlayer: Boolean
)

data class DiscoveredHost(
    val serviceName: String,
    val hostIp: String,
    val port: Int
)

data class LobbyPlayer(
    val playerId: Int,
    val slot: Int,
    val name: String,
    val bodyColorArgb: Int,
    val accentColorArgb: Int,
    val isHost: Boolean = false,
    val isAi: Boolean = false,
    val connected: Boolean = true
)

enum class LanRole {
    NONE,
    HOST,
    CLIENT
}

enum class LanConnectionState {
    IDLE,
    HOSTING,
    DISCOVERING,
    CONNECTING,
    IN_LOBBY,
    STARTING,
    IN_RACE,
    ERROR
}

data class LanUiState(
    val role: LanRole = LanRole.NONE,
    val state: LanConnectionState = LanConnectionState.IDLE,
    val localIp: String = "0.0.0.0",
    val port: Int = 47777,
    val selectedTrack: TrackId = TrackId.SUNLINE_OVAL,
    val aiFillEnabled: Boolean = true,
    val myPlayerId: Int = 0,
    val discoveredHosts: List<DiscoveredHost> = emptyList(),
    val players: List<LobbyPlayer> = emptyList(),
    val errorMessage: String? = null,
    val statusMessage: String? = null
)

fun normalizeAngleRad(angle: Float): Float {
    var a = angle
    val twoPi = (Math.PI * 2.0).toFloat()
    while (a > Math.PI.toFloat()) a -= twoPi
    while (a < -Math.PI.toFloat()) a += twoPi
    return a
}

fun shortestAngleDiffRad(from: Float, to: Float): Float {
    return normalizeAngleRad(to - from)
}

fun formatRaceTimeMs(ms: Long?): String {
    if (ms == null || ms <= 0L) return "--:--.--"
    val totalHundredths = ms / 10L
    val hundredths = totalHundredths % 100L
    val totalSeconds = totalHundredths / 100L
    val seconds = totalSeconds % 60L
    val minutes = totalSeconds / 60L
    return String.format("%d:%02d.%02d", minutes, seconds, hundredths)
}

fun colorArgbToFloats(argb: Int): FloatArray {
    val a = ((argb ushr 24) and 0xFF) / 255f
    val r = ((argb ushr 16) and 0xFF) / 255f
    val g = ((argb ushr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    return floatArrayOf(r, g, b, if (abs(a) < 0.001f) 1f else a)
}
