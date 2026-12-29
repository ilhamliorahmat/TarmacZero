package com.matrix.raceforge.core.world

import com.matrix.raceforge.core.analyzer.CpuMeshAnalyzer
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.model.MrfColliderBox
import com.matrix.raceforge.core.model.MrfHeightfield
import com.matrix.raceforge.core.model.MrfMaterial
import com.matrix.raceforge.core.model.MrfMesh
import com.matrix.raceforge.core.model.MrfSocket
import com.matrix.raceforge.core.model.MrfSocketKind
import com.matrix.raceforge.core.model.MrfTexture
import com.matrix.raceforge.core.model.MrfTextureSlot
import com.matrix.raceforge.core.model.MrfVec3
import com.matrix.raceforge.core.model.SURFACE_FLAG_BRIDGE
import com.matrix.raceforge.core.model.SURFACE_FLAG_CURB
import com.matrix.raceforge.core.model.SURFACE_FLAG_OFFROAD
import com.matrix.raceforge.core.model.SURFACE_FLAG_ROAD
import com.matrix.raceforge.core.model.SURFACE_FLAG_START
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class WorldBuildParams(
    val id: String = "starter_circuit",
    val name: String = "Matrix Circuit",
    val worldSpanM: Float = 260f,
    val gridResolution: Int = 56,
    val trackRadiusX: Float = 86f,
    val trackRadiusZ: Float = 66f,
    val roadHalfWidth: Float = 9.5f,
    val hillHeightM: Float = 8.5f,
    val maxSlopeDeg: Float = 26f,
    val includeSolidBridgeRamp: Boolean = true,
    val groundColorArgb: Int = 0xFF334A34.toInt(),
    val shoulderColorArgb: Int = 0xFF565E52.toInt(),
    val roadColorArgb: Int = 0xFF282E36.toInt(),
    val curbAccentArgb: Int = 0xFFFF6B1A.toInt()
)

data class VehicleBuildParams(
    val id: String = "matrix_gt",
    val name: String = "Matrix GT-1",
    val lengthM: Float = 4.45f,
    val widthM: Float = 1.98f,
    val bodyHeightM: Float = 0.62f,
    val cabinHeightM: Float = 0.56f,
    val wheelRadiusM: Float = 0.34f,
    val spoilerHeightM: Float = 0.28f,
    val bodyColorArgb: Int = 0xFFFF6B1A.toInt(),
    val accentColorArgb: Int = 0xFF171D23.toInt()
)

enum class PropArchetype(val key: String, val label: String) {
    PINE_TREE("pine", "Pine Tree"),
    ROCK("rock", "Boulder"),
    BARRIER("barrier", "Barrier"),
    PYLON("pylon", "Light Pylon"),
    GANTRY("gantry", "Arch Gantry"),
    BUILDING("building", "Block Tower")
}

enum class CpuTexturePreset(val key: String, val label: String) {
    ASPHALT("asphalt", "Asphalt"),
    GRAVEL("gravel", "Gravel"),
    SAND("sand", "Sand"),
    GRASS("grass", "Grass"),
    CONCRETE("concrete", "Concrete"),
    CARBON("carbon", "Carbon"),
    HAZARD("hazard", "Hazard"),
    CHECKER("checker", "Checker")
}

/**
 * Unified Matrix Raceforge asset generators.
 * World maps bake terrain, road ribbon, curbs, and solid ramp abutments from a SINGLE heightfield
 * so cars never float, clip beneath decks, or slice into vertical cliff walls.
 */
object MrfBuilders {

