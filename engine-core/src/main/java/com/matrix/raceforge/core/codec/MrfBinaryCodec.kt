package com.matrix.raceforge.core.codec

import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.model.MrfColliderBox
import com.matrix.raceforge.core.model.MrfHeightfield
import com.matrix.raceforge.core.model.MrfLodLevel
import com.matrix.raceforge.core.model.MrfMaterial
import com.matrix.raceforge.core.model.MrfMesh
import com.matrix.raceforge.core.model.MrfPackage
import com.matrix.raceforge.core.model.MrfPackageEntry
import com.matrix.raceforge.core.model.MrfSocket
import com.matrix.raceforge.core.model.MrfSocketKind
import com.matrix.raceforge.core.model.MrfTexture
import com.matrix.raceforge.core.model.MrfTextureSlot
import com.matrix.raceforge.core.model.MrfVec3
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.util.zip.CRC32

class MrfFormatException(message: String) : IllegalArgumentException(message)

/**
 * Deterministic binary codec for proprietary Matrix Raceforge formats:
 *  - .mrf      (magic "MRF1") singular model, world, prop, material, or texture asset
 *  - .mrf.pak  (magic "MRFP") multi-asset package archive with SHA-256 entry and package integrity
 *
 * Enforces strict bounds, finite float checks, and size caps to prevent OOM or corrupt loads.
 */
object MrfBinaryCodec {
    private val MAGIC_MRF = byteArrayOf('M'.code.toByte(), 'R'.code.toByte(), 'F'.code.toByte(), '1'.code.toByte())
    private val MAGIC_PAK = byteArrayOf('M'.code.toByte(), 'R'.code.toByte(), 'F'.code.toByte(), 'P'.code.toByte())

    const val FORMAT_VERSION = 1
    const val MAX_MRF_BYTES = 96 * 1024 * 1024
    const val MAX_PAK_BYTES = 256 * 1024 * 1024
    const val MAX_STRING_BYTES = 128 * 1024
    const val MAX_MESH_COUNT = 512
    const val MAX_VERTICES_PER_MESH = 600_000
    const val MAX_INDICES_PER_MESH = 1_800_000
    const val MAX_TEXTURES = 64
    const val MAX_TEXTURE_DIM = 1024
    const val MAX_HEIGHTFIELD_SIDE = 513
    const val MAX_PAK_ENTRIES = 256

