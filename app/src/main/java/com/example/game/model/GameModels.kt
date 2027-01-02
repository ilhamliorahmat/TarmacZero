package com.example.game.model

import com.example.game.assets.AssetSettings
import com.example.game.assets.AudioSettings
import com.example.game.assets.LoadedAssetSnapshot
import com.example.game.engine.EngineMode
import com.matrix.raceforge.core.model.MrfAsset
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
    val key: String,
    val displayName: String,
    val roadA: RGB,
    val roadB: RGB,
    val edgeLine: RGB,
    val centerLine: RGB,
    val showCenterDash: Boolean,
    val curbBlendToSurface: Float
) {
    ASPHALT("asphalt", "Asphalt", RGB(0.17f, 0.18f, 0.21f), RGB(0.20f, 0.21f, 0.24f), RGB(0.88f, 0.90f, 0.92f), RGB(0.94f, 0.95f, 0.96f), true, 0f),
    TARMACADAM("tarmacadam", "Tarmacadam", RGB(0.18f, 0.19f, 0.22f), RGB(0.22f, 0.23f, 0.26f), RGB(0.89f, 0.91f, 0.94f), RGB(0.92f, 0.70f, 0.04f), true, 0.16f),
    GRAVEL("gravel", "Pebble Gravel", RGB(0.55f, 0.48f, 0.39f), RGB(0.49f, 0.42f, 0.33f), RGB(0.42f, 0.35f, 0.27f), RGB(0.58f, 0.50f, 0.40f), false, 0.52f),
    CONCRETE("concrete", "Concrete", RGB(0.60f, 0.64f, 0.68f), RGB(0.54f, 0.58f, 0.62f), RGB(0.94f, 0.96f, 0.97f), RGB(0.28f, 0.33f, 0.41f), false, 0.08f),
    MOSSY_TARMAC("mossy_tarmac", "Mossy Tarmac", RGB(0.15f, 0.18f, 0.16f), RGB(0.19f, 0.24f, 0.19f), RGB(0.82f, 0.98f, 0.90f), RGB(0.92f, 0.70f, 0.04f), true, 0.34f),
    MUDDY_CLAY("muddy_clay", "Muddy Clay", RGB(0.36f, 0.25f, 0.16f), RGB(0.31f, 0.21f, 0.13f), RGB(0.26f, 0.18f, 0.11f), RGB(0.40f, 0.29f, 0.19f), false, 0.60f),
    COASTAL_ASPHALT("coastal_asphalt", "Coastal Asphalt", RGB(0.28f, 0.30f, 0.32f), RGB(0.32f, 0.34f, 0.36f), RGB(0.97f, 0.98f, 0.99f), RGB(0.99f, 0.94f, 0.54f), true, 0.20f),
    BOARDWALK("boardwalk", "Boardwalk", RGB(0.56f, 0.42f, 0.28f), RGB(0.49f, 0.36f, 0.23f), RGB(0.99f, 0.94f, 0.54f), RGB(0.32f, 0.22f, 0.13f), false, 0.25f),
    WET_SAND("wet_sand", "Wet Sand", RGB(0.66f, 0.55f, 0.38f), RGB(0.60f, 0.50f, 0.33f), RGB(0.54f, 0.44f, 0.29f), RGB(0.70f, 0.58f, 0.40f), false, 0.65f),
    GOLDEN_SAND("golden_sand", "Golden Sand", RGB(0.79f, 0.63f, 0.35f), RGB(0.73f, 0.57f, 0.31f), RGB(0.66f, 0.50f, 0.26f), RGB(0.84f, 0.68f, 0.40f), false, 0.72f),
    CITY_ASPHALT("city_asphalt", "City Asphalt", RGB(0.12f, 0.15f, 0.18f), RGB(0.15f, 0.18f, 0.22f), RGB(0.97f, 0.98f, 0.99f), RGB(0.98f, 0.80f, 0.08f), true, 0.0f),
    BUSWAY_ASPHALT("busway_asphalt", "Busway Corridor", RGB(0.28f, 0.13f, 0.15f), RGB(0.15f, 0.17f, 0.21f), RGB(0.98f, 0.80f, 0.08f), RGB(0.97f, 0.98f, 0.99f), true, 0.0f),
    SURABAYA_ASPHALT("surabaya_asphalt", "Port Asphalt", RGB(0.21f, 0.23f, 0.26f), RGB(0.25f, 0.27f, 0.30f), RGB(0.94f, 0.96f, 0.98f), RGB(0.96f, 0.62f, 0.04f), true, 0.08f),
    COBBLESTONE("cobblestone", "Tunjungan Brick", RGB(0.42f, 0.33f, 0.26f), RGB(0.35f, 0.29f, 0.24f), RGB(0.99f, 0.95f, 0.78f), RGB(0.54f, 0.43f, 0.34f), false, 0.28f),
    DESERT_HIGHWAY("desert_highway", "Desert Highway", RGB(0.23f, 0.22f, 0.20f), RGB(0.28f, 0.25f, 0.22f), RGB(0.99f, 0.95f, 0.78f), RGB(0.96f, 0.62f, 0.04f), true, 0.28f),
    FROST_TARMAC("frost_tarmac", "Frost Tarmac", RGB(0.20f, 0.25f, 0.30f), RGB(0.26f, 0.31f, 0.38f), RGB(0.88f, 0.95f, 1.00f), RGB(0.98f, 0.45f, 0.09f), true, 0.24f),
    SNOW_ICE("snow_ice", "Glare Ice", RGB(0.49f, 0.66f, 0.77f), RGB(0.60f, 0.75f, 0.85f), RGB(0.86f, 0.94f, 0.99f), RGB(0.75f, 0.86f, 0.94f), false, 0.45f);

    companion object {
        fun fromKey(raw: String?): TrackSurface {
            val clean = raw?.trim()?.lowercase() ?: return TARMACADAM
            return entries.firstOrNull { it.key == clean || it.name.lowercase() == clean } ?: TARMACADAM
        }
    }
}

