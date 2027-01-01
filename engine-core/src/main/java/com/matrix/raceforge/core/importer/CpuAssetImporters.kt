package com.matrix.raceforge.core.importer

import com.matrix.raceforge.core.analyzer.CpuMeshAnalyzer
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.model.MrfMaterial
import com.matrix.raceforge.core.model.MrfMesh
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

class CpuImportException(message: String) : IllegalArgumentException(message)

/**
 * Deterministic pure-Kotlin CPU importers for third-party 3D formats.
 * Zero AI, zero native NDK dependencies, hard caps against oversized/malformed assets.
 */
object CpuAssetImporters {

    const val MAX_IMPORT_BYTES = 64 * 1024 * 1024
    const val MAX_IMPORT_TRIANGLES = 500_000

    fun importByExtension(
        filename: String,
        bytes: ByteArray,
        kind: MrfAssetKind,
        mtlText: String? = null
    ): MrfAsset {
        if (bytes.isEmpty()) throw CpuImportException("Selected file is empty.")
        if (bytes.size > MAX_IMPORT_BYTES) {
            throw CpuImportException("File exceeds ${MAX_IMPORT_BYTES / (1024 * 1024)} MB CPU import cap.")
        }
        val lower = filename.lowercase(Locale.US)
        val baseName = filename.substringAfterLast('/').substringAfterLast('\\')
            .substringBeforeLast('.').ifBlank { "imported_asset" }
        val safeId = baseName.lowercase(Locale.US).replace(Regex("[^a-z0-9_]"), "_").take(36)

        return when {
            lower.endsWith(".obj") -> ObjImporter.parse(safeId, baseName, bytes.toString(Charsets.UTF_8), mtlText, kind)
            lower.endsWith(".stl") -> StlImporter.parse(safeId, baseName, bytes, kind)
            lower.endsWith(".glb") -> GltfImporter.parseGlb(safeId, baseName, bytes, kind)
            lower.endsWith(".gltf") -> GltfImporter.parseGltfJson(safeId, baseName, bytes.toString(Charsets.UTF_8), null, kind)
            else -> throw CpuImportException("Unsupported format. Supported CPU formats: .glb, .gltf, .obj, .stl")
        }
    }
}

