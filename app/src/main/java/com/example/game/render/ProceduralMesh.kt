package com.example.game.render

import android.opengl.GLES30
import com.example.game.track.TrackDefinition
import com.example.game.track.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class GlMesh(data: FloatArray) {
    val vertexCount: Int = data.size / FLOATS_PER_VERTEX
    private var vboId: Int = 0
    private var vaoId: Int = 0

    init {
        val byteBuffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder())
        val floatBuffer: FloatBuffer = byteBuffer.asFloatBuffer()
        floatBuffer.put(data)
        floatBuffer.position(0)

        val vaos = IntArray(1)
        val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        vaoId = vaos[0]
        vboId = vbos[0]

        GLES30.glBindVertexArray(vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, floatBuffer, GLES30.GL_STATIC_DRAW)

        val strideBytes = FLOATS_PER_VERTEX * 4
        // Position (3)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
        // Normal (3)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, strideBytes, 3 * 4)
        // Color (4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, strideBytes, 6 * 4)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    fun draw() {
        if (vertexCount == 0 || vaoId == 0) return
        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
        GLES30.glBindVertexArray(0)
    }

    fun release() {
        if (vboId != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(vboId), 0)
            vboId = 0
        }
        if (vaoId != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
            vaoId = 0
        }
    }

    companion object {
        const val FLOATS_PER_VERTEX = 10 // x, y, z, nx, ny, nz, r, g, b, a
    }
}

class MeshBuilder(initialCapacityFloats: Int = 4096) {
    private var buffer = FloatArray(initialCapacityFloats)
    private var size = 0

    private fun ensure(additional: Int) {
        if (size + additional > buffer.size) {
            var nextCap = buffer.size * 2
            while (nextCap < size + additional) nextCap *= 2
            buffer = buffer.copyOf(nextCap)
        }
    }

