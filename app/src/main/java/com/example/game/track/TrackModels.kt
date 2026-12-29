package com.example.game.track

import com.example.game.model.BuiltInTrackRecipes
import com.example.game.model.TrackId
import com.example.game.model.TrackJumpSpec
import com.example.game.model.TrackRecipe
import com.example.game.model.TrackShortcutSpec
import com.example.game.model.TrackSurface
import kotlin.math.sqrt

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3): Vec3 = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3): Vec3 = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float): Vec3 = Vec3(x * s, y * s, z * s)
    fun length(): Float = sqrt(x * x + y * y + z * z)
    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-5f) Vec3(x / len, y / len, z / len) else Vec3(0f, 1f, 0f)
    }
    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )
}

data class TrackSample(
    val index: Int,
    val position: Vec3,
    val forward: Vec3,
    val right: Vec3,
    val up: Vec3,
    val distanceFromStart: Float,
    val curvature: Float,
    val surface: TrackSurface = TrackSurface.ASPHALT,
    val t: Float = 0f,
    val baseY: Float = position.y,
    val inGap: Boolean = false,
    val nearShortcutMouth: Boolean = false
)

data class TrackProjection(
    val sampleIndex: Int,
    val sample: TrackSample,
    val lateralOffset: Float,
    val distanceSq: Float,
    val normalizedProgress: Float // 0f..1f along lap
)

data class MinimapPoint(val nx: Float, val nz: Float)

data class TrackShortcutRuntime(
    val index: Int,
    val spec: TrackShortcutSpec,
    val samples: List<TrackSample>,
    val totalLength: Float,
    val halfWidth: Float = 3.5f
) {
    fun projectPoint(x: Float, z: Float): TrackProjection {
        var bestIdx = 0
        var bestDistSq = Float.MAX_VALUE
        for (i in samples.indices) {
            val s = samples[i]
            val dx = x - s.position.x
            val dz = z - s.position.z
            val dSq = dx * dx + dz * dz
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                bestIdx = i
            }
        }
        val sample = samples[bestIdx]
        val dx = x - sample.position.x
        val dz = z - sample.position.z
        val lateral = dx * sample.right.x + dz * sample.right.z
        val u = if (samples.size > 1) bestIdx.toFloat() / (samples.size - 1).toFloat() else 0f
        val normProgress = (spec.tA + (spec.tB - spec.tA) * u).coerceIn(0f, 0.9999f)
        return TrackProjection(
            sampleIndex = bestIdx,
            sample = sample,
            lateralOffset = lateral,
            distanceSq = bestDistSq,
            normalizedProgress = normProgress
        )
    }

    /**
     * Smoothly interpolates vertical height along the two bracketing shortcut samples
     * so driving shortcuts across hills never snaps or bounces at discrete sample edges.
     */
    fun interpolatedHeightAt(x: Float, z: Float, proj: TrackProjection): Float {
        if (samples.size < 2) return proj.sample.position.y
        val idx = proj.sampleIndex.coerceIn(0, samples.lastIndex)
        val curr = samples[idx]
        val dx = x - curr.position.x
        val dz = z - curr.position.z
        val along = dx * curr.forward.x + dz * curr.forward.z
        val neighborIdx = when {
            along >= 0f && idx < samples.lastIndex -> idx + 1
            along < 0f && idx > 0 -> idx - 1
            else -> return curr.position.y
        }
        val neighbor = samples[neighborIdx]
        val segDx = neighbor.position.x - curr.position.x
        val segDz = neighbor.position.z - curr.position.z
        val segLenSq = segDx * segDx + segDz * segDz
        if (segLenSq < 1e-4f) return curr.position.y
        val t = ((dx * segDx + dz * segDz) / segLenSq).coerceIn(0f, 1f)
        return curr.position.y + (neighbor.position.y - curr.position.y) * t
    }
}

