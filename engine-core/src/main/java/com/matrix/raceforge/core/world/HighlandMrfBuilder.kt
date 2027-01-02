package com.matrix.raceforge.core.world

import com.matrix.raceforge.core.codec.MrfBinaryCodec
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.model.MrfHeightfield
import com.matrix.raceforge.core.model.MrfMaterial
import com.matrix.raceforge.core.model.MrfMesh
import com.matrix.raceforge.core.model.MrfSocket
import com.matrix.raceforge.core.model.MrfSocketKind
import com.matrix.raceforge.core.model.MrfVec3
import com.matrix.raceforge.core.model.SURFACE_FLAG_CURB
import com.matrix.raceforge.core.model.SURFACE_FLAG_OFFROAD
import com.matrix.raceforge.core.model.SURFACE_FLAG_ROAD
import com.matrix.raceforge.core.model.SURFACE_FLAG_SHORTCUT
import com.matrix.raceforge.core.model.SURFACE_FLAG_START
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

data class HighlandBuildParams(
    val id: String = HighlandMrfBuilder.HIGHLAND_MAP_ID,
    val name: String = "Highland",
    val worldSpanM: Float = 480f,
    val gridResolution: Int = 128,
    val roadHalfWidth: Float = 6.5f,
    val hillHeightM: Float = 15.5f,
    val maxSlopeDeg: Float = 24f,
    val seed: Int = 77,
    val pineCount: Int = 160,
    val fernCount: Int = 90,
    val boulderCount: Int = 80
)

/**
 * Rewritten Highland circuit builder following strict Map/Prop separation:
 * - World map (.mrf) stores ONLY watertight terrain/road heightfield, surface zones,
 *   3 graded gravel shortcuts, sockets, and compact prop placement coordinates.
 * - Props live as separate high-detail .mrf assets resolved by ID and drawn via GPU instancing.
 */
object HighlandMrfBuilder {
    const val HIGHLAND_MAP_ID = "highland_mrf"
    const val PROP_PINE_ID = "prop_highland_pine"
    const val PROP_FERN_ID = "prop_highland_fern"
    const val PROP_BOULDER_ID = "prop_highland_boulder"

    // Exact 14 normalized control points from TarmacZero BuiltInTrackRecipes.HIGHLAND.
    private val RAW_HIGHLAND_PTS: List<Pair<Float, Float>> = listOf(
        -0.46f to -0.62f, 0.08f to -0.66f, 0.62f to -0.62f, 0.96f to -0.34f,
        0.90f to 0.14f, 0.50f to 0.24f, 0.66f to 0.58f, 0.24f to 0.72f,
        -0.18f to 0.52f, -0.56f to 0.68f, -0.94f to 0.36f, -0.82f to -0.04f,
        -0.54f to -0.14f, -0.84f to -0.44f
    )

    private data class ShortcutSpec(val startT: Float, val endT: Float, val label: String)

    private val SHORTCUTS = listOf(
        ShortcutSpec(0.18f, 0.30f, "RIDGE CUT"),
        ShortcutSpec(0.46f, 0.58f, "VALLEY CUT"),
        ShortcutSpec(0.74f, 0.86f, "PINE BYPASS")
    )

    private data class TrackPt(val x: Float, val y: Float, val z: Float, val t: Float)
    private data class NearestHit(val dist: Float, val y: Float, val t: Float, val closestX: Float, val closestZ: Float)

    fun buildHighlandProps(): Map<String, MrfAsset> {
        val pine = buildHighlandPine()
        val fern = buildHighlandFern()
        val boulder = buildHighlandBoulder()
        return linkedMapOf(
            pine.id to pine,
            fern.id to fern,
            boulder.id to boulder
        )
    }

