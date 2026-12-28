package com.example.game.model

import kotlin.math.abs

enum class CarBodyStyle(val key: String) {
    COUPE("coupe"),
    HATCHBACK("hatchback"),
    VAN("van"),
    OFFROAD_4X4("offroad_4x4"),
    TACTICAL_SUV("tactical_suv"),
    MUSCLE("muscle"),
    INTERCEPTOR("interceptor"),
    SUPERCAR("supercar");

    companion object {
        fun fromKey(raw: String?): CarBodyStyle {
            val clean = raw?.trim()?.lowercase() ?: return COUPE
            return entries.firstOrNull { it.key == clean } ?: COUPE
        }
    }
}

/**
 * Pure parametric recipe describing a procedural vehicle silhouette and exact wheel geometry.
 * Safely clamped so downloaded JSON data packs can never inject NaN or out-of-bounds shapes.
 */
data class ProceduralCarBlueprint(
    val carId: String,
    val style: CarBodyStyle = CarBodyStyle.COUPE,
    val lengthM: Float = 4.20f,
    val widthM: Float = 1.84f,
    val chassisHeightM: Float = 0.42f,
    val groundClearanceM: Float = 0.22f,
    val cabinHeightM: Float = 0.40f,
    val cabinLengthRatio: Float = 0.40f,
    val cabinOffsetZRatio: Float = -0.04f,
    val hoodLengthRatio: Float = 0.34f,
    val wheelRadiusM: Float = 0.33f,
    val wheelWidthM: Float = 0.22f,
    val wheelbaseRatio: Float = 0.60f,
    val hasRearWing: Boolean = true,
    val hasRoofRack: Boolean = false,
    val hasBullBar: Boolean = false,
    val hasLightBar: Boolean = false
) {
    fun sanitized(): ProceduralCarBlueprint {
        fun safe(v: Float, min: Float, max: Float, fallback: Float): Float {
            if (!v.isFinite()) return fallback
            return v.coerceIn(min, max)
        }
        return copy(
            lengthM = safe(lengthM, 3.45f, 5.10f, 4.20f),
            widthM = safe(widthM, 1.56f, 2.24f, 1.84f),
            chassisHeightM = safe(chassisHeightM, 0.30f, 0.78f, 0.42f),
            groundClearanceM = safe(groundClearanceM, 0.14f, 0.48f, 0.22f),
            cabinHeightM = safe(cabinHeightM, 0.28f, 0.78f, 0.40f),
            cabinLengthRatio = safe(cabinLengthRatio, 0.26f, 0.80f, 0.40f),
            cabinOffsetZRatio = safe(cabinOffsetZRatio, -0.26f, 0.18f, -0.04f),
            hoodLengthRatio = safe(hoodLengthRatio, 0.10f, 0.44f, 0.34f),
            wheelRadiusM = safe(wheelRadiusM, 0.26f, 0.48f, 0.33f),
            wheelWidthM = safe(wheelWidthM, 0.16f, 0.34f, 0.22f),
            wheelbaseRatio = safe(wheelbaseRatio, 0.50f, 0.74f, 0.60f)
        )
    }

    fun wheelAnchors(): List<CarWheelAnchor> {
        val halfTrack = (widthM * 0.5f - wheelWidthM * 0.64f).coerceAtLeast(0.55f)
        val halfWb = (lengthM * wheelbaseRatio * 0.5f).coerceAtLeast(0.95f)
        val wy = wheelRadiusM
        return listOf(
            CarWheelAnchor(halfTrack, wy, halfWb, isFront = true),
            CarWheelAnchor(-halfTrack, wy, halfWb, isFront = true),
            CarWheelAnchor(halfTrack, wy, -halfWb, isFront = false),
            CarWheelAnchor(-halfTrack, wy, -halfWb, isFront = false)
        )
    }

    fun computeFootprintHalfExtents(): Pair<Float, Float> {
        val flareExtra = when (style) {
            CarBodyStyle.OFFROAD_4X4, CarBodyStyle.TACTICAL_SUV -> 0.10f
            CarBodyStyle.MUSCLE, CarBodyStyle.SUPERCAR -> 0.08f
            else -> 0.05f
        }
        val wheelOuter = (widthM * 0.5f - wheelWidthM * 0.64f) + wheelWidthM * 0.5f
        val halfW = maxOf(widthM * 0.5f + flareExtra, wheelOuter)
        val barExtra = if (hasBullBar) 0.14f else 0.06f
        val halfL = lengthM * 0.5f + barExtra
        return halfW to halfL
    }

    fun hasValidDimensions(): Boolean {
        val nums = floatArrayOf(
            lengthM, widthM, chassisHeightM, groundClearanceM,
            cabinHeightM, cabinLengthRatio, cabinOffsetZRatio,
            hoodLengthRatio, wheelRadiusM, wheelWidthM, wheelbaseRatio
        )
        return nums.all { it.isFinite() && abs(it) < 100f } &&
            lengthM in 3.45f..5.10f &&
            widthM in 1.56f..2.24f &&
            wheelRadiusM in 0.26f..0.48f
    }
}

object ProceduralCarBlueprints {
    val STARTER_BLUEPRINT: ProceduralCarBlueprint = ProceduralCarBlueprint(
        carId = CarCatalog.STARTER_CAR_ID,
        style = CarBodyStyle.COUPE,
        lengthM = 4.20f,
        widthM = 1.84f,
        chassisHeightM = 0.42f,
        groundClearanceM = 0.24f,
        cabinHeightM = 0.40f,
        cabinLengthRatio = 0.40f,
        cabinOffsetZRatio = -0.04f,
        hoodLengthRatio = 0.35f,
        wheelRadiusM = 0.33f,
        wheelWidthM = 0.22f,
        wheelbaseRatio = 0.60f,
        hasRearWing = true
    )

    // Strictly only the basic starter car is packed inside the APK.
    // All other car blueprints are delivered exclusively as individual downloadable DLC packs.
    val builtIn: Map<String, ProceduralCarBlueprint> = mapOf(
        CarCatalog.STARTER_CAR_ID to STARTER_BLUEPRINT
    )

    fun forCar(carId: String, overrides: Map<String, ProceduralCarBlueprint> = emptyMap()): ProceduralCarBlueprint {
        return overrides[carId]?.sanitized()
            ?: builtIn[carId]
            ?: STARTER_BLUEPRINT
    }

    fun isAvailable(carId: String, dlcBlueprints: Map<String, ProceduralCarBlueprint>): Boolean {
        return carId == CarCatalog.STARTER_CAR_ID || dlcBlueprints.containsKey(carId)
    }
}
