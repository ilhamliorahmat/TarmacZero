package com.example.game.model

enum class CarClass(
    val code: String,
    val displayName: String,
    val minTp: Int,
    val maxTp: Int,
    val rewardMultiplier: Float,
    val upgradeCostMultiplier: Float,
    val comingSoon: Boolean = false
) {
    E("E", "Class E", 400, 699, 1.00f, 1.0f),
    D("D", "Class D", 700, 999, 1.25f, 1.6f),
    C("C", "Class C", 1000, 1349, 1.55f, 2.5f),
    B("B", "Class B", 1350, 1749, 1.90f, 4.0f),
    A("A", "Class A", 1750, 2199, 2.30f, 5.5f, comingSoon = true),
    S("S", "Class S", 2200, 2699, 2.80f, 7.0f, comingSoon = true),
    SS("SS", "Class SS", 2700, 3199, 3.40f, 9.0f, comingSoon = true),
    SS_PLUS("SS+", "Class SS+", 3200, 9999, 4.00f, 12.0f, comingSoon = true);

    companion object {
        val activeClasses: List<CarClass> get() = entries.filter { !it.comingSoon }

        fun forTp(tp: Int): CarClass = entries.firstOrNull { tp in it.minTp..it.maxTp } ?: when {
            tp < E.minTp -> E
            else -> SS_PLUS
        }
    }
}

enum class CarUpgradeType(val label: String, val maxLevel: Int = 5) {
    ENGINE("Engine"),
    TURBO("Turbo"),
    TIRES("Tires"),
    BRAKES("Brakes")
}

data class CarUpgradeLevels(
    val engine: Int = 0,
    val turbo: Int = 0,
    val tires: Int = 0,
    val brakes: Int = 0
) {
    fun levelOf(type: CarUpgradeType): Int = when (type) {
        CarUpgradeType.ENGINE -> engine
        CarUpgradeType.TURBO -> turbo
        CarUpgradeType.TIRES -> tires
        CarUpgradeType.BRAKES -> brakes
    }.coerceIn(0, type.maxLevel)

    fun withLevel(type: CarUpgradeType, newLevel: Int): CarUpgradeLevels {
        val clamped = newLevel.coerceIn(0, type.maxLevel)
        return when (type) {
            CarUpgradeType.ENGINE -> copy(engine = clamped)
            CarUpgradeType.TURBO -> copy(turbo = clamped)
            CarUpgradeType.TIRES -> copy(tires = clamped)
            CarUpgradeType.BRAKES -> copy(brakes = clamped)
        }
    }

    fun toCompactString(): String = "$engine,$turbo,$tires,$brakes"

    companion object {
        val STOCK = CarUpgradeLevels(0, 0, 0, 0)

        fun fromCompactString(raw: String?): CarUpgradeLevels {
            if (raw.isNullOrBlank()) return STOCK
            val parts = raw.split(",")
            if (parts.size != 4) return STOCK
            return CarUpgradeLevels(
                engine = parts[0].toIntOrNull()?.coerceIn(0, 5) ?: 0,
                turbo = parts[1].toIntOrNull()?.coerceIn(0, 5) ?: 0,
                tires = parts[2].toIntOrNull()?.coerceIn(0, 5) ?: 0,
                brakes = parts[3].toIntOrNull()?.coerceIn(0, 5) ?: 0
            )
        }
    }
}

data class CarWheelAnchor(
    val x: Float,
    val y: Float,
    val z: Float,
    val isFront: Boolean
)

data class CarSpec(
    val id: String,
    val displayName: String,
    val baseTp: Int,
    val maxTp: Int,
    val priceCredits: Int,
    val character: String,
    val isProceduralStarter: Boolean = false,
    val isReserved: Boolean = false,
    val isDevUnlockOnly: Boolean = false,
    val topSpeedBias: Float = 1.0f,
    val accelBias: Float = 1.0f,
    val gripBias: Float = 1.0f,
    val brakeBias: Float = 1.0f,
    val cornerSpeedBleed: Float = 0.0f
) {
    val baseClass: CarClass get() = CarClass.forTp(baseTp)
    val isBuiltIn: Boolean get() = id == CarCatalog.STARTER_CAR_ID
    val dlcPackId: String? get() = if (isBuiltIn) null else "car_$id"
    fun isDataInstalled(installedCarIds: Set<String>): Boolean =
        isBuiltIn || installedCarIds.contains(id)
}

object CarCatalog {
    const val STARTER_CAR_ID = "tarmac_wheelers"
    const val MAX_CREDITS_CAP = 9_999_999
    private val BASE_STEP_COSTS = intArrayOf(160, 260, 400, 600, 850)