    fun buildHighlandWorld(params: HighlandBuildParams = HighlandBuildParams()): MrfAsset {
        val res = params.gridResolution.coerceIn(64, 160)
        val span = params.worldSpanM.coerceIn(300f, 900f)
        val halfSpan = span * 0.5f
        val cellSize = span / (res - 1)
        val originX = -halfSpan
        val originZ = -halfSpan

        val loop = buildCatmullLoop(scaleXZ = span * 0.39f, hillH = params.hillHeightM, samples = 320)
        val shortcutPolylines = SHORTCUTS.map { sc ->
            val a = sampleLoop(loop, sc.startT)
            val b = sampleLoop(loop, sc.endT)
            val midPts = ArrayList<TrackPt>(12)
            for (i in 0..10) {
                val u = i / 10f
                val mx = a.x + (b.x - a.x) * u
                val mz = a.z + (b.z - a.z) * u
                val my = a.y + (b.y - a.y) * u + sin(u * PI).toFloat() * 0.6f
                midPts.add(TrackPt(mx, my, mz, sc.startT + (sc.endT - sc.startT) * u))
            }
            sc to midPts
        }

        val heights = FloatArray(res * res)
        val flags = ByteArray(res * res)

        val roadHalf = params.roadHalfWidth.coerceIn(5.0f, 12.0f)
        val curbEnd = roadHalf + 1.15f
        val shoulderEnd = roadHalf + 16.0f
        val shortcutHalf = (roadHalf * 0.68f).coerceAtLeast(3.8f)

        val grassCol = floatArrayOf(0.20f, 0.34f, 0.19f)
        val heatherCol = floatArrayOf(0.29f, 0.35f, 0.22f)
        val gravelShoulderCol = floatArrayOf(0.45f, 0.42f, 0.35f)
        val tarmacCol = floatArrayOf(0.16f, 0.18f, 0.21f)
        val gravelRoadCol = floatArrayOf(0.48f, 0.41f, 0.31f)
        val shortcutCol = floatArrayOf(0.54f, 0.44f, 0.29f)
        val curbOrange = floatArrayOf(0.95f, 0.42f, 0.10f)
        val curbWhite = floatArrayOf(0.88f, 0.90f, 0.92f)
        val startWhite = floatArrayOf(0.92f, 0.94f, 0.96f)

        val cellFlags = IntArray(res * res)
        val cellDist = FloatArray(res * res)
        val cellT = FloatArray(res * res)

        for (r in 0 until res) {
            val z = originZ + r * cellSize
            for (c in 0 until res) {
                val x = originX + c * cellSize
                val idx = r * res + c
                val hit = nearestPoint(loop, x, z)
                cellDist[idx] = hit.dist
                cellT[idx] = hit.t

                var scHit = NearestHit(Float.MAX_VALUE, hit.y, hit.t, x, z)
                for ((_, pts) in shortcutPolylines) {
                    val candidate = nearestPolylineDist(pts, x, z)
                    if (candidate.dist < scHit.dist) scHit = candidate
                }

                val hillBase = sampleHighlandHills(x, z, span, params.seed) * params.hillHeightM
                val roadBlend = 1f - smoothstep(roadHalf, shoulderEnd, hit.dist)
                var h = hillBase * (1f - roadBlend * 0.92f) + hit.y * (roadBlend * 0.92f)

                if (scHit.dist < shortcutHalf + 9f) {
                    val scBlend = 1f - smoothstep(shortcutHalf, shortcutHalf + 9f, scHit.dist)
                    h = h * (1f - scBlend * 0.85f) + scHit.y * (scBlend * 0.85f)
                }
                heights[idx] = h

                val isStartBand = abs(shortestDelta(hit.t, 0.0f)) < 0.0085f && hit.dist <= roadHalf
                cellFlags[idx] = when {
                    isStartBand -> SURFACE_FLAG_START
                    hit.dist <= roadHalf -> SURFACE_FLAG_ROAD
                    hit.dist <= curbEnd -> SURFACE_FLAG_CURB
                    scHit.dist <= shortcutHalf -> SURFACE_FLAG_SHORTCUT
                    else -> SURFACE_FLAG_OFFROAD
                }
                flags[idx] = cellFlags[idx].toByte()
            }
        }

        // Enforce driveable slope cap so terrain never produces vertical cliff walls.
        val maxDelta = cellSize * kotlin.math.tan(Math.toRadians(params.maxSlopeDeg.coerceIn(14f, 32f).toDouble())).toFloat()
        relaxSlope(heights, res, res, maxDelta, iterations = 18)

        val hf = MrfHeightfield(
            cols = res,
            rows = res,
            originX = originX,
            originZ = originZ,
            cellSize = cellSize,
            heights = heights,
            surfaceFlags = flags
        )

        val positions = FloatArray(res * res * 3)
        val normals = FloatArray(res * res * 3)
        val uvs = FloatArray(res * res * 2)
        val colors = FloatArray(res * res * 3)

        for (r in 0 until res) {
            val z = originZ + r * cellSize
            for (c in 0 until res) {
                val x = originX + c * cellSize
                val i = r * res + c
                positions[i * 3] = x
                positions[i * 3 + 1] = heights[i]
                positions[i * 3 + 2] = z

                val n = hf.normalAt(x, z)
                normals[i * 3] = n.x
                normals[i * 3 + 1] = n.y
                normals[i * 3 + 2] = n.z

                uvs[i * 2] = c.toFloat() / (res - 1) * 16f
                uvs[i * 2 + 1] = r.toFloat() / (res - 1) * 16f

                val flag = cellFlags[i]
                val t = cellT[i]
                val isGravelZone = (t in 0.34f..0.52f) || (t in 0.78f..0.90f)
                val noise = (sin(x * 0.08f) * cos(z * 0.08f) * 0.5f + 0.5f)

                val col = when (flag) {
                    SURFACE_FLAG_START -> if (((c + r) % 2) == 0) startWhite else tarmacCol
                    SURFACE_FLAG_ROAD -> if (isGravelZone) gravelRoadCol else tarmacCol
                    SURFACE_FLAG_CURB -> if (((c + r) / 2) % 2 == 0) curbOrange else curbWhite
                    SURFACE_FLAG_SHORTCUT -> shortcutCol
                    else -> {
                        val sBlend = 1f - smoothstep(curbEnd, shoulderEnd, cellDist[i])
                        val gR = grassCol[0] + (heatherCol[0] - grassCol[0]) * noise
                        val gG = grassCol[1] + (heatherCol[1] - grassCol[1]) * noise
                        val gB = grassCol[2] + (heatherCol[2] - grassCol[2]) * noise
                        floatArrayOf(
                            gR + (gravelShoulderCol[0] - gR) * sBlend * 0.65f,
                            gG + (gravelShoulderCol[1] - gG) * sBlend * 0.65f,
                            gB + (gravelShoulderCol[2] - gB) * sBlend * 0.65f
                        )
                    }
                }
                colors[i * 3] = col[0].coerceIn(0f, 1f)
                colors[i * 3 + 1] = col[1].coerceIn(0f, 1f)
                colors[i * 3 + 2] = col[2].coerceIn(0f, 1f)
            }
        }

        val indices = IntArray((res - 1) * (res - 1) * 6)
        var p = 0
        for (r in 0 until res - 1) {
            for (c in 0 until res - 1) {
                val i0 = r * res + c
                val i1 = i0 + 1
                val i2 = i0 + res
                val i3 = i2 + 1
                indices[p++] = i0; indices[p++] = i2; indices[p++] = i1
                indices[p++] = i1; indices[p++] = i2; indices[p++] = i3
            }
        }

        val terrainMesh = MrfMesh(
            name = "highland_terrain_road",
            positions = positions,
            normals = normals,
            uvs = uvs,
            colors = colors,
            indices = indices,
            materialIndex = 0
        )

        val sockets = ArrayList<MrfSocket>()
        val spawnPt = sampleLoop(loop, 0.0f)
        val spawnNext = sampleLoop(loop, 0.01f)
        val spawnYaw = Math.toDegrees(atan2((spawnNext.x - spawnPt.x).toDouble(), (spawnNext.z - spawnPt.z).toDouble())).toFloat()
        sockets.add(
            MrfSocket(
                kind = MrfSocketKind.SPAWN,
                label = "Start Grid",
                position = MrfVec3(spawnPt.x, hf.heightAt(spawnPt.x, spawnPt.z), spawnPt.z),
                yawDeg = spawnYaw,
                radius = 2.0f
            )
        )
        listOf(0.25f, 0.50f, 0.75f).forEachIndexed { i, t ->
            val cp = sampleLoop(loop, t)
            sockets.add(
                MrfSocket(
                    kind = MrfSocketKind.CHECKPOINT,
                    label = "CP ${i + 1}",
                    position = MrfVec3(cp.x, hf.heightAt(cp.x, cp.z), cp.z),
                    radius = roadHalf
                )
            )
        }
        shortcutPolylines.forEach { (sc, pts) ->
            val mid = pts[pts.size / 2]
            sockets.add(
                MrfSocket(
                    kind = MrfSocketKind.SHORTCUT_GATE,
                    label = sc.label,
                    position = MrfVec3(mid.x, hf.heightAt(mid.x, mid.z), mid.z),
                    radius = shortcutHalf
                )
            )
        }

        // Generate ONLY lightweight prop placement coordinates (zero baked prop meshes in map!).
        val placements = ArrayList<MrfPropPlacement>()
        val rng = Random(params.seed * 7919)
        scatterPlacements(
            out = placements,
            rng = rng,
            hf = hf,
            loop = loop,
            propId = PROP_PINE_ID,
            targetCount = params.pineCount,
            minRoadOffset = roadHalf + 8.5f,
            maxRoadOffset = 68f,
            minScale = 0.85f,
            maxScale = 1.65f,
            tintSpread = 0.16f
        )
        scatterPlacements(
            out = placements,
            rng = rng,
            hf = hf,
            loop = loop,
            propId = PROP_FERN_ID,
            targetCount = params.fernCount,
            minRoadOffset = roadHalf + 5.5f,
            maxRoadOffset = 42f,
            minScale = 0.80f,
            maxScale = 1.45f,
            tintSpread = 0.18f
        )
        scatterPlacements(
            out = placements,
            rng = rng,
            hf = hf,
            loop = loop,
            propId = PROP_BOULDER_ID,
            targetCount = params.boulderCount,
            minRoadOffset = roadHalf + 7.5f,
            maxRoadOffset = 58f,
            minScale = 0.70f,
            maxScale = 2.10f,
            tintSpread = 0.14f
        )

        val metaJson = MrfPropPlacementCodec.encodeMetadata(
            placements = placements,
            extra = mapOf(
                "biome" to "highland",
                "source" to "BuiltInTrackRecipes.HIGHLAND",
                "separatedProps" to "true"
            )
        )

        return MrfAsset(
            id = params.id,
            name = params.name,
            kind = MrfAssetKind.WORLD_MAP,
            author = "Matrix Raceforge",
            version = MrfBinaryCodec.FORMAT_VERSION,
            meshes = listOf(terrainMesh),
            materials = listOf(
                MrfMaterial(
                    name = "Highland Ground/Road",
                    baseColorArgb = 0xFFFFFFFF.toInt(),
                    roughness = 0.78f,
                    metallic = 0.03f
                )
            ),
            sockets = sockets,
            heightfield = hf,
            tags = listOf("highland", "separated_props", "rally"),
            metadataJson = metaJson
        )
    }