    fun buildWorld(params: WorldBuildParams): MrfAsset {
        val res = params.gridResolution.coerceIn(24, 96)
        val span = params.worldSpanM.coerceIn(140f, 600f)
        val halfSpan = span * 0.5f
        val cellSize = span / (res - 1)
        val originX = -halfSpan
        val originZ = -halfSpan

        val controlPts = buildCircuitLoop(params.trackRadiusX, params.trackRadiusZ, params.hillHeightM)
        val heights = FloatArray(res * res)
        val flags = ByteArray(res * res)

        val gr = rgb(params.groundColorArgb)
        val sh = rgb(params.shoulderColorArgb)
        val rd = rgb(params.roadColorArgb)
        val cu = rgb(params.curbAccentArgb)

        val roadBlendDist = params.roadHalfWidth + 14f
        val curbStart = params.roadHalfWidth - 0.8f
        val curbEnd = params.roadHalfWidth + 1.1f

        // Single pass: sculpt terrain directly into roadbed elevations with smooth cosine shoulders.
        for (r in 0 until res) {
            val z = originZ + r * cellSize
            for (c in 0 until res) {
                val x = originX + c * cellSize
                val nearest = nearestLoopPoint(controlPts, x, z)
                val dist = nearest.dist
                val naturalY = sampleHills(x, z, span) * (params.hillHeightM * 0.65f)
                val roadY = nearest.y

                // Solid ramp/bridge bump integrated directly into heightfield (no floating gap!)
                val bridgeBoost = if (params.includeSolidBridgeRamp) {
                    val tDelta = shortestLoopDelta(nearest.t, 0.50f)
                    val along = exp(-(tDelta * tDelta) / (2f * 0.045f * 0.045f))
                    val cross = if (dist <= params.roadHalfWidth + 4f) 1f else {
                        smoothstep(params.roadHalfWidth + 14f, params.roadHalfWidth + 4f, dist)
                    }
                    along * cross * (params.hillHeightM * 0.45f)
                } else {
                    0f
                }

                val blend = smoothstep(roadBlendDist, params.roadHalfWidth, dist)
                val y = naturalY * (1f - blend) + (roadY + bridgeBoost) * blend
                val idx = r * res + c
                heights[idx] = y
                flags[idx] = when {
                    dist <= params.roadHalfWidth && abs(shortestLoopDelta(nearest.t, 0f)) < 0.015f ->
                        SURFACE_FLAG_START.toByte()
                    params.includeSolidBridgeRamp &&
                        dist <= params.roadHalfWidth &&
                        abs(shortestLoopDelta(nearest.t, 0.50f)) < 0.055f ->
                        SURFACE_FLAG_BRIDGE.toByte()
                    dist <= curbStart -> SURFACE_FLAG_ROAD.toByte()
                    dist <= curbEnd -> SURFACE_FLAG_CURB.toByte()
                    else -> SURFACE_FLAG_OFFROAD.toByte()
                }
            }
        }

        // Enforce maximum adjacent cliff slope across the whole world (eliminates vertical walls).
        val maxDelta = kotlin.math.tan(Math.toRadians(params.maxSlopeDeg.coerceIn(10f, 38f).toDouble())).toFloat() * cellSize
        relaxMaxSlope(heights, res, res, maxDelta, iterations = 6)

        val hf = MrfHeightfield(res, res, originX, originZ, cellSize, heights, flags)

        // Build watertight visual mesh directly from the baked heightfield.
        val vCount = res * res
        val pos = FloatArray(vCount * 3)
        val nrm = FloatArray(vCount * 3)
        val uv = FloatArray(vCount * 2)
        val col = FloatArray(vCount * 3)

        for (r in 0 until res) {
            val z = originZ + r * cellSize
            for (c in 0 until res) {
                val idx = r * res + c
                val x = originX + c * cellSize
                val y = heights[idx]
                pos[idx * 3] = x
                pos[idx * 3 + 1] = y
                pos[idx * 3 + 2] = z

                val n = hf.normalAt(x, z)
                nrm[idx * 3] = n.x
                nrm[idx * 3 + 1] = n.y
                nrm[idx * 3 + 2] = n.z

                uv[idx * 2] = x / 16f
                uv[idx * 2 + 1] = z / 16f

                val flag = flags[idx].toInt() and 0xFF
                val nearest = nearestLoopPoint(controlPts, x, z)
                val stripe = ((c + r) and 1) == 0
                val tint = when (flag) {
                    SURFACE_FLAG_START -> if (stripe) floatArrayOf(0.95f, 0.96f, 0.98f) else floatArrayOf(0.12f, 0.14f, 0.16f)
                    SURFACE_FLAG_BRIDGE -> floatArrayOf(0.46f, 0.49f, 0.54f)
                    SURFACE_FLAG_ROAD -> {
                        val centerLine = abs(nearest.dist) < 0.7f
                        if (centerLine) floatArrayOf(0.92f, 0.94f, 0.96f) else rd
                    }
                    SURFACE_FLAG_CURB -> if (stripe) cu else floatArrayOf(0.94f, 0.95f, 0.97f)
                    else -> {
                        val shoulderBlend = smoothstep(params.roadHalfWidth + 12f, params.roadHalfWidth + 1.5f, nearest.dist)
                        floatArrayOf(
                            gr[0] * (1f - shoulderBlend) + sh[0] * shoulderBlend,
                            gr[1] * (1f - shoulderBlend) + sh[1] * shoulderBlend,
                            gr[2] * (1f - shoulderBlend) + sh[2] * shoulderBlend
                        )
                    }
                }
                col[idx * 3] = tint[0].coerceIn(0f, 1f)
                col[idx * 3 + 1] = tint[1].coerceIn(0f, 1f)
                col[idx * 3 + 2] = tint[2].coerceIn(0f, 1f)
            }
        }

        val indices = IntArray((res - 1) * (res - 1) * 6)
        var ptr = 0
        for (r in 0 until res - 1) {
            for (c in 0 until res - 1) {
                val i0 = r * res + c
                val i1 = i0 + 1
                val i2 = (r + 1) * res + c
                val i3 = i2 + 1
                indices[ptr++] = i0
                indices[ptr++] = i2
                indices[ptr++] = i1
                indices[ptr++] = i1
                indices[ptr++] = i2
                indices[ptr++] = i3
            }
        }

        val terrainMesh = CpuMeshAnalyzer.recomputeNormals(
            MrfMesh("world_surface", pos, nrm, uv, col, indices, 0)
        )

        // Solid spawn socket guaranteed directly above baked roadbed
        val spawnPt = controlPts.first()
        val spawnY = hf.heightAt(spawnPt.x, spawnPt.z)
        val nextPt = controlPts[1]
        val spawnYawDeg = Math.toDegrees(kotlin.math.atan2((nextPt.x - spawnPt.x).toDouble(), (nextPt.z - spawnPt.z).toDouble())).toFloat()

        val sockets = ArrayList<MrfSocket>()
        sockets += MrfSocket(MrfSocketKind.SPAWN, "Start Grid", MrfVec3(spawnPt.x, spawnY + 0.05f, spawnPt.z), spawnYawDeg, 2.5f)
        for (step in 0 until 8) {
            val pt = controlPts[(step * controlPts.size) / 8]
            val py = hf.heightAt(pt.x, pt.z)
            sockets += MrfSocket(MrfSocketKind.CHECKPOINT, "CP_${step + 1}", MrfVec3(pt.x, py + 0.2f, pt.z), 0f, params.roadHalfWidth)
        }

        val colliders = ArrayList<MrfColliderBox>()
        if (params.includeSolidBridgeRamp) {
            val bPt = controlPts[controlPts.size / 2]
            val bGround = hf.heightAt(bPt.x, bPt.z)
            colliders += MrfColliderBox(
                label = "solid_bridge_abutment",
                center = MrfVec3(bPt.x, bGround * 0.5f, bPt.z),
                halfExtents = MrfVec3(params.roadHalfWidth, max(0.5f, bGround * 0.5f), 8f),
                isSolidDeck = false
            )
        }

        val metaJson = """{"worldSpanM":$span,"roadHalfWidth":${params.roadHalfWidth},"trackRadiusX":${params.trackRadiusX},"trackRadiusZ":${params.trackRadiusZ},"maxSlopeDeg":${params.maxSlopeDeg}}"""

        val asset = MrfAsset(
            id = params.id,
            name = params.name,
            kind = MrfAssetKind.WORLD_MAP,
            meshes = listOf(terrainMesh),
            materials = listOf(MrfMaterial("world_vertex_mat", params.roadColorArgb, roughness = 0.85f)),
            textures = listOf(generateTexture(CpuTexturePreset.ASPHALT, size = 128)),
            sockets = sockets,
            colliders = colliders,
            heightfield = hf,
            tags = listOf("world", "watertight", "matrix_engine"),
            metadataJson = metaJson
        )
        return CpuMeshAnalyzer.analyzeAndRepair(asset, centerAndGroundPivot = false, generateLods = true, autoDetectSockets = false).asset
    }

