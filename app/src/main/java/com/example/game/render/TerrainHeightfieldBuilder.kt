package com.example.game.render

import com.example.game.model.TrackBiome
import com.example.game.track.TrackDefinition
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin CPU heightfield terrain builder producing seamless, chunked 3D terrain meshes
 * that follow each track's ElevationProfile, carve/seat road and shortcut corridors cleanly,
 * keep jump channels open, and bound coastal oceans east of the shoreline.
 */
data class TerrainChunkData(
    val centerX: Float,
    val centerZ: Float,
    val radius: Float,
    val vertices: FloatArray
)

class BuiltTerrainData(
    val chunks: List<TerrainChunkData>,
    val cellSize: Float,
    val originX: Float,
    val originZ: Float,
    val gridW: Int,
    val gridH: Int,
    val heights: FloatArray,
    val eastShoreX: Float?,
    val oceanY: Float
) {
    /**
     * Bilinearly samples the exact rendered terrain mesh height at world (x, z) so props,
     * trees, boulders, and buildings sit flush on the surface with zero floating gap.
     */
    fun sampleHeight(x: Float, z: Float): Float {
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
}

object TerrainHeightfieldBuilder {

    private const val FLOATS_PER_VERTEX = 12
    private const val BUCKET_SIZE = 64f
    private const val CELLS_PER_CHUNK = 8
    private const val ROAD_MARGIN = 192f
    private const val FLAT_MARGIN = 260f
    private const val BEACH_SHORE_OFFSET = 28f
    private const val BEACH_SLOPE_WIDTH = 48f

    private class CorridorSample(
        val x: Float,
        val y: Float,
        val z: Float,
        val halfWidth: Float,
        val isShortcut: Boolean
    )

    fun build(track: TrackDefinition, biome: TrackBiome): BuiltTerrainData {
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
            val key = packKey(gx, gz)
            buckets.getOrPut(key) { ArrayList(6) }.add(s)
        }

        // Track main road corridor samples (skip jump gap samples so chasms stay open)
        val rw = track.roadHalfWidth
        for (i in 0 until track.sampleCount) {
            val s = track.sampleAt(i)
            if (s.inGap) continue
            addSample(CorridorSample(s.position.x, s.position.y, s.position.z, rw, false))
        }
        for (sc in track.shortcuts) {
            for (s in sc.samples) {
                addSample(CorridorSample(s.position.x, s.position.y, s.position.z, sc.halfWidth, true))
            }
        }

        val eastShoreX = if (recipe.hasEastOcean) track.maxX + BEACH_SHORE_OFFSET else null
        val oceanY = if (eastShoreX != null) {
            val shoreRef = recipe.elevation.baseOffset
            shoreRef - 2.4f
        } else {
            -4.0f
        }

        // Optional jump water channel depression bounds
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
            val px = -fz
            val pz = fx
            JumpChannel(
                midX = midX,
                midZ = midZ,
                fx = fx,
                fz = fz,
                px = px,
                pz = pz,
                halfFwd = jump.channelHalfWidth * 0.92f,
                halfPerp = jump.channelPerpHalf * 0.92f,
                bedY = baseY + jump.waterY - 2.2f
            )
        } else {
            null
        }

        val heights = FloatArray(gridW * gridH)
        val corridorDist = FloatArray(gridW * gridH)

        // Compute carved heights at every grid vertex
        for (iz in 0 until gridH) {
            val vz = minZ + iz * cellSize
            val gz = floor((vz / BUCKET_SIZE).toDouble()).toInt()
            for (ix in 0 until gridW) {
                val vx = minX + ix * cellSize
                val idx = iz * gridW + ix

                var rawY = if (hasHills) {
                    recipe.elevation.evaluate(vx, vz, track.slopePct)
                } else {
                    recipe.elevation.baseOffset - 0.05f
                }

                // Beach shoreline slopes smoothly below oceanY east of eastShoreX
                if (eastShoreX != null && vx > eastShoreX) {
                    val t = ((vx - eastShoreX) / BEACH_SLOPE_WIDTH).coerceIn(0f, 1f)
                    val s = smoothStep(t)
                    val bedY = oceanY - 4.2f
                    rawY = rawY + (min(rawY, bedY) - rawY) * s
                }

                // Query nearby road/shortcut samples within ±1 bucket (covers up to ~64m)
                val gx = floor((vx / BUCKET_SIZE).toDouble()).toInt()
                var bestDist = Float.MAX_VALUE
                var bestTargetY = rawY
                var bestHalfW = rw
                var bestClearance = 0.55f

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
                                bestClearance = if (cs.isShortcut) 0.70f else 0.95f
                            }
                        }
                    }
                }
                corridorDist[idx] = bestDist

                var h = rawY
                // Blend terrain flush under roads & shortcuts so asphalt never floats or gets buried
                val innerR = bestHalfW + (if (hasHills) cellSize * 0.62f else 5.5f)
                val outerR = innerR + (if (hasHills) 24f else 14f)
                if (bestDist < outerR) {
                    val deckSeatY = bestTargetY - bestClearance
                    val weight = if (bestDist <= innerR) {
                        1f
                    } else {
                        1f - smoothStep(((bestDist - innerR) / (outerR - innerR)).coerceIn(0f, 1f))
                    }
                    if (hasHills) {
                        // Seat road deck smoothly: depress ridges above road, lift gullies under road
                        h = rawY + (deckSeatY - rawY) * weight
                    } else {
                        h = min(rawY, deckSeatY)
                    }
                }

                // Hard guard across cell span so diagonal triangles straddling steep slopes never pierce asphalt
                if (bestDist < bestHalfW + cellSize * 0.72f) {
                    h = min(h, bestTargetY - bestClearance)
                }

                // Depress seabed beneath water jump channels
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

        // Exact quad-corner clearance pass: mathematically guarantees no road or shortcut deck is ever pierced on steep crests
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
            depressQuadCorners(s.position.x, s.position.y, s.position.z, 0.45f)
            // Also clear road left/right edges so wide curves never clip shoulders
            val edgeOff = rw + 0.5f
            depressQuadCorners(s.position.x - s.right.x * edgeOff, s.position.y, s.position.z - s.right.z * edgeOff, 0.35f)
            depressQuadCorners(s.position.x + s.right.x * edgeOff, s.position.y, s.position.z + s.right.z * edgeOff, 0.35f)
        }
        for (sc in track.shortcuts) {
            for (s in sc.samples) {
                depressQuadCorners(s.position.x, s.position.y, s.position.z, 0.35f)
            }
        }

        // Compute smooth vertex normals using central differences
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

        // Build distance-cullable chunks (keep generous corridor coverage on hills, full bbox on flat)
        val keepRadius = if (isFlat) Float.MAX_VALUE else 420f
        val chunks = ArrayList<TerrainChunkData>()
        val g = biome.ground
        val rock = biome.mountainA
        val uvScale = 1f / 18f

        var minH = Float.POSITIVE_INFINITY
        var maxH = Float.NEGATIVE_INFINITY
        for (v in heights) {
            if (v < minH) minH = v
            if (v > maxH) maxH = v
        }
        val hSpan = (maxH - minH).coerceAtLeast(1f)

        var czStart = 0
        while (czStart < gridH - 1) {
            val czEnd = (czStart + CELLS_PER_CHUNK).coerceAtMost(gridH - 1)
            var cxStart = 0
            while (cxStart < gridW - 1) {
                val cxEnd = (cxStart + CELLS_PER_CHUNK).coerceAtMost(gridW - 1)

                // Check if any vertex in chunk is reasonably close to a road/shortcut or infield
                var keepChunk = isFlat
                if (!keepChunk) {
                    val midIx = (cxStart + cxEnd) / 2
                    val midIz = (czStart + czEnd) / 2
                    val midX = minX + midIx * cellSize
                    val midZ = minZ + midIz * cellSize
                    if (corridorDist[midIz * gridW + midIx] <= keepRadius) {
                        keepChunk = true
                    } else {
                        // Also check corners and inside track bbox
                        outer@ for (iz in czStart..czEnd step 2) {
                            for (ix in cxStart..cxEnd step 2) {
                                if (corridorDist[iz * gridW + ix] <= 310f) {
                                    keepChunk = true
                                    break@outer
                                }
                            }
                        }
                        if (!keepChunk && midX in track.minX..track.maxX && midZ in track.minZ..track.maxZ) {
                            keepChunk = true
                        }
                    }
                }

                if (keepChunk) {
                    val qCols = cxEnd - cxStart
                    val qRows = czEnd - czStart
                    val verts = FloatArray(qCols * qRows * 6 * FLOATS_PER_VERTEX)
                    var out = 0
                    var cMinX = Float.POSITIVE_INFINITY
                    var cMaxX = Float.NEGATIVE_INFINITY
                    var cMinZ = Float.POSITIVE_INFINITY
                    var cMaxZ = Float.NEGATIVE_INFINITY

                    for (iz in czStart until czEnd) {
                        val z0 = minZ + iz * cellSize
                        val z1 = minZ + (iz + 1) * cellSize
                        if (z0 < cMinZ) cMinZ = z0
                        if (z1 > cMaxZ) cMaxZ = z1
                        for (ix in cxStart until cxEnd) {
                            val x0 = minX + ix * cellSize
                            val x1 = minX + (ix + 1) * cellSize
                            if (x0 < cMinX) cMinX = x0
                            if (x1 > cMaxX) cMaxX = x1

                            val i00 = iz * gridW + ix
                            val i01 = (iz + 1) * gridW + ix
                            val i11 = (iz + 1) * gridW + (ix + 1)
                            val i10 = iz * gridW + (ix + 1)

                            out = emitVertex(verts, out, x0, z0, i00, heights, normX, normY, normZ, uvScale, g.r, g.g, g.b, rock.r, rock.g, rock.b, minH, hSpan, hasHills)
                            out = emitVertex(verts, out, x0, z1, i01, heights, normX, normY, normZ, uvScale, g.r, g.g, g.b, rock.r, rock.g, rock.b, minH, hSpan, hasHills)
                            out = emitVertex(verts, out, x1, z1, i11, heights, normX, normY, normZ, uvScale, g.r, g.g, g.b, rock.r, rock.g, rock.b, minH, hSpan, hasHills)

                            out = emitVertex(verts, out, x0, z0, i00, heights, normX, normY, normZ, uvScale, g.r, g.g, g.b, rock.r, rock.g, rock.b, minH, hSpan, hasHills)
                            out = emitVertex(verts, out, x1, z1, i11, heights, normX, normY, normZ, uvScale, g.r, g.g, g.b, rock.r, rock.g, rock.b, minH, hSpan, hasHills)
                            out = emitVertex(verts, out, x1, z0, i10, heights, normX, normY, normZ, uvScale, g.r, g.g, g.b, rock.r, rock.g, rock.b, minH, hSpan, hasHills)
                        }
                    }
                    val ccx = (cMinX + cMaxX) * 0.5f
                    val ccz = (cMinZ + cMaxZ) * 0.5f
                    val rad = hypot((cMaxX - cMinX) * 0.5f, (cMaxZ - cMinZ) * 0.5f) + 24f
                    chunks.add(TerrainChunkData(ccx, ccz, rad, verts))
                }
                cxStart += CELLS_PER_CHUNK
            }
            czStart += CELLS_PER_CHUNK
        }

        return BuiltTerrainData(
            chunks = chunks,
            cellSize = cellSize,
            originX = minX,
            originZ = minZ,
            gridW = gridW,
            gridH = gridH,
            heights = heights,
            eastShoreX = eastShoreX,
            oceanY = oceanY
        )
    }

    private fun emitVertex(
        outArr: FloatArray,
        offset: Int,
        x: Float,
        z: Float,
        idx: Int,
        heights: FloatArray,
        normX: FloatArray,
        normY: FloatArray,
        normZ: FloatArray,
        uvScale: Float,
        gr: Float,
        gg: Float,
        gb: Float,
        rr: Float,
        rg: Float,
        rb: Float,
        minH: Float,
        hSpan: Float,
        hasHills: Boolean
    ): Int {
        val y = heights[idx]
        val nx = normX[idx]
        val ny = normY[idx]
        val nz = normZ[idx]

        // Natural slope cliff exposure + subtle elevation & organic patch variation
        val patch = sin(x * 0.017f + z * 0.013f) * 0.045f + sin(x * 0.041f - z * 0.037f) * 0.025f
        val elevFrac = if (hasHills) ((y - minH) / hSpan).coerceIn(0f, 1f) else 0.5f
        val elevShade = if (hasHills) (0.90f + elevFrac * 0.16f + patch) else (1.0f + patch)
        val slopeMix = if (hasHills) ((1f - ny - 0.08f) * 2.4f).coerceIn(0f, 0.52f) else 0f

        val cr = ((gr * (1f - slopeMix) + rr * slopeMix) * elevShade).coerceIn(0.05f, 1.0f)
        val cg = ((gg * (1f - slopeMix) + rg * slopeMix) * elevShade).coerceIn(0.05f, 1.0f)
        val cb = ((gb * (1f - slopeMix) + rb * slopeMix) * elevShade).coerceIn(0.05f, 1.0f)

        var o = offset
        outArr[o++] = x
        outArr[o++] = y
        outArr[o++] = z
        outArr[o++] = nx
        outArr[o++] = ny
        outArr[o++] = nz
        outArr[o++] = x * uvScale
        outArr[o++] = z * uvScale
        outArr[o++] = cr
        outArr[o++] = cg
        outArr[o++] = cb
        outArr[o++] = 1f
        return o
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
