package com.example.game.model

import com.example.game.assets.AssetSettings
import com.example.game.assets.AudioSettings
import com.example.game.assets.LoadedAssetSnapshot
import kotlin.math.abs

enum class ScreenRoute {
    MAIN_MENU,
    CAREER,
    FREE_PLAY,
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

data class RGB(val r: Float, val g: Float, val b: Float)

enum class TrackSurface(
    val displayName: String,
    val roadA: RGB,
    val roadB: RGB,
    val edgeLine: RGB,
    val centerLine: RGB,
    val showCenterDash: Boolean,
    val curbBlendToSurface: Float
) {
    ASPHALT(
        displayName = "Asphalt",
        roadA = RGB(0.17f, 0.18f, 0.21f),
        roadB = RGB(0.20f, 0.21f, 0.24f),
        edgeLine = RGB(0.88f, 0.90f, 0.92f),
        centerLine = RGB(0.94f, 0.95f, 0.96f),
        showCenterDash = true,
        curbBlendToSurface = 0f
    ),
    TARMACADAM(
        displayName = "Tarmacadam",
        roadA = RGB(0.26f, 0.26f, 0.28f),
        roadB = RGB(0.31f, 0.30f, 0.31f),
        edgeLine = RGB(0.76f, 0.75f, 0.71f),
        centerLine = RGB(0.88f, 0.74f, 0.32f),
        showCenterDash = true,
        curbBlendToSurface = 0.22f
    ),
    DIRT(
        displayName = "Dirt",
        roadA = RGB(0.56f, 0.37f, 0.21f),
        roadB = RGB(0.62f, 0.42f, 0.25f),
        edgeLine = RGB(0.46f, 0.30f, 0.17f),
        centerLine = RGB(0.64f, 0.46f, 0.28f),
        showCenterDash = false,
        curbBlendToSurface = 0.55f
    ),
    SNOW(
        displayName = "Snow",
        roadA = RGB(0.80f, 0.85f, 0.91f),
        roadB = RGB(0.87f, 0.91f, 0.96f),
        edgeLine = RGB(0.50f, 0.60f, 0.72f),
        centerLine = RGB(0.70f, 0.78f, 0.86f),
        showCenterDash = false,
        curbBlendToSurface = 0.38f
    )
}

enum class TrackWeather(
    val displayName: String,
    val fogStartScale: Float,
    val fogEndScale: Float
) {
    CLEAR("Clear", 1.0f, 1.0f),
    MIST("Mist", 0.72f, 0.78f),
    LIGHT_RAIN("Light Rain", 0.80f, 0.84f),
    SNOWFALL("Snowfall", 0.66f, 0.74f),
    DUST_WIND("Dust Wind", 0.70f, 0.78f)
}

enum class TrackBiome(
    val displayName: String,
    val sky: RGB,
    val fogStart: Float,
    val fogEnd: Float,
    val lightX: Float,
    val lightY: Float,
    val lightZ: Float,
    val ground: RGB,
    val shoulderA: RGB,
    val shoulderB: RGB,
    val mountainA: RGB,
    val mountainB: RGB,
    val foliageA: RGB,
    val foliageB: RGB,
    val straightCurbA: RGB,
    val straightCurbB: RGB,
    val cornerCurbA: RGB,
    val cornerCurbB: RGB,
    val pylonLamp: RGB,
    val gantryAccent: RGB
) {
    SUNLIT(
        displayName = "Sunlit",
        sky = RGB(0.55f, 0.74f, 0.90f),
        fogStart = 120f,
        fogEnd = 460f,
        lightX = 0.44f, lightY = 0.84f, lightZ = -0.32f,
        ground = RGB(0.26f, 0.43f, 0.22f),
        shoulderA = RGB(0.32f, 0.50f, 0.24f),
        shoulderB = RGB(0.28f, 0.46f, 0.22f),
        mountainA = RGB(0.42f, 0.48f, 0.40f),
        mountainB = RGB(0.36f, 0.43f, 0.37f),
        foliageA = RGB(0.18f, 0.44f, 0.20f),
        foliageB = RGB(0.23f, 0.52f, 0.23f),
        straightCurbA = RGB(0.95f, 0.44f, 0.12f),
        straightCurbB = RGB(0.92f, 0.93f, 0.95f),
        cornerCurbA = RGB(0.88f, 0.19f, 0.18f),
        cornerCurbB = RGB(0.95f, 0.96f, 0.96f),
        pylonLamp = RGB(0.98f, 0.62f, 0.20f),
        gantryAccent = RGB(0.99f, 0.42f, 0.10f)
    ),
    ALPINE(
        displayName = "Alpine",
        sky = RGB(0.62f, 0.76f, 0.86f),
        fogStart = 100f,
        fogEnd = 420f,
        lightX = -0.38f, lightY = 0.78f, lightZ = 0.48f,
        ground = RGB(0.22f, 0.33f, 0.27f),
        shoulderA = RGB(0.27f, 0.39f, 0.31f),
        shoulderB = RGB(0.32f, 0.37f, 0.34f),
        mountainA = RGB(0.40f, 0.45f, 0.50f),
        mountainB = RGB(0.62f, 0.67f, 0.72f),
        foliageA = RGB(0.12f, 0.30f, 0.20f),
        foliageB = RGB(0.16f, 0.37f, 0.24f),
        straightCurbA = RGB(0.22f, 0.58f, 0.88f),
        straightCurbB = RGB(0.90f, 0.93f, 0.96f),
        cornerCurbA = RGB(0.85f, 0.20f, 0.22f),
        cornerCurbB = RGB(0.94f, 0.95f, 0.97f),
        pylonLamp = RGB(0.88f, 0.94f, 1.00f),
        gantryAccent = RGB(0.22f, 0.64f, 0.92f)
    ),
    CANYON(
        displayName = "Canyon",
        sky = RGB(0.88f, 0.72f, 0.55f),
        fogStart = 110f,
        fogEnd = 440f,
        lightX = 0.62f, lightY = 0.66f, lightZ = -0.42f,
        ground = RGB(0.62f, 0.42f, 0.27f),
        shoulderA = RGB(0.68f, 0.46f, 0.29f),
        shoulderB = RGB(0.58f, 0.39f, 0.24f),
        mountainA = RGB(0.64f, 0.34f, 0.22f),
        mountainB = RGB(0.52f, 0.28f, 0.19f),
        foliageA = RGB(0.38f, 0.42f, 0.22f),
        foliageB = RGB(0.46f, 0.46f, 0.24f),
        straightCurbA = RGB(0.95f, 0.66f, 0.14f),
        straightCurbB = RGB(0.26f, 0.24f, 0.22f),
        cornerCurbA = RGB(0.94f, 0.38f, 0.12f),
        cornerCurbB = RGB(0.95f, 0.90f, 0.80f),
        pylonLamp = RGB(1.00f, 0.78f, 0.32f),
        gantryAccent = RGB(0.96f, 0.54f, 0.12f)
    ),
    TWILIGHT(
        displayName = "Twilight",
        sky = RGB(0.22f, 0.20f, 0.34f),
        fogStart = 85f,
        fogEnd = 360f,
        lightX = -0.68f, lightY = 0.42f, lightZ = -0.58f,
        ground = RGB(0.14f, 0.19f, 0.20f),
        shoulderA = RGB(0.17f, 0.23f, 0.24f),
        shoulderB = RGB(0.15f, 0.20f, 0.22f),
        mountainA = RGB(0.20f, 0.18f, 0.28f),
        mountainB = RGB(0.32f, 0.22f, 0.30f),
        foliageA = RGB(0.10f, 0.22f, 0.18f),
        foliageB = RGB(0.13f, 0.26f, 0.21f),
        straightCurbA = RGB(0.99f, 0.42f, 0.12f),
        straightCurbB = RGB(0.24f, 0.28f, 0.34f),
        cornerCurbA = RGB(0.98f, 0.24f, 0.26f),
        cornerCurbB = RGB(0.92f, 0.84f, 0.74f),
        pylonLamp = RGB(1.00f, 0.72f, 0.26f),
        gantryAccent = RGB(1.00f, 0.45f, 0.14f)
    ),
    COASTAL(
        displayName = "Coastal",
        sky = RGB(0.48f, 0.72f, 0.90f),
        fogStart = 115f,
        fogEnd = 460f,
        lightX = 0.36f, lightY = 0.82f, lightZ = -0.44f,
        ground = RGB(0.24f, 0.46f, 0.48f),
        shoulderA = RGB(0.72f, 0.66f, 0.48f),
        shoulderB = RGB(0.32f, 0.50f, 0.28f),
        mountainA = RGB(0.34f, 0.50f, 0.56f),
        mountainB = RGB(0.46f, 0.60f, 0.66f),
        foliageA = RGB(0.16f, 0.46f, 0.28f),
        foliageB = RGB(0.22f, 0.54f, 0.30f),
        straightCurbA = RGB(0.18f, 0.60f, 0.82f),
        straightCurbB = RGB(0.95f, 0.94f, 0.90f),
        cornerCurbA = RGB(0.96f, 0.66f, 0.18f),
        cornerCurbB = RGB(0.96f, 0.96f, 0.94f),
        pylonLamp = RGB(0.98f, 0.86f, 0.52f),
        gantryAccent = RGB(0.16f, 0.68f, 0.88f)
    ),
    GLACIER(
        displayName = "Glacier",
        sky = RGB(0.72f, 0.82f, 0.92f),
        fogStart = 90f,
        fogEnd = 390f,
        lightX = -0.44f, lightY = 0.70f, lightZ = 0.52f,
        ground = RGB(0.82f, 0.88f, 0.94f),
        shoulderA = RGB(0.74f, 0.81f, 0.89f),
        shoulderB = RGB(0.88f, 0.92f, 0.97f),
        mountainA = RGB(0.58f, 0.68f, 0.78f),
        mountainB = RGB(0.84f, 0.90f, 0.96f),
        foliageA = RGB(0.18f, 0.32f, 0.34f),
        foliageB = RGB(0.58f, 0.68f, 0.74f),
        straightCurbA = RGB(0.24f, 0.62f, 0.94f),
        straightCurbB = RGB(0.92f, 0.96f, 1.00f),
        cornerCurbA = RGB(0.92f, 0.28f, 0.26f),
        cornerCurbB = RGB(0.94f, 0.97f, 1.00f),
        pylonLamp = RGB(0.76f, 0.92f, 1.00f),
        gantryAccent = RGB(0.24f, 0.68f, 0.96f)
    )
}

enum class ShaderTier(val label: String, val index: Int) {
    LOW("Low", 0),
    BALANCED("Balanced", 1),
    HIGH("High", 2)
}

enum class MsaaLevel(val label: String, val samples: Int) {
    OFF("Off", 0),
    X2("2x", 2),
    X4("4x", 4)
}

data class GraphicsSettings(
    val shaderTier: ShaderTier = ShaderTier.BALANCED,
    val resolutionScale: Float = 1.0f,
    val msaaLevel: MsaaLevel = MsaaLevel.OFF,
    val renderDistance: Float = 1.0f,
    val fogEnabled: Boolean = true,
    val glowEffectsEnabled: Boolean = true,
    val speedFovEnabled: Boolean = true
)

enum class ControlScheme(val label: String) {
    TOUCH("Touch"),
    GAMEPAD("Gamepad"),
    SENSOR("Sensor")
}

enum class TouchLayout(val label: String) {
    LEGACY("Legacy"),
    SPLIT("Split")
}

data class ControlSettings(
    val scheme: ControlScheme = ControlScheme.TOUCH,
    val touchLayout: TouchLayout = TouchLayout.LEGACY,
    val autoAccelerate: Boolean = false,
    val steeringSensitivity: Float = 1.0f,
    val gamepadDeadzone: Float = 0.14f,
    val sensorInvert: Boolean = false
)

data class TelemetrySnapshot(
    val fps: Int = 0,
    val frameTimeMs: Float = 0f,
    val glRenderer: String = "Unknown",
    val maxMsaaSamples: Int = 0,
    val activeMsaaSamples: Int = 0,
    val msaaFallbackActive: Boolean = false,
    val renderWidthPx: Int = 0,
    val renderHeightPx: Int = 0,
    val farClipM: Float = 0f,
    val fogRangeText: String = "",
    val shaderTier: ShaderTier = ShaderTier.BALANCED,
    val horizonRingDrawn: Boolean = true,
    val carX: Float = 0f,
    val carY: Float = 0f,
    val carZ: Float = 0f,
    val headingDeg: Float = 0f,
    val speedMps: Float = 0f,
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val sampleIndex: Int = 0,
    val curvature: Float = 0f,
    val drifting: Boolean = false,
    val braking: Boolean = false,
    val inputSource: String = "Touch",
    val rawSteer: Float = 0f,
    val rawThrottle: Float = 0f,
    val rawBrake: Float = 0f,
    val sensorTiltDeg: Float = 0f,
    val activeBiome: String = "Sunlit"
)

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
    val rewardFourth: Int,
    val defaultBiome: TrackBiome,
    val weather: TrackWeather = TrackWeather.CLEAR,
    val surfaceSummary: String = "Asphalt",
    val isEndurance: Boolean = false,
    val isSandbox: Boolean = false
) {
    SUNLINE_OVAL(
        id = 0,
        displayName = "Sunline Sweeper",
        subtitle = "Intro grand circuit with sweeping curves and chicane",
        laps = 3,
        unlockCost = 0,
        roadHalfWidth = 8.6f,
        rewardFirst = 220,
        rewardSecond = 140,
        rewardThird = 85,
        rewardFourth = 45,
        defaultBiome = TrackBiome.SUNLIT,
        weather = TrackWeather.CLEAR,
        surfaceSummary = "Asphalt"
    ),
    RIDGE_SWITCHBACK(
        id = 1,
        displayName = "Ridge Switchback",
        subtitle = "Intro mountain climb with hairpin crest and downhill esses",
        laps = 3,
        unlockCost = 1800,
        roadHalfWidth = 7.6f,
        rewardFirst = 380,
        rewardSecond = 240,
        rewardThird = 145,
        rewardFourth = 75,
        defaultBiome = TrackBiome.ALPINE,
        weather = TrackWeather.MIST,
        surfaceSummary = "Asphalt"
    ),
    OUTBACK_CANYON(
        id = 2,
        displayName = "Outback Canyon Run",
        subtitle = "Massive 12.5 km red-rock loop mixing dirt trails and tarmacadam",
        laps = 1,
        unlockCost = 3200,
        roadHalfWidth = 9.4f,
        rewardFirst = 650,
        rewardSecond = 420,
        rewardThird = 260,
        rewardFourth = 140,
        defaultBiome = TrackBiome.CANYON,
        weather = TrackWeather.DUST_WIND,
        surfaceSummary = "Dirt + Tarmacadam",
        isEndurance = true
    ),
    HARBOR_COAST(
        id = 3,
        displayName = "Harbor Coast Highway",
        subtitle = "Sweeping 14 km coastal endurance drive under passing rain",
        laps = 1,
        unlockCost = 5000,
        roadHalfWidth = 9.6f,
        rewardFirst = 850,
        rewardSecond = 550,
        rewardThird = 340,
        rewardFourth = 180,
        defaultBiome = TrackBiome.COASTAL,
        weather = TrackWeather.LIGHT_RAIN,
        surfaceSummary = "Tarmacadam + Asphalt",
        isEndurance = true
    ),
    GLACIER_PASS(
        id = 4,
        displayName = "Glacier Pass Expedition",
        subtitle = "High-altitude 16 km snow and tarmacadam pass in snowfall",
        laps = 1,
        unlockCost = 7500,
        roadHalfWidth = 9.2f,
        rewardFirst = 1100,
        rewardSecond = 720,
        rewardThird = 450,
        rewardFourth = 240,
        defaultBiome = TrackBiome.GLACIER,
        weather = TrackWeather.SNOWFALL,
        surfaceSummary = "Snow + Tarmacadam",
        isEndurance = true
    ),
    GRAND_HORIZON(
        id = 5,
        displayName = "Grand Horizon Tour",
        subtitle = "Flagship 20 km all-surface tour through asphalt, tarmacadam, dirt, and snow",
        laps = 1,
        unlockCost = 10000,
        roadHalfWidth = 9.8f,
        rewardFirst = 1500,
        rewardSecond = 980,
        rewardThird = 620,
        rewardFourth = 320,
        defaultBiome = TrackBiome.TWILIGHT,
        weather = TrackWeather.MIST,
        surfaceSummary = "All Surfaces",
        isEndurance = true
    ),
    SANDBOX_OVAL(
        id = 99,
        displayName = "Superspeedway Testbed",
        subtitle = "Wide sandbox oval with no lap limit for physics testing",
        laps = 0,
        unlockCost = 0,
        roadHalfWidth = 14.0f,
        rewardFirst = 0,
        rewardSecond = 0,
        rewardThird = 0,
        rewardFourth = 0,
        defaultBiome = TrackBiome.SUNLIT,
        weather = TrackWeather.CLEAR,
        surfaceSummary = "Asphalt",
        isSandbox = true
    );

    fun rewardForPlace(place: Int): Int = if (isSandbox) 0 else when (place) {
        1 -> rewardFirst
        2 -> rewardSecond
        3 -> rewardThird
        else -> rewardFourth
    }

    companion object {
        val careerTracks: List<TrackId>
            get() = entries.filter { !it.isSandbox }

        fun fromId(id: Int): TrackId = careerTracks.firstOrNull { it.id == id } ?: SUNLINE_OVAL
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
    val unlockedCarIds: Set<String> = setOf(CarCatalog.STARTER_CAR_ID),
    val selectedCarId: String = CarCatalog.STARTER_CAR_ID,
    val carUpgradesById: Map<String, CarUpgradeLevels> = emptyMap(),
    val carTintArgbById: Map<String, Int> = emptyMap(),
    val steeringSensitivity: Float = 1.0f,
    val gamepadDeadzone: Float = 0.14f,
    val controls: ControlSettings = ControlSettings(),
    val graphics: GraphicsSettings = GraphicsSettings(),
    val assetSettings: AssetSettings = AssetSettings(),
    val audioSettings: AudioSettings = AudioSettings(),
    val devModeUnlocked: Boolean = false,
    val showTelemetryOverlay: Boolean = false
) {
    val activeCarSpec: CarSpec
        get() {
            val candidate = CarCatalog.getById(selectedCarId)
            return if (CarCatalog.isCarUnlocked(candidate, unlockedCarIds, devModeUnlocked)) {
                candidate
            } else {
                CarCatalog.getById(CarCatalog.STARTER_CAR_ID)
            }
        }

    fun upgradesFor(carId: String): CarUpgradeLevels = carUpgradesById[carId] ?: CarUpgradeLevels.STOCK

    fun tintFor(carId: String): Int? = carTintArgbById[carId]

    fun tpFor(carId: String): Int = CarCatalog.computeTp(CarCatalog.getById(carId), upgradesFor(carId))

    val activeTp: Int get() = tpFor(activeCarSpec.id)

    val activeClass: CarClass get() = CarCatalog.classForTp(activeTp)

    fun isCarUnlocked(carId: String): Boolean =
        CarCatalog.isCarUnlocked(CarCatalog.getById(carId), unlockedCarIds, devModeUnlocked)

    fun isTrackUnlocked(trackId: TrackId): Boolean =
        if (trackId.isSandbox) devModeUnlocked else (trackId.unlockCost == 0 || unlockedTrackIds.contains(trackId.id))
}

enum class InputMode {
    TOUCH,
    GAMEPAD,
    SENSOR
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
    val prevWheelSpin: Float = wheelSpin,
    val skinId: String = CarCatalog.STARTER_CAR_ID,
    val tintArgb: Int? = null
)

data class RenderSnapshot(
    val mode: RenderMode = RenderMode.MENU_ORBIT,
    val trackId: TrackId = TrackId.SUNLINE_OVAL,
    val biome: TrackBiome = TrackBiome.SUNLIT,
    val weather: TrackWeather = TrackWeather.CLEAR,
    val graphics: GraphicsSettings = GraphicsSettings(),
    val cars: List<CarRenderState> = emptyList(),
    val focusCarId: Int = 0,
    val garageYawDeg: Float = 28f,
    val garageCarId: String = CarCatalog.STARTER_CAR_ID,
    val garageTintArgb: Int? = null,
    val garageBodyColorArgb: Int = CarPalettes.bodyColors.first().argb,
    val garageAccentColorArgb: Int = CarPalettes.accentColors.first().argb,
    val menuTimeSec: Float = 0f,
    val interpAlpha: Float = 1f,
    val snapshotTimeNanos: Long = 0L,
    val assets: LoadedAssetSnapshot = LoadedAssetSnapshot.EMPTY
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
    val isSandbox: Boolean = false,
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
    val controlScheme: ControlScheme = ControlScheme.TOUCH,
    val touchLayout: TouchLayout = TouchLayout.LEGACY,
    val autoAccelerate: Boolean = false,
    val gamepadName: String? = null,
    val creditsEarned: Int = 0,
    val minimapCars: List<MinimapCarDot> = emptyList(),
    val results: List<RaceResultEntry> = emptyList(),
    val lanStatusBanner: String? = null,
    val showTelemetryOverlay: Boolean = false,
    val telemetry: TelemetrySnapshot = TelemetrySnapshot()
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