    fun buildVehicle(params: VehicleBuildParams): MrfAsset {
        val builder = MeshCollector()
        val body = rgb(params.bodyColorArgb)
        val accent = rgb(params.accentColorArgb)
        val glass = floatArrayOf(0.14f, 0.20f, 0.28f)
        val tire = floatArrayOf(0.09f, 0.10f, 0.12f)
        val rim = floatArrayOf(0.76f, 0.80f, 0.86f)

        val l = params.lengthM.coerceIn(3.2f, 5.6f)
        val w = params.widthM.coerceIn(1.5f, 2.5f)
        val bh = params.bodyHeightM.coerceIn(0.4f, 1.0f)
        val ch = params.cabinHeightM.coerceIn(0.32f, 0.9f)
        val wr = params.wheelRadiusM.coerceIn(0.24f, 0.48f)
        val rideY = wr * 0.82f

        // Chassis body
        builder.addBox(0f, rideY + bh * 0.5f, 0f, w * 0.5f, bh * 0.5f, l * 0.5f, body)
        // Front splitter
        builder.addBox(0f, rideY + 0.06f, l * 0.48f, w * 0.48f, 0.05f, 0.14f, accent)
        // Cabin greenhouse
        builder.addBox(0f, rideY + bh + ch * 0.45f, -l * 0.05f, w * 0.40f, ch * 0.45f, l * 0.27f, glass)
        // Roof cap
        builder.addBox(0f, rideY + bh + ch * 0.90f, -l * 0.06f, w * 0.36f, 0.04f, l * 0.22f, body)
        // Rear spoiler
        if (params.spoilerHeightM > 0.04f) {
            val sh = params.spoilerHeightM
            builder.addBox(-w * 0.34f, rideY + bh + sh * 0.5f, -l * 0.43f, 0.05f, sh * 0.5f, 0.10f, accent)
            builder.addBox(w * 0.34f, rideY + bh + sh * 0.5f, -l * 0.43f, 0.05f, sh * 0.5f, 0.10f, accent)
            builder.addBox(0f, rideY + bh + sh, -l * 0.44f, w * 0.48f, 0.04f, 0.16f, accent)
        }

        // Four wheels grounded exactly at y = 0 (minY = 0)
        val wx = w * 0.48f
        val frontZ = l * 0.31f
        val rearZ = -l * 0.31f
        val wheelPositions = listOf(
            MrfSocketKind.WHEEL_FL to MrfVec3(-wx, 0f, frontZ),
            MrfSocketKind.WHEEL_FR to MrfVec3(wx, 0f, frontZ),
            MrfSocketKind.WHEEL_RL to MrfVec3(-wx, 0f, rearZ),
            MrfSocketKind.WHEEL_RR to MrfVec3(wx, 0f, rearZ)
        )
        for ((_, wp) in wheelPositions) {
            builder.addBox(wp.x, wr, wp.z, 0.16f, wr, wr, tire)
            val rimX = wp.x + (if (wp.x < 0f) -0.15f else 0.15f)
            builder.addBox(rimX, wr, wp.z, 0.025f, wr * 0.56f, wr * 0.56f, rim)
        }

        val mesh = CpuMeshAnalyzer.recomputeNormals(builder.build("${params.name}_mesh"))
        val sockets = wheelPositions.map { (kind, pos) ->
            MrfSocket(kind, kind.label, pos, 0f, wr)
        } + MrfSocket(MrfSocketKind.DRIVER_EYE, "Driver", MrfVec3(0f, rideY + bh + ch * 0.55f, -l * 0.02f), 0f, 0.12f)

        val asset = MrfAsset(
            id = params.id,
            name = params.name,
            kind = MrfAssetKind.VEHICLE,
            meshes = listOf(mesh),
            materials = listOf(MrfMaterial("vehicle_paint", params.bodyColorArgb, roughness = 0.28f, metallic = 0.55f)),
            sockets = sockets,
            tags = listOf("vehicle", "grounded_wheels")
        )
        return CpuMeshAnalyzer.analyzeAndRepair(asset, centerAndGroundPivot = true, generateLods = true, autoDetectSockets = false).asset
    }