    /**
     * High-detail standalone conifer prop (separate .mrf asset, reusable across all maps).
     * Built with a tapered 8-sided bark trunk and 4 layered angled needle whorls with AO shading.
     */
    fun buildHighlandPine(): MrfAsset {
        val mb = PropMeshBuilder()
        // Tapered bark trunk
        mb.addTaperedCylinder(0f, 0f, 0f, baseR = 0.34f, topR = 0.14f, height = 2.3f, segs = 8,
            botCol = floatArrayOf(0.24f, 0.16f, 0.10f), topCol = floatArrayOf(0.32f, 0.22f, 0.14f))
        // 4 layered needle whorls with dark AO underside and sunlit tips
        val tiers = listOf(
            Triple(1.7f, 2.35f, 2.2f),
            Triple(3.0f, 1.95f, 2.0f),
            Triple(4.2f, 1.48f, 1.8f),
            Triple(5.3f, 0.96f, 1.65f)
        )
        tiers.forEachIndexed { idx, (baseY, rad, h) ->
            val rotOff = idx * 0.31f
            val dark = floatArrayOf(0.08f, 0.20f + idx * 0.02f, 0.10f)
            val lit = floatArrayOf(0.14f + idx * 0.02f, 0.36f + idx * 0.03f, 0.16f)
            mb.addConiferTier(baseY, rad, h, segs = 12, rotOffset = rotOff, rimCol = dark, tipCol = lit)
        }
        return MrfAsset(
            id = PROP_PINE_ID,
            name = "Highland Pine",
            kind = MrfAssetKind.ENV_PROP,
            version = MrfBinaryCodec.FORMAT_VERSION,
            meshes = listOf(mb.build("highland_pine_lod0")),
            materials = listOf(MrfMaterial("Pine Foliage", 0xFFFFFFFF.toInt(), roughness = 0.82f, metallic = 0.02f)),
            sockets = listOf(MrfSocket(MrfSocketKind.PROP_ANCHOR, "Anchor", MrfVec3(0f, 0f, 0f))),
            tags = listOf("highland", "prop", "foliage")
        )
    }

