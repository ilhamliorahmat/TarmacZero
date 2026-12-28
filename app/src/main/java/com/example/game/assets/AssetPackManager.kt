package com.example.game.assets

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.game.model.ProceduralCarBlueprint
import com.example.game.model.TrackRecipe
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream

/**
 * Manages optional external data packs stored under filesDir/asset_packs/<packId>/.
 * Supports lightweight JSON blueprints (cars.json, maps.json stub), tiling textures,
 * and optional audio cues. Uses HTTPS manifest failover, per-part multi-origin failover,
 * byte-level progress callbacks, cancellation, SHA-256 verification, zip-slip checks,
 * atomic staging swaps, and SAF local .zip import.
 */
class AssetPackManager(private val context: Context) {

    private val rootDir: File = File(context.filesDir, "asset_packs").apply { mkdirs() }
    private val indexFile: File = File(rootDir, "installed_index.json")
    private val stagingRoot: File = File(context.cacheDir, "asset_staging").apply { mkdirs() }
    private val revisionCounter = AtomicInteger(1)
    private val cancelRequested = AtomicBoolean(false)
    private val ioLock = Any()

    private data class StoredPackRecord(
        val packId: String,
        val name: String,
        val version: String,
        val signature: String,
        val sizeBytes: Long,
        val slotsFound: List<String>,
        val category: AssetPackCategory = AssetPackCategory.DATA
    )

    fun cancelCurrentOperation() {
        cancelRequested.set(true)
    }

    fun listInstalledPacks(enabledPackIds: Set<String>): List<InstalledAssetPack> {
        synchronized(ioLock) {
            return readIndex().map { rec ->
                InstalledAssetPack(
                    packId = rec.packId,
                    name = rec.name,
                    version = rec.version,
                    signature = rec.signature,
                    sizeBytes = rec.sizeBytes,
                    enabled = enabledPackIds.isEmpty() || enabledPackIds.contains(rec.packId),
                    slotsFound = rec.slotsFound,
                    category = rec.category
                )
            }.sortedBy { it.name.lowercase(Locale.US) }
        }
    }

    fun deletePack(packId: String): Boolean {
        if (!AssetSecurity.isSafePackId(packId)) return false
        synchronized(ioLock) {
            val dir = File(rootDir, packId)
            val deleted = if (dir.exists()) dir.deleteRecursively() else true
            val remaining = readIndex().filterNot { it.packId == packId }
            writeIndex(remaining)
            return deleted
        }
    }