    fun buildProp(
        id: String,
        name: String,
        archetype: PropArchetype,
        scale: Float = 1.0f,
        primaryColorArgb: Int = 0xFF2D6A4F.toInt(),
        accentColorArgb: Int = 0xFF6B4F3A.toInt()
    ): MrfAsset {
        val s = scale.coerceIn(0.4f, 4.0f)
        val b = MeshCollector()
        val pCol = rgb(primaryColorArgb)
        val aCol = rgb(accentColorArgb)

        when (archetype) {
            PropArchetype.PINE_TREE -> {
                b.addBox(0f, 1.2f * s, 0f, 0.28f * s, 1.2f * s, 0.28f * s, aCol)
                b.addPyramid(0f, 2.0f * s, 0f, 1.9f * s, 2.6f * s, pCol)
                b.addPyramid(0f, 3.6f * s, 0f, 1.45f * s, 2.2f * s, pCol)
                b.addPyramid(0f, 5.0f * s, 0f, 0.95f * s, 1.6f * s, pCol)
            }
            PropArchetype.ROCK -> {
                b.addBox(0f, 0.65f * s, 0f, 1.2f * s, 0.65f * s, 0.95f * s, pCol)
                b.addBox(0.35f * s, 1.15f * s, 0.1f * s, 0.72f * s, 0.45f * s, 0.65f * s, aCol)
            }
            PropArchetype.BARRIER -> {
                b.addBox(0f, 0.45f * s, 0f, 2.2f * s, 0.45f * s, 0.35f * s, pCol)
                b.addBox(-1.1f * s, 0.55f * s, 0f, 0.45f * s, 0.38f * s, 0.38f * s, aCol)
                b.addBox(1.1f * s, 0.55f * s, 0f, 0.45f * s, 0.38f * s, 0.38f * s, aCol)
            }
            PropArchetype.PYLON -> {
                b.addBox(0f, 3.4f * s, 0f, 0.16f * s, 3.4f * s, 0.16f * s, aCol)
                b.addBox(0.55f * s, 6.7f * s, 0f, 0.68f * s, 0.12f * s, 0.22f * s, pCol)
            }
            PropArchetype.GANTRY -> {
                b.addBox(-6.5f * s, 3.2f * s, 0f, 0.45f * s, 3.2f * s, 0.45f * s, aCol)
                b.addBox(6.5f * s, 3.2f * s, 0f, 0.45f * s, 3.2f * s, 0.45f * s, aCol)
                b.addBox(0f, 6.1f * s, 0f, 7.0f * s, 0.65f * s, 0.55f * s, pCol)
            }
            PropArchetype.BUILDING -> {
                b.addBox(0f, 5.5f * s, 0f, 3.8f * s, 5.5f * s, 3.4f * s, pCol)
                b.addBox(0f, 11.3f * s, 0f, 3.95f * s, 0.35f * s, 3.55f * s, aCol)
            }
        }

        val asset = MrfAsset(
            id = id,
            name = name,
            kind = MrfAssetKind.ENV_PROP,
            meshes = listOf(CpuMeshAnalyzer.recomputeNormals(b.build("${archetype.key}_mesh"))),
            materials = listOf(MrfMaterial("${archetype.key}_mat", primaryColorArgb, roughness = 0.78f)),
            tags = listOf("prop", archetype.key)
        )
        return CpuMeshAnalyzer.analyzeAndRepair(asset, centerAndGroundPivot = true, generateLods = true, autoDetectSockets = false).asset
    }

