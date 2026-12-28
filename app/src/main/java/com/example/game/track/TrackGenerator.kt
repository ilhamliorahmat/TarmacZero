package com.example.game.track

import com.example.game.model.TrackId
import com.example.game.model.TrackSurface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object TrackGenerator {

    private val trackCache = mutableMapOf<TrackId, TrackDefinition>()

    fun getTrack(trackId: TrackId): TrackDefinition =
        trackCache.getOrPut(trackId) { buildTrack(trackId) }

    private fun controlPointsFor(trackId: TrackId): List<Vec3> = when (trackId) {
        TrackId.SUNLINE_OVAL -> listOf(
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
        else -> emptyList()
    }

    private fun surfaceForProgress(trackId: TrackId, frac: Float): TrackSurface = when (trackId) {
        TrackId.OUTBACK_CANYON -> when {
            frac < 0.14f -> TrackSurface.TARMACADAM
            frac < 0.48f -> TrackSurface.DIRT
            frac < 0.68f -> TrackSurface.TARMACADAM
            frac < 0.90f -> TrackSurface.DIRT
            else -> TrackSurface.TARMACADAM
        }
        TrackId.HARBOR_COAST -> when {
            frac < 0.26f -> TrackSurface.ASPHALT
            frac < 0.56f -> TrackSurface.TARMACADAM
            frac < 0.80f -> TrackSurface.ASPHALT
            else -> TrackSurface.TARMACADAM
        }
        TrackId.GLACIER_PASS -> when {
            frac < 0.16f -> TrackSurface.TARMACADAM
            frac < 0.52f -> TrackSurface.SNOW
            frac < 0.72f -> TrackSurface.TARMACADAM
            frac < 0.92f -> TrackSurface.SNOW
            else -> TrackSurface.TARMACADAM
        }
        TrackId.GRAND_HORIZON -> when {
            frac < 0.18f -> TrackSurface.ASPHALT
            frac < 0.34f -> TrackSurface.TARMACADAM
            frac < 0.54f -> TrackSurface.DIRT
            frac < 0.74f -> TrackSurface.SNOW
            frac < 0.88f -> TrackSurface.TARMACADAM
            else -> TrackSurface.ASPHALT
        }
        else -> TrackSurface.ASPHALT
    }

    /**
     * Generates a guaranteed non-self-intersecting polar harmonic grand-tour loop
     * scaled cleanly to the exact [targetLengthMeters] (12.5 km to 20.0 km).
     */
    private fun generateEnduranceLoop(
        trackId: TrackId,
        targetLengthMeters: Float,
        sampleCount: Int
    ): List<Vec3> {
        val raw = ArrayList<Vec3>(sampleCount)
        val twoPi = (2.0 * PI)
        for (i in 0 until sampleCount) {
            val t = (i.toDouble() / sampleCount) * twoPi
            val (r, y) = when (trackId) {
                TrackId.OUTBACK_CANYON -> {
                    val rad = 1.0 + 0.24 * sin(2.0 * t + 0.3) + 0.16 * cos(3.0 * t - 0.7) +
                        0.09 * sin(5.0 * t + 1.1) + 0.045 * cos(8.0 * t)
                    val elev = 18.0 * (0.5 - 0.5 * cos(t)) + 10.0 * sin(3.0 * t + 0.5) + 4.5 * sin(7.0 * t)
                    rad to elev
                }
                TrackId.HARBOR_COAST -> {
                    val rad = 1.0 + 0.28 * cos(2.0 * t + 0.8) + 0.12 * sin(4.0 * t - 0.4) +
                        0.08 * cos(6.0 * t + 0.9) + 0.035 * sin(9.0 * t)
                    val elev = 11.0 * (0.5 - 0.5 * cos(2.0 * t)) + 6.5 * sin(3.0 * t - 0.6)
                    rad to elev
                }
                TrackId.GLACIER_PASS -> {
                    val rad = 1.0 + 0.22 * sin(2.0 * t - 0.4) + 0.18 * sin(3.0 * t + 0.9) +
                        0.10 * cos(5.0 * t - 0.5) + 0.05 * sin(7.0 * t + 1.2)
                    val elev = 34.0 * (0.5 - 0.5 * cos(t)) + 12.0 * sin(4.0 * t + 0.3) + 5.0 * cos(6.0 * t)
                    rad to elev
                }
                TrackId.GRAND_HORIZON -> {
                    val rad = 1.0 + 0.26 * cos(2.0 * t - 0.2) + 0.15 * sin(3.0 * t + 0.5) +
                        0.10 * sin(5.0 * t - 1.1) + 0.06 * cos(7.0 * t + 0.6) + 0.03 * sin(10.0 * t)
                    val elev = 28.0 * (0.5 - 0.5 * cos(t)) + 14.0 * sin(2.0 * t + 0.4) +
                        8.0 * sin(5.0 * t - 0.8) + 3.5 * cos(9.0 * t)
                    rad to elev
                }
                else -> 1.0 to 0.0
            }
            val safeR = r.coerceAtLeast(0.45)
            // Start at angle t = 0 shifted so start point is near (0, y0, 0) moving smoothly forward
            val x = (safeR * cos(t)).toFloat()
            val z = (safeR * sin(t)).toFloat()
            raw.add(Vec3(x, y.toFloat(), z))
        }

        // Compute unscaled closed arc length in XZ
        var perimeter = 0f
        for (i in 0 until sampleCount) {
            val a = raw[i]
            val b = raw[(i + 1) % sampleCount]
            val dx = b.x - a.x
            val dz = b.z - a.z
            perimeter += sqrt(dx * dx + dz * dz)
        }
        val scale = targetLengthMeters / perimeter.coerceAtLeast(0.01f)
        val origin = raw[0]
        return raw.map { p ->
            Vec3(
                x = (p.x - origin.x) * scale,
                y = p.y - origin.y,
                z = (p.z - origin.z) * scale
            )
        }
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
        val rawPoints: List<Vec3> = when (trackId) {
            TrackId.OUTBACK_CANYON -> generateEnduranceLoop(trackId, targetLengthMeters = 12_500f, sampleCount = 1200)
            TrackId.HARBOR_COAST -> generateEnduranceLoop(trackId, targetLengthMeters = 14_000f, sampleCount = 1320)
            TrackId.GLACIER_PASS -> generateEnduranceLoop(trackId, targetLengthMeters = 16_000f, sampleCount = 1480)
            TrackId.GRAND_HORIZON -> generateEnduranceLoop(trackId, targetLengthMeters = 20_000f, sampleCount = 1760)
            else -> {
                val cp = controlPointsFor(trackId)
                val cpCount = cp.size
                val subdivisionsPerSegment = when (trackId) {
                    TrackId.SUNLINE_OVAL -> 20
                    TrackId.RIDGE_SWITCHBACK -> 22
                    TrackId.SANDBOX_OVAL -> 14
                    else -> 16
                }
                val pts = ArrayList<Vec3>(cpCount * subdivisionsPerSegment)
                for (i in 0 until cpCount) {
                    val p0 = cp[(i - 1 + cpCount) % cpCount]
                    val p1 = cp[i]
                    val p2 = cp[(i + 1) % cpCount]
                    val p3 = cp[(i + 2) % cpCount]
                    for (s in 0 until subdivisionsPerSegment) {
                        val t = s.toFloat() / subdivisionsPerSegment.toFloat()
                        pts.add(catmullRom(p0, p1, p2, p3, t))
                    }
                }
                pts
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

            val d1 = Vec3(curr.x - prev.x, 0f, curr.z - prev.z).normalized()
            val d2 = Vec3(next.x - curr.x, 0f, next.z - curr.z).normalized()
            val dot = (d1.x * d2.x + d1.z * d2.z).coerceIn(-1f, 1f)
            val angle = acos(dot)
            val segLen = max(0.01f, sqrt((curr.x - prev.x) * (curr.x - prev.x) + (curr.z - prev.z) * (curr.z - prev.z)))
            val curvature = angle / segLen

            val safeUp = (up * 0.85f + worldUp * 0.15f).normalized()
            val frac = i.toFloat() / n.toFloat()
            samples.add(
                TrackSample(
                    index = i,
                    position = curr,
                    forward = forward,
                    right = right,
                    up = safeUp,
                    distanceFromStart = runningDist,
                    curvature = curvature,
                    surface = surfaceForProgress(trackId, frac)
                )
            )
        }

        val closingDist = (rawPoints.first() - rawPoints.last()).length()
        val totalLength = runningDist + closingDist

        val span = max(maxX - minX, maxZ - minZ).coerceAtLeast(1f)
        val cx = (minX + maxX) * 0.5f
        val cz = (minZ + maxZ) * 0.5f
        val minimapStep = max(2, n / 160)
        val minimapPts = ArrayList<MinimapPoint>(n / minimapStep + 2)
        for (i in 0 until n step minimapStep) {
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