    val allCars: List<CarSpec> = listOf(
        CarSpec(
            id = STARTER_CAR_ID,
            displayName = "Tarmac Wheelers",
            baseTp = 400,
            maxTp = 750,
            priceCredits = 0,
            character = "Balanced Start",
            isProceduralStarter = true,
            topSpeedBias = 1.00f,
            accelBias = 1.00f,
            gripBias = 1.00f,
            brakeBias = 1.00f
        ),
        CarSpec(
            id = "monda_city",
            displayName = "Monda City",
            baseTp = 450,
            maxTp = 780,
            priceCredits = 1200,
            character = "Nimble, soft top speed",
            topSpeedBias = 0.93f,
            accelBias = 1.06f,
            gripBias = 1.12f,
            brakeBias = 1.04f
        ),
        CarSpec(
            id = "folkscart_van",
            displayName = "FolksCart Van",
            baseTp = 510,
            maxTp = 800,
            priceCredits = 1500,
            character = "Stable grip, slow start",
            topSpeedBias = 0.98f,
            accelBias = 0.86f,
            gripBias = 1.15f,
            brakeBias = 1.06f
        ),
        CarSpec(
            id = "sheep_trail",
            displayName = "Sheep Trail 4X4",
            baseTp = 710,
            maxTp = 1025,
            priceCredits = 2200,
            character = "High grip & brakes",
            topSpeedBias = 0.95f,
            accelBias = 1.00f,
            gripBias = 1.22f,
            brakeBias = 1.24f
        ),
        CarSpec(
            id = "baguette_street",
            displayName = "Baguette Motors Street",
            baseTp = 800,
            maxTp = 1200,
            priceCredits = 2750,
            character = "Clean all-rounder aerodynamic",
            topSpeedBias = 1.06f,
            accelBias = 1.02f,
            gripBias = 1.06f,
            brakeBias = 1.04f
        ),
        CarSpec(
            id = "maung_tactical",
            displayName = "Maung Tactical",
            baseTp = 950,
            maxTp = 1300,
            priceCredits = 3500,
            character = "Heavy grip, heavy brake, steady momentum",
            topSpeedBias = 0.97f,
            accelBias = 0.96f,
            gripBias = 1.24f,
            brakeBias = 1.26f
        ),
        CarSpec(
            id = "murrika_marro",
            displayName = "Murrika Marro",
            baseTp = 1020,
            maxTp = 1400,
            priceCredits = 5800,
            character = "Strong accel, hard on straights, slows in turns",
            topSpeedBias = 1.09f,
            accelBias = 1.20f,
            gripBias = 0.94f,
            brakeBias = 0.95f,
            cornerSpeedBleed = 0.42f
        ),
        CarSpec(
            id = "polvec",
            displayName = "PolVec",
            baseTp = 1020,
            maxTp = 1600,
            priceCredits = 0,
            character = "Strong accel, strong maneuverability",
            isDevUnlockOnly = true,
            topSpeedBias = 1.08f,
            accelBias = 1.18f,
            gripBias = 1.18f,
            brakeBias = 1.16f
        ),
        // Reserved procedural blueprints, unavailable in Garage for now
        CarSpec(
            id = "rally",
            displayName = "Rally",
            baseTp = 1100,
            maxTp = 1500,
            priceCredits = 0,
            character = "Reserved for future update",
            isReserved = true
        ),
        CarSpec(
            id = "lamb",
            displayName = "Lamb",
            baseTp = 1450,
            maxTp = 1850,
            priceCredits = 0,
            character = "Reserved for future update",
            isReserved = true
        ),
        CarSpec(
            id = "italia",
            displayName = "Italia",
            baseTp = 1500,
            maxTp = 1900,
            priceCredits = 0,
            character = "Reserved for future update",
            isReserved = true
        ),
        CarSpec(
            id = "ghini",
            displayName = "Ghini",
            baseTp = 1550,
            maxTp = 1950,
            priceCredits = 0,
            character = "Reserved for future update",
            isReserved = true
        ),
        CarSpec(
            id = "fenyr",
            displayName = "Fenyr",
            baseTp = 1650,
            maxTp = 2050,
            priceCredits = 0,
            character = "Reserved for future update",
            isReserved = true
        )
    )

    val garageCars: List<CarSpec> get() = allCars.filter { !it.isReserved }

    private val byId: Map<String, CarSpec> = allCars.associateBy { it.id }

    fun getById(id: String?): CarSpec = byId[id] ?: byId.getValue(STARTER_CAR_ID)

    fun isCarUnlocked(car: CarSpec, unlockedCarIds: Set<String>, devModeUnlocked: Boolean): Boolean {
        if (car.isReserved) return false
        if (car.id == STARTER_CAR_ID) return true
        if (car.isDevUnlockOnly) return devModeUnlocked
        return unlockedCarIds.contains(car.id)
    }

