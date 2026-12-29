package com.matrix.raceforge.app.data

import android.content.Context
import com.matrix.raceforge.core.codec.MrfBinaryCodec
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfAssetKind
import java.io.File

data class SavedMrfRecord(
    val id: String,
    val name: String,
    val kind: MrfAssetKind,
    val filename: String,
    val sizeBytes: Long,
    val sha256Short: String
)

/**
 * Local app-private workspace storage for authored/imported .mrf assets.
 * Requires zero broad storage permissions.
 */
class BuilderWorkspaceStore(context: Context) {
    private val workspaceDir = File(context.applicationContext.filesDir, "raceforge_library").apply {
        mkdirs()
    }

    fun listRecords(): List<SavedMrfRecord> {
        val files = workspaceDir.listFiles { f -> f.isFile && f.name.endsWith(".mrf") } ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }.mapNotNull { file ->
            runCatching {
                val bytes = file.readBytes()
                val asset = MrfBinaryCodec.decodeAsset(bytes)
                SavedMrfRecord(
                    id = asset.id,
                    name = asset.name,
                    kind = asset.kind,
                    filename = file.name,
                    sizeBytes = bytes.size.toLong(),
                    sha256Short = MrfBinaryCodec.sha256Hex(bytes).take(12)
                )
            }.getOrNull()
        }
    }

    fun saveAsset(asset: MrfAsset): SavedMrfRecord {
        val bytes = MrfBinaryCodec.encodeAsset(asset)
        val safeName = asset.id.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "asset" } + ".mrf"
        val target = File(workspaceDir, safeName)
        target.writeBytes(bytes)
        return SavedMrfRecord(
            id = asset.id,
            name = asset.name,
            kind = asset.kind,
            filename = safeName,
            sizeBytes = bytes.size.toLong(),
            sha256Short = MrfBinaryCodec.sha256Hex(bytes).take(12)
        )
    }

    fun loadAsset(filename: String): MrfAsset? {
        val safe = File(workspaceDir, File(filename).name)
        if (!safe.exists()) return null
        return MrfBinaryCodec.decodeAsset(safe.readBytes())
    }

    fun readRawBytes(filename: String): ByteArray? {
        val safe = File(workspaceDir, File(filename).name)
        return if (safe.exists()) safe.readBytes() else null
    }

    fun delete(filename: String) {
        val safe = File(workspaceDir, File(filename).name)
        if (safe.exists()) safe.delete()
    }
}