    /**
     * High-detail standalone fern cluster (10 arching tapered frond blades in 2 radial tiers).
     */
    fun buildHighlandFern(): MrfAsset {
        val mb = PropMeshBuilder()
        val stemCol = floatArrayOf(0.12f, 0.28f, 0.11f)
        val tipCol = floatArrayOf(0.28f, 0.56f, 0.20f)
        for (i in 0 until 6) {
            val yaw = (i * 2.0 * PI / 6.0).toFloat()
            mb.addFernFrond(yaw, length = 1.45f, width = 0.42f, archH = 0.62f, baseCol = stemCol, tipCol = tipCol)
        }
        for (i in 0 until 4) {
            val yaw = ((i + 0.5) * 2.0 * PI / 4.0).toFloat()
            mb.addFernFrond(yaw, length = 0.98f, width = 0.30f, archH = 0.88f, baseCol = stemCol, tipCol = tipCol)
        }
        return MrfAsset(
            id = PROP_FERN_ID,
            name = "Highland Fern",
            kind = MrfAssetKind.ENV_PROP,
            version = MrfBinaryCodec.FORMAT_VERSION,
            meshes = listOf(mb.build("highland_fern_lod0")),
            materials = listOf(MrfMaterial("Fern Fronds", 0xFFFFFFFF.toInt(), roughness = 0.72f, metallic = 0.01f)),
            sockets = listOf(MrfSocket(MrfSocketKind.PROP_ANCHOR, "Anchor", MrfVec3(0f, 0f, 0f))),
            tags = listOf("highland", "prop", "foliage")
        )
    }

