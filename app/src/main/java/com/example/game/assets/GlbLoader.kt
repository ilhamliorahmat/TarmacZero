package com.example.game.assets

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin static glTF 2.0 binary (.glb) loader.
 * Supports: TRIANGLES primitives, POSITION, NORMAL, TEXCOORD_0, COLOR_0,
 * node hierarchy transforms, PBR baseColorFactor / roughness / metallic, and
 * embedded PNG/JPEG baseColorTexture. Rejects Draco/KTX2 compression cleanly.
 */
object GlbLoader {

    const val GLB_MAGIC = 0x46546C67 // "glTF"
    const val CHUNK_JSON = 0x4E4F534A // "JSON"
    const val CHUNK_BIN = 0x004E4942  // "BIN\0"
    const val MAX_TRIANGLES = 25_000

    private const val COMP_BYTE = 5120
    private const val COMP_UBYTE = 5121
    private const val COMP_SHORT = 5122
    private const val COMP_USHORT = 5123
    private const val COMP_UINT = 5125
    private const val COMP_FLOAT = 5126

    fun parseFile(file: File): CpuMeshData = parseBytes(file.readBytes())

    fun parseBytes(bytes: ByteArray): CpuMeshData {
        require(bytes.size >= 20) { "Invalid GLB: file too small (${bytes.size} bytes)" }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = buf.int
        val version = buf.int
        val declaredLen = buf.int
        require(magic == GLB_MAGIC) { "Invalid GLB magic header" }
        require(version == 2) { "Unsupported glTF version: $version (expected 2)" }
        require(declaredLen <= bytes.size && declaredLen >= 20) { "Truncated GLB file" }

        var jsonText: String? = null
        var binSlice: ByteArray? = null

        var offset = 12
        while (offset + 8 <= declaredLen) {
            buf.position(offset)
            val chunkLen = buf.int
            val chunkType = buf.int
            val dataStart = offset + 8
            val dataEnd = dataStart + chunkLen
            require(chunkLen >= 0 && dataEnd <= declaredLen) { "Corrupt GLB chunk length" }
            when (chunkType) {
                CHUNK_JSON -> jsonText = String(bytes, dataStart, chunkLen, Charsets.UTF_8).trimEnd('\u0000', ' ')
                CHUNK_BIN -> binSlice = bytes.copyOfRange(dataStart, dataEnd)
            }
            offset = dataEnd
        }

        val jsonStr = jsonText ?: throw IllegalArgumentException("GLB missing JSON chunk")
        val root = JSONObject(jsonStr)

        // Reject unsupported compressed extensions explicitly
        val exts = root.optJSONArray("extensionsRequired")
        if (exts != null) {
            for (i in 0 until exts.length()) {
                val ext = exts.optString(i)
                if (ext.contains("draco", ignoreCase = true) || ext.contains("basisu", ignoreCase = true)) {
                    throw IllegalArgumentException("Unsupported GLB extension: $ext (export uncompressed)")
                }
            }
        }

        val bin = binSlice ?: ByteArray(0)
        val accessors = root.optJSONArray("accessors") ?: JSONArray()
        val bufferViews = root.optJSONArray("bufferViews") ?: JSONArray()
        val meshes = root.optJSONArray("meshes") ?: throw IllegalArgumentException("GLB contains no meshes")
        val materials = root.optJSONArray("materials")
        val textures = root.optJSONArray("textures")
        val images = root.optJSONArray("images")

        val out = ArrayList<Float>(4096)
        var embeddedTexBytes: ByteArray? = null
        var roughness = 0.55f
        var metallic = 0.08f
        var triCount = 0

        val nodes = root.optJSONArray("nodes")
        val meshTransforms = mutableMapOf<Int, FloatArray>()
        if (nodes != null) {
            val scenes = root.optJSONArray("scenes")
            val activeScene = root.optInt("scene", 0)
            val rootNodes = scenes?.optJSONObject(activeScene)?.optJSONArray("nodes")
            if (rootNodes != null) {
                val identity = identityMat4()
                for (i in 0 until rootNodes.length()) {
                    collectNodeTransforms(nodes, rootNodes.optInt(i), identity, meshTransforms)
                }
            }
        }

        for (mIdx in 0 until meshes.length()) {
            val meshObj = meshes.optJSONObject(mIdx) ?: continue
            val transform = meshTransforms[mIdx] ?: identityMat4()
            val prims = meshObj.optJSONArray("primitives") ?: continue
            for (pIdx in 0 until prims.length()) {
                val prim = prims.optJSONObject(pIdx) ?: continue
                val mode = prim.optInt("mode", 4)
                if (mode != 4) continue // TRIANGLES only
                val attrs = prim.optJSONObject("attributes") ?: continue
                val posAccIdx = attrs.optInt("POSITION", -1)
                if (posAccIdx < 0) continue

                val positions = readVec3Array(accessors, bufferViews, bin, posAccIdx) ?: continue
                val nrmAccIdx = attrs.optInt("NORMAL", -1)
                val normals = if (nrmAccIdx >= 0) readVec3Array(accessors, bufferViews, bin, nrmAccIdx) else null
                val uvAccIdx = attrs.optInt("TEXCOORD_0", -1)
                val uvs = if (uvAccIdx >= 0) readVec2Array(accessors, bufferViews, bin, uvAccIdx) else null
                val colAccIdx = attrs.optInt("COLOR_0", -1)
                val cols = if (colAccIdx >= 0) readColorArray(accessors, bufferViews, bin, colAccIdx) else null

                var baseR = 0.88f
                var baseG = 0.88f
                var baseB = 0.90f
                val matIdx = prim.optInt("material", -1)
                if (matIdx >= 0 && materials != null && matIdx < materials.length()) {
                    val mat = materials.optJSONObject(matIdx)
                    val pbr = mat?.optJSONObject("pbrMetallicRoughness")
                    if (pbr != null) {
                        val bcf = pbr.optJSONArray("baseColorFactor")
                        if (bcf != null && bcf.length() >= 3) {
                            baseR = bcf.optDouble(0, 1.0).toFloat().coerceIn(0f, 1f)
                            baseG = bcf.optDouble(1, 1.0).toFloat().coerceIn(0f, 1f)
                            baseB = bcf.optDouble(2, 1.0).toFloat().coerceIn(0f, 1f)
                        }
                        roughness = pbr.optDouble("roughnessFactor", roughness.toDouble()).toFloat().coerceIn(0.05f, 1f)
                        metallic = pbr.optDouble("metallicFactor", metallic.toDouble()).toFloat().coerceIn(0f, 1f)
                        if (embeddedTexBytes == null) {
                            val texInfo = pbr.optJSONObject("baseColorTexture")
                            if (texInfo != null && textures != null && images != null) {
                                val tIdx = texInfo.optInt("index", -1)
                                val srcIdx = textures.optJSONObject(tIdx)?.optInt("source", -1) ?: -1
                                embeddedTexBytes = readEmbeddedImage(images, bufferViews, bin, srcIdx)
                            }
                        }
                    }
                }

                val indicesAccIdx = prim.optInt("indices", -1)
                val indexList: IntArray = if (indicesAccIdx >= 0) {
                    readIndices(accessors, bufferViews, bin, indicesAccIdx) ?: IntArray(0)
                } else {
                    IntArray(positions.size / 3) { it }
                }

                val vertCount = positions.size / 3
                var i = 0
                while (i + 2 < indexList.size && triCount < MAX_TRIANGLES) {
                    val i0 = indexList[i]
                    val i1 = indexList[i + 1]
                    val i2 = indexList[i + 2]
                    i += 3
                    if (i0 !in 0 until vertCount || i1 !in 0 until vertCount || i2 !in 0 until vertCount) continue

                    val p0 = transformPoint(transform, positions, i0 * 3)
                    val p1 = transformPoint(transform, positions, i1 * 3)
                    val p2 = transformPoint(transform, positions, i2 * 3)
                    val flatN = MeshNormalizer.computeFaceNormal(
                        p0[0], p0[1], p0[2],
                        p1[0], p1[1], p1[2],
                        p2[0], p2[1], p2[2]
                    )

                    val corners = intArrayOf(i0, i1, i2)
                    val pts = arrayOf(p0, p1, p2)
                    for (c in 0..2) {
                        val vi = corners[c]
                        val p = pts[c]
                        val n = if (normals != null && vi * 3 + 2 < normals.size) {
                            transformNormal(transform, normals, vi * 3)
                        } else {
                            flatN
                        }
                        val u = if (uvs != null && vi * 2 + 1 < uvs.size) uvs[vi * 2] else 0f
                        val v = if (uvs != null && vi * 2 + 1 < uvs.size) uvs[vi * 2 + 1] else 0f
                        val cr: Float
                        val cg: Float
                        val cb: Float
                        if (cols != null && vi * 3 + 2 < cols.size) {
                            cr = cols[vi * 3] * baseR
                            cg = cols[vi * 3 + 1] * baseG
                            cb = cols[vi * 3 + 2] * baseB
                        } else {
                            cr = baseR
                            cg = baseG
                            cb = baseB
                        }
                        out.add(p[0]); out.add(p[1]); out.add(p[2])
                        out.add(n[0]); out.add(n[1]); out.add(n[2])
                        out.add(u); out.add(v)
                        out.add(cr); out.add(cg); out.add(cb); out.add(1f)
                    }
                    triCount++
                }
            }
        }

        val verts = FloatArray(out.size)
        for (i in out.indices) verts[i] = out[i]
        return CpuMeshData(
            vertices = verts,
            baseColorPngOrJpg = embeddedTexBytes,
            baseColorFactorR = 1f,
            baseColorFactorG = 1f,
            baseColorFactorB = 1f,
            roughness = roughness,
            metallic = metallic
        )
    }