object ObjImporter {
    fun parse(
        id: String,
        name: String,
        objText: String,
        mtlText: String?,
        kind: MrfAssetKind
    ): MrfAsset {
        val rawPos = ArrayList<Float>(1024)
        val rawUv = ArrayList<Float>(512)
        val rawNrm = ArrayList<Float>(1024)
        val matColors = parseMtlColors(mtlText)
        val materials = ArrayList<MrfMaterial>()
        val matIndexByName = HashMap<String, Int>()

        fun matIndexFor(matName: String): Int {
            return matIndexByName.getOrPut(matName) {
                val color = matColors[matName] ?: 0xFFB8C2CC.toInt()
                materials.add(MrfMaterial(name = matName, baseColorArgb = color))
                materials.size - 1
            }
        }

        val outPos = ArrayList<Float>(1024)
        val outNrm = ArrayList<Float>(1024)
        val outUv = ArrayList<Float>(512)
        val outCol = ArrayList<Float>(1024)
        val outIdx = ArrayList<Int>(1024)
        var currentColor = 0xFFB8C2CC.toInt()
        var currentMatIdx = matIndexFor("default")
        var triCount = 0

        for (rawLine in objText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith('#')) continue
            val parts = line.split(Regex("\\s+"))
            when (parts[0]) {
                "v" -> if (parts.size >= 4) {
                    rawPos.add(parts[1].toFloatOrNull() ?: 0f)
                    rawPos.add(parts[2].toFloatOrNull() ?: 0f)
                    rawPos.add(parts[3].toFloatOrNull() ?: 0f)
                }
                "vt" -> if (parts.size >= 3) {
                    rawUv.add(parts[1].toFloatOrNull() ?: 0f)
                    rawUv.add(parts[2].toFloatOrNull() ?: 0f)
                }
                "vn" -> if (parts.size >= 4) {
                    rawNrm.add(parts[1].toFloatOrNull() ?: 0f)
                    rawNrm.add(parts[2].toFloatOrNull() ?: 1f)
                    rawNrm.add(parts[3].toFloatOrNull() ?: 0f)
                }
                "usemtl" -> if (parts.size >= 2) {
                    val mName = parts[1]
                    currentMatIdx = matIndexFor(mName)
                    currentColor = materials[currentMatIdx].baseColorArgb
                }
                "f" -> if (parts.size >= 4) {
                    val vCount = rawPos.size / 3
                    val uvCount = rawUv.size / 2
                    val nCount = rawNrm.size / 3
                    val faceVerts = IntArray(parts.size - 1)
                    val cr = ((currentColor ushr 16) and 0xFF) / 255f
                    val cg = ((currentColor ushr 8) and 0xFF) / 255f
                    val cb = (currentColor and 0xFF) / 255f

                    for (k in 1 until parts.size) {
                        val tokens = parts[k].split('/')
                        val pi = resolveObjIndex(tokens.getOrNull(0), vCount)
                        val ti = resolveObjIndex(tokens.getOrNull(1), uvCount)
                        val ni = resolveObjIndex(tokens.getOrNull(2), nCount)
                        if (pi !in 0 until vCount) {
                            throw CpuImportException("OBJ face references out-of-bounds vertex index.")
                        }
                        val outV = outPos.size / 3
                        outPos.add(rawPos[pi * 3])
                        outPos.add(rawPos[pi * 3 + 1])
                        outPos.add(rawPos[pi * 3 + 2])
                        if (ni in 0 until nCount) {
                            outNrm.add(rawNrm[ni * 3])
                            outNrm.add(rawNrm[ni * 3 + 1])
                            outNrm.add(rawNrm[ni * 3 + 2])
                        } else {
                            outNrm.add(0f); outNrm.add(1f); outNrm.add(0f)
                        }
                        if (ti in 0 until uvCount) {
                            outUv.add(rawUv[ti * 2])
                            outUv.add(rawUv[ti * 2 + 1])
                        } else {
                            outUv.add(0f); outUv.add(0f)
                        }
                        outCol.add(cr); outCol.add(cg); outCol.add(cb)
                        faceVerts[k - 1] = outV
                    }
                    // Fan triangulate quads and n-gons
                    for (t in 1 until faceVerts.size - 1) {
                        triCount++
                        if (triCount > CpuAssetImporters.MAX_IMPORT_TRIANGLES) {
                            throw CpuImportException("OBJ exceeds ${CpuAssetImporters.MAX_IMPORT_TRIANGLES} triangle limit.")
                        }
                        outIdx.add(faceVerts[0])
                        outIdx.add(faceVerts[t])
                        outIdx.add(faceVerts[t + 1])
                    }
                }
            }
        }