    /**
     * High-detail standalone granite boulder with mossy upper faces.
     */
    fun buildHighlandBoulder(): MrfAsset {
        val mb = PropMeshBuilder()
        mb.addDisplacedRock(radiusX = 1.15f, radiusY = 0.82f, radiusZ = 0.98f, stacks = 7, slices = 12, seed = 77)
        return MrfAsset(
            id = PROP_BOULDER_ID,
            name = "Highland Boulder",
            kind = MrfAssetKind.ENV_PROP,
            version = MrfBinaryCodec.FORMAT_VERSION,
            meshes = listOf(mb.build("highland_boulder_lod0")),
            materials = listOf(MrfMaterial("Granite Moss", 0xFFFFFFFF.toInt(), roughness = 0.88f, metallic = 0.04f)),
            sockets = listOf(MrfSocket(MrfSocketKind.PROP_ANCHOR, "Anchor", MrfVec3(0f, 0f, 0f))),
            tags = listOf("highland", "prop", "rock")
        )
    }

    private fun scatterPlacements(
        out: MutableList<MrfPropPlacement>,
        rng: Random,
        hf: MrfHeightfield,
        loop: List<TrackPt>,
        propId: String,
        targetCount: Int,
        minRoadOffset: Float,
        maxRoadOffset: Float,
        minScale: Float,
        maxScale: Float,
        tintSpread: Float
    ) {
        val spanX = (hf.cols - 1) * hf.cellSize
        val spanZ = (hf.rows - 1) * hf.cellSize
        val margin = 10f
        var placed = 0
        var attempts = 0
        while (placed < targetCount && attempts < targetCount * 18) {
            attempts++
            val basePt = loop[rng.nextInt(loop.size)]
            val angle = rng.nextFloat() * (2f * PI.toFloat())
            val radius = minRoadOffset + rng.nextFloat() * (maxRoadOffset - minRoadOffset)
            val x = (basePt.x + cos(angle) * radius).coerceIn(hf.originX + margin, hf.originX + spanX - margin)
            val z = (basePt.z + sin(angle) * radius).coerceIn(hf.originZ + margin, hf.originZ + spanZ - margin)
            if (hf.surfaceFlagAt(x, z) != SURFACE_FLAG_OFFROAD) continue
            val nearest = nearestPoint(loop, x, z)
            if (nearest.dist < minRoadOffset) continue

            val y = hf.heightAt(x, z) - 0.12f // slight grounding skirt so zero props hover on slopes
            val yaw = rng.nextFloat() * 360f
            val scale = minScale + rng.nextFloat() * (maxScale - minScale)
            val shade = 1f - tintSpread * 0.5f + rng.nextFloat() * tintSpread
            out.add(MrfPropPlacement(propId, x, y, z, yaw, scale, shade * 0.96f, shade * 1.03f, shade * 0.94f))
            placed++
        }
    }

