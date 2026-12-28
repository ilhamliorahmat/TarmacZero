package com.example.game.model

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

enum class ElevationKind(val key: String) {
    FLAT("flat"),
    HIGHLAND("highland"),
    MESA("mesa"),
    JUNGLE("jungle"),
    BEACH("beach"),
    DESERT("desert"),
    TUNDRA("tundra");

    companion object {
        fun fromKey(raw: String?): ElevationKind {
            val clean = raw?.trim()?.lowercase(Locale.US) ?: return FLAT
            return entries.firstOrNull { it.key == clean } ?: FLAT
        }
    }
}

enum class JumpStyle(val key: String) {
    STANDARD("standard"),
    SEA_QUAY("sea_quay"),
    GORGE_PILLARS("gorge_pillars"),
    COVE_OCEAN("cove_ocean"),
    FLYOVER_ROAD("flyover_road"),
    SURAMADU_PYLONS("suramadu_pylons"),
    AQUEDUCT_STONE("aqueduct_stone"),
    CREVASSE_ICE("crevasse_ice");

    companion object {
        fun fromKey(raw: String?): JumpStyle {
            val clean = raw?.trim()?.lowercase(Locale.US) ?: return STANDARD
            return entries.firstOrNull { it.key == clean } ?: STANDARD
        }
    }
}

enum class LandmarkType(val key: String) {
    MONAS("monas"),
    BUNDARAN_HI("bundaran_hi"),
    TUGU_PAHLAWAN("tugu_pahlawan"),
    SURA_BAYA("sura_baya"),
    OASIS_BASIN("oasis_basin"),
    SKYSCRAPERS("skyscrapers"),
    COLONIAL_BUILDINGS("colonial_buildings"),
    PORT_CRANES("port_cranes"),
    CONTAINERS("containers"),
    ALPINE_CABINS("alpine_cabins"),
    LIFEGUARD_TOWERS("lifeguard_towers"),
    BEACH_UMBRELLAS("beach_umbrellas"),
    PALMS("palms"),
    HYBRID_FOREST("hybrid_forest"),
    SNOW_FOREST("snow_forest"),
    KAPOK_TREES("kapok_trees"),
    BANANA_PLANTS("banana_plants"),
    CACTI("cacti"),
    ROCKS("rocks"),
    ICE_SPIRES("ice_spires"),
    SANDSTONE_RUINS("sandstone_ruins"),
    STREETLIGHTS("streetlights"),
    MARKER_POSTS("marker_posts"),
    GANTRY_SIGN("gantry_sign"),
    FERNS("ferns");

    companion object {
        fun fromKey(raw: String?): LandmarkType? {
            val clean = raw?.trim()?.lowercase(Locale.US) ?: return null
            return entries.firstOrNull { it.key == clean }
        }
    }
}

data class TrackSurfaceZone(
    val t0: Float,
    val t1: Float,
    val surface: TrackSurface
) {
    fun sanitized(): TrackSurfaceZone = copy(
        t0 = t0.coerceIn(0f, 1f),
        t1 = t1.coerceIn(0f, 1f)
    )
}

data class TrackShortcutSpec(
    val tA: Float,
    val tB: Float,
    val surface: TrackSurface,
    val label: String = "SHORTCUT"
) {
    fun sanitized(): TrackShortcutSpec {
        val a = tA.coerceIn(0.01f, 0.98f)
        val b = tB.coerceIn(a + 0.02f, 0.99f)
        return copy(tA = a, tB = b, label = label.trim().take(28).ifEmpty { "SHORTCUT" })
    }
}

