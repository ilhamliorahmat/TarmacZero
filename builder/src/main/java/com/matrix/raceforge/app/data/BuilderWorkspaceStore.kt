package com.matrix.raceforge.app.data

import android.content.Context
import com.matrix.raceforge.core.codec.MrfBinaryCodec
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.modeler.ModelLoadMode
import com.matrix.raceforge.core.modeler.MrfCompatResult
import com.matrix.raceforge.core.modeler.MrfProjectCodec
import com.matrix.raceforge.core.modeler.MrfSceneDocument
import java.io.File

data class SavedMrfRecord(
    val id: String,
    val name: String,
    val kind: MrfAssetKind,
    val filename: String,
    val sizeBytes: Long,
    val sha256Short: String,
    val version: Int = MrfBinaryCodec.FORMAT_VERSION,
    val loadMode: ModelLoadMode = ModelLoadMode.LATEST
)

data class SavedProjectRecord(
    val id: String,
    val name: String,
    val kind: MrfAssetKind,
    val filename: String,
    val partCount: Int,
    val schemaVersion: Int,
    val loadMode: ModelLoadMode
)

/**
 * Local app-private workspace storage for authored/imported .mrf binaries and editable
 * .mrfproj.json kitbash model projects. Requires zero broad storage permissions.
 */
class BuilderWorkspaceStore(context: Context) {
    private val workspaceDir = File(context.applicationContext.filesDir, "raceforge_library").apply {
        mkdirs()
    }
    private val projectDir = File(context.applicationContext.filesDir, "raceforge_projects").apply {
        mkdirs()
    }

    fun listRecords(): List<SavedMrfRecord> {
        val files = workspaceDir.listFiles { f -> f.isFile && f.name.endsWith(".mrf") } ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }.mapNotNull { file ->
            runCatching {
                val bytes = file.readBytes()
                val compat = MrfProjectCodec.loadBinaryAssetWithCompat(bytes)
                val asset = compat.value
                SavedMrfRecord(
                    id = asset.id,
                    name = asset.name,
                    kind = asset.kind,
                    filename = file.name,
                    sizeBytes = bytes.size.toLong(),
                    sha256Short = MrfBinaryCodec.sha256Hex(bytes).take(12),
                    version = compat.detectedVersion,
                    loadMode = compat.loadMode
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
            sha256Short = MrfBinaryCodec.sha256Hex(bytes).take(12),
            version = asset.version,
            loadMode = ModelLoadMode.LATEST
        )
    }

    fun loadAsset(filename: String): MrfAsset? {
        val safe = File(workspaceDir, File(filename).name)
        if (!safe.exists()) return null
        return MrfProjectCodec.loadBinaryAssetWithCompat(safe.readBytes()).value
    }

    fun loadAssetWithCompat(filename: String): MrfCompatResult<MrfAsset>? {
        val safe = File(workspaceDir, File(filename).name)
        if (!safe.exists()) return null
        return MrfProjectCodec.loadBinaryAssetWithCompat(safe.readBytes())
    }

    fun readRawBytes(filename: String): ByteArray? {
        val safe = File(workspaceDir, File(filename).name)
        return if (safe.exists()) safe.readBytes() else null
    }

    fun delete(filename: String) {
        val safe = File(workspaceDir, File(filename).name)
        if (safe.exists()) safe.delete()
    }

    fun listProjects(): List<SavedProjectRecord> {
        val files = projectDir.listFiles { f -> f.isFile && f.name.endsWith(".mrfproj.json") } ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }.mapNotNull { file ->
            runCatching {
                val compat = MrfProjectCodec.decode(file.readText(Charsets.UTF_8))
                val doc = compat.value
                SavedProjectRecord(
                    id = doc.id,
                    name = doc.name,
                    kind = doc.kind,
                    filename = file.name,
                    partCount = doc.parts.size,
                    schemaVersion = compat.detectedVersion,
                    loadMode = compat.loadMode
                )
            }.getOrNull()
        }
    }

    fun saveProject(doc: MrfSceneDocument): SavedProjectRecord {
        val latestDoc = doc.copy(schemaVersion = MrfSceneDocument.CURRENT_SCHEMA_VERSION)
        val safeName = latestDoc.id.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "model" } + ".mrfproj.json"
        val target = File(projectDir, safeName)
        target.writeText(MrfProjectCodec.encode(latestDoc), Charsets.UTF_8)
        return SavedProjectRecord(
            id = latestDoc.id,
            name = latestDoc.name,
            kind = latestDoc.kind,
            filename = safeName,
            partCount = latestDoc.parts.size,
            schemaVersion = latestDoc.schemaVersion,
            loadMode = ModelLoadMode.LATEST
        )
    }

    fun loadProjectWithCompat(filename: String): MrfCompatResult<MrfSceneDocument>? {
        val safe = File(projectDir, File(filename).name)
        if (!safe.exists()) return null
        return MrfProjectCodec.decode(safe.readText(Charsets.UTF_8))
    }

    fun deleteProject(filename: String) {
        val safe = File(projectDir, File(filename).name)
        if (safe.exists()) safe.delete()
    }
}
