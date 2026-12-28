package com.example.game.assets

import java.io.File

/**
 * Lightweight pure-Kotlin Wavefront .obj + basic .mtl loader.
 * Emits 12-float interleaved vertices: pos(3), normal(3), uv(2), color(4).
 */
object ObjLoader {

    const val MAX_TRIANGLES = 20_000

    private data class MtlColor(
        val r: Float = 0.85f,
        val g: Float = 0.85f,
        val b: Float = 0.85f,
        val textureName: String? = null
    )

    fun parseFile(objFile: File): CpuMeshData {
        val text = objFile.readText(Charsets.UTF_8)
        val baseDir = objFile.parentFile
        return parse(
            objText = text,
            mtlLookup = { mtlFileName ->
                if (baseDir == null) null
                else {
                    val safeName = mtlFileName.substringAfterLast('/').substringAfterLast('\\')
                    val f = File(baseDir, safeName)
                    if (f.isFile && f.length() < 512_000L) f.readText(Charsets.UTF_8) else null
                }
            },
            textureLookup = { texName ->
                if (baseDir == null) null
                else {
                    val safeName = texName.substringAfterLast('/').substringAfterLast('\\')
                    val f = File(baseDir, safeName)
                    if (f.isFile && f.length() in 1..4_500_000L) f.readBytes() else null
                }
            }
        )
    }

    fun parse(
        objText: String,
        mtlLookup: (String) -> String? = { null },
        textureLookup: (String) -> ByteArray? = { null }
    ): CpuMeshData {
        val positions = ArrayList<FloatArray>(256)
        val uvs = ArrayList<FloatArray>(256)
        val normals = ArrayList<FloatArray>(256)
        val out = ArrayList<Float>(4096)

        val materials = mutableMapOf<String, MtlColor>()
        var activeColor = MtlColor(0.86f, 0.86f, 0.88f)
        var firstTextureBytes: ByteArray? = null
        var triCount = 0

        objText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith('#')) return@forEach
            val parts = line.split(WHITESPACE_REGEX)
            if (parts.isEmpty()) return@forEach

