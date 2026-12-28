package com.example.game.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.game.assets.AssetSettings
import com.example.game.assets.AudioSettings
import com.example.game.model.CarCatalog
import com.example.game.model.CarPalettes
import com.example.game.model.CarUpgradeLevels
import com.example.game.model.CarUpgradeType
import com.example.game.model.ControlScheme
import com.example.game.model.ControlSettings
import com.example.game.model.GraphicsSettings
import com.example.game.model.MsaaLevel
import com.example.game.model.PlayerProfile
import com.example.game.model.ShaderTier
import com.example.game.model.TouchLayout
import com.example.game.model.TrackId
import com.example.game.model.UpgradeLevels
import com.example.game.model.UpgradeType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.tarmacDataStore: DataStore<Preferences> by preferencesDataStore(name = "tarmac_zero_profile")

class PlayerProgressRepository(private val context: Context) {

    private object Keys {
        val driverName = stringPreferencesKey("driver_name")
        val credits = intPreferencesKey("credits")
        val unlockedTracks = stringSetPreferencesKey("unlocked_tracks")
        val bodyColor = intPreferencesKey("body_color")
        val accentColor = intPreferencesKey("accent_color")
        val engineLevel = intPreferencesKey("upgrade_engine")
        val tiresLevel = intPreferencesKey("upgrade_tires")
        val turboLevel = intPreferencesKey("upgrade_turbo")
        val brakesLevel = intPreferencesKey("upgrade_brakes")
        val steeringSensitivity = floatPreferencesKey("steering_sensitivity")
        val gamepadDeadzone = floatPreferencesKey("gamepad_deadzone")

        // Graphics settings
        val shaderTier = stringPreferencesKey("gfx_shader_tier")
        val resolutionScale = floatPreferencesKey("gfx_resolution_scale")
        val msaaLevel = stringPreferencesKey("gfx_msaa_level")
        val renderDistance = floatPreferencesKey("gfx_render_distance")
        val fogEnabled = booleanPreferencesKey("gfx_fog_enabled")
        val glowEnabled = booleanPreferencesKey("gfx_glow_enabled")
        val speedFovEnabled = booleanPreferencesKey("gfx_speed_fov_enabled")

        // Control settings
        val controlScheme = stringPreferencesKey("ctrl_scheme")
        val touchLayout = stringPreferencesKey("ctrl_touch_layout")
        val autoAccelerate = booleanPreferencesKey("ctrl_auto_accel")
        val sensorInvert = booleanPreferencesKey("ctrl_sensor_invert")

        // Dev flags
        val devModeUnlocked = booleanPreferencesKey("dev_mode_unlocked")
        val showTelemetryOverlay = booleanPreferencesKey("dev_show_telemetry")

        // Modular asset packs & audio
        val assetPrimaryUrl = stringPreferencesKey("asset_primary_manifest_url")
        val assetMirrorUrl = stringPreferencesKey("asset_mirror_manifest_url")
        val assetEnabledPacks = stringSetPreferencesKey("asset_enabled_packs")
        val audioMuted = booleanPreferencesKey("audio_muted")
        val audioMasterVolume = floatPreferencesKey("audio_master_volume")
        val audioSfxVolume = floatPreferencesKey("audio_sfx_volume")

        // Car dealership & per-car modifications
        val unlockedCars = stringSetPreferencesKey("unlocked_cars")
        val selectedCarId = stringPreferencesKey("selected_car_id")
        fun carUpgradesKey(carId: String) = stringPreferencesKey("car_upg_$carId")
        fun carTintKey(carId: String) = intPreferencesKey("car_tint_$carId")

        fun bestLapKey(trackId: Int) = longPreferencesKey("best_lap_$trackId")
        fun bestPlaceKey(trackId: Int) = intPreferencesKey("best_place_$trackId")
    }