    private fun buildCatmullLoop(scaleXZ: Float, hillH: Float, samples: Int): List<TrackPt> {
        val n = RAW_HIGHLAND_PTS.size
        val out = ArrayList<TrackPt>(samples)
        for (s in 0 until samples) {
            val u = (s.toFloat() / samples) * n
            val i1 = u.toInt() % n
            val i0 = (i1 - 1 + n) % n
            val i2 = (i1 + 1) % n
            val i3 = (i1 + 2) % n
            val f = u - u.toInt()
            val p0 = RAW_HIGHLAND_PTS[i0]
            val p1 = RAW_HIGHLAND_PTS[i1]
            val p2 = RAW_HIGHLAND_PTS[i2]
            val p3 = RAW_HIGHLAND_PTS[i3]
            val x = catmull(p0.first, p1.first, p2.first, p3.first, f) * scaleXZ
            val z = catmull(p0.second, p1.second, p2.second, p3.second, f) * scaleXZ
            val t = s.toFloat() / samples
            val elev = (sin(t * 2f * PI.toFloat()) * 0.45f + sin(t * 4f * PI.toFloat() + 0.7f) * 0.25f + 0.35f) * (hillH * 0.58f)
            out.add(TrackPt(x, max(0.5f, elev), z, t))
        }
        return out
    }