    fun addVertex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, r: Float, g: Float, b: Float, a: Float = 1f) {
        ensure(10)
        buffer[size++] = x
        buffer[size++] = y
        buffer[size++] = z
        buffer[size++] = nx
        buffer[size++] = ny
        buffer[size++] = nz
        buffer[size++] = r
        buffer[size++] = g
        buffer[size++] = b
        buffer[size++] = a
    }

    fun addTriangle(v0: Vec3, v1: Vec3, v2: Vec3, r: Float, g: Float, b: Float, a: Float = 1f) {
        val e1 = v1 - v0
        val e2 = v2 - v0
        val n = e1.cross(e2).normalized()
        addVertex(v0.x, v0.y, v0.z, n.x, n.y, n.z, r, g, b, a)
        addVertex(v1.x, v1.y, v1.z, n.x, n.y, n.z, r, g, b, a)
        addVertex(v2.x, v2.y, v2.z, n.x, n.y, n.z, r, g, b, a)
    }

    fun addQuad(a: Vec3, b: Vec3, c: Vec3, d: Vec3, r: Float, g: Float, bl: Float, al: Float = 1f) {
        addTriangle(a, b, c, r, g, bl, al)
        addTriangle(a, c, d, r, g, bl, al)
    }

    fun addBox(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, r: Float, g: Float, b: Float) {
        val hx = sx * 0.5f
        val hy = sy * 0.5f
        val hz = sz * 0.5f
        val p000 = Vec3(cx - hx, cy - hy, cz - hz)
        val p100 = Vec3(cx + hx, cy - hy, cz - hz)
        val p110 = Vec3(cx + hx, cy + hy, cz - hz)
        val p010 = Vec3(cx - hx, cy + hy, cz - hz)
        val p001 = Vec3(cx - hx, cy - hy, cz + hz)
        val p101 = Vec3(cx + hx, cy - hy, cz + hz)
        val p111 = Vec3(cx + hx, cy + hy, cz + hz)
        val p011 = Vec3(cx - hx, cy + hy, cz + hz)

        addQuad(p001, p101, p111, p011, r, g, b) // +Z front
        addQuad(p100, p000, p010, p110, r, g, b) // -Z back
        addQuad(p101, p100, p110, p111, r, g, b) // +X left
        addQuad(p000, p001, p011, p010, r, g, b) // -X right
        addQuad(p011, p111, p110, p010, r, g, b) // +Y top
        addQuad(p000, p100, p101, p001, r, g, b) // -Y bottom
    }

    fun addWheelCylinder(radius: Float, width: Float, segments: Int, tireR: Float, tireG: Float, tireB: Float, rimR: Float, rimG: Float, rimB: Float) {
        val hx = width * 0.5f
        val rimRadius = radius * 0.58f
        for (i in 0 until segments) {
            val a0 = (i.toFloat() / segments) * (2f * PI.toFloat())
            val a1 = ((i + 1).toFloat() / segments) * (2f * PI.toFloat())
            val y0 = sin(a0) * radius
            val z0 = cos(a0) * radius
            val y1 = sin(a1) * radius
            val z1 = cos(a1) * radius

            val ry0 = sin(a0) * rimRadius
            val rz0 = cos(a0) * rimRadius
            val ry1 = sin(a1) * rimRadius
            val rz1 = cos(a1) * rimRadius

            val shade = if (i % 2 == 0) 1.0f else 0.86f
            // Outer tread
            addQuad(
                Vec3(-hx, y0, z0),
                Vec3(hx, y0, z0),
                Vec3(hx, y1, z1),
                Vec3(-hx, y1, z1),
                tireR * shade, tireG * shade, tireB * shade
            )
            // Sidewalls & rims
            addTriangle(Vec3(hx, 0f, 0f), Vec3(hx, ry1, rz1), Vec3(hx, ry0, rz0), rimR * shade, rimG * shade, rimB * shade)
            addQuad(
                Vec3(hx, ry0, rz0),
                Vec3(hx, ry1, rz1),
                Vec3(hx, y1, z1),
                Vec3(hx, y0, z0),
                tireR, tireG, tireB
            )
            addTriangle(Vec3(-hx, 0f, 0f), Vec3(-hx, ry0, rz0), Vec3(-hx, ry1, rz1), rimR * shade, rimG * shade, rimB * shade)
            addQuad(
                Vec3(-hx, y0, z0),
                Vec3(-hx, y1, z1),
                Vec3(-hx, ry1, rz1),
                Vec3(-hx, ry0, rz0),
                tireR, tireG, tireB
            )
        }
    }

    fun addCone(cx: Float, baseY: Float, cz: Float, radius: Float, height: Float, sides: Int, r: Float, g: Float, b: Float) {
        val apex = Vec3(cx, baseY + height, cz)
        for (i in 0 until sides) {
            val a0 = (i.toFloat() / sides) * (2f * PI.toFloat())
            val a1 = ((i + 1).toFloat() / sides) * (2f * PI.toFloat())
            val p0 = Vec3(cx + sin(a0) * radius, baseY, cz + cos(a0) * radius)
            val p1 = Vec3(cx + sin(a1) * radius, baseY, cz + cos(a1) * radius)
            val shade = if (i % 2 == 0) 1f else 0.88f
            addTriangle(p0, p1, apex, r * shade, g * shade, b * shade)
        }
    }

    fun toFloatArray(): FloatArray = buffer.copyOf(size)
}

class CarMeshSet(
    val bodyMesh: GlMesh,
    val accentMesh: GlMesh,
    val trimMesh: GlMesh,
    val brakeLightMesh: GlMesh,
    val wheelMesh: GlMesh
) {
    fun release() {
        bodyMesh.release()
        accentMesh.release()
        trimMesh.release()
        brakeLightMesh.release()
        wheelMesh.release()
    }
}

object ProceduralGeometryFactory {

