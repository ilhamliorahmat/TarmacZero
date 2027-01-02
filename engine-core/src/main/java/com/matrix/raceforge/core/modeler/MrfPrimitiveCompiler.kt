package com.matrix.raceforge.core.modeler

import com.matrix.raceforge.core.codec.MrfBinaryCodec
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfMaterial
import com.matrix.raceforge.core.model.MrfMesh
import com.matrix.raceforge.core.model.MrfSocket
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin deterministic compiler turning editable MrfSceneDocument part trees
 * into watertight, PBR-shaded MrfAsset binaries compatible with .mrf v1.
 */
object MrfPrimitiveCompiler {

    fun compileToAsset(
        doc: MrfSceneDocument,
        selectedPartId: String? = null,
        highlightSelected: Boolean = false
    ): MrfAsset {
        val meshes = ArrayList<MrfMesh>()
        val materials = ArrayList<MrfMaterial>()

        doc.parts.forEach { part ->
            if (!part.visible) return@forEach
            val baseMesh = buildPrimitive(part.primitive)
            val matIndex = materials.size
            val isHighlighted = highlightSelected && selectedPartId != null && part.id == selectedPartId
            val emissive = if (isHighlighted) (part.material.emissiveStrength + 0.55f).coerceAtMost(2.5f) else part.material.emissiveStrength
            materials.add(
                MrfMaterial(
                    name = part.name,
                    baseColorArgb = part.material.colorArgb,
                    roughness = part.material.roughness.coerceIn(0.08f, 0.98f),
                    metallic = part.material.metallic.coerceIn(0f, 1f),
                    emissiveStrength = emissive
                )
            )
            val color = argbToRgb(part.material.colorArgb)
            val mainMesh = transformMesh(
                src = baseMesh,
                name = part.name,
                transform = part.transform,
                colorRgb = color,
                materialIndex = matIndex,
                mirrorX = false
            )
            meshes.add(mainMesh)

            if (part.mirrorX) {
                meshes.add(
                    transformMesh(
                        src = baseMesh,
                        name = "${part.name}_mirrorX",
                        transform = part.transform,
                        colorRgb = color,
                        materialIndex = matIndex,
                        mirrorX = true
                    )
                )
            }
        }

        val sockets = doc.sockets.map { s ->
            MrfSocket(
                kind = s.kind,
                label = s.label,
                position = s.position,
                yawDeg = s.yawDeg,
                radius = s.radius
            )
        }

        return MrfAsset(
            id = doc.id,
            name = doc.name,
            kind = doc.kind,
            author = doc.author,
            version = MrfBinaryCodec.FORMAT_VERSION,
            meshes = meshes,
            materials = materials,
            sockets = sockets,
            tags = listOf("kitbash", "schema_v${doc.schemaVersion}")
        )
    }

    private data class RawPrim(
        val positions: FloatArray,
        val normals: FloatArray,
        val uvs: FloatArray,
        val indices: IntArray
    )

    private class PrimBuilder {
        private val pos = ArrayList<Float>()
        private val nrm = ArrayList<Float>()
        private val uv = ArrayList<Float>()
        private val idx = ArrayList<Int>()

        fun addVert(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float): Int {
            val id = pos.size / 3
            val l = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
            pos.add(x); pos.add(y); pos.add(z)
            nrm.add(nx / l); nrm.add(ny / l); nrm.add(nz / l)
            uv.add(u); uv.add(v)
            return id
        }

        fun addTri(a: Int, b: Int, c: Int) {
            idx.add(a); idx.add(b); idx.add(c)
        }

        fun addQuad(
            ax: Float, ay: Float, az: Float,
            bx: Float, by: Float, bz: Float,
            cx: Float, cy: Float, cz: Float,
            dx: Float, dy: Float, dz: Float,
            nx: Float, ny: Float, nz: Float
        ) {
            val i0 = addVert(ax, ay, az, nx, ny, nz, 0f, 0f)
            val i1 = addVert(bx, by, bz, nx, ny, nz, 1f, 0f)
            val i2 = addVert(cx, cy, cz, nx, ny, nz, 1f, 1f)
            val i3 = addVert(dx, dy, dz, nx, ny, nz, 0f, 1f)
            addTri(i0, i1, i2)
            addTri(i0, i2, i3)
        }