    fun generateTexture(preset: CpuTexturePreset, size: Int = 128, seed: Int = 42): MrfTexture {
        val dim = size.coerceIn(32, 256)
        val out = ByteArray(dim * dim * 4)
        for (y in 0 until dim) {
            for (x in 0 until dim) {
                val n = hashNoise(x, y, seed)
                val n2 = hashNoise(x / 2, y / 2, seed + 17)
                var r = 128
                var g = 128
                var b = 128
                when (preset) {
                    CpuTexturePreset.ASPHALT -> {
                        val v = (46 + n * 24 + n2 * 12).toInt().coerceIn(28, 95)
                        r = v; g = v + 2; b = v + 5
                    }
                    CpuTexturePreset.GRAVEL -> {
                        val v = (118 + n * 48 - n2 * 18).toInt()
                        r = v.coerceIn(60, 200); g = (v - 10).coerceIn(55, 185); b = (v - 24).coerceIn(45, 165)
                    }
                    CpuTexturePreset.SAND -> {
                        val wave = sin((x * 0.22 + y * 0.08)).toFloat() * 14f
                        r = (196 + n * 20 + wave).toInt().coerceIn(140, 235)
                        g = (162 + n * 18 + wave * 0.8f).toInt().coerceIn(115, 210)
                        b = (108 + n * 14 + wave * 0.5f).toInt().coerceIn(72, 160)
                    }
                    CpuTexturePreset.GRASS -> {
                        r = (48 + n * 22).toInt().coerceIn(28, 92)
                        g = (96 + n * 38 + n2 * 16).toInt().coerceIn(60, 155)
                        b = (42 + n * 18).toInt().coerceIn(24, 80)
                    }
                    CpuTexturePreset.CONCRETE -> {
                        val seam = if (x % (dim / 4) == 0 || y % (dim / 4) == 0) -24 else 0
                        val v = (158 + n * 18 + seam).toInt().coerceIn(90, 205)
                        r = v; g = v + 2; b = v + 4
                    }
                    CpuTexturePreset.CARBON -> {
                        val weave = (((x / 4) + (y / 4)) and 1) == 0
                        val v = if (weave) (36 + n * 14).toInt() else (58 + n * 12).toInt()
                        r = v; g = v + 2; b = v + 5
                    }
                    CpuTexturePreset.HAZARD -> {
                        val stripe = (((x + y) / (dim / 8)) and 1) == 0
                        if (stripe) { r = 245; g = 166; b = 35 } else { r = 26; g = 30; b = 36 }
                    }
                    CpuTexturePreset.CHECKER -> {
                        val check = (((x / (dim / 8)) + (y / (dim / 8))) and 1) == 0
                        val v = if (check) 240 else 28
                        r = v; g = v; b = v
                    }
                }
                val i = (y * dim + x) * 4
                out[i] = r.coerceIn(0, 255).toByte()
                out[i + 1] = g.coerceIn(0, 255).toByte()
                out[i + 2] = b.coerceIn(0, 255).toByte()
                out[i + 3] = 255.toByte()
            }
        }
        return MrfTexture("${preset.key}_albedo", MrfTextureSlot.ALBEDO, dim, dim, out)
    }