        if (outIdx.isEmpty()) throw CpuImportException("OBJ file contains no triangular faces.")
        val mesh = CpuMeshAnalyzer.recomputeNormals(
            MrfMesh(
                name = name,
                positions = outPos.toFloatArray(),
                normals = outNrm.toFloatArray(),
                uvs = outUv.toFloatArray(),
                colors = outCol.toFloatArray(),
                indices = outIdx.toIntArray(),
                materialIndex = currentMatIdx.coerceAtLeast(0)
            )
        )
        return MrfAsset(
            id = id,
            name = name,
            kind = kind,
            author = "CPU Import (.obj)",
            meshes = listOf(mesh),
            materials = materials,
            tags = listOf("imported", "obj")
        )
    }

    private fun resolveObjIndex(raw: String?, count: Int): Int {
        if (raw.isNullOrEmpty() || count <= 0) return -1
        val idx = raw.toIntOrNull() ?: return -1
        return if (idx > 0) idx - 1 else count + idx
    }

    private fun parseMtlColors(mtlText: String?): Map<String, Int> {
        if (mtlText.isNullOrBlank()) return emptyMap()
        val result = HashMap<String, Int>()
        var current: String? = null
        for (rawLine in mtlText.lineSequence()) {
            val line = rawLine.trim()
            val parts = line.split(Regex("\\s+"))
            if (parts[0] == "newmtl" && parts.size >= 2) {
                current = parts[1]
            } else if (parts[0] == "Kd" && parts.size >= 4 && current != null) {
                val r = ((parts[1].toFloatOrNull() ?: 0.7f).coerceIn(0f, 1f) * 255f).toInt()
                val g = ((parts[2].toFloatOrNull() ?: 0.7f).coerceIn(0f, 1f) * 255f).toInt()
                val b = ((parts[3].toFloatOrNull() ?: 0.7f).coerceIn(0f, 1f) * 255f).toInt()
                result[current] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return result
    }
}

object StlImporter {
    fun parse(id: String, name: String, bytes: ByteArray, kind: MrfAssetKind): MrfAsset {
        val isBinary = if (bytes.size >= 84) {
            val triCount = ByteBuffer.wrap(bytes, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int
            triCount > 0 && 84L + triCount.toLong() * 50L == bytes.size.toLong()
        } else {
            false
        }
        val mesh = if (isBinary) parseBinary(name, bytes) else parseAscii(name, bytes.toString(Charsets.UTF_8))
        return MrfAsset(
            id = id,
            name = name,
            kind = kind,
            author = "CPU Import (.stl)",
            meshes = listOf(mesh),
            materials = listOf(MrfMaterial("stl_default", 0xFFC5CDD6.toInt())),
            tags = listOf("imported", "stl")
        )
    }

    private fun parseBinary(name: String, bytes: ByteArray): MrfMesh {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.position(80)
        val triCount = bb.int
        if (triCount <= 0 || triCount > CpuAssetImporters.MAX_IMPORT_TRIANGLES) {
            throw CpuImportException("STL triangle count out of bounds: $triCount")
        }
        val pos = FloatArray(triCount * 9)
        val nrm = FloatArray(triCount * 9)
        val uv = FloatArray(triCount * 6)
        val col = FloatArray(triCount * 9) { 0.78f }
        val idx = IntArray(triCount * 3) { it }
        for (t in 0 until triCount) {
            val nx = bb.float; val ny = bb.float; val nz = bb.float
            for (v in 0 until 3) {
                val base = t * 9 + v * 3
                pos[base] = bb.float
                pos[base + 1] = bb.float
                pos[base + 2] = bb.float
                nrm[base] = nx; nrm[base + 1] = ny; nrm[base + 2] = nz
            }
            bb.short // attribute byte count
        }
        return CpuMeshAnalyzer.recomputeNormals(MrfMesh(name, pos, nrm, uv, col, idx))
    }

    private fun parseAscii(name: String, text: String): MrfMesh {
        val pos = ArrayList<Float>(1024)
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("vertex ")) {
                val p = line.split(Regex("\\s+"))
                if (p.size >= 4) {
                    pos.add(p[1].toFloatOrNull() ?: 0f)
                    pos.add(p[2].toFloatOrNull() ?: 0f)
                    pos.add(p[3].toFloatOrNull() ?: 0f)
                }
            }
        }
        val vCount = (pos.size / 9) * 3
        if (vCount <= 0) throw CpuImportException("ASCII STL contains no valid triangles.")
        val triCount = vCount / 3
        if (triCount > CpuAssetImporters.MAX_IMPORT_TRIANGLES) {
            throw CpuImportException("STL exceeds ${CpuAssetImporters.MAX_IMPORT_TRIANGLES} triangle limit.")
        }
        val posArr = pos.subList(0, vCount * 3).toFloatArray()
        val nrmArr = FloatArray(vCount * 3)
        val uvArr = FloatArray(vCount * 2)
        val colArr = FloatArray(vCount * 3) { 0.78f }
        val idxArr = IntArray(vCount) { it }
        return CpuMeshAnalyzer.recomputeNormals(MrfMesh(name, posArr, nrmArr, uvArr, colArr, idxArr))
    }
}

/**
 * Lightweight pure-Kotlin glTF 2.0 / GLB binary chunk parser supporting mesh primitives
 * with POSITION, NORMAL, TEXCOORD_0, and scalar indices (uint8/uint16/uint32).
 */