    fun encodeAsset(asset: MrfAsset): ByteArray {
        val bodyOut = ByteArrayOutputStream()
        val d = DataOutputStream(bodyOut)

        d.writeInt(FORMAT_VERSION)
        d.writeInt(asset.kind.code)
        writeSafeString(d, asset.id)
        writeSafeString(d, asset.name)
        writeSafeString(d, asset.author)
        d.writeInt(asset.version)

        d.writeInt(asset.tags.size)
        for (tag in asset.tags) writeSafeString(d, tag)
        writeSafeString(d, asset.metadataJson)

        d.writeInt(asset.materials.size)
        for (mat in asset.materials) {
            writeSafeString(d, mat.name)
            d.writeInt(mat.baseColorArgb)
            d.writeFloat(mat.roughness.coerceIn(0f, 1f))
            d.writeFloat(mat.metallic.coerceIn(0f, 1f))
            d.writeFloat(mat.emissiveStrength.coerceIn(0f, 4f))
            d.writeInt(mat.albedoTextureIndex)
            d.writeInt(mat.normalTextureIndex)
            d.writeInt(mat.roughnessTextureIndex)
        }

        d.writeInt(asset.textures.size)
        for (tex in asset.textures) {
            require(tex.isValid()) { "Invalid texture payload: ${tex.name}" }
            writeSafeString(d, tex.name)
            d.writeInt(tex.slot.code)
            d.writeInt(tex.width)
            d.writeInt(tex.height)
            d.writeInt(tex.rgbaBytes.size)
            d.write(tex.rgbaBytes)
        }

        d.writeInt(asset.meshes.size)
        for (mesh in asset.meshes) writeMesh(d, mesh)

        d.writeInt(asset.lods.size)
        for (lod in asset.lods) {
            d.writeInt(lod.level)
            d.writeFloat(lod.screenRatio)
            writeMesh(d, lod.mesh)
        }

        d.writeInt(asset.sockets.size)
        for (s in asset.sockets) {
            d.writeInt(s.kind.code)
            writeSafeString(d, s.label)
            d.writeFloat(s.position.x)
            d.writeFloat(s.position.y)
            d.writeFloat(s.position.z)
            d.writeFloat(s.yawDeg)
            d.writeFloat(s.radius)
        }

        d.writeInt(asset.colliders.size)
        for (c in asset.colliders) {
            writeSafeString(d, c.label)
            d.writeFloat(c.center.x)
            d.writeFloat(c.center.y)
            d.writeFloat(c.center.z)
            d.writeFloat(c.halfExtents.x)
            d.writeFloat(c.halfExtents.y)
            d.writeFloat(c.halfExtents.z)
            d.writeBoolean(c.isSolidDeck)
        }

        val hf = asset.heightfield
        if (hf != null && hf.isValid()) {
            d.writeBoolean(true)
            d.writeInt(hf.cols)
            d.writeInt(hf.rows)
            d.writeFloat(hf.originX)
            d.writeFloat(hf.originZ)
            d.writeFloat(hf.cellSize)
            for (h in hf.heights) d.writeFloat(if (h.isFinite()) h else 0f)
            d.write(hf.surfaceFlags)
        } else {
            d.writeBoolean(false)
        }

        d.flush()
        val bodyBytes = bodyOut.toByteArray()
        val crc = CRC32().apply { update(bodyBytes) }.value
        val sha256 = sha256Bytes(bodyBytes)

        val finalOut = ByteArrayOutputStream(MAGIC_MRF.size + 4 + 8 + bodyBytes.size + 32)
        val f = DataOutputStream(finalOut)
        f.write(MAGIC_MRF)
        f.writeInt(bodyBytes.size)
        f.writeLong(crc)
        f.write(bodyBytes)
        f.write(sha256)
        f.flush()
        return finalOut.toByteArray()
    }