    val profileFlow: Flow<PlayerProfile> = context.tarmacDataStore.data.map { prefs ->
        val unlockedRaw = prefs[Keys.unlockedTracks] ?: setOf(TrackId.SUNLINE_OVAL.id.toString())
        val unlocked = unlockedRaw.mapNotNull { it.toIntOrNull() }.toMutableSet().apply {
            add(TrackId.SUNLINE_OVAL.id)
        }

        val bestLaps = mutableMapOf<Int, Long>()
        val bestPlaces = mutableMapOf<Int, Int>()
        TrackId.careerTracks.forEach { track ->
            prefs[Keys.bestLapKey(track.id)]?.let { if (it > 0L) bestLaps[track.id] = it }
            prefs[Keys.bestPlaceKey(track.id)]?.let { if (it > 0) bestPlaces[track.id] = it }
        }

        val sens = (prefs[Keys.steeringSensitivity] ?: 1.0f).coerceIn(0.6f, 1.4f)
        val dz = (prefs[Keys.gamepadDeadzone] ?: 0.14f).coerceIn(0.05f, 0.30f)

        val shaderTier = prefs[Keys.shaderTier]?.let { raw ->
            ShaderTier.entries.firstOrNull { it.name == raw }
        } ?: ShaderTier.BALANCED
        val msaaLevel = prefs[Keys.msaaLevel]?.let { raw ->
            MsaaLevel.entries.firstOrNull { it.name == raw }
        } ?: MsaaLevel.OFF
        val controlScheme = prefs[Keys.controlScheme]?.let { raw ->
            ControlScheme.entries.firstOrNull { it.name == raw }
        } ?: ControlScheme.TOUCH
        val touchLayout = prefs[Keys.touchLayout]?.let { raw ->
            TouchLayout.entries.firstOrNull { it.name == raw }
        } ?: TouchLayout.LEGACY

        val unlockedCars = (prefs[Keys.unlockedCars] ?: setOf(CarCatalog.STARTER_CAR_ID))
            .toMutableSet()
            .apply { add(CarCatalog.STARTER_CAR_ID) }
        val selectedCar = prefs[Keys.selectedCarId] ?: CarCatalog.STARTER_CAR_ID
        val carUpgradesMap = mutableMapOf<String, CarUpgradeLevels>()
        val carTintMap = mutableMapOf<String, Int>()
        CarCatalog.garageCars.forEach { car ->
            prefs[Keys.carUpgradesKey(car.id)]?.let { raw ->
                carUpgradesMap[car.id] = CarUpgradeLevels.fromCompactString(raw)
            }
            prefs[Keys.carTintKey(car.id)]?.let { argb ->
                carTintMap[car.id] = argb
            }
        }

        PlayerProfile(
            driverName = (prefs[Keys.driverName] ?: "Driver 01").ifBlank { "Driver 01" }.take(16),
            credits = (prefs[Keys.credits] ?: 350).coerceIn(0, CarCatalog.MAX_CREDITS_CAP),
            unlockedTrackIds = unlocked,
            bestLapMsByTrack = bestLaps,
            bestPlaceByTrack = bestPlaces,
            bodyColorArgb = prefs[Keys.bodyColor] ?: CarPalettes.bodyColors.first().argb,
            accentColorArgb = prefs[Keys.accentColor] ?: CarPalettes.accentColors.first().argb,
            upgrades = UpgradeLevels(
                engine = (prefs[Keys.engineLevel] ?: 1).coerceIn(1, 5),
                tires = (prefs[Keys.tiresLevel] ?: 1).coerceIn(1, 5),
                turbo = (prefs[Keys.turboLevel] ?: 1).coerceIn(1, 5),
                brakes = (prefs[Keys.brakesLevel] ?: 1).coerceIn(1, 5)
            ),
            unlockedCarIds = unlockedCars,
            selectedCarId = selectedCar,
            carUpgradesById = carUpgradesMap,
            carTintArgbById = carTintMap,
            steeringSensitivity = sens,
            gamepadDeadzone = dz,
            graphics = GraphicsSettings(
                shaderTier = shaderTier,
                resolutionScale = (prefs[Keys.resolutionScale] ?: 1.0f).coerceIn(0.6f, 1.0f),
                msaaLevel = msaaLevel,
                renderDistance = (prefs[Keys.renderDistance] ?: 1.0f).coerceIn(0.35f, 1.0f),
                fogEnabled = prefs[Keys.fogEnabled] ?: true,
                glowEffectsEnabled = prefs[Keys.glowEnabled] ?: true,
                speedFovEnabled = prefs[Keys.speedFovEnabled] ?: true
            ),
            controls = ControlSettings(
                scheme = controlScheme,
                touchLayout = touchLayout,
                autoAccelerate = prefs[Keys.autoAccelerate] ?: false,
                steeringSensitivity = sens,
                gamepadDeadzone = dz,
                sensorInvert = prefs[Keys.sensorInvert] ?: false
            ),
            assetSettings = AssetSettings(
                primaryManifestUrl = prefs[Keys.assetPrimaryUrl] ?: "",
                mirrorManifestUrl = prefs[Keys.assetMirrorUrl] ?: "",
                enabledPackIds = prefs[Keys.assetEnabledPacks] ?: emptySet()
            ),
            audioSettings = AudioSettings(
                muted = prefs[Keys.audioMuted] ?: false,
                masterVolume = (prefs[Keys.audioMasterVolume] ?: 0.85f).coerceIn(0f, 1f),
                sfxVolume = (prefs[Keys.audioSfxVolume] ?: 0.90f).coerceIn(0f, 1f)
            ),
            devModeUnlocked = prefs[Keys.devModeUnlocked] ?: false,
            showTelemetryOverlay = prefs[Keys.showTelemetryOverlay] ?: false
        )
    }