object GltfImporter {
    private const val GLB_MAGIC = 0x46546C67 // "glTF"
    private const val CHUNK_JSON = 0x4E4F534A // "JSON"
    private const val CHUNK_BIN = 0x004E4942  // "BIN\0"

    fun parseGlb(id: String, name: String, bytes: ByteArray, kind: MrfAssetKind): MrfAsset {
        if (bytes.size < 20) throw CpuImportException("GLB file is truncated.")
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = bb.int
        val version = bb.int
        val totalLen = bb.int
        if (magic != GLB_MAGIC || version != 2) {
            throw CpuImportException("Invalid GLB 2.0 header.")
        }
        if (totalLen > bytes.size || totalLen < 20) {
            throw CpuImportException("Corrupted GLB container length.")
        }
        var jsonText: String? = null
        var binChunk: ByteArray? = null
        while (bb.position() + 8 <= totalLen) {
            val chunkLen = bb.int
            val chunkType = bb.int
            if (chunkLen < 0 || bb.position() + chunkLen > totalLen) {
                throw CpuImportException("GLB chunk length out of bounds.")
            }
            val data = ByteArray(chunkLen)
            bb.get(data)
            when (chunkType) {
                CHUNK_JSON -> jsonText = String(data, Charsets.UTF_8)
                CHUNK_BIN -> binChunk = data
            }
        }
        val json = jsonText ?: throw CpuImportException("GLB contains no JSON scene chunk.")
        return parseGltfJson(id, name, json, binChunk, kind)
    }

