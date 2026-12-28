package com.example.game.physics

import com.example.game.assets.CpuMeshData
import com.example.game.model.CarWheelAnchor
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 2D convex outer-skin hull in car-local XZ coordinates derived directly from a car's
 * 3D model vertices (body, bumpers, fenders, spare tire, wing, and outer wheel edges).
 * Vertices are stored in counter-clockwise order with zero-allocation projection helpers.
 */
class CarSkinHull(
    val xs: FloatArray,
    val zs: FloatArray
) {
    val count: Int = min(xs.size, zs.size)
    val minX: Float
    val maxX: Float
    val minZ: Float
    val maxZ: Float
    val maxRadius: Float

    init {
        var mnX = Float.POSITIVE_INFINITY
        var mxX = Float.NEGATIVE_INFINITY
        var mnZ = Float.POSITIVE_INFINITY
        var mxZ = Float.NEGATIVE_INFINITY
        var maxR = 0f
        for (i in 0 until count) {
            val x = xs[i]
            val z = zs[i]
            if (x < mnX) mnX = x
            if (x > mxX) mxX = x
            if (z < mnZ) mnZ = z
            if (z > mxZ) mxZ = z
            val r = hypot(x, z)
            if (r > maxR) maxR = r
        }
        minX = if (count > 0) mnX else -0.92f
        maxX = if (count > 0) mxX else 0.92f
        minZ = if (count > 0) mnZ else -2.10f
        maxZ = if (count > 0) mxZ else 2.10f
        maxRadius = if (count > 0) maxR else 2.29f
    }

    /**
     * Writes the world-space XZ coordinates of this hull rotated by [headingYaw] and translated by ([carX], [carZ]).
     */
    fun writeWorldVertices(
        carX: Float,
        carZ: Float,
        headingYaw: Float,
        outX: FloatArray,
        outZ: FloatArray
    ) {
        val s = sin(headingYaw)
        val c = cos(headingYaw)
        for (i in 0 until count) {
            val lx = xs[i]
            val lz = zs[i]
            outX[i] = carX + lx * c + lz * s
            outZ[i] = carZ - lx * s + lz * c
        }
    }

    /**
     * Computes min and max lateral projection of this hull relative to a track normal ([rightX], [rightZ]).
     */
    fun lateralExtents(headingYaw: Float, rightX: Float, rightZ: Float): FloatArray {
        val s = sin(headingYaw)
        val c = cos(headingYaw)
        var mn = Float.POSITIVE_INFINITY
        var mx = Float.NEGATIVE_INFINITY
        for (i in 0 until count) {
            val lx = xs[i]
            val lz = zs[i]
            val wx = lx * c + lz * s
            val wz = -lx * s + lz * c
            val proj = wx * rightX + wz * rightZ
            if (proj < mn) mn = proj
            if (proj > mx) mx = proj
        }
        return floatArrayOf(mn, mx)
    }

    data class SatResult(
        val colliding: Boolean,
        val normalX: Float,
        val normalZ: Float,
        val depth: Float
    )

    companion object {
        const val MAX_HULL_VERTICES = 14
        const val GUARDRAIL_INNER_OFFSET = 1.03f // curbW (0.85f) + rail gap (0.18f) in ProceduralMesh.kt

        /**
         * Exact outer-skin hull for the resized 4.20m x 1.84m procedural Tarmac Wheelers starter car.
         * Covers front splitter (z=+2.10), fenders (+/-0.92), rear wing/exhaust (z=-2.08).
         */
        val STARTER_SKIN_HULL: CarSkinHull = fromPoints(
            listOf(
                -0.88f to -2.08f,
                0.88f to -2.08f,
                0.92f to -1.67f,
                0.92f to 1.66f,
                0.88f to 2.10f,
                -0.88f to 2.10f,
                -0.92f to 1.66f,
                -0.92f to -1.67f
            )
        )

        /**
         * Extracts a tight 2D outer convex hull straight from a parsed 3D GLB/OBJ skin mesh
         * (12 floats per vertex: pos3, nrm3, uv2, col4).
         * Optionally expands the perimeter with outer wheel bounds if wheels protrude past the body.
         */
        fun fromCpuMesh(
            vertices: FloatArray,
            stride: Int = CpuMeshData.FLOATS_PER_VERTEX,
            wheelAnchors: List<CarWheelAnchor>? = null,
            wheelHalfWidth: Float = 0.11f,
            wheelRadius: Float = 0.33f
        ): CarSkinHull {
            val count = vertices.size / stride
            if (count < 3) return STARTER_SKIN_HULL
            val pts = ArrayList<Pair<Float, Float>>(min(count, 4096) + 16)
            // Quantize slightly to deduplicate identical low-poly vertices quickly without losing silhouette precision.
            val step = if (count > 6000) count / 6000 else 1
            var i = 0
            while (i < count) {
                val base = i * stride
                val x = vertices[base]
                val z = vertices[base + 2]
                if (x.isFinite() && z.isFinite()) {
                    pts.add(x to z)
                }
                i += step
            }
            if (wheelAnchors != null) {
                for (a in wheelAnchors) {
                    val signX = if (a.x >= 0f) 1f else -1f
                    pts.add((a.x + signX * wheelHalfWidth) to (a.z - wheelRadius * 0.65f))
                    pts.add((a.x + signX * wheelHalfWidth) to (a.z + wheelRadius * 0.65f))
                }
            }
            return fromPoints(pts)
        }

        /**
         * Builds a CCW convex hull using Andrew's monotone chain and caps vertex count cleanly.
         */
        fun fromPoints(rawPoints: List<Pair<Float, Float>>): CarSkinHull {
            if (rawPoints.size < 3) {
                return STARTER_SKIN_HULL
            }
            val sorted = rawPoints
                .filter { it.first.isFinite() && it.second.isFinite() }
                .distinctBy { (x, z) ->
                    ((x * 200f).toInt() shl 16) xor ((z * 200f).toInt() and 0xFFFF)
                }
                .sortedWith(compareBy<Pair<Float, Float>> { it.first }.thenBy { it.second })

            if (sorted.size < 3) {
                return STARTER_SKIN_HULL
            }

            val lower = ArrayList<Pair<Float, Float>>(sorted.size)
            for (p in sorted) {
                while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f) {
                    lower.removeAt(lower.size - 1)
                }
                lower.add(p)
            }

            val upper = ArrayList<Pair<Float, Float>>(sorted.size)
            for (idx in sorted.size - 1 downTo 0) {
                val p = sorted[idx]
                while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f) {
                    upper.removeAt(upper.size - 1)
                }
                upper.add(p)
            }

            lower.removeAt(lower.size - 1)
            upper.removeAt(upper.size - 1)
            val hull = ArrayList<Pair<Float, Float>>(lower.size + upper.size)
            hull.addAll(lower)
            hull.addAll(upper)

            if (hull.size < 3) {
                return STARTER_SKIN_HULL
            }

            val simplified = simplifyHull(hull, MAX_HULL_VERTICES)
            val xs = FloatArray(simplified.size) { simplified[it].first }
            val zs = FloatArray(simplified.size) { simplified[it].second }
            return CarSkinHull(xs, zs)
        }

        private fun cross(o: Pair<Float, Float>, a: Pair<Float, Float>, b: Pair<Float, Float>): Float {
            return (a.first - o.first) * (b.second - o.second) - (a.second - o.second) * (b.first - o.first)
        }

        /**
         * Removes nearly collinear hull vertices that add negligible protrusion until vertex count <= [maxCount].
         */
        private fun simplifyHull(hull: List<Pair<Float, Float>>, maxCount: Int): List<Pair<Float, Float>> {
            val out = ArrayList(hull)
            while (out.size > maxCount && out.size > 4) {
                var removeIdx = 0
                var minArea = Float.POSITIVE_INFINITY
                val n = out.size
                for (i in 0 until n) {
                    val prev = out[(i + n - 1) % n]
                    val curr = out[i]
                    val next = out[(i + 1) % n]
                    val area = abs(cross(prev, curr, next))
                    if (area < minArea) {
                        minArea = area
                        removeIdx = i
                    }
                }
                out.removeAt(removeIdx)
            }
            return out
        }

        /**
         * Exact 2D Separating Axis Theorem (SAT) test between two world-space convex hulls.
         * Returns MTV normal pointing from A toward B and overlap depth (> 0 when colliding).
         */
        fun testSat(
            ax: FloatArray, az: FloatArray, aCount: Int,
            bx: FloatArray, bz: FloatArray, bCount: Int,
            aCenterX: Float, aCenterZ: Float,
            bCenterX: Float, bCenterZ: Float
        ): SatResult {
            var minOverlap = Float.POSITIVE_INFINITY
            var bestNx = 0f
            var bestNz = 0f

            // Check edge normals of A and B
            for (pass in 0..1) {
                val px = if (pass == 0) ax else bx
                val pz = if (pass == 0) az else bz
                val pCount = if (pass == 0) aCount else bCount
                for (i in 0 until pCount) {
                    val j = if (i + 1 < pCount) i + 1 else 0
                    val ex = px[j] - px[i]
                    val ez = pz[j] - pz[i]
                    val lenSq = ex * ex + ez * ez
                    if (lenSq < 1e-8f) continue
                    val invLen = 1f / sqrt(lenSq)
                    // Outward edge normal in XZ
                    val nx = ez * invLen
                    val nz = -ex * invLen

                    var minA = Float.POSITIVE_INFINITY
                    var maxA = Float.NEGATIVE_INFINITY
                    for (k in 0 until aCount) {
                        val d = ax[k] * nx + az[k] * nz
                        if (d < minA) minA = d
                        if (d > maxA) maxA = d
                    }

                    var minB = Float.POSITIVE_INFINITY
                    var maxB = Float.NEGATIVE_INFINITY
                    for (k in 0 until bCount) {
                        val d = bx[k] * nx + bz[k] * nz
                        if (d < minB) minB = d
                        if (d > maxB) maxB = d
                    }

                    val overlap = min(maxA, maxB) - max(minA, minB)
                    if (overlap <= 0f) {
                        return SatResult(false, 0f, 0f, 0f)
                    }
                    if (overlap < minOverlap) {
                        minOverlap = overlap
                        bestNx = nx
                        bestNz = nz
                    }
                }
            }

            // Ensure MTV normal points from A toward B
            val dx = bCenterX - aCenterX
            val dz = bCenterZ - aCenterZ
            if (dx * bestNx + dz * bestNz < 0f) {
                bestNx = -bestNx
                bestNz = -bestNz
            }

            return SatResult(
                colliding = true,
                normalX = bestNx,
                normalZ = bestNz,
                depth = minOverlap
            )
        }
    }
}