    fun buildNormalMapFromAlbedo(albedo: MrfTexture, strength: Float = 2.0f): MrfTexture {
        val w = albedo.width
        val h = albedo.height
        val out = ByteArray(w * h * 4)
        fun luma(x: Int, y: Int): Float {
            val xx = ((x % w) + w) % w
            val yy = ((y % h) + h) % h
            val i = (yy * w + xx) * 4
            val r = (albedo.rgbaBytes[i].toInt() and 0xFF) / 255f
            val g = (albedo.rgbaBytes[i + 1].toInt() and 0xFF) / 255f
            val b = (albedo.rgbaBytes[i + 2].toInt() and 0xFF) / 255f
            return r * 0.299f + g * 0.587f + b * 0.114f
        }
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dx = (luma(x + 1, y) - luma(x - 1, y)) * strength
                val dy = (luma(x, y + 1) - luma(x, y - 1)) * strength
                var nx = -dx
                var ny = -dy
                var nz = 1f
                val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                nx /= len; ny /= len; nz /= len
                val i = (y * w + x) * 4
                out[i] = ((nx * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255).toByte()
                out[i + 1] = ((ny * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255).toByte()
                out[i + 2] = ((nz * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255).toByte()
                out[i + 3] = 255.toByte()
            }
        }
        return MrfTexture("${albedo.name}_nrm", MrfTextureSlot.NORMAL, w, h, out)
    }

    private data class LoopPt(val t: Float, val x: Float, val y: Float, val z: Float)
    private data class NearestHit(val t: Float, val dist: Float, val y: Float)

    private fun buildCircuitLoop(rx: Float, rz: Float, hillH: Float): List<LoopPt> {
        val count = 128
        return List(count) { i ->
            val t = i.toFloat() / count.toFloat()
            val ang = t * 2f * PI.toFloat()
            val wobble = 1f + 0.16f * sin(ang * 2f + 0.5f) - 0.10f * cos(ang * 3f)
            val x = cos(ang) * rx * wobble
            val z = sin(ang) * rz * (1f + 0.12f * cos(ang * 2f))
            val y = (sin(ang * 2f) * 0.5f + 0.5f) * hillH * 0.55f
            LoopPt(t, x, y, z)
        }
    }

    private fun nearestLoopPoint(pts: List<LoopPt>, x: Float, z: Float): NearestHit {
        var bestDistSq = Float.POSITIVE_INFINITY
        var best = pts.first()
        for (p in pts) {
            val dx = x - p.x
            val dz = z - p.z
            val d2 = dx * dx + dz * dz
            if (d2 < bestDistSq) {
                bestDistSq = d2
                best = p
            }
        }
        return NearestHit(best.t, sqrt(bestDistSq), best.y)
    }

    private fun shortestLoopDelta(a: Float, b: Float): Float {
        var d = a - b
        while (d > 0.5f) d -= 1f
        while (d < -0.5f) d += 1f
        return d
    }

    private fun sampleHills(x: Float, z: Float, span: Float): Float {
        val s = (2f * PI.toFloat()) / span
        return (sin(x * s * 1.4f) * cos(z * s * 1.2f) * 0.5f + 0.5f) * 0.7f +
            (sin((x + z) * s * 2.1f) * 0.5f + 0.5f) * 0.3f
    }

    private fun relaxMaxSlope(heights: FloatArray, cols: Int, rows: Int, maxDelta: Float, iterations: Int) {
        repeat(iterations) {
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val i = r * cols + c
                    if (c + 1 < cols) {
                        val j = i + 1
                        val diff = heights[j] - heights[i]
                        if (abs(diff) > maxDelta) {
                            val corr = (abs(diff) - maxDelta) * 0.5f * (if (diff > 0f) 1f else -1f)
                            heights[i] += corr
                            heights[j] -= corr
                        }
                    }
                    if (r + 1 < rows) {
                        val j = i + cols
                        val diff = heights[j] - heights[i]
                        if (abs(diff) > maxDelta) {
                            val corr = (abs(diff) - maxDelta) * 0.5f * (if (diff > 0f) 1f else -1f)
                            heights[i] += corr
                            heights[j] -= corr
                        }
                    }
                }
            }
        }
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun rgb(argb: Int): FloatArray = floatArrayOf(
        ((argb ushr 16) and 0xFF) / 255f,
        ((argb ushr 8) and 0xFF) / 255f,
        (argb and 0xFF) / 255f
    )

