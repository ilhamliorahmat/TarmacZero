package com.example.game.track

import com.example.game.model.BuiltInTrackRecipes
import com.example.game.model.TrackId
import com.example.game.model.TrackRecipe
import com.example.game.model.TrackShortcutSpec
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object TrackGenerator {

    private data class CacheKey(
        val trackId: TrackId,
        val recipeHash: Int,
        val slopeTenths: Int
    )

    private val trackCache = LinkedHashMap<CacheKey, TrackDefinition>(12)

    fun clearDlcCache() {
        synchronized(trackCache) {
            trackCache.entries.removeAll { !it.key.trackId.isBuiltIn }
        }
    }

    fun getTrack(
        trackId: TrackId,
        dlcRecipes: Map<String, TrackRecipe> = emptyMap(),
        slopePct: Float? = null
    ): TrackDefinition {
        val recipe = resolveRecipe(trackId, dlcRecipes)
        val effectiveSlope = (slopePct ?: recipe.defaultSlopePct).coerceIn(5f, 40f)
        val key = CacheKey(trackId, recipe.hashCode(), (effectiveSlope * 10f).toInt())
        synchronized(trackCache) {
            trackCache[key]?.let { return it }
            val built = buildFromRecipe(trackId, recipe, effectiveSlope)
            if (trackCache.size > 16) {
                val oldest = trackCache.keys.firstOrNull { !it.trackId.isBuiltIn }
                if (oldest != null) trackCache.remove(oldest)
            }
            trackCache[key] = built
            return built
        }
    }

    private fun resolveRecipe(trackId: TrackId, dlcRecipes: Map<String, TrackRecipe>): TrackRecipe {
        return BuiltInTrackRecipes.forTrack(trackId.slug, dlcRecipes)
            ?: BuiltInTrackRecipes.HIGHLAND
    }

    fun buildTrack(
        trackId: TrackId,
        dlcRecipes: Map<String, TrackRecipe> = emptyMap(),
        slopePct: Float? = null
    ): TrackDefinition {
        val recipe = resolveRecipe(trackId, dlcRecipes)
        val effectiveSlope = (slopePct ?: recipe.defaultSlopePct).coerceIn(5f, 40f)
        return buildFromRecipe(trackId, recipe, effectiveSlope)
    }

    fun buildFromRecipe(
        trackId: TrackId,
        recipe: TrackRecipe,
        slopePct: Float = recipe.defaultSlopePct
    ): TrackDefinition {
        val safeRecipe = recipe.sanitized()
        val cp = safeRecipe.rawPts.map { (x, z) -> Vec3(x, 0f, z) }
        val cpCount = cp.size.coerceAtLeast(4)
        val subdivisionsPerSegment = if (safeRecipe.isSandbox) 14 else 68
        val denseCount = cpCount * subdivisionsPerSegment

        val denseXZ = ArrayList<Vec3>(denseCount)
        for (i in 0 until cpCount) {
            val p0 = cp[(i - 1 + cpCount) % cpCount]
            val p1 = cp[i]
            val p2 = cp[(i + 1) % cpCount]
            val p3 = cp[(i + 2) % cpCount]
            for (s in 0 until subdivisionsPerSegment) {
                val u = s.toFloat() / subdivisionsPerSegment.toFloat()
                denseXZ.add(catmullRom(p0, p1, p2, p3, u))
            }
        }

        // Compute XZ arc length and scale cleanly to exact recipe.targetLengthM
        val cumLen = FloatArray(denseCount + 1)
        for (i in 0 until denseCount) {
            val a = denseXZ[i]
            val b = denseXZ[(i + 1) % denseCount]
            val dx = b.x - a.x
            val dz = b.z - a.z
            cumLen[i + 1] = cumLen[i] + sqrt(dx * dx + dz * dz)
        }
        val rawPerimeter = cumLen[denseCount].coerceAtLeast(0.01f)
        val scale = safeRecipe.targetLengthM / rawPerimeter

        // Uniform arc-length resampling keeps curvature, surface zones, and jump ramps exact
        val finalSampleCount = if (safeRecipe.isSandbox) 224 else 1080
        val resampledXZ = ArrayList<Pair<Float, Float>>(finalSampleCount)
        var cursor = 0
        for (i in 0 until finalSampleCount) {
            val targetDist = (i.toFloat() / finalSampleCount.toFloat()) * rawPerimeter
            while (cursor < denseCount - 1 && cumLen[cursor + 1] < targetDist) {
                cursor++
            }
            val segStart = cumLen[cursor]
            val segSpan = (cumLen[cursor + 1] - segStart).coerceAtLeast(1e-5f)
            val frac = ((targetDist - segStart) / segSpan).coerceIn(0f, 1f)
            val a = denseXZ[cursor]
            val b = denseXZ[(cursor + 1) % denseCount]
            val x = (a.x + (b.x - a.x) * frac) * scale
            val z = (a.z + (b.z - a.z) * frac) * scale
            resampledXZ.add(x to z)
        }

        // Center XZ bounding box around origin so landmark worldX/worldZ align predictably
        var rMinX = Float.MAX_VALUE
        var rMaxX = -Float.MAX_VALUE
        var rMinZ = Float.MAX_VALUE
        var rMaxZ = -Float.MAX_VALUE
        for ((x, z) in resampledXZ) {
            if (x < rMinX) rMinX = x
            if (x > rMaxX) rMaxX = x
            if (z < rMinZ) rMinZ = z
            if (z > rMaxZ) rMaxZ = z
        }
        val shiftX = if (safeRecipe.isSandbox) 0f else (rMinX + rMaxX) * 0.5f
        val shiftZ = if (safeRecipe.isSandbox) 0f else (rMinZ + rMaxZ) * 0.5f

        val rawPoints = ArrayList<Vec3>(finalSampleCount)
        val baseYArr = FloatArray(finalSampleCount)
        val inGapArr = BooleanArray(finalSampleCount)
        val jump = safeRecipe.jump

        for (i in 0 until finalSampleCount) {
            val t = i.toFloat() / finalSampleCount.toFloat()
            val x = resampledXZ[i].first - shiftX
            val z = resampledXZ[i].second - shiftZ
            val baseY = if (safeRecipe.hasHills) {
                safeRecipe.elevation.evaluate(x, z, slopePct)
            } else {
                safeRecipe.elevation.baseOffset
            }
            baseYArr[i] = baseY
            val rampOffset = jump?.rampOffsetAt(t)
            val finalY = if (jump == null) {
                baseY
            } else if (rampOffset == null) {
                inGapArr[i] = true
                baseY + jump.airborneArcOffsetAt(t)
            } else {
                baseY + rampOffset
            }
            rawPoints.add(Vec3(x, finalY, z))
        }

        val worldUp = Vec3(0f, 1f, 0f)
        val samples = ArrayList<TrackSample>(finalSampleCount)
        var runningDist = 0f
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE

        for (i in 0 until finalSampleCount) {
            val prev = rawPoints[(i - 1 + finalSampleCount) % finalSampleCount]
            val curr = rawPoints[i]
            val next = rawPoints[(i + 1) % finalSampleCount]

            if (i > 0) {
                runningDist += (curr - prev).length()
            }

            minX = min(minX, curr.x)
            maxX = max(maxX, curr.x)
            minZ = min(minZ, curr.z)
            maxZ = max(maxZ, curr.z)

            val forward = (next - prev).normalized()
            val flatForward = Vec3(forward.x, 0f, forward.z).normalized()
            val right = Vec3(-flatForward.z, 0f, flatForward.x).normalized()
            val up = right.cross(forward).normalized().let { u ->
                if (u.y < 0f) u * -1f else u
            }

            val d1 = Vec3(curr.x - prev.x, 0f, curr.z - prev.z).normalized()
            val d2 = Vec3(next.x - curr.x, 0f, next.z - curr.z).normalized()
            val dot = (d1.x * d2.x + d1.z * d2.z).coerceIn(-1f, 1f)
            val angle = acos(dot)
            val segLen = max(0.01f, sqrt((curr.x - prev.x) * (curr.x - prev.x) + (curr.z - prev.z) * (curr.z - prev.z)))
            val curvature = angle / segLen

            val safeUp = (up * 0.85f + worldUp * 0.15f).normalized()
            val t = i.toFloat() / finalSampleCount.toFloat()
            val nearMouth = safeRecipe.shortcuts.any { sc ->
                abs(t - sc.tA) < 0.015f || abs(t - sc.tB) < 0.015f
            }

            samples.add(
                TrackSample(
                    index = i,
                    position = curr,
                    forward = forward,
                    right = right,
                    up = safeUp,
                    distanceFromStart = runningDist,
                    curvature = curvature,
                    surface = safeRecipe.surfaceAt(t),
                    t = t,
                    baseY = baseYArr[i],
                    inGap = inGapArr[i],
                    nearShortcutMouth = nearMouth
                )
            )
        }

        val closingDist = (rawPoints.first() - rawPoints.last()).length()
        val totalLength = runningDist + closingDist

        val runtimeShortcuts = buildShortcuts(safeRecipe, samples, slopePct)

        val span = max(maxX - minX, maxZ - minZ).coerceAtLeast(1f)
        val cx = (minX + maxX) * 0.5f
        val cz = (minZ + maxZ) * 0.5f
        val minimapStep = max(2, finalSampleCount / 180)
        val minimapPts = ArrayList<MinimapPoint>(finalSampleCount / minimapStep + 2)
        for (i in 0 until finalSampleCount step minimapStep) {
            val p = samples[i].position
            minimapPts.add(
                MinimapPoint(
                    nx = 0.5f + ((p.x - cx) / span) * 0.86f,
                    nz = 0.5f + ((p.z - cz) / span) * 0.86f
                )
            )
        }

        return TrackDefinition(
            trackId = trackId,
            samples = samples,
            totalLength = totalLength,
            roadHalfWidth = safeRecipe.roadHalfWidth,
            minimapPoints = minimapPts,
            minX = minX,
            maxX = maxX,
            minZ = minZ,
            maxZ = maxZ,
            recipe = safeRecipe,
            shortcuts = runtimeShortcuts,
            jump = jump,
            slopePct = slopePct
        )
    }

    private fun buildShortcuts(
        recipe: TrackRecipe,
        mainSamples: List<TrackSample>,
        slopePct: Float
    ): List<TrackShortcutRuntime> {
        if (recipe.shortcuts.isEmpty() || mainSamples.size < 16) return emptyList()
        val n = mainSamples.size
        val out = ArrayList<TrackShortcutRuntime>(recipe.shortcuts.size)
        recipe.shortcuts.forEachIndexed { idx, spec ->
            val idxA = (spec.tA * n).toInt().coerceIn(0, n - 1)
            val idxB = (spec.tB * n).toInt().coerceIn(0, n - 1)
            val start = mainSamples[idxA]
            val end = mainSamples[idxB]
            val chordDx = end.position.x - start.position.x
            val chordDz = end.position.z - start.position.z
            val chordLen = sqrt(chordDx * chordDx + chordDz * chordDz)
            if (chordLen < 45f) return@forEachIndexed

            // Tangent-matched cubic Bezier: leaves and rejoins the main road smoothly (~0 deg kink, zero pointy snaps)
            val t0 = Vec3(start.forward.x, 0f, start.forward.z).normalized()
            val t1 = Vec3(end.forward.x, 0f, end.forward.z).normalized()
            val chordDir = Vec3(chordDx / chordLen, 0f, chordDz / chordLen)
            val dot0 = (t0.x * chordDir.x + t0.z * chordDir.z).coerceIn(0.25f, 1f)
            val dot1 = (t1.x * chordDir.x + t1.z * chordDir.z).coerceIn(0.25f, 1f)
            val lead0 = (chordLen * (0.24f + 0.10f * dot0)).coerceIn(28f, 220f)
            val lead1 = (chordLen * (0.24f + 0.10f * dot1)).coerceIn(28f, 220f)

            val p0x = start.position.x
            val p0z = start.position.z
            val p1x = p0x + t0.x * lead0
            val p1z = p0z + t0.z * lead0
            val p3x = end.position.x
            val p3z = end.position.z
            val p2x = p3x - t1.x * lead1
            val p2z = p3z - t1.z * lead1

            val segCount = 80
            val xs = FloatArray(segCount + 1)
            val zs = FloatArray(segCount + 1)
            val ys = FloatArray(segCount + 1)
            val startY = start.position.y
            val endY = end.position.y
            for (k in 0..segCount) {
                val u = k.toFloat() / segCount.toFloat()
                val iu = 1f - u
                val b0 = iu * iu * iu
                val b1 = 3f * iu * iu * u
                val b2 = 3f * iu * u * u
                val b3 = u * u * u
                val x = b0 * p0x + b1 * p1x + b2 * p2x + b3 * p3x
                val z = b0 * p0z + b1 * p1z + b2 * p2z + b3 * p3z
                val terrainY = if (recipe.hasHills) {
                    recipe.elevation.evaluate(x, z, slopePct)
                } else {
                    recipe.elevation.baseOffset
                }
                // C1-continuous smoothstep baseline connecting start & end heights gently across hills
                val s = u * u * (3f - 2f * u)
                val baselineY = startY + (endY - startY) * s
                val hillEnvelope = kotlin.math.sin(u * Math.PI).toFloat()
                val weight = hillEnvelope * hillEnvelope * 0.65f
                xs[k] = x
                zs[k] = z
                ys[k] = baselineY * (1f - weight) + terrainY * weight
            }
            // Three-pass smoothing keeps curves silky gentle while pinning entry/exit flush to main road
            for (pass in 0 until 3) {
                val copyX = xs.copyOf()
                val copyZ = zs.copyOf()
                val copyY = ys.copyOf()
                for (k in 2 until segCount - 1) {
                    xs[k] = copyX[k - 1] * 0.2f + copyX[k] * 0.6f + copyX[k + 1] * 0.2f
                    zs[k] = copyZ[k - 1] * 0.2f + copyZ[k] * 0.6f + copyZ[k + 1] * 0.2f
                    ys[k] = copyY[k - 1] * 0.25f + copyY[k] * 0.5f + copyY[k + 1] * 0.25f
                }
            }
            xs[0] = p0x; zs[0] = p0z; ys[0] = startY
            xs[segCount] = p3x; zs[segCount] = p3z; ys[segCount] = endY
            val pts = ArrayList<Vec3>(segCount + 1)
            for (k in 0..segCount) {
                pts.add(Vec3(xs[k], ys[k], zs[k]))
            }

            val scSamples = ArrayList<TrackSample>(pts.size)
            var dist = 0f
            for (k in pts.indices) {
                val prev = pts[(k - 1).coerceAtLeast(0)]
                val curr = pts[k]
                val next = pts[(k + 1).coerceAtMost(pts.lastIndex)]
                if (k > 0) dist += (curr - prev).length()
                val fwd = (next - prev).normalized()
                val flatFwd = Vec3(fwd.x, 0f, fwd.z).normalized()
                val right = Vec3(-flatFwd.z, 0f, flatFwd.x).normalized()
                val up = right.cross(fwd).normalized().let { if (it.y < 0f) it * -1f else it }
                val u = k.toFloat() / (pts.size - 1).toFloat()
                scSamples.add(
                    TrackSample(
                        index = k,
                        position = curr,
                        forward = fwd,
                        right = right,
                        up = up,
                        distanceFromStart = dist,
                        curvature = 0f,
                        surface = spec.surface,
                        t = spec.tA + (spec.tB - spec.tA) * u,
                        baseY = curr.y,
                        inGap = false,
                        nearShortcutMouth = (k <= 3 || k >= pts.lastIndex - 3)
                    )
                )
            }
            out.add(
                TrackShortcutRuntime(
                    index = idx,
                    spec = spec,
                    samples = scSamples,
                    totalLength = dist.coerceAtLeast(1f),
                    halfWidth = 3.5f
                )
            )
        }
        return out
    }

    private fun catmullRom(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3, t: Float): Vec3 {
        val t2 = t * t
        val t3 = t2 * t
        return Vec3(
            0.5f * ((2f * p1.x) + (-p0.x + p2.x) * t + (2f * p0.x - 5f * p1.x + 4f * p2.x - p3.x) * t2 + (-p0.x + 3f * p1.x - 3f * p2.x + p3.x) * t3),
            0.5f * ((2f * p1.y) + (-p0.y + p2.y) * t + (2f * p0.y - 5f * p1.y + 4f * p2.y - p3.y) * t2 + (-p0.y + 3f * p1.y - 3f * p2.y + p3.y) * t3),
            0.5f * ((2f * p1.z) + (-p0.z + p2.z) * t + (2f * p0.z - 5f * p1.z + 4f * p2.z - p3.z) * t2 + (-p0.z + 3f * p1.z - 3f * p2.z + p3.z) * t3)
        )
    }

    fun groundHeightAt(sample: TrackSample): Float = sample.position.y

    fun groundHeightInterpolated(track: TrackDefinition, x: Float, z: Float, sampleIndex: Int): Float {
        val curr = track.sampleAt(sampleIndex)
        val dx = x - curr.position.x
        val dz = z - curr.position.z
        val along = dx * curr.forward.x + dz * curr.forward.z
        val neighbor = if (along >= 0f) track.sampleAt(sampleIndex + 1) else track.sampleAt(sampleIndex - 1)
        val segDx = neighbor.position.x - curr.position.x
        val segDz = neighbor.position.z - curr.position.z
        val segLenSq = segDx * segDx + segDz * segDz
        if (segLenSq < 1e-4f) return curr.position.y
        val t = ((dx * segDx + dz * segDz) / segLenSq).coerceIn(0f, 1f)
        return curr.position.y + (neighbor.position.y - curr.position.y) * t
    }

    /**
     * Smoothly blends road height into raw terrain elevation as a car drives off-track.
     */
    fun surfaceHeightAt(
        track: TrackDefinition,
        x: Float,
        z: Float,
        sampleIndex: Int,
        offTrackMeters: Float
    ): Float {
        val roadY = groundHeightInterpolated(track, x, z, sampleIndex)
        if (offTrackMeters <= 0.1f) return roadY
        val terrainY = if (track.recipe.hasHills) {
            track.recipe.elevation.evaluate(x, z, track.slopePct)
        } else {
            track.recipe.elevation.baseOffset
        }
        val blend = (offTrackMeters / 10f).coerceIn(0f, 1f)
        val s = blend * blend * (3f - 2f * blend)
        return roadY + (terrainY - roadY) * s
    }

    fun slopePitchAt(sample: TrackSample, headingYaw: Float): Float {
        val carFx = kotlin.math.sin(headingYaw)
        val carFz = kotlin.math.cos(headingYaw)
        val align = carFx * sample.forward.x + carFz * sample.forward.z
        val slopeSin = sample.forward.y * align
        return (-kotlin.math.asin(slopeSin.coerceIn(-0.56f, 0.56f)))
    }

    fun isCurvatureSharp(curvature: Float): Boolean = abs(curvature) > 0.025f
}
