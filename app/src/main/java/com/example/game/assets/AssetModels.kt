package com.example.game.assets

import com.example.game.model.ProceduralCarBlueprint
import com.example.game.model.TrackRecipe
import java.util.Locale

enum class AssetSlot(val key: String) {
    TREE("tree"),
    ROCK("rock"),
    PYLON("pylon"),
    GRANDSTAND("grandstand"),
    ASPHALT_TEX("asphalt_tex"),
    GROUND_TEX("ground_tex")
}

enum class AudioCue(val key: String) {
    ENGINE_LOOP("engine_loop"),
    TIRE_SCREECH("tire_screech"),
    COUNTDOWN_BEEP("countdown_beep"),
    COUNTDOWN_GO("countdown_go"),
    COLLISION("collision"),
    LAP_COMPLETE("lap_complete"),
    UI_CLICK("ui_click")
}

enum class AssetPackCategory(val key: String, val label: String) {
    CARS("cars", "Cars"),
    MAPS("maps", "Maps"),
    TEXTURES("textures", "Textures"),
    AUDIO("audio", "Audio"),
    DATA("data", "Data");

    companion object {
        fun fromKey(raw: String?): AssetPackCategory {
            val clean = raw?.trim()?.lowercase(Locale.US) ?: return DATA
            return entries.firstOrNull { it.key == clean } ?: DATA
        }
    }
}

data class AssetPackPart(
    val filename: String,
    val url: String,
    val sha256: String,
    val sizeBytes: Long
)

data class AssetPackManifestEntry(
    val packId: String,
    val name: String,
    val version: String,
    val description: String,
    val category: AssetPackCategory = AssetPackCategory.DATA,
    val minAppVersion: String = "",
    val parts: List<AssetPackPart>
) {
    val totalSizeBytes: Long get() = parts.sumOf { it.sizeBytes.coerceAtLeast(0L) }
    val combinedSignature: String
        get() = "$version:${parts.joinToString(",") { "${it.filename}=${it.sha256}" }}"
}

data class AssetManifest(
    val schemaVersion: Int,
    val updatedAt: String,
    val packs: List<AssetPackManifestEntry>
)

data class InstalledAssetPack(
    val packId: String,
    val name: String,
    val version: String,
    val signature: String,
    val sizeBytes: Long,
    val enabled: Boolean,
    val slotsFound: List<String>,
    val category: AssetPackCategory = AssetPackCategory.DATA
)

data class RemotePackCatalogEntry(
    val entry: AssetPackManifestEntry,
    val originBaseUrls: List<String>,
    val compatible: Boolean,
    val installedVersion: String?,
    val installed: Boolean,
    val updateAvailable: Boolean
)

data class AssetCatalogSnapshot(
    val sourceLabel: String,
    val entries: List<RemotePackCatalogEntry>,
    val allOriginBaseUrls: List<String> = emptyList(),
    val updatedAt: String = ""
) {
    val hasUpdates: Boolean get() = entries.any { it.compatible && it.updateAvailable }
}

data class AssetSettings(
    val primaryManifestUrl: String = "",
    val mirrorManifestUrl: String = "",
    val enabledPackIds: Set<String> = emptySet()
)

data class AudioSettings(
    val muted: Boolean = false,
    val masterVolume: Float = 0.85f,
    val sfxVolume: Float = 0.90f
)

sealed class AssetSyncState {
    data object Idle : AssetSyncState()
    data class Busy(
        val message: String,
        val progress: Float? = null,
        val activePackId: String? = null
    ) : AssetSyncState()
    data class Success(val message: String) : AssetSyncState()
    data class Error(val message: String) : AssetSyncState()
}

class LoadedAssetSnapshot(
    val revision: Int,
    val textures: Map<AssetSlot, ByteArray>,
    val carBlueprintsById: Map<String, ProceduralCarBlueprint> = emptyMap(),
    val mapRecipesById: Map<String, TrackRecipe> = emptyMap()
) {
    val loadedCarIds: Set<String> get() = carBlueprintsById.keys
    val loadedMapIds: Set<String> get() = mapRecipesById.keys
    val hasMapRecipes: Boolean get() = mapRecipesById.isNotEmpty()

    companion object {
        val EMPTY = LoadedAssetSnapshot(0, emptyMap(), emptyMap(), emptyMap())
    }
}
