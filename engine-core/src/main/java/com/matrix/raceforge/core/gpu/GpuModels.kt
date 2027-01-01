package com.matrix.raceforge.core.gpu

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class GpuShadingMode(val index: Int, val label: String) {
    PBR(0, "PBR"),
    ALBEDO(1, "Albedo"),
    NORMALS(2, "Normals"),
    ROUGH_METAL(3, "Rough/Metal"),
    SLOPE_HEAT(4, "Slope"),
    WIRE_OVERLAY(5, "Wire");
}

enum class GpuShadowQuality(val resolution: Int, val label: String) {
    OFF(0, "Off"),
    MEDIUM(1024, "1K"),
    HIGH(2048, "2K");
}

enum class GpuMsaaOption(val samples: Int, val label: String) {
    OFF(0, "Off"),
    X2(2, "2x"),
    X4(4, "4x");
}

data class GpuPipelineConfig(
    val shadingMode: GpuShadingMode = GpuShadingMode.PBR,
    val shadowQuality: GpuShadowQuality = GpuShadowQuality.HIGH,
    val msaa: GpuMsaaOption = GpuMsaaOption.X2,
    val bloomEnabled: Boolean = true,
    val renderScale: Float = 1.0f,
    val scatterInstances: Int = 180,
    val bakeResolution: Int = 512,
    val preferCompute: Boolean = true,
    val showTelemetry: Boolean = true,
    val showGrid: Boolean = true,
    val showSockets: Boolean = true
)

data class GpuCapabilities(
    val rendererName: String = "Unknown GPU",
    val vendorName: String = "Unknown",
    val glVersionString: String = "OpenGL ES 3.0",
    val majorVersion: Int = 3,
    val minorVersion: Int = 0,
    val hasGles31Compute: Boolean = false,
    val hasFloatColorBuffer: Boolean = false,
    val maxTextureSize: Int = 2048,
    val maxMsaaSamples: Int = 0
) {
    val tierLabel: String
        get() = if (hasGles31Compute) "GLES ${majorVersion}.${minorVersion} COMPUTE" else "GLES ${majorVersion}.${minorVersion}"
}

data class GpuTelemetry(
    val fps: Int = 0,
    val frameTimeMs: Float = 0f,
    val drawCalls: Int = 0,
    val triangles: Int = 0,
    val instances: Int = 0,
    val vramBytes: Long = 0L,
    val shadowRes: Int = 0,
    val activeMsaa: Int = 0,
    val computeActive: Boolean = false,
    val computeDispatchMs: Float = 0f,
    val renderWidthPx: Int = 0,
    val renderHeightPx: Int = 0,
    val capabilities: GpuCapabilities = GpuCapabilities()
) {
    val vramMbText: String get() = String.format("%.2f MB", vramBytes.toDouble() / (1024.0 * 1024.0))
}

data class ShadowFrustumParams(
    val halfExtent: Float,
    val nearPlane: Float,
    val farPlane: Float
)

/**
 * Pure-Kotlin GPU pipeline math helpers (unit-testable on JVM without EGL).
 */
object GpuConfigMath {

    fun parseGlVersion(versionStr: String?): Pair<Int, Int> {
        if (versionStr.isNullOrBlank()) return 3 to 0
        val match = Regex("(\\d+)\\.(\\d+)").find(versionStr) ?: return 3 to 0
        val maj = match.groupValues[1].toIntOrNull() ?: 3
        val min = match.groupValues[2].toIntOrNull() ?: 0
        return maj to min
    }

    fun computeScaledSize(widthPx: Int, heightPx: Int, scale: Float): Pair<Int, Int> {
        val clamped = scale.coerceIn(0.5f, 1.0f)
        val w = max(64, (max(1, widthPx) * clamped).roundToInt())
        val h = max(64, (max(1, heightPx) * clamped).roundToInt())
        return w to h
    }

    fun resolveMsaaSamples(requested: Int, maxSupported: Int): Int {
        if (requested <= 0 || maxSupported < 2) return 0
        return when {
            requested >= 4 && maxSupported >= 4 -> 4
            maxSupported >= 2 -> 2
            else -> 0
        }
    }

    fun resolveShadowResolution(requested: Int, maxTextureSize: Int): Int {
        if (requested <= 0) return 0
        return min(requested, maxTextureSize).coerceAtLeast(256)
    }

    fun computeShadowFrustum(sceneRadius: Float): ShadowFrustumParams {
        val r = sceneRadius.coerceIn(4f, 320f)
        val half = r * 1.18f
        return ShadowFrustumParams(
            halfExtent = half,
            nearPlane = 1.0f,
            farPlane = max(40f, r * 4.5f)
        )
    }

    fun estimateMeshVramBytes(vertexCount: Int, indexCount: Int, strideBytes: Int = 56): Long =
        vertexCount.toLong() * strideBytes.toLong() + indexCount.toLong() * 4L

    fun clampBakeResolution(requested: Int, maxTextureSize: Int): Int {
        val safeMax = min(1024, maxTextureSize)
        return when {
            requested >= 1024 && safeMax >= 1024 -> 1024
            requested >= 512 && safeMax >= 512 -> 512
            else -> 256.coerceAtMost(safeMax.coerceAtLeast(64))
        }
    }
}