data class TrackJumpSpec(
    val launchStartT: Float,
    val gapStartT: Float,
    val gapEndT: Float,
    val landEndT: Float,
    val launchPeakY: Float,
    val landCatchY: Float,
    val airApexAddY: Float,
    val waterY: Float? = null,
    val channelHalfWidth: Float = 65f,
    val channelPerpHalf: Float = 420f,
    val badge: String = "AIR JUMP!",
    val pierColorArgb: Int = 0xFF475569.toInt(),
    val pierDepth: Float = 12f,
    val style: JumpStyle = JumpStyle.STANDARD
) {
    fun sanitized(): TrackJumpSpec {
        val ls = launchStartT.coerceIn(0.01f, 0.90f)
        val gs = gapStartT.coerceIn(ls + 0.005f, 0.93f)
        val ge = gapEndT.coerceIn(gs + 0.005f, 0.96f)
        val le = landEndT.coerceIn(ge + 0.005f, 0.99f)
        return copy(
            launchStartT = ls,
            gapStartT = gs,
            gapEndT = ge,
            landEndT = le,
            launchPeakY = launchPeakY.coerceIn(4f, 24f),
            landCatchY = landCatchY.coerceIn(3f, 24f),
            airApexAddY = airApexAddY.coerceIn(2f, 18f),
            channelHalfWidth = channelHalfWidth.coerceIn(24f, 160f),
            channelPerpHalf = channelPerpHalf.coerceIn(120f, 2400f),
            pierDepth = pierDepth.coerceIn(2f, 40f),
            badge = badge.trim().take(24).ifEmpty { "AIR JUMP!" }
        )
    }

    /**
     * Returns vertical offset added to base elevation at normalized loop coordinate [t],
     * or null when [t] sits inside the open airborne gap.
     */
    fun rampOffsetAt(t: Float): Float? {
        val nt = ((t % 1f) + 1f) % 1f
        if (nt in launchStartT..gapStartT) {
            val u = ((nt - launchStartT) / (gapStartT - launchStartT)).coerceIn(0f, 1f)
            return launchPeakY * (u * u * (3f - 2f * u))
        }
        if (nt > gapStartT && nt < gapEndT) {
            return null
        }
        if (nt in gapEndT..landEndT) {
            val u = ((nt - gapEndT) / (landEndT - gapEndT)).coerceIn(0f, 1f)
            return landCatchY * (1f - u * u * (3f - 2f * u))
        }
        return 0f
    }

    /**
     * Parabolic airborne flight arc height offset across (gapStartT..gapEndT).
     */
    fun airborneArcOffsetAt(t: Float): Float {
        val nt = ((t % 1f) + 1f) % 1f
        val span = (gapEndT - gapStartT).coerceAtLeast(0.001f)
        val u = ((nt - gapStartT) / span).coerceIn(0f, 1f)
        return (1f - u) * launchPeakY + u * landCatchY + 4f * u * (1f - u) * airApexAddY
    }
}

data class ElevationProfile(
    val kind: ElevationKind = ElevationKind.FLAT,
    val baseOffset: Float = 0f,
    val minElev: Float = 0f
) {
    fun evaluate(x: Float, z: Float, slopePct: Float): Float {
        val s = (slopePct / 24.0).coerceIn(0.25, 2.0)
        val xd = x.toDouble()
        val zd = z.toDouble()
        val raw = when (kind) {
            ElevationKind.FLAT -> baseOffset.toDouble()
            ElevationKind.HIGHLAND -> {
                val mainSummit = 375.0 * exp(-((zd + 1000.0) * (zd + 1000.0)) / (2.0 * 480.0 * 480.0))
                val eastRidge = 102.0 * exp(-(((xd - 530.0) * (xd - 530.0)) / (2.0 * 370.0 * 370.0) + ((zd + 240.0) * (zd + 240.0)) / (2.0 * 400.0 * 400.0)))
                val westShoulder = 78.0 * exp(-(((xd + 510.0) * (xd + 510.0)) / (2.0 * 370.0 * 370.0) + ((zd - 140.0) * (zd - 140.0)) / (2.0 * 390.0 * 390.0)))
                val wave = sin(xd * 0.0031) * 16.0 + cos(zd * 0.0034) * 14.0 + sin((xd - zd) * 0.0020) * 9.5
                (mainSummit + eastRidge + westShoulder + wave) * s
            }
            ElevationKind.MESA -> {
                val plateau = 365.0 * smoothstepD(380.0, -640.0, zd)
                val northRim = 72.0 * exp(-((zd + 1040.0) * (zd + 1040.0)) / (2.0 * 410.0 * 410.0))
                val canyonShelf = 52.0 * exp(-(((xd - 400.0) * (xd - 400.0)) / (2.0 * 350.0 * 350.0) + ((zd - 340.0) * (zd - 340.0)) / (2.0 * 370.0 * 370.0)))
                val wave = sin(xd * 0.0028) * 11.5 + cos(zd * 0.0031) * 10.0
                (plateau + northRim + canyonShelf + wave) * s
            }
            ElevationKind.JUNGLE -> {
                val ridge1 = 315.0 * exp(-((zd + 900.0) * (zd + 900.0)) / (2.0 * 480.0 * 480.0))
                val ridge2 = 148.0 * exp(-(((xd + 550.0) * (xd + 550.0)) / (2.0 * 390.0 * 390.0) + ((zd - 220.0) * (zd - 220.0)) / (2.0 * 440.0 * 440.0)))
                val wave = sin(xd * 0.0027) * 21.0 + cos(zd * 0.0031) * 18.0
                (ridge1 + ridge2 + wave + 24.0) * s
            }
            ElevationKind.BEACH -> {
                val headland = 142.0 * smoothstepD(160.0, -780.0, xd)
                val wave = sin(zd * 0.0025) * 12.5 * smoothstepD(140.0, -480.0, xd)
                5.5 + (headland + max(0.0, wave)) * s
            }
            ElevationKind.DESERT -> {
                val sweep = 270.0 * sin(xd * 0.00125 + zd * 0.0008) * 0.5 + 165.0
                val rolling = sin(xd * 0.0031) * 26.0 + cos(zd * 0.0028) * 24.0
                (sweep + rolling) * s
            }
            ElevationKind.TUNDRA -> {
                val peak = 350.0 * exp(-((zd + 940.0) * (zd + 940.0)) / (2.0 * 470.0 * 470.0))
                val flank = 124.0 * exp(-(((xd + 530.0) * (xd + 530.0)) / (2.0 * 390.0 * 390.0) + ((zd - 260.0) * (zd - 260.0)) / (2.0 * 420.0 * 420.0)))
                val ridge = sin(xd * 0.0029) * 18.5 + cos(zd * 0.0031) * 16.5
                (peak + flank + ridge) * s
            }
        }
        val clamped = max(minElev.toDouble(), raw)
        return if (clamped.isFinite()) clamped.toFloat() else minElev
    }

    companion object {
        fun smoothstepD(edge0: Double, edge1: Double, x: Double): Double {
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
            return t * t * (3.0 - 2.0 * t)
        }
    }
}

