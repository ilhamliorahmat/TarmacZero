package com.example.game.assets

import android.content.Context
import android.net.Uri
import com.matrix.raceforge.core.analyzer.CpuMeshAnalyzer
import com.matrix.raceforge.core.codec.MrfBinaryCodec
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.world.MrfBuilders
import com.matrix.raceforge.core.world.VehicleBuildParams
import com.matrix.raceforge.core.world.WorldBuildParams
import java.io.File

data class InstalledMatrixItem(
    val id: String,
    val name: String,
    val kind: MrfAssetKind,
    val filename: String,
    val sizeBytes: Long,
    val sha256Short: String,
    val isBuiltInStarter: Boolean = false
)

/**
 * App-private store for proprietary Matrix Raceforge (.mrf and .mrf.pak) assets.
 * Keeps app/src/main/assets empty by providing a CPU-synthesized starter world and car
 * validated through :engine-core.
 */
class MatrixAssetStore(context: Context) {
    private val appContext = context.applicationContext
    private val packsDir = File(appContext.filesDir, "matrix_packs").apply { mkdirs() }

    val starterWorld: MrfAsset by lazy {
        MrfBuilders.buildWorld(
            WorldBuildParams(
                id = "matrix_starter_world",
                name = "Matrix Circuit",
                worldSpanM = 280f,
                gridResolution = 56,
                trackRadiusX = 92f,
                trackRadiusZ = 70f,
                roadHalfWidth = 9.5f,
                hillHeightM = 8.0f,
                maxSlopeDeg = 24f,
                includeSolidBridgeRamp = true
            )
        )
    }

    val starterVehicle: MrfAsset by lazy {
        MrfBuilders.buildVehicle(
            VehicleBuildParams(
                id = "matrix_starter_gt",
                name = "Matrix GT-1",
                lengthM = 4.45f,
                widthM = 1.98f,
                wheelRadiusM = 0.34f,
                bodyColorArgb = 0xFFFF6B1A.toInt(),
                accentColorArgb = 0xFF171D23.toInt()
            )
        )
    }

    fun listInstalled(): List<InstalledMatrixItem> {
        val items = mutableListOf(
            InstalledMatrixItem(
                id = starterWorld.id,
                name = starterWorld.name,
                kind = starterWorld.kind,
                filename = "starter_world.mrf",
                sizeBytes = 0L,
                sha256Short = "builtin",
                isBuiltInStarter = true
            ),
            InstalledMatrixItem(
                id = starterVehicle.id,
                name = starterVehicle.name,
                kind = starterVehicle.kind,
                filename = "starter_vehicle.mrf",
                sizeBytes = 0L,
                sha256Short = "builtin",
                isBuiltInStarter = true
            )
        )
        val files = packsDir.listFiles { f -> f.isFile && f.name.endsWith(".mrf") } ?: emptyArray()
        for (f in files.sortedByDescending { it.lastModified() }) {
            runCatching {
                val bytes = f.readBytes()
                val asset = MrfBinaryCodec.decodeAsset(bytes)
                items += InstalledMatrixItem(
                    id = asset.id,
                    name = asset.name,
                    kind = asset.kind,
                    filename = f.name,
                    sizeBytes = bytes.size.toLong(),
                    sha256Short = MrfBinaryCodec.sha256Hex(bytes).take(12),
                    isBuiltInStarter = false
                )
            }
        }
        return items
    }

    fun importFromUri(uri: Uri): List<InstalledMatrixItem> {
        val raw = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("Could not read selected .mrf or .mrf.pak file.")

        val imported = mutableListOf<InstalledMatrixItem>()
        when {
            MrfBinaryCodec.isMrfBytes(raw) -> {
                val asset = MrfBinaryCodec.decodeAsset(raw)
                val report = CpuMeshAnalyzer.validate(asset)
                if (!report.passed) {
                    val firstErr = report.issues.firstOrNull()?.message ?: "Validation failed."
                    throw IllegalArgumentException("Asset rejected by validator: $firstErr")
                }
                imported += persistAssetBytes(asset, raw)
            }
            MrfBinaryCodec.isMrfPakBytes(raw) -> {
                val pkg = MrfBinaryCodec.decodePackage(raw)
                for (entry in pkg.entries) {
                    val asset = MrfBinaryCodec.decodeAsset(entry.payloadBytes)
                    val report = CpuMeshAnalyzer.validate(asset)
                    if (report.passed) {
                        imported += persistAssetBytes(asset, entry.payloadBytes)
                    }
                }
                if (imported.isEmpty()) {
                    throw IllegalArgumentException("Package contained no valid .mrf assets.")
                }
            }
            else -> throw IllegalArgumentException("File is not a valid .mrf or .mrf.pak binary.")
        }
        return imported
    }

    fun loadActiveWorld(): MrfAsset {
        val worldFile = packsDir.listFiles { f -> f.isFile && f.name.endsWith(".mrf") }
            ?.sortedByDescending { it.lastModified() }
            ?.firstOrNull { file ->
                runCatching {
                    MrfBinaryCodec.decodeAsset(file.readBytes()).kind == MrfAssetKind.WORLD_MAP
                }.getOrDefault(false)
            }
        return worldFile?.let { runCatching { MrfBinaryCodec.decodeAsset(it.readBytes()) }.getOrNull() }
            ?: starterWorld
    }

    fun loadActiveVehicle(): MrfAsset {
        val vehFile = packsDir.listFiles { f -> f.isFile && f.name.endsWith(".mrf") }
            ?.sortedByDescending { it.lastModified() }
            ?.firstOrNull { file ->
                runCatching {
                    MrfBinaryCodec.decodeAsset(file.readBytes()).kind == MrfAssetKind.VEHICLE
                }.getOrDefault(false)
            }
        return vehFile?.let { runCatching { MrfBinaryCodec.decodeAsset(it.readBytes()) }.getOrNull() }
            ?: starterVehicle
    }

    fun deleteInstalled(filename: String) {
        val safe = File(packsDir, File(filename).name)
        if (safe.exists()) safe.delete()
    }

    private fun persistAssetBytes(asset: MrfAsset, raw: ByteArray): InstalledMatrixItem {
        val safeName = asset.id.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "asset" } + ".mrf"
        val outFile = File(packsDir, safeName)
        outFile.writeBytes(raw)
        return InstalledMatrixItem(
            id = asset.id,
            name = asset.name,
            kind = asset.kind,
            filename = safeName,
            sizeBytes = raw.size.toLong(),
            sha256Short = MrfBinaryCodec.sha256Hex(raw).take(12),
            isBuiltInStarter = false
        )
    }
}
