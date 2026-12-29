package com.matrix.raceforge.core.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Proprietary Matrix Raceforge asset types stored inside .mrf files.
 */
enum class MrfAssetKind(val code: Int, val label: String) {
    WORLD_MAP(1, "World Map"),
    VEHICLE(2, "Vehicle"),
    ENV_PROP(3, "Env Prop"),
    TEXTURE_SET(4, "Texture Set"),
    MATERIAL(5, "Material");

    companion object {
        fun fromCode(code: Int): MrfAssetKind? = entries.firstOrNull { it.code == code }
    }
}

enum class MrfSocketKind(val code: Int, val label: String) {
    SPAWN(1, "Spawn"),
    WHEEL_FL(2, "Wheel FL"),
    WHEEL_FR(3, "Wheel FR"),
    WHEEL_RL(4, "Wheel RL"),
    WHEEL_RR(5, "Wheel RR"),
    DRIVER_EYE(6, "Driver Eye"),
    CHECKPOINT(7, "Checkpoint"),
    PROP_ANCHOR(8, "Prop Anchor"),
    SHORTCUT_GATE(9, "Shortcut Gate");

    companion object {
        fun fromCode(code: Int): MrfSocketKind? = entries.firstOrNull { it.code == code }
    }
}

enum class MrfTextureSlot(val code: Int, val label: String) {
    ALBEDO(1, "Albedo"),
    NORMAL(2, "Normal"),
    ROUGHNESS(3, "Roughness"),
    EMISSIVE(4, "Emissive");

    companion object {
        fun fromCode(code: Int): MrfTextureSlot? = entries.firstOrNull { it.code == code }
    }
}

enum class MrfIssueSeverity {
    INFO,
    WARNING,
    ERROR
}

data class MrfVec3(val x: Float, val y: Float, val z: Float) {
    fun isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()
}

data class MrfBounds(
    val minX: Float,
    val minY: Float,
    val minZ: Float,
    val maxX: Float,
    val maxY: Float,
    val maxZ: Float
) {
    val sizeX: Float get() = max(0f, maxX - minX)
    val sizeY: Float get() = max(0f, maxY - minY)
    val sizeZ: Float get() = max(0f, maxZ - minZ)
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerY: Float get() = (minY + maxY) * 0.5f
    val centerZ: Float get() = (minZ + maxZ) * 0.5f

    companion object {
        val EMPTY = MrfBounds(0f, 0f, 0f, 0f, 0f, 0f)

        fun fromPositions(positions: FloatArray): MrfBounds {
            if (positions.size < 3) return EMPTY
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            var i = 0
            while (i + 2 < positions.size) {
                val x = positions[i]
                val y = positions[i + 1]
                val z = positions[i + 2]
                if (x.isFinite() && y.isFinite() && z.isFinite()) {
                    minX = min(minX, x)
                    minY = min(minY, y)
                    minZ = min(minZ, z)
                    maxX = max(maxX, x)
                    maxY = max(maxY, y)
                    maxZ = max(maxZ, z)
                }
                i += 3
            }
            if (!minX.isFinite()) return EMPTY
            return MrfBounds(minX, minY, minZ, maxX, maxY, maxZ)
        }
    }
}

/**
 * Interleaved-ready mesh channels stored cleanly in SoA arrays for compact .mrf encoding
 * and fast GPU upload.
 */
data class MrfMesh(
    val name: String,
    val positions: FloatArray,
    val normals: FloatArray,
    val uvs: FloatArray,
    val colors: FloatArray,
    val indices: IntArray,
    val materialIndex: Int = 0
) {
    val vertexCount: Int get() = positions.size / 3
    val triangleCount: Int get() = indices.size / 3
    val bounds: MrfBounds get() = MrfBounds.fromPositions(positions)

    fun isValid(): Boolean {
        val v = vertexCount
        return normals.size == v * 3 &&
            uvs.size == v * 2 &&
            colors.size == v * 3 &&
            indices.size % 3 == 0 &&
            indices.all { it in 0 until v }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MrfMesh) return false
        return name == other.name &&
            materialIndex == other.materialIndex &&
            positions.contentEquals(other.positions) &&
            normals.contentEquals(other.normals) &&
            uvs.contentEquals(other.uvs) &&
            colors.contentEquals(other.colors) &&
            indices.contentEquals(other.indices)
    }

    override fun hashCode(): Int {
        var r = name.hashCode()
        r = 31 * r + materialIndex
        r = 31 * r + positions.contentHashCode()
        r = 31 * r + normals.contentHashCode()
        r = 31 * r + uvs.contentHashCode()
        r = 31 * r + colors.contentHashCode()
        r = 31 * r + indices.contentHashCode()
        return r
    }
}