        fun addFlatTri(
            ax: Float, ay: Float, az: Float,
            bx: Float, by: Float, bz: Float,
            cx: Float, cy: Float, cz: Float
        ) {
            val ux = bx - ax; val uy = by - ay; val uz = bz - az
            val vx = cx - ax; val vy = cy - ay; val vz = cz - az
            val nx = uy * vz - uz * vy
            val ny = uz * vx - ux * vz
            val nz = ux * vy - uy * vx
            val i0 = addVert(ax, ay, az, nx, ny, nz, 0f, 0f)
            val i1 = addVert(bx, by, bz, nx, ny, nz, 1f, 0f)
            val i2 = addVert(cx, cy, cz, nx, ny, nz, 0.5f, 1f)
            addTri(i0, i1, i2)
        }

        fun build() = RawPrim(pos.toFloatArray(), nrm.toFloatArray(), uv.toFloatArray(), idx.toIntArray())
    }

    private fun buildPrimitive(kind: MrfPrimitiveKind): RawPrim = when (kind) {
        MrfPrimitiveKind.BOX -> buildBox()
        MrfPrimitiveKind.CYLINDER -> buildCylinder(segments = 20)
        MrfPrimitiveKind.CONE -> buildCone(segments = 20)
        MrfPrimitiveKind.WEDGE -> buildWedge()
        MrfPrimitiveKind.SPHERE -> buildSphere(stacks = 12, slices = 20)
        MrfPrimitiveKind.TORUS -> buildTorus(majorSegs = 22, minorSegs = 12, majorR = 0.36f, minorR = 0.14f)
        MrfPrimitiveKind.RAMP -> buildRamp()
    }

    private fun buildBox(): RawPrim {
        val b = PrimBuilder()
        val h = 0.5f
        b.addQuad(-h, -h, h, h, -h, h, h, h, h, -h, h, h, 0f, 0f, 1f)
        b.addQuad(h, -h, -h, -h, -h, -h, -h, h, -h, h, h, -h, 0f, 0f, -1f)
        b.addQuad(h, -h, h, h, -h, -h, h, h, -h, h, h, h, 1f, 0f, 0f)
        b.addQuad(-h, -h, -h, -h, -h, h, -h, h, h, -h, h, -h, -1f, 0f, 0f)
        b.addQuad(-h, h, h, h, h, h, h, h, -h, -h, h, -h, 0f, 1f, 0f)
        b.addQuad(-h, -h, -h, h, -h, -h, h, -h, h, -h, -h, h, 0f, -1f, 0f)
        return b.build()
    }

    private fun buildCylinder(segments: Int): RawPrim {
        val b = PrimBuilder()
        val r = 0.5f
        val h = 0.5f
        for (i in 0 until segments) {
            val a0 = (i * 2.0 * PI) / segments
            val a1 = ((i + 1) * 2.0 * PI) / segments
            val c0 = cos(a0).toFloat(); val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat(); val s1 = sin(a1).toFloat()
            val i0 = b.addVert(c0 * r, -h, s0 * r, c0, 0f, s0, i.toFloat() / segments, 0f)
            val i1 = b.addVert(c1 * r, -h, s1 * r, c1, 0f, s1, (i + 1).toFloat() / segments, 0f)
            val i2 = b.addVert(c1 * r, h, s1 * r, c1, 0f, s1, (i + 1).toFloat() / segments, 1f)
            val i3 = b.addVert(c0 * r, h, s0 * r, c0, 0f, s0, i.toFloat() / segments, 1f)
            b.addTri(i0, i2, i1)
            b.addTri(i0, i3, i2)

            val tc = b.addVert(0f, h, 0f, 0f, 1f, 0f, 0.5f, 0.5f)
            val t0 = b.addVert(c0 * r, h, s0 * r, 0f, 1f, 0f, c0 * 0.5f + 0.5f, s0 * 0.5f + 0.5f)
            val t1 = b.addVert(c1 * r, h, s1 * r, 0f, 1f, 0f, c1 * 0.5f + 0.5f, s1 * 0.5f + 0.5f)
            b.addTri(tc, t1, t0)

            val bc = b.addVert(0f, -h, 0f, 0f, -1f, 0f, 0.5f, 0.5f)
            val b0 = b.addVert(c0 * r, -h, s0 * r, 0f, -1f, 0f, c0 * 0.5f + 0.5f, s0 * 0.5f + 0.5f)
            val b1 = b.addVert(c1 * r, -h, s1 * r, 0f, -1f, 0f, c1 * 0.5f + 0.5f, s1 * 0.5f + 0.5f)
            b.addTri(bc, b0, b1)
        }
        return b.build()
    }