    suspend fun updateDriverName(name: String) {
        val clean = name.trim().replace("\n", "").take(16).ifBlank { "Driver 01" }
        context.tarmacDataStore.edit { it[Keys.driverName] = clean }
    }

    suspend fun setCarColors(bodyArgb: Int, accentArgb: Int) {
        context.tarmacDataStore.edit { prefs ->
            prefs[Keys.bodyColor] = bodyArgb
            prefs[Keys.accentColor] = accentArgb
        }
    }

    suspend fun purchaseUpgrade(type: UpgradeType): Boolean {
        var success = false
        context.tarmacDataStore.edit { prefs ->
            val key = when (type) {
                UpgradeType.ENGINE -> Keys.engineLevel
                UpgradeType.TIRES -> Keys.tiresLevel
                UpgradeType.TURBO -> Keys.turboLevel
                UpgradeType.BRAKES -> Keys.brakesLevel
            }
            val currentLevel = (prefs[key] ?: 1).coerceIn(1, type.maxLevel)
            val cost = type.costForNextLevel(currentLevel)
            val credits = prefs[Keys.credits] ?: 350
            if (currentLevel < type.maxLevel && credits >= cost) {
                prefs[key] = currentLevel + 1
                prefs[Keys.credits] = credits - cost
                success = true
            }
        }
        return success
    }

    suspend fun purchaseCar(carId: String): Boolean {
        val spec = CarCatalog.getById(carId)
        if (spec.isReserved || spec.isDevUnlockOnly) return false
        var success = false
        context.tarmacDataStore.edit { prefs ->
            val unlocked = (prefs[Keys.unlockedCars] ?: setOf(CarCatalog.STARTER_CAR_ID)).toMutableSet()
            if (unlocked.contains(spec.id) || spec.priceCredits == 0) {
                unlocked.add(spec.id)
                prefs[Keys.unlockedCars] = unlocked
                prefs[Keys.selectedCarId] = spec.id
                success = true
                return@edit
            }
            val credits = prefs[Keys.credits] ?: 350
            if (credits >= spec.priceCredits) {
                unlocked.add(spec.id)
                prefs[Keys.unlockedCars] = unlocked
                prefs[Keys.selectedCarId] = spec.id
                prefs[Keys.credits] = credits - spec.priceCredits
                success = true
            }
        }
        return success
    }

    suspend fun selectCar(carId: String): Boolean {
        val spec = CarCatalog.getById(carId)
        if (spec.isReserved) return false
        var success = false
        context.tarmacDataStore.edit { prefs ->
            val unlocked = (prefs[Keys.unlockedCars] ?: setOf(CarCatalog.STARTER_CAR_ID))
            val devUnlocked = prefs[Keys.devModeUnlocked] ?: false
            if (CarCatalog.isCarUnlocked(spec, unlocked, devUnlocked)) {
                prefs[Keys.selectedCarId] = spec.id
                success = true
            }
        }
        return success
    }