    private fun hashNoise(x: Int, y: Int, seed: Int): Float {
        var h = x * 374761393 + y * 668265263 + seed * 1442695041
        h = (h xor (h shr 13)) * 1274126177
        h = h xor (h shr 16)
        return (h and 0x7FFFFFFF).toFloat() / 0x7FFFFFFF.toFloat()
    }
}

private class MeshCollector {
    private val pos = ArrayList<Float>()
    private val nrm = ArrayList<Float>()
    private val uv = ArrayList<Float>()
    private val col = ArrayList<Float>()
    private val idx = ArrayList<Int>()

    fun addBox(cx: Float, cy: Float, cz: Float, hx: Float, hy: Float, hz: Float, color: FloatArray) {
        val faces = arrayOf(
            // +Y
            arrayOf(
                floatArrayOf(cx - hx, cy + hy, cz - hz), floatArrayOf(cx - hx, cy + hy, cz + hz),
                floatArrayOf(cx + hx, cy + hy, cz + hz), floatArrayOf(cx + hx, cy + hy, cz - hz),
                floatArrayOf(0f, 1f, 0f)
            ),
            // -Y
            arrayOf(
                floatArrayOf(cx - hx, cy - hy, cz + hz), floatArrayOf(cx - hx, cy - hy, cz - hz),
                floatArrayOf(cx + hx, cy - hy, cz - hz), floatArrayOf(cx + hx, cy - hy, cz + hz),
                floatArrayOf(0f, -1f, 0f)
            ),
            // +Z
            arrayOf(
                floatArrayOf(cx - hx, cy - hy, cz + hz), floatArrayOf(cx + hx, cy - hy, cz + hz),
                floatArrayOf(cx + hx, cy + hy, cz + hz), floatArrayOf(cx - hx, cy + hy, cz + hz),
                floatArrayOf(0f, 0f, 1f)
            ),
            // -Z
            arrayOf(
                floatArrayOf(cx + hx, cy - hy, cz - hz), floatArrayOf(cx - hx, cy - hy, cz - hz),
                floatArrayOf(cx - hx, cy + hy, cz - hz), floatArrayOf(cx + hx, cy + hy, cz - hz),
                floatArrayOf(0f, 0f, -1f)
            ),
            // +X
            arrayOf(
                floatArrayOf(cx + hx, cy - hy, cz + hz), floatArrayOf(cx + hx, cy - hy, cz - hz),
                floatArrayOf(cx + hx, cy + hy, cz - hz), floatArrayOf(cx + hx, cy + hy, cz + hz),
                floatArrayOf(1f, 0f, 0f)
            ),
            // -X
            arrayOf(
                floatArrayOf(cx - hx, cy - hy, cz - hz), floatArrayOf(cx - hx, cy - hy, cz + hz),
                floatArrayOf(cx - hx, cy + hy, cz + hz), floatArrayOf(cx - hx, cy + hy, cz - hz),
                floatArrayOf(-1f, 0f, 0f)
            )
        )
        for (f in faces) {
            val base = pos.size / 3
            val n = f[4]
            val uvs = arrayOf(floatArrayOf(0f, 0f), floatArrayOf(1f, 0f), floatArrayOf(1f, 1f), floatArrayOf(0f, 1f))
            for (k in 0..3) {
                pos.add(f[k][0]); pos.add(f[k][1]); pos.add(f[k][2])
                nrm.add(n[0]); nrm.add(n[1]); nrm.add(n[2])
                uv.add(uvs[k][0]); uv.add(uvs[k][1])
                col.add(color[0]); col.add(color[1]); col.add(color[2])
            }
            idx.add(base); idx.add(base + 1); idx.add(base + 2)
            idx.add(base); idx.add(base + 2); idx.add(base + 3)
        }
    }