    private fun readEmbeddedImage(
        images: JSONArray,
        bufferViews: JSONArray,
        bin: ByteArray,
        imageIdx: Int
    ): ByteArray? {
        if (imageIdx !in 0 until images.length()) return null
        val img = images.optJSONObject(imageIdx) ?: return null
        val bvIdx = img.optInt("bufferView", -1)
        if (bvIdx !in 0 until bufferViews.length()) return null
        val bv = bufferViews.optJSONObject(bvIdx) ?: return null
        val offset = bv.optInt("byteOffset", 0)
        val length = bv.optInt("byteLength", 0)
        if (offset < 0 || length <= 0 || length > 4_500_000 || offset + length > bin.size) return null
        return bin.copyOfRange(offset, offset + length)
    }

    private fun readVec3Array(accessors: JSONArray, bufferViews: JSONArray, bin: ByteArray, accIdx: Int): FloatArray? {
        val acc = accessors.optJSONObject(accIdx) ?: return null
        if (acc.optString("type") != "VEC3" || acc.optInt("componentType") != COMP_FLOAT) return null
        val count = acc.optInt("count", 0)
        val bv = bufferViews.optJSONObject(acc.optInt("bufferView", -1)) ?: return null
        val start = bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val stride = bv.optInt("byteStride", 12).let { if (it <= 0) 12 else it }
        if (start < 0 || start + (count - 1).coerceAtLeast(0) * stride + 12 > bin.size) return null
        val buf = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        val arr = FloatArray(count * 3)
        for (i in 0 until count) {
            val p = start + i * stride
            arr[i * 3] = buf.getFloat(p)
            arr[i * 3 + 1] = buf.getFloat(p + 4)
            arr[i * 3 + 2] = buf.getFloat(p + 8)
        }
        return arr
    }