data class MrfMaterial(
    val name: String,
    val baseColorArgb: Int,
    val roughness: Float = 0.65f,
    val metallic: Float = 0.0f,
    val emissiveStrength: Float = 0.0f,
    val albedoTextureIndex: Int = -1,
    val normalTextureIndex: Int = -1,
    val roughnessTextureIndex: Int = -1
)

data class MrfTexture(
    val name: String,
    val slot: MrfTextureSlot,
    val width: Int,
    val height: Int,
    val rgbaBytes: ByteArray
) {
    fun isValid(): Boolean =
        width > 0 && height > 0 && width <= 1024 && height <= 1024 && rgbaBytes.size == width * height * 4

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MrfTexture) return false
        return name == other.name && slot == other.slot &&
            width == other.width && height == other.height &&
            rgbaBytes.contentEquals(other.rgbaBytes)
    }

    override fun hashCode(): Int {
        var r = name.hashCode()
        r = 31 * r + slot.hashCode()
        r = 31 * r + width
        r = 31 * r + height
        r = 31 * r + rgbaBytes.contentHashCode()
        return r
    }
}

data class MrfSocket(
    val kind: MrfSocketKind,
    val label: String,
    val position: MrfVec3,
    val yawDeg: Float = 0f,
    val radius: Float = 0.35f
)

data class MrfColliderBox(
    val label: String,
    val center: MrfVec3,
    val halfExtents: MrfVec3,
    val isSolidDeck: Boolean = false
)

/**
 * Baked terrain + roadbed heightfield stored in the same coordinate frame as the visual mesh.
 * Eliminates floating decks and mismatched collision layers.
 */
data class MrfHeightfield(
    val cols: Int,
    val rows: Int,
    val originX: Float,
    val originZ: Float,
    val cellSize: Float,
    val heights: FloatArray,
    val surfaceFlags: ByteArray = ByteArray(cols * rows)
) {
    fun isValid(): Boolean =
        cols >= 2 && rows >= 2 && cellSize > 0.01f &&
            heights.size == cols * rows && surfaceFlags.size == cols * rows

    fun heightAt(x: Float, z: Float): Float {
        if (!isValid()) return 0f
        val gx = ((x - originX) / cellSize).coerceIn(0f, (cols - 1).toFloat())
        val gz = ((z - originZ) / cellSize).coerceIn(0f, (rows - 1).toFloat())
        val x0 = gx.toInt().coerceIn(0, cols - 2)
        val z0 = gz.toInt().coerceIn(0, rows - 2)
        val tx = (gx - x0).coerceIn(0f, 1f)
        val tz = (gz - z0).coerceIn(0f, 1f)
        val h00 = heights[z0 * cols + x0]
        val h10 = heights[z0 * cols + (x0 + 1)]
        val h01 = heights[(z0 + 1) * cols + x0]
        val h11 = heights[(z0 + 1) * cols + (x0 + 1)]
        val top = h00 + (h10 - h00) * tx
        val bot = h01 + (h11 - h01) * tx
        val out = top + (bot - top) * tz
        return if (out.isFinite()) out else 0f
    }

    fun surfaceFlagAt(x: Float, z: Float): Int {
        if (!isValid()) return 0
        val xi = ((x - originX) / cellSize + 0.5f).toInt().coerceIn(0, cols - 1)
        val zi = ((z - originZ) / cellSize + 0.5f).toInt().coerceIn(0, rows - 1)
        return surfaceFlags[zi * cols + xi].toInt() and 0xFF
    }

    fun normalAt(x: Float, z: Float): MrfVec3 {
        val e = cellSize.coerceAtLeast(0.25f)
        val hL = heightAt(x - e, z)
        val hR = heightAt(x + e, z)
        val hD = heightAt(x, z - e)
        val hU = heightAt(x, z + e)
        val nx = hL - hR
        val ny = 2f * e
        val nz = hD - hU
        val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
        return if (len > 1e-5f) MrfVec3(nx / len, ny / len, nz / len) else MrfVec3(0f, 1f, 0f)
    }

    fun maxAdjacentDelta(): Float {
        if (!isValid()) return 0f
        var maxDelta = 0f
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val h = heights[r * cols + c]
                if (c + 1 < cols) {
                    val d = abs(heights[r * cols + c + 1] - h)
                    if (d > maxDelta) maxDelta = d
                }
                if (r + 1 < rows) {
                    val d = abs(heights[(r + 1) * cols + c] - h)
                    if (d > maxDelta) maxDelta = d
                }
            }
        }
        return maxDelta
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MrfHeightfield) return false
        return cols == other.cols && rows == other.rows &&
            originX == other.originX && originZ == other.originZ &&
            cellSize == other.cellSize &&
            heights.contentEquals(other.heights) &&
            surfaceFlags.contentEquals(other.surfaceFlags)
    }

    override fun hashCode(): Int {
        var r = cols
        r = 31 * r + rows
        r = 31 * r + originX.hashCode()
        r = 31 * r + originZ.hashCode()
        r = 31 * r + cellSize.hashCode()
        r = 31 * r + heights.contentHashCode()
        r = 31 * r + surfaceFlags.contentHashCode()
        return r
    }
}