    fun addPyramid(cx: Float, baseY: Float, cz: Float, halfW: Float, height: Float, color: FloatArray) {
        val apex = floatArrayOf(cx, baseY + height, cz)
        val c0 = floatArrayOf(cx - halfW, baseY, cz - halfW)
        val c1 = floatArrayOf(cx + halfW, baseY, cz - halfW)
        val c2 = floatArrayOf(cx + halfW, baseY, cz + halfW)
        val c3 = floatArrayOf(cx - halfW, baseY, cz + halfW)
        addTri(c1, c0, apex, color)
        addTri(c2, c1, apex, color)
        addTri(c3, c2, apex, color)
        addTri(c0, c3, apex, color)
        addTri(c0, c1, c2, color)
        addTri(c0, c2, c3, color)
    }

    private fun addTri(a: FloatArray, b: FloatArray, c: FloatArray, color: FloatArray) {
        val base = pos.size / 3
        val pts = arrayOf(a, b, c)
        val uvs = arrayOf(floatArrayOf(0f, 0f), floatArrayOf(1f, 0f), floatArrayOf(0.5f, 1f))
        for (k in 0..2) {
            pos.add(pts[k][0]); pos.add(pts[k][1]); pos.add(pts[k][2])
            nrm.add(0f); nrm.add(1f); nrm.add(0f)
            uv.add(uvs[k][0]); uv.add(uvs[k][1])
            col.add(color[0]); col.add(color[1]); col.add(color[2])
        }
        idx.add(base); idx.add(base + 1); idx.add(base + 2)
    }

    fun build(name: String): MrfMesh =
        MrfMesh(name, pos.toFloatArray(), nrm.toFloatArray(), uv.toFloatArray(), col.toFloatArray(), idx.toIntArray(), 0)
}