    private fun readVec2Array(accessors: JSONArray, bufferViews: JSONArray, bin: ByteArray, accIdx: Int): FloatArray? {
        val acc = accessors.optJSONObject(accIdx) ?: return null
        if (acc.optString("type") != "VEC2" || acc.optInt("componentType") != COMP_FLOAT) return null
        val count = acc.optInt("count", 0)
        val bv = bufferViews.optJSONObject(acc.optInt("bufferView", -1)) ?: return null
        val start = bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val stride = bv.optInt("byteStride", 8).let { if (it <= 0) 8 else it }
        if (start < 0 || start + (count - 1).coerceAtLeast(0) * stride + 8 > bin.size) return null
        val buf = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        val arr = FloatArray(count * 2)
        for (i in 0 until count) {
            val p = start + i * stride
            arr[i * 2] = buf.getFloat(p)
            arr[i * 2 + 1] = buf.getFloat(p + 4)
        }
        return arr
    }

    private fun readColorArray(accessors: JSONArray, bufferViews: JSONArray, bin: ByteArray, accIdx: Int): FloatArray? {
        val acc = accessors.optJSONObject(accIdx) ?: return null
        val type = acc.optString("type")
        if (type != "VEC3" && type != "VEC4") return null
        val comps = if (type == "VEC4") 4 else 3
        val compType = acc.optInt("componentType")
        val compBytes = when (compType) {
            COMP_FLOAT -> 4
            COMP_USHORT -> 2
            COMP_UBYTE -> 1
            else -> return null
        }
        val count = acc.optInt("count", 0)
        val bv = bufferViews.optJSONObject(acc.optInt("bufferView", -1)) ?: return null
        val start = bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val stride = bv.optInt("byteStride", comps * compBytes).let { if (it <= 0) comps * compBytes else it }
        if (start < 0 || start + (count - 1).coerceAtLeast(0) * stride + comps * compBytes > bin.size) return null
        val buf = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        val arr = FloatArray(count * 3)
        for (i in 0 until count) {
            val p = start + i * stride
            for (c in 0..2) {
                arr[i * 3 + c] = when (compType) {
                    COMP_FLOAT -> buf.getFloat(p + c * 4).coerceIn(0f, 1f)
                    COMP_USHORT -> (buf.getShort(p + c * 2).toInt() and 0xFFFF) / 65535f
                    else -> (buf.get(p + c).toInt() and 0xFF) / 255f
                }
            }
        }
        return arr
    }