            when (parts[0]) {
                "mtllib" -> {
                    if (parts.size >= 2) {
                        val mtlText = mtlLookup(line.substringAfter(' ').trim())
                        if (mtlText != null) {
                            parseMtl(mtlText, materials)
                        }
                    }
                }
                "usemtl" -> {
                    if (parts.size >= 2) {
                        activeColor = materials[parts[1]] ?: activeColor
                        if (firstTextureBytes == null && activeColor.textureName != null) {
                            firstTextureBytes = textureLookup(activeColor.textureName!!)
                        }
                    }
                }
                "v" -> {
                    if (parts.size >= 4) {
                        positions.add(
                            floatArrayOf(
                                parts[1].toFloatOrNull() ?: 0f,
                                parts[2].toFloatOrNull() ?: 0f,
                                parts[3].toFloatOrNull() ?: 0f
                            )
                        )
                    }
                }
                "vt" -> {
                    if (parts.size >= 3) {
                        uvs.add(
                            floatArrayOf(
                                parts[1].toFloatOrNull() ?: 0f,
                                1f - (parts[2].toFloatOrNull() ?: 0f)
                            )
                        )
                    }
                }
                "vn" -> {
                    if (parts.size >= 4) {
                        normals.add(
                            floatArrayOf(
                                parts[1].toFloatOrNull() ?: 0f,
                                parts[2].toFloatOrNull() ?: 1f,
                                parts[3].toFloatOrNull() ?: 0f
                            )
                        )
                    }
                }
                "f" -> {
                    if (parts.size < 4) return@forEach
                    val verts = parts.drop(1).map { parseFaceVertex(it, positions.size, uvs.size, normals.size) }
                    for (i in 1 until verts.size - 1) {
                        if (triCount >= MAX_TRIANGLES) break
                        val a = verts[0]
                        val b = verts[i]
                        val c = verts[i + 1]
                        val pa = positions.getOrNull(a.posIdx) ?: continue
                        val pb = positions.getOrNull(b.posIdx) ?: continue
                        val pc = positions.getOrNull(c.posIdx) ?: continue
                        val fallbackNormal = MeshNormalizer.computeFaceNormal(
                            pa[0], pa[1], pa[2],
                            pb[0], pb[1], pb[2],
                            pc[0], pc[1], pc[2]
                        )
                        emitVertex(out, pa, normals.getOrNull(a.nrmIdx) ?: fallbackNormal, uvs.getOrNull(a.uvIdx), activeColor)
                        emitVertex(out, pb, normals.getOrNull(b.nrmIdx) ?: fallbackNormal, uvs.getOrNull(b.uvIdx), activeColor)
                        emitVertex(out, pc, normals.getOrNull(c.nrmIdx) ?: fallbackNormal, uvs.getOrNull(c.uvIdx), activeColor)
                        triCount++
                    }
                }
            }
        }

        val floatArray = FloatArray(out.size)
        for (i in out.indices) floatArray[i] = out[i]
        return CpuMeshData(
            vertices = floatArray,
            baseColorPngOrJpg = firstTextureBytes,
            baseColorFactorR = 1f,
            baseColorFactorG = 1f,
            baseColorFactorB = 1f,
            roughness = 0.52f,
            metallic = 0.08f
        )
    }

    private fun parseMtl(mtlText: String, outMap: MutableMap<String, MtlColor>) {
        var currentName: String? = null
        var r = 0.86f
        var g = 0.86f
        var b = 0.88f
        var tex: String? = null

        fun flush() {
            currentName?.let { outMap[it] = MtlColor(r, g, b, tex) }
        }

        mtlText.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith('#')) return@forEach
            val parts = line.split(WHITESPACE_REGEX)
            when (parts[0]) {
                "newmtl" -> {
                    flush()
                    currentName = parts.getOrNull(1)
                    r = 0.86f
                    g = 0.86f
                    b = 0.88f
                    tex = null
                }
                "Kd" -> if (parts.size >= 4) {
                    r = (parts[1].toFloatOrNull() ?: 0.86f).coerceIn(0f, 1f)
                    g = (parts[2].toFloatOrNull() ?: 0.86f).coerceIn(0f, 1f)
                    b = (parts[3].toFloatOrNull() ?: 0.86f).coerceIn(0f, 1f)
                }
                "map_Kd" -> if (parts.size >= 2) {
                    tex = parts.last()
                }
            }
        }
        flush()
    }

    private data class FaceVert(val posIdx: Int, val uvIdx: Int, val nrmIdx: Int)

    private fun parseFaceVertex(token: String, posCount: Int, uvCount: Int, nrmCount: Int): FaceVert {
        val segs = token.split('/')
        fun resolve(raw: String?, size: Int): Int {
            val v = raw?.toIntOrNull() ?: return -1
            return if (v > 0) v - 1 else if (v < 0) size + v else -1
        }
        return FaceVert(
            posIdx = resolve(segs.getOrNull(0), posCount),
            uvIdx = resolve(segs.getOrNull(1), uvCount),
            nrmIdx = resolve(segs.getOrNull(2), nrmCount)
        )
    }

    private fun emitVertex(
        out: ArrayList<Float>,
        pos: FloatArray,
        nrm: FloatArray,
        uv: FloatArray?,
        col: MtlColor
    ) {
        out.add(pos[0])
        out.add(pos[1])
        out.add(pos[2])
        out.add(nrm[0])
        out.add(nrm[1])
        out.add(nrm[2])
        out.add(uv?.get(0) ?: 0f)
        out.add(uv?.get(1) ?: 0f)
        out.add(col.r)
        out.add(col.g)
        out.add(col.b)
        out.add(1f)
    }

    private val WHITESPACE_REGEX = Regex("\\s+")
}