    fun decodeAsset(bytes: ByteArray): MrfAsset {
        if (bytes.size < MAGIC_MRF.size + 4 + 8 + 32) {
            throw MrfFormatException("File is too small to be a valid .mrf asset.")
        }
        if (bytes.size > MAX_MRF_BYTES) {
            throw MrfFormatException("File exceeds maximum allowed .mrf size.")
        }
        for (i in MAGIC_MRF.indices) {
            if (bytes[i] != MAGIC_MRF[i]) {
                throw MrfFormatException("Invalid .mrf magic header.")
            }
        }
        val hdr = DataInputStream(ByteArrayInputStream(bytes, 4, 12))
        val bodyLen = hdr.readInt()
        val expectedCrc = hdr.readLong()
        val expectedTotal = 4 + 12 + bodyLen + 32
        if (bodyLen <= 0 || bodyLen > MAX_MRF_BYTES || expectedTotal != bytes.size) {
            throw MrfFormatException("Corrupted .mrf payload length.")
        }

        val bodyBytes = bytes.copyOfRange(16, 16 + bodyLen)
        val actualCrc = CRC32().apply { update(bodyBytes) }.value
        if (actualCrc != expectedCrc) {
            throw MrfFormatException("Checksum mismatch (CRC32) inside .mrf file.")
        }
        val expectedSha = bytes.copyOfRange(16 + bodyLen, bytes.size)
        val actualSha = sha256Bytes(bodyBytes)
        if (!constantTimeEquals(expectedSha, actualSha)) {
            throw MrfFormatException("Integrity mismatch (SHA-256) inside .mrf file.")
        }

        val d = DataInputStream(ByteArrayInputStream(bodyBytes))
        val version = d.readInt()
        if (version != FORMAT_VERSION) {
            throw MrfFormatException("Unsupported .mrf format version: $version")
        }
        val kind = MrfAssetKind.fromCode(d.readInt())
            ?: throw MrfFormatException("Unknown .mrf asset kind.")
        val id = readSafeString(d)
        val name = readSafeString(d)
        val author = readSafeString(d)
        val assetVersion = d.readInt()

        val tagCount = readBoundedCount(d, 64, "tag count")
        val tags = List(tagCount) { readSafeString(d) }
        val metadataJson = readSafeString(d)

        val matCount = readBoundedCount(d, 128, "material count")
        val materials = List(matCount) {
            MrfMaterial(
                name = readSafeString(d),
                baseColorArgb = d.readInt(),
                roughness = readFiniteFloat(d).coerceIn(0f, 1f),
                metallic = readFiniteFloat(d).coerceIn(0f, 1f),
                emissiveStrength = readFiniteFloat(d).coerceIn(0f, 4f),
                albedoTextureIndex = d.readInt(),
                normalTextureIndex = d.readInt(),
                roughnessTextureIndex = d.readInt()
            )
        }

        val texCount = readBoundedCount(d, MAX_TEXTURES, "texture count")
        val textures = List(texCount) {
            val tName = readSafeString(d)
            val slot = MrfTextureSlot.fromCode(d.readInt())
                ?: throw MrfFormatException("Unknown texture slot.")
            val w = d.readInt()
            val h = d.readInt()
            if (w <= 0 || h <= 0 || w > MAX_TEXTURE_DIM || h > MAX_TEXTURE_DIM) {
                throw MrfFormatException("Texture dimensions out of range: ${w}x$h")
            }
            val expectedLen = w * h * 4
            val len = d.readInt()
            if (len != expectedLen) {
                throw MrfFormatException("Texture byte length mismatch for $tName")
            }
            val rgba = ByteArray(len)
            d.readFully(rgba)
            MrfTexture(tName, slot, w, h, rgba)
        }

        val meshCount = readBoundedCount(d, MAX_MESH_COUNT, "mesh count")
        val meshes = List(meshCount) { readMesh(d) }

        val lodCount = readBoundedCount(d, 8, "LOD count")
        val lods = List(lodCount) {
            val level = d.readInt()
            val screenRatio = readFiniteFloat(d).coerceIn(0f, 1f)
            MrfLodLevel(level, screenRatio, readMesh(d))
        }

        val socketCount = readBoundedCount(d, 256, "socket count")
        val sockets = List(socketCount) {
            val sKind = MrfSocketKind.fromCode(d.readInt())
                ?: throw MrfFormatException("Unknown socket kind.")
            val label = readSafeString(d)
            val px = readFiniteFloat(d)
            val py = readFiniteFloat(d)
            val pz = readFiniteFloat(d)
            val yaw = readFiniteFloat(d)
            val radius = readFiniteFloat(d).coerceAtLeast(0.01f)
            MrfSocket(sKind, label, MrfVec3(px, py, pz), yaw, radius)
        }

        val colliderCount = readBoundedCount(d, 512, "collider count")
        val colliders = List(colliderCount) {
            val label = readSafeString(d)
            val cx = readFiniteFloat(d)
            val cy = readFiniteFloat(d)
            val cz = readFiniteFloat(d)
            val hx = readFiniteFloat(d).coerceAtLeast(0.01f)
            val hy = readFiniteFloat(d).coerceAtLeast(0.01f)
            val hz = readFiniteFloat(d).coerceAtLeast(0.01f)
            val solidDeck = d.readBoolean()
            MrfColliderBox(label, MrfVec3(cx, cy, cz), MrfVec3(hx, hy, hz), solidDeck)
        }

        val hasHf = d.readBoolean()
        val heightfield = if (hasHf) {
            val cols = readBoundedCount(d, MAX_HEIGHTFIELD_SIDE, "heightfield cols")
            val rows = readBoundedCount(d, MAX_HEIGHTFIELD_SIDE, "heightfield rows")
            if (cols < 2 || rows < 2) throw MrfFormatException("Heightfield must be at least 2x2.")
            val originX = readFiniteFloat(d)
            val originZ = readFiniteFloat(d)
            val cellSize = readFiniteFloat(d)
            if (cellSize <= 0.01f) throw MrfFormatException("Heightfield cellSize must be > 0.01.")
            val count = cols * rows
            val heights = FloatArray(count) { readFiniteFloat(d) }
            val flags = ByteArray(count)
            d.readFully(flags)
            MrfHeightfield(cols, rows, originX, originZ, cellSize, heights, flags)
        } else {
            null
        }

        return MrfAsset(
            id = id,
            name = name,
            kind = kind,
            author = author,
            version = assetVersion,
            meshes = meshes,
            lods = lods,
            materials = materials,
            textures = textures,
            sockets = sockets,
            colliders = colliders,
            heightfield = heightfield,
            tags = tags,
            metadataJson = metadataJson
        )
    }