    private fun catmull(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
        val t2 = t * t
        val t3 = t2 * t
        return 0.5f * ((2f * p1) + (-p0 + p2) * t + (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 + (-p0 + 3f * p1 - 3f * p2 + p3) * t3)
    }

    private fun sampleLoop(loop: List<TrackPt>, t: Float): TrackPt {
        val wrapped = ((t % 1f) + 1f) % 1f
        val idx = (wrapped * loop.size).toInt().coerceIn(0, loop.size - 1)
        return loop[idx]
    }

    private fun nearestPoint(pts: List<TrackPt>, x: Float, z: Float): NearestHit {
        var bestSq = Float.MAX_VALUE
        var best = pts.first()
        for (i in pts.indices) {
            val pt = pts[i]
            val dx = x - pt.x
            val dz = z - pt.z
            val d2 = dx * dx + dz * dz
            if (d2 < bestSq) {
                bestSq = d2
                best = pt
            }
        }
        return NearestHit(sqrt(bestSq), best.y, best.t, best.x, best.z)
    }

    private fun nearestPolylineDist(pts: List<TrackPt>, x: Float, z: Float): NearestHit {
        var bestSq = Float.MAX_VALUE
        var best = pts.first()
        for (i in 0 until pts.size - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            val abx = b.x - a.x
            val abz = b.z - a.z
            val lenSq = (abx * abx + abz * abz).coerceAtLeast(1e-5f)
            val u = (((x - a.x) * abx + (z - a.z) * abz) / lenSq).coerceIn(0f, 1f)
            val cx = a.x + abx * u
            val cz = a.z + abz * u
            val dx = x - cx
            val dz = z - cz
            val d2 = dx * dx + dz * dz
            if (d2 < bestSq) {
                bestSq = d2
                best = TrackPt(cx, a.y + (b.y - a.y) * u, cz, a.t + (b.t - a.t) * u)
            }
        }
        return NearestHit(sqrt(bestSq), best.y, best.t, best.x, best.z)
    }

    private fun shortestDelta(a: Float, b: Float): Float {
        var d = a - b
        while (d > 0.5f) d -= 1f
        while (d < -0.5f) d += 1f
        return d
    }

    private fun sampleHighlandHills(x: Float, z: Float, span: Float, seed: Int): Float {
        val sx = (x / span) * 2f * PI.toFloat() + seed * 0.13f
        val sz = (z / span) * 2f * PI.toFloat() - seed * 0.09f
        val w1 = sin(sx * 1.4f) * cos(sz * 1.2f)
        val w2 = sin(sx * 2.8f + sz * 1.9f) * 0.42f
        val w3 = cos(sx * 4.5f - sz * 3.7f) * 0.18f
        return ((w1 + w2 + w3) * 0.34f + 0.45f).coerceAtLeast(0f)
    }

    private fun relaxSlope(heights: FloatArray, cols: Int, rows: Int, maxDelta: Float, iterations: Int) {
        repeat(iterations) {
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val idx = r * cols + c
                    if (c + 1 < cols) {
                        val n = idx + 1
                        val diff = heights[n] - heights[idx]
                        if (abs(diff) > maxDelta) {
                            val fix = (abs(diff) - maxDelta) * 0.5f * if (diff > 0f) 1f else -1f
                            heights[idx] += fix
                            heights[n] -= fix
                        }
                    }
                    if (r + 1 < rows) {
                        val n = idx + cols
                        val diff = heights[n] - heights[idx]
                        if (abs(diff) > maxDelta) {
                            val fix = (abs(diff) - maxDelta) * 0.5f * if (diff > 0f) 1f else -1f
                            heights[idx] += fix
                            heights[n] -= fix
                        }
                    }
                }
            }
        }
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private class PropMeshBuilder {
        private val pos = ArrayList<Float>()
        private val nrm = ArrayList<Float>()
        private val uv = ArrayList<Float>()
        private val col = ArrayList<Float>()
        private val idx = ArrayList<Int>()

        private fun addVert(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float, c: FloatArray): Int {
            val id = pos.size / 3
            val l = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
            pos.add(x); pos.add(y); pos.add(z)
            nrm.add(nx / l); nrm.add(ny / l); nrm.add(nz / l)
            uv.add(u); uv.add(v)
            col.add(c[0]); col.add(c[1]); col.add(c[2])
            return id
        }

        private fun addTri(a: Int, b: Int, c: Int) {
            idx.add(a); idx.add(b); idx.add(c)
        }

        fun addTaperedCylinder(
            cx: Float, baseY: Float, cz: Float,
            baseR: Float, topR: Float, height: Float, segs: Int,
            botCol: FloatArray, topCol: FloatArray
        ) {
            for (i in 0 until segs) {
                val a0 = (i * 2.0 * PI / segs).toFloat()
                val a1 = ((i + 1) * 2.0 * PI / segs).toFloat()
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                val i0 = addVert(cx + c0 * baseR, baseY, cz + s0 * baseR, c0, 0.1f, s0, i.toFloat() / segs, 0f, botCol)
                val i1 = addVert(cx + c1 * baseR, baseY, cz + s1 * baseR, c1, 0.1f, s1, (i + 1).toFloat() / segs, 0f, botCol)
                val i2 = addVert(cx + c1 * topR, baseY + height, cz + s1 * topR, c1, 0.1f, s1, (i + 1).toFloat() / segs, 1f, topCol)
                val i3 = addVert(cx + c0 * topR, baseY + height, cz + s0 * topR, c0, 0.1f, s0, i.toFloat() / segs, 1f, topCol)
                addTri(i0, i2, i1)
                addTri(i0, i3, i2)
            }
        }

        fun addConiferTier(
            baseY: Float, radius: Float, height: Float, segs: Int,
            rotOffset: Float, rimCol: FloatArray, tipCol: FloatArray
        ) {
            for (i in 0 until segs) {
                val a0 = (i * 2.0 * PI / segs).toFloat() + rotOffset
                val a1 = ((i + 1) * 2.0 * PI / segs).toFloat() + rotOffset
                val sag0 = if (i % 2 == 0) 1.0f else 0.78f
                val sag1 = if ((i + 1) % 2 == 0) 1.0f else 0.78f
                val x0 = cos(a0) * radius * sag0; val z0 = sin(a0) * radius * sag0
                val x1 = cos(a1) * radius * sag1; val z1 = sin(a1) * radius * sag1
                val i0 = addVert(x0, baseY - 0.12f * sag0, z0, cos(a0), 0.45f, sin(a0), 0f, 0f, rimCol)
                val i1 = addVert(x1, baseY - 0.12f * sag1, z1, cos(a1), 0.45f, sin(a1), 1f, 0f, rimCol)
                val tip = addVert(0f, baseY + height, 0f, 0f, 1f, 0f, 0.5f, 1f, tipCol)
                addTri(i0, tip, i1)

                val center = addVert(0f, baseY + 0.18f, 0f, 0f, -1f, 0f, 0.5f, 0.5f, rimCol)
                val b0 = addVert(x0, baseY - 0.12f * sag0, z0, 0f, -1f, 0f, 0f, 0f, rimCol)
                val b1 = addVert(x1, baseY - 0.12f * sag1, z1, 0f, -1f, 0f, 1f, 0f, rimCol)
                addTri(center, b0, b1)
            }
        }

        fun addFernFrond(
            yaw: Float, length: Float, width: Float, archH: Float,
            baseCol: FloatArray, tipCol: FloatArray
        ) {
            val cy = cos(yaw); val sy = sin(yaw)
            fun rot(lx: Float, ly: Float, lz: Float) = floatArrayOf(lx * cy + lz * sy, ly, -lx * sy + lz * cy)
            val segs = 4
            for (s in 0 until segs) {
                val t0 = s.toFloat() / segs
                val t1 = (s + 1).toFloat() / segs
                val w0 = width * sin((1f - t0 * 0.72f) * PI.toFloat() * 0.5f)
                val w1 = width * sin((1f - t1 * 0.72f) * PI.toFloat() * 0.5f)
                val y0 = sin(t0 * PI.toFloat() * 0.85f) * archH
                val y1 = sin(t1 * PI.toFloat() * 0.85f) * archH
                val p0L = rot(-w0 * 0.5f, y0, t0 * length)
                val p0R = rot(w0 * 0.5f, y0, t0 * length)
                val p1L = rot(-w1 * 0.5f, y1, t1 * length)
                val p1R = rot(w1 * 0.5f, y1, t1 * length)
                val c0 = floatArrayOf(
                    baseCol[0] + (tipCol[0] - baseCol[0]) * t0,
                    baseCol[1] + (tipCol[1] - baseCol[1]) * t0,
                    baseCol[2] + (tipCol[2] - baseCol[2]) * t0
                )
                val c1 = floatArrayOf(
                    baseCol[0] + (tipCol[0] - baseCol[0]) * t1,
                    baseCol[1] + (tipCol[1] - baseCol[1]) * t1,
                    baseCol[2] + (tipCol[2] - baseCol[2]) * t1
                )
                val i0 = addVert(p0L[0], p0L[1], p0L[2], 0f, 1f, 0f, 0f, t0, c0)
                val i1 = addVert(p0R[0], p0R[1], p0R[2], 0f, 1f, 0f, 1f, t0, c0)
                val i2 = addVert(p1R[0], p1R[1], p1R[2], 0f, 1f, 0f, 1f, t1, c1)
                val i3 = addVert(p1L[0], p1L[1], p1L[2], 0f, 1f, 0f, 0f, t1, c1)
                addTri(i0, i1, i2)
                addTri(i0, i2, i3)
            }
        }

        fun addDisplacedRock(radiusX: Float, radiusY: Float, radiusZ: Float, stacks: Int, slices: Int, seed: Int) {
            fun rockPt(st: Int, sl: Int): FloatArray {
                val phi = (st * PI / stacks).toFloat()
                val th = (sl * 2.0 * PI / slices).toFloat()
                val nx = sin(phi) * cos(th)
                val ny = cos(phi)
                val nz = sin(phi) * sin(th)
                val disp = 0.82f + 0.24f * (sin(nx * 4.3f + seed) * cos(ny * 3.7f - nz * 3.1f) * 0.5f + 0.5f)
                val yBase = (ny * radiusY * disp + radiusY * 0.52f).coerceAtLeast(-0.15f)
                return floatArrayOf(nx * radiusX * disp, yBase, nz * radiusZ * disp, nx, ny, nz)
            }
            for (st in 0 until stacks) {
                for (sl in 0 until slices) {
                    val p0 = rockPt(st, sl)
                    val p1 = rockPt(st + 1, sl)
                    val p2 = rockPt(st + 1, sl + 1)
                    val p3 = rockPt(st, sl + 1)
                    fun rockColor(ny: Float): FloatArray = if (ny > 0.45f) {
                        floatArrayOf(0.28f, 0.36f, 0.24f) // moss-dusted top
                    } else {
                        floatArrayOf(0.38f + ny * 0.08f, 0.39f + ny * 0.08f, 0.41f + ny * 0.08f) // granite
                    }
                    val i0 = addVert(p0[0], p0[1], p0[2], p0[3], p0[4], p0[5], sl.toFloat() / slices, st.toFloat() / stacks, rockColor(p0[4]))
                    val i1 = addVert(p1[0], p1[1], p1[2], p1[3], p1[4], p1[5], sl.toFloat() / slices, (st + 1).toFloat() / stacks, rockColor(p1[4]))
                    val i2 = addVert(p2[0], p2[1], p2[2], p2[3], p2[4], p2[5], (sl + 1).toFloat() / slices, (st + 1).toFloat() / stacks, rockColor(p2[4]))
                    val i3 = addVert(p3[0], p3[1], p3[2], p3[3], p3[4], p3[5], (sl + 1).toFloat() / slices, st.toFloat() / stacks, rockColor(p3[4]))
                    if (st > 0) addTri(i0, i1, i2)
                    if (st < stacks - 1) addTri(i0, i2, i3)
                }
            }
        }

        fun build(name: String) = MrfMesh(
            name = name,
            positions = pos.toFloatArray(),
            normals = nrm.toFloatArray(),
            uvs = uv.toFloatArray(),
            colors = col.toFloatArray(),
            indices = idx.toIntArray(),
            materialIndex = 0
        )
    }
}
