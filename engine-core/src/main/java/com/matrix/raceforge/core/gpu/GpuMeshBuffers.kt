package com.matrix.raceforge.core.gpu

import android.opengl.GLES30
import com.matrix.raceforge.core.model.MrfMesh
import com.matrix.raceforge.core.model.MrfTexture
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.sqrt

/**
 * Resident GPU mesh stored in OpenGL ES 3.0 VAO + VBO + IBO (GL_STATIC_DRAW).
 * Interleaved stride = 14 floats (56 bytes):
 *   loc 0: position (vec3)
 *   loc 1: normal   (vec3)
 *   loc 2: uv       (vec2)
 *   loc 3: tangent  (vec3)
 *   loc 4: color    (vec3)
 */
class GpuResidentMesh private constructor(
    val vao: Int,
    val vbo: Int,
    val ibo: Int,
    val indexCount: Int,
    val vertexCount: Int,
    val vramBytes: Long,
    val materialIndex: Int,
    private val wireIndices: IntArray?
) {
    private var edgeIbo = 0
    private var edgeIndexCount = 0

    val triangleCount: Int get() = indexCount / 3

    fun draw() {
        if (vao == 0 || indexCount <= 0) return
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_INT, 0)
        GLES30.glBindVertexArray(0)
    }

    fun drawWireOverlay() {
        if (vao == 0 || indexCount < 3) return
        ensureEdgeIbo()
        if (edgeIbo == 0 || edgeIndexCount <= 0) return
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, edgeIbo)
        GLES30.glDrawElements(GLES30.GL_LINES, edgeIndexCount, GLES30.GL_UNSIGNED_INT, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBindVertexArray(0)
    }

    private fun ensureEdgeIbo() {
        if (edgeIbo != 0) return
        val src = wireIndices ?: return
        val edges = buildTriangleEdgeIndices(src)
        if (edges.isEmpty()) return
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        edgeIbo = ids[0]
        edgeIndexCount = edges.size
        val eb = ByteBuffer.allocateDirect(edges.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().apply {
            put(edges).position(0)
        }
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, edgeIbo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, edges.size * 4, eb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    fun release() {
        if (edgeIbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(edgeIbo), 0)
        if (vao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
        if (vbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
        if (ibo != 0) GLES30.glDeleteBuffers(1, intArrayOf(ibo), 0)
        edgeIbo = 0
    }

    companion object {
        const val FLOATS_PER_VERTEX = 14
        const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4

        fun upload(mesh: MrfMesh): GpuResidentMesh? {
            val vCount = mesh.vertexCount
            val iCount = mesh.indices.size
            if (vCount <= 0 || iCount < 3 || !mesh.isValid()) return null

            val tangents = computeTangents(mesh)
            val interleaved = FloatArray(vCount * FLOATS_PER_VERTEX)
            for (i in 0 until vCount) {
                val o = i * FLOATS_PER_VERTEX
                interleaved[o] = mesh.positions[i * 3]
                interleaved[o + 1] = mesh.positions[i * 3 + 1]
                interleaved[o + 2] = mesh.positions[i * 3 + 2]
                interleaved[o + 3] = mesh.normals[i * 3]
                interleaved[o + 4] = mesh.normals[i * 3 + 1]
                interleaved[o + 5] = mesh.normals[i * 3 + 2]
                interleaved[o + 6] = mesh.uvs[i * 2]
                interleaved[o + 7] = mesh.uvs[i * 2 + 1]
                interleaved[o + 8] = tangents[i * 3]
                interleaved[o + 9] = tangents[i * 3 + 1]
                interleaved[o + 10] = tangents[i * 3 + 2]
                interleaved[o + 11] = mesh.colors[i * 3]
                interleaved[o + 12] = mesh.colors[i * 3 + 1]
                interleaved[o + 13] = mesh.colors[i * 3 + 2]
            }

            val vaoIds = IntArray(1)
            val bufIds = IntArray(2)
            GLES30.glGenVertexArrays(1, vaoIds, 0)
            GLES30.glGenBuffers(2, bufIds, 0)
            val vao = vaoIds[0]
            val vbo = bufIds[0]
            val ibo = bufIds[1]

            val vb = ByteBuffer.allocateDirect(interleaved.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(interleaved).position(0)
            }
            val ib = ByteBuffer.allocateDirect(iCount * 4).order(ByteOrder.nativeOrder()).asIntBuffer().apply {
                put(mesh.indices).position(0)
            }

            GLES30.glBindVertexArray(vao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, interleaved.size * 4, vb, GLES30.GL_STATIC_DRAW)

            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, iCount * 4, ib, GLES30.GL_STATIC_DRAW)

            bindStandardAttributes()
            GLES30.glBindVertexArray(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

            return GpuResidentMesh(
                vao = vao,
                vbo = vbo,
                ibo = ibo,
                indexCount = iCount,
                vertexCount = vCount,
                vramBytes = GpuConfigMath.estimateMeshVramBytes(vCount, iCount, STRIDE_BYTES),
                materialIndex = mesh.materialIndex,
                wireIndices = if (iCount <= 180_000) mesh.indices.copyOf() else null
            )
        }

        fun buildTriangleEdgeIndices(triIndices: IntArray): IntArray {
            val triCount = triIndices.size / 3
            if (triCount <= 0) return IntArray(0)
            val out = IntArray(triCount * 6)
            var p = 0
            for (t in 0 until triCount) {
                val a = triIndices[t * 3]
                val b = triIndices[t * 3 + 1]
                val c = triIndices[t * 3 + 2]
                out[p++] = a; out[p++] = b
                out[p++] = b; out[p++] = c
                out[p++] = c; out[p++] = a
            }
            return out
        }

        internal fun bindStandardAttributes() {
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, STRIDE_BYTES, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, STRIDE_BYTES, 12)
            GLES30.glEnableVertexAttribArray(2)
            GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, 24)
            GLES30.glEnableVertexAttribArray(3)
            GLES30.glVertexAttribPointer(3, 3, GLES30.GL_FLOAT, false, STRIDE_BYTES, 32)
            GLES30.glEnableVertexAttribArray(4)
            GLES30.glVertexAttribPointer(4, 3, GLES30.GL_FLOAT, false, STRIDE_BYTES, 44)
        }

        /**
         * Gram-Schmidt orthogonalized vertex tangents for accurate tangent-space normal mapping.
         */
        fun computeTangents(mesh: MrfMesh): FloatArray {
            val vCount = mesh.vertexCount
            val tan = FloatArray(vCount * 3)
            for (t in 0 until mesh.triangleCount) {
                val i0 = mesh.indices[t * 3]
                val i1 = mesh.indices[t * 3 + 1]
                val i2 = mesh.indices[t * 3 + 2]

                val x0 = mesh.positions[i0 * 3]; val y0 = mesh.positions[i0 * 3 + 1]; val z0 = mesh.positions[i0 * 3 + 2]
                val x1 = mesh.positions[i1 * 3]; val y1 = mesh.positions[i1 * 3 + 1]; val z1 = mesh.positions[i1 * 3 + 2]
                val x2 = mesh.positions[i2 * 3]; val y2 = mesh.positions[i2 * 3 + 1]; val z2 = mesh.positions[i2 * 3 + 2]

                val e1x = x1 - x0; val e1y = y1 - y0; val e1z = z1 - z0
                val e2x = x2 - x0; val e2y = y2 - y0; val e2z = z2 - z0

                val u0 = mesh.uvs[i0 * 2]; val v0 = mesh.uvs[i0 * 2 + 1]
                val du1 = mesh.uvs[i1 * 2] - u0
                val dv1 = mesh.uvs[i1 * 2 + 1] - v0
                val du2 = mesh.uvs[i2 * 2] - u0
                val dv2 = mesh.uvs[i2 * 2 + 1] - v0

                val denom = du1 * dv2 - du2 * dv1
                val inv = if (kotlin.math.abs(denom) > 1e-6f) 1f / denom else 0f
                if (inv != 0f) {
                    val tx = (e1x * dv2 - e2x * dv1) * inv
                    val ty = (e1y * dv2 - e2y * dv1) * inv
                    val tz = (e1z * dv2 - e2z * dv1) * inv
                    tan[i0 * 3] += tx; tan[i0 * 3 + 1] += ty; tan[i0 * 3 + 2] += tz
                    tan[i1 * 3] += tx; tan[i1 * 3 + 1] += ty; tan[i1 * 3 + 2] += tz
                    tan[i2 * 3] += tx; tan[i2 * 3 + 1] += ty; tan[i2 * 3 + 2] += tz
                }
            }
            for (i in 0 until vCount) {
                val nx = mesh.normals[i * 3]
                val ny = mesh.normals[i * 3 + 1]
                val nz = mesh.normals[i * 3 + 2]
                var tx = tan[i * 3]
                var ty = tan[i * 3 + 1]
                var tz = tan[i * 3 + 2]
                val dot = nx * tx + ny * ty + nz * tz
                tx -= nx * dot; ty -= ny * dot; tz -= nz * dot
                val len = sqrt(tx * tx + ty * ty + tz * tz)
                if (len > 1e-5f) {
                    tan[i * 3] = tx / len
                    tan[i * 3 + 1] = ty / len
                    tan[i * 3 + 2] = tz / len
                } else {
                    // Deterministic orthogonal fallback
                    val fx = if (kotlin.math.abs(ny) < 0.9f) 0f else 1f
                    val fy = if (kotlin.math.abs(ny) < 0.9f) 1f else 0f
                    val fz = 0f
                    val cx = fy * nz - fz * ny
                    val cy = fz * nx - fx * nz
                    val cz = fx * ny - fy * nx
                    val cl = sqrt(cx * cx + cy * cy + cz * cz).coerceAtLeast(1e-5f)
                    tan[i * 3] = cx / cl
                    tan[i * 3 + 1] = cy / cl
                    tan[i * 3 + 2] = cz / cl
                }
            }
            return tan
        }
    }
}

/**
 * Hardware-instanced batch (divisor=1) rendering up to 500+ props in a single draw call.
 * Per-instance buffer = 8 floats (32 bytes):
 *   loc 5: vec4(posX, posY, posZ, scale)
 *   loc 6: vec4(yawRad, tintR, tintG, tintB)
 */
class GpuInstancedBatch(
    private val baseMesh: GpuResidentMesh,
    private val instanceVbo: Int,
    val instanceCount: Int,
    val instanceVramBytes: Long
) {
    val totalTriangles: Int get() = baseMesh.triangleCount * instanceCount

    fun drawInstanced() {
        if (instanceCount <= 0 || baseMesh.vao == 0) return
        GLES30.glBindVertexArray(baseMesh.vao)
        GLES30.glDrawElementsInstanced(
            GLES30.GL_TRIANGLES,
            baseMesh.indexCount,
            GLES30.GL_UNSIGNED_INT,
            0,
            instanceCount
        )
        GLES30.glBindVertexArray(0)
    }

    fun release() {
        if (instanceVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(instanceVbo), 0)
        baseMesh.release()
    }

    companion object {
        const val FLOATS_PER_INSTANCE = 8

        fun upload(mesh: MrfMesh, instanceData: FloatArray): GpuInstancedBatch? {
            val count = instanceData.size / FLOATS_PER_INSTANCE
            if (count <= 0) return null
            val resident = GpuResidentMesh.upload(mesh) ?: return null
            val bufIds = IntArray(1)
            GLES30.glGenBuffers(1, bufIds, 0)
            val instVbo = bufIds[0]
            val fb: FloatBuffer = ByteBuffer.allocateDirect(instanceData.size * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                    put(instanceData).position(0)
                }

            GLES30.glBindVertexArray(resident.vao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instVbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, instanceData.size * 4, fb, GLES30.GL_STATIC_DRAW)

            val instStride = FLOATS_PER_INSTANCE * 4
            GLES30.glEnableVertexAttribArray(5)
            GLES30.glVertexAttribPointer(5, 4, GLES30.GL_FLOAT, false, instStride, 0)
            GLES30.glVertexAttribDivisor(5, 1)

            GLES30.glEnableVertexAttribArray(6)
            GLES30.glVertexAttribPointer(6, 4, GLES30.GL_FLOAT, false, instStride, 16)
            GLES30.glVertexAttribDivisor(6, 1)

            GLES30.glBindVertexArray(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

            return GpuInstancedBatch(
                baseMesh = resident,
                instanceVbo = instVbo,
                instanceCount = count,
                instanceVramBytes = resident.vramBytes + instanceData.size.toLong() * 4L
            )
        }
    }
}

/**
 * Resident GL_TEXTURE_2D with mipmaps and anisotropic-friendly linear filtering.
 */
class GpuTexture2D(
    val id: Int,
    val width: Int,
    val height: Int,
    val vramBytes: Long
) {
    fun bind(unit: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
    }

    fun release() {
        if (id != 0) GLES30.glDeleteTextures(1, intArrayOf(id), 0)
    }

    companion object {
        fun upload(tex: MrfTexture): GpuTexture2D? {
            if (!tex.isValid()) return null
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            val id = ids[0]
            val buf = ByteBuffer.allocateDirect(tex.rgbaBytes.size).order(ByteOrder.nativeOrder()).apply {
                put(tex.rgbaBytes).position(0)
            }
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA,
                tex.width, tex.height, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf
            )
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            val mipBytes = (tex.rgbaBytes.size.toLong() * 4L) / 3L
            return GpuTexture2D(id, tex.width, tex.height, mipBytes)
        }

        fun createSolid(r: Int, g: Int, b: Int, a: Int = 255): GpuTexture2D {
            val bytes = byteArrayOf(r.toByte(), g.toByte(), b.toByte(), a.toByte())
            return upload(MrfTexture("solid", com.matrix.raceforge.core.model.MrfTextureSlot.ALBEDO, 1, 1, bytes))!!
        }
    }
}
