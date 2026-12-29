package com.example.game.render

import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLUtils
import com.example.game.assets.AssetSlot
import com.example.game.assets.LoadedAssetSnapshot
import com.example.game.model.TrackBiome
import com.example.game.track.TrackDefinition
import com.example.game.track.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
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
        // UV (2)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, strideBytes, 6 * 4)
        // Color (4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, strideBytes, 8 * 4)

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
        const val FLOATS_PER_VERTEX = 12 // x, y, z, nx, ny, nz, u, v, r, g, b, a
    }
}

class GlTexture2D private constructor(val textureId: Int) {
    fun bind(unit: Int = 0) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
    }

    fun release() {
        if (textureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(textureId), 0)
        }
    }

    companion object {
        fun fromEncodedBytes(bytes: ByteArray, repeat: Boolean): GlTexture2D? {
            if (bytes.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            if (maxDim <= 0) return null
            var sampleSize = 1
            while (maxDim / sampleSize > 1024) sampleSize *= 2

            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            return fromBitmap(bitmap, repeat)
        }

        fun fromBitmap(bitmap: android.graphics.Bitmap, repeat: Boolean): GlTexture2D? {
            val ids = IntArray(1)
            GLES30.glGenTextures(1, ids, 0)
            val texId = ids[0]
            if (texId == 0) {
                bitmap.recycle()
                return null
            }
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            val wrap = if (repeat) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            bitmap.recycle()
            return GlTexture2D(texId)
        }
    }
}

class ImportedAssetGpuSet(
    val revision: Int,
    val textures: Map<AssetSlot, GlTexture2D>
) {
    fun release() {
        textures.values.forEach { it.release() }
    }

    companion object {
        fun upload(snapshot: LoadedAssetSnapshot): ImportedAssetGpuSet {
            val gpuTextures = LinkedHashMap<AssetSlot, GlTexture2D>()
            for ((slot, bytes) in snapshot.textures) {
                GlTexture2D.fromEncodedBytes(bytes, repeat = true)?.let {
                    gpuTextures[slot] = it
                }
            }
            return ImportedAssetGpuSet(
                revision = snapshot.revision,
                textures = gpuTextures
            )
        }
    }
}

