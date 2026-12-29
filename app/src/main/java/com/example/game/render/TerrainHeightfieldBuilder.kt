package com.example.game.render

import com.example.game.model.TrackBiome
import com.example.game.track.TrackDefinition
import com.example.game.track.WorldSurface
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Pure-Kotlin chunked terrain mesh builder reading directly from the unified [WorldSurface]
 * sculpture so rendered terrain, physics, tire contacts, and prop seating share identical heights.
 */
data class TerrainChunkData(
    val centerX: Float,
    val centerZ: Float,
    val radius: Float,
    val vertices: FloatArray
)

class BuiltTerrainData(
    val surface: WorldSurface,
    val chunks: List<TerrainChunkData>
) {
    val cellSize: Float get() = surface.cellSize
    val originX: Float get() = surface.originX
    val originZ: Float get() = surface.originZ
    val gridW: Int get() = surface.gridW
    val gridH: Int get() = surface.gridH
    val heights: FloatArray get() = surface.heights
    val eastShoreX: Float? get() = surface.eastShoreX
    val oceanY: Float get() = surface.oceanY

    fun sampleHeight(x: Float, z: Float): Float = surface.heightAt(x, z)
}

object TerrainHeightfieldBuilder {

    private const val FLOATS_PER_VERTEX = 12
    private const val CELLS_PER_CHUNK = 8

    fun build(track: TrackDefinition, biome: TrackBiome): BuiltTerrainData {
        val surface = track.worldSurface
        val gridW = surface.gridW
        val gridH = surface.gridH
        val minX = surface.originX
        val minZ = surface.originZ
        val cellSize = surface.cellSize
        val heights = surface.heights
        val normX = surface.normX
        val normY = surface.normY
        val normZ = surface.normZ
        val corridorDist = surface.corridorDist
        val hasHills = surface.hasHills
        val isFlat = surface.isFlat
        val minH = surface.minH
        val hSpan = (surface.maxH - minH).coerceAtLeast(1f)

        val keepRadius = if (isFlat) Float.MAX_VALUE else 420f
        val chunks = ArrayList<TerrainChunkData>()
        val g = biome.ground
        val rock = biome.mountainA
        val uvScale = 1f / 18f

        var czStart = 0
        while (czStart < gridH - 1) {
            val czEnd = (czStart + CELLS_PER_CHUNK).coerceAtMost(gridH - 1)
            var cxStart = 0
            while (cxStart < gridW - 1) {
                val cxEnd = (cxStart + CELLS_PER_CHUNK).coerceAtMost(gridW - 1)

                var keepChunk = isFlat
                if (!keepChunk) {
                    val midIx = (cxStart + cxEnd) / 2
                    val midIz = (czStart + czEnd) / 2
                    val midX = minX + midIx * cellSize
                    val midZ = minZ + midIz * cellSize
                    if (corridorDist[midIz * gridW + midIx] <= keepRadius) {
                        keepChunk = true
                    } else {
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

        return BuiltTerrainData(surface = surface, chunks = chunks)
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
}