enum class TrackWeather(
    val key: String,
    val displayName: String,
    val fogStartScale: Float,
    val fogEndScale: Float
) {
    CLEAR("none", "Clear", 1.0f, 1.0f),
    LIGHT_RAIN("rain", "Rain", 0.78f, 0.84f),
    MONSOON("monsoon", "Monsoon", 0.62f, 0.70f),
    NIGHT_RAIN("night_rain", "Night Rain", 0.68f, 0.76f),
    MIST("fog", "Mist/Fog", 0.66f, 0.74f),
    SEA_SPRAY("spray", "Sea Spray", 0.82f, 0.88f),
    DUST_WIND("dust", "Dust", 0.72f, 0.80f),
    HARBOR_HAZE("harbor_haze", "Harbor Haze", 0.76f, 0.84f),
    SANDSTORM("sandstorm", "Sandstorm", 0.56f, 0.66f),
    SNOWFALL("snow", "Snowfall", 0.64f, 0.74f);

    companion object {
        fun fromKey(raw: String?): TrackWeather {
            val clean = raw?.trim()?.lowercase() ?: return CLEAR
            return entries.firstOrNull { it.key == clean || it.name.lowercase() == clean } ?: CLEAR
        }
    }
}

enum class TrackBiome(
    val key: String,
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
    val gantryAccent: RGB,
    val waterColor: RGB = RGB(0.09f, 0.37f, 0.54f),
    val minimapAccentArgb: Int = 0xFF4ADE80.toInt(),
    val ambientSky: RGB = RGB(0.76f, 0.82f, 0.92f),
    val ambientGround: RGB = RGB(0.46f, 0.48f, 0.46f),
    val sunColor: RGB = RGB(1.00f, 0.96f, 0.88f),
    val exposure: Float = 1.12f,
    val isNight: Boolean = false
) {
    HIGHLAND(
        key = "highland", displayName = "Highland",
        sky = RGB(0.66f, 0.78f, 0.86f), fogStart = 145f, fogEnd = 560f,
        lightX = 0.42f, lightY = 0.82f, lightZ = -0.36f,
        ground = RGB(0.24f, 0.38f, 0.24f), shoulderA = RGB(0.22f, 0.35f, 0.22f), shoulderB = RGB(0.19f, 0.32f, 0.20f),
        mountainA = RGB(0.38f, 0.45f, 0.42f), mountainB = RGB(0.46f, 0.53f, 0.48f),
        foliageA = RGB(0.18f, 0.42f, 0.22f), foliageB = RGB(0.31f, 0.58f, 0.26f),
        straightCurbA = RGB(0.86f, 0.15f, 0.15f), straightCurbB = RGB(0.97f, 0.98f, 0.99f),
        cornerCurbA = RGB(0.86f, 0.15f, 0.15f), cornerCurbB = RGB(0.97f, 0.98f, 0.99f),
        pylonLamp = RGB(0.96f, 0.92f, 0.82f), gantryAccent = RGB(0.29f, 0.87f, 0.50f),
        minimapAccentArgb = 0xFF4ADE80.toInt()
    ),
    MESA(
        key = "mesa", displayName = "Mesa",
        sky = RGB(0.85f, 0.64f, 0.47f), fogStart = 140f, fogEnd = 560f,
        lightX = 0.60f, lightY = 0.68f, lightZ = -0.42f,
        ground = RGB(0.64f, 0.32f, 0.17f), shoulderA = RGB(0.58f, 0.29f, 0.15f), shoulderB = RGB(0.53f, 0.26f, 0.13f),
        mountainA = RGB(0.74f, 0.38f, 0.23f), mountainB = RGB(0.58f, 0.28f, 0.16f),
        foliageA = RGB(0.25f, 0.47f, 0.25f), foliageB = RGB(0.34f, 0.59f, 0.33f),
        straightCurbA = RGB(0.92f, 0.35f, 0.05f), straightCurbB = RGB(1.00f, 0.95f, 0.78f),
        cornerCurbA = RGB(0.92f, 0.35f, 0.05f), cornerCurbB = RGB(1.00f, 0.95f, 0.78f),
        pylonLamp = RGB(1.00f, 0.82f, 0.42f), gantryAccent = RGB(0.98f, 0.57f, 0.24f),
        minimapAccentArgb = 0xFFFB923C.toInt()
    ),
    HARBOR(
        key = "harbor", displayName = "Harbor",
        sky = RGB(0.60f, 0.70f, 0.79f), fogStart = 150f, fogEnd = 600f,
        lightX = 0.38f, lightY = 0.80f, lightZ = -0.46f,
        ground = RGB(0.24f, 0.28f, 0.32f), shoulderA = RGB(0.22f, 0.26f, 0.30f), shoulderB = RGB(0.19f, 0.23f, 0.27f),
        mountainA = RGB(0.32f, 0.38f, 0.44f), mountainB = RGB(0.42f, 0.49f, 0.56f),
        foliageA = RGB(0.85f, 0.47f, 0.02f), foliageB = RGB(0.92f, 0.70f, 0.03f),
        straightCurbA = RGB(0.01f, 0.52f, 0.78f), straightCurbB = RGB(0.89f, 0.91f, 0.94f),
        cornerCurbA = RGB(0.01f, 0.52f, 0.78f), cornerCurbB = RGB(0.89f, 0.91f, 0.94f),
        pylonLamp = RGB(0.92f, 0.96f, 1.00f), gantryAccent = RGB(0.01f, 0.52f, 0.78f),
        waterColor = RGB(0.09f, 0.37f, 0.54f),
        minimapAccentArgb = 0xFFF8FAFC.toInt()
    ),
    JUNGLE(
        key = "jungle", displayName = "Jungle",
        sky = RGB(0.42f, 0.58f, 0.50f), fogStart = 125f, fogEnd = 490f,
        lightX = 0.34f, lightY = 0.78f, lightZ = -0.52f,
        ground = RGB(0.16f, 0.36f, 0.18f), shoulderA = RGB(0.15f, 0.32f, 0.16f), shoulderB = RGB(0.13f, 0.28f, 0.14f),
        mountainA = RGB(0.22f, 0.38f, 0.26f), mountainB = RGB(0.29f, 0.48f, 0.31f),
        foliageA = RGB(0.18f, 0.48f, 0.20f), foliageB = RGB(0.32f, 0.64f, 0.26f),
        straightCurbA = RGB(0.09f, 0.64f, 0.29f), straightCurbB = RGB(1.00f, 0.94f, 0.54f),
        cornerCurbA = RGB(0.09f, 0.64f, 0.29f), cornerCurbB = RGB(1.00f, 0.94f, 0.54f),
        pylonLamp = RGB(0.92f, 1.00f, 0.90f), gantryAccent = RGB(0.13f, 0.77f, 0.37f),
        waterColor = RGB(0.12f, 0.46f, 0.40f),
        minimapAccentArgb = 0xFF22C55E.toInt(),
        ambientSky = RGB(0.70f, 0.84f, 0.78f),
        ambientGround = RGB(0.36f, 0.44f, 0.34f),
        sunColor = RGB(1.00f, 0.96f, 0.84f),
        exposure = 1.16f
    ),
    BEACH(
        key = "beach", displayName = "Beach",
        sky = RGB(0.42f, 0.72f, 0.90f), fogStart = 160f, fogEnd = 640f,
        lightX = 0.48f, lightY = 0.84f, lightZ = -0.26f,
        ground = RGB(0.84f, 0.73f, 0.50f), shoulderA = RGB(0.78f, 0.67f, 0.46f), shoulderB = RGB(0.74f, 0.63f, 0.42f),
        mountainA = RGB(0.48f, 0.60f, 0.44f), mountainB = RGB(0.64f, 0.70f, 0.50f),
        foliageA = RGB(0.20f, 0.54f, 0.22f), foliageB = RGB(0.36f, 0.70f, 0.28f),
        straightCurbA = RGB(0.05f, 0.65f, 0.91f), straightCurbB = RGB(1.00f, 0.94f, 0.54f),
        cornerCurbA = RGB(0.05f, 0.65f, 0.91f), cornerCurbB = RGB(1.00f, 0.94f, 0.54f),
        pylonLamp = RGB(1.00f, 0.95f, 0.78f), gantryAccent = RGB(0.22f, 0.74f, 0.97f),
        waterColor = RGB(0.06f, 0.60f, 0.74f),
        minimapAccentArgb = 0xFF38BDF8.toInt(),
        ambientSky = RGB(0.82f, 0.90f, 1.00f),
        ambientGround = RGB(0.54f, 0.52f, 0.44f),
        sunColor = RGB(1.00f, 0.96f, 0.86f),
        exposure = 1.14f
    ),
    JAKARTA(
        key = "jakarta", displayName = "Jakarta",
        sky = RGB(0.11f, 0.15f, 0.26f), fogStart = 125f, fogEnd = 490f,
        lightX = -0.35f, lightY = 0.70f, lightZ = -0.62f,
        ground = RGB(0.24f, 0.27f, 0.33f), shoulderA = RGB(0.22f, 0.25f, 0.30f), shoulderB = RGB(0.19f, 0.22f, 0.27f),
        mountainA = RGB(0.18f, 0.24f, 0.36f), mountainB = RGB(0.24f, 0.32f, 0.46f),
        foliageA = RGB(0.18f, 0.38f, 0.26f), foliageB = RGB(0.26f, 0.50f, 0.34f),
        straightCurbA = RGB(0.96f, 0.62f, 0.04f), straightCurbB = RGB(0.14f, 0.18f, 0.26f),
        cornerCurbA = RGB(0.96f, 0.62f, 0.04f), cornerCurbB = RGB(0.14f, 0.18f, 0.26f),
        pylonLamp = RGB(1.00f, 0.82f, 0.42f), gantryAccent = RGB(0.98f, 0.82f, 0.16f),
        waterColor = RGB(0.06f, 0.30f, 0.50f),
        minimapAccentArgb = 0xFFFACC15.toInt(),
        ambientSky = RGB(0.46f, 0.54f, 0.74f),
        ambientGround = RGB(0.30f, 0.29f, 0.34f),
        sunColor = RGB(0.76f, 0.84f, 1.00f),
        exposure = 1.24f,
        isNight = true
    ),
    SURABAYA(
        key = "surabaya", displayName = "Surabaya",
        sky = RGB(0.85f, 0.58f, 0.35f), fogStart = 135f, fogEnd = 560f,
        lightX = 0.66f, lightY = 0.56f, lightZ = -0.48f,
        ground = RGB(0.39f, 0.41f, 0.43f), shoulderA = RGB(0.35f, 0.37f, 0.39f), shoulderB = RGB(0.32f, 0.34f, 0.36f),
        mountainA = RGB(0.45f, 0.37f, 0.32f), mountainB = RGB(0.58f, 0.48f, 0.38f),
        foliageA = RGB(0.30f, 0.49f, 0.25f), foliageB = RGB(0.60f, 0.31f, 0.20f),
        straightCurbA = RGB(0.92f, 0.35f, 0.05f), straightCurbB = RGB(1.00f, 0.95f, 0.78f),
        cornerCurbA = RGB(0.92f, 0.35f, 0.05f), cornerCurbB = RGB(1.00f, 0.95f, 0.78f),
        pylonLamp = RGB(1.00f, 0.89f, 0.71f), gantryAccent = RGB(0.98f, 0.75f, 0.14f),
        waterColor = RGB(0.10f, 0.37f, 0.48f),
        minimapAccentArgb = 0xFFFBBF24.toInt()
    ),
    DESERT(
        key = "desert", displayName = "Desert",
        sky = RGB(0.81f, 0.67f, 0.45f), fogStart = 105f, fogEnd = 450f,
        lightX = 0.58f, lightY = 0.74f, lightZ = -0.34f,
        ground = RGB(0.76f, 0.60f, 0.33f), shoulderA = RGB(0.72f, 0.55f, 0.30f), shoulderB = RGB(0.68f, 0.51f, 0.27f),
        mountainA = RGB(0.72f, 0.52f, 0.30f), mountainB = RGB(0.64f, 0.44f, 0.24f),
        foliageA = RGB(0.24f, 0.52f, 0.22f), foliageB = RGB(0.36f, 0.60f, 0.26f),
        straightCurbA = RGB(0.92f, 0.70f, 0.03f), straightCurbB = RGB(0.47f, 0.21f, 0.06f),
        cornerCurbA = RGB(0.92f, 0.70f, 0.03f), cornerCurbB = RGB(0.47f, 0.21f, 0.06f),
        pylonLamp = RGB(1.00f, 0.88f, 0.52f), gantryAccent = RGB(0.99f, 0.88f, 0.28f),
        waterColor = RGB(0.05f, 0.55f, 0.66f),
        minimapAccentArgb = 0xFFFDE047.toInt()
    ),
    TUNDRA(
        key = "tundra", displayName = "Tundra",
        sky = RGB(0.61f, 0.71f, 0.80f), fogStart = 105f, fogEnd = 460f,
        lightX = -0.44f, lightY = 0.70f, lightZ = 0.52f,
        ground = RGB(0.70f, 0.79f, 0.85f), shoulderA = RGB(0.64f, 0.73f, 0.81f), shoulderB = RGB(0.58f, 0.68f, 0.77f),
        mountainA = RGB(0.48f, 0.62f, 0.74f), mountainB = RGB(0.78f, 0.87f, 0.94f),
        foliageA = RGB(0.23f, 0.39f, 0.35f), foliageB = RGB(0.68f, 0.80f, 0.88f),
        straightCurbA = RGB(0.01f, 0.52f, 0.78f), straightCurbB = RGB(0.95f, 0.96f, 0.98f),
        cornerCurbA = RGB(0.01f, 0.52f, 0.78f), cornerCurbB = RGB(0.95f, 0.96f, 0.98f),
        pylonLamp = RGB(0.88f, 0.95f, 1.00f), gantryAccent = RGB(0.73f, 0.90f, 0.99f),
        waterColor = RGB(0.05f, 0.29f, 0.43f),
        minimapAccentArgb = 0xFFBAE6FD.toInt()
    );

    companion object {
        fun fromKey(raw: String?): TrackBiome {
            val clean = raw?.trim()?.lowercase() ?: return HIGHLAND
            return entries.firstOrNull { it.key == clean || it.name.lowercase() == clean } ?: HIGHLAND
        }
    }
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
    val activeBiome: String = "Highland"
)

