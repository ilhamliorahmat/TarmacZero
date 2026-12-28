package com.example.game.assets

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Normalizes imported CC0 models so they align predictably onto the game's
 * physics chassis and decorative track slots regardless of authoring scale or pivot.
 */
object MeshNormalizer {

    fun normalizeForSlot(mesh: CpuMeshData, slot: AssetSlot): CpuMeshData {
        val verts = mesh.vertices
        val stride = CpuMeshData.FLOATS_PER_VERTEX
        val count = verts.size / stride
        if (count == 0) return mesh

        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY

        for (i in 0 until count) {
            val base = i * stride
            val x = verts[base]
            val y = verts[base + 1]
            val z = verts[base + 2]
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
            if (z < minZ) minZ = z
            if (z > maxZ) maxZ = z
        }

        val sizeX = (maxX - minX).coerceAtLeast(1e-4f)
        val sizeY = (maxY - minY).coerceAtLeast(1e-4f)
        val sizeZ = (maxZ - minZ).coerceAtLeast(1e-4f)

        val scale: Float
        val centerAtOriginY: Boolean
        when (slot) {
            AssetSlot.CAR_SKIN -> {
                val longestHoriz = max(sizeX, sizeZ)
                scale = 4.20f / longestHoriz
                centerAtOriginY = false
            }
            AssetSlot.WHEEL -> {
                val diam = max(sizeY, sizeZ)
                scale = 0.76f / diam
                centerAtOriginY = true
            }
            AssetSlot.TREE -> {
                scale = 5.6f / sizeY
                centerAtOriginY = false
            }
            AssetSlot.ROCK -> {
                scale = 3.2f / max(sizeX, sizeZ)
                centerAtOriginY = false
            }
            AssetSlot.PYLON -> {
                scale = 6.5f / sizeY
                centerAtOriginY = false
            }
            AssetSlot.GRANDSTAND -> {
                scale = 24.0f / max(sizeX, sizeZ)
                centerAtOriginY = false
            }
            AssetSlot.ASPHALT_TEX, AssetSlot.GROUND_TEX -> return mesh
        }

        val cx = (minX + maxX) * 0.5f
        val cy = if (centerAtOriginY) (minY + maxY) * 0.5f else minY
        val cz = (minZ + maxZ) * 0.5f

        val out = verts.copyOf()
        for (i in 0 until count) {
            val base = i * stride
            out[base] = (verts[base] - cx) * scale
            out[base + 1] = (verts[base + 1] - cy) * scale
            out[base + 2] = (verts[base + 2] - cz) * scale
        }

        return CpuMeshData(
            vertices = out,
            baseColorPngOrJpg = mesh.baseColorPngOrJpg,
            baseColorFactorR = mesh.baseColorFactorR,
            baseColorFactorG = mesh.baseColorFactorG,
            baseColorFactorB = mesh.baseColorFactorB,
            roughness = mesh.roughness,
            metallic = mesh.metallic
        )
    }

    fun computeFaceNormal(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float
    ): FloatArray {
        val e1x = bx - ax
        val e1y = by - ay
        val e1z = bz - az
        val e2x = cx - ax
        val e2y = cy - ay
        val e2z = cz - az
        val nx = e1y * e2z - e1z * e2y
        val ny = e1z * e2x - e1x * e2z
        val nz = e1x * e2y - e1y * e2x
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        return if (len > 1e-5f) {
            floatArrayOf(nx / len, ny / len, nz / len)
        } else {
            floatArrayOf(0f, 1f, 0f)
        }
    }
}