    suspend fun purchaseCarUpgrade(carId: String, type: CarUpgradeType): Boolean {
        val spec = CarCatalog.getById(carId)
        if (spec.isReserved) return false
        var success = false
        context.tarmacDataStore.edit { prefs ->
            val unlocked = prefs[Keys.unlockedCars] ?: setOf(CarCatalog.STARTER_CAR_ID)
            val devUnlocked = prefs[Keys.devModeUnlocked] ?: false
            if (!CarCatalog.isCarUnlocked(spec, unlocked, devUnlocked)) return@edit
            val key = Keys.carUpgradesKey(spec.id)
            val current = CarUpgradeLevels.fromCompactString(prefs[key])
            val lv = current.levelOf(type)
            if (lv >= type.maxLevel) return@edit
            val cost = CarCatalog.upgradeCost(spec, lv)
            val credits = prefs[Keys.credits] ?: 350
            if (credits >= cost) {
                prefs[key] = current.withLevel(type, lv + 1).toCompactString()
                prefs[Keys.credits] = credits - cost
                success = true
            }
        }
        return success
    }

    /**
     * Truncated downgrade: drops level by 1 and refunds exactly 25% of that tier's purchase cost.
     * Re-upgrading requires purchasing the tier again at full price.
     */
    suspend fun downgradeCarUpgrade(carId: String, type: CarUpgradeType): Int {
        val spec = CarCatalog.getById(carId)
        if (spec.isReserved) return 0
        var refunded = 0
        context.tarmacDataStore.edit { prefs ->
            val key = Keys.carUpgradesKey(spec.id)
            val current = CarUpgradeLevels.fromCompactString(prefs[key])
            val lv = current.levelOf(type)
            if (lv <= 0) return@edit
            refunded = CarCatalog.downgradeRefund(spec, lv)
            val credits = prefs[Keys.credits] ?: 350
            prefs[key] = current.withLevel(type, lv - 1).toCompactString()
            prefs[Keys.credits] = (credits + refunded).coerceIn(0, CarCatalog.MAX_CREDITS_CAP)
        }
        return refunded
    }

    suspend fun setCarTint(carId: String, tintArgb: Int?) {
        val spec = CarCatalog.getById(carId)
        if (spec.isReserved) return
        context.tarmacDataStore.edit { prefs ->
            val key = Keys.carTintKey(spec.id)
            if (tintArgb == null) {
                prefs.remove(key)
            } else {
                prefs[key] = tintArgb
            }
        }
    }

    suspend fun setCredits(amount: Int) {
        context.tarmacDataStore.edit { prefs ->
            prefs[Keys.credits] = amount.coerceIn(0, CarCatalog.MAX_CREDITS_CAP)
        }
    }

    suspend fun unlockTrack(trackId: TrackId): Boolean {
        if (trackId.isSandbox) return false
        var success = false
        context.tarmacDataStore.edit { prefs ->
            val unlocked = (prefs[Keys.unlockedTracks] ?: setOf(TrackId.SUNLINE_OVAL.id.toString())).toMutableSet()
            if (unlocked.contains(trackId.id.toString()) || trackId.unlockCost == 0) {
                success = true
                return@edit
            }
            val credits = prefs[Keys.credits] ?: 350
            if (credits >= trackId.unlockCost) {
                unlocked.add(trackId.id.toString())
                prefs[Keys.unlockedTracks] = unlocked
                prefs[Keys.credits] = credits - trackId.unlockCost
                success = true
            }
        }
        return success
    }

    suspend fun recordRaceResult(
        trackId: TrackId,
        place: Int,
        bestLapMs: Long?,
        creditsEarned: Int
    ) {
        if (trackId.isSandbox) return
        context.tarmacDataStore.edit { prefs ->
            val currentCredits = prefs[Keys.credits] ?: 350
            prefs[Keys.credits] = (currentCredits + creditsEarned).coerceAtLeast(0)

            val placeKey = Keys.bestPlaceKey(trackId.id)
            val oldPlace = prefs[placeKey]
            if (oldPlace == null || oldPlace == 0 || place < oldPlace) {
                prefs[placeKey] = place
            }

            if (bestLapMs != null && bestLapMs > 0L) {
                val lapKey = Keys.bestLapKey(trackId.id)
                val oldLap = prefs[lapKey]
                if (oldLap == null || oldLap <= 0L || bestLapMs < oldLap) {
                    prefs[lapKey] = bestLapMs
                }
            }
        }
    }

