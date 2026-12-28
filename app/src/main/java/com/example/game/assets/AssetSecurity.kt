package com.example.game.assets

import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

object AssetSecurity {
    const val MAX_MANIFEST_BYTES = 512L * 1024L
    const val MAX_PART_BYTES = 16L * 1024L * 1024L
    const val MAX_PARTS_PER_PACK = 32
    const val MAX_PACK_UNCOMPRESSED_BYTES = 128L * 1024L * 1024L
    const val MAX_ZIP_ENTRIES = 1024
    const val MAX_SINGLE_FILE_BYTES = 24L * 1024L * 1024L

    private val PACK_ID_REGEX = Regex("^[a-z0-9][a-z0-9_-]{0,47}$")
    private val SHA256_REGEX = Regex("^[a-fA-F0-9]{64}$")
    private val SAFE_FILENAME_REGEX = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{0,95}$")

    fun isSafeHttpsUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 2048) return false
        if (trimmed.any { it.code < 0x20 || it.code == 0x7F }) return false
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return false
        }
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
        if (scheme != "https") return false
        if (!uri.rawUserInfo.isNullOrEmpty()) return false
        val host = uri.host ?: return false
        return host.isNotBlank() && host.contains('.')
    }

    fun isSafePackId(packId: String): Boolean = PACK_ID_REGEX.matches(packId)

    fun isSafeFilename(filename: String): Boolean {
        if (!SAFE_FILENAME_REGEX.matches(filename)) return false
        return !filename.contains("..")
    }

    fun isSafeSha256(hash: String): Boolean = SHA256_REGEX.matches(hash)

    fun isValidRelativeZipPath(entryName: String): Boolean {
        if (entryName.isEmpty() || entryName.length > 260) return false
        if (entryName.contains('\u0000')) return false
        if (entryName.contains('\\')) return false
        if (entryName.startsWith('/')) return false
        if (entryName.contains(':')) return false
        val segments = entryName.split('/')
        for (seg in segments) {
            if (seg == ".." || seg == ".") return false
        }
        return true
    }

    fun looksLikeHtmlChallenge(prefix: ByteArray, contentType: String?): Boolean {
        val ct = contentType?.lowercase(Locale.US).orEmpty()
        if (ct.contains("text/html") || ct.contains("application/xhtml")) {
            return true
        }
        val takeLen = minOf(prefix.size, 1024)
        if (takeLen <= 0) return false
        val text = String(prefix, 0, takeLen, Charsets.UTF_8)
            .trimStart()
            .lowercase(Locale.US)
        if (text.startsWith("<!doctype html") ||
            text.startsWith("<html") ||
            text.startsWith("<script")
        ) {
            return true
        }
        return text.contains("slowaes") ||
            text.contains("aes.js") ||
            text.contains("document.cookie=\"__test=")
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.toHexLower()
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().toHexLower()
    }

    fun copyLimited(input: InputStream, maxBytes: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw SecurityException("Response exceeds max allowed size ($maxBytes bytes)")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun parseManifestJson(rawJson: String): AssetManifest {
        if (rawJson.length > MAX_MANIFEST_BYTES) {
            throw IllegalArgumentException("Manifest exceeds max allowed size")
        }
        if (looksLikeHtmlChallenge(rawJson.toByteArray(Charsets.UTF_8), null)) {
            throw IllegalArgumentException("Server returned an HTML challenge page instead of manifest JSON")
        }
        val root = MiniJson.parseObject(rawJson)
        val schemaVersion = (root["schemaVersion"] as? Number)?.toInt() ?: 1
        val updatedAt = (root["updatedAt"] as? String).orEmpty()
        val rawPacks = root["packs"] as? List<*>
            ?: throw IllegalArgumentException("Manifest missing 'packs' array")

        val packs = ArrayList<AssetPackManifestEntry>(rawPacks.size)
        for (item in rawPacks) {
            val obj = item as? Map<*, *> ?: continue
            val packId = (obj["packId"] as? String)?.trim()?.lowercase(Locale.US).orEmpty()
            if (!isSafePackId(packId)) {
                throw IllegalArgumentException("Invalid packId: $packId")
            }
            val name = (obj["name"] as? String)?.trim().orEmpty().ifEmpty { packId }
            val version = (obj["version"] as? String)?.trim().orEmpty().ifEmpty { "1.0.0" }
            val description = (obj["description"] as? String)?.trim().orEmpty()
            val rawParts = obj["parts"] as? List<*>
                ?: throw IllegalArgumentException("Pack '$packId' missing 'parts' array")
            if (rawParts.isEmpty() || rawParts.size > MAX_PARTS_PER_PACK) {
                throw IllegalArgumentException("Pack '$packId' has invalid part count: ${rawParts.size}")
            }

            val parts = ArrayList<AssetPackPart>(rawParts.size)
            for (partItem in rawParts) {
                val pObj = partItem as? Map<*, *>
                    ?: throw IllegalArgumentException("Invalid part entry in '$packId'")
                val filename = (pObj["filename"] as? String)?.trim().orEmpty()
                val url = (pObj["url"] as? String)?.trim().orEmpty()
                val sha256 = (pObj["sha256"] as? String)?.trim()?.lowercase(Locale.US).orEmpty()
                val sizeBytes = (pObj["sizeBytes"] as? Number)?.toLong() ?: -1L
                if (!isSafeFilename(filename) || !filename.lowercase(Locale.US).endsWith(".zip")) {
                    throw IllegalArgumentException("Invalid part filename: $filename")
                }
                if (!isSafeHttpsUrl(url)) {
                    throw IllegalArgumentException("Part URL must be HTTPS: $filename")
                }
                if (!isSafeSha256(sha256)) {
                    throw IllegalArgumentException("Invalid SHA-256 hash for part: $filename")
                }
                if (sizeBytes < 0L || sizeBytes > MAX_PART_BYTES) {
                    throw IllegalArgumentException("Invalid part size for $filename: $sizeBytes")
                }
                parts.add(AssetPackPart(filename, url, sha256, sizeBytes))
            }

            packs.add(
                AssetPackManifestEntry(
                    packId = packId,
                    name = name.take(64),
                    version = version.take(32),
                    description = description.take(240),
                    parts = parts
                )
            )
        }
        return AssetManifest(schemaVersion, updatedAt.take(40), packs)
    }

    private fun ByteArray.toHexLower(): String {
        val chars = CharArray(size * 2)
        val hex = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }
}

