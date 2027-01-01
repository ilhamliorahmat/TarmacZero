package com.matrix.raceforge.core

import com.matrix.raceforge.core.gpu.GpuConfigMath
import com.matrix.raceforge.core.gpu.GpuResidentMesh
import com.matrix.raceforge.core.model.MrfMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class GpuConfigMathTest {

    @Test
    fun parseGlVersion_handlesCommonDriverStrings() {
        assertEquals(3 to 2, GpuConfigMath.parseGlVersion("OpenGL ES 3.2 V@0530.0"))
        assertEquals(3 to 1, GpuConfigMath.parseGlVersion("OpenGL ES 3.1 build 12.3"))
        assertEquals(3 to 0, GpuConfigMath.parseGlVersion("OpenGL ES 3.0"))
        assertEquals(3 to 0, GpuConfigMath.parseGlVersion(null))
        assertEquals(3 to 0, GpuConfigMath.parseGlVersion(""))
    }

    @Test
    fun computeScaledSize_clampsScaleAndMinimumDimensions() {
        val (w1, h1) = GpuConfigMath.computeScaledSize(1000, 500, 0.5f)
        assertEquals(500, w1)
        assertEquals(250, h1)

        val (w2, h2) = GpuConfigMath.computeScaledSize(1000, 500, 0.1f)
        assertEquals(500, w2)
        assertEquals(250, h2)

        val (w3, h3) = GpuConfigMath.computeScaledSize(80, 80, 0.5f)
        assertEquals(64, w3)
        assertEquals(64, h3)
    }

    @Test
    fun resolveMsaaSamples_respectsDeviceCeiling() {
        assertEquals(0, GpuConfigMath.resolveMsaaSamples(0, 4))
        assertEquals(0, GpuConfigMath.resolveMsaaSamples(4, 1))
        assertEquals(2, GpuConfigMath.resolveMsaaSamples(4, 2))
        assertEquals(4, GpuConfigMath.resolveMsaaSamples(4, 8))
        assertEquals(2, GpuConfigMath.resolveMsaaSamples(2, 4))
    }

    @Test
    fun resolveShadowResolution_clampsToTextureLimit() {
        assertEquals(0, GpuConfigMath.resolveShadowResolution(0, 4096))
        assertEquals(1024, GpuConfigMath.resolveShadowResolution(1024, 4096))
        assertEquals(2048, GpuConfigMath.resolveShadowResolution(2048, 4096))
        assertEquals(1024, GpuConfigMath.resolveShadowResolution(2048, 1024))
    }

    @Test
    fun computeShadowFrustum_producesValidOrthoBounds() {
        val f = GpuConfigMath.computeShadowFrustum(50f)
        assertTrue(f.halfExtent > 50f)
        assertTrue(f.nearPlane > 0f)
        assertTrue(f.farPlane > f.nearPlane)
    }

    @Test
    fun clampBakeResolution_picksPowerOfTwoCap() {
        assertEquals(1024, GpuConfigMath.clampBakeResolution(1024, 4096))
        assertEquals(512, GpuConfigMath.clampBakeResolution(1024, 512))
        assertEquals(512, GpuConfigMath.clampBakeResolution(512, 2048))
        assertEquals(256, GpuConfigMath.clampBakeResolution(128, 2048))
    }

    @Test
    fun estimateMeshVramBytes_computesExactStridePlusIndices() {
        assertEquals(100L * 56L + 300L * 4L, GpuConfigMath.estimateMeshVramBytes(100, 300))
    }

    @Test
    fun buildTriangleEdgeIndices_emitsThreeEdgesPerTriangle() {
        val edges = GpuResidentMesh.buildTriangleEdgeIndices(intArrayOf(0, 1, 2, 2, 3, 0))
        assertEquals(12, edges.size)
        assertEquals(0, edges[0])
        assertEquals(1, edges[1])
        assertEquals(1, edges[2])
        assertEquals(2, edges[3])
        assertEquals(2, edges[4])
        assertEquals(0, edges[5])
    }

    @Test
    fun computeTangents_returnsUnitVectorsOrthogonalToNormals() {
        val quad = MrfMesh(
            name = "quad",
            positions = floatArrayOf(
                0f, 0f, 0f,
                1f, 0f, 0f,
                1f, 0f, 1f,
                0f, 0f, 1f
            ),
            normals = floatArrayOf(
                0f, 1f, 0f,
                0f, 1f, 0f,
                0f, 1f, 0f,
                0f, 1f, 0f
            ),
            uvs = floatArrayOf(
                0f, 0f,
                1f, 0f,
                1f, 1f,
                0f, 1f
            ),
            colors = FloatArray(12) { 1f },
            indices = intArrayOf(0, 1, 2, 0, 2, 3)
        )
        val tan = GpuResidentMesh.computeTangents(quad)
        assertEquals(12, tan.size)
        for (i in 0 until 4) {
            val tx = tan[i * 3]
            val ty = tan[i * 3 + 1]
            val tz = tan[i * 3 + 2]
            val len = sqrt(tx * tx + ty * ty + tz * tz)
            assertTrue("Tangent length should be ~1, got $len", abs(len - 1f) < 1e-3f)
            assertTrue("Tangent must be orthogonal to (0,1,0)", abs(ty) < 1e-3f)
        }
    }
}