    fun buildCarMeshes(): CarMeshSet {
        // 1. Body shell (tinted per car body color)
        val body = MeshBuilder()
        body.addBox(0f, 0.54f, 0f, 1.92f, 0.44f, 4.18f, 1f, 1f, 1f)         // main lower chassis
        body.addBox(0f, 0.78f, 1.15f, 1.76f, 0.22f, 1.55f, 0.94f, 0.94f, 0.94f) // hood slope block
        body.addBox(0f, 0.80f, -1.32f, 1.82f, 0.24f, 1.25f, 0.96f, 0.96f, 0.96f) // rear deck
        body.addBox(0f, 1.07f, -0.18f, 1.48f, 0.42f, 1.72f, 0.98f, 0.98f, 0.98f) // cabin roof shell
        body.addBox(0.92f, 0.62f, 1.22f, 0.20f, 0.32f, 0.96f, 0.9f, 0.9f, 0.9f)  // left fender flare
        body.addBox(-0.92f, 0.62f, 1.22f, 0.20f, 0.32f, 0.96f, 0.9f, 0.9f, 0.9f) // right fender flare
        body.addBox(0.92f, 0.64f, -1.24f, 0.22f, 0.36f, 0.98f, 0.9f, 0.9f, 0.9f) // left rear flare
        body.addBox(-0.92f, 0.64f, -1.24f, 0.22f, 0.36f, 0.98f, 0.9f, 0.9f, 0.9f) // right rear flare

        // 2. Accent / racing stripe / rear wing blade
        val accent = MeshBuilder()
        accent.addBox(0f, 0.905f, 1.12f, 0.42f, 0.04f, 1.62f, 1f, 1f, 1f)  // hood center stripe
        accent.addBox(0f, 1.295f, -0.18f, 0.42f, 0.04f, 1.68f, 1f, 1f, 1f) // roof stripe
        accent.addBox(0f, 0.93f, -1.35f, 0.42f, 0.04f, 1.22f, 1f, 1f, 1f)  // trunk stripe
        accent.addBox(0f, 1.24f, -1.94f, 1.98f, 0.09f, 0.44f, 1f, 1f, 1f)  // rear GT wing blade
        accent.addBox(0.97f, 1.25f, -1.94f, 0.06f, 0.28f, 0.48f, 0.9f, 0.9f, 0.9f) // wing endplate L
        accent.addBox(-0.97f, 1.25f, -1.94f, 0.06f, 0.28f, 0.48f, 0.9f, 0.9f, 0.9f) // wing endplate R
        accent.addBox(0f, 0.30f, 2.13f, 1.98f, 0.08f, 0.32f, 0.9f, 0.9f, 0.9f)     // front splitter accent

        // 3. Dark trim, windshield, side windows, wing struts, headlights
        val trim = MeshBuilder()
        trim.addBox(0f, 0.30f, 0f, 1.88f, 0.14f, 4.10f, 0.11f, 0.13f, 0.16f)       // undertray
        trim.addBox(0f, 1.05f, 0.69f, 1.38f, 0.30f, 0.08f, 0.14f, 0.22f, 0.30f)    // front windshield
        trim.addBox(0f, 1.05f, -1.04f, 1.34f, 0.28f, 0.08f, 0.14f, 0.22f, 0.30f)   // rear window
        trim.addBox(0.75f, 1.06f, -0.18f, 0.06f, 0.28f, 1.38f, 0.13f, 0.19f, 0.26f) // side glass L
        trim.addBox(-0.75f, 1.06f, -0.18f, 0.06f, 0.28f, 1.38f, 0.13f, 0.19f, 0.26f) // side glass R
        trim.addBox(0.56f, 1.06f, -1.86f, 0.08f, 0.38f, 0.16f, 0.14f, 0.16f, 0.19f)  // wing strut L
        trim.addBox(-0.56f, 1.06f, -1.86f, 0.08f, 0.38f, 0.16f, 0.14f, 0.16f, 0.19f) // wing strut R
        trim.addBox(0.62f, 0.64f, 2.09f, 0.44f, 0.14f, 0.06f, 0.98f, 0.96f, 0.84f)   // headlight L
        trim.addBox(-0.62f, 0.64f, 2.09f, 0.44f, 0.14f, 0.06f, 0.98f, 0.96f, 0.84f)  // headlight R
        trim.addBox(0.45f, 0.32f, -2.10f, 0.16f, 0.14f, 0.12f, 0.48f, 0.52f, 0.56f)  // exhaust L
        trim.addBox(-0.45f, 0.32f, -2.10f, 0.16f, 0.14f, 0.12f, 0.48f, 0.52f, 0.56f) // exhaust R

        // 4. Brake lights bar
        val brakes = MeshBuilder()
        brakes.addBox(0.62f, 0.68f, -2.10f, 0.52f, 0.13f, 0.05f, 0.72f, 0.08f, 0.08f)
        brakes.addBox(-0.62f, 0.68f, -2.10f, 0.52f, 0.13f, 0.05f, 0.72f, 0.08f, 0.08f)

        // 5. Wheel mesh (shared across 4 corners)
        val wheel = MeshBuilder()
        wheel.addWheelCylinder(
            radius = 0.38f,
            width = 0.30f,
            segments = 12,
            tireR = 0.12f, tireG = 0.13f, tireB = 0.15f,
            rimR = 0.76f, rimG = 0.80f, rimB = 0.84f
        )

        return CarMeshSet(
            bodyMesh = GlMesh(body.toFloatArray()),
            accentMesh = GlMesh(accent.toFloatArray()),
            trimMesh = GlMesh(trim.toFloatArray()),
            brakeLightMesh = GlMesh(brakes.toFloatArray()),
            wheelMesh = GlMesh(wheel.toFloatArray())
        )
    }