data class TrackPropSpec(
    val type: LandmarkType,
    val count: Int = 1,
    val minOffset: Float = 28f,
    val maxOffset: Float = 110f,
    val worldX: Float? = null,
    val worldZ: Float? = null,
    val tPos: Float? = null,
    val label: String = ""
) {
    fun sanitized(): TrackPropSpec = copy(
        count = count.coerceIn(0, 260),
        minOffset = minOffset.coerceIn(8f, 160f),
        maxOffset = maxOffset.coerceIn(minOffset.coerceIn(8f, 160f), 260f),
        label = label.trim().take(24)
    )
}

/**
 * Pure Kotlin parametric track recipe shared between built-in Highland/Sandbox
 * and downloadable schemaVersion 2 DLC packs (maps.json).
 */
data class TrackRecipe(
    val id: String,
    val numericId: Int,
    val displayName: String,
    val targetLengthM: Float = 12_000f,
    val roadHalfWidth: Float = 6.0f,
    val hasHills: Boolean = true,
    val skipEmbankments: Boolean = false,
    val seed: Int = 77,
    val defaultSlopePct: Float = 24f,
    val biome: TrackBiome = TrackBiome.HIGHLAND,
    val weather: TrackWeather = TrackWeather.LIGHT_RAIN,
    val rawPts: List<Pair<Float, Float>>,
    val surfaceZones: List<TrackSurfaceZone>,
    val shortcuts: List<TrackShortcutSpec> = emptyList(),
    val jump: TrackJumpSpec? = null,
    val elevation: ElevationProfile = ElevationProfile(),
    val scenicBase: Float = 0f,
    val scenicAmp: Float = 0f,
    val oasisX: Float? = null,
    val oasisZ: Float? = null,
    val oasisRadius: Float = 108f,
    val hasEastOcean: Boolean = false,
    val props: List<TrackPropSpec> = emptyList(),
    val isSandbox: Boolean = false
) {
    fun sanitized(): TrackRecipe = copy(
        targetLengthM = targetLengthM.coerceIn(800f, 30_000f),
        roadHalfWidth = roadHalfWidth.coerceIn(4.5f, 16f),
        defaultSlopePct = defaultSlopePct.coerceIn(5f, 40f),
        rawPts = rawPts.take(64).map { (x, z) ->
            val sx = if (x.isFinite()) x.coerceIn(-2000f, 2000f) else 0f
            val sz = if (z.isFinite()) z.coerceIn(-2000f, 2000f) else 0f
            sx to sz
        },
        surfaceZones = if (surfaceZones.isEmpty()) {
            listOf(TrackSurfaceZone(0f, 1f, TrackSurface.TARMACADAM))
        } else {
            surfaceZones.take(24).map { it.sanitized() }
        },
        shortcuts = shortcuts.take(8).map { it.sanitized() },
        jump = jump?.sanitized(),
        props = props.take(32).map { it.sanitized() }
    )

    fun isValid(): Boolean {
        if (id.isBlank() || rawPts.size < 4) return false
        if (!targetLengthM.isFinite() || targetLengthM < 500f) return false
        if (rawPts.any { (x, z) -> !x.isFinite() || !z.isFinite() }) return false
        return true
    }

    fun surfaceAt(t: Float): TrackSurface {
        val nt = ((t % 1f) + 1f) % 1f
        for (z in surfaceZones) {
            if (nt in z.t0..z.t1) return z.surface
        }
        return surfaceZones.firstOrNull()?.surface ?: TrackSurface.TARMACADAM
    }

    fun normalizedProgressLengthKm(): Float = targetLengthM / 1000f
}

