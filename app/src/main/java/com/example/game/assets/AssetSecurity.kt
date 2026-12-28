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
            val category = AssetPackCategory.fromKey(obj["category"] as? String)
            val minAppVersion = (obj["minAppVersion"] as? String)?.trim().orEmpty().take(32)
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
                    category = category,
                    minAppVersion = minAppVersion,
                    parts = parts
                )
            )
        }
        return AssetManifest(schemaVersion, updatedAt.take(40), packs)
    }

    /**
     * Parses numeric dotted version tokens (e.g. "0.2.2.0 (Beta)" -> [0, 2, 2, 0]).
     */
    fun parseVersionSegments(raw: String): List<Int> {
        val leading = raw.trim().substringBefore(' ').substringBefore('-')
        if (leading.isEmpty()) return emptyList()
        return leading.split('.').mapNotNull { seg ->
            val digits = seg.takeWhile { it.isDigit() }
            if (digits.isEmpty()) null else digits.toIntOrNull()
        }
    }

    fun isAppVersionCompatible(currentVersion: String, minAppVersion: String): Boolean {
        val minParts = parseVersionSegments(minAppVersion)
        if (minParts.isEmpty()) return true
        val curParts = parseVersionSegments(currentVersion)
        if (curParts.isEmpty()) return true
        val maxLen = maxOf(curParts.size, minParts.size)
        for (i in 0 until maxLen) {
            val c = curParts.getOrElse(i) { 0 }
            val m = minParts.getOrElse(i) { 0 }
            if (c != m) return c > m
        }
        return true
    }

    fun parseCarBlueprintsJson(rawJson: String): Map<String, com.example.game.model.ProceduralCarBlueprint> {
        if (rawJson.length > MAX_MANIFEST_BYTES) {
            throw IllegalArgumentException("cars.json exceeds max allowed size")
        }
        if (looksLikeHtmlChallenge(rawJson.toByteArray(Charsets.UTF_8), null)) {
            throw IllegalArgumentException("Unexpected HTML content in cars.json")
        }
        val root = MiniJson.parseObject(rawJson)
        val rawCars = root["cars"] as? List<*>
            ?: throw IllegalArgumentException("cars.json missing 'cars' array")
        val out = LinkedHashMap<String, com.example.game.model.ProceduralCarBlueprint>()
        for (item in rawCars) {
            val obj = item as? Map<*, *> ?: continue
            val carId = (obj["carId"] as? String)?.trim()?.lowercase(Locale.US).orEmpty()
            if (!isSafePackId(carId)) continue
            fun num(key: String, default: Float): Float {
                val n = (obj[key] as? Number)?.toDouble() ?: return default
                return if (n.isFinite()) n.toFloat() else default
            }
            fun bool(key: String, default: Boolean): Boolean = (obj[key] as? Boolean) ?: default
            val bp = com.example.game.model.ProceduralCarBlueprint(
                carId = carId,
                style = com.example.game.model.CarBodyStyle.fromKey(obj["style"] as? String),
                lengthM = num("lengthM", 4.20f),
                widthM = num("widthM", 1.84f),
                chassisHeightM = num("chassisHeightM", 0.42f),
                groundClearanceM = num("groundClearanceM", 0.22f),
                cabinHeightM = num("cabinHeightM", 0.40f),
                cabinLengthRatio = num("cabinLengthRatio", 0.40f),
                cabinOffsetZRatio = num("cabinOffsetZRatio", -0.04f),
                hoodLengthRatio = num("hoodLengthRatio", 0.34f),
                wheelRadiusM = num("wheelRadiusM", 0.33f),
                wheelWidthM = num("wheelWidthM", 0.22f),
                wheelbaseRatio = num("wheelbaseRatio", 0.60f),
                hasRearWing = bool("hasRearWing", true),
                hasRoofRack = bool("hasRoofRack", false),
                hasBullBar = bool("hasBullBar", false),
                hasLightBar = bool("hasLightBar", false)
            ).sanitized()
            out[carId] = bp
        }
        return out
    }

    /**
     * Parses and strictly validates downloadable procedural map definitions (maps.json).
     */
    fun parseMapRecipesJson(rawJson: String): Map<String, com.example.game.model.TrackRecipe> {
        if (rawJson.length > MAX_MANIFEST_BYTES) {
            throw IllegalArgumentException("maps.json exceeds max allowed size")
        }
        if (looksLikeHtmlChallenge(rawJson.toByteArray(Charsets.UTF_8), null)) {
            throw IllegalArgumentException("Unexpected HTML content in maps.json")
        }
        val root = MiniJson.parseObject(rawJson)
        val rawMaps = root["maps"] as? List<*>
            ?: throw IllegalArgumentException("maps.json missing 'maps' array")
        val out = LinkedHashMap<String, com.example.game.model.TrackRecipe>()
        for (item in rawMaps) {
            val obj = item as? Map<*, *> ?: continue
            val id = (obj["id"] as? String)?.trim()?.lowercase(Locale.US).orEmpty()
            if (!isSafePackId(id)) continue

            fun num(map: Map<*, *>, key: String, default: Float): Float {
                val n = (map[key] as? Number)?.toDouble() ?: return default
                return if (n.isFinite()) n.toFloat() else default
            }
            fun optNum(map: Map<*, *>, key: String): Float? {
                val n = (map[key] as? Number)?.toDouble() ?: return null
                return if (n.isFinite()) n.toFloat() else null
            }
            fun bool(map: Map<*, *>, key: String, default: Boolean): Boolean =
                (map[key] as? Boolean) ?: default
            fun str(map: Map<*, *>, key: String, default: String = ""): String =
                (map[key] as? String)?.trim().orEmpty().ifEmpty { default }
            fun parseColorArgb(raw: Any?, fallback: Int): Int {
                val s = (raw as? String)?.trim().orEmpty()
                if (s.startsWith("#") && (s.length == 7 || s.length == 9)) {
                    return try {
                        val hex = s.substring(1).toLong(16)
                        if (s.length == 7) (0xFF000000L or hex).toInt() else hex.toInt()
                    } catch (_: Exception) {
                        fallback
                    }
                }
                return (raw as? Number)?.toInt() ?: fallback
            }

            val rawPtsList = obj["rawPts"] as? List<*> ?: continue
            val rawPts = ArrayList<Pair<Float, Float>>(rawPtsList.size)
            for (ptItem in rawPtsList) {
                val pair = ptItem as? List<*> ?: continue
                if (pair.size < 2) continue
                val x = (pair[0] as? Number)?.toDouble() ?: continue
                val z = (pair[1] as? Number)?.toDouble() ?: continue
                if (!x.isFinite() || !z.isFinite()) continue
                rawPts.add(x.toFloat() to z.toFloat())
            }
            if (rawPts.size < 4) continue

            val rawZones = obj["surfaceZones"] as? List<*> ?: emptyList<Any>()
            val surfaceZones = rawZones.mapNotNull { zItem ->
                val zObj = zItem as? Map<*, *> ?: return@mapNotNull null
                com.example.game.model.TrackSurfaceZone(
                    t0 = num(zObj, "t0", 0f),
                    t1 = num(zObj, "t1", 1f),
                    surface = com.example.game.model.TrackSurface.fromKey(zObj["surface"] as? String)
                )
            }

            val rawShortcuts = obj["shortcuts"] as? List<*> ?: emptyList<Any>()
            val shortcuts = rawShortcuts.mapNotNull { sItem ->
                val sObj = sItem as? Map<*, *> ?: return@mapNotNull null
                com.example.game.model.TrackShortcutSpec(
                    tA = num(sObj, "tA", 0.1f),
                    tB = num(sObj, "tB", 0.2f),
                    surface = com.example.game.model.TrackSurface.fromKey(sObj["surface"] as? String),
                    label = str(sObj, "label", "SHORTCUT")
                )
            }

            val jumpObj = obj["jump"] as? Map<*, *>
            val jump = if (jumpObj != null) {
                com.example.game.model.TrackJumpSpec(
                    launchStartT = num(jumpObj, "launchStartT", 0.3f),
                    gapStartT = num(jumpObj, "gapStartT", 0.32f),
                    gapEndT = num(jumpObj, "gapEndT", 0.34f),
                    landEndT = num(jumpObj, "landEndT", 0.36f),
                    launchPeakY = num(jumpObj, "launchPeakY", 12f),
                    landCatchY = num(jumpObj, "landCatchY", 10.5f),
                    airApexAddY = num(jumpObj, "airApexAddY", 8.5f),
                    waterY = optNum(jumpObj, "waterY"),
                    channelHalfWidth = num(jumpObj, "channelHalfWidth", 65f),
                    channelPerpHalf = num(jumpObj, "channelPerpHalf", 420f),
                    badge = str(jumpObj, "badge", "AIR JUMP!"),
                    pierColorArgb = parseColorArgb(jumpObj["pierColor"], 0xFF475569.toInt()),
                    pierDepth = num(jumpObj, "pierDepth", 12f),
                    style = com.example.game.model.JumpStyle.fromKey(jumpObj["style"] as? String)
                )
            } else {
                null
            }

            val elevObj = obj["elevation"] as? Map<*, *>
            val elevation = if (elevObj != null) {
                com.example.game.model.ElevationProfile(
                    kind = com.example.game.model.ElevationKind.fromKey(elevObj["kind"] as? String),
                    baseOffset = num(elevObj, "baseOffset", 0f),
                    minElev = num(elevObj, "minElev", 0f)
                )
            } else {
                com.example.game.model.ElevationProfile()
            }

            val rawProps = obj["props"] as? List<*> ?: emptyList<Any>()
            val props = rawProps.mapNotNull { pItem ->
                val pObj = pItem as? Map<*, *> ?: return@mapNotNull null
                val type = com.example.game.model.LandmarkType.fromKey(pObj["type"] as? String)
                    ?: return@mapNotNull null
                com.example.game.model.TrackPropSpec(
                    type = type,
                    count = (pObj["count"] as? Number)?.toInt() ?: 1,
                    minOffset = num(pObj, "minOffset", 28f),
                    maxOffset = num(pObj, "maxOffset", 110f),
                    worldX = optNum(pObj, "worldX"),
                    worldZ = optNum(pObj, "worldZ"),
                    tPos = optNum(pObj, "tPos"),
                    label = str(pObj, "label")
                )
            }

            val trackMeta = com.example.game.model.TrackId.fromSlug(id)
            val recipe = com.example.game.model.TrackRecipe(
                id = id,
                numericId = (obj["numericId"] as? Number)?.toInt() ?: trackMeta?.id ?: 0,
                displayName = str(obj, "displayName", trackMeta?.displayName ?: id).take(40),
                targetLengthM = num(obj, "targetLengthM", 12_000f),
                roadHalfWidth = num(obj, "roadHalfWidth", 6.0f),
                hasHills = bool(obj, "hasHills", true),
                skipEmbankments = bool(obj, "skipEmbankments", false),
                seed = (obj["seed"] as? Number)?.toInt() ?: 77,
                defaultSlopePct = num(obj, "defaultSlopePct", 24f),
                biome = com.example.game.model.TrackBiome.fromKey(obj["biome"] as? String),
                weather = com.example.game.model.TrackWeather.fromKey(obj["weather"] as? String),
                rawPts = rawPts,
                surfaceZones = surfaceZones,
                shortcuts = shortcuts,
                jump = jump,
                elevation = elevation,
                scenicBase = num(obj, "scenicBase", 0f),
                scenicAmp = num(obj, "scenicAmp", 0f),
                oasisX = optNum(obj, "oasisX"),
                oasisZ = optNum(obj, "oasisZ"),
                oasisRadius = num(obj, "oasisRadius", 108f),
                hasEastOcean = bool(obj, "hasEastOcean", false),
                props = props,
                isSandbox = false
            ).sanitized()

            if (recipe.isValid()) {
                out[id] = recipe
            }
        }
        return out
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
