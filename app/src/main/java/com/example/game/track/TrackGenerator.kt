package com.example.game.track

import com.example.game.model.TrackId
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object TrackGenerator {

    private val trackCache = mutableMapOf<TrackId, TrackDefinition>()

    fun getTrack(trackId: TrackId): TrackDefinition =
        trackCache.getOrPut(trackId) { buildTrack(trackId) }

    private fun controlPointsFor(trackId: TrackId): List<Vec3> = when (trackId) {
        TrackId.SUNLINE_OVAL -> listOf(
            // Flowing high-speed grand circuit: straight launch, sweeping double-apex, S-chicane, rolling rise
            Vec3(0f, 0.0f, 0f),
            Vec3(0f, 0.0f, 62f),
            Vec3(4f, 0.6f, 128f),
            Vec3(44f, 2.0f, 178f),
            Vec3(112f, 3.8f, 192f),
            Vec3(182f, 5.6f, 166f),
            Vec3(222f, 6.8f, 108f),
            Vec3(202f, 5.2f, 46f),
            Vec3(154f, 3.6f, 22f),
            Vec3(164f, 2.8f, -42f),
            Vec3(124f, 1.4f, -98f),
            Vec3(56f, 0.4f, -108f),
            Vec3(10f, 0.0f, -64f)
        )
        TrackId.RIDGE_SWITCHBACK -> listOf(
            // Technical mountain pass: sustained climb to 17.4m summit, crest hairpin, downhill esses, final bend
            Vec3(0f, 0.0f, 0f),
            Vec3(0f, 0.0f, 56f),
            Vec3(18f, 2.0f, 114f),
            Vec3(70f, 5.6f, 146f),
            Vec3(136f, 9.4f, 140f),
            Vec3(194f, 13.8f, 174f),
            Vec3(250f, 17.4f, 146f),
            Vec3(258f, 16.0f, 82f),
            Vec3(206f, 12.2f, 46f),
            Vec3(218f, 9.0f, -18f),
            Vec3(174f, 5.8f, -76f),
            Vec3(112f, 3.8f, -58f),
            Vec3(68f, 1.8f, -108f),
            Vec3(10f, 0.2f, -74f)
        )
        TrackId.SANDBOX_OVAL -> listOf(
            // Huge flat NASCAR-style superspeedway oval (~2.1 km, 28m wide) for physics testing
            Vec3(0f, 0f, 0f),
            Vec3(0f, 0f, 110f),
            Vec3(0f, 0f, 220f),
            Vec3(38f, 0f, 332f),
            Vec3(120f, 0f, 392f),
            Vec3(240f, 0f, 392f),
            Vec3(322f, 0f, 332f),
            Vec3(360f, 0f, 220f),
            Vec3(360f, 0f, 0f),
            Vec3(360f, 0f, -220f),
            Vec3(322f, 0f, -332f),
            Vec3(240f, 0f, -392f),
            Vec3(120f, 0f, -392f),
            Vec3(38f, 0f, -332f),
            Vec3(0f, 0f, -220f),
            Vec3(0f, 0f, -110f)
        )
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

    fun buildTrack(trackId: TrackId): TrackDefinition {
        val cp = controlPointsFor(trackId)
        val cpCount = cp.size
        val subdivisionsPerSegment = when (trackId) {
            TrackId.SUNLINE_OVAL -> 20
            TrackId.RIDGE_SWITCHBACK -> 22
            TrackId.SANDBOX_OVAL -> 14
        }
        val rawPoints = ArrayList<Vec3>(cpCount * subdivisionsPerSegment)

        for (i in 0 until cpCount) {
            val p0 = cp[(i - 1 + cpCount) % cpCount]
            val p1 = cp[i]
            val p2 = cp[(i + 1) % cpCount]
            val p3 = cp[(i + 2) % cpCount]
            for (s in 0 until subdivisionsPerSegment) {
                val t = s.toFloat() / subdivisionsPerSegment.toFloat()
                rawPoints.add(catmullRom(p0, p1, p2, p3, t))
            }
        }

        val n = rawPoints.size
        var runningDist = 0f
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE

        val worldUp = Vec3(0f, 1f, 0f)
        val samples = ArrayList<TrackSample>(n)

        for (i in 0 until n) {
            val prev = rawPoints[(i - 1 + n) % n]
            val curr = rawPoints[i]
            val next = rawPoints[(i + 1) % n]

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

            // Compute local curvature sign/magnitude for AI braking anticipation
            val d1 = Vec3(curr.x - prev.x, 0f, curr.z - prev.z).normalized()
            val d2 = Vec3(next.x - curr.x, 0f, next.z - curr.z).normalized()
            val dot = (d1.x * d2.x + d1.z * d2.z).coerceIn(-1f, 1f)
            val angle = acos(dot)
            val segLen = max(0.01f, sqrt((curr.x - prev.x) * (curr.x - prev.x) + (curr.z - prev.z) * (curr.z - prev.z)))
            val curvature = angle / segLen

            // Blend slight sanity with worldUp to avoid twist artifacts
            val safeUp = (up * 0.85f + worldUp * 0.15f).normalized()
            samples.add(
                TrackSample(
                    index = i,
                    position = curr,
                    forward = forward,
                    right = right,
                    up = safeUp,
                    distanceFromStart = runningDist,
                    curvature = curvature
                )
            )
        }

        val closingDist = (rawPoints.first() - rawPoints.last()).length()
        val totalLength = runningDist + closingDist

        val span = max(maxX - minX, maxZ - minZ).coerceAtLeast(1f)
        val cx = (minX + maxX) * 0.5f
        val cz = (minZ + maxZ) * 0.5f
        val minimapPts = ArrayList<MinimapPoint>(n / 2 + 1)
        for (i in 0 until n step 2) {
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
            roadHalfWidth = trackId.roadHalfWidth,
            minimapPoints = minimapPts,
            minX = minX,
            maxX = maxX,
            minZ = minZ,
            maxZ = maxZ
        )
    }

    /**
     * Smoothly blends track elevation height and longitudinal pitch for a car.
     */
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

    fun slopePitchAt(sample: TrackSample, headingYaw: Float): Float {
        val carFx = kotlin.math.sin(headingYaw)
        val carFz = kotlin.math.cos(headingYaw)
        val align = carFx * sample.forward.x + carFz * sample.forward.z
        val slopeSin = sample.forward.y * align
        return (-kotlin.math.asin(slopeSin.coerceIn(-0.45f, 0.45f)))
    }

    fun isCurvatureSharp(curvature: Float): Boolean = abs(curvature) > 0.025f
}