    fun buildGaragePlatform(): GlMesh {
        val mb = MeshBuilder()
        val segments = 32
        val radius = 3.8f
        val innerR = 3.42f
        for (i in 0 until segments) {
            val a0 = (i.toFloat() / segments) * (2f * PI.toFloat())
            val a1 = ((i + 1).toFloat() / segments) * (2f * PI.toFloat())
            val x0 = sin(a0) * radius
            val z0 = cos(a0) * radius
            val x1 = sin(a1) * radius
            val z1 = cos(a1) * radius

            val ix0 = sin(a0) * innerR
            val iz0 = cos(a0) * innerR
            val ix1 = sin(a1) * innerR
            val iz1 = cos(a1) * innerR

            val c = if (i % 2 == 0) 0.18f else 0.16f
            mb.addTriangle(Vec3(0f, 0f, 0f), Vec3(ix0, 0f, iz0), Vec3(ix1, 0f, iz1), c, c + 0.02f, c + 0.04f)
            // Orange glowing rim stripe around turntable
            mb.addQuad(
                Vec3(ix0, 0.01f, iz0),
                Vec3(ix1, 0.01f, iz1),
                Vec3(x1, 0.01f, z1),
                Vec3(x0, 0.01f, z0),
                0.98f, 0.42f, 0.10f
            )
            // Platform skirt
            mb.addQuad(
                Vec3(x0, -0.35f, z0),
                Vec3(x1, -0.35f, z1),
                Vec3(x1, 0.01f, z1),
                Vec3(x0, 0.01f, z0),
                0.10f, 0.12f, 0.16f
            )
        }
        // Subtle floor plane extending outwards
        mb.addQuad(
            Vec3(-42f, -0.36f, -42f),
            Vec3(-42f, -0.36f, 42f),
            Vec3(42f, -0.36f, 42f),
            Vec3(42f, -0.36f, -42f),
            0.12f, 0.15f, 0.19f
        )
        return GlMesh(mb.toFloatArray())
    }