    private fun readIndices(accessors: JSONArray, bufferViews: JSONArray, bin: ByteArray, accIdx: Int): IntArray? {
        val acc = accessors.optJSONObject(accIdx) ?: return null
        if (acc.optString("type") != "SCALAR") return null
        val count = acc.optInt("count", 0)
        val compType = acc.optInt("componentType")
        val elemSize = when (compType) {
            COMP_UBYTE, COMP_BYTE -> 1
            COMP_USHORT, COMP_SHORT -> 2
            COMP_UINT -> 4
            else -> return null
        }
        val bv = bufferViews.optJSONObject(acc.optInt("bufferView", -1)) ?: return null
        val start = bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        val stride = bv.optInt("byteStride", elemSize).let { if (it <= 0) elemSize else it }
        if (start < 0 || start + (count - 1).coerceAtLeast(0) * stride + elemSize > bin.size) return null
        val buf = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
        val arr = IntArray(count)
        for (i in 0 until count) {
            val p = start + i * stride
            arr[i] = when (elemSize) {
                1 -> buf.get(p).toInt() and 0xFF
                2 -> buf.getShort(p).toInt() and 0xFFFF
                else -> buf.getInt(p)
            }
        }
        return arr
    }

    private fun collectNodeTransforms(
        nodes: JSONArray,
        nodeIdx: Int,
        parentMat: FloatArray,
        out: MutableMap<Int, FloatArray>
    ) {
        if (nodeIdx !in 0 until nodes.length()) return
        val node = nodes.optJSONObject(nodeIdx) ?: return
        val local = nodeLocalMatrix(node)
        val world = mulMat4(parentMat, local)
        val meshIdx = node.optInt("mesh", -1)
        if (meshIdx >= 0 && !out.containsKey(meshIdx)) {
            out[meshIdx] = world
        }
        val children = node.optJSONArray("children") ?: return
        for (i in 0 until children.length()) {
            collectNodeTransforms(nodes, children.optInt(i), world, out)
        }
    }