    suspend fun updateControlSettings(settings: ControlSettings) {
        context.tarmacDataStore.edit { prefs ->
            prefs[Keys.controlScheme] = settings.scheme.name
            prefs[Keys.touchLayout] = settings.touchLayout.name
            prefs[Keys.autoAccelerate] = settings.autoAccelerate
            prefs[Keys.steeringSensitivity] = settings.steeringSensitivity.coerceIn(0.6f, 1.4f)
            prefs[Keys.gamepadDeadzone] = settings.gamepadDeadzone.coerceIn(0.05f, 0.30f)
            prefs[Keys.sensorInvert] = settings.sensorInvert
        }
    }

    suspend fun updateGraphicsSettings(settings: GraphicsSettings) {
        context.tarmacDataStore.edit { prefs ->
            prefs[Keys.shaderTier] = settings.shaderTier.name
            prefs[Keys.resolutionScale] = settings.resolutionScale.coerceIn(0.6f, 1.0f)
            prefs[Keys.msaaLevel] = settings.msaaLevel.name
            prefs[Keys.renderDistance] = settings.renderDistance.coerceIn(0.35f, 1.0f)
            prefs[Keys.fogEnabled] = settings.fogEnabled
            prefs[Keys.glowEnabled] = settings.glowEffectsEnabled
            prefs[Keys.speedFovEnabled] = settings.speedFovEnabled
        }
    }

    suspend fun setDevModeUnlocked(unlocked: Boolean) {
        context.tarmacDataStore.edit { prefs ->
            prefs[Keys.devModeUnlocked] = unlocked
            if (!unlocked) {
                prefs[Keys.showTelemetryOverlay] = false
            }
        }
    }

    suspend fun setShowTelemetryOverlay(show: Boolean) {
        context.tarmacDataStore.edit { prefs ->
            prefs[Keys.showTelemetryOverlay] = show
        }
    }

    suspend fun updateAssetSettings(settings: AssetSettings) {
        context.tarmacDataStore.edit { prefs ->
            prefs[Keys.assetPrimaryUrl] = settings.primaryManifestUrl.trim()
            prefs[Keys.assetMirrorUrl] = settings.mirrorManifestUrl.trim()
            prefs[Keys.assetEnabledPacks] = settings.enabledPackIds
        }
    }

    suspend fun updateAudioSettings(settings: AudioSettings) {
        context.tarmacDataStore.edit { prefs ->
            prefs[Keys.audioMuted] = settings.muted
            prefs[Keys.audioMasterVolume] = settings.masterVolume.coerceIn(0f, 1f)
            prefs[Keys.audioSfxVolume] = settings.sfxVolume.coerceIn(0f, 1f)
        }
    }

    suspend fun resetCareerProgress() {
        context.tarmacDataStore.edit { prefs ->
            prefs.remove(Keys.driverName)
            prefs.remove(Keys.credits)
            prefs.remove(Keys.unlockedTracks)
            prefs.remove(Keys.bodyColor)
            prefs.remove(Keys.accentColor)
            prefs.remove(Keys.engineLevel)
            prefs.remove(Keys.tiresLevel)
            prefs.remove(Keys.turboLevel)
            prefs.remove(Keys.brakesLevel)
            prefs.remove(Keys.unlockedCars)
            prefs.remove(Keys.selectedCarId)
            CarCatalog.allCars.forEach { car ->
                prefs.remove(Keys.carUpgradesKey(car.id))
                prefs.remove(Keys.carTintKey(car.id))
            }
            TrackId.careerTracks.forEach { track ->
                prefs.remove(Keys.bestLapKey(track.id))
                prefs.remove(Keys.bestPlaceKey(track.id))
            }
        }
    }
}