    fun buildTrackMesh(track: TrackDefinition): GlMesh {
        val mb = MeshBuilder(16384)
        val n = track.sampleCount
        val rw = track.roadHalfWidth
        val curbW = 0.85f
        val railOffset = rw + curbW + 0.18f
        val railHeight = 0.92f
        val skirtW = 36f

        for (i in 0 until n) {
            val s0 = track.sampleAt(i)
            val s1 = track.sampleAt(i + 1)

            val p0L = s0.position - s0.right * rw
            val p0R = s0.position + s0.right * rw
            val p1L = s1.position - s1.right * rw
            val p1R = s1.position + s1.right * rw

            // Slight tarmac tonal variation per strip (CCW upward)
            val asphaltBase = if ((i / 2) % 2 == 0) 0.21f else 0.195f
            mb.addQuad(p0L, p0R, p1R, p1L, asphaltBase, asphaltBase + 0.01f, asphaltBase + 0.025f)

            // Center dashed racing line
            if (i % 4 < 2) {
                val c0L = s0.position - s0.right * 0.18f + Vec3(0f, 0.03f, 0f)
                val c0R = s0.position + s0.right * 0.18f + Vec3(0f, 0.03f, 0f)
                val c1L = s1.position - s1.right * 0.18f + Vec3(0f, 0.03f, 0f)
                val c1R = s1.position + s1.right * 0.18f + Vec3(0f, 0.03f, 0f)
                mb.addQuad(c0L, c0R, c1R, c1L, 0.92f, 0.93f, 0.95f)
            }

            // Start/finish checkered stripe
            if (i == 0) {
                val cells = 8
                for (c in 0 until cells) {
                    val t0 = -rw + (c.toFloat() / cells) * (2f * rw)
                    val t1 = -rw + ((c + 1).toFloat() / cells) * (2f * rw)
                    val white = c % 2 == 0
                    val cr = if (white) 0.96f else 0.09f
                    val cg = if (white) 0.97f else 0.10f
                    val cb = if (white) 0.98f else 0.12f
                    val lift = Vec3(0f, 0.045f, 0f)
                    mb.addQuad(
                        s0.position + s0.right * t0 + lift,
                        s0.position + s0.right * t1 + lift,
                        s1.position + s1.right * t1 + lift,
                        s1.position + s1.right * t0 + lift,
                        cr, cg, cb
                    )
                }
            }

            // Curbs (alternating red/white on corners, muted slate/orange on straights)
            val isCorner = s0.curvature > 0.015f
            val stripe = (i / 2) % 2 == 0
            val curbR = if (stripe) (if (isCorner) 0.88f else 0.90f) else (if (isCorner) 0.95f else 0.34f)
            val curbG = if (stripe) (if (isCorner) 0.19f else 0.42f) else (if (isCorner) 0.96f else 0.38f)
            val curbB = if (stripe) (if (isCorner) 0.18f else 0.12f) else (if (isCorner) 0.96f else 0.42f)

            val cl0Out = s0.position - s0.right * (rw + curbW) - Vec3(0f, 0.03f, 0f)
            val cl1Out = s1.position - s1.right * (rw + curbW) - Vec3(0f, 0.03f, 0f)
            val cr0Out = s0.position + s0.right * (rw + curbW) - Vec3(0f, 0.03f, 0f)
            val cr1Out = s1.position + s1.right * (rw + curbW) - Vec3(0f, 0.03f, 0f)
            mb.addQuad(cl0Out, p0L, p1L, cl1Out, curbR, curbG, curbB)
            mb.addQuad(p0R, cr0Out, cr1Out, p1R, curbR, curbG, curbB)

            // Guardrails (facing inward)
            val rBaseL0 = s0.position - s0.right * railOffset
            val rBaseL1 = s1.position - s1.right * railOffset
            val rBaseR0 = s0.position + s0.right * railOffset
            val rBaseR1 = s1.position + s1.right * railOffset
            val upH = Vec3(0f, railHeight, 0f)
            val railShade = if (i % 4 < 2) 0.82f else 0.72f
            mb.addQuad(rBaseL0, rBaseL1, rBaseL1 + upH, rBaseL0 + upH, railShade, railShade + 0.02f, railShade + 0.05f)
            mb.addQuad(rBaseR1, rBaseR0, rBaseR0 + upH, rBaseR1 + upH, railShade, railShade + 0.02f, railShade + 0.05f)

            // Embankment / grass terrain skirt
            val gColorShift = if ((i / 3) % 2 == 0) 0f else 0.035f
            val grassR = 0.25f + gColorShift
            val grassG = 0.44f + gColorShift
            val grassB = 0.22f + gColorShift * 0.6f
            val skL0 = s0.position - s0.right * skirtW - Vec3(0f, 3.6f, 0f)
            val skL1 = s1.position - s1.right * skirtW - Vec3(0f, 3.6f, 0f)
            val skR0 = s0.position + s0.right * skirtW - Vec3(0f, 3.6f, 0f)
            val skR1 = s1.position + s1.right * skirtW - Vec3(0f, 3.6f, 0f)
            mb.addQuad(skL0, cl0Out, cl1Out, skL1, grassR, grassG, grassB)
            mb.addQuad(cr0Out, skR0, skR1, cr1Out, grassR, grassG, grassB)

            // Trackside low-poly pine trees & light pylons
            if (i % 9 == 4) {
                val side = if ((i / 9) % 2 == 0) 1f else -1f
                val treeCenter = s0.position + s0.right * (side * (rw + 5.8f)) - Vec3(0f, 0.4f, 0f)
                mb.addBox(treeCenter.x, treeCenter.y + 1.0f, treeCenter.z, 0.55f, 2.0f, 0.55f, 0.36f, 0.24f, 0.16f)
                mb.addCone(treeCenter.x, treeCenter.y + 1.8f, treeCenter.z, 2.0f, 4.2f, 6, 0.15f, 0.38f, 0.20f)
                mb.addCone(treeCenter.x, treeCenter.y + 3.6f, treeCenter.z, 1.45f, 3.2f, 6, 0.18f, 0.46f, 0.22f)
            }
            if (i % 18 == 0 && i != 0) {
                val side = if ((i / 18) % 2 == 0) 1f else -1f
                val postPos = s0.position + s0.right * (side * (rw + 2.2f))
                mb.addBox(postPos.x, postPos.y + 3.2f, postPos.z, 0.32f, 6.4f, 0.32f, 0.32f, 0.36f, 0.42f)
                mb.addBox(
                    postPos.x - s0.right.x * side * 0.9f,
                    postPos.y + 6.3f,
                    postPos.z - s0.right.z * side * 0.9f,
                    1.6f, 0.25f, 0.55f,
                    0.96f, 0.48f, 0.12f
                )
            }
        }

        // Overhead Start/Finish Gantry at sample 0
        val start = track.sampleAt(0)
        val gLeft = start.position - start.right * (rw + 1.4f)
        val gRight = start.position + start.right * (rw + 1.4f)
        val gantryH = 6.6f
        mb.addBox(gLeft.x, gLeft.y + gantryH * 0.5f, gLeft.z, 0.85f, gantryH, 0.85f, 0.18f, 0.21f, 0.26f)
        mb.addBox(gRight.x, gRight.y + gantryH * 0.5f, gRight.z, 0.85f, gantryH, 0.85f, 0.18f, 0.21f, 0.26f)
        val topL0 = gLeft + Vec3(0f, gantryH - 0.7f, 0f) - start.forward * 0.65f
        val topL1 = gLeft + Vec3(0f, gantryH + 0.65f, 0f) - start.forward * 0.65f
        val topR0 = gRight + Vec3(0f, gantryH - 0.7f, 0f) - start.forward * 0.65f
        val topR1 = gRight + Vec3(0f, gantryH + 0.65f, 0f) - start.forward * 0.65f
        val topL0b = topL0 + start.forward * 1.3f
        val topL1b = topL1 + start.forward * 1.3f
        val topR0b = topR0 + start.forward * 1.3f
        val topR1b = topR1 + start.forward * 1.3f
        mb.addQuad(topR0, topL0, topL1, topR1, 0.99f, 0.42f, 0.10f)
        mb.addQuad(topL0b, topR0b, topR1b, topL1b, 0.99f, 0.42f, 0.10f)
        mb.addQuad(topR1, topL1, topL1b, topR1b, 0.18f, 0.21f, 0.26f)
        mb.addQuad(topL0, topR0, topR0b, topL0b, 0.18f, 0.21f, 0.26f)

        // Wide ground floor far beneath track to eliminate any horizon gaps
        val cx = (track.minX + track.maxX) * 0.5f
        val cz = (track.minZ + track.maxZ) * 0.5f
        mb.addQuad(
            Vec3(cx - 480f, -4.0f, cz - 480f),
            Vec3(cx - 480f, -4.0f, cz + 480f),
            Vec3(cx + 480f, -4.0f, cz + 480f),
            Vec3(cx + 480f, -4.0f, cz - 480f),
            0.22f, 0.37f, 0.21f
        )

        return GlMesh(mb.toFloatArray())
    }
}