    fun importPackFromUri(uri: Uri, onStatus: (String) -> Unit = {}): Result<InstalledAssetPack> {
        cancelRequested.set(false)
        return runCatching {
            onStatus("Reading local zip package...")
            val inferredId = inferPackIdFromUri(uri)
            val stageDir = createFreshStagingDir("local_$inferredId")
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Unable to open selected file")
                inputStream.use { stream ->
                    extractZipSafe(stream, stageDir, runningTotal = LongArray(1))
                }
                val meta = readOptionalPackMeta(stageDir, inferredId)
                val normalizedStage = normalizeStageRoot(stageDir)
                val slots = detectSlotsAndCues(normalizedStage)
                if (slots.isEmpty()) {
                    throw IllegalArgumentException(
                        "No supported data found in zip (expected cars.json, maps.json, asphalt_tex, ground_tex, or audio cues)"
                    )
                }
                val installedBytes = commitStagedPack(meta.packId, normalizedStage)
                val record = StoredPackRecord(
                    packId = meta.packId,
                    name = meta.name,
                    version = meta.version,
                    signature = "local:${meta.version}:${System.currentTimeMillis()}",
                    sizeBytes = installedBytes,
                    slotsFound = slots,
                    category = meta.category
                )
                upsertIndexRecord(record)
                InstalledAssetPack(
                    packId = record.packId,
                    name = record.name,
                    version = record.version,
                    signature = record.signature,
                    sizeBytes = record.sizeBytes,
                    enabled = true,
                    slotsFound = record.slotsFound,
                    category = record.category
                )
            } finally {
                stageDir.deleteRecursively()
            }
        }
    }

    fun fetchCatalog(
        currentAppVersion: String,
        primaryUrl: String,
        mirrorUrl: String,
        builtInFallbackUrl: String = "",
        onStatus: (String) -> Unit = {}
    ): Result<AssetCatalogSnapshot> {
        cancelRequested.set(false)
        val candidates = buildManifestCandidates(primaryUrl, mirrorUrl, builtInFallbackUrl)
        if (candidates.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter a manifest HTTPS URL first"))
        }
        for ((_, url) in candidates) {
            if (!AssetSecurity.isSafeHttpsUrl(url)) {
                return Result.failure(IllegalArgumentException("Only valid https:// URLs are allowed"))
            }
        }

        val allOrigins = candidates.mapNotNull { (_, url) -> originBaseUrl(url) }.distinct()
        val errors = mutableListOf<String>()

        for ((hostLabel, manifestUrl) in candidates) {
            checkCancelled()
            try {
                onStatus("Checking $hostLabel catalog...")
                val manifestBytes = downloadBytesHttps(
                    startUrl = manifestUrl,
                    maxBytes = AssetSecurity.MAX_MANIFEST_BYTES,
                    expectZip = false,
                    onProgress = { _, _ -> }
                )
                val manifest = AssetSecurity.parseManifestJson(String(manifestBytes, Charsets.UTF_8))
                val installedMap = synchronized(ioLock) { readIndex().associateBy { it.packId } }
                val primaryOrigin = originBaseUrl(manifestUrl)
                val orderedOrigins = buildList {
                    if (primaryOrigin != null) add(primaryOrigin)
                    for (origin in allOrigins) {
                        if (origin != primaryOrigin) add(origin)
                    }
                }

                val entries = manifest.packs.map { entry ->
                    val installedRec = installedMap[entry.packId]
                    val installedOnDisk = installedRec != null && File(rootDir, entry.packId).isDirectory
                    val compatible = AssetSecurity.isAppVersionCompatible(currentAppVersion, entry.minAppVersion)
                    val updateAvailable = !installedOnDisk || installedRec.signature != entry.combinedSignature
                    RemotePackCatalogEntry(
                        entry = entry,
                        originBaseUrls = orderedOrigins,
                        compatible = compatible,
                        installedVersion = if (installedOnDisk) installedRec.version else null,
                        installed = installedOnDisk,
                        updateAvailable = updateAvailable
                    )
                }

                return Result.success(
                    AssetCatalogSnapshot(
                        sourceLabel = hostLabel,
                        entries = entries,
                        allOriginBaseUrls = orderedOrigins,
                        updatedAt = manifest.updatedAt
                    )
                )
            } catch (ce: CancellationException) {
                return Result.failure(ce)
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                Log.w(TAG, "Catalog fetch failed via $hostLabel ($manifestUrl): $msg")
                errors.add("$hostLabel: $msg")
            }
        }
        return Result.failure(IllegalStateException(errors.joinToString(" | ")))
    }

    fun installSinglePack(
        catalogEntry: RemotePackCatalogEntry,
        currentAppVersion: String,
        onProgress: (String, Float?) -> Unit
    ): Result<InstalledAssetPack> {
        cancelRequested.set(false)
        return runCatching {
            val entry = catalogEntry.entry
            if (!AssetSecurity.isAppVersionCompatible(currentAppVersion, entry.minAppVersion)) {
                throw IllegalStateException("Requires app version ${entry.minAppVersion} or newer")
            }
            val stageDir = createFreshStagingDir(entry.packId)
            try {
                val runningTotal = LongArray(1)
                val totalExpectedBytes = entry.totalSizeBytes.coerceAtLeast(0L)
                var completedBytes = 0L

                entry.parts.forEachIndexed { index, part ->
                    checkCancelled()
                    val partFile = File(stageDir, "_part_${index}_${part.filename}")
                    val partUrls = buildPartFailoverUrls(part, catalogEntry.originBaseUrls)
                    var downloaded = false
                    var lastErr: Exception? = null

                    for ((attemptIdx, url) in partUrls.withIndex()) {
                        checkCancelled()
                        val label = if (attemptIdx == 0) "part ${index + 1}/${entry.parts.size}" else "mirror ${attemptIdx + 1}"
                        onProgress(
                            "Downloading ${entry.name} ($label)...",
                            if (totalExpectedBytes > 0L) (completedBytes.toFloat() / totalExpectedBytes.toFloat()).coerceIn(0f, 1f) else null
                        )
                        try {
                            downloadFileHttps(
                                startUrl = url,
                                target = partFile,
                                maxBytes = AssetSecurity.MAX_PART_BYTES,
                                expectZip = true
                            ) { readNow, partLen ->
                                val denom = if (totalExpectedBytes > 0L) totalExpectedBytes else partLen
                                if (denom > 0L) {
                                    val frac = ((completedBytes + readNow).toFloat() / denom.toFloat()).coerceIn(0f, 1f)
                                    onProgress("Downloading ${entry.name} ($label)...", frac)
                                }
                            }
                            val actualSha = AssetSecurity.sha256Hex(partFile)
                            if (!actualSha.equals(part.sha256, ignoreCase = true)) {
                                throw SecurityException("SHA-256 mismatch on ${part.filename}")
                            }
                            if (part.sizeBytes > 0L && partFile.length() != part.sizeBytes) {
                                throw SecurityException("Unexpected file size on ${part.filename}")
                            }
                            downloaded = true
                            break
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            partFile.delete()
                            lastErr = e
                            Log.w(TAG, "Part failover for ${part.filename} via $url failed: ${e.message}")
                        }
                    }

                    if (!downloaded) {
                        throw lastErr ?: IllegalStateException("Failed downloading ${part.filename}")
                    }

                    completedBytes += if (part.sizeBytes > 0L) part.sizeBytes else partFile.length()
                    onProgress("Extracting ${entry.name}...", null)
                    partFile.inputStream().use { stream ->
                        extractZipSafe(stream, stageDir, runningTotal)
                    }
                    partFile.delete()
                }

                val normalizedStage = normalizeStageRoot(stageDir)
                val slots = detectSlotsAndCues(normalizedStage)
                val sizeBytes = commitStagedPack(entry.packId, normalizedStage)
                val record = StoredPackRecord(
                    packId = entry.packId,
                    name = entry.name,
                    version = entry.version,
                    signature = entry.combinedSignature,
                    sizeBytes = sizeBytes,
                    slotsFound = slots,
                    category = entry.category
                )
                upsertIndexRecord(record)
                InstalledAssetPack(
                    packId = record.packId,
                    name = record.name,
                    version = record.version,
                    signature = record.signature,
                    sizeBytes = record.sizeBytes,
                    enabled = true,
                    slotsFound = record.slotsFound,
                    category = record.category
                )
            } finally {
                stageDir.deleteRecursively()
            }
        }
    }

    fun installBatchPacks(
        catalogEntries: List<RemotePackCatalogEntry>,
        currentAppVersion: String,
        onProgress: (String, Float?, String?) -> Unit
    ): Result<String> {
        cancelRequested.set(false)
        val targets = catalogEntries.filter { it.compatible && it.updateAvailable }
        if (targets.isEmpty()) {
            return Result.success("All selected packs are already up to date.")
        }
        var installedCount = 0
        for ((idx, item) in targets.withIndex()) {
            if (cancelRequested.get()) {
                return Result.failure(CancellationException("Download cancelled"))
            }
            val packBase = idx.toFloat() / targets.size.toFloat()
            val packSpan = 1f / targets.size.toFloat()
            val res = installSinglePack(item, currentAppVersion) { msg, frac ->
                val totalFrac = if (frac != null) {
                    (packBase + frac.coerceIn(0f, 1f) * packSpan).coerceIn(0f, 1f)
                } else {
                    packBase.coerceIn(0f, 1f)
                }
                onProgress("(${idx + 1}/${targets.size}) $msg", totalFrac, item.entry.packId)
            }
            res.getOrElse { return Result.failure(it) }
            installedCount++
        }
        return Result.success("Installed $installedCount pack(s).")
    }

    fun syncFromManifests(
        currentAppVersion: String,
        primaryUrl: String,
        mirrorUrl: String,
        builtInFallbackUrl: String = "",
        onProgress: (String, Float?) -> Unit
    ): Result<String> {
        val catalogResult = fetchCatalog(
            currentAppVersion = currentAppVersion,
            primaryUrl = primaryUrl,
            mirrorUrl = mirrorUrl,
            builtInFallbackUrl = builtInFallbackUrl,
            onStatus = { onProgress(it, null) }
        )
        val catalog = catalogResult.getOrElse { return Result.failure(it) }
        if (catalog.entries.isEmpty()) {
            return Result.success("Catalog reachable. No data packs published yet.")
        }

        var downloadedCount = 0
        var upToDateCount = 0
        var skippedIncompatible = 0

        for (item in catalog.entries) {
            if (!item.compatible) {
                skippedIncompatible++
                continue
            }
            if (!item.updateAvailable) {
                upToDateCount++
                continue
            }
            val installRes = installSinglePack(item, currentAppVersion, onProgress)
            installRes.getOrElse { return Result.failure(it) }
            downloadedCount++
        }

        val summary = buildString {
            when {
                downloadedCount > 0 -> append("Installed/updated $downloadedCount pack(s) from ${catalog.sourceLabel} ($upToDateCount up to date).")
                else -> append("All $upToDateCount compatible pack(s) are up to date.")
            }
            if (skippedIncompatible > 0) {
                append(" Skipped $skippedIncompatible pack(s) requiring a newer app version.")
            }
        }
        return Result.success(summary)
    }

    fun loadActiveAssets(enabledPackIds: Set<String>): LoadedAssetSnapshot {
        val textures = LinkedHashMap<AssetSlot, ByteArray>()
        val carBlueprints = LinkedHashMap<String, ProceduralCarBlueprint>()
        val mapRecipes = LinkedHashMap<String, TrackRecipe>()

        val packs = synchronized(ioLock) {
            readIndex().filter { enabledPackIds.isEmpty() || enabledPackIds.contains(it.packId) }
        }
        val activeDirs = packs.map { File(rootDir, it.packId) }.filter { it.isDirectory }
        if (activeDirs.isEmpty()) {
            return LoadedAssetSnapshot(revisionCounter.incrementAndGet(), emptyMap(), emptyMap(), emptyMap())
        }

        for (dir in activeDirs) {
            val files = collectFilesRecursive(dir)
            val carsFile = files.firstOrNull { it.name.equals("cars.json", ignoreCase = true) }
            if (carsFile != null && carsFile.length() in 1L..AssetSecurity.MAX_MANIFEST_BYTES) {
                try {
                    val parsed = AssetSecurity.parseCarBlueprintsJson(carsFile.readText(Charsets.UTF_8))
                    for ((carId, bp) in parsed) {
                        if (!carBlueprints.containsKey(carId)) {
                            carBlueprints[carId] = bp
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed parsing cars.json in ${dir.name}: ${e.message}")
                }
            }
            val mapsFile = files.firstOrNull { it.name.equals("maps.json", ignoreCase = true) }
            if (mapsFile != null && mapsFile.length() in 1L..AssetSecurity.MAX_MANIFEST_BYTES) {
                try {
                    val parsedMaps = AssetSecurity.parseMapRecipesJson(mapsFile.readText(Charsets.UTF_8))
                    for ((mapId, recipe) in parsedMaps) {
                        if (!mapRecipes.containsKey(mapId)) {
                            mapRecipes[mapId] = recipe
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed parsing maps.json in ${dir.name}: ${e.message}")
                }
            }
            for (slot in TEXTURE_SLOTS) {
                if (textures.containsKey(slot)) continue
                val texFile = findSlotFile(files, slot.key, IMAGE_EXTENSIONS) ?: continue
                if (texFile.length() in 1L..AssetSecurity.MAX_SINGLE_FILE_BYTES) {
                    try {
                        textures[slot] = texFile.readBytes()
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed reading texture ${texFile.name}: ${e.message}")
                    }
                }
            }
        }
        return LoadedAssetSnapshot(
            revision = revisionCounter.incrementAndGet(),
            textures = textures,
            carBlueprintsById = carBlueprints,
            mapRecipesById = mapRecipes
        )
    }

    fun findAudioCueFiles(enabledPackIds: Set<String>): Map<AudioCue, File> {
        val result = LinkedHashMap<AudioCue, File>()
        val packs = synchronized(ioLock) {
            readIndex().filter { enabledPackIds.isEmpty() || enabledPackIds.contains(it.packId) }
        }
        val activeDirs = packs.map { File(rootDir, it.packId) }.filter { it.isDirectory }
        for (dir in activeDirs) {
            val files = collectFilesRecursive(dir)
            for (cue in AudioCue.entries) {
                if (result.containsKey(cue)) continue
                val f = findSlotFile(files, cue.key, AUDIO_EXTENSIONS)
                if (f != null && f.length() > 0L) {
                    result[cue] = f
                }
            }
        }
        return result
    }

    private fun checkCancelled() {
        if (cancelRequested.get()) {
            throw CancellationException("Download cancelled")
        }
    }

    private fun downloadBytesHttps(
        startUrl: String,
        maxBytes: Long,
        expectZip: Boolean,
        onProgress: (Long, Long) -> Unit
    ): ByteArray {
        val tmp = File(stagingRoot, "tmp_${System.nanoTime()}.bin")
        try {
            downloadFileHttps(startUrl, tmp, maxBytes, expectZip, onProgress)
            return tmp.readBytes()
        } finally {
            tmp.delete()
        }
    }

    private fun downloadFileHttps(
        startUrl: String,
        target: File,
        maxBytes: Long,
        expectZip: Boolean,
        onProgress: (Long, Long) -> Unit
    ) {
        var currentUrl = startUrl
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            checkCancelled()
            if (!AssetSecurity.isSafeHttpsUrl(currentUrl)) {
                throw SecurityException("Blocked non-HTTPS URL or invalid host")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("Accept", if (expectZip) "application/zip,application/octet-stream,*/*" else "application/json,*/*")
                setRequestProperty("User-Agent", "TarmacZero-Android/2.0")
            }
            try {
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirect missing Location header")
                    val resolved = URI(currentUrl).resolve(location).toString()
                    if (!AssetSecurity.isSafeHttpsUrl(resolved)) {
                        throw SecurityException("Blocked unsafe redirect target")
                    }
                    currentUrl = resolved
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code")
                }

                val declaredLength = conn.contentLengthLong
                if (declaredLength > maxBytes) {
                    throw SecurityException("Download exceeds limit ($declaredLength bytes)")
                }
                val contentType = conn.contentType
                val input = BufferedInputStream(conn.inputStream, 16 * 1024)
                input.use { bis ->
                    bis.mark(1024)
                    val peek = ByteArray(1024)
                    val peekLen = bis.read(peek)
                    val prefix = if (peekLen > 0) peek.copyOf(peekLen) else ByteArray(0)
                    bis.reset()

                    if (AssetSecurity.looksLikeHtmlChallenge(prefix, contentType)) {
                        throw IllegalStateException(
                            "Host returned an anti-bot HTML page instead of the asset file"
                        )
                    }
                    if (expectZip && (prefix.size < 4 || prefix[0] != 0x50.toByte() || prefix[1] != 0x4B.toByte())) {
                        throw IllegalStateException("Downloaded file is not a valid zip archive")
                    }

                    FileOutputStream(target).use { out ->
                        val buf = ByteArray(16 * 1024)
                        var total = 0L
                        var lastReportBytes = 0L
                        while (true) {
                            checkCancelled()
                            val n = bis.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > maxBytes) {
                                throw SecurityException("Download exceeded max size ($maxBytes bytes)")
                            }
                            out.write(buf, 0, n)
                            if (total - lastReportBytes >= 16_384L) {
                                lastReportBytes = total
                                onProgress(total, declaredLength)
                            }
                        }
                        onProgress(total, declaredLength.coerceAtLeast(total))
                    }
                }
                return
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects while downloading asset")
    }

    private fun extractZipSafe(input: InputStream, destDir: File, runningTotal: LongArray) {
        val canonicalRoot = destDir.canonicalPath + File.separator
        var entryCount = 0
        ZipInputStream(BufferedInputStream(input)).use { zis ->
            while (true) {
                checkCancelled()
                val entry = zis.nextEntry ?: break
                entryCount++
                if (entryCount > AssetSecurity.MAX_ZIP_ENTRIES) {
                    throw SecurityException("Zip archive contains too many entries")
                }
                val cleanName = entry.name.replace('\\', '/').trimStart('/')
                if (cleanName.isEmpty()) continue
                if (!AssetSecurity.isValidRelativeZipPath(entry.name)) {
                    throw SecurityException("Blocked unsafe path in zip: ${entry.name}")
                }
                val outFile = File(destDir, cleanName)
                val outCanonical = outFile.canonicalPath
                if (!outCanonical.startsWith(canonicalRoot) && outCanonical != destDir.canonicalPath) {
                    throw SecurityException("Blocked zip-slip entry: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    val buf = ByteArray(16 * 1024)
                    var fileBytes = 0L
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            fileBytes += n
                            runningTotal[0] += n
                            if (fileBytes > AssetSecurity.MAX_SINGLE_FILE_BYTES) {
                                throw SecurityException("File too large in zip: ${entry.name}")
                            }
                            if (runningTotal[0] > AssetSecurity.MAX_PACK_UNCOMPRESSED_BYTES) {
                                throw SecurityException("Asset pack exceeds extracted size limit")
                            }
                            fos.write(buf, 0, n)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun commitStagedPack(packId: String, stageDir: File): Long {
        if (!AssetSecurity.isSafePackId(packId)) {
            throw IllegalArgumentException("Invalid packId: $packId")
        }
        synchronized(ioLock) {
            val finalDir = File(rootDir, packId)
            val backupDir = File(rootDir, "${packId}_old_${System.nanoTime()}")
            val stagingTarget = File(rootDir, "${packId}_new_${System.nanoTime()}")
            copyDirRecursive(stageDir, stagingTarget)
            try {
                if (finalDir.exists() && !finalDir.renameTo(backupDir)) {
                    finalDir.deleteRecursively()
                }
                if (!stagingTarget.renameTo(finalDir)) {
                    copyDirRecursive(stagingTarget, finalDir)
                    stagingTarget.deleteRecursively()
                }
                if (backupDir.exists()) backupDir.deleteRecursively()
            } catch (e: Exception) {
                if (!finalDir.exists() && backupDir.exists()) {
                    backupDir.renameTo(finalDir)
                }
                stagingTarget.deleteRecursively()
                throw e
            }
            return directorySizeBytes(finalDir)
        }
    }

    private fun upsertIndexRecord(record: StoredPackRecord) {
        synchronized(ioLock) {
            val current = readIndex().filterNot { it.packId == record.packId }.toMutableList()
            current.add(record)
            writeIndex(current)
        }
    }

    private fun readIndex(): List<StoredPackRecord> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val arr = MiniJson.parseArray(indexFile.readText(Charsets.UTF_8))
            arr.mapNotNull { item ->
                val obj = item as? Map<*, *> ?: return@mapNotNull null
                val packId = (obj["packId"] as? String).orEmpty()
                if (!AssetSecurity.isSafePackId(packId)) return@mapNotNull null
                if (!File(rootDir, packId).isDirectory) return@mapNotNull null
                val slots = (obj["slotsFound"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                StoredPackRecord(
                    packId = packId,
                    name = (obj["name"] as? String).orEmpty().ifEmpty { packId },
                    version = (obj["version"] as? String).orEmpty().ifEmpty { "1.0.0" },
                    signature = (obj["signature"] as? String).orEmpty(),
                    sizeBytes = (obj["sizeBytes"] as? Number)?.toLong() ?: 0L,
                    slotsFound = slots,
                    category = AssetPackCategory.fromKey(obj["category"] as? String)
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed reading installed pack index: ${e.message}")
            emptyList()
        }
    }

    private fun writeIndex(records: List<StoredPackRecord>) {
        val sb = StringBuilder()
        sb.append('[')
        records.forEachIndexed { idx, r ->
            if (idx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"packId\":").append(MiniJson.escapeString(r.packId)).append(',')
            sb.append("\"name\":").append(MiniJson.escapeString(r.name)).append(',')
            sb.append("\"version\":").append(MiniJson.escapeString(r.version)).append(',')
            sb.append("\"category\":").append(MiniJson.escapeString(r.category.key)).append(',')
            sb.append("\"signature\":").append(MiniJson.escapeString(r.signature)).append(',')
            sb.append("\"sizeBytes\":").append(r.sizeBytes).append(',')
            sb.append("\"slotsFound\":[")
            r.slotsFound.forEachIndexed { si, s ->
                if (si > 0) sb.append(',')
                sb.append(MiniJson.escapeString(s))
            }
            sb.append("]}")
        }
        sb.append(']')
        val tmp = File(rootDir, "installed_index.tmp")
        tmp.writeText(sb.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(indexFile)) {
            indexFile.writeText(sb.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private data class PackMeta(
        val packId: String,
        val name: String,
        val version: String,
        val category: AssetPackCategory
    )

    private fun readOptionalPackMeta(stageDir: File, fallbackId: String): PackMeta {
        val normalized = normalizeStageRoot(stageDir)
        val metaFile = File(normalized, "pack.json")
        if (!metaFile.isFile || metaFile.length() > 32 * 1024L) {
            return PackMeta(fallbackId, fallbackId.replace('_', ' ').replace('-', ' '), "local", AssetPackCategory.DATA)
        }
        return try {
            val obj = MiniJson.parseObject(metaFile.readText(Charsets.UTF_8))
            val rawId = (obj["packId"] as? String)?.trim()?.lowercase(Locale.US).orEmpty()
            val id = if (AssetSecurity.isSafePackId(rawId)) rawId else fallbackId
            val name = (obj["name"] as? String)?.trim().orEmpty().ifEmpty { id }
            val version = (obj["version"] as? String)?.trim().orEmpty().ifEmpty { "local" }
            val category = AssetPackCategory.fromKey(obj["category"] as? String)
            PackMeta(id, name.take(64), version.take(32), category)
        } catch (_: Exception) {
            PackMeta(fallbackId, fallbackId, "local", AssetPackCategory.DATA)
        }
    }

    private fun normalizeStageRoot(stageDir: File): File {
        val entries = stageDir.listFiles().orEmpty().filterNot { it.name.startsWith("_part_") || it.name == "__MACOSX" }
        return if (entries.size == 1 && entries[0].isDirectory) entries[0] else stageDir
    }

    private fun detectSlotsAndCues(dir: File): List<String> {
        val files = collectFilesRecursive(dir)
        val found = LinkedHashSet<String>()
        val carsFile = files.firstOrNull { it.name.equals("cars.json", ignoreCase = true) }
        if (carsFile != null && carsFile.length() in 1L..AssetSecurity.MAX_MANIFEST_BYTES) {
            try {
                val parsed = AssetSecurity.parseCarBlueprintsJson(carsFile.readText(Charsets.UTF_8))
                parsed.keys.forEach { found.add("car:$it") }
            } catch (_: Exception) {
                // Ignore malformed optional cars.json
            }
        }
        val mapsFile = files.firstOrNull { it.name.equals("maps.json", ignoreCase = true) }
        if (mapsFile != null && mapsFile.length() in 1L..AssetSecurity.MAX_MANIFEST_BYTES) {
            try {
                val parsed = AssetSecurity.parseMapRecipesJson(mapsFile.readText(Charsets.UTF_8))
                parsed.keys.forEach { found.add("map:$it") }
            } catch (_: Exception) {
                // Ignore malformed optional maps.json
            }
        }
        for (slot in TEXTURE_SLOTS) {
            if (findSlotFile(files, slot.key, IMAGE_EXTENSIONS) != null) found.add(slot.key)
        }
        for (cue in AudioCue.entries) {
            if (findSlotFile(files, cue.key, AUDIO_EXTENSIONS) != null) found.add(cue.key)
        }
        return found.toList()
    }

    private fun findSlotFile(files: List<File>, slotKey: String, extensions: Set<String>): File? {
        val target = slotKey.lowercase(Locale.US)
        return files.firstOrNull { f ->
            val ext = f.extension.lowercase(Locale.US)
            ext in extensions && f.nameWithoutExtension.lowercase(Locale.US) == target
        } ?: files.firstOrNull { f ->
            val ext = f.extension.lowercase(Locale.US)
            val base = f.nameWithoutExtension.lowercase(Locale.US)
            ext in extensions && (base.startsWith("${target}_") || base.startsWith("${target}-"))
        }
    }

    private fun collectFilesRecursive(dir: File): List<File> {
        val out = ArrayList<File>()
        dir.walkTopDown().maxDepth(4).forEach { f ->
            if (f.isFile && !f.name.startsWith(".")) out.add(f)
        }
        return out.sortedBy { it.path.lowercase(Locale.US) }
    }

    private fun inferPackIdFromUri(uri: Uri): String {
        val last = uri.lastPathSegment.orEmpty().substringAfterLast('/')
        val base = last.substringBeforeLast('.').lowercase(Locale.US)
            .replace(Regex("[^a-z0-9_-]"), "_")
            .trim('_', '-')
            .take(36)
        return if (AssetSecurity.isSafePackId(base)) base else "local_pack"
    }

    private fun createFreshStagingDir(prefix: String): File {
        val dir = File(stagingRoot, "${prefix}_${System.nanoTime()}")
        if (dir.exists()) dir.deleteRecursively()
        dir.mkdirs()
        return dir
    }

    private fun copyDirRecursive(src: File, dst: File) {
        dst.mkdirs()
        src.walkTopDown().forEach { f ->
            val rel = f.relativeTo(src).path
            if (rel.isEmpty()) return@forEach
            val target = File(dst, rel)
            if (f.isDirectory) {
                target.mkdirs()
            } else {
                target.parentFile?.mkdirs()
                f.copyTo(target, overwrite = true)
            }
        }
    }

    private fun directorySizeBytes(dir: File): Long {
        var total = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile) total += f.length()
        }
        return total
    }

    companion object {
        private const val TAG = "AssetPackManager"
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val READ_TIMEOUT_MS = 25_000
        private const val MAX_REDIRECTS = 5

        private val TEXTURE_SLOTS = listOf(AssetSlot.ASPHALT_TEX, AssetSlot.GROUND_TEX)
        private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")
        private val AUDIO_EXTENSIONS = setOf("ogg", "wav", "mp3")

        fun originBaseUrl(manifestUrl: String): String? {
            val trimmed = manifestUrl.trim().substringBefore('?').substringBefore('#')
            val slash = trimmed.lastIndexOf('/')
            if (slash <= "https://".length) return null
            val base = trimmed.substring(0, slash)
            return if (AssetSecurity.isSafeHttpsUrl(base)) base else null
        }

        fun buildPartFailoverUrls(part: AssetPackPart, originBaseUrls: List<String>): List<String> {
            val out = ArrayList<String>(originBaseUrls.size + 1)
            val seen = HashSet<String>()
            fun add(url: String) {
                val trimmed = url.trim()
                if (trimmed.isNotEmpty() && AssetSecurity.isSafeHttpsUrl(trimmed) && seen.add(trimmed)) {
                    out.add(trimmed)
                }
            }
            add(part.url)
            for (base in originBaseUrls) {
                add("${base.trimEnd('/')}/${part.filename}")
            }
            return out
        }

        /**
         * Builds ordered, deduplicated (label, url) manifest candidates:
         * primary -> mirror -> built-in GitHub Releases fallback.
         */
        fun buildManifestCandidates(
            primaryUrl: String,
            mirrorUrl: String,
            builtInFallbackUrl: String
        ): List<Pair<String, String>> {
            val out = ArrayList<Pair<String, String>>(3)
            val seen = HashSet<String>()
            fun add(label: String, raw: String) {
                val url = raw.trim()
                if (url.isNotEmpty() && seen.add(url)) {
                    out.add(label to url)
                }
            }
            add("primary", primaryUrl)
            add("mirror", mirrorUrl)
            add("fallback", builtInFallbackUrl)
            return out
        }
    }
}
