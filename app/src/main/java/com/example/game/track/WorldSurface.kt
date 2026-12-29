package com.example.game.track

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Result of sampling four exact tire contact points onto the unified [WorldSurface].
 */
data class WheelPlane(
    val centerY: Float,
    val pitch: Float,
    val roll: Float,
    val hFL: Float,
    val hFR: Float,
    val hRL: Float,
    val hRR: Float
)

/**
 * Single authoritative pure-Kotlin 3D landscape sculpture shared by:
 *  - terrain mesh generation ([com.example.game.render.TerrainHeightfieldBuilder]),
 *  - conformal road & shortcut placement,
 *  - unified road + shortcut prop clearance checks,
 *  - vehicle 4-wheel tire grounding & body pitch/roll,
 *  - chase camera terrain floor clamping.
 */
class WorldSurface(
    val cellSize: Float,
    val originX: Float,
    val originZ: Float,
    val gridW: Int,
    val gridH: Int,
    val heights: FloatArray,
    val normX: FloatArray,
    val normY: FloatArray,
    val normZ: FloatArray,
    val corridorDist: FloatArray,
    val eastShoreX: Float?,
    val oceanY: Float,
    val hasHills: Boolean,
    val isFlat: Boolean,
    val minH: Float,
    val maxH: Float,
    private val buckets: HashMap<Long, MutableList<CorridorSample>>
) {
    /**
     * Bilinearly samples the exact sculpted surface height at world (x, z).
     */
    fun heightAt(x: Float, z: Float): Float {
        val fx = (x - originX) / cellSize
        val fz = (z - originZ) / cellSize
        val ix = floor(fx.toDouble()).toInt().coerceIn(0, gridW - 2)
        val iz = floor(fz.toDouble()).toInt().coerceIn(0, gridH - 2)
        val tx = (fx - ix).coerceIn(0f, 1f)
        val tz = (fz - iz).coerceIn(0f, 1f)

        val h00 = heights[iz * gridW + ix]
        val h10 = heights[iz * gridW + ix + 1]
        val h01 = heights[(iz + 1) * gridW + ix]
        val h11 = heights[(iz + 1) * gridW + ix + 1]

        val hx0 = h00 + (h10 - h00) * tx
        val hx1 = h01 + (h11 - h01) * tx
        return hx0 + (hx1 - hx0) * tz
    }

    /**
     * Samples the approximate unit normal of the sculpted surface at world (x, z).
     */
    fun normalAt(x: Float, z: Float): Vec3 {
        val ix = ((x - originX) / cellSize).toInt().coerceIn(0, gridW - 1)
        val iz = ((z - originZ) / cellSize).toInt().coerceIn(0, gridH - 1)
        val idx = iz * gridW + ix
        return Vec3(normX[idx], normY[idx], normZ[idx])
    }

    /**
     * Fast O(1) spatial-bucket clearance test against ALL main road segments AND ALL shortcut
     * lanes + mouths so zero trees, rocks, pylons, or buildings spawn on any driveable surface.
     *
     * @param margin extra distance outside the road/shortcut half-width edge.
     * @param ignoreMainIdx optional main-track index whose immediate neighborhood (+/- 8 samples)
     *                      is ignored (used for trackside pylons/chevrons anchored beside sample i).
     *                      Shortcuts are NEVER ignored.
     * @param totalMainSamples circular sample count for wrapping [ignoreMainIdx].
     */
    fun hasPropClearance(
        x: Float,
        z: Float,
        margin: Float,
        ignoreMainIdx: Int? = null,
        totalMainSamples: Int = 0
    ): Boolean {
        val gx = floor((x / BUCKET_SIZE).toDouble()).toInt()
        val gz = floor((z / BUCKET_SIZE).toDouble()).toInt()
        for (dz in -1..1) {
            for (dx in -1..1) {
                val list = buckets[packKey(gx + dx, gz + dz)] ?: continue
                for (k in 0 until list.size) {
                    val cs = list[k]
                    if (!cs.isShortcut && ignoreMainIdx != null && totalMainSamples > 0) {
                        val rawDiff = abs(cs.sampleIndex - ignoreMainIdx)
                        val circDiff = min(rawDiff, totalMainSamples - rawDiff)
                        if (circDiff <= 8) continue
                    }
                    val required = cs.halfWidth + margin
                    val ddx = x - cs.x
                    val ddz = z - cs.z
                    if (ddx * ddx + ddz * ddz < required * required) return false
                }
            }
        }
        return true
    }

    /**
     * Samples the 4 wheel contact heights (FL, FR, RL, RR) using the exact same OpenGL yaw basis
     * as [com.example.game.render.GlRaceRenderer.drawCar] and [com.example.game.physics.CarSkinHull]:
     *   local +Z (front) -> (sin(yaw), 0, cos(yaw))
     *   local +X (left)  -> (cos(yaw), 0, -sin(yaw))
     *
     * Returns centerY grounded >= center surface height, plus exact OpenGL pitch and roll signs:
     *   pitch < 0 tilts nose UP (matches uphill forward.y > 0)
     *   roll  > 0 lifts left side (+X) UP
     */
    fun sampleWheelPlane(
        x: Float,
        z: Float,
        headingYaw: Float,
        halfTrack: Float,
        halfWheelbase: Float,
        heightSampler: (Float, Float) -> Float = ::heightAt
    ): WheelPlane {
        val s = sin(headingYaw)
        val c = cos(headingYaw)
        val hFL = heightSampler(x + halfTrack * c + halfWheelbase * s, z - halfTrack * s + halfWheelbase * c)
        val hFR = heightSampler(x - halfTrack * c + halfWheelbase * s, z + halfTrack * s + halfWheelbase * c)
        val hRL = heightSampler(x + halfTrack * c - halfWheelbase * s, z - halfTrack * s - halfWheelbase * c)
        val hRR = heightSampler(x - halfTrack * c - halfWheelbase * s, z + halfTrack * s - halfWheelbase * c)

        val avgY = (hFL + hFR + hRL + hRR) * 0.25f
        val centerH = heightSampler(x, z)
        // Guard against bridging tightly across a sharp crest so the undertray never clips underground
        val groundY = max(avgY, centerH)

        val frontAvg = (hFL + hFR) * 0.5f
        val rearAvg = (hRL + hRR) * 0.5f
        val leftAvg = (hFL + hRL) * 0.5f
        val rightAvg = (hFR + hRR) * 0.5f

        val wbSpan = (halfWheelbase * 2f).coerceAtLeast(1.2f)
        val trackSpan = (halfTrack * 2f).coerceAtLeast(0.8f)

        val pitch = (-atan2(frontAvg - rearAvg, wbSpan)).coerceIn(-0.56f, 0.56f)
        val roll = atan2(leftAvg - rightAvg, trackSpan).coerceIn(-0.42f, 0.42f)

        return WheelPlane(
            centerY = groundY,
            pitch = pitch,
            roll = roll,
            hFL = hFL,
            hFR = hFR,
            hRL = hRL,
            hRR = hRR
        )
    }

    /**
     * Convenience helper ensuring a chase camera never dips beneath the sculpted terrain surface.
     */
    fun clampCameraY(camX: Float, camY: Float, camZ: Float, minClearance: Float = 1.85f): Float {
        return max(camY, heightAt(camX, camZ) + minClearance)
    }

    class CorridorSample(
        val x: Float,
        val y: Float,
        val z: Float,
        val halfWidth: Float,
        val isShortcut: Boolean,
        val sampleIndex: Int
    )

    companion object {
        const val BUCKET_SIZE = 64f
        private const val ROAD_MARGIN = 192f
        private const val FLAT_MARGIN = 260f
        private const val BEACH_SHORE_OFFSET = 28f
        private const val BEACH_SLOPE_WIDTH = 48f

        fun build(track: TrackDefinition): WorldSurface {
            val recipe = track.recipe
            val hasHills = recipe.hasHills
            val isFlat = !hasHills
            var cellSize = when {
                recipe.isSandbox -> 52f
                isFlat -> 56f
                else -> 28f
            }
            val margin = if (isFlat) FLAT_MARGIN else ROAD_MARGIN
            val spanX = (track.maxX - track.minX) + margin * 2f
            val spanZ = (track.maxZ - track.minZ) + margin * 2f
            val maxSpan = max(spanX, spanZ)
            if (maxSpan / cellSize > 150f) {
                cellSize = maxSpan / 150f
            }

            val minX = floor(((track.minX - margin) / cellSize).toDouble()).toFloat() * cellSize
            val minZ = floor(((track.minZ - margin) / cellSize).toDouble()).toFloat() * cellSize
            val maxX = floor(((track.maxX + margin) / cellSize).toDouble()).toFloat() * cellSize + cellSize
            val maxZ = floor(((track.maxZ + margin) / cellSize).toDouble()).toFloat() * cellSize + cellSize

            val gridW = (((maxX - minX) / cellSize).toInt() + 1).coerceIn(10, 180)
            val gridH = (((maxZ - minZ) / cellSize).toInt() + 1).coerceIn(10, 180)

            val buckets = HashMap<Long, MutableList<CorridorSample>>(2048)
            fun addSample(s: CorridorSample) {
                val gx = floor((s.x / BUCKET_SIZE).toDouble()).toInt()
                val gz = floor((s.z / BUCKET_SIZE).toDouble()).toInt()
                buckets.getOrPut(packKey(gx, gz)) { ArrayList(6) }.add(s)
            }

            val rw = track.roadHalfWidth
            for (i in 0 until track.sampleCount) {
                val s = track.sampleAt(i)
                if (s.inGap) continue
                addSample(CorridorSample(s.position.x, s.position.y, s.position.z, rw, false, i))
            }
            for (sc in track.shortcuts) {
                for (k in sc.samples.indices) {
                    val s = sc.samples[k]
                    addSample(CorridorSample(s.position.x, s.position.y, s.position.z, sc.halfWidth, true, k))
                }
            }

            val eastShoreX = if (recipe.hasEastOcean) track.maxX + BEACH_SHORE_OFFSET else null
            val oceanY = if (eastShoreX != null) {
                recipe.elevation.baseOffset - 2.4f
            } else {
                -4.0f
            }

            val jump = track.jump
            val jumpWaterInfo = if (jump != null && jump.waterY != null) {
                val gs = track.sampleAt(track.sampleIndexAtT(jump.gapStartT))
                val ge = track.sampleAt(track.sampleIndexAtT(jump.gapEndT))
                val midX = (gs.position.x + ge.position.x) * 0.5f
                val midZ = (gs.position.z + ge.position.z) * 0.5f
                val baseY = (gs.baseY + ge.baseY) * 0.5f
                val dx = ge.position.x - gs.position.x
                val dz = ge.position.z - gs.position.z
                val len = hypot(dx, dz).coerceAtLeast(0.001f)
                val fx = dx / len
                val fz = dz / len
                JumpChannel(
                    midX = midX,
                    midZ = midZ,
                    fx = fx,
                    fz = fz,
                    px = -fz,
                    pz = fx,
                    halfFwd = jump.channelHalfWidth * 0.92f,
                    halfPerp = jump.channelPerpHalf * 0.92f,
                    bedY = baseY + jump.waterY - 2.2f
                )
            } else {
                null
            }

            val heights = FloatArray(gridW * gridH)
            val corridorDist = FloatArray(gridW * gridH)

            // Sculpt smooth landscape heightfield flush with road & shortcut beds (zero deep trench!)
            for (iz in 0 until gridH) {
                val vz = minZ + iz * cellSize
                val gz = floor((vz / BUCKET_SIZE).toDouble()).toInt()
                for (ix in 0 until gridW) {
                    val vx = minX + ix * cellSize
                    val idx = iz * gridW + ix

                    var rawY = if (hasHills) {
                        recipe.elevation.evaluate(vx, vz, track.slopePct)
                    } else {
                        recipe.elevation.baseOffset - 0.04f
                    }

                    // Beach shoreline slopes smoothly beneath oceanY strictly east of eastShoreX
                    if (eastShoreX != null && vx > eastShoreX) {
                        val t = ((vx - eastShoreX) / BEACH_SLOPE_WIDTH).coerceIn(0f, 1f)
                        val s = smoothStep(t)
                        val bedY = oceanY - 4.2f
                        rawY += (min(rawY, bedY) - rawY) * s
                    }

                    val gx = floor((vx / BUCKET_SIZE).toDouble()).toInt()
                    var bestDist = Float.MAX_VALUE
                    var bestTargetY = rawY
                    var bestHalfW = rw
                    var bestClearance = 0.08f

                    for (dz in -1..1) {
                        for (dx in -1..1) {
                            val list = buckets[packKey(gx + dx, gz + dz)] ?: continue
                            for (k in 0 until list.size) {
                                val cs = list[k]
                                val d = hypot(vx - cs.x, vz - cs.z)
                                if (d < bestDist) {
                                    bestDist = d
                                    bestTargetY = cs.y
                                    bestHalfW = cs.halfWidth
                                    bestClearance = if (cs.isShortcut) 0.06f else 0.08f
                                }
                            }
                        }
                    }
                    corridorDist[idx] = bestDist

                    var h = rawY
                    val innerR = bestHalfW + (if (hasHills) cellSize * 0.55f else 5.5f)
                    val outerR = innerR + (if (hasHills) 26f else 14f)
                    if (bestDist < outerR) {
                        val seatY = bestTargetY - bestClearance
                        val weight = if (bestDist <= innerR) {
                            1f
                        } else {
                            1f - smoothStep(((bestDist - innerR) / (outerR - innerR)).coerceIn(0f, 1f))
                        }
                        h = if (hasHills) {
                            rawY + (seatY - rawY) * weight
                        } else {
                            min(rawY, seatY)
                        }
                    }

                    if (bestDist < bestHalfW + cellSize * 0.65f) {
                        h = min(h, bestTargetY - bestClearance)
                    }

                    if (jumpWaterInfo != null) {
                        val jdx = vx - jumpWaterInfo.midX
                        val jdz = vz - jumpWaterInfo.midZ
                        val along = abs(jdx * jumpWaterInfo.fx + jdz * jumpWaterInfo.fz)
                        val across = abs(jdx * jumpWaterInfo.px + jdz * jumpWaterInfo.pz)
                        if (along < jumpWaterInfo.halfFwd && across < jumpWaterInfo.halfPerp) {
                            val edgeF = min(
                                ((jumpWaterInfo.halfFwd - along) / 14f).coerceIn(0f, 1f),
                                ((jumpWaterInfo.halfPerp - across) / 14f).coerceIn(0f, 1f)
                            )
                            val s = smoothStep(edgeF)
                            h += (jumpWaterInfo.bedY - h) * s
                        }
                    }

                    heights[idx] = h
                }
            }

            // Conformal quad-corner guard: keeps terrain flush just under roads/shortcuts without poking through crests
            fun depressQuadCorners(x: Float, y: Float, z: Float, clearance: Float) {
                val fx = (x - minX) / cellSize
                val fz = (z - minZ) / cellSize
                val ix = floor(fx.toDouble()).toInt().coerceIn(0, gridW - 2)
                val iz = floor(fz.toDouble()).toInt().coerceIn(0, gridH - 2)
                val capY = y - clearance
                val i00 = iz * gridW + ix
                val i10 = iz * gridW + ix + 1
                val i01 = (iz + 1) * gridW + ix
                val i11 = (iz + 1) * gridW + ix + 1
                if (heights[i00] > capY) heights[i00] = capY
                if (heights[i10] > capY) heights[i10] = capY
                if (heights[i01] > capY) heights[i01] = capY
                if (heights[i11] > capY) heights[i11] = capY
            }
            for (i in 0 until track.sampleCount) {
                val s = track.sampleAt(i)
                if (s.inGap) continue
                depressQuadCorners(s.position.x, s.position.y, s.position.z, 0.12f)
                val edgeOff = rw + 0.5f
                depressQuadCorners(s.position.x - s.right.x * edgeOff, s.position.y, s.position.z - s.right.z * edgeOff, 0.08f)
                depressQuadCorners(s.position.x + s.right.x * edgeOff, s.position.y, s.position.z + s.right.z * edgeOff, 0.08f)
            }
            for (sc in track.shortcuts) {
                for (s in sc.samples) {
                    depressQuadCorners(s.position.x, s.position.y, s.position.z, 0.08f)
                    val edgeOff = sc.halfWidth + 0.35f
                    depressQuadCorners(s.position.x - s.right.x * edgeOff, s.position.y, s.position.z - s.right.z * edgeOff, 0.06f)
                    depressQuadCorners(s.position.x + s.right.x * edgeOff, s.position.y, s.position.z + s.right.z * edgeOff, 0.06f)
                }
            }

            // Compute smooth central-difference normals shared by terrain shading and slope checks
            val normX = FloatArray(gridW * gridH)
            val normY = FloatArray(gridW * gridH)
            val normZ = FloatArray(gridW * gridH)
            for (iz in 0 until gridH) {
                val izD = (iz - 1).coerceAtLeast(0)
                val izU = (iz + 1).coerceAtMost(gridH - 1)
                for (ix in 0 until gridW) {
                    val ixL = (ix - 1).coerceAtLeast(0)
                    val ixR = (ix + 1).coerceAtMost(gridW - 1)
                    val hL = heights[iz * gridW + ixL]
                    val hR = heights[iz * gridW + ixR]
                    val hD = heights[izD * gridW + ix]
                    val hU = heights[izU * gridW + ix]
                    var nx = hL - hR
                    var ny = 2f * cellSize
                    var nz = hD - hU
                    val inv = 1f / sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                    nx *= inv
                    ny *= inv
                    nz *= inv
                    val idx = iz * gridW + ix
                    normX[idx] = nx
                    normY[idx] = ny
                    normZ[idx] = nz
                }
            }

            var minH = Float.POSITIVE_INFINITY
            var maxH = Float.NEGATIVE_INFINITY
            for (v in heights) {
                if (v < minH) minH = v
                if (v > maxH) maxH = v
            }

            return WorldSurface(
                cellSize = cellSize,
                originX = minX,
                originZ = minZ,
                gridW = gridW,
                gridH = gridH,
                heights = heights,
                normX = normX,
                normY = normY,
                normZ = normZ,
                corridorDist = corridorDist,
                eastShoreX = eastShoreX,
                oceanY = oceanY,
                hasHills = hasHills,
                isFlat = isFlat,
                minH = minH,
                maxH = maxH,
                buckets = buckets
            )
        }

        private fun smoothStep(t: Float): Float = t * t * (3f - 2f * t)

        private fun packKey(gx: Int, gz: Int): Long =
            (gx.toLong() shl 32) or (gz.toLong() and 0xffffffffL)

        private class JumpChannel(
            val midX: Float,
            val midZ: Float,
            val fx: Float,
            val fz: Float,
            val px: Float,
            val pz: Float,
            val halfFwd: Float,
            val halfPerp: Float,
            val bedY: Float
        )
    }
}