    fun encodePackage(
        packageId: String,
        displayName: String,
        version: String,
        assets: List<MrfAsset>,
        author: String = "Matrix Raceforge"
    ): ByteArray {
        val entries = assets.map { asset ->
            val payload = encodeAsset(asset)
            val safeName = sanitizeFilename(asset.id) + ".mrf"
            MrfPackageEntry(
                id = asset.id,
                name = asset.name,
                kind = asset.kind,
                filename = safeName,
                sha256Hex = sha256Hex(payload),
                payloadBytes = payload
            )
        }
        return encodePackageRaw(MrfPackage(packageId, displayName, version, author, entries))
    }

    fun encodePackageRaw(pkg: MrfPackage): ByteArray {
        val bodyOut = ByteArrayOutputStream()
        val d = DataOutputStream(bodyOut)
        d.writeInt(FORMAT_VERSION)
        writeSafeString(d, pkg.packageId)
        writeSafeString(d, pkg.displayName)
        writeSafeString(d, pkg.version)
        writeSafeString(d, pkg.author)
        d.writeInt(pkg.entries.size)
        for (e in pkg.entries) {
            writeSafeString(d, e.id)
            writeSafeString(d, e.name)
            d.writeInt(e.kind.code)
            writeSafeString(d, sanitizeFilename(e.filename))
            writeSafeString(d, sha256Hex(e.payloadBytes))
            d.writeInt(e.payloadBytes.size)
            d.write(e.payloadBytes)
        }
        d.flush()
        val bodyBytes = bodyOut.toByteArray()
        val sha = sha256Bytes(bodyBytes)

        val out = ByteArrayOutputStream(MAGIC_PAK.size + 4 + bodyBytes.size + 32)
        val f = DataOutputStream(out)
        f.write(MAGIC_PAK)
        f.writeInt(bodyBytes.size)
        f.write(bodyBytes)
        f.write(sha)
        f.flush()
        return out.toByteArray()
    }

    fun decodePackage(bytes: ByteArray): MrfPackage {
        if (bytes.size < MAGIC_PAK.size + 4 + 32) {
            throw MrfFormatException("File is too small to be a valid .mrf.pak archive.")
        }
        if (bytes.size > MAX_PAK_BYTES) {
            throw MrfFormatException("File exceeds maximum allowed .mrf.pak size.")
        }
        for (i in MAGIC_PAK.indices) {
            if (bytes[i] != MAGIC_PAK[i]) {
                throw MrfFormatException("Invalid .mrf.pak magic header.")
            }
        }
        val hdr = DataInputStream(ByteArrayInputStream(bytes, 4, 4))
        val bodyLen = hdr.readInt()
        if (bodyLen <= 0 || bodyLen > MAX_PAK_BYTES || 8 + bodyLen + 32 != bytes.size) {
            throw MrfFormatException("Corrupted .mrf.pak payload length.")
        }
        val bodyBytes = bytes.copyOfRange(8, 8 + bodyLen)
        val expectedSha = bytes.copyOfRange(8 + bodyLen, bytes.size)
        if (!constantTimeEquals(expectedSha, sha256Bytes(bodyBytes))) {
            throw MrfFormatException("Package SHA-256 verification failed.")
        }

        val d = DataInputStream(ByteArrayInputStream(bodyBytes))
        val version = d.readInt()
        if (version != FORMAT_VERSION) {
            throw MrfFormatException("Unsupported .mrf.pak version: $version")
        }
        val packageId = readSafeString(d)
        val displayName = readSafeString(d)
        val pkgVersion = readSafeString(d)
        val author = readSafeString(d)
        val entryCount = readBoundedCount(d, MAX_PAK_ENTRIES, "package entry count")
        val entries = List(entryCount) {
            val id = readSafeString(d)
            val name = readSafeString(d)
            val kind = MrfAssetKind.fromCode(d.readInt())
                ?: throw MrfFormatException("Unknown package entry asset kind.")
            val filename = sanitizeFilename(readSafeString(d))
            val expectedHex = readSafeString(d)
            val len = readBoundedCount(d, MAX_MRF_BYTES, "entry payload bytes")
            val payload = ByteArray(len)
            d.readFully(payload)
            val actualHex = sha256Hex(payload)
            if (!constantTimeEquals(expectedHex.toByteArray(Charsets.UTF_8), actualHex.toByteArray(Charsets.UTF_8))) {
                throw MrfFormatException("SHA-256 mismatch on package entry: $filename")
            }
            MrfPackageEntry(id, name, kind, filename, actualHex, payload)
        }
        return MrfPackage(packageId, displayName, pkgVersion, author, entries)
    }