    private fun buildCone(segments: Int): RawPrim {
        val b = PrimBuilder()
        val r = 0.5f
        val h = 0.5f
        for (i in 0 until segments) {
            val a0 = (i * 2.0 * PI) / segments
            val a1 = ((i + 1) * 2.0 * PI) / segments
            val c0 = cos(a0).toFloat(); val s0 = sin(a0).toFloat()
            val c1 = cos(a1).toFloat(); val s1 = sin(a1).toFloat()
            b.addFlatTri(c0 * r, -h, s0 * r, 0f, h, 0f, c1 * r, -h, s1 * r)

            val bc = b.addVert(0f, -h, 0f, 0f, -1f, 0f, 0.5f, 0.5f)
            val b0 = b.addVert(c0 * r, -h, s0 * r, 0f, -1f, 0f, c0 * 0.5f + 0.5f, s0 * 0.5f + 0.5f)
            val b1 = b.addVert(c1 * r, -h, s1 * r, 0f, -1f, 0f, c1 * 0.5f + 0.5f, s1 * 0.5f + 0.5f)
            b.addTri(bc, b0, b1)
        }
        return b.build()
    }

    private fun buildWedge(): RawPrim {
        // Tapered cabin / nose profile centered at origin (-0.5..0.5)
        val b = PrimBuilder()
        val h = 0.5f
        val topF = 0.12f
        val topB = -0.44f
        val topW = 0.42f
        // Bottom
        b.addQuad(-h, -h, -h, h, -h, -h, h, -h, h, -h, -h, h, 0f, -1f, 0f)
        // Top
        b.addQuad(-topW, h, topF, topW, h, topF, topW, h, topB, -topW, h, topB, 0f, 1f, 0f)
        // Sloped windshield front
        b.addQuad(-h, -h, h, h, -h, h, topW, h, topF, -topW, h, topF, 0f, 0.4f, 0.9f)
        // Rear slope
        b.addQuad(h, -h, -h, -h, -h, -h, -topW, h, topB, topW, h, topB, 0f, 0.25f, -0.95f)
        // Right side
        b.addQuad(h, -h, h, h, -h, -h, topW, h, topB, topW, h, topF, 0.96f, 0.22f, 0f)
        // Left side
        b.addQuad(-h, -h, -h, -h, -h, h, -topW, h, topF, -topW, h, topB, -0.96f, 0.22f, 0f)
        return b.build()
    }

    private fun buildRamp(): RawPrim {
        val b = PrimBuilder()
        val h = 0.5f
        // Bottom
        b.addQuad(-h, -h, -h, h, -h, -h, h, -h, h, -h, -h, h, 0f, -1f, 0f)
        // Back vertical wall
        b.addQuad(h, -h, -h, -h, -h, -h, -h, h, -h, h, h, -h, 0f, 0f, -1f)
        // Sloped deck (+Z low -> -Z high)
        b.addQuad(-h, -h, h, h, -h, h, h, h, -h, -h, h, -h, 0f, 0.707f, 0.707f)
        // Side triangles
        b.addFlatTri(h, -h, h, h, -h, -h, h, h, -h)
        b.addFlatTri(-h, -h, -h, -h, -h, h, -h, h, -h)
        return b.build()
    }