    private fun nodeLocalMatrix(node: JSONObject): FloatArray {
        val m = node.optJSONArray("matrix")
        if (m != null && m.length() == 16) {
            return FloatArray(16) { m.optDouble(it, 0.0).toFloat() }
        }
        val trs = identityMat4()
        val s = node.optJSONArray("scale")
        val sx = s?.optDouble(0, 1.0)?.toFloat() ?: 1f
        val sy = s?.optDouble(1, 1.0)?.toFloat() ?: 1f
        val sz = s?.optDouble(2, 1.0)?.toFloat() ?: 1f

        val q = node.optJSONArray("rotation")
        if (q != null && q.length() == 4) {
            val x = q.optDouble(0, 0.0).toFloat()
            val y = q.optDouble(1, 0.0).toFloat()
            val z = q.optDouble(2, 0.0).toFloat()
            val w = q.optDouble(3, 1.0).toFloat()
            trs[0] = (1f - 2f * (y * y + z * z)) * sx
            trs[1] = (2f * (x * y + z * w)) * sx
            trs[2] = (2f * (x * z - y * w)) * sx
            trs[4] = (2f * (x * y - z * w)) * sy
            trs[5] = (1f - 2f * (x * x + z * z)) * sy
            trs[6] = (2f * (y * z + x * w)) * sy
            trs[8] = (2f * (x * z + y * w)) * sz
            trs[9] = (2f * (y * z - x * w)) * sz
            trs[10] = (1f - 2f * (x * x + y * y)) * sz
        } else {
            trs[0] = sx; trs[5] = sy; trs[10] = sz
        }
        val t = node.optJSONArray("translation")
        if (t != null && t.length() >= 3) {
            trs[12] = t.optDouble(0, 0.0).toFloat()
            trs[13] = t.optDouble(1, 0.0).toFloat()
            trs[14] = t.optDouble(2, 0.0).toFloat()
        }
        return trs
    }

    private fun identityMat4(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f
    )

    private fun mulMat4(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(16)
        for (col in 0..3) {
            for (row in 0..3) {
                r[col * 4 + row] =
                    a[row] * b[col * 4] +
                    a[4 + row] * b[col * 4 + 1] +
                    a[8 + row] * b[col * 4 + 2] +
                    a[12 + row] * b[col * 4 + 3]
            }
        }
        return r
    }

    private fun transformPoint(m: FloatArray, src: FloatArray, off: Int): FloatArray {
        val x = src[off]; val y = src[off + 1]; val z = src[off + 2]
        return floatArrayOf(
            m[0] * x + m[4] * y + m[8] * z + m[12],
            m[1] * x + m[5] * y + m[9] * z + m[13],
            m[2] * x + m[6] * y + m[10] * z + m[14]
        )
    }

    private fun transformNormal(m: FloatArray, src: FloatArray, off: Int): FloatArray {
        val x = src[off]; val y = src[off + 1]; val z = src[off + 2]
        val nx = m[0] * x + m[4] * y + m[8] * z
        val ny = m[1] * x + m[5] * y + m[9] * z
        val nz = m[2] * x + m[6] * y + m[10] * z
        val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
        return if (len > 1e-5f) floatArrayOf(nx / len, ny / len, nz / len) else floatArrayOf(0f, 1f, 0f)
    }
}