/**
 * Contains STRICTLY ONLY the built-in offline APK tracks:
 * - Highland (starter career & free-play circuit)
 * - Superspeedway Testbed (Dev Mode sandbox only)
 *
 * All other 8 circuits are delivered exclusively as individual downloadable DLC packs.
 */
object BuiltInTrackRecipes {
    val HIGHLAND: TrackRecipe = TrackRecipe(
        id = "highland",
        numericId = 0,
        displayName = "Highland",
        targetLengthM = 12_000f,
        roadHalfWidth = 6.0f,
        hasHills = true,
        skipEmbankments = false,
        seed = 77,
        defaultSlopePct = 24f,
        biome = TrackBiome.HIGHLAND,
        weather = TrackWeather.LIGHT_RAIN,
        rawPts = listOf(
            -0.14f to -0.92f, 0.24f to -0.92f, 0.48f to -0.62f, 0.44f to -0.28f,
            0.20f to -0.06f, 0.42f to 0.22f, 0.48f to 0.56f, 0.22f to 0.86f,
            -0.16f to 0.88f, -0.50f to 0.70f, -0.14f to 0.44f, -0.36f to 0.16f,
            -0.50f to -0.14f, -0.34f to -0.44f, -0.18f to -0.68f, -0.04f to -0.58f
        ),
        surfaceZones = listOf(
            TrackSurfaceZone(0.00f, 0.34f, TrackSurface.TARMACADAM),
            TrackSurfaceZone(0.34f, 0.50f, TrackSurface.GRAVEL),
            TrackSurfaceZone(0.50f, 0.76f, TrackSurface.TARMACADAM),
            TrackSurfaceZone(0.76f, 0.88f, TrackSurface.GRAVEL),
            TrackSurfaceZone(0.88f, 1.00f, TrackSurface.TARMACADAM)
        ),
        shortcuts = listOf(
            TrackShortcutSpec(0.20f, 0.34f, TrackSurface.GRAVEL, "GRAVEL SHORTCUT"),
            TrackShortcutSpec(0.52f, 0.66f, TrackSurface.GRAVEL, "GRAVEL SHORTCUT"),
            TrackShortcutSpec(0.80f, 0.94f, TrackSurface.GRAVEL, "GRAVEL SHORTCUT")
        ),
        jump = null,
        elevation = ElevationProfile(kind = ElevationKind.HIGHLAND, minElev = 0f),
        scenicBase = 52f,
        scenicAmp = 62f,
        props = listOf(
            TrackPropSpec(LandmarkType.HYBRID_FOREST, count = 160, minOffset = 28f, maxOffset = 128f),
            TrackPropSpec(LandmarkType.FERNS, count = 90, minOffset = 28f, maxOffset = 75f),
            TrackPropSpec(LandmarkType.ROCKS, count = 80, minOffset = 28f, maxOffset = 105f)
        )
    )

    val SANDBOX_OVAL: TrackRecipe = TrackRecipe(
        id = "sandbox_oval",
        numericId = 99,
        displayName = "Superspeedway Testbed",
        targetLengthM = 2_400f,
        roadHalfWidth = 14.0f,
        hasHills = false,
        skipEmbankments = true,
        seed = 1,
        defaultSlopePct = 0f,
        biome = TrackBiome.HIGHLAND,
        weather = TrackWeather.CLEAR,
        rawPts = listOf(
            0f to 0f, 0f to 110f, 0f to 220f, 38f to 332f,
            120f to 392f, 240f to 392f, 322f to 332f, 360f to 220f,
            360f to 0f, 360f to -220f, 322f to -332f, 240f to -392f,
            120f to -392f, 38f to -332f, 0f to -220f, 0f to -110f
        ),
        surfaceZones = listOf(TrackSurfaceZone(0f, 1f, TrackSurface.ASPHALT)),
        shortcuts = emptyList(),
        jump = null,
        elevation = ElevationProfile(kind = ElevationKind.FLAT, baseOffset = 0f, minElev = 0f),
        isSandbox = true
    )

    val builtIn: Map<String, TrackRecipe> = mapOf(
        HIGHLAND.id to HIGHLAND,
        SANDBOX_OVAL.id to SANDBOX_OVAL
    )

    fun forTrack(id: String, dlcRecipes: Map<String, TrackRecipe> = emptyMap()): TrackRecipe? {
        return dlcRecipes[id]?.sanitized() ?: builtIn[id]
    }

    fun isAvailable(id: String, dlcRecipes: Map<String, TrackRecipe>): Boolean {
        return builtIn.containsKey(id) || dlcRecipes.containsKey(id)
    }

    fun radiansScaleHint(): Double = 2.0 * PI
}