data class PropAnchor(
    val slot: AssetSlot,
    val x: Float,
    val y: Float,
    val z: Float,
    val yawDeg: Float,
    val scale: Float
)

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

    fun addVertex(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        r: Float, g: Float, b: Float, a: Float = 1f,
        u: Float = 0f, v: Float = 0f
    ) {
        ensure(12)
        buffer[size++] = x
        buffer[size++] = y
        buffer[size++] = z
        buffer[size++] = nx
        buffer[size++] = ny
        buffer[size++] = nz
        buffer[size++] = u
        buffer[size++] = v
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

    fun addQuadUv(
        a: Vec3, b: Vec3, c: Vec3, d: Vec3,
        ua: Float, va: Float,
        ub: Float, vb: Float,
        uc: Float, vc: Float,
        ud: Float, vd: Float,
        r: Float, g: Float, bl: Float, al: Float = 1f
    ) {
        val e1 = b - a
        val e2 = c - a
        val n = e1.cross(e2).normalized()
        addVertex(a.x, a.y, a.z, n.x, n.y, n.z, r, g, bl, al, ua, va)
        addVertex(b.x, b.y, b.z, n.x, n.y, n.z, r, g, bl, al, ub, vb)
        addVertex(c.x, c.y, c.z, n.x, n.y, n.z, r, g, bl, al, uc, vc)
        addVertex(a.x, a.y, a.z, n.x, n.y, n.z, r, g, bl, al, ua, va)
        addVertex(c.x, c.y, c.z, n.x, n.y, n.z, r, g, bl, al, uc, vc)
        addVertex(d.x, d.y, d.z, n.x, n.y, n.z, r, g, bl, al, ud, vd)
    }

    fun addQuad(a: Vec3, b: Vec3, c: Vec3, d: Vec3, r: Float, g: Float, bl: Float, al: Float = 1f) {
        addTriangle(a, b, c, r, g, bl, al)
        addTriangle(a, c, d, r, g, bl, al)
    }

    fun addBox(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, r: Float, g: Float, b: Float, a: Float = 1f) {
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

        addQuad(p001, p101, p111, p011, r, g, b, a) // +Z front
        addQuad(p100, p000, p010, p110, r, g, b, a) // -Z back
        addQuad(p101, p100, p110, p111, r, g, b, a) // +X left
        addQuad(p000, p001, p011, p010, r, g, b, a) // -X right
        addQuad(p011, p111, p110, p010, r, g, b, a) // +Y top
        addQuad(p000, p100, p101, p001, r, g, b, a) // -Y bottom
    }

    fun addTexturedBuildingBox(
        cx: Float, cy: Float, cz: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float,
        wallAlpha: Float = 1f
    ) {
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
        val uX = (sx / 10f).coerceAtLeast(1f)
        val uZ = (sz / 10f).coerceAtLeast(1f)
        val vH = (sy / 14f).coerceAtLeast(1f)

        addQuadUv(p001, p101, p111, p011, 0f, vH, uX, vH, uX, 0f, 0f, 0f, r, g, b, wallAlpha)
        addQuadUv(p100, p000, p010, p110, 0f, vH, uX, vH, uX, 0f, 0f, 0f, r, g, b, wallAlpha)
        addQuadUv(p101, p100, p110, p111, 0f, vH, uZ, vH, uZ, 0f, 0f, 0f, r * 0.94f, g * 0.94f, b * 0.96f, wallAlpha)
        addQuadUv(p000, p001, p011, p010, 0f, vH, uZ, vH, uZ, 0f, 0f, 0f, r * 0.94f, g * 0.94f, b * 0.96f, wallAlpha)
        addQuad(p011, p111, p110, p010, r * 0.72f, g * 0.74f, b * 0.78f, 1f) // matte roof
    }

    fun addTaperedTrunk(
        cx: Float, baseY: Float, cz: Float,
        rBottom: Float, rTop: Float, height: Float,
        sides: Int = 6,
        leanX: Float = 0f, leanZ: Float = 0f,
        r: Float, g: Float, b: Float
    ) {
        val segs = 2
        for (k in 0 until segs) {
            val t0 = k.toFloat() / segs
            val t1 = (k + 1).toFloat() / segs
            val y0 = baseY + height * t0
            val y1 = baseY + height * t1
            val ox0 = cx + leanX * t0 * t0
            val oz0 = cz + leanZ * t0 * t0
            val ox1 = cx + leanX * t1 * t1
            val oz1 = cz + leanZ * t1 * t1
            val rad0 = rBottom + (rTop - rBottom) * t0
            val rad1 = rBottom + (rTop - rBottom) * t1
            for (i in 0 until sides) {
                val a0 = (i.toFloat() / sides) * (2f * PI.toFloat())
                val a1 = ((i + 1).toFloat() / sides) * (2f * PI.toFloat())
                val p00 = Vec3(ox0 + sin(a0) * rad0, y0, oz0 + cos(a0) * rad0)
                val p10 = Vec3(ox0 + sin(a1) * rad0, y0, oz0 + cos(a1) * rad0)
                val p11 = Vec3(ox1 + sin(a1) * rad1, y1, oz1 + cos(a1) * rad1)
                val p01 = Vec3(ox1 + sin(a0) * rad1, y1, oz1 + cos(a0) * rad1)
                val shade = if (i % 2 == 0) 1.0f else 0.86f
                addQuad(p00, p10, p11, p01, r * shade, g * shade, b * shade)
            }
        }
    }

    /**
     * Rounded multi-ring faceted foliage cluster (replaces sharp pointy cones for broadleaf/jungle trees).
     */
    fun addFoliagePuff(
        cx: Float, cy: Float, cz: Float,
        rx: Float, ry: Float, rz: Float,
        r: Float, g: Float, b: Float,
        lonSegs: Int = 7
    ) {
        val latRings = 3
        val southPole = Vec3(cx, cy - ry * 0.82f, cz)
        val northPole = Vec3(cx, cy + ry, cz)
        val rings = Array(latRings) { ArrayList<Vec3>(lonSegs) }
        for (ri in 0 until latRings) {
            val phi = -0.52f + (ri.toFloat() / (latRings - 1)) * 1.18f
            val yOff = sin(phi) * ry
            val cPhi = cos(phi)
            val wobble = if (ri == 1) 1.06f else 0.94f
            for (si in 0 until lonSegs) {
                val theta = (si.toFloat() / lonSegs) * (2f * PI.toFloat()) + ri * 0.25f
                val bump = if ((si + ri) % 2 == 0) 1.05f else 0.93f
                rings[ri].add(
                    Vec3(
                        cx + sin(theta) * rx * cPhi * wobble * bump,
                        cy + yOff,
                        cz + cos(theta) * rz * cPhi * wobble * bump
                    )
                )
            }
        }
        // Bottom fan
        for (si in 0 until lonSegs) {
            val sn = (si + 1) % lonSegs
            addTriangle(rings[0][sn], rings[0][si], southPole, r * 0.72f, g * 0.74f, b * 0.72f)
        }
        // Middle bands
        for (ri in 0 until latRings - 1) {
            val shade = 0.84f + ri * 0.14f
            for (si in 0 until lonSegs) {
                val sn = (si + 1) % lonSegs
                addQuad(
                    rings[ri][si], rings[ri][sn],
                    rings[ri + 1][sn], rings[ri + 1][si],
                    r * shade, g * shade, b * shade
                )
            }
        }
        // Top cap
        for (si in 0 until lonSegs) {
            val sn = (si + 1) % lonSegs
            addTriangle(rings[latRings - 1][si], rings[latRings - 1][sn], northPole, (r * 1.10f).coerceAtMost(1f), (g * 1.10f).coerceAtMost(1f), (b * 1.06f).coerceAtMost(1f))
        }
    }

    /**
     * Scalloped conifer bough tier with alternating branch tips (natural pine silhouette).
     */
    fun addPineTier(
        cx: Float, baseY: Float, cz: Float,
        radius: Float, height: Float,
        sides: Int = 8,
        twistRad: Float = 0f,
        r: Float, g: Float, b: Float
    ) {
        val apex = Vec3(cx, baseY + height, cz)
        val innerR = radius * 0.68f
        val droopY = baseY - height * 0.14f
        val baseCenter = Vec3(cx, baseY + height * 0.08f, cz)
        for (i in 0 until sides) {
            val a0 = twistRad + (i.toFloat() / sides) * (2f * PI.toFloat())
            val aMid = twistRad + ((i + 0.5f) / sides) * (2f * PI.toFloat())
            val a1 = twistRad + ((i + 1).toFloat() / sides) * (2f * PI.toFloat())
            val p0 = Vec3(cx + sin(a0) * radius, droopY, cz + cos(a0) * radius)
            val pm = Vec3(cx + sin(aMid) * innerR, baseY + height * 0.10f, cz + cos(aMid) * innerR)
            val p1 = Vec3(cx + sin(a1) * radius, droopY, cz + cos(a1) * radius)
            val sh0 = if (i % 2 == 0) 1.0f else 0.86f
            addTriangle(p0, pm, apex, r * sh0, g * sh0, b * sh0)
            addTriangle(pm, p1, apex, r * sh0 * 0.94f, g * sh0 * 0.94f, b * sh0 * 0.94f)
            // Underside fill so looking up from road never shows hollow boughs
            addTriangle(pm, p0, baseCenter, r * 0.66f, g * 0.68f, b * 0.66f)
            addTriangle(p1, pm, baseCenter, r * 0.66f, g * 0.68f, b * 0.66f)
        }
    }

    /**
     * Arching palm/banana frond blade built from 3 drooping segments.
     */
    fun addLeafFrond(
        origin: Vec3,
        yawRad: Float,
        length: Float,
        width: Float,
        droop: Float,
        r: Float, g: Float, b: Float
    ) {
        val fwd = Vec3(sin(yawRad), 0f, cos(yawRad))
        val side = Vec3(-cos(yawRad), 0f, sin(yawRad))
        val segs = 3
        for (k in 0 until segs) {
            val t0 = k.toFloat() / segs
            val t1 = (k + 1).toFloat() / segs
            val y0 = (sin(t0 * PI.toFloat() * 0.72f) * 0.45f - t0 * t0 * droop) * length * 0.55f
            val y1 = (sin(t1 * PI.toFloat() * 0.72f) * 0.45f - t1 * t1 * droop) * length * 0.55f
            val w0 = width * (if (k == 0) 0.55f else 1.0f - (t0 - 0.3f) * 0.45f)
            val w1 = width * (if (k == segs - 1) 0.12f else 1.0f - (t1 - 0.2f) * 0.55f)
            val c0 = origin + fwd * (length * t0) + Vec3(0f, y0, 0f)
            val c1 = origin + fwd * (length * t1) + Vec3(0f, y1, 0f)
            val shade = 0.88f + (1f - t0) * 0.14f
            addQuad(c0 - side * w0, c0 + side * w0, c1 + side * w1, c1 - side * w1, r * shade, g * shade, b * shade)
            addQuad(c0 + side * w0, c0 - side * w0, c1 - side * w1, c1 + side * w1, r * 0.76f, g * 0.78f, b * 0.74f)
        }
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

    fun addCylinderX(
        cx: Float,
        cy: Float,
        cz: Float,
        radius: Float,
        width: Float,
        segments: Int,
        r: Float,
        g: Float,
        b: Float
    ) {
        val hx = width * 0.5f
        for (i in 0 until segments) {
            val a0 = (i.toFloat() / segments) * (2f * PI.toFloat())
            val a1 = ((i + 1).toFloat() / segments) * (2f * PI.toFloat())
            val y0 = cy + sin(a0) * radius
            val z0 = cz + cos(a0) * radius
            val y1 = cy + sin(a1) * radius
            val z1 = cz + cos(a1) * radius
            val shade = if (i % 2 == 0) 1.0f else 0.88f
            val cr = r * shade
            val cg = g * shade
            val cb = b * shade
            // Outer band
            addQuad(
                Vec3(cx - hx, y0, z0),
                Vec3(cx + hx, y0, z0),
                Vec3(cx + hx, y1, z1),
                Vec3(cx - hx, y1, z1),
                cr, cg, cb
            )
            // +X cap
            addTriangle(Vec3(cx + hx, cy, cz), Vec3(cx + hx, y1, z1), Vec3(cx + hx, y0, z0), cr, cg, cb)
            // -X cap
            addTriangle(Vec3(cx - hx, cy, cz), Vec3(cx - hx, y0, z0), Vec3(cx - hx, y1, z1), cr, cg, cb)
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

    fun addOrientedBox(
        center: Vec3,
        forward: Vec3,
        sx: Float,
        sy: Float,
        sz: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float = 1f
    ) {
        val fFlat = Vec3(forward.x, 0f, forward.z).normalized()
        val yAxis = Vec3(0f, 1f, 0f)
        // Guarantees right-handed basis (xAxis x yAxis == zAxis) matching addBox winding
        val xAxis = yAxis.cross(fFlat).normalized()
        val zAxis = fFlat
        val hx = sx * 0.5f
        val hy = sy * 0.5f
        val hz = sz * 0.5f

        fun corner(ox: Float, oy: Float, oz: Float) =
            center + xAxis * ox + yAxis * oy + zAxis * oz

        val p000 = corner(-hx, -hy, -hz)
        val p100 = corner(hx, -hy, -hz)
        val p110 = corner(hx, hy, -hz)
        val p010 = corner(-hx, hy, -hz)
        val p001 = corner(-hx, -hy, hz)
        val p101 = corner(hx, -hy, hz)
        val p111 = corner(hx, hy, hz)
        val p011 = corner(-hx, hy, hz)

        addQuad(p001, p101, p111, p011, r, g, b, a) // +Z front
        addQuad(p100, p000, p010, p110, r, g, b, a) // -Z back
        addQuad(p101, p100, p110, p111, r, g, b, a) // +X side
        addQuad(p000, p001, p011, p010, r, g, b, a) // -X side
        addQuad(p011, p111, p110, p010, r, g, b, a) // +Y top
        addQuad(p000, p100, p101, p001, r, g, b, a) // -Y bottom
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

class TrackChunk(
    val centerX: Float,
    val centerZ: Float,
    val radius: Float,
    val mesh: GlMesh
) {
    fun release() {
        mesh.release()
    }
}

class TrackMeshBundle(
    val mainChunks: List<TrackChunk>,
    val roadChunks: List<TrackChunk>,
    val buildingChunks: List<TrackChunk>,
    val terrainChunks: List<TrackChunk>,
    val groundMesh: GlMesh,
    val horizonRingMesh: GlMesh,
    val treeFallbackMesh: GlMesh,
    val rockFallbackMesh: GlMesh,
    val pylonFallbackMesh: GlMesh,
    val grandstandFallbackMesh: GlMesh,
    val propAnchors: List<PropAnchor>,
    val lampPositions: FloatArray,
    val recommendedFarClip: Float,
    val isLargeLoop: Boolean
) {
    fun release() {
        mainChunks.forEach { it.release() }
        roadChunks.forEach { it.release() }
        buildingChunks.forEach { it.release() }
        terrainChunks.forEach { it.release() }
        groundMesh.release()
        horizonRingMesh.release()
        treeFallbackMesh.release()
        rockFallbackMesh.release()
        pylonFallbackMesh.release()
        grandstandFallbackMesh.release()
    }
}

object ProceduralGeometryFactory {

    fun buildCarMeshes(): CarMeshSet {
        // Sized to match the 4.20m split GLB fleet average (L=4.20m, W=1.84m, H=1.32m, wheel R=0.33m W=0.22m)
        // 1. Body shell (tinted per car body color)
        val body = MeshBuilder()
        body.addBox(0f, 0.50f, 0f, 1.68f, 0.42f, 3.96f, 1f, 1f, 1f)             // main lower chassis
        body.addBox(0f, 0.72f, 1.09f, 1.54f, 0.21f, 1.48f, 0.94f, 0.94f, 0.94f)  // hood slope block
        body.addBox(0f, 0.74f, -1.25f, 1.60f, 0.23f, 1.20f, 0.96f, 0.96f, 0.96f) // rear deck
        body.addBox(0f, 1.01f, -0.17f, 1.32f, 0.40f, 1.62f, 0.98f, 0.98f, 0.98f) // cabin roof shell
        body.addBox(0.83f, 0.57f, 1.22f, 0.18f, 0.30f, 0.88f, 0.9f, 0.9f, 0.9f)  // left front fender flare
        body.addBox(-0.83f, 0.57f, 1.22f, 0.18f, 0.30f, 0.88f, 0.9f, 0.9f, 0.9f) // right front fender flare
        body.addBox(0.83f, 0.59f, -1.22f, 0.18f, 0.34f, 0.90f, 0.9f, 0.9f, 0.9f) // left rear flare
        body.addBox(-0.83f, 0.59f, -1.22f, 0.18f, 0.34f, 0.90f, 0.9f, 0.9f, 0.9f)// right rear flare

        // 2. Accent / racing stripe / rear wing blade
        val accent = MeshBuilder()
        accent.addBox(0f, 0.84f, 1.06f, 0.36f, 0.04f, 1.54f, 1f, 1f, 1f)         // hood center stripe
        accent.addBox(0f, 1.23f, -0.17f, 0.36f, 0.04f, 1.58f, 1f, 1f, 1f)        // roof stripe
        accent.addBox(0f, 0.87f, -1.28f, 0.36f, 0.04f, 1.16f, 1f, 1f, 1f)        // trunk stripe
        accent.addBox(0f, 1.18f, -1.86f, 1.76f, 0.08f, 0.40f, 1f, 1f, 1f)        // rear GT wing blade
        accent.addBox(0.86f, 1.19f, -1.86f, 0.05f, 0.25f, 0.44f, 0.9f, 0.9f, 0.9f) // wing endplate L
        accent.addBox(-0.86f, 1.19f, -1.86f, 0.05f, 0.25f, 0.44f, 0.9f, 0.9f, 0.9f)// wing endplate R
        accent.addBox(0f, 0.27f, 1.98f, 1.76f, 0.07f, 0.24f, 0.9f, 0.9f, 0.9f)   // front splitter (max Z = +2.10)

        // 3. Dark trim, windshield, side windows, wing struts, headlights
        val trim = MeshBuilder()
        trim.addBox(0f, 0.27f, 0f, 1.64f, 0.13f, 3.90f, 0.11f, 0.13f, 0.16f)       // undertray
        trim.addBox(0f, 0.99f, 0.65f, 1.24f, 0.28f, 0.07f, 0.14f, 0.22f, 0.30f)    // front windshield
        trim.addBox(0f, 0.99f, -0.99f, 1.20f, 0.26f, 0.07f, 0.14f, 0.22f, 0.30f)   // rear window
        trim.addBox(0.67f, 1.00f, -0.17f, 0.05f, 0.26f, 1.30f, 0.13f, 0.19f, 0.26f) // side glass L
        trim.addBox(-0.67f, 1.00f, -0.17f, 0.05f, 0.26f, 1.30f, 0.13f, 0.19f, 0.26f)// side glass R
        trim.addBox(0.50f, 1.00f, -1.78f, 0.07f, 0.36f, 0.14f, 0.14f, 0.16f, 0.19f) // wing strut L
        trim.addBox(-0.50f, 1.00f, -1.78f, 0.07f, 0.36f, 0.14f, 0.14f, 0.16f, 0.19f)// wing strut R
        trim.addBox(0.55f, 0.59f, 1.99f, 0.38f, 0.12f, 0.06f, 0.98f, 0.96f, 0.84f)  // headlight L
        trim.addBox(-0.55f, 0.59f, 1.99f, 0.38f, 0.12f, 0.06f, 0.98f, 0.96f, 0.84f) // headlight R
        trim.addBox(0.40f, 0.29f, -2.02f, 0.14f, 0.12f, 0.12f, 0.48f, 0.52f, 0.56f) // exhaust L (min Z = -2.08)
        trim.addBox(-0.40f, 0.29f, -2.02f, 0.14f, 0.12f, 0.12f, 0.48f, 0.52f, 0.56f)// exhaust R

        // 4. Brake lights bar (flush at rear z = -2.075 so both procedural and 4.20m GLB cars align cleanly)
        val brakes = MeshBuilder()
        brakes.addBox(0.55f, 0.62f, -2.075f, 0.46f, 0.12f, 0.05f, 0.72f, 0.08f, 0.08f)
        brakes.addBox(-0.55f, 0.62f, -2.075f, 0.46f, 0.12f, 0.05f, 0.72f, 0.08f, 0.08f)

        // 5. Wheel mesh (shared across 4 corners, matched to GLB average R=0.33m, W=0.22m)
        val wheel = MeshBuilder()
        wheel.addWheelCylinder(
            radius = 0.33f,
            width = 0.22f,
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

    private fun hasRoadClearance(
        pos: Vec3,
        ignoreIdx: Int,
        marginFromEdge: Float,
        track: TrackDefinition
    ): Boolean {
        return track.worldSurface.hasPropClearance(
            x = pos.x,
            z = pos.z,
            margin = marginFromEdge,
            ignoreMainIdx = ignoreIdx,
            totalMainSamples = track.sampleCount
        )
    }

    fun buildTrackMesh(track: TrackDefinition, biome: TrackBiome = track.trackId.defaultBiome): TrackMeshBundle {
        val groundMb = MeshBuilder(128)
        val builtTerrain = TerrainHeightfieldBuilder.build(track, biome)
        val eastShoreX = builtTerrain.eastShoreX
        val terrainChunks = builtTerrain.chunks.map {
            TrackChunk(it.centerX, it.centerZ, it.radius, GlMesh(it.vertices))
        }
        val propAnchors = mutableListOf<PropAnchor>()
        val lampPosList = ArrayList<Float>(512)
        val n = track.sampleCount
        val rw = track.roadHalfWidth
        val curbW = 0.85f
        val shoulderW = rw + 14.0f
        val upAxis = Vec3(0f, 1f, 0f)

        val propEdgeMargin = curbW + 3.2f
        val isArid = biome == TrackBiome.MESA || biome == TrackBiome.DESERT
        val isForest = biome == TrackBiome.HIGHLAND || biome == TrackBiome.JUNGLE
        val isNightCity = biome == TrackBiome.JAKARTA
        val isTundra = biome == TrackBiome.TUNDRA
        val isCoastal = biome == TrackBiome.BEACH || biome == TrackBiome.HARBOR
        val isEndurance = track.trackId.isEndurance
        val halfSpanX = (track.maxX - track.minX) * 0.5f
        val halfSpanZ = (track.maxZ - track.minZ) * 0.5f
        val halfSpan = maxOf(halfSpanX, halfSpanZ)
        val isLargeLoop = halfSpan > 450f

        val avgSegLen = (track.totalLength / n.coerceAtLeast(1)).coerceAtLeast(1f)
        val segsPerChunk = if (isEndurance) 24 else 28
        // Dense two-belt roadside & midground cadence sized in real meters
        val treeStep = maxOf(2, (20f / avgSegLen).toInt()).coerceAtMost(6)
        val rockStep = maxOf(3, (38f / avgSegLen).toInt()).coerceAtMost(10)
        // Dense streetlights: ~30m alternating in Jakarta night, ~52m elsewhere
        val pylonStep = if (isNightCity) {
            maxOf(2, (30f / avgSegLen).toInt())
        } else {
            maxOf(3, (52f / avgSegLen).toInt())
        }

        val mainChunks = mutableListOf<TrackChunk>()
        val roadChunks = mutableListOf<TrackChunk>()
        val buildingChunks = mutableListOf<TrackChunk>()
        var chunkMb = MeshBuilder(6144)
        var chunkRoadMb = MeshBuilder(2048)
        var chunkMinX = Float.POSITIVE_INFINITY
        var chunkMaxX = Float.NEGATIVE_INFINITY
        var chunkMinZ = Float.POSITIVE_INFINITY
        var chunkMaxZ = Float.NEGATIVE_INFINITY
        var chunkSegCount = 0

        fun flushChunk() {
            if (chunkSegCount == 0) return
            val ccx = (chunkMinX + chunkMaxX) * 0.5f
            val ccz = (chunkMinZ + chunkMaxZ) * 0.5f
            val dx = (chunkMaxX - chunkMinX) * 0.5f
            val dz = (chunkMaxZ - chunkMinZ) * 0.5f
            val radius = kotlin.math.sqrt(dx * dx + dz * dz) + 18f
            mainChunks.add(TrackChunk(ccx, ccz, radius, GlMesh(chunkMb.toFloatArray())))
            roadChunks.add(TrackChunk(ccx, ccz, radius, GlMesh(chunkRoadMb.toFloatArray())))
            chunkMb = MeshBuilder(6144)
            chunkRoadMb = MeshBuilder(2048)
            chunkMinX = Float.POSITIVE_INFINITY
            chunkMaxX = Float.NEGATIVE_INFINITY
            chunkMinZ = Float.POSITIVE_INFINITY
            chunkMaxZ = Float.NEGATIVE_INFINITY
            chunkSegCount = 0
        }

        var roadV = 0f

        for (i in 0 until n) {
            val s0 = track.sampleAt(i)
            val s1 = track.sampleAt(i + 1)
            if (s0.inGap || s1.inGap) continue
            val surf = s0.surface

            val p0L = s0.position - s0.right * rw
            val p0R = s0.position + s0.right * rw
            val p1L = s1.position - s1.right * rw
            val p1R = s1.position + s1.right * rw

            chunkMinX = minOf(chunkMinX, p0L.x, p0R.x, p1L.x, p1R.x)
            chunkMaxX = maxOf(chunkMaxX, p0L.x, p0R.x, p1L.x, p1R.x)
            chunkMinZ = minOf(chunkMinZ, p0L.z, p0R.z, p1L.z, p1R.z)
            chunkMaxZ = maxOf(chunkMaxZ, p0L.z, p0R.z, p1L.z, p1R.z)

            // Surface-coded road strip (CCW upward) with world-space tiling UVs
            val segLen = (s1.position - s0.position).let { kotlin.math.sqrt(it.x * it.x + it.y * it.y + it.z * it.z) }
            val nextRoadV = roadV + segLen / 10f
            val roadCol = if ((i / 2) % 2 == 0) surf.roadA else surf.roadB
            chunkRoadMb.addQuadUv(
                p0L, p0R, p1R, p1L,
                0f, roadV,
                2f, roadV,
                2f, nextRoadV,
                0f, nextRoadV,
                roadCol.r, roadCol.g, roadCol.b
            )
            roadV = nextRoadV

            // Surface-tinted outer edge lines
            val lineW = 0.16f
            val liftEdge = Vec3(0f, 0.035f, 0f)
            chunkMb.addQuad(
                s0.position - s0.right * rw + liftEdge,
                s0.position - s0.right * (rw - lineW) + liftEdge,
                s1.position - s1.right * (rw - lineW) + liftEdge,
                s1.position - s1.right * rw + liftEdge,
                surf.edgeLine.r, surf.edgeLine.g, surf.edgeLine.b
            )
            chunkMb.addQuad(
                s0.position + s0.right * (rw - lineW) + liftEdge,
                s0.position + s0.right * rw + liftEdge,
                s1.position + s1.right * rw + liftEdge,
                s1.position + s1.right * (rw - lineW) + liftEdge,
                surf.edgeLine.r, surf.edgeLine.g, surf.edgeLine.b
            )

            // Center dashed racing line (hidden on natural dirt/snow stretches)
            if (surf.showCenterDash && i % 4 < 2) {
                val c0L = s0.position - s0.right * 0.16f + Vec3(0f, 0.04f, 0f)
                val c0R = s0.position + s0.right * 0.16f + Vec3(0f, 0.04f, 0f)
                val c1L = s1.position - s1.right * 0.16f + Vec3(0f, 0.04f, 0f)
                val c1R = s1.position + s1.right * 0.16f + Vec3(0f, 0.04f, 0f)
                chunkMb.addQuad(c0L, c0R, c1R, c1L, surf.centerLine.r, surf.centerLine.g, surf.centerLine.b)
            }

            // Start/finish checkered stripe
            if (i == 0) {
                val cells = 10
                for (c in 0 until cells) {
                    val t0 = -rw + (c.toFloat() / cells) * (2f * rw)
                    val t1 = -rw + ((c + 1).toFloat() / cells) * (2f * rw)
                    val white = c % 2 == 0
                    val cr = if (white) 0.96f else 0.09f
                    val cg = if (white) 0.97f else 0.10f
                    val cb = if (white) 0.98f else 0.12f
                    val lift = Vec3(0f, 0.052f, 0f)
                    chunkMb.addQuad(
                        s0.position + s0.right * t0 + lift,
                        s0.position + s0.right * t1 + lift,
                        s1.position + s1.right * t1 + lift,
                        s1.position + s1.right * t0 + lift,
                        cr, cg, cb
                    )
                }
            }

            // Biome curbs softly blended into dirt/snow surfaces
            val isCorner = s0.curvature > 0.015f
            val stripe = (i / 2) % 2 == 0
            val rawCurb = if (isCorner) {
                if (stripe) biome.cornerCurbA else biome.cornerCurbB
            } else {
                if (stripe) biome.straightCurbA else biome.straightCurbB
            }
            val cbBlend = surf.curbBlendToSurface
            val curbR = rawCurb.r * (1f - cbBlend) + surf.roadA.r * cbBlend
            val curbG = rawCurb.g * (1f - cbBlend) + surf.roadA.g * cbBlend
            val curbB = rawCurb.b * (1f - cbBlend) + surf.roadA.b * cbBlend

            // Omit curbs, guardrails & embankments cleanly at shortcut mouths
            val cl0Out = s0.position - s0.right * (rw + curbW) - Vec3(0f, 0.03f, 0f)
            val cl1Out = s1.position - s1.right * (rw + curbW) - Vec3(0f, 0.03f, 0f)
            val cr0Out = s0.position + s0.right * (rw + curbW) - Vec3(0f, 0.03f, 0f)
            val cr1Out = s1.position + s1.right * (rw + curbW) - Vec3(0f, 0.03f, 0f)
            if (!s0.nearShortcutMouth && !s1.nearShortcutMouth) {
                chunkMb.addQuad(cl0Out, p0L, p1L, cl1Out, curbR, curbG, curbB)
                chunkMb.addQuad(p0R, cr0Out, cr1Out, p1R, curbR, curbG, curbB)
            }

            // Welded embankment shoulder conformed directly into the WorldSurface sculpture
            if (!track.recipe.skipEmbankments && !s0.nearShortcutMouth && !s1.nearShortcutMouth) {
                val sh = if ((i / 3) % 2 == 0) biome.shoulderA else biome.shoulderB
                val sl0xz = s0.position - s0.right * shoulderW
                val sl1xz = s1.position - s1.right * shoulderW
                val sr0xz = s0.position + s0.right * shoulderW
                val sr1xz = s1.position + s1.right * shoulderW
                val skL0 = Vec3(sl0xz.x, builtTerrain.sampleHeight(sl0xz.x, sl0xz.z) - 0.14f, sl0xz.z)
                val skL1 = Vec3(sl1xz.x, builtTerrain.sampleHeight(sl1xz.x, sl1xz.z) - 0.14f, sl1xz.z)
                val skR0 = Vec3(sr0xz.x, builtTerrain.sampleHeight(sr0xz.x, sr0xz.z) - 0.14f, sr0xz.z)
                val skR1 = Vec3(sr1xz.x, builtTerrain.sampleHeight(sr1xz.x, sr1xz.z) - 0.14f, sr1xz.z)
                chunkMb.addQuad(skL0, cl0Out, cl1Out, skL1, sh.r, sh.g, sh.b)
                chunkMb.addQuad(cr0Out, skR0, skR1, cr1Out, sh.r, sh.g, sh.b)
            }

            // Corner chevron warning boards on the outer edge of sharp turns
            if (s0.curvature > 0.02f && i % 4 == 2 && i > 8 && i < n - 8 && !s0.nearShortcutMouth) {
                val turnDot = s1.forward.x * s0.right.x + s1.forward.z * s0.right.z
                val outerSide = if (turnDot >= 0f) -1f else 1f
                val boardBase = s0.position + s0.right * (outerSide * (rw + curbW + 1.15f))
                if (hasRoadClearance(boardBase, i, 1.4f, track)) {
                    val inward = s0.right * (-outerSide)
                    val faceNormal = (s0.forward * -0.82f + inward * 0.57f).normalized()
                    val boardRight = upAxis.cross(faceNormal).normalized()
                    val postC = boardBase + Vec3(0f, 1.05f, 0f)
                    chunkMb.addBox(postC.x, postC.y, postC.z, 0.16f, 2.1f, 0.16f, 0.25f, 0.28f, 0.32f)

                    val center = boardBase + Vec3(0f, 1.65f, 0f) + faceNormal * 0.10f
                    val hw = 0.85f
                    val hh = 0.42f
                    val bl = center - boardRight * hw - upAxis * hh
                    val br = center + boardRight * hw - upAxis * hh
                    val tr = center + boardRight * hw + upAxis * hh
                    val tl = center - boardRight * hw + upAxis * hh
                    chunkMb.addQuad(bl, br, tr, tl, 0.10f, 0.12f, 0.15f)
                    val accent = biome.gantryAccent
                    val chevronLift = faceNormal * 0.03f
                    val turningRight = turnDot >= 0f
                    val tipX = if (turningRight) 0.45f else -0.45f
                    val baseX = -tipX * 0.55f
                    val apex = center + boardRight * tipX + chevronLift
                    val topWing = center + boardRight * baseX + upAxis * 0.30f + chevronLift
                    val botWing = center + boardRight * baseX - upAxis * 0.30f + chevronLift
                    val innerTip = center + boardRight * (tipX * 0.15f) + chevronLift
                    if (turningRight) {
                        chunkMb.addTriangle(botWing, apex, innerTip, accent.r, accent.g, accent.b)
                        chunkMb.addTriangle(innerTip, apex, topWing, accent.r, accent.g, accent.b)
                    } else {
                        chunkMb.addTriangle(innerTip, apex, botWing, accent.r, accent.g, accent.b)
                        chunkMb.addTriangle(topWing, apex, innerTip, accent.r, accent.g, accent.b)
                    }
                }
            }

            // Dense two-belt trackside scenery + alternating streetlights grounded on terrain heightfield
            val nearStartStraight = i < 8 || i > n - 8
            if (!nearStartStraight && i % treeStep == 0) {
                val side = if ((i / treeStep) % 2 == 0) 1f else -1f
                val dist = rw + 6.2f + ((i * 17) % 7) * 1.1f
                val pos = s0.position + s0.right * (side * dist)
                val shoreBlocked = eastShoreX != null && pos.x > eastShoreX - 5f
                if (!shoreBlocked && hasRoadClearance(pos, i, propEdgeMargin, track)) {
                    val seatedY = builtTerrain.sampleHeight(pos.x, pos.z) - 0.15f
                    val yaw = ((i * 53) % 360).toFloat()
                    if ((isArid || isTundra) && (i / treeStep) % 3 == 2) {
                        propAnchors.add(PropAnchor(AssetSlot.ROCK, pos.x, seatedY, pos.z, yaw, if (isTundra) 1.25f else 1.05f))
                    } else {
                        val scale = when {
                            isForest -> 1.05f + ((i * 7) % 4) * 0.14f
                            isTundra -> 1.0f + ((i * 5) % 4) * 0.12f
                            isArid -> 0.85f
                            isCoastal -> 1.05f
                            else -> 0.95f + ((i * 11) % 3) * 0.1f
                        }
                        propAnchors.add(PropAnchor(AssetSlot.TREE, pos.x, seatedY, pos.z, yaw, scale))
                    }
                }
            }

            if (!nearStartStraight && i % rockStep == 1 % rockStep) {
                val side = if ((i / rockStep) % 2 == 0) -1f else 1f
                val pos = s0.position + s0.right * (side * (rw + 10.5f + ((i * 13) % 5) * 1.5f))
                val shoreBlocked = eastShoreX != null && pos.x > eastShoreX - 5f
                if (!shoreBlocked && hasRoadClearance(pos, i, propEdgeMargin + 2.0f, track)) {
                    val seatedY = builtTerrain.sampleHeight(pos.x, pos.z) - 0.25f
                    propAnchors.add(PropAnchor(AssetSlot.ROCK, pos.x, seatedY, pos.z, ((i * 37) % 360).toFloat(), 1.15f + ((i * 3) % 3) * 0.25f))
                }
            }

            if (!nearStartStraight && i % pylonStep == 0 && !s0.nearShortcutMouth) {
                val sides = if (isNightCity) listOf(-1f, 1f) else listOf(if ((i / pylonStep) % 2 == 0) 1f else -1f)
                val baseYawDeg = Math.toDegrees(kotlin.math.atan2(s0.forward.x.toDouble(), s0.forward.z.toDouble())).toFloat()
                for (side in sides) {
                    val postPos = s0.position + s0.right * (side * (rw + curbW + 1.5f))
                    if (hasRoadClearance(postPos, i, 1.4f, track)) {
                        val pylonYaw = if (side > 0f) baseYawDeg else baseYawDeg + 180f
                        propAnchors.add(PropAnchor(AssetSlot.PYLON, postPos.x, postPos.y, postPos.z, pylonYaw, 1.0f))
                        // Store world bulb coordinates for local dynamic streetlight pools
                        lampPosList.add(postPos.x)
                        lampPosList.add(postPos.y + 6.4f)
                        lampPosList.add(postPos.z)
                    }
                }
            }

            // Start/finish straight grandstand, pit wall, garages & overhead gantry inside chunk 0
            if (i == 0) {
                val start = s0
                val standCenter = start.position - start.right * (rw + 7.2f)
                if (hasRoadClearance(standCenter, 0, 2.5f, track)) {
                    val startYawDeg = Math.toDegrees(kotlin.math.atan2(start.forward.x.toDouble(), start.forward.z.toDouble())).toFloat()
                    propAnchors.add(PropAnchor(AssetSlot.GRANDSTAND, standCenter.x, standCenter.y, standCenter.z, startYawDeg, 1.0f))
                }

                val pitWallCenter = start.position + start.right * (rw + curbW + 1.4f)
                if (hasRoadClearance(pitWallCenter, 0, 1.0f, track)) {
                    chunkMb.addOrientedBox(pitWallCenter + Vec3(0f, 0.65f, 0f), start.forward, 0.55f, 1.3f, 22f, 0.82f, 0.84f, 0.88f)
                    chunkMb.addOrientedBox(pitWallCenter + Vec3(0f, 1.36f, 0f), start.forward, 0.62f, 0.18f, 22f, biome.gantryAccent.r, biome.gantryAccent.g, biome.gantryAccent.b)
                    val garageCenter = start.position + start.right * (rw + 7.4f)
                    chunkMb.addOrientedBox(garageCenter + Vec3(0f, 2.3f, 0f), start.forward, 4.8f, 4.6f, 24f, 0.22f, 0.25f, 0.30f)
                    chunkMb.addOrientedBox(garageCenter + Vec3(0f, 4.75f, 0f), start.forward, 5.4f, 0.42f, 24.6f, 0.86f, 0.88f, 0.91f)
                    for (bay in -1..1) {
                        val bayPos = garageCenter - start.right * 2.46f + start.forward * (bay * 6.8f) + Vec3(0f, 1.5f, 0f)
                        chunkMb.addOrientedBox(bayPos, start.forward, 0.18f, 2.8f, 4.4f, 0.10f, 0.12f, 0.15f)
                    }
                }

                val gLeft = start.position - start.right * (rw + 1.55f)
                val gRight = start.position + start.right * (rw + 1.55f)
                val gantryH = 6.9f
                val spanW = (rw + 1.55f) * 2f + 1.1f
                chunkMb.addOrientedBox(gLeft + Vec3(0f, gantryH * 0.5f, 0f), start.forward, 0.92f, gantryH, 0.92f, 0.16f, 0.19f, 0.24f)
                chunkMb.addOrientedBox(gRight + Vec3(0f, gantryH * 0.5f, 0f), start.forward, 0.92f, gantryH, 0.92f, 0.16f, 0.19f, 0.24f)
                val beamCenter = start.position + Vec3(0f, gantryH + 0.15f, 0f)
                chunkMb.addOrientedBox(beamCenter, start.forward, spanW, 1.45f, 1.35f, 0.15f, 0.18f, 0.22f)
                chunkMb.addOrientedBox(beamCenter + Vec3(0f, 0.22f, 0f), start.forward, spanW + 0.1f, 0.72f, 1.48f, biome.gantryAccent.r, biome.gantryAccent.g, biome.gantryAccent.b)
                for (pod in -2..2) {
                    val podPos = beamCenter - start.forward * 0.80f + start.right * (pod * 1.45f) - Vec3(0f, 0.35f, 0f)
                    chunkMb.addOrientedBox(podPos, start.forward, 0.72f, 0.48f, 0.26f, 0.08f, 0.09f, 0.11f)
                    chunkMb.addOrientedBox(podPos - start.forward * 0.15f, start.forward, 0.42f, 0.26f, 0.08f, 0.95f, 0.24f, 0.18f)
                }
            }

            chunkSegCount++
            if (chunkSegCount >= segsPerChunk) {
                flushChunk()
            }
        }
        flushChunk()
        WorldLandmarkBuilder.emitWorldFeatures(
            track = track,
            biome = biome,
            staticChunksOut = mainChunks,
            roadChunksOut = roadChunks,
            buildingChunksOut = buildingChunks,
            terrainHeightAt = builtTerrain::sampleHeight,
            eastShoreX = builtTerrain.eastShoreX,
            oceanY = builtTerrain.oceanY
        )

        val cx = if (isLargeLoop) 0f else (track.minX + track.maxX) * 0.5f
        val cz = if (isLargeLoop) 0f else (track.minZ + track.maxZ) * 0.5f
        // Deep safety floor far beneath hills solely to prevent void leaks beyond the horizon ring
        val floorHalf = if (isLargeLoop) 1050f else maxOf(620f, halfSpan * 2.4f)
        val groundY = if (track.recipe.hasHills) -45f else track.recipe.elevation.baseOffset - 1.2f
        val g = biome.ground
        val uvRepeat = floorHalf / 14f
        groundMb.addQuadUv(
            Vec3(cx - floorHalf, groundY, cz - floorHalf),
            Vec3(cx - floorHalf, groundY, cz + floorHalf),
            Vec3(cx + floorHalf, groundY, cz + floorHalf),
            Vec3(cx + floorHalf, groundY, cz - floorHalf),
            0f, 0f,
            0f, uvRepeat,
            uvRepeat, uvRepeat,
            uvRepeat, 0f,
            g.r * 0.90f, g.g * 0.90f, g.b * 0.90f
        )

        // Separate low-poly distant mountain/hill ring (camera-centered on huge loops)
        val ringMb = MeshBuilder(4096)
        val ringSegments = 36
        val baseY = -4.2f
        val baseRadius = if (isLargeLoop) 420f else maxOf(305f, halfSpan + 175f)
        val recommendedFarClip = if (isLargeLoop) 820f else maxOf(680f, minOf(880f, halfSpan + baseRadius + 140f))
        for (i in 0 until ringSegments) {
            val a0 = (i.toFloat() / ringSegments) * (2f * PI.toFloat())
            val a1 = ((i + 1).toFloat() / ringSegments) * (2f * PI.toFloat())
            val aMid = (a0 + a1) * 0.5f
            val rPeak = baseRadius + ((i * 19) % 5) * 9f
            val peakH = when (biome) {
                TrackBiome.HIGHLAND -> 48f + ((i * 13) % 4) * 14f
                TrackBiome.TUNDRA -> 54f + ((i * 13) % 4) * 16f
                TrackBiome.MESA -> 36f + ((i * 11) % 3) * 14f
                TrackBiome.DESERT -> 28f + ((i * 9) % 4) * 10f
                TrackBiome.JUNGLE -> 44f + ((i * 13) % 4) * 12f
                TrackBiome.JAKARTA -> 42f + ((i * 17) % 4) * 18f
                TrackBiome.SURABAYA -> 34f + ((i * 11) % 4) * 12f
                TrackBiome.HARBOR -> 26f + ((i * 9) % 4) * 10f
                TrackBiome.BEACH -> 26f + ((i * 9) % 4) * 9f
            }
            val p0 = Vec3(cx + sin(a0) * baseRadius, baseY, cz + cos(a0) * baseRadius)
            val p1 = Vec3(cx + sin(a1) * baseRadius, baseY, cz + cos(a1) * baseRadius)
            val peak = Vec3(cx + sin(aMid) * rPeak, baseY + peakH, cz + cos(aMid) * rPeak)
            val col = if (i % 2 == 0) biome.mountainA else biome.mountainB
            ringMb.addTriangle(p1, p0, peak, col.r, col.g, col.b)

            val rSub = baseRadius + 18f
            val subPeak = Vec3(cx + sin(a0) * rSub, baseY + peakH * 0.62f, cz + cos(a0) * rSub)
            val colSub = if (i % 2 == 0) biome.mountainB else biome.mountainA
            val pPrev = Vec3(cx + sin(a0 - 0.14f) * baseRadius, baseY, cz + cos(a0 - 0.14f) * baseRadius)
            ringMb.addTriangle(p1, pPrev, subPeak, colSub.r * 0.94f, colSub.g * 0.94f, colSub.b * 0.94f)
        }

        // Biome-authentic multi-part tree silhouettes (zero single pointy cones)
        val treeMb = MeshBuilder(2048)
        val trunkR = if (isArid) 0.46f else 0.36f
        val trunkG = if (isArid) 0.33f else 0.24f
        val trunkB = if (isArid) 0.22f else 0.16f
        val fA = biome.foliageA
        val fB = biome.foliageB
        when {
            isCoastal -> {
                // Curved palm trunk + arching layered fronds
                treeMb.addTaperedTrunk(0f, 0f, 0f, 0.34f, 0.18f, 7.6f, 6, 0.75f, 0.25f, trunkR, trunkG, trunkB)
                val crown = Vec3(0.75f, 7.5f, 0.25f)
                for (k in 0 until 7) {
                    val yaw = (k.toFloat() / 7f) * (2f * PI.toFloat())
                    val fc = if (k % 2 == 0) fA else fB
                    treeMb.addLeafFrond(crown, yaw, 3.6f, 0.58f, 0.72f, fc.r, fc.g, fc.b)
                }
                treeMb.addFoliagePuff(crown.x, crown.y - 0.25f, crown.z, 0.55f, 0.45f, 0.55f, trunkR * 0.9f, trunkG * 0.9f, trunkB * 0.8f, 5)
            }
            isTundra -> {
                // Layered scalloped pine with snow-dusted bough tips
                treeMb.addTaperedTrunk(0f, 0f, 0f, 0.38f, 0.12f, 5.2f, 6, 0f, 0f, trunkR, trunkG, trunkB)
                treeMb.addPineTier(0f, 1.8f, 0f, 2.45f, 2.4f, 8, 0.0f, fA.r, fA.g, fA.b)
                treeMb.addPineTier(0f, 3.1f, 0f, 1.95f, 2.2f, 8, 0.35f, fA.r * 1.05f, fA.g * 1.08f, fA.b * 1.08f)
                treeMb.addPineTier(0f, 4.3f, 0f, 1.42f, 1.9f, 8, 0.7f, 0.78f, 0.88f, 0.95f)
                treeMb.addPineTier(0f, 5.35f, 0f, 0.85f, 1.35f, 7, 1.05f, 0.90f, 0.95f, 0.99f)
            }
            isArid -> {
                // Saguaro cactus silhouette with curved twin arms
                treeMb.addTaperedTrunk(0f, 0f, 0f, 0.42f, 0.34f, 4.8f, 6, 0f, 0f, 0.24f, 0.52f, 0.24f)
                treeMb.addFoliagePuff(0f, 4.8f, 0f, 0.36f, 0.36f, 0.36f, 0.28f, 0.58f, 0.26f, 6)
                treeMb.addBox(0.72f, 2.7f, 0f, 0.9f, 0.44f, 0.44f, 0.24f, 0.50f, 0.24f)
                treeMb.addTaperedTrunk(1.02f, 2.7f, 0f, 0.26f, 0.22f, 1.6f, 5, 0f, 0f, 0.26f, 0.54f, 0.24f)
                treeMb.addBox(-0.66f, 2.15f, 0f, 0.82f, 0.42f, 0.42f, 0.24f, 0.50f, 0.24f)
                treeMb.addTaperedTrunk(-0.92f, 2.15f, 0f, 0.24f, 0.20f, 1.35f, 5, 0f, 0f, 0.26f, 0.54f, 0.24f)
            }
            else -> {
                // Rounded organic broadleaf tree (Highland, Jungle, Surabaya, Jakarta street trees)
                treeMb.addTaperedTrunk(0f, 0f, 0f, 0.46f, 0.22f, 3.6f, 6, 0.16f, -0.10f, trunkR, trunkG, trunkB)
                treeMb.addFoliagePuff(0.15f, 4.6f, -0.1f, 2.05f, 1.65f, 1.95f, fA.r, fA.g, fA.b, 7)
                treeMb.addFoliagePuff(-1.15f, 3.9f, 0.72f, 1.38f, 1.18f, 1.35f, fB.r, fB.g, fB.b, 6)
                treeMb.addFoliagePuff(1.22f, 4.0f, 0.65f, 1.32f, 1.15f, 1.28f, fA.r * 1.06f, fA.g * 1.08f, fA.b, 6)
                treeMb.addFoliagePuff(0.25f, 4.2f, -1.25f, 1.28f, 1.08f, 1.22f, fB.r * 0.94f, fB.g * 0.96f, fB.b * 0.94f, 6)
                treeMb.addFoliagePuff(0.10f, 5.55f, 0.05f, 1.25f, 1.05f, 1.20f, fB.r, fB.g, fB.b, 6)
            }
        }

        // Faceted multi-stone boulder cluster with deeply buried roots so slopes never show under-gaps
        val rockMb = MeshBuilder(768)
        val mA = biome.mountainA
        val mB = biome.mountainB
        rockMb.addFoliagePuff(0f, 0.35f, 0f, 1.85f, 1.55f, 1.55f, mA.r, mA.g, mA.b, 6)
        rockMb.addFoliagePuff(1.15f, 0.15f, 0.65f, 1.15f, 1.05f, 0.95f, mB.r * 1.05f, mB.g * 1.04f, mB.b * 1.02f, 5)
        rockMb.addFoliagePuff(-0.95f, 0.08f, -0.55f, 0.98f, 0.92f, 0.90f, mA.r * 0.88f, mA.g * 0.88f, mA.b * 0.90f, 5)

        // Bright emissive streetlight mast (alpha = 0f marks glowing luminaire housing)
        val pylonMb = MeshBuilder(512)
        pylonMb.addBox(0f, 3.35f, 0f, 0.28f, 6.7f, 0.28f, 0.30f, 0.34f, 0.40f)
        pylonMb.addBox(-0.95f, 6.62f, 0f, 1.95f, 0.22f, 0.32f, 0.26f, 0.30f, 0.36f)
        pylonMb.addBox(-1.35f, 6.42f, 0f, 1.35f, 0.26f, 0.60f, biome.pylonLamp.r, biome.pylonLamp.g, biome.pylonLamp.b, a = 0f)

        val standMb = MeshBuilder(1024)
        standMb.addBox(0f, -0.1f, 0f, 5.8f, 3.8f, 26f, 0.26f, 0.29f, 0.34f)
        standMb.addBox(-1.1f, 2.2f, 0f, 3.8f, 1.4f, 26f, 0.36f, 0.39f, 0.44f)
        standMb.addBox(-2.0f, 3.4f, 0f, 2.2f, 1.2f, 26f, biome.gantryAccent.r * 0.85f, biome.gantryAccent.g * 0.85f, biome.gantryAccent.b * 0.85f)
        standMb.addBox(-3.0f, 4.4f, 0f, 0.45f, 7.2f, 26.4f, 0.18f, 0.21f, 0.25f)
        standMb.addBox(-0.4f, 7.9f, 0f, 6.8f, 0.45f, 27.2f, 0.88f, 0.90f, 0.92f)
        standMb.addBox(2.95f, 7.9f, 0f, 0.28f, 0.58f, 27.2f, biome.gantryAccent.r, biome.gantryAccent.g, biome.gantryAccent.b, a = 0f)

        return TrackMeshBundle(
            mainChunks = mainChunks,
            roadChunks = roadChunks,
            buildingChunks = buildingChunks,
            terrainChunks = terrainChunks,
            groundMesh = GlMesh(groundMb.toFloatArray()),
            horizonRingMesh = GlMesh(ringMb.toFloatArray()),
            treeFallbackMesh = GlMesh(treeMb.toFloatArray()),
            rockFallbackMesh = GlMesh(rockMb.toFloatArray()),
            pylonFallbackMesh = GlMesh(pylonMb.toFloatArray()),
            grandstandFallbackMesh = GlMesh(standMb.toFloatArray()),
            propAnchors = propAnchors,
            lampPositions = lampPosList.toFloatArray(),
            recommendedFarClip = recommendedFarClip,
            isLargeLoop = isLargeLoop
        )
    }
}