    fun isMrfBytes(bytes: ByteArray): Boolean =
        bytes.size >= 4 && MAGIC_MRF.indices.all { bytes[it] == MAGIC_MRF[it] }

    fun isMrfPakBytes(bytes: ByteArray): Boolean =
        bytes.size >= 4 && MAGIC_PAK.indices.all { bytes[it] == MAGIC_PAK[it] }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = sha256Bytes(bytes)
        val hex = "0123456789abcdef"
        val out = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            out[i * 2] = hex[v ushr 4]
            out[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(out)
    }

    private fun writeMesh(d: DataOutputStream, mesh: MrfMesh) {
        require(mesh.isValid()) { "Mesh ${mesh.name} has inconsistent attribute array lengths." }
        writeSafeString(d, mesh.name)
        d.writeInt(mesh.materialIndex)
        d.writeInt(mesh.vertexCount)
        for (f in mesh.positions) d.writeFloat(if (f.isFinite()) f else 0f)
        for (f in mesh.normals) d.writeFloat(if (f.isFinite()) f else 0f)
        for (f in mesh.uvs) d.writeFloat(if (f.isFinite()) f else 0f)
        for (f in mesh.colors) d.writeFloat(if (f.isFinite()) f.coerceIn(0f, 1f) else 1f)
        d.writeInt(mesh.indices.size)
        for (idx in mesh.indices) d.writeInt(idx)
    }

    private fun readMesh(d: DataInputStream): MrfMesh {
        val name = readSafeString(d)
        val matIdx = d.readInt()
        val vCount = readBoundedCount(d, MAX_VERTICES_PER_MESH, "vertex count")
        val positions = FloatArray(vCount * 3) { readFiniteFloat(d) }
        val normals = FloatArray(vCount * 3) { readFiniteFloat(d) }
        val uvs = FloatArray(vCount * 2) { readFiniteFloat(d) }
        val colors = FloatArray(vCount * 3) { readFiniteFloat(d).coerceIn(0f, 1f) }
        val iCount = readBoundedCount(d, MAX_INDICES_PER_MESH, "index count")
        if (iCount % 3 != 0) throw MrfFormatException("Mesh index count must be divisible by 3.")
        val indices = IntArray(iCount) {
            val idx = d.readInt()
            if (idx !in 0 until vCount) throw MrfFormatException("Mesh index out of bounds: $idx/$vCount")
            idx
        }
        return MrfMesh(name, positions, normals, uvs, colors, indices, matIdx)
    }

    private fun writeSafeString(d: DataOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_STRING_BYTES) { "String exceeds max length." }
        d.writeInt(bytes.size)
        d.write(bytes)
    }

    private fun readSafeString(d: DataInputStream): String {
        val len = readBoundedCount(d, MAX_STRING_BYTES, "string length")
        val bytes = ByteArray(len)
        d.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun readBoundedCount(d: DataInputStream, max: Int, label: String): Int {
        val n = d.readInt()
        if (n < 0 || n > max) {
            throw MrfFormatException("Invalid $label: $n (max $max)")
        }
        return n
    }

    private fun readFiniteFloat(d: DataInputStream): Float {
        val f = d.readFloat()
        if (!f.isFinite()) throw MrfFormatException("Non-finite float encountered in .mrf stream.")
        return f
    }

    private fun sanitizeFilename(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .trim('.')
            .take(64)
        return cleaned.ifBlank { "asset" }
    }

    private fun sha256Bytes(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].toInt() xor b[i].toInt())
        }
        return diff == 0
    }
}
