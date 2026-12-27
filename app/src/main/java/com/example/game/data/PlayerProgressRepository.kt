package com.example.game.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.game.model.CarPalettes
import com.example.game.model.PlayerProfile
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
        TrackId.entries.forEach { track ->
            prefs[Keys.bestLapKey(track.id)]?.let { if (it > 0L) bestLaps[track.id] = it }
            prefs[Keys.bestPlaceKey(track.id)]?.let { if (it > 0) bestPlaces[track.id] = it }
        }

        PlayerProfile(
            driverName = (prefs[Keys.driverName] ?: "Driver 01").ifBlank { "Driver 01" }.take(16),
            credits = (prefs[Keys.credits] ?: 350).coerceAtLeast(0),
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
            steeringSensitivity = (prefs[Keys.steeringSensitivity] ?: 1.0f).coerceIn(0.6f, 1.4f),
            gamepadDeadzone = (prefs[Keys.gamepadDeadzone] ?: 0.14f).coerceIn(0.05f, 0.30f)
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

    suspend fun unlockTrack(trackId: TrackId): Boolean {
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

    suspend fun updateControlSettings(steeringSensitivity: Float, gamepadDeadzone: Float) {
        context.tarmacDataStore.edit { prefs ->
            prefs[Keys.steeringSensitivity] = steeringSensitivity.coerceIn(0.6f, 1.4f)
            prefs[Keys.gamepadDeadzone] = gamepadDeadzone.coerceIn(0.05f, 0.30f)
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
            TrackId.entries.forEach { track ->
                prefs.remove(Keys.bestLapKey(track.id))
                prefs.remove(Keys.bestPlaceKey(track.id))
            }
        }
    }
}