/**
 * Compact RFC 8259 JSON parser/encoder with zero Android runtime dependency,
 * allowing AssetSecurity and manifest tests to run cleanly on plain JVM.
 */
internal object MiniJson {
    fun parseObject(src: String): Map<String, Any?> {
        val p = Parser(src)
        p.skipWs()
        val value = p.readValue()
        p.skipWs()
        if (!p.eof()) {
            throw IllegalArgumentException("Unexpected trailing JSON content at index ${p.idx}")
        }
        @Suppress("UNCHECKED_CAST")
        return value as? Map<String, Any?> ?: throw IllegalArgumentException("Expected JSON object")
    }

    fun parseArray(src: String): List<Any?> {
        val p = Parser(src)
        p.skipWs()
        val value = p.readValue()
        p.skipWs()
        if (!p.eof()) {
            throw IllegalArgumentException("Unexpected trailing JSON content at index ${p.idx}")
        }
        @Suppress("UNCHECKED_CAST")
        return value as? List<Any?> ?: throw IllegalArgumentException("Expected JSON array")
    }

    fun escapeString(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private class Parser(private val s: String) {
        var idx = 0
        private var depth = 0

        fun eof(): Boolean = idx >= s.length

        fun skipWs() {
            while (idx < s.length) {
                val c = s[idx]
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') idx++ else break
            }
        }

        fun readValue(): Any? {
            if (++depth > 24) throw IllegalArgumentException("JSON nesting too deep")
            try {
                skipWs()
                if (eof()) throw IllegalArgumentException("Unexpected end of JSON")
                return when (s[idx]) {
                    '{' -> readObject()
                    '[' -> readArray()
                    '"' -> readString()
                    't' -> readLiteral("true", true)
                    'f' -> readLiteral("false", false)
                    'n' -> readLiteral("null", null)
                    '-', in '0'..'9' -> readNumber()
                    else -> throw IllegalArgumentException("Unexpected char '${s[idx]}' at $idx")
                }
            } finally {
                depth--
            }
        }

        private fun readObject(): Map<String, Any?> {
            idx++ // {
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (!eof() && s[idx] == '}') {
                idx++
                return map
            }
            while (true) {
                skipWs()
                if (eof() || s[idx] != '"') {
                    throw IllegalArgumentException("Expected object key at $idx")
                }
                val key = readString()
                skipWs()
                if (eof() || s[idx] != ':') {
                    throw IllegalArgumentException("Expected ':' at $idx")
                }
                idx++
                val value = readValue()
                map[key] = value
                skipWs()
                if (eof()) throw IllegalArgumentException("Unterminated JSON object")
                when (s[idx]) {
                    ',' -> idx++
                    '}' -> {
                        idx++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $idx")
                }
            }
        }

        private fun readArray(): List<Any?> {
            idx++ // [
            val list = ArrayList<Any?>()
            skipWs()
            if (!eof() && s[idx] == ']') {
                idx++
                return list
            }
            while (true) {
                list.add(readValue())
                skipWs()
                if (eof()) throw IllegalArgumentException("Unterminated JSON array")
                when (s[idx]) {
                    ',' -> idx++
                    ']' -> {
                        idx++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $idx")
                }
            }
        }

        private fun readString(): String {
            idx++ // opening "
            val sb = StringBuilder()
            while (idx < s.length) {
                val c = s[idx++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (idx >= s.length) throw IllegalArgumentException("Unterminated escape")
                        val esc = s[idx++]
                        when (esc) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (idx + 4 > s.length) throw IllegalArgumentException("Bad unicode escape")
                                val hex = s.substring(idx, idx + 4)
                                idx += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> throw IllegalArgumentException("Unknown escape '\\$esc'")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun readLiteral(lit: String, value: Any?): Any? {
            if (!s.startsWith(lit, idx)) {
                throw IllegalArgumentException("Invalid token at $idx")
            }
            idx += lit.length
            return value
        }

        private fun readNumber(): Number {
            val start = idx
            if (s[idx] == '-') idx++
            while (idx < s.length && s[idx] in '0'..'9') idx++
            var isFloat = false
            if (idx < s.length && s[idx] == '.') {
                isFloat = true
                idx++
                while (idx < s.length && s[idx] in '0'..'9') idx++
            }
            if (idx < s.length && (s[idx] == 'e' || s[idx] == 'E')) {
                isFloat = true
                idx++
                if (idx < s.length && (s[idx] == '+' || s[idx] == '-')) idx++
                while (idx < s.length && s[idx] in '0'..'9') idx++
            }
            val token = s.substring(start, idx)
            return if (isFloat) token.toDouble() else token.toLong()
        }
    }
}