    fun parseGltfJson(
        id: String,
        name: String,
        jsonText: String,
        externalBin: ByteArray?,
        kind: MrfAssetKind
    ): MrfAsset {
        val root = MiniJson.parseObject(jsonText)
        val buffers = (root["buffers"] as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()
        val bufferBytes = buffers.mapIndexed { idx, buf ->
            val uri = buf["uri"] as? String
            when {
                uri == null && idx == 0 && externalBin != null -> externalBin
                uri != null && uri.startsWith("data:") && uri.contains(";base64,") -> {
                    val b64 = uri.substringAfter(";base64,")
                    decodeBase64Safe(b64)
                }
                else -> externalBin ?: ByteArray(0)
            }
        }
        val bufferViews = (root["bufferViews"] as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()
        val accessors = (root["accessors"] as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()
        val meshesJson = (root["meshes"] as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()
        if (meshesJson.isEmpty()) throw CpuImportException("glTF contains no meshes.")

        val builtMeshes = ArrayList<MrfMesh>()
        for ((mIdx, meshMap) in meshesJson.withIndex()) {
            val meshName = (meshMap["name"] as? String)?.ifBlank { null } ?: "${name}_$mIdx"
            val primitives = (meshMap["primitives"] as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: continue
            for ((pIdx, prim) in primitives.withIndex()) {
                val attrs = prim["attributes"] as? Map<*, *> ?: continue
                val posAccIdx = (attrs["POSITION"] as? Number)?.toInt() ?: continue
                val positions = readFloatAccessor(posAccIdx, 3, accessors, bufferViews, bufferBytes)
                val vCount = positions.size / 3
                if (vCount == 0) continue

                val nrmAccIdx = (attrs["NORMAL"] as? Number)?.toInt()
                val normals = if (nrmAccIdx != null) {
                    readFloatAccessor(nrmAccIdx, 3, accessors, bufferViews, bufferBytes)
                } else {
                    FloatArray(vCount * 3)
                }
                val uvAccIdx = (attrs["TEXCOORD_0"] as? Number)?.toInt()
                val uvs = if (uvAccIdx != null) {
                    readFloatAccessor(uvAccIdx, 2, accessors, bufferViews, bufferBytes)
                } else {
                    FloatArray(vCount * 2)
                }
                val colors = FloatArray(vCount * 3) { 0.80f }

                val idxAccIdx = (prim["indices"] as? Number)?.toInt()
                val indices = if (idxAccIdx != null) {
                    readIndexAccessor(idxAccIdx, accessors, bufferViews, bufferBytes)
                } else {
                    IntArray(vCount) { it }
                }
                if (indices.size / 3 > CpuAssetImporters.MAX_IMPORT_TRIANGLES) {
                    throw CpuImportException("glTF primitive exceeds ${CpuAssetImporters.MAX_IMPORT_TRIANGLES} triangle limit.")
                }
                if (indices.size >= 3 && indices.size % 3 == 0) {
                    val m = MrfMesh("${meshName}_$pIdx", positions, normals, uvs, colors, indices)
                    builtMeshes.add(if (nrmAccIdx == null) CpuMeshAnalyzer.recomputeNormals(m) else m)
                }
            }
        }
        if (builtMeshes.isEmpty()) throw CpuImportException("glTF contains no readable triangle primitives.")
        return MrfAsset(
            id = id,
            name = name,
            kind = kind,
            author = "CPU Import (.gltf/.glb)",
            meshes = builtMeshes,
            materials = listOf(MrfMaterial("gltf_default", 0xFFD0D7DE.toInt())),
            tags = listOf("imported", "gltf")
        )
    }

    private fun readFloatAccessor(
        accessorIdx: Int,
        components: Int,
        accessors: List<Map<*, *>>,
        bufferViews: List<Map<*, *>>,
        buffers: List<ByteArray>
    ): FloatArray {
        val acc = accessors.getOrNull(accessorIdx) ?: throw CpuImportException("Missing accessor $accessorIdx")
        val bvIdx = (acc["bufferView"] as? Number)?.toInt() ?: throw CpuImportException("Missing bufferView")
        val bv = bufferViews.getOrNull(bvIdx) ?: throw CpuImportException("Invalid bufferView index $bvIdx")
        val bufIdx = (bv["buffer"] as? Number)?.toInt() ?: 0
        val buf = buffers.getOrNull(bufIdx) ?: throw CpuImportException("Missing buffer $bufIdx")
        val count = (acc["count"] as? Number)?.toInt() ?: 0
        val byteOffset = ((bv["byteOffset"] as? Number)?.toInt() ?: 0) + ((acc["byteOffset"] as? Number)?.toInt() ?: 0)
        val stride = (bv["byteStride"] as? Number)?.toInt() ?: (components * 4)
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(count * components)
        for (i in 0 until count) {
            val base = byteOffset + i * stride
            if (base + components * 4 > buf.size) throw CpuImportException("glTF float accessor out of bounds.")
            for (c in 0 until components) {
                val f = bb.getFloat(base + c * 4)
                out[i * components + c] = if (f.isFinite()) f else 0f
            }
        }
        return out
    }

    private fun readIndexAccessor(
        accessorIdx: Int,
        accessors: List<Map<*, *>>,
        bufferViews: List<Map<*, *>>,
        buffers: List<ByteArray>
    ): IntArray {
        val acc = accessors.getOrNull(accessorIdx) ?: throw CpuImportException("Missing index accessor")
        val bvIdx = (acc["bufferView"] as? Number)?.toInt() ?: throw CpuImportException("Missing bufferView")
        val bv = bufferViews.getOrNull(bvIdx) ?: throw CpuImportException("Invalid bufferView index")
        val bufIdx = (bv["buffer"] as? Number)?.toInt() ?: 0
        val buf = buffers.getOrNull(bufIdx) ?: throw CpuImportException("Missing buffer $bufIdx")
        val count = (acc["count"] as? Number)?.toInt() ?: 0
        val compType = (acc["componentType"] as? Number)?.toInt() ?: 5123
        val byteOffset = ((bv["byteOffset"] as? Number)?.toInt() ?: 0) + ((acc["byteOffset"] as? Number)?.toInt() ?: 0)
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        val out = IntArray(count)
        for (i in 0 until count) {
            out[i] = when (compType) {
                5121 -> {
                    if (byteOffset + i >= buf.size) throw CpuImportException("glTF index OOB")
                    buf[byteOffset + i].toInt() and 0xFF
                }
                5123 -> {
                    if (byteOffset + i * 2 + 2 > buf.size) throw CpuImportException("glTF index OOB")
                    bb.getShort(byteOffset + i * 2).toInt() and 0xFFFF
                }
                5125 -> {
                    if (byteOffset + i * 4 + 4 > buf.size) throw CpuImportException("glTF index OOB")
                    bb.getInt(byteOffset + i * 4)
                }
                else -> throw CpuImportException("Unsupported glTF index component type: $compType")
            }
        }
        return out
    }

    private fun decodeBase64Safe(input: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val lut = IntArray(128) { -1 }
        for (i in alphabet.indices) lut[alphabet[i].code] = i
        val clean = input.filter { !it.isWhitespace() }
        val out = ByteArray((clean.length * 3) / 4 + 2)
        var outIdx = 0
        var buf = 0
        var bits = 0
        for (ch in clean) {
            if (ch == '=') break
            val code = ch.code
            if (code >= 128) continue
            val v = lut[code]
            if (v < 0) continue
            buf = (buf shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[outIdx++] = ((buf shr bits) and 0xFF).toByte()
            }
        }
        return out.copyOf(outIdx)
    }
}

/**
 * Dependency-free recursive-descent JSON parser (safe depth cap) so :engine-core works
 * identically on JVM unit tests and Android without org.json mocking quirks.
 */
internal object MiniJson {
    private const val MAX_DEPTH = 48

    @Suppress("UNCHECKED_CAST")
    fun parseObject(input: String): Map<String, Any?> {
        val p = Parser(input)
        val v = p.parseValue(0)
        return (v as? Map<String, Any?>) ?: throw CpuImportException("Expected JSON object at root.")
    }

    private class Parser(private val s: String) {
        private var pos = 0

        fun parseValue(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw CpuImportException("JSON nesting exceeds safe limit.")
            skipWs()
            if (pos >= s.length) throw CpuImportException("Unexpected end of JSON.")
            return when (s[pos]) {
                '{' -> parseObj(depth + 1)
                '[' -> parseArr(depth + 1)
                '"' -> parseStr()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> parseNum()
            }
        }

        private fun parseObj(depth: Int): Map<String, Any?> {
            pos++ // {
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') { pos++; return map }
            while (pos < s.length) {
                skipWs()
                val key = parseStr()
                skipWs()
                if (pos >= s.length || s[pos] != ':') throw CpuImportException("Expected ':' in JSON object.")
                pos++
                val valObj = parseValue(depth)
                map[key] = valObj
                skipWs()
                if (pos >= s.length) break
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> throw CpuImportException("Expected ',' or '}' in JSON object.")
                }
            }
            throw CpuImportException("Unterminated JSON object.")
        }

        private fun parseArr(depth: Int): List<Any?> {
            pos++ // [
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') { pos++; return list }
            while (pos < s.length) {
                list.add(parseValue(depth))
                skipWs()
                if (pos >= s.length) break
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> throw CpuImportException("Expected ',' or ']' in JSON array.")
                }
            }
            throw CpuImportException("Unterminated JSON array.")
        }

        private fun parseStr(): String {
            if (s[pos] != '"') throw CpuImportException("Expected string quote in JSON.")
            pos++
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                if (c == '"') return sb.toString()
                if (c == '\\' && pos < s.length) {
                    val esc = s[pos++]
                    when (esc) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 <= s.length) {
                                val code = s.substring(pos, pos + 4).toIntOrNull(16) ?: 0
                                sb.append(code.toChar())
                                pos += 4
                            }
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            throw CpuImportException("Unterminated JSON string.")
        }

        private fun parseNum(): Number {
            val start = pos
            while (pos < s.length && s[pos] in "-+0123456789.eE") pos++
            val token = s.substring(start, pos)
            return token.toDoubleOrNull() ?: throw CpuImportException("Invalid JSON number: $token")
        }

        private fun expect(lit: String) {
            if (!s.startsWith(lit, pos)) throw CpuImportException("Expected '$lit' in JSON.")
            pos += lit.length
        }

        private fun skipWs() {
            while (pos < s.length && s[pos] <= ' ') pos++
        }
    }
}