data class TrackDefinition(
    val trackId: TrackId,
    val samples: List<TrackSample>,
    val totalLength: Float,
    val roadHalfWidth: Float,
    val minimapPoints: List<MinimapPoint>,
    val minX: Float,
    val maxX: Float,
    val minZ: Float,
    val maxZ: Float,
    val recipe: TrackRecipe = BuiltInTrackRecipes.HIGHLAND,
    val shortcuts: List<TrackShortcutRuntime> = emptyList(),
    val jump: TrackJumpSpec? = recipe.jump,
    val slopePct: Float = recipe.defaultSlopePct
) {
    val sampleCount: Int get() = samples.size

    val worldSurface: WorldSurface by lazy(LazyThreadSafetyMode.PUBLICATION) {
        WorldSurface.build(this)
    }

    fun sampleAt(index: Int): TrackSample {
        val n = samples.size
        val wrapped = ((index % n) + n) % n
        return samples[wrapped]
    }

    fun isGapAt(t: Float): Boolean {
        val j = jump ?: return false
        val nt = ((t % 1f) + 1f) % 1f
        return nt > j.gapStartT && nt < j.gapEndT
    }

    fun isNearShortcutMouth(t: Float): Boolean {
        if (shortcuts.isEmpty()) return false
        val nt = ((t % 1f) + 1f) % 1f
        for (sc in shortcuts) {
            if (kotlin.math.abs(nt - sc.spec.tA) < 0.014f || kotlin.math.abs(nt - sc.spec.tB) < 0.014f) {
                return true
            }
        }
        return false
    }

    fun sampleIndexAtT(t: Float): Int {
        val nt = ((t % 1f) + 1f) % 1f
        return (nt * samples.size).toInt().coerceIn(0, (samples.size - 1).coerceAtLeast(0))
    }

    fun normalizeWorldToMinimap(x: Float, z: Float): Pair<Float, Float> {
        val span = maxOf(maxX - minX, maxZ - minZ, 1f)
        val cx = (minX + maxX) * 0.5f
        val cz = (minZ + maxZ) * 0.5f
        val nx = 0.5f + ((x - cx) / span) * 0.86f
        val nz = 0.5f + ((z - cz) / span) * 0.86f
        return nx.coerceIn(0f, 1f) to nz.coerceIn(0f, 1f)
    }

    fun projectPoint(x: Float, z: Float, hintIndex: Int? = null): TrackProjection {
        val n = samples.size
        var bestIdx = 0
        var bestDistSq = Float.MAX_VALUE

        if (hintIndex != null && hintIndex in 0 until n) {
            val avgSeg = (totalLength / n.coerceAtLeast(1)).coerceAtLeast(1f)
            val window = kotlin.math.max(28, (110f / avgSeg).toInt()).coerceAtMost(n / 2)
            for (offset in -window..window) {
                val idx = ((hintIndex + offset) % n + n) % n
                val s = samples[idx]
                val dx = x - s.position.x
                val dz = z - s.position.z
                val dSq = dx * dx + dz * dz
                if (dSq < bestDistSq) {
                    bestDistSq = dSq
                    bestIdx = idx
                }
            }
            if (bestDistSq > 60f * 60f) {
                for (idx in 0 until n) {
                    val s = samples[idx]
                    val dx = x - s.position.x
                    val dz = z - s.position.z
                    val dSq = dx * dx + dz * dz
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq
                        bestIdx = idx
                    }
                }
            }
        } else {
            for (idx in 0 until n) {
                val s = samples[idx]
                val dx = x - s.position.x
                val dz = z - s.position.z
                val dSq = dx * dx + dz * dz
                if (dSq < bestDistSq) {
                    bestDistSq = dSq
                    bestIdx = idx
                }
            }
        }

        val sample = samples[bestIdx]
        val dx = x - sample.position.x
        val dz = z - sample.position.z
        val lateral = dx * sample.right.x + dz * sample.right.z
        val normProgress = (sample.distanceFromStart / totalLength).coerceIn(0f, 0.9999f)
        return TrackProjection(
            sampleIndex = bestIdx,
            sample = sample,
            lateralOffset = lateral,
            distanceSq = bestDistSq,
            normalizedProgress = normProgress
        )
    }

    fun gridSpawnPose(slotIndex: Int): Pair<Vec3, Float> {
        val row = slotIndex / 2
        val col = if (slotIndex % 2 == 0) -1f else 1f
        val backMeters = 6f + row * 7.5f
        val sampleIndex = ((samples.size - (backMeters / (totalLength / samples.size)).toInt()) % samples.size + samples.size) % samples.size
        val s = samples[sampleIndex]
        val lat = col * (roadHalfWidth * 0.36f)
        val pos = Vec3(
            s.position.x + s.right.x * lat,
            s.position.y,
            s.position.z + s.right.z * lat
        )
        val yaw = kotlin.math.atan2(s.forward.x, s.forward.z)
        return pos to yaw
    }
}