    /**
     * Deterministic Tune Points (TP) for a car and its 4 upgrade stats (0..5 each).
     * Weighted 6/6/5/3 => max weight = 100. Exact baseTp at all 0, exact maxTp at all 5.
     */
    fun computeTp(spec: CarSpec, upgrades: CarUpgradeLevels): Int {
        val span = (spec.maxTp - spec.baseTp).coerceAtLeast(0)
        val e = upgrades.engine.coerceIn(0, 5)
        val t = upgrades.turbo.coerceIn(0, 5)
        val g = upgrades.tires.coerceIn(0, 5)
        val b = upgrades.brakes.coerceIn(0, 5)
        val weight = e * 6 + t * 6 + g * 5 + b * 3
        return spec.baseTp + (span * weight + 50) / 100
    }

    fun classForTp(tp: Int): CarClass = CarClass.forTp(tp)

    /**
     * Purchase cost to upgrade from [currentLevel] (0..4) to currentLevel + 1.
     * Anchored to the car's base class multiplier so downgrades never permit refund arbitrage.
     */
    fun upgradeCost(spec: CarSpec, currentLevel: Int): Int {
        if (currentLevel !in 0..4) return 0
        val raw = (BASE_STEP_COSTS[currentLevel] * spec.baseClass.upgradeCostMultiplier).toInt()
        return (raw / 10) * 10
    }

    /**
     * Truncated sell refund (25% integer math) when downgrading from [currentLevel] (1..5) to currentLevel - 1.
     */
    fun downgradeRefund(spec: CarSpec, currentLevel: Int): Int {
        if (currentLevel !in 1..5) return 0
        return upgradeCost(spec, currentLevel - 1) / 4
    }

    fun rewardForRace(trackId: TrackId, place: Int, activeTp: Int): Int {
        if (trackId.isSandbox) return 0
        val base = trackId.rewardForPlace(place)
        val mult = classForTp(activeTp).rewardMultiplier
        return ((base * mult).toInt() / 5) * 5
    }

    /**
     * Returns AI opponent specs & matched target TP strictly inside the player's class window.
     * Shuffles eligible installed cars per race and prioritizes distinct models other than [excludeCarId].
     */
    fun matchAiOpponents(
        playerTp: Int,
        count: Int = 3,
        installedPackCarIds: Set<String> = emptySet(),
        excludeCarId: String? = null,
        random: kotlin.random.Random = kotlin.random.Random.Default
    ): List<Pair<CarSpec, Int>> {
        if (count <= 0) return emptyList()
        val playerClass = classForTp(playerTp)
        val installedCars = garageCars.filter { car ->
            !car.isDevUnlockOnly && car.isDataInstalled(installedPackCarIds)
        }.ifEmpty { listOf(getById(STARTER_CAR_ID)) }

        val strictClassPool = installedCars.filter { it.baseClass == playerClass }
        val overlapPool = installedCars.filter { car ->
            car.baseClass != playerClass && car.maxTp >= playerClass.minTp && car.baseTp <= playerClass.maxTp
        }

        val orderedUnique = buildList {
            addAll(strictClassPool.filter { it.id != excludeCarId }.shuffled(random))
            addAll(strictClassPool.filter { it.id == excludeCarId }.shuffled(random))
            addAll(overlapPool.filter { it.id != excludeCarId }.shuffled(random))
            addAll(overlapPool.filter { it.id == excludeCarId }.shuffled(random))
            if (isEmpty()) {
                addAll(installedCars.filter { it.id != excludeCarId }.shuffled(random))
                addAll(installedCars.filter { it.id == excludeCarId }.shuffled(random))
            }
        }

        val offsets = listOf(-35, -5, 25).shuffled(random)
        return List(count) { idx ->
            val spec = orderedUnique[idx % orderedUnique.size]
            val rawTarget = (playerTp + offsets[idx % offsets.size])
                .coerceIn(playerClass.minTp, playerClass.maxTp)
            spec to rawTarget
        }
    }

    val tintSwatches: List<CarPaintOption> = listOf(
        CarPaintOption("Flame Orange", 0xFFFF5F15.toInt()),
        CarPaintOption("Signal Red", 0xFFD92B2B.toInt()),
        CarPaintOption("Cobalt Blue", 0xFF1E6BD6.toInt()),
        CarPaintOption("Emerald", 0xFF1B9E6B.toInt()),
        CarPaintOption("Solar Gold", 0xFFEAB308.toInt()),
        CarPaintOption("Ice Cyan", 0xFF38BDF8.toInt())
    )
}