    private fun buildSphere(stacks: Int, slices: Int): RawPrim {
        val b = PrimBuilder()
        val r = 0.5f
        for (st in 0 until stacks) {
            val phi0 = (st * PI) / stacks
            val phi1 = ((st + 1) * PI) / stacks
            val y0 = (cos(phi0) * r).toFloat()
            val y1 = (cos(phi1) * r).toFloat()
            val r0 = sin(phi0).toFloat()
            val r1 = sin(phi1).toFloat()
            for (sl in 0 until slices) {
                val th0 = (sl * 2.0 * PI) / slices
                val th1 = ((sl + 1) * 2.0 * PI) / slices
                val c0 = cos(th0).toFloat(); val s0 = sin(th0).toFloat()
                val c1 = cos(th1).toFloat(); val s1 = sin(th1).toFloat()
                val u0 = sl.toFloat() / slices
                val u1 = (sl + 1).toFloat() / slices
                val v0 = st.toFloat() / stacks
                val v1 = (st + 1).toFloat() / stacks
                val i0 = b.addVert(r0 * c0 * r, y0, r0 * s0 * r, r0 * c0, cos(phi0).toFloat(), r0 * s0, u0, v0)
                val i1 = b.addVert(r1 * c0 * r, y1, r1 * s0 * r, r1 * c0, cos(phi1).toFloat(), r1 * s0, u0, v1)
                val i2 = b.addVert(r1 * c1 * r, y1, r1 * s1 * r, r1 * c1, cos(phi1).toFloat(), r1 * s1, u1, v1)
                val i3 = b.addVert(r0 * c1 * r, y0, r0 * s1 * r, r0 * c1, cos(phi0).toFloat(), r0 * s1, u1, v0)
                if (st > 0) b.addTri(i0, i1, i2)
                if (st < stacks - 1) b.addTri(i0, i2, i3)
            }
        }
        return b.build()
    }

    private fun buildTorus(majorSegs: Int, minorSegs: Int, majorR: Float, minorR: Float): RawPrim {
        val b = PrimBuilder()
        for (i in 0 until majorSegs) {
            val u0 = (i * 2.0 * PI) / majorSegs
            val u1 = ((i + 1) * 2.0 * PI) / majorSegs
            val cu0 = cos(u0).toFloat(); val su0 = sin(u0).toFloat()
            val cu1 = cos(u1).toFloat(); val su1 = sin(u1).toFloat()
            for (j in 0 until minorSegs) {
                val v0 = (j * 2.0 * PI) / minorSegs
                val v1 = ((j + 1) * 2.0 * PI) / minorSegs
                val cv0 = cos(v0).toFloat(); val sv0 = sin(v0).toFloat()
                val cv1 = cos(v1).toFloat(); val sv1 = sin(v1).toFloat()
                val i0 = b.addVert((majorR + minorR * cv0) * cu0, minorR * sv0, (majorR + minorR * cv0) * su0, cv0 * cu0, sv0, cv0 * su0, i.toFloat() / majorSegs, j.toFloat() / minorSegs)
                val i1 = b.addVert((majorR + minorR * cv0) * cu1, minorR * sv0, (majorR + minorR * cv0) * su1, cv0 * cu1, sv0, cv0 * su1, (i + 1).toFloat() / majorSegs, j.toFloat() / minorSegs)
                val i2 = b.addVert((majorR + minorR * cv1) * cu1, minorR * sv1, (majorR + minorR * cv1) * su1, cv1 * cu1, sv1, cv1 * su1, (i + 1).toFloat() / majorSegs, (j + 1).toFloat() / minorSegs)
                val i3 = b.addVert((majorR + minorR * cv1) * cu0, minorR * sv1, (majorR + minorR * cv1) * su0, cv1 * cu0, sv1, cv1 * su0, i.toFloat() / majorSegs, (j + 1).toFloat() / minorSegs)
                b.addTri(i0, i2, i1)
                b.addTri(i0, i3, i2)
            }
        }
        return b.build()
    }

