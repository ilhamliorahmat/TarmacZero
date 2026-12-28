package com.example.game.assets

import com.example.game.model.CarWheelAnchor
import com.example.game.physics.CarSkinHull

enum class AssetSlot(val key: String) {
    CAR_SKIN("car_skin"),
    WHEEL("wheel"),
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
    val slotsFound: List<String>
)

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
    data class Busy(val message: String) : AssetSyncState()
    data class Success(val message: String) : AssetSyncState()
    data class Error(val message: String) : AssetSyncState()
}

/**
 * Pure CPU-side mesh payload parsed off the GL thread (12 floats/vertex: pos3, nrm3, uv2, col4).
 */
class CpuMeshData(
    val vertices: FloatArray,
    val baseColorPngOrJpg: ByteArray? = null,
    val baseColorFactorR: Float = 1f,
    val baseColorFactorG: Float = 1f,
    val baseColorFactorB: Float = 1f,
    val roughness: Float = 0.55f,
    val metallic: Float = 0.08f
) {
    val vertexCount: Int get() = vertices.size / FLOATS_PER_VERTEX

    companion object {
        const val FLOATS_PER_VERTEX = 12
    }
}

class LoadedAssetSnapshot(
    val revision: Int,
    val meshes: Map<AssetSlot, CpuMeshData>,
    val textures: Map<AssetSlot, ByteArray>,
    val carMeshesById: Map<String, CpuMeshData> = emptyMap(),
    val wheelMeshesById: Map<String, CpuMeshData> = emptyMap(),
    val wheelAnchorsById: Map<String, List<CarWheelAnchor>> = emptyMap(),
    val skinHullsById: Map<String, CarSkinHull> = emptyMap()
) {
    val loadedCarIds: Set<String> get() = carMeshesById.keys

    companion object {
        val EMPTY = LoadedAssetSnapshot(0, emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap())
    }
}