enum class TrackId(
    val id: Int,
    val slug: String,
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
    val surfaceSummary: String = "Tarmacadam",
    val hasJump: Boolean = false,
    val isBuiltIn: Boolean = false,
    val dlcPackId: String? = null,
    val isEndurance: Boolean = true,
    val isSandbox: Boolean = false
) {
    HIGHLAND(
        id = 0, slug = "highland",
        displayName = "Highland",
        subtitle = "12 km alpine circuit with rain, gravel shortcuts, and summit climbs",
        laps = 1, unlockCost = 0, roadHalfWidth = 6.0f,
        rewardFirst = 320, rewardSecond = 210, rewardThird = 130, rewardFourth = 70,
        defaultBiome = TrackBiome.HIGHLAND, weather = TrackWeather.LIGHT_RAIN,
        surfaceSummary = "Tarmacadam + Gravel", isBuiltIn = true, dlcPackId = null
    ),
    MESA(
        id = 1, slug = "mesa",
        displayName = "Mesa",
        subtitle = "12 km red sandstone canyon plateaus, dust gusts, and gravel cuts",
        laps = 1, unlockCost = 1200, roadHalfWidth = 6.0f,
        rewardFirst = 450, rewardSecond = 295, rewardThird = 180, rewardFourth = 95,
        defaultBiome = TrackBiome.MESA, weather = TrackWeather.DUST_WIND,
        surfaceSummary = "Tarmacadam + Gravel", dlcPackId = "map_mesa"
    ),
    HARBOR(
        id = 2, slug = "harbor",
        displayName = "Harbor",
        subtitle = "12 km flat container port loop with split-quay Sea Jump",
        laps = 1, unlockCost = 2000, roadHalfWidth = 6.0f,
        rewardFirst = 580, rewardSecond = 380, rewardThird = 230, rewardFourth = 125,
        defaultBiome = TrackBiome.HARBOR, weather = TrackWeather.MIST,
        surfaceSummary = "Concrete + Tarmacadam", hasJump = true, dlcPackId = "map_harbor"
    ),
    BEACH(
        id = 3, slug = "beach",
        displayName = "Beach",
        subtitle = "12 km coastal headlands, timber boardwalk, and turquoise Cove Jump",
        laps = 1, unlockCost = 2800, roadHalfWidth = 6.0f,
        rewardFirst = 720, rewardSecond = 470, rewardThird = 290, rewardFourth = 155,
        defaultBiome = TrackBiome.BEACH, weather = TrackWeather.SEA_SPRAY,
        surfaceSummary = "Coastal Asphalt + Boardwalk", hasJump = true, dlcPackId = "map_beach"
    ),
    JUNGLE(
        id = 4, slug = "jungle",
        displayName = "Jungle",
        subtitle = "12 km monsoon rainforest ridges, mud trails, and river Gorge Jump",
        laps = 1, unlockCost = 3600, roadHalfWidth = 6.0f,
        rewardFirst = 860, rewardSecond = 560, rewardThird = 345, rewardFourth = 185,
        defaultBiome = TrackBiome.JUNGLE, weather = TrackWeather.MONSOON,
        surfaceSummary = "Mossy Tarmac + Muddy Clay", hasJump = true, dlcPackId = "map_jungle"
    ),
    DESERT(
        id = 5, slug = "desert",
        displayName = "Desert",
        subtitle = "12 km golden dunes in sandstorm with oasis basin and Aqueduct Jump",
        laps = 1, unlockCost = 4500, roadHalfWidth = 6.0f,
        rewardFirst = 1020, rewardSecond = 665, rewardThird = 410, rewardFourth = 220,
        defaultBiome = TrackBiome.DESERT, weather = TrackWeather.SANDSTORM,
        surfaceSummary = "Desert Highway + Golden Sand", hasJump = true, dlcPackId = "map_desert"
    ),
    TUNDRA(
        id = 6, slug = "tundra",
        displayName = "Tundra",
        subtitle = "12 km glacial pass in snowfall with glare-ice cuts and Crevasse Jump",
        laps = 1, unlockCost = 5500, roadHalfWidth = 6.0f,
        rewardFirst = 1200, rewardSecond = 780, rewardThird = 480, rewardFourth = 260,
        defaultBiome = TrackBiome.TUNDRA, weather = TrackWeather.SNOWFALL,
        surfaceSummary = "Frost Tarmac + Glare Ice", hasJump = true, dlcPackId = "map_tundra"
    ),
    SURABAYA(
        id = 7, slug = "surabaya",
        displayName = "Surabaya",
        subtitle = "12 km golden-hour port city with heritage brick and Suramadu Jump",
        laps = 1, unlockCost = 6800, roadHalfWidth = 6.0f,
        rewardFirst = 1420, rewardSecond = 925, rewardThird = 570, rewardFourth = 305,
        defaultBiome = TrackBiome.SURABAYA, weather = TrackWeather.HARBOR_HAZE,
        surfaceSummary = "Port Asphalt + Brick", hasJump = true, dlcPackId = "map_surabaya"
    ),
    JAKARTA(
        id = 8, slug = "jakarta",
        displayName = "Jakarta",
        subtitle = "12 km rainy dusk metropolis with busway corridor and Flyover Jump",
        laps = 1, unlockCost = 8500, roadHalfWidth = 6.0f,
        rewardFirst = 1680, rewardSecond = 1095, rewardThird = 675, rewardFourth = 360,
        defaultBiome = TrackBiome.JAKARTA, weather = TrackWeather.NIGHT_RAIN,
        surfaceSummary = "City Asphalt + Busway", hasJump = true, dlcPackId = "map_jakarta"
    ),
    SANDBOX_OVAL(
        id = 99, slug = "sandbox_oval",
        displayName = "Superspeedway Testbed",
        subtitle = "Wide sandbox oval with no lap limit for physics testing",
        laps = 0, unlockCost = 0, roadHalfWidth = 14.0f,
        rewardFirst = 0, rewardSecond = 0, rewardThird = 0, rewardFourth = 0,
        defaultBiome = TrackBiome.HIGHLAND, weather = TrackWeather.CLEAR,
        surfaceSummary = "Asphalt", isBuiltIn = true, dlcPackId = null,
        isEndurance = false, isSandbox = true
    );

    fun rewardForPlace(place: Int): Int = if (isSandbox) 0 else when (place) {
        1 -> rewardFirst
        2 -> rewardSecond
        3 -> rewardThird
        else -> rewardFourth
    }

    fun isDataInstalled(installedMapSlugs: Set<String>): Boolean =
        isBuiltIn || installedMapSlugs.contains(slug)

    companion object {
        val careerTracks: List<TrackId>
            get() = entries.filter { !it.isSandbox }

        val dlcTracks: List<TrackId>
            get() = entries.filter { !it.isBuiltIn && !it.isSandbox }

        fun fromId(id: Int): TrackId = careerTracks.firstOrNull { it.id == id } ?: HIGHLAND

        fun fromSlug(slug: String?): TrackId? {
            val clean = slug?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.slug == clean }
        }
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
    val unlockedTrackIds: Set<Int> = setOf(TrackId.HIGHLAND.id),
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
    val showTelemetryOverlay: Boolean = false,
    val engineMode: EngineMode = EngineMode.MATRIX_ENGINE
) {
    val effectiveEngineMode: EngineMode
        get() = EngineMode.resolveEffective(engineMode, devModeUnlocked)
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
    val trackId: TrackId = TrackId.HIGHLAND,
    val biome: TrackBiome = TrackBiome.HIGHLAND,
    val weather: TrackWeather = TrackWeather.LIGHT_RAIN,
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
    val assets: LoadedAssetSnapshot = LoadedAssetSnapshot.EMPTY,
    val slopePct: Float? = null,
    val engineMode: EngineMode = EngineMode.MATRIX_ENGINE,
    val matrixWorld: MrfAsset? = null,
    val matrixVehicle: MrfAsset? = null,
    val matrixProps: Map<String, MrfAsset> = emptyMap(),
    val matrixRevision: Int = 0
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
    val trackId: TrackId = TrackId.HIGHLAND,
    val weather: TrackWeather = TrackWeather.CLEAR,
    val isSandbox: Boolean = false,
    val isLanRace: Boolean = false,
    val countdownValue: Int = 3,
    val speedKmh: Int = 0,
    val maxSpeedKmh: Int = 185,
    val lap: Int = 1,
    val totalLaps: Int = 1,
    val position: Int = 1,
    val totalCars: Int = 4,
    val currentLapMs: Long = 0L,
    val bestLapMs: Long? = null,
    val totalRaceMs: Long = 0L,
    val wrongWay: Boolean = false,
    val drifting: Boolean = false,
    val airborne: Boolean = false,
    val activeSurfaceLabel: String = "",
    val jumpBadge: String? = null,
    val shortcutActive: Boolean = false,
    val offTrackMeters: Float = 0f,
    val offTrackPenaltyPct: Int = 0,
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
    val selectedTrack: TrackId = TrackId.HIGHLAND,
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