    private fun transformMesh(
        src: RawPrim,
        name: String,
        transform: MrfPartTransform,
        colorRgb: FloatArray,
        materialIndex: Int,
        mirrorX: Boolean
    ): MrfMesh {
        val sx = transform.scaleX.coerceAtLeast(0.02f)
        val sy = transform.scaleY.coerceAtLeast(0.02f)
        val sz = transform.scaleZ.coerceAtLeast(0.02f)
        val rx = Math.toRadians(transform.rotXDeg.toDouble())
        val ry = Math.toRadians(transform.rotYDeg.toDouble())
        val rz = Math.toRadians(transform.rotZDeg.toDouble())
        val cx = cos(rx).toFloat(); val snx = sin(rx).toFloat()
        val cy = cos(ry).toFloat(); val sny = sin(ry).toFloat()
        val cz = cos(rz).toFloat(); val snz = sin(rz).toFloat()

        fun rotX(x: Float, y: Float, z: Float) = floatArrayOf(x, y * cx - z * snx, y * snx + z * cx)
        fun rotY(x: Float, y: Float, z: Float) = floatArrayOf(x * cy + z * sny, y, -x * sny + z * cy)
        fun rotZ(x: Float, y: Float, z: Float) = floatArrayOf(x * cz - y * snz, x * snz + y * cz, z)

        val vCount = src.positions.size / 3
        val outPos = FloatArray(vCount * 3)
        val outNrm = FloatArray(vCount * 3)
        val outCol = FloatArray(vCount * 3)
        val outIdx = src.indices.copyOf()

        for (i in 0 until vCount) {
            var px = src.positions[i * 3] * sx
            var py = src.positions[i * 3 + 1] * sy
            var pz = src.positions[i * 3 + 2] * sz
            val rzP = rotZ(px, py, pz)
            val rxP = rotX(rzP[0], rzP[1], rzP[2])
            val ryP = rotY(rxP[0], rxP[1], rxP[2])
            px = ryP[0] + transform.posX
            py = ryP[1] + transform.posY
            pz = ryP[2] + transform.posZ

            var nx = src.normals[i * 3] / sx
            var ny = src.normals[i * 3 + 1] / sy
            var nz = src.normals[i * 3 + 2] / sz
            val rzN = rotZ(nx, ny, nz)
            val rxN = rotX(rzN[0], rzN[1], rzN[2])
            val ryN = rotY(rxN[0], rxN[1], rxN[2])
            nx = ryN[0]; ny = ryN[1]; nz = ryN[2]

            if (mirrorX) {
                px = -px
                nx = -nx
            }
            val nLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
            outPos[i * 3] = px
            outPos[i * 3 + 1] = py
            outPos[i * 3 + 2] = pz
            outNrm[i * 3] = nx / nLen
            outNrm[i * 3 + 1] = ny / nLen
            outNrm[i * 3 + 2] = nz / nLen
            outCol[i * 3] = colorRgb[0]
            outCol[i * 3 + 1] = colorRgb[1]
            outCol[i * 3 + 2] = colorRgb[2]
        }

        if (mirrorX) {
            var t = 0
            while (t + 2 < outIdx.size) {
                val tmp = outIdx[t + 1]
                outIdx[t + 1] = outIdx[t + 2]
                outIdx[t + 2] = tmp
                t += 3
            }
        }

        return MrfMesh(
            name = name,
            positions = outPos,
            normals = outNrm,
            uvs = src.uvs.copyOf(),
            colors = outCol,
            indices = outIdx,
            materialIndex = materialIndex
        )
    }

    private fun argbToRgb(argb: Int): FloatArray = floatArrayOf(
        ((argb ushr 16) and 0xFF) / 255f,
        ((argb ushr 8) and 0xFF) / 255f,
        (argb and 0xFF) / 255f
    )
}