data class MrfLodLevel(
    val level: Int,
    val screenRatio: Float,
    val mesh: MrfMesh
)

data class MrfValidationIssue(
    val severity: MrfIssueSeverity,
    val code: String,
    val message: String
)

data class MrfAnalysisStats(
    val vertexCount: Int,
    val triangleCount: Int,
    val degenerateRemoved: Int,
    val duplicatesWelded: Int,
    val openEdges: Int,
    val nonManifoldEdges: Int,
    val uvOutOfRangeCount: Int,
    val bounds: MrfBounds,
    val lodCount: Int,
    val maxSlopeDeg: Float,
    val analyzedOnCpuMs: Long
)

data class MrfValidationReport(
    val stats: MrfAnalysisStats,
    val issues: List<MrfValidationIssue>
) {
    val hasErrors: Boolean get() = issues.any { it.severity == MrfIssueSeverity.ERROR }
    val hasWarnings: Boolean get() = issues.any { it.severity == MrfIssueSeverity.WARNING }
    val passed: Boolean get() = !hasErrors
}

/**
 * Complete proprietary singular .mrf asset.
 */
data class MrfAsset(
    val id: String,
    val name: String,
    val kind: MrfAssetKind,
    val author: String = "Matrix Raceforge",
    val version: Int = 1,
    val meshes: List<MrfMesh> = emptyList(),
    val lods: List<MrfLodLevel> = emptyList(),
    val materials: List<MrfMaterial> = emptyList(),
    val textures: List<MrfTexture> = emptyList(),
    val sockets: List<MrfSocket> = emptyList(),
    val colliders: List<MrfColliderBox> = emptyList(),
    val heightfield: MrfHeightfield? = null,
    val tags: List<String> = emptyList(),
    val metadataJson: String = "{}"
) {
    val totalVertices: Int get() = meshes.sumOf { it.vertexCount }
    val totalTriangles: Int get() = meshes.sumOf { it.triangleCount }
    val combinedBounds: MrfBounds
        get() {
            if (meshes.isEmpty()) return MrfBounds.EMPTY
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            for (m in meshes) {
                val b = m.bounds
                minX = min(minX, b.minX)
                minY = min(minY, b.minY)
                minZ = min(minZ, b.minZ)
                maxX = max(maxX, b.maxX)
                maxY = max(maxY, b.maxY)
                maxZ = max(maxZ, b.maxZ)
            }
            return if (minX.isFinite()) MrfBounds(minX, minY, minZ, maxX, maxY, maxZ) else MrfBounds.EMPTY
        }
}

data class MrfPackageEntry(
    val id: String,
    val name: String,
    val kind: MrfAssetKind,
    val filename: String,
    val sha256Hex: String,
    val payloadBytes: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MrfPackageEntry) return false
        return id == other.id && name == other.name && kind == other.kind &&
            filename == other.filename && sha256Hex == other.sha256Hex &&
            payloadBytes.contentEquals(other.payloadBytes)
    }

    override fun hashCode(): Int {
        var r = id.hashCode()
        r = 31 * r + name.hashCode()
        r = 31 * r + kind.hashCode()
        r = 31 * r + filename.hashCode()
        r = 31 * r + sha256Hex.hashCode()
        r = 31 * r + payloadBytes.contentHashCode()
        return r
    }
}

/**
 * Multi-asset proprietary .mrf.pak container.
 */
data class MrfPackage(
    val packageId: String,
    val displayName: String,
    val version: String,
    val author: String = "Matrix Raceforge",
    val entries: List<MrfPackageEntry>
)

const val SURFACE_FLAG_OFFROAD = 0
const val SURFACE_FLAG_ROAD = 1
const val SURFACE_FLAG_CURB = 2
const val SURFACE_FLAG_BRIDGE = 3
const val SURFACE_FLAG_SHORTCUT = 4
const val SURFACE_FLAG_START = 5
